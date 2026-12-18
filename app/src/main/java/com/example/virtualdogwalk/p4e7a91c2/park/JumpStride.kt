package com.example.virtualdogwalk.p4e7a91c2.park

import kotlin.math.*

/** The root follows the pelvis. Phase 0 is hind push / forward transfer,
 * 1 is first forefoot contact. Hind contact comes after 1 on both paths. */
internal class JumpStride(val up:Boolean,time:Double,load:Double,flight:Double) {
    val phase=(time-load)/flight
    val air=phase.coerceIn(.0,1.0)
    val land=time-load-flight
    val shift=ramp(load*.61,load,time)
    val settle=ramp(.0,.15,land)
    val preload=ramp(.0,load*.56,time)*(1-ramp(load*.56,load+.045,time))
    val push=if(up)ramp(load*.52,load+.045,time)*(1-ramp(.0,.49,air)) else .0
    val reach=ramp(.48,.91,air)*(1-ramp(.0,.143,land))
    val absorb=ramp(-.018,.076,land)*(1-ramp(.076,.294,land))
    val hipCatch=ramp(.073,.151,land)*(1-ramp(.151,.305,land))
    val support=ramp(-.058,.026,land)-ramp(.026,.126,land)
    // On ascent the shoulders lead the thrust. On descent the dog looks
    // over the edge and tips forward while the hind paws still support it.
    val incline=if(up)
        .062*preload-.76*ramp(-.34,.07,phase)*(1-ramp(.10,.76,phase))+.119*reach
    else
        (.15*ramp(-.44,.16,phase)+.68*ramp(.16,.65,phase))*(1-ramp(.66,1.21,phase))
    val compression=if(up).055*preload+.014*absorb+.029*hipCatch else
        .015*ramp(-.44,.10,phase)*(1-ramp(.20,.49,phase))+.014*absorb+.029*hipCatch
    val travel=mix(air,ease(air),if(up).18 else .44)
    fun advance(distance:Double)=travel*(distance-.126)+.046*shift+.08*settle

    fun height(h:Double):Double {
        if(!up)return h*(1-ramp(.49,1.15,phase))
        val clearance=min(.026,h*.10)
        // Most of the upward impulse has already gone into lifting the
        // shoulders by the time the pelvis passes the edge.
        val apex=.72
        val t=air/apex
        return if(t<1) (h+clearance)*t*(2-t)
               else h+clearance*(1-((air-apex)/(1-apex)).pow(2))
    }
}
