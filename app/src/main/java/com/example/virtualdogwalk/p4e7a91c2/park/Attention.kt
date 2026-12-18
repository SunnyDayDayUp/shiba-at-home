package com.example.virtualdogwalk.p4e7a91c2.park

import kotlin.math.*

/** Time-dependent head/ear responses. Target selection is deterministic so a
 * replay produces identical poses at different display rates. All angles in rad. */
internal class Attention {
    var yaw=.0; private set
    var pitch=.0; private set
    var tilt=.0; private set
    var ears=.0; private set
    var listen=.0; private set
    var sniff=.0; private set
    var sweep=.0; private set
    var bow=.0; private set
    var flinch=.0; private set
    var slump=.0; private set
    var pinned=.0; private set
    var lids=.0; private set
    var relaxed=.0; private set
    var squint=.0; private set
    var focus=.0; private set
    var restEase=.0;private set
    private var avert=1.0
    private var lastSniff=-10.0
    private var index=0
    private var next=.85
    private var target=.0
    private var height=.0
    private var start=.0
    private var priorTask=Task.REST
    private val gazeTable=doubleArrayOf(.46,.0,-.56,-.18,.0,.28,-.39,.0)
    private val holds=doubleArrayOf(1.12,1.63,1.37,.72,1.82,1.06,1.49,2.14)
    private val elevations=doubleArrayOf(.13,-.19,-.016,.18,-.146,-.075,.027,-.10)

    fun advance(d:DogSimulation,dt:Double){
        val t=d.clock
        val a=d.elapsed
        fun approach(value:Double,to:Double,rate:Double)=mix(value,to,1-exp(-dt*rate))
        val delta=d.owner-d.position
        val owner=wrap(delta.yaw()-d.yaw)
        val hand=if(delta.length()<.05) .0 else owner.coerceIn(-.73,.73)
        val stunned=d.task==Task.DAZED
        val idle=(d.task==Task.REST || d.restingLow) && !d.pet
        val fatigue=d.mood?.fatigue?:if(d.restingLow)d.policy?.drives?.fatigue?:.0 else .0
        val tired=if(idle)ramp(.31,.83,fatigue)*ramp(.18,1.07,a) else .0
        restEase=approach(restEase,tired,if(idle)4.2 else 14.0)
        if(stunned && priorTask!=Task.DAZED)avert=if(hand>=.0)-1.0 else 1.0
        val age=d.swatAge
        val active=age>=.0
        val startle=if(active)ramp(.0,.075,age)*(1-ramp(.095,.39,age)) else .0
        val hold=if(stunned)ramp(.05,.57,a)*(1-ramp(2.68,3.59,a)) else .0
        // Ear and eyelid motion is independent of the jaw and landing path.
        val fold=if(active)ramp(.0,.105,age)*(if(stunned)
            (1-.55*ramp(.47,1.64,a))*(1-ramp(2.54,3.41,a)) else 1.0) else .0
        val blink=if(active)ramp(.0,.059,age)*(1-ramp(.12,.31,age)) else .0
        val slowBlink=if(stunned)ramp(1.99,2.17,a)*(1-ramp(2.38,2.89,a)) else .0
        flinch=approach(flinch,if(stunned)startle else .0,48.0)
        slump=approach(slump,hold,if(stunned)17.0 else 11.0)
        pinned=approach(pinned,fold,if(active)29.0 else 12.0)
        val narrow=if(stunned).38*ramp(.09,.28,a)*(1-ramp(2.91,3.57,a)) else .0
        val droop=restEase*(.31+.36*ramp(.84,1.25,a)*(1-ramp(1.45,2.04,a)))
        lids=approach(lids,max(max(blink,droop),max(narrow,.94*slowBlink)),40.0)
        val greet=d.caress.active || d.task==Task.GREET || d.task==Task.SETTLE || d.task==Task.SIT
        val reach=d.task==Task.SNIFF
        val hunt=d.task==Task.FETCH
        val pet=d.pet && greet
        if(priorTask!=d.task) {
            if(priorTask==Task.SNIFF && idle)lastSniff=t
            start=t
            if(idle){target=hand*.54;height=-.105;next=t+.84}
            priorTask=d.task
        }
        if(idle && t>=next){
            val k=index%holds.size
            target=if(gazeTable[k]==.0)hand*.87 else gazeTable[k]
            height=elevations[k]
            start=t
            next=t+holds[k]
            index++
        }
        val since=t-start
        val perk=exp(-((since-.083)/.075).pow(2))
        listen=approach(listen,perk,31.0)
        val contact=d.caress
        val stroke=if(contact.active)contact.strength else if(pet)ramp(.08,.51,a)*(1-ramp(1.93,2.64,a)) else .0
        // PECO g0wzS67PEvI: ears fan sideways while anticipating contact.
        // The eyes narrow further as the dog lifts its nose into each rub.
        val fan=if(contact.active)stroke else if(pet)ramp(.0,.37,a)*(1-ramp(2.10,2.66,a)) else .0
        val softness=if(contact.active)stroke else if(pet)ramp(.12,.53,a)*(1-ramp(1.96,2.48,a)) else .0
        val rub=if(contact.active)stroke else ramp(.19,.70,a)*(1-ramp(.90,1.25,a))+.87*ramp(1.27,1.73,a)*(1-ramp(1.85,2.25,a))
        relaxed=approach(relaxed,fan,if(pet)19.0 else 14.0)
        squint=approach(squint,softness*(.58+.42*rub),if(pet)22.0 else 19.0)
        bow=approach(bow,stroke*(.41+.59*rub),10.0)
        val level=if(reach)ramp(.09,.65,a)*(1-ramp(2.11,2.69,a)) else .0
        val toy=d.ball
        // A dropped toy is a solid object. Don't lower the snout into it.
        val near=toy!=null && !d.carrying && toy.distance(d.position)<.67
        sniff=approach(sniff,level*(if(near).67 else 1.0),if(level>sniff)27.0 else 17.0)
        // Two uneven passes over the patch, with a small recheck at the end.
        sweep=sniff*(.23*ramp(.13,.61,a)-.47*ramp(.72,1.27,a)+
            .33*ramp(1.53,2.03,a)-.085*ramp(2.12,2.36,a)+.024*sin(17*a))
        var y=.0
        var p=.0
        var r=.0
        when {
            stunned -> {
                // Briefly avert the muzzle, then fix the gaze. Look up
                // slightly before the ears and body return to neutral.
                // Turn away first. The muzzle returns while the eyes are
                // still shut, then the dog peers back towards the person.
                val avoid=ramp(.015,.42,a)*(1-ramp(1.19,2.18,a))
                y=avert*(.26*startle+.96*avoid+.17*hold)+hand*.58*ramp(2.57,3.50,a)
                p=.22*startle+.185*hold-.15*ramp(1.58,2.32,a)+.12*ramp(3.05,3.64,a)
                r=avert*(.14*avoid-.115*hold-.08*slowBlink)
            }
            d.asking && toy!=null -> {
                val check=ramp(.43,.74,d.helpAge)*(1-ramp(1.52,1.86,d.helpAge))
                y=mix(wrap((toy-d.position).yaw()-d.yaw).coerceIn(-.91,.91),hand,check)
                p=mix(.23,-.32,check)
                r=.14*check
            }
            d.offering -> {
                y=hand+.065*sin(4*d.offerAge)
                p=-.22-.08*sin(3*d.offerAge)
                r=.08*sin(3*d.offerAge)
            }
            t<d.refusalUntil && !pet && (idle || d.task==Task.GREET) -> {
                val age=1.8-(d.refusalUntil-t)
                val glance=ramp(.18,.57,age)*(1-ramp(.97,1.59,age))
                val towards=if(toy!=null)wrap((toy-d.position).yaw()-d.yaw).coerceIn(-.78,.78) else .0
                y=mix(towards,hand,glance)
                p=mix(.21,-.14,glance)
                r=-.09*glance
            }
            d.watchingToy && toy!=null && !pet -> {
                val to=toy-d.position
                y=wrap(to.yaw()-d.yaw).coerceIn(-.78,.78)
                p=atan2(.42-d.ballY,max(.30,to.length())).coerceIn(-.41,.47)
            }
            idle -> {
                val look=ramp(.0,.32,t-lastSniff)*(1-ramp(.62,1.05,t-lastSniff))
                y=mix(target,owner.coerceIn(-1.12,1.12),look)*(1-.76*restEase)
                p=mix(height-.09*look,.26+.034*sin(2.0*a),restEase)
                r=.057*sin(index*3.72)*ramp(.1,.46,since)*(1-restEase)
            }
            greet -> {
                y=hand*.78
                p=-.16-stroke*(.024+.167*rub)
                r=stroke*(.082+.054*sin(a*3.8))*(if(hand<0)-1 else 1)
                if(contact.active){
                    y=mix(y,contact.side*.40,stroke)
                    p-=.16*contact.nuzzle
                    r+=contact.side*(.14*stroke+.12*contact.nuzzle)
                }
                if(d.task==Task.SIT){
                    // Small glances without turning the planted shoulders.
                    y+=.14*sin(1.37*t)*(1-stroke)
                    p+=.048*sin(2.1*t)*(1-stroke)
                }else if(d.task==Task.SETTLE){
                    p+=.49*(d.lyingChest-d.lyingHip)+.066*d.lyingHip*sin(1.75*t)
                    r+=.057*sin(2.2*t)*(1-stroke)
                }else if(near && !pet){
                    val check=ramp(.0,.23,a)*(1-ramp(.34,.73,a))
                    p+=.57*check
                    y=mix(y,wrap((toy!!-d.position).yaw()-d.yaw).coerceIn(-.46,.46),check)
                }
            }
            d.task==Task.INVITE -> {
                y=hand
                p=-.08-.22*ramp(.25,.85,a)*(1-ramp(1.76,2.44,a))
                r=.115*ramp(.50,.89,a)*(1-ramp(1.04,1.40,a))-.075*ramp(1.45,1.73,a)*(1-ramp(1.89,2.30,a))
            }
            d.task==Task.GO && d.investigating -> {
                val remaining=d.route.lastOrNull()?.distance(d.position)?:.0
                p=.46*ramp(1.18,.10,remaining)
            }
            d.task==Task.SPRINT && d.route.size>1 -> {
                val corner=d.route.first()
                y=wrap((d.route[1]-corner).yaw()-d.yaw).coerceIn(-.85,.85)*
                    ramp(1.67,.52,corner.distance(d.position))
            }
            d.staying -> {
                y=hand*ramp(.65,.98,a)
                p=-.055
            }
            hunt && toy!=null -> {
                val to=toy-d.position
                y=wrap(to.yaw()-d.yaw).coerceIn(-.78,.78)
                p=atan2(.42-d.ballY,max(.30,to.length())).coerceIn(-.41,.47)
            }
            d.task==Task.RECALL || d.task==Task.RETURN -> {
                y=hand
                p=-(if(d.task==Task.RECALL).24 else .085)*ramp(2.3,.7,delta.length())
            }
            d.task==Task.PICK -> p=.46*(1-ramp(.0,.31,a))
            d.task==Task.RELEASE -> p=.14*ramp(.0,.31,a)
            d.task==Task.ROAM -> {
                val corner=d.route.getOrNull(1)
                if(corner!=null)y=wrap((corner-d.position).yaw()-d.yaw).coerceIn(-.35,.35)*
                    ramp(1.58,.23,d.position.distance(d.route.first()))
                p=.035+.048*sin(2.2*t)
            }
        }
        // The eyes and head acquire a target before the shoulder girdle rotates.
        val steering=(d.turnGoal*.69+d.motion.speedOfTurn*.068).coerceIn(-.81,.81)
        val steerWeight=ramp(.04,.68,abs(d.turnGoal)+abs(d.motion.speedOfTurn)*.12)
        yaw=approach(yaw,mix(y,steering,steerWeight)* (1-sniff),if(idle)10.0 else 16.0)
        pitch=approach(pitch,p,if(hunt)14.0 else 9.3)
        tilt=approach(tilt,r,7.6)
        ears=approach(ears,if(pet)-.27*stroke else if(hunt).10 else -.24*restEase,12.0)
        focus=approach(focus,if(idle).0 else 1.0,11.0)
    }
}
