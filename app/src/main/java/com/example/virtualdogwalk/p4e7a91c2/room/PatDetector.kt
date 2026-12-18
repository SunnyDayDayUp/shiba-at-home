package com.example.virtualdogwalk.p4e7a91c2.room

import com.example.virtualdogwalk.p4e7a91c2.park.*
import kotlin.math.*

/** One detector per hand. Distances are in stage metres, times in seconds.
 * Track two local minima followed by a rebound, not two low video frames. */
internal class PatDetector {
    private var last=-1.0
    private var highest=.0
    private var highAt=.0
    private var low:P3?=null
    private var lowAt=.0
    private var first:Vec?=null
    private var firstAt=.0
    private var cooldown=.0
    private var surface=Double.NaN
    val awaitingSecond get()=first!=null
    val descending get()=low!=null

    fun reset(){
        first=null;low=null;highest=.0;last=-1.0
    }
    fun sample(now:Double,level:Double,palm:P3?):Vec?{
        if(now-last>.24 || now<=last)reset()
        if(palm==null)return null
        if(abs(level-surface)>.055)reset()
        surface=level
        if(now<cooldown || !palm.x.isFinite() || !palm.z.isFinite() ||
            palm.y-level !in -.065.. .64){
            reset()
            return null
        }
        last=now
        if(now-firstAt>1.16)first=null
        val y=palm.y-level
        val bottom=low
        if(bottom==null){
            if(y>=highest || now-highAt>.42){highest=y;highAt=now}
            if(y<=.30 && highest-y>=.042){
                low=palm;lowAt=now
            }
            return null
        }
        if(now-highAt>.72 || palm.flat().distance(bottom.flat())>.16){
            reset()
            return null
        }
        if(palm.y<bottom.y){low=palm;lowAt=now}
        if(palm.y-bottom.y<.024)return null
        val at=bottom.flat()
        low=null;highest=y;highAt=now
        val prior=first
        if(prior!=null && lowAt-firstAt in .14..1.08 && prior.distance(at)<=.24){
            cooldown=now+1.25
            reset()
            return (prior+at)*.5
        }
        first=at;firstAt=lowAt
        return null
    }

    companion object {
        // Winding reverses between hands. Check both palm orientation
        // and finger extension to exclude a closed fist or a waving hand.
        fun openDown(left:Boolean,wrist:P3,index:P3,little:P3,tip:P3):Boolean{
            val normal=(index-wrist).cross(little-wrist).unit()
            return normal.y*(if(left)1 else -1)>.30 && (tip-wrist).length()>.090 &&
                abs(tip.y-wrist.y)<.14
        }
    }
}
