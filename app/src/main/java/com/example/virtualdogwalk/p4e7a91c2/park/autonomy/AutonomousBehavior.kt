package com.example.virtualdogwalk.p4e7a91c2.park.autonomy

import com.example.virtualdogwalk.p4e7a91c2.park.*

/** Intent is separate from the current motion. Investigating, for example,
 * includes approaching a landmark, stopping and then sniffing. */
enum class Intent { OBSERVE, EXPLORE, INVESTIGATE, SNIFF, RUN, JUMP, VISIT, INVITE, RETRIEVE, REST, DIRECTED }
enum class Motivation { START, OPEN_GROUND, NEW_SCENT, CURIOUS, ENERGETIC, PLATFORM, FAR,
    COMPANY, PLAYFUL, TOY, TIRED, BREAK, NO_ROUTE, USER, CATCH_UP, ZOOMIES, FOLLOW, ASIDE }

class AutonomousBehavior(
    val seed:Int,
    private val profile:BehaviorProfile=BehaviorProfile()
) {
    val drives=Drives(profile)
    private val random=DecisionRandom(seed)
    private val sense=Perception(profile,random)
    private val available=mutableMapOf<Intent,Double>()
    private var next=.0
    private var recovering=profile.initialFatigue>=profile.restAt
    private var needsLieDown=false
    private var sniffOnArrival=false
    private var lookingBack=false
    private var lastOwner:Vec?=null
    private var leaving=.0
    private var lastPlay=.0
    var intent=Intent.OBSERVE; private set
    var reason=Motivation.START; private set
    var landmark:Kind?=null; private set
    var target:Vec?=null; private set
    var decisions=0; private set

    // Horizontal head direction is only a visibility cue for voluntary
    // invitations. It must never move the dog or override a user command.
    internal var ownerForward:Vec?=null
    internal fun canInvite(d:DogSimulation):Boolean{
        val room=d.space as? IndoorSpace?:return true
        val forward=ownerForward?:return true
        val delta=(d.position-d.owner).dir()
        return delta.x*forward.x+delta.z*forward.z>=.50 && room.ownerVisible(d.position,d.owner) &&
            room.canTurn(d.position,d.yaw,(d.owner-d.position).yaw())
    }
    private var requestedBreak=false
    private var resumeRoam=false
    /** Explicit high-effort commands must not starve recovery between throws. */
    fun refuse(d:DogSimulation,cue:Cue):Boolean{
        when(cue){
            Cue.FETCH,Cue.RETRIEVE,Cue.SPRINT,Cue.INVITE,Cue.JUMP,Cue.MOUNT,Cue.EXPLORE,Cue.CHASE_TAIL -> Unit
            else -> return false
        }
        if(d.staying && (cue==Cue.MOUNT || cue==Cue.JUMP))return false
        if(drives.fatigue<profile.restAt && (!recovering || drives.fatigue<=profile.resumeAt))return false
        if(drives.fatigue>profile.lieAbove)needsLieDown=true
        requestedBreak=true
        recovering=true
        d.refusalUntil=d.clock+1.8
        return true
    }

    fun resume(now:Double) {
        resumeRoam=false
        needsLieDown=drives.fatigue>profile.lieAbove
        next=now+.68
        leaving=.0
        lastOwner=null
        set(Intent.OBSERVE,Motivation.START)
    }
    fun directed(now:Double) {
        resumeRoam=false
        next=now+1.2
        lastPlay=now
        set(Intent.DIRECTED,Motivation.USER)
    }

    private fun set(action:Intent,why:Motivation,point:Vec?=null,kind:Kind?=null){
        intent=action;reason=why;target=point;landmark=kind
        sniffOnArrival=action==Intent.INVESTIGATE
        lookingBack=action==Intent.SNIFF
    }

    /** Call after each fixed simulation tick, even in demo/manual mode.
     * Observing is read-only until the host grants control. */
    fun tick(d:DogSimulation,dt:Double,enabled:Boolean,landmarks:List<Fixture>){
        drives.update(d,dt)
        if(!enabled && d.interactiveMode && drives.fatigue>=profile.restAt){
            requestedBreak=true
            recovering=true
        }
        if(!enabled && !requestedBreak && !d.restingLow)return
        // Remember crossing the threshold even if the first decision or a
        // safe landing is still ahead and fatigue already starts decreasing.
        if(drives.fatigue>profile.lieAbove)needsLieDown=true
        if(drives.fatigue<=profile.resumeAt)needsLieDown=false
        val now=d.clock
        val distance=d.position.distance(d.owner)
        // Measure only the owner's contribution to separation. An exploring
        // dog moving away from a stationary person shouldn't recall itself.
        val receding=lastOwner?.let { distance-d.position.distance(it) }?:.0
        lastOwner=d.owner
        leaving=(leaving+receding-.30*dt).coerceIn(.0,.65)
        if(d.task==Task.RECALL && intent==Intent.VISIT)target=d.owner
        if(d.pet || d.task==Task.INVITE || d.task==Task.RELEASE)lastPlay=now
        // A user request, landing or return with a ball always completes.
        if(d.pet || d.rising || d.asking)return
        // A hand-ball session or a declined manual request can rest without
        // giving the autonomous planner permission to start exploring.
        if(!enabled){
            if(drives.fatigue<=profile.resumeAt){
                requestedBreak=false
                recovering=false
                if(d.restingLow)d.command(if(resumeRoam)Cue.EXPLORE else Cue.WAIT)
                resumeRoam=false
            }else if(needsLieDown && d.task==Task.ROAM){
                // Unlike a single sprint, a circuit has no finishing line.
                // Brake before lying down. Another command cancels the restart.
                resumeRoam=true
                d.command(Cue.WAIT)
            }else if(needsLieDown && !d.restingLow && d.speed<.01 &&
                (d.task==Task.REST || d.task==Task.GREET)){
                d.lieForRecovery()
            }
            return
        }
        val idle=d.task==Task.REST || d.restingLow
        if(intent==Intent.DIRECTED && !idle)return
        if(!idle && d.task!=Task.GREET && d.task!=Task.GO && d.task!=Task.SPRINT)return
        val companion=d.companion
        if(companion.aside && d.route.isNotEmpty() && !companion.following)return
        if(!recovering && !needsLieDown && drives.fatigue<profile.restAt &&
            (d.task==Task.REST || d.task==Task.GREET) && d.speed<.01){
            val point=companion.stepAside(d)
            if(point!=null){
                decide(d,Choice(Intent.EXPLORE,Motivation.ASIDE,1.0,point))
                return
            }
        }
        if(companion.following){
            if(!companion.walking(now) || drives.fatigue>=profile.restAt){
                d.finishFollowing()
                leaving=.0
                next=maxOf(next,now+.80)
                return
            }
            if(companion.needsPlan(d)){
                val point=companion.followTarget(d)
                if(point==null || !d.follow(point))d.finishFollowing() else target=point
            }
            return
        }
        val catching=distance>profile.catchUpRange && leaving>=.45 && !recovering
        if((distance>profile.ownerRange || catching) && now>=next){
            val why=if(distance>profile.ownerRange)Motivation.FAR else Motivation.CATCH_UP
            val separation=leaving
            leaving=.0
            decide(d,Choice(Intent.VISIT,why,1.0,d.owner),separation=separation)
            return
        }
        // Sustained walking is a social cue. Running away still uses the
        // faster catch-up rule above. A brief head bob cannot start a walk.
        if(now>=next && companion.walking(now) && companion.speed<=2.0 &&
            !recovering && drives.fatigue<profile.restAt && d.task!=Task.SPRINT){
            val point=companion.followTarget(d)
            if(point!=null){
                decide(d,Choice(Intent.VISIT,Motivation.FOLLOW,1.0,point))
                return
            }
        }
        if(d.task==Task.GO || d.task==Task.SPRINT || d.speed>.01)return
        if(sniffOnArrival && d.task==Task.GREET){
            sense.remember(d)
            d.command(Cue.SNIFF)
            set(Intent.SNIFF,Motivation.NEW_SCENT,target,landmark)
            available[Intent.SNIFF]=now+profile.cooldowns.sniff
            return
        }
        if(needsLieDown || drives.fatigue>=profile.restAt)recovering=true
        if(lookingBack && !recovering && d.task==Task.REST){
            // Finish lifting the nose and check for the owner before setting off.
            next=maxOf(next,now+.60)
            lookingBack=false
        }
        if(now<next || (d.task==Task.GREET && d.elapsed<.74))return
        if(intent==Intent.EXPLORE || intent==Intent.RUN)sense.remember(d)
        if(recovering && drives.fatigue<=profile.resumeAt){recovering=false;requestedBreak=false}
        if(recovering){
            if(intent!=Intent.REST || reason!=Motivation.TIRED)
                decide(d,Choice(Intent.REST,Motivation.TIRED,1.0))
            return
        }
        if(d.restingLow){
            // Stand up before sampling a path or consuming another draw.
            d.command(Cue.WAIT)
            return
        }
        choose(d,distance,sense.survey(d,landmarks))
    }

    // Optional, synchronous observation at the decision boundary. Never sample
    // the scene or the random stream a second time for inspection.
    internal enum class Block { GROUND, SCENT, HAS_SCENT, LANE, DECK, BALL, FATIGUE, NEAR, FAR, COOLDOWN, ZERO, VIEW }
    internal class Candidate(val action:Intent,val weight:Double,val blocked:Block?,
                             val remaining:Double,val repeated:Boolean)
    internal class Decision(val choice:Choice,val options:List<Candidate>,val draw:Double?,
                            val distance:Double,val leaving:Double,val accepted:Boolean)
    internal var onDecision:((Decision)->Unit)?=null

    internal data class Choice(val action:Intent,val why:Motivation,val weight:Double,
                              val point:Vec?=null,val kind:Kind?=null,val via:Vec?=null)
    private fun choose(d:DogSimulation,distance:Double,view:Options) {
        val rows=if(onDecision!=null)mutableListOf<Candidate>() else null
        val list=mutableListOf<Choice>()
        val w=profile.weights
        val e=drives.excitement
        val f=drives.fatigue
        val c=drives.curiosity
        val b=drives.bond
        val energy=(1-f)*(1-f)
        fun add(a:Intent,why:Motivation,weight:Double,point:Vec?=null,kind:Kind?=null,block:Block?=null){
            var until=available[a]?:.0
            if(a==Intent.INVESTIGATE)until=maxOf(until,available[Intent.SNIFF]?:.0)
            val remaining=(until-d.clock).coerceAtLeast(.0)
            val excluded=block ?: when {
                remaining>0 -> Block.COOLDOWN
                weight<=0 -> Block.ZERO
                else -> null
            }
            val repeated=a==intent
            val final=if(excluded!=null).0 else weight*(if(repeated).15 else 1.0)
            rows?.add(Candidate(a,final,excluded,remaining,repeated))
            if(excluded==null)list+=Choice(a,why,final,point,kind)
        }
        add(Intent.EXPLORE,Motivation.OPEN_GROUND,w.explore*(.38+1.2*c)*(1-.55*f),view.walk,
            block=if(view.walk==null)Block.GROUND else null)
        add(Intent.INVESTIGATE,Motivation.NEW_SCENT,w.sniff*(.28+1.9*c*c),view.scent?.point,
            view.scent?.kind,if(view.scent==null)Block.SCENT else null)
        add(Intent.SNIFF,Motivation.CURIOUS,w.sniff*(.08+.78*c*c),
            block=if(view.scent!=null)Block.HAS_SCENT else null)
        val burst=e>=profile.burstExcitement && f<profile.burstFatigueLimit
        add(Intent.RUN,Motivation.ENERGETIC,w.run*(.22+3*e*e)*energy*(if(burst)1.65 else 1.0),view.lane,
            block=if(f>=.58)Block.FATIGUE else if(view.lane==null)Block.LANE else null)
        add(Intent.JUMP,Motivation.PLATFORM,w.jump*(.32+c+e)*energy,view.deck,
            block=if(f>=.54)Block.FATIGUE else if(view.deck==null)Block.DECK else null)
        add(Intent.RETRIEVE,Motivation.TOY,w.retrieve*(.4+e)*(1-f),view.toy,
            block=if(f>=.68)Block.FATIGUE else if(view.toy==null)Block.BALL else null)
        val separation=distance/profile.ownerRange
        add(Intent.VISIT,Motivation.COMPANY,w.visit*(.20+b)*(.16+3.8*separation*separation),d.owner,
            block=if(distance<=1.65)Block.NEAR else null)
        val waiting=ramp(profile.inviteAfter,profile.inviteAfter+12.0,d.clock-lastPlay)
        add(Intent.INVITE,Motivation.PLAYFUL,w.invite*(.28+e)*(1+1.5*b)*(1+1.6*waiting),d.owner,
            block=when{
                distance>1.65 -> Block.FAR
                f>=.65 -> Block.FATIGUE
                !canInvite(d) -> Block.VIEW
                else -> null
            })
        add(Intent.REST,Motivation.BREAK,w.rest*(.09+2.35*f*f+.24*(1-e)))
        if(list.isEmpty())return decide(d,Choice(Intent.REST,Motivation.NO_ROUTE,1.0),rows)
        val draw=random.unit()
        var sample=draw*list.sumOf { it.weight }
        var selected=list.last()
        for(option in list){
            sample-=option.weight
            if(sample<0){
                selected=option
                if(option.action==Intent.RUN && burst){
                    val arc=sense.bend(d,option.point!!)
                    if(arc!=null)selected=option.copy(why=Motivation.ZOOMIES,point=arc.end,via=arc.pivot)
                }
                break
            }
        }
        decide(d,selected,rows,draw)
    }
    private fun decide(d:DogSimulation,c:Choice,rows:List<Candidate>?=null,
                       draw:Double?=null,separation:Double=leaving){
        decisions++
        val now=d.clock
        val cd=profile.cooldowns
        val delay=when(c.action){
            Intent.SNIFF,Intent.INVESTIGATE -> cd.sniff
            Intent.RUN -> cd.run
            Intent.JUMP -> cd.jump
            Intent.VISIT -> cd.visit
            Intent.RETRIEVE -> cd.retrieve
            Intent.INVITE -> cd.invite
            else -> .0
        }
        available[c.action]=now+delay
        val accepted=when(c.action){
            Intent.EXPLORE,Intent.INVESTIGATE -> d.goExploring(c.point!!,c.action==Intent.INVESTIGATE)
            Intent.SNIFF -> d.command(Cue.SNIFF)
            Intent.RUN -> if(c.via!=null)d.sprintVia(c.via,c.point!!) else d.command(Cue.SPRINT,c.point)
            Intent.VISIT -> if(c.why==Motivation.FOLLOW)d.follow(c.point!!) else d.command(Cue.CALL)
            Intent.INVITE -> d.command(Cue.INVITE)
            Intent.RETRIEVE -> d.command(Cue.RETRIEVE)
            Intent.JUMP -> d.command(Cue.JUMP)
            Intent.REST -> if(c.why==Motivation.TIRED && needsLieDown)d.lieForRecovery() else d.command(Cue.WAIT)
            else -> d.command(Cue.WAIT)
        }
        onDecision?.invoke(Decision(c,rows.orEmpty(),draw,d.position.distance(d.owner),separation,accepted))
        if(!accepted){
            if(!d.asking)d.command(Cue.WAIT)
            set(Intent.REST,Motivation.NO_ROUTE)
            next=now+1.8
            return
        }
        if(c.why==Motivation.ASIDE)d.companion.markAside(now)
        set(c.action,c.why,c.point,c.kind)
        next=now+when(c.action){
            Intent.REST -> if(recovering).0 else 1.9+random.unit()*2.6
            else -> .85+random.unit()*.75
        }
    }
}
