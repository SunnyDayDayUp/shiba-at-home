package com.example.virtualdogwalk.p4e7a91c2

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import java.util.concurrent.atomic.AtomicReference
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import com.example.virtualdogwalk.p4e7a91c2.park.*
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.event.AnimationEvents
import com.pico.spatial.core.math.Transform
import com.pico.spatial.core.ecs.event.SceneEvents
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.*

private fun Vec.stage(height:Double=0.0) = Vector3(
    (x-PocketPark.gate.x).toFloat(), height.toFloat(), (z-PocketPark.gate.z).toFloat()
)
private const val TAG = "DogPark"

/** Full Space adapter. Park coordinates stay independent of the user's recenter origin. */
@Composable
fun ParkStage() {
    val context=LocalContext.current
    // The provider reports scene coordinates, while the park is translated to
    // keep the entrance under the initial headset pose. Keep only the latest sample.
    val tracking=remember { HMDTrackingProvider() }
    val latest=remember { AtomicReference<Vector3?>(null) }
    DisposableEffect(tracking) {
        tracking.start()
        onDispose { tracking.stop() }
    }
    LaunchedEffect(tracking) {
        tracking.dataFlow.collect { latest.set(it.hmdPose.position) }
    }
    val commands=remember { ConcurrentLinkedQueue<Cue>() }
    val triggers=remember { mutableMapOf<Entity,Cue>() }
    SpatialView(
        modifier=Modifier.pointerInput(Unit) {
            detectSpatialTapGesture(context,TargetEntity.any()) { hit ->
                triggers[hit.targetEntity]?.let { commands.offer(it) }
            }
        },
        initial={ content,_ ->
            val session=ParkSession()
            val dog=session.dog
            val world=Entity.loadSuspend("asset://park/park.glb")
            val pet=Entity.loadSuspend("asset://park/shiba.glb")
            val ball=Entity.loadSuspend("asset://park/ball.glb")
            fun Entity.pose() = requireNotNull(components[TransformComponent::class.java])
            world.pose().setPosition(Vec(0.0,0.0).stage())
            val body=pet.pose()
            body.setPosition(dog.position.stage())
            val sphere=ball.pose()
            val standby=PocketPark.gate+Vec(.47,-1.86)
            sphere.setPosition(standby.stage(.029))
            for (name in listOf("Sky", "Horizon", "Meadow")) {
                world.findEntity(name)?.components?.set(DynamicShadowComponent(
                    castsShadowEnabled=false,receivesShadowEnabled=false))
            }
            fun sun(pitch:Double,yaw:Double,power:Float,shadow:Boolean){
                val l=Entity()
                l.components.set(DirectionalLightComponent(Color4.WHITE,power,shadow))
                val a=pitch/2; val b=yaw/2
                l.pose().setQuaternion(Quat((sin(a)*cos(b)).toFloat(),(cos(a)*sin(b)).toFloat(),
                    (-sin(a)*sin(b)).toFloat(),(cos(a)*cos(b)).toFloat()))
                content.addEntity(l)
            }
            sun(-.94,-.73,1750f,true)
            sun(-.48,2.44,780f,false)
            sun(1.08,.32,420f,false)
            content.addEntity(world)
            content.addEntity(pet)
            content.addEntity(ball)
            val meshes=pet.findSkinnedMeshEntity()
            // Bind by name. Different skinners may store their joints in
            // different orders. Do not start an independent clip clock.
            val skins=meshes.map { mesh ->
                val pose=SkeletonPoseComponent()
                mesh.components.set(pose)
                val names=pose.getJointNames()
                Log.i(TAG,"Park skeleton: ${names.size} joints ${names.take(4)}")
                val rest=pose.getJointTransforms()
                check(names.size==rest.size && "Head" in names)
                Triple(pose,names.map { jointNames.indexOf(it) },rest)
            }
            val transforms=Array(jointNames.size){ Transform() }
            val unit=Vector3(1f,1f,1f)
            var validated=false
            content.subscribe(AnimationEvents.PostSystemUpdate::class.java) {
                val data=dog.motion.pose.packed
                for (i in transforms.indices){
                    val k=i*7
                    transforms[i]=Transform(
                        Vector3(data[k].toFloat(),data[k+1].toFloat(),data[k+2].toFloat()),
                        Quat(data[k+3].toFloat(),data[k+4].toFloat(),data[k+5].toFloat(),data[k+6].toFloat()),unit)
                }
                for ((pose,order,rest) in skins) {
                    check(pose.setJointTransforms(order.mapIndexed { j,i -> if(i<0)rest[j] else transforms[i] }))
                }
                if(!validated) {
                    validated=true
                    Log.i(TAG,"Applied joint poses to ${skins.size} skinned meshes")
                }
            }
            var last:Task?=null
            fun trigger(where:Vec,y:Double,size:Vector3,cue:Cue):TransformComponent {
                val hit=Entity()
                hit.components.set(InteractableComponent())
                hit.components.set(CollisionComponent(
                    collisionShape=listOf(ShapeResource.createBox(size)),
                    physicsMaterial=PhysicsMaterialResource()))
                val t=hit.pose()
                t.setPosition(where.stage(y))
                content.addEntity(hit)
                triggers[hit]=cue
                return t
            }
            val platform=requireNotNull(session.map.landing)
            trigger(platform.top,.225,Vector3(2.30f,.45f,1.6f),Cue.JUMP)
            trigger(Vec(-9.0,1.5),.51,Vector3(1.12f,1.02f,1.13f),Cue.CALL)
            val petTap=trigger(dog.position,.26,Vector3(.5f,.55f,.67f),Cue.PET)
            val ballTap=trigger(standby,.07,Vector3(.32f,.26f,.32f),Cue.FETCH)
            content.subscribe(SceneEvents.Update::class.java) { e ->
                latest.get()?.let { head ->
                    val local=world.convertPositionFrom(head,null)
                    val projected=Vec(local.x.toDouble(),local.z.toDouble())
                    if(session.map.clearOwner(projected)) dog.owner=projected
                }
                while(true) {
                    val cue=commands.poll() ?: break
                    Log.i(TAG,"input=$cue accepted=${session.request(cue)}")
                }
                session.advance(e.deltaTime.toDouble())
                body.setPosition(dog.position.stage(dog.height))
                val half=dog.yaw*.5
                body.setQuaternion(Quat(0f,sin(half).toFloat(),0f,cos(half).toFloat()))
                petTap.setPosition(dog.position.stage(dog.height+.26))
                val bp=(dog.ball ?: standby).stage(if(dog.ball==null) .029 else dog.ballY)
                sphere.setPosition(bp)
                val q=dog.ballRotation
                sphere.setQuaternion(Quat(q.x.toFloat(),q.y.toFloat(),q.z.toFloat(),q.w.toFloat()))
                ballTap.setPosition(bp)
                if(last!=dog.task){
                    last=dog.task
                    Log.i(TAG,"task=${dog.task} pos=${dog.position} y=${dog.height} motion=${dog.clip} grip=${dog.carrying} skinned=$validated")
                }
            }
        }
    )
}
