package com.example.virtualdogwalk.p4e7a91c2.park

import kotlin.math.*

/** Owner trajectory in simulation coordinates, distances for personal space
 * in real metres. Camera rotation alone never causes the dog to follow. */
internal class Companion(private val scale:Double){
    private var prior:Vec?=null
    private var sampled=.0
    private var velocity=Vec(.0,.0)
    private var movingSince=-1.0
    private var side=.0
    private var retry=.0
    private var yieldSince=-1.0
    private var asideUntil=.0
    private var followPlan=.0
    private var plannedOwner:Vec?=null
    var following=false; private set
    var waiting=false; private set
    var aside=false; private set
    val speed get()=velocity.length()*scale
    fun walking(now:Double)=movingSince>=.0 && now-movingSince>.34
    fun sample(d:DogSimulation){
        val now=d.clock
        aside=now<asideUntil
        val prev=prior
        val dt=now-sampled
        if(prev!=null && dt<.10)return
        prior=d.owner;sampled=now
        val raw=if(prev==null)velocity else (d.owner-prev)*(1/dt)
        velocity=if(raw.length()*scale>3.5)Vec(.0,.0) else velocity*.34+raw*.66
        if(speed<.17){
            movingSince=-1.0
        }else if(speed>.30 && movingSince<0){
            movingSince=now
        }
    }
    fun cancel(){
        following=false;side=.0;plannedOwner=null
        asideUntil=.0;aside=false
        clearYield()
    }
    fun clearYield(){
        waiting=false;yieldSince=-1.0;retry=.0
    }
    fun needsPlan(d:DogSimulation)=(!aside || d.route.isEmpty()) && d.clock>=followPlan &&
        (plannedOwner?.distance(d.owner)?.times(scale)?:10.0)>.24
    fun markPlan(d:DogSimulation){
        following=true;plannedOwner=d.owner;followPlan=d.clock+.32
    }
    fun followTarget(d:DogSimulation):Vec?{
        val along=velocity.dir()
        val normal=Vec(-along.z,along.x)
        if(side==.0)side=if((d.position-d.owner).dot(normal)<0)-1.0 else 1.0
        val path=d.owner+velocity*.32
        val lateral=.83/scale
        for(k in listOf(side,-side,.0)){
            val point=if(k==.0)d.owner-along*(.92/scale) else path+normal*(k*lateral)-along*(.25/scale)
            if(!d.space.clear(point))continue
            if(k!=.0)side=k
            return point
        }
        return null
    }
    fun pace(d:DogSimulation):Double {
        val gap=d.position.distance(d.owner)*scale
        return ((speed+.88*(gap-.82)).coerceIn(.42,2.82)/scale).coerceAtMost(3.28)
    }
    private fun Vec.dot(b:Vec)=x*b.x+z*b.z
    // When standing in the owner's path, step out early enough to turn
    // first. No lateral step through a wall, or across the owner's path.
    fun stepAside(d:DogSimulation):Vec?{
        if(aside || movingSince<0 || d.clock-movingSince<.08 || speed<.35)return null
        val axis=velocity.dir()
        val normal=Vec(-axis.z,axis.x)
        val relative=(d.position-d.owner)*scale
        val forward=relative.dot(axis)
        val across=relative.dot(normal)
        val lookAhead=(speed*1.6).coerceIn(if(waiting)1.05 else .0,2.0)
        if(forward !in .05..lookAhead || abs(across)>.48)return null
        val room=d.space as? IndoorSpace
        if(room!=null && !room.ownerVisible(d.position,d.owner))return null
        val side=if(across<.0)-1 else 1
        for(k in listOf(side,-side)){
            if(k!=side && abs(across)>.08)continue
            val q=d.position+normal*((.78*k-across)/scale)
            if(d.space.clear(d.position,q) && (room==null || room.canTurn(d.position,d.yaw,(q-d.position).yaw())))return q
        }
        return null
    }
    fun markAside(now:Double){
        aside=true;asideUntil=now+1.15
    }
    private fun distance(a:Vec,b:Vec,p:Vec):Double{
        val v=b-a
        val k=((p-a).dot(v)/max(1e-9,v.dot(v))).coerceIn(.0,1.0)
        return (a+v*k).distance(p)*scale
    }
    internal fun conflict(a:Vec,b:Vec,owner:Vec):Boolean{
        val current=a.distance(owner)*scale
        // Permit moving out when the owner steps right up to the dog.
        if(distance(a,b,owner)<min(.49,current-.002))return true
        if(speed<.24)return false
        for(t in listOf(.2,.4,.6)){
            val p=owner+velocity*t
            if(distance(a,b,p)<min(.48,a.distance(p)*scale-.002))return true
        }
        return false
    }
    // Local detours are temporary waypoints. Only commit a detour if both
    // segments, turns and the original goal remain usable.
    fun avoid(d:DogSimulation,goal:Vec):Vec?{
        val a=d.position
        if(!conflict(a,goal,d.owner)){
            clearYield()
            return null
        }
        if(yieldSince<0)yieldSince=d.clock
        waiting=true
        if(d.clock<retry)return null
        retry=d.clock+.22
        // A moving person can occupy the destination itself (e.g. recall
        // while walking back). Clear their path first, then re-evaluate the
        // original leg when they have passed. Waiting in place can trap us.
        val exit=stepAside(d)
        if(exit!=null && !conflict(a,exit,d.owner) && d.space.clear(exit,goal)){
            clearYield()
            markAside(d.clock)
            return exit
        }
        val along=(goal-a).dir()
        val sideAxis=Vec(-along.z,along.x)
        val start=if((a-d.owner).dot(sideAxis)<0)-1 else 1
        val room=d.space as? IndoorSpace
        for(r in listOf(.76,1.04,1.35))for(k in listOf(start,-start)){
            val q=d.owner+sideAxis*(k*r/scale)
            if(conflict(a,q,d.owner) || conflict(q,goal,d.owner))continue
            if(!d.space.clear(a,q) || !d.space.clear(q,goal))continue
            if(room!=null && (!room.canTurn(a,d.yaw,(q-a).yaw()) ||
                !room.canTurn(q,(q-a).yaw(),(goal-q).yaw())))continue
            clearYield()
            markAside(d.clock)
            return q
        }
        return null
    }
    fun expired(now:Double)=waiting && now-yieldSince>=1.5
}
