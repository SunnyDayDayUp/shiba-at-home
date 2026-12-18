package com.example.virtualdogwalk.p4e7a91c2.park.autonomy

import com.example.virtualdogwalk.p4e7a91c2.park.*
import kotlin.math.exp

/** Tuning for a single dog. Distances in metres, time in simulation seconds,
 * drives in [0,1]. No UI, wall clock, platform SDK or renderer dependencies. */
data class BehaviorProfile(
    val initialExcitement:Double=.52,
    val initialFatigue:Double=.12,
    val initialCuriosity:Double=.74,
    val initialBond:Double=.56,
    val activityCost:Double=.047,    // fatigue per metre at a trot
    val recovery:Double=.092,       // per second at rest
    val interestRate:Double=.026,
    val petBondRate:Double=.046,
    val restAt:Double=.78,
    val resumeAt:Double=.33,
    val lieAbove:Double=.90,
    val ownerRange:Double=8.0,
    val sniffRange:Double=4.8,
    val toyRange:Double=6.0,
    val platformRange:Double=4.8,
    val memorySeconds:Double=26.0,
    val catchUpRange:Double=4.6,
    val inviteAfter:Double=9.0,
    val burstExcitement:Double=.63,
    val burstFatigueLimit:Double=.35,
    val compactSpace:Boolean=false,
    val weights:Weights=Weights(),
    val cooldowns:Cooldowns=Cooldowns()
) {
    data class Weights(val explore:Double=1.0,val sniff:Double=1.25,val run:Double=.91,
                       val jump:Double=.86,val visit:Double=1.0,val invite:Double=1.15,
                       val retrieve:Double=2.8,val rest:Double=1.0)
    data class Cooldowns(val sniff:Double=5.0,val run:Double=10.0,val jump:Double=21.0,
                         val visit:Double=5.0,val invite:Double=13.0,val retrieve:Double=17.0)
    init {
        require(listOf(initialExcitement,initialFatigue,initialCuriosity,initialBond).all { it in .0..1.0 })
        require(resumeAt>=.0 && restAt<=1 && resumeAt<restAt && recovery>0 && ownerRange>1.5)
        require(lieAbove in .0..1.0)
        require(activityCost>=0 && interestRate>=0 && petBondRate>=0 && memorySeconds>=0)
        require(catchUpRange>0 && inviteAfter>=0 && burstExcitement in .0..1.0 && burstFatigueLimit in .0..1.0)
    }
}

/** One private stream per session. Only consume it when planning a new action. */
internal class DecisionRandom(seed:Int) {
    private var state=seed
    init { require(seed>0); repeat(4){unit()} }
    fun unit():Double {
        var v=state
        v=v xor (v shl 13)
        v=v xor (v ushr 17)
        state=v xor (v shl 5)
        return (state ushr 1)/2147483648.0
    }
}

class Drives(private val p:BehaviorProfile) {
    var excitement=p.initialExcitement; private set
    var fatigue=p.initialFatigue; private set
    var curiosity=p.initialCuriosity; private set
    var bond=p.initialBond; private set
    private var previous=Task.REST

    internal fun update(d:DogSimulation,dt:Double) {
        val t=d.task
        val active=t==Task.SPRINT || t==Task.FETCH || t==Task.INVITE
        val sniff=t==Task.SNIFF
        val touch=d.pet
        val near=d.position.distance(d.owner)<1.8
        // Apply events when they actually start, including deferred requests.
        if(previous!=t)when(t){
            Task.UP -> {fatigue+=.135;excitement+=.115}
            Task.DOWN -> fatigue+=.045
            Task.FETCH, Task.INVITE -> excitement+=.15
            Task.RELEASE -> if(near)bond+=.045
            Task.DAZED -> {bond-=.14;excitement*=.32}
            else -> Unit
        }
        previous=t
        // Hand throws are measured in stage metres, regardless of the
        // dog's scale. Charge the outbound and return legs by that same
        // distance, retaining the extra exertion of a fast gait.
        val metresPerUnit=if(t==Task.FETCH || t==Task.RETURN)(d.space as? IndoorSpace)?.scale?:1.0 else 1.0
        val effort=p.activityCost*d.speed*metresPerUnit*(1+.23*(d.speed-2).coerceAtLeast(.0))
        val recovery=when {
            d.speed>.08 || d.airborne || active -> .0
            t==Task.REST || d.restingLow || touch -> p.recovery
            sniff -> p.recovery*.24
            else -> p.recovery*.42
        }
        fatigue=(fatigue+dt*(effort-recovery)).coerceIn(.0,1.0)
        val aim=when {
            active || d.airborne -> .96
            t==Task.DAZED -> .05
            touch -> .76
            sniff -> .30
            d.speed>.2 -> .65
            else -> .33
        }
        excitement+=(aim*(1-.53*fatigue)-excitement)*(1-exp(-dt*(if(active || touch).95 else .38)))
        excitement=excitement.coerceIn(.0,1.0)
        val interest=when {
            sniff -> -.19
            t==Task.PICK -> -.09
            else -> p.interestRate*(if(d.speed>.15)1.45 else 1.0)
        }
        curiosity=(curiosity+interest*dt).coerceIn(.0,1.0)
        // Passive proximity tends to a modest baseline. Deliberate contact
        // has a much stronger effect and survives trips away from the owner.
        val change=when {
            d.caress.active && !d.caress.rewarding -> .0
            touch -> p.petBondRate
            near -> (.72-bond)*.045
            else -> (p.initialBond-bond)*.008
        }
        bond=(bond+dt*change).coerceIn(.0,1.0)
    }
}
