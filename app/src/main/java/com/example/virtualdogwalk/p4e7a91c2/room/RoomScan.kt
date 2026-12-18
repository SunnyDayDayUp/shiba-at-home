package com.example.virtualdogwalk.p4e7a91c2.room

import android.util.Log
import com.example.virtualdogwalk.p4e7a91c2.park.P3
import com.example.virtualdogwalk.p4e7a91c2.park.Vec
import com.pico.spatial.core.math.Transform
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.sense.base.AnchorUpdate
import com.pico.spatial.sense.base.SemanticLabelType
import com.pico.spatial.sense.mesh.MeshTrackingManager
import com.pico.spatial.sense.mesh.MeshAnchor
import com.pico.spatial.sense.plane.PlaneTrackingManager
import com.pico.spatial.sense.plane.PlaneAnchor
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

private fun label(s:SemanticLabelType?)=when(s){
    SemanticLabelType.FLOOR -> Surface.FLOOR
    SemanticLabelType.TABLE -> Surface.TABLE
    SemanticLabelType.SOFA -> Surface.SOFA
    SemanticLabelType.BED -> Surface.BED
    SemanticLabelType.CHAIR -> Surface.CHAIR
    SemanticLabelType.CEILING,SemanticLabelType.OPENING -> Surface.IGNORE
    null,SemanticLabelType.UNKNOWN -> Surface.UNKNOWN
    else -> Surface.SOLID
}

private fun patch(pose:Transform,points:List<Vector3>,faces:List<Int>,labels:Array<Surface>):Patch{
    val q=pose.quaternion
    val origin=pose.position
    val vertices=Array(points.size){i->
        val p=q.rotateVector(points[i])+origin
        P3(p.x.toDouble(),p.y.toDouble(),p.z.toDouble())
    }
    return Patch(vertices,faces.toIntArray(),labels)
}

internal const val TAG="ShibaRoom"
internal data class Head(val point:Vec,val height:Double,val forward:Vec)
internal class RoomScan {
    val head=AtomicReference<Head?>(null)
    val pending=AtomicReference<RoomFloor?>(null)
    // Keep only the newest version of each anchor. Nothing is persisted.
    private val patches=ConcurrentHashMap<String,Patch>()
    private val dirty=Channel<Unit>(Channel.CONFLATED)
    private fun update(key:String,event:AnchorUpdate.Event,make:()->Patch){
        when(event){
            AnchorUpdate.Event.REMOVED -> patches.remove(key)
            AnchorUpdate.Event.ADDED,AnchorUpdate.Event.UPDATED,AnchorUpdate.Event.LOADED -> patches[key]=make()
            else -> return
        }
        dirty.trySend(Unit)
    }
    private fun plane(p:PlaneAnchor,event:AnchorUpdate.Event){
        update("p"+p.anchorUUID,event){
            val ids=if(p.indices.isNotEmpty())p.indices else
                (2 until p.vertices.size).flatMap { listOf(0,it-1,it) }
            patch(p.transform,p.vertices,ids,Array(p.vertices.size){label(p.semantics)})
        }
    }
    private fun mesh(m:MeshAnchor,event:AnchorUpdate.Event){
        update("m"+m.anchorUUID,event){
            patch(m.transform,m.vertices,m.indices,Array(m.vertices.size){label(m.semantics.getOrNull(it))})
        }
    }
    @Volatile private var size=DogSize.STANDARD
    fun resize(value:DogSize){
        size=value
        dirty.trySend(Unit)
    }
    private val refresh=Channel<Unit>(Channel.CONFLATED)
    fun requestRefresh(){ refresh.trySend(Unit) }
    suspend fun track()=coroutineScope {
        val planes=runCatching {
            PlaneTrackingManager.subscribeAnchorUpdate { u->plane(u.anchor,u.event) }
        }.onFailure{ Log.e(TAG,"plane subscription",it) }.getOrNull()
        val mesh=runCatching {
            MeshTrackingManager.subscribeAnchorUpdate { u->mesh(u.anchor,u.event) }
        }.onFailure{ Log.e(TAG,"mesh subscription",it) }.getOrNull()
        try {
            if(planes!=null)runCatching { PlaneTrackingManager.start() }.onFailure{Log.e(TAG,"planes",it)}
            if(mesh!=null)runCatching { MeshTrackingManager.start() }.onFailure{Log.e(TAG,"mesh",it)}
            Log.i(TAG,"scan started planes=${PlaneTrackingManager.state} mesh=${MeshTrackingManager.state}")
            // Existing rooms can arrive without an ADDED event. Prime each
            // provider once, and retry only while it has returned no geometry.
            launch {
                delay(500)
                do {
                    if(planes!=null && patches.keys.none { it.startsWith("p") })runCatching {
                        val saved=PlaneTrackingManager.loadAllAnchors()
                        Log.i(TAG,"planes=${saved.size} floors=${saved.count{it.semantics==SemanticLabelType.FLOOR}}")
                        for(p in saved)plane(p,AnchorUpdate.Event.LOADED)
                    }.onFailure{Log.w(TAG,"initial planes",it)}
                    if(mesh!=null && patches.keys.none { it.startsWith("m") })runCatching {
                        val saved=MeshTrackingManager.loadAllAnchors()
                        Log.i(TAG,"meshes=${saved.size}")
                        for(m in saved)mesh(m,AnchorUpdate.Event.LOADED)
                    }.onFailure{Log.w(TAG,"initial meshes",it)}
                    delay(3800)
                } while(patches.isEmpty())
            }
            // Reload geometry even if the runtime stopped sending change events.
            // Never replace the live session, nor treat a missing surface as free.
            launch {
                val absent=mutableSetOf<String>()
                fun reconcile(old:Map<String,Patch>,prefix:String,ids:Set<String>){
                    if(ids.isEmpty())return
                    absent.removeAll(ids)
                    for((key,patch) in old)if(key.startsWith(prefix) && key !in ids){
                        // Confirm absence twice and retain newer live updates.
                        if(!absent.add(key))patches.remove(key,patch)
                    }
                }
                for(signal in refresh){
                    val old=patches.toMap()
                    if(planes!=null)runCatching{
                        val saved=PlaneTrackingManager.loadAllAnchors()
                        reconcile(old,"p",saved.map { "p"+it.anchorUUID }.toSet())
                        saved.forEach { if(patches["p"+it.anchorUUID]===old["p"+it.anchorUUID])plane(it,AnchorUpdate.Event.LOADED) }
                    }.onFailure{Log.w(TAG,"reload planes",it)}
                    if(mesh!=null)runCatching{
                        val saved=MeshTrackingManager.loadAllAnchors()
                        reconcile(old,"m",saved.map { "m"+it.anchorUUID }.toSet())
                        saved.forEach { if(patches["m"+it.anchorUUID]===old["m"+it.anchorUUID])mesh(it,AnchorUpdate.Event.LOADED) }
                    }.onFailure{Log.w(TAG,"reload meshes",it)}
                    dirty.trySend(Unit)
                }
            }
            withContext(Dispatchers.Default){
                var iteration=0
                var previous:RoomFloor?=null
                for(signal in dirty){
                    delay(if(iteration==0)200 else 760)
                    val floor=RoomFloor.build(patches.values.toList(),head.get()?.point?:Vec(.0,.0),size,previous)
                    // A static room can arrive in a single batch. Ask the
                    // providers for a second observation after startup/resize.
                    if(floor.floorCells>0 && (previous?.cell!=floor.cell || previous.floorCells==0))requestRefresh()
                    previous=floor
                    pending.set(floor)
                    if(iteration++%10==0)Log.i(TAG,"scan cell=${floor.cell} anchors=${patches.size} floorCells=${floor.floorCells} landmarks=${floor.landmarks.size} retained=${floor.retained} obstacles=${floor.blockedCells} y=${floor.level}")
                }
            }
        } finally {
            planes?.cancel();mesh?.cancel()
            if(mesh!=null)runCatching { MeshTrackingManager.stop() }
            if(planes!=null)runCatching { PlaneTrackingManager.stop() }
            patches.clear()
            pending.set(null)
        }
    }
}
