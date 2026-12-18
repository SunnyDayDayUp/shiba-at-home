package com.example.virtualdogwalk.p4e7a91c2.park

import kotlin.math.*

/** Touch is sampled from the user's hand, never from the moving head.
 * Times passed to sample() belong to the input source. The simulation clock
 * expires stale samples even if the tracker stops producing frames entirely.
 */
internal class Caress {
    private var hand=-1
    private var started=.0
    private var last=-1.0
    private var seen=-1.0
    private var anchor=Vec(.0,.0)
    private var filtered=anchor
    private var lastMove=-1.0
    private var travelled=.0
    private var offered=false
    private var leanAt=-10.0
    var active=false; private set
    var strength=.0; private set
    var side=.0; private set
    var nuzzle=.0; private set
    val rubbing get()=active && travelled>=.032 && last-lastMove<.27
    val rewarding get()=rubbing || (active && last-started<.35)
    val phase get()=when {
        !active -> null
        nuzzle>.02 -> "NUZZLE"
        rubbing -> "STROKE"
        last-started<.45 -> "TOUCH"
        else -> "HOLD"
    }
    fun reset(){
        hand=-1;active=false;strength=.0;nuzzle=.0
        leanAt=-10.0;offered=false;travelled=.0;lastMove=-1.0
    }
    fun available(d:DogSimulation)=!d.rising && !d.carrying && d.speed<.12 && when(d.task){
        Task.SIT -> d.sit>=.99
        Task.SETTLE -> d.lie>=.99
        Task.REST,Task.GREET,Task.INVITE -> true
        else -> false
    }

    // Coordinates are in physical metres. A dead band rejects small tracking jitter.
    fun sample(d:DogSimulation,time:Double,id:Int,point:Vec,lateral:Double){
        if(!available(d) || !time.isFinite() || !point.x.isFinite() || !point.z.isFinite())return
        if(hand!=id || time-last>.18 || time<last){
            reset()
            hand=id;started=time;anchor=point;filtered=point
        }else if(time==last){
            return
        }else if(filtered.distance(point)>.14){
            // A tracking discontinuity must not be interpolated into a rub.
            anchor=point;filtered=point
        }else{
            filtered+=(point-filtered)*(1-exp(-(time-last)/.035))
        }
        last=time
        seen=d.clock
        side=lateral.coerceIn(-1.0,1.0)
        val delta=filtered.distance(anchor)
        if(delta>=.012){
            if(delta<.12){travelled+=delta;lastMove=time}
            anchor=filtered
        }
        if(time-started>=.10)active=true
        if(active && !offered && travelled>=.05 && time-lastMove in .28.. .62){
            offered=true
            val mood=d.policy?.drives?:d.mood
            if((mood?.bond?:.56)>=.50 && (mood?.fatigue?:.0)<.78)leanAt=d.clock
        }
    }
    fun step(d:DogSimulation,dt:Double){
        if(hand<0)return
        val age=d.clock-seen
        if(age>.18 || !available(d)){reset();return}
        if(!active)return
        val t=d.clock-leanAt
        nuzzle=ramp(.0,.28,t)*(1-ramp(.33,.82,t))
        val pressure=when {
            rubbing -> .88+.12*sin(travelled*32)
            last-started<.42 -> .67
            else -> .21
        }
        strength=mix(strength,max(pressure,nuzzle)*(1-ramp(.08,.18,age)),1-exp(-dt*17))
    }
}
