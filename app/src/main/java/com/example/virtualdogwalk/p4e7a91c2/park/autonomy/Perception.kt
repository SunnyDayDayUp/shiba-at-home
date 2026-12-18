package com.example.virtualdogwalk.p4e7a91c2.park.autonomy

import com.example.virtualdogwalk.p4e7a91c2.park.*
import kotlin.math.*

internal data class Scent(val point:Vec,val kind:Kind)
internal data class Bend(val pivot:Vec,val end:Vec)
internal data class Options(val walk:Vec?,val lane:Vec?,val scent:Scent?,val deck:Vec?,val toy:Vec?)

/** Candidate generation runs only at decision boundaries. All points are
 * world-space, derived from the supplied space, never from the demo circuit. */
internal class Perception(private val p:BehaviorProfile, private val random:DecisionRandom) {
    private data class Visit(val pos:Vec,val time:Double)
    private val recent=mutableListOf<Visit>()
    fun remember(d:DogSimulation) {
        if(recent.size>=12)recent.removeAt(0)
        recent.add(Visit(d.position,d.clock))
    }
    private fun novelty(pos:Vec)=recent.minOfOrNull { it.pos.distance(pos) }?.coerceAtMost(3.0)?:3.0

    // Only extend a selected run. No extra draws or waypoints for the
    // straight sprint. Both swept segments need room to lean into a turn.
    fun bend(d:DogSimulation,lane:Vec):Bend? {
        val start=d.position
        val pivot=start+(lane-start)*.64
        if(!d.space.clear(start,pivot,.46))return null
        val axis=(lane-start).dir()
        val side=if((d.owner-pivot).x*axis.z>(d.owner-pivot).z*axis.x)1.0 else -1.0
        for(length in listOf(4.0,3.1))for(sign in listOf(side,-side)){
            val end=pivot+axis.rot(sign*2.05)*length
            if(end.distance(d.owner)<p.ownerRange*.97 && d.space.clear(pivot,end,.46))
                return Bend(pivot,end)
        }
        return null
    }

    fun survey(d:DogSimulation,landmarks:List<Fixture>):Options {
        val here=d.position
        val space=d.space
        recent.removeAll { d.clock-it.time>p.memorySeconds }
        val limit=p.ownerRange*.97
        fun within(pos:Vec)=d.owner.distance(pos)<limit
        var walk:Vec?=null
        var lane:Vec?=null
        var walkScore=-1.0
        var runScore=-1.0
        val room=space as? IndoorSpace
        // The owner's standing area is measured in real metres, even for a tiny dog.
        fun leavesRoom(end:Vec):Boolean{
            if(room==null)return true
            val v=end-here
            val to=d.owner-here
            val t=((v.x*to.x+v.z*to.z)/max(1e-9,v.x*v.x+v.z*v.z)).coerceIn(.0,1.0)
            return (here+v*t).distance(d.owner)*room.scale>=.40 || t==.0
        }
        val turnable=room?.roomy(here)==true
        val start=d.yaw+random.unit()*PI*2
        for(i in 0 until 16){
            val a=start+i*PI/8
            val ray=Vec(sin(a),cos(a))
            var point=here+ray*(if(p.compactSpace).48+1.94*random.unit() else 1.45+3.7*random.unit())
            if(room!=null && turnable && !room.roomy(here,point)){
                // Leave turning space at a stop if the walk can be shortened.
                val shorter=here+(point-here)*.64
                if(room.roomy(here,shorter))point=shorter
            }
            if(within(point) && leavesRoom(point) && (!turnable || room.roomy(point)) && space.clear(here,point)){
                val score=novelty(point)+random.unit()*2.2+.75*cos(a-d.yaw)+
                    (if(room!=null && room.roomy(here,point)) 8.0 else .0)
                if(score>walkScore){walk=point;walkScore=score}
            }
            // Keep enough room to accelerate and stop before an obstacle.
            for(length in 8 downTo (if(p.compactSpace)4 else 5)){
                val end=here+ray*(if(p.compactSpace)length*.55 else length.toDouble())
                if(!within(end)||!leavesRoom(end)||!space.clear(here,end,.40))continue
                val score=length+random.unit()*2+cos(a-d.yaw)
                if(score>runScore){lane=end;runScore=score}
                break
            }
        }
        // Random rays often all miss a thin aisle. Probe short, aligned steps
        // without asking for a pivot that the body cannot complete.
        if(room!=null && !turnable){
            val chosen=walk
            if(chosen==null || !room.canTurn(here,d.yaw,(chosen-here).yaw())){
                walk=null
                search@ for(delta in listOf(.0,.12,-.12,.25,-.25)){
                    if(!room.canTurn(here,d.yaw,d.yaw+delta))continue
                    for(length in listOf(.80,.48,.24,.12)){
                        val q=here+face(d.yaw+delta)*length
                        if(within(q) && leavesRoom(q) && room.clear(here,q)){
                            walk=q
                            break@search
                        }
                    }
                }
            }
        }
        var scent:Scent?=null
        var best=-1.0
        for(item in landmarks){
            if(item.kind !in scentKinds && (room==null || item.kind !in furnitureKinds))continue
            val rect=item.area
            val delta=here-rect.center
            // Stand off from the nearest edge; allow room for the sniff step.
            val edge=rect.center+Vec(delta.x.coerceIn(-rect.width/2,rect.width/2),
                                      delta.z.coerceIn(-rect.depth/2,rect.depth/2))
            // A dog already inside the stand-off distance would walk away
            // from the edge, then sniff in the wrong direction.
            if(room!=null && here.distance(edge)<.82)continue
            val point=edge+(here-edge).dir()*.72
            val dist=point.distance(here)
            if(dist>p.sniffRange || !within(point) || !space.clear(here,point) || novelty(point)<.85)continue
            // A mapped edge can be just across a user's feet or a narrow
            // corner. Leave room for both the turn and the forward sniff.
            if(room!=null && (dist<.10 || !leavesRoom(point) || !room.roomy(point) ||
                !room.canTurn(here,d.yaw,(point-here).yaw()) ||
                !room.clear(point,point+(edge-point).dir()*.205)))continue
            val score=novelty(point)+random.unit()*1.8-.36*dist
            if(score>best){best=score;scent=Scent(point,item.kind)}
        }
        val deck=d.deck?.approach?.takeIf {
            here.distance(it)<p.platformRange && within(it) && space.clear(here,it)
        }
        val ball=d.looseBall?.takeIf {
            it.distance(d.owner)>1.42 && here.distance(it)<p.toyRange && within(it) && space.clear(here,it)
        }
        return Options(walk,lane,scent,deck,ball)
    }
    companion object {
        private val furnitureKinds=setOf(Kind.TABLE,Kind.SOFA,Kind.CHAIR,Kind.BED)
        private val scentKinds=setOf(Kind.TREE,Kind.HEDGE,Kind.PLANTER,Kind.BOWL,Kind.HOUSE,Kind.BENCH)
    }
}
