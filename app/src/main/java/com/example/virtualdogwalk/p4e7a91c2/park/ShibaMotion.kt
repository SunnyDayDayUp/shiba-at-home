package com.example.virtualdogwalk.p4e7a91c2.park

import kotlin.math.*

/** One continuous pose stream. The stride oscillator survives changes of
 * intent; the same sampled head transform drives the skin and the toy. */
internal class ShibaMotion {
    val pose=ShibaPose()
    val paws=listOf(Footwork(14,true,1.0,pose),Footwork(19,true,-1.0,pose),
        Footwork(29,false,1.0,pose),Footwork(33,false,-1.0,pose))
    private var cycle=.72
    private val gait=RunStride()
    private var wag=.0
    private var effort=.0
    private var excitement=.0
    private var acceleration=.0
    private var previous=.0
    private val attention=Attention()
    private var bank=.0
    private var alert=.0
    private var stride=.0
    private var curve=.0
    private var breath=.0
    private var lastYaw=.0
    var speedOfTurn=.0;private set
    val socket get()=pose.socket
    val lids get()=attention.lids
    private var curl=.0
    private var snap=.0
    private var inhale=.0
    private var sneeze=.0
    val squint get()=max(attention.squint*(1-attention.pinned),sneeze)
    private var gallop=.0
    val sprinting get()=gait.chase>.5 && previous>1.32
    private var fatigue=.0

    fun sample(d:DogSimulation,dt:Double) {
        val t=d.clock
        val time=d.elapsed
        val speed=d.speed
        val moving=ramp(.01,.73,speed)
        val turning=wrap(d.yaw-lastYaw)/dt
        lastYaw=d.yaw
        fun smooth(v:Double,target:Double,rate:Double)=mix(v,target,1-exp(-dt*rate))
        // Ease out on interruption, including a recall in mid-spin.
        val chasing=d.task==Task.CHASE_TAIL
        val tickle=d.task==Task.SNEEZE
        curl=smooth(curl,if(chasing)Tricks.chase(time) else .0,17.0)
        snap=smooth(snap,if(chasing)Tricks.snap(time) else .0,26.0)
        inhale=smooth(inhale,if(tickle)Tricks.inhale(time) else .0,26.0)
        sneeze=smooth(sneeze,if(tickle)Tricks.sneeze(time) else .0,36.0)
        speedOfTurn=smooth(speedOfTurn,turning,21.0)
        val omega=speedOfTurn
        val pivot=ramp(.23,2.2,abs(omega))
        val trot=ramp(.43,1.22,speed)
        attention.advance(d,dt)
        val sniff=attention.sniff
        val seat=d.seated
        val fore=d.lyingChest
        val haunch=d.lyingHip
        val bow=attention.bow*(1-.94*fore)
        val recoil=attention.flinch
        val quiet=attention.slump
        val pin=attention.pinned
        val soft=attention.relaxed*(1-pin)
        val restEase=attention.restEase
        val hz=max(1.28+speed*.713,1.27+abs(omega)*.32).coerceAtMost(3.34)
        cycle+=dt*hz
        gait.advance(d,dt,cycle,hz,omega,trot)
        gallop=smooth(gallop,gait.chase*ramp(.94,2.57,speed),16.0)
        val bound=gallop
        val dash=bound*ramp(2.78,3.9,speed)
        val s=cycle*2*PI
        // Compression is centred over diagonal support. At a gallop
        // the pelvis rises as the forequarters take the load.
        val phase=gait.cycle*2*PI
        val sideBeat=mix(sin(s),sin(phase),gait.weight)
        val shoulderBeat=mix(cos(s),cos(phase),gait.weight)
        val nod=-cos(2*phase-2.31)
        val stridePulse=mix(nod,1.38*cos(phase+.52),bound)
        val inviting=d.task==Task.INVITE
        val greeting=d.task==Task.SIT || d.task==Task.GREET || inviting || d.pet
        // A play bow lowers the forequarters with planted feet and a high tail.
        val offer=if(inviting)ramp(.32,.83,time)*(1-ramp(1.92,2.47,time))*
            (1-.28*ramp(.93,1.24,time)*(1-ramp(1.30,1.67,time))) else .0
        val picking=d.task==Task.PICK
        val release=d.task==Task.RELEASE
        val returning=d.task==Task.RETURN
        val jump=d.airborne
        val up=d.task==Task.UP
        val perch=d.task==Task.PERCH
        val pickup=if(picking||release)ramp(.025,.458,time)*(1-ramp(.585,1.025,time)) else .0
        val down=max(pickup,sniff)
        val awake=1-down
        val bite=if(picking)ramp(.085,.37,time) else if(release)1-ramp(.66,.97,time) else if(returning)1.0 else .0
        val spread=when{
            picking -> 1-ramp(.43,.54,time)
            release -> ramp(.50,.61,time)
            else -> .0
        }
        val carried=if(returning)1.0 else if(picking)ramp(.585,1.025,time) else if(release)1-ramp(.0,.458,time) else .0
        val strideSpeed=if(jump)0.0 else speed
        acceleration=smooth(acceleration,((strideSpeed-previous)/dt).coerceIn(-7.0,6.0),14.0)
        previous=strideSpeed
        effort=smooth(effort,if(jump).0 else moving,11.0)
        stride=smooth(stride,if(jump).0 else trot,12.0)
        fatigue=smooth(fatigue,stride,if(stride>fatigue)1.42 else .58)
        excitement=smooth(excitement,if(greeting)1.0 else if(perch).45 else .0,if(greeting)7.0 else 5.0)
        alert=smooth(alert,if(d.pet && greeting)1.0 else .0,7.0)
        curve=smooth(curve,(omega*.062).coerceIn(-.224,.224),11.0)
        bank=smooth(bank,(-omega*(.019+.041*speed)).coerceIn(-.26,.26),10.0)
        val mood=d.mood
        val tailRate=if(mood==null)1.0 else .76+.55*mood.excitement
        val breathRate=if(mood==null)1.0 else 1+.33*mood.fatigue+.53*restEase
        wag+=dt*2*PI*tailRate*(.43+1.77*excitement+1.32*effort+.31*pivot+.53*bow+.11*sin(t*2.41))
        breath+=dt*2*PI*breathRate*(.54+2.06*excitement+.89*effort+.85*fatigue)

        val leap=if(jump)d.jumpStride else null
        val air=leap?.air?:.0
        val preload=leap?.preload?:.0
        val push=leap?.push?:.0
        val reach=leap?.reach?:.0
        val absorb=leap?.absorb?:.0
        val hipCatch=leap?.hipCatch?:.0
        val loadSide=(leap?.support?:.0)*d.lead
        val compress=leap?.compression?:.0
        val incline=(leap?.incline?:.0)+.093*absorb-.058*hipCatch+.73*(fore-haunch)+.056*haunch
        val scan=if(perch)ramp(1.52,2.22,time) else if(d.task==Task.DOWN)1-ramp(.25,.81,air) else .0
        val anticipate=if(up && d.mount) (if(d.owner.x>d.position.x)-1 else 1)*ramp(.34,.89,air)
            else if(perch && d.mount)sign(d.deckAngle(.98))*(1-ramp(.0,.42,time)) else .0
        val bodyYaw=mix(curve*awake+.127*anticipate+.118*quiet*attention.yaw,-.56-.41*snap,curl)
        val headAim=mix(attention.yaw*awake+attention.sweep+.35*anticipate,-2.13-.56*snap,curl)
        val lift=effort*(.004+.011*stride)*stridePulse+.004*pivot*sin(2*s)
        val lean=soft*attention.tilt
        val sway=-.015*recoil+(.005*effort*sideBeat+.006*excitement*sin(wag)+.009*pivot*sin(s)-.058*bank-
            .054*curve-.009*loadSide+.079*lean+.008*offer*sin(5*time))*awake+.012*attention.sweep
        val dz=-.040*offer-.028*recoil-.014*quiet+.032*down+awake*(.0035*acceleration-(if(up).035 else .004)*preload+.032*push+.026*reach+.014*absorb+.013*stride*sin(phase)*bound-.021*bow)
        // The folded limbs already lower the chest to the floor.
        val standingEase=restEase*(1-fore)
        val dy=-.027*sneeze+.007*inhale-.038*recoil-.022*quiet-.009*standingEase+mix((.0018+.0017*standingEase)*sin(breath)-.009*effort-.010*stride-.014*pivot+lift-.0024*abs(acceleration)-compress-.012*bow,-.0248,down)
        val crouch=.024*dash*cos(phase-.66)+.010*acceleration+.133*bound*cos(phase-.28)+.012*stride*nod+.045*bow
        val spinePitch=.15*sneeze-.06*inhale+.41*offer-.037*dash*cos(phase+.43)+.063*quiet+.05*recoil-.007*acceleration+.119*bound*cos(phase+.34)-.008*effort*nod+.09*bow
        val rollAngle=(bank+.041*loadSide-.31*lean)*awake
        val hipTurn=(-bodyYaw*.84+.043*effort*sideBeat+.04*excitement*sin(wag)) * awake
        val hip=turn(hipTurn)*roll(.037*effort*sideBeat*awake)*pitch(mix(crouch+incline*.63,.045,down)-.64*seat)
        pose.put(1,hip,pose.rest[1]+P3(sway+.012*haunch-.047*curl,mix(dy-.151*haunch,-.210,seat),dz-.027*fore+.074*seat))
        pose.put(2,turn(-bodyYaw*.03+.13*curl)*roll(rollAngle*.45)*pitch(mix(spinePitch+incline,.22,down)-1.04*seat))
        val chest=turn(bodyYaw*.88+.051*effort*awake*shoulderBeat+.123*attention.sweep)*roll(rollAngle)*pitch(mix(spinePitch+incline+.01*effort*cos(2*phase)-.047*bound*cos(phase-1.14)+.074*bow+.105*quiet+.082*recoil,.40,down)-.53*seat)
        pose.put(3,chest)
        // Aim the snout early and close the last few centimetres almost
        // along the bite axis. This keeps the lower lip behind the ball.
        val idle=(1-attention.focus)*(1-excitement)*(1-effort)*(1-bite)*awake
        val gazePitch=attention.pitch*awake
        // Look at the landing patch while the thorax rotates underneath.
        val sight=if(leap!=null && up)ramp(-.19,.08,leap.phase)*(1-ramp(.42,.96,air)) else .0
        val follow=-.27*seat+.29*sneeze-.15*inhale+.36*offer+.113*dash+.265*quiet+.155*recoil+.211*effort+.274*bound+.017*stride*nod+.013*sin(breath)*idle-.049*excitement+.42*scan+.43*gazePitch+.23*haunch+.36*sight
        val neck=turn(.48*headAim-.18*snap)*pitch(mix(follow+incline*.62,1.28,down))
        val nape=turn(.74*headAim-.17*snap)*pitch(mix(.79*follow+incline*.56+.25*gazePitch,1.61,down))
        val headPitch=-.106*offer+.078*effort+.013*effort*sin(2*phase-.55)-.038*carried-.045*excitement-.042*alert+
            .014*idle*sin(breath-.64)+.61*scan+.43*incline+.068*absorb+gazePitch+.035*bound*cos(phase)+.066*haunch+.35*sight
        val head=turn(headAim)*roll(rollAngle*.52+attention.tilt*awake+.045*attention.sweep)*
            pitch(mix(mix(headPitch,.18-.055*snap,curl)+.55*sneeze-.31*inhale,1.07+.215*sniff,down))
        pose.put(4,neck)
        pose.put(5,nape)
        pose.put(6,head)
        if(down>0){
            // Anchor only the terminal part of the reach. The rest of
            // the bow is generated by the torso, neck and skull chain.
            val k=ramp(.67,.997,down)
            val desired=P3(.245*attention.sweep,
                DogSimulation.RADIUS+.30*(1-down)-sniff*(.012+.003*sin(24*t)),d.biteReach-.132*(1-down))
            val shift=(desired-pose.socket)*k
            pose.put(5,nape,pose.pos[5]+shift*.42)
            pose.put(6,head,pose.pos[6]+shift)
        }
        for(j in 7..8){
            val flick=exp(-((t+(j-7)*2.38)%6.7-3.38).pow(2)/.004)
            val side=if(j==7)1.0 else -1.0
            val swivel=(.21*attention.listen+.25*max(.0,headAim*side))*(1-pin)
            // The ear on one side opens first and the other catches up at full contact.
            val fan=soft*(1.215+.041*side+.045*sin(5.1*time+.68*side)+.39*side*(1-soft))
            val retreat=(.65+.056*side+.25*side*headAim)*pin
            pose.put(j,head*roll(-side*(fan+.098*bow+.067*sniff+retreat))*turn(headAim*.14+side*.86*soft)*
                pitch(-1.18*pin-.09*recoil+attention.ears+swivel-.151*effort-.094*alert-.21*flick*(1-pin)*(1-soft)+
                    .064*stride*sin(2*phase-1.31)-.235*push+.168*absorb))
            pose.put(j+2,head*turn((.046-.135*quiet)*headAim)*pitch(-.10*quiet))
        }
        val pant=(1-.86*soft)*(1-pin)*(.055*effort+.095*excitement+.060*fatigue+.115*restEase)*
            (1+(.16+.23*restEase)*sin(breath))*awake
        val open=mix(pant,.234*(1-ramp(.67,.99,snap)),curl)+.207*sneeze+.068*inhale
        val gape=mix(open.coerceAtMost(.245),(30.08+4.8*spread)*PI/180,bite)
        val jaw=head*pitch(gape)
        pose.put(11,jaw)
        // The tongue is a child of Jaw. Lift it over the lower incisors
        // before advancing, and retract before closing or taking the ball.
        val gap=ramp(.016,.158,gape)
        val show=excitement*ramp(.088,.153,gape)*(1-bite)*(1-soft)
        pose.put(12,jaw*pitch(.018*show),
            pose.follow(12)+jaw*P3(.0,mix(.007*gap,.010,bite),-.033*bite+.007*show-.012*soft))
        val reachTail=(.66*curl+.33*snap).coerceAtMost(1.0)
        for(i in 0..5){
            val delay=.56*i
            val tailBeat=sin(wag-delay)
            val a=(1-max(pin,quiet))*(1-.76*restEase)*(.038+.144*offer+.202*excitement+.069*effort+.054*pivot+.082*bow)*tailBeat
            val wagPose=turn(-curve*.81)*roll(a*(1+.077*i))*pitch(
                -.34*pin*(1-.115*i)+(1-pin)*.038*sin(wag*.5-delay)+.097*stride*sin(phase-delay)-.24*push+.20*reach+.107*down-.13*bound*cos(phase-.31*i)-.32*haunch-.39*seat)
            // Uncurl from the base, then flick the tip toward the muzzle.
            // Rotate each segment, preserving its bind length.
            val joint=23+i
            val bend=when {
                reachTail<1e-5 -> wagPose
                i==5 -> pose.delta[27]
                else -> {
                    val rest=(pose.rest[joint+1]-pose.rest[joint]).unit()
                    val dir=P3(-.84+.17*i,.62-.23*i,.48+.18*i).unit()
                    // Blend rotations instead of nearly opposing directions at the tip.
                    val q=align(wagPose*rest,dir)
                    Q(q.x*reachTail,q.y*reachTail,q.z*reachTail,mix(1.0,q.w,reachTail)).unit()*wagPose
                }
            }
            pose.put(joint,bend)
        }
        if(leap!=null){
            for(leg in paws)leg.jump(d,pose,leap)
        }else{
            for(i in paws.indices)paws[i].ground(d,paws[i xor 1],dt,cycle,hz,moving,pivot,trot,omega,gait)
            paws[0].landPair(paws[1],pose)
            paws[2].landPair(paws[3],pose)
        }
    }
}
