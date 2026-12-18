package com.example.virtualdogwalk.p4e7a91c2.park

import kotlin.math.*

/** A paw holds a world contact during stance. During swing it targets the
 * predicted footfall, incorporating both angular and linear velocity. */
internal class Footwork(val joint:Int,val front:Boolean,val side:Double,pose:ShibaPose) {
    private val home=pose.rest[joint+3].flat()
    private var planted:Vec?=null
    private var start=home
    private var end=home
    private var oldAngle=0.0
    private var angle=0.0
    private var goalAngle=0.0
    private var progress=1.0
    private var span=.18
    private var lift=.0
    private var fold=.0
    private var age=0.0
    private var lastBeat=-1.0
    private var previous=home
    var raised=0.0;private set
    private var goal=P3()
    private var flexion=Q()
    private var resting=.0
    private var supportTime=.0
    private var waiting=false
    val swinging get()=progress<1.0

    fun ground(d:DogSimulation,other:Footwork,dt:Double,cycle:Double,hz:Double,drive:Double,
               pivot:Double,trot:Double,stepYaw:Double,gait:RunStride) {
        val brakingBias=gait.brakingBias
        val left=side>0
        val rest=d.position+home.rot(d.yaw)
        if(planted==null){planted=rest;angle=d.yaw}
        val move=d.speed
        // These are toe-off cues for single steps, pivots and braking.
        // Running instead uses the touchdown clock below for all four feet.
        val isLead=side==d.lead
        val phase=when {
            front && left -> if(d.lead>0)-.128*brakingBias else .128*brakingBias
            !front && !left -> mix(.26,.0,trot)+d.lead*.158*brakingBias
            front -> .5+(if(d.lead>0).128 else -.128)*brakingBias
            else -> mix(.76,.50,trot)-d.lead*.158*brakingBias
        }
        val beat=cycle-phase
        val due=floor(beat)>floor(lastBeat)
        lastBeat=beat
        val drift=planted!!.distance(rest)
        val active=move>.04 || abs(stepYaw)>.18
        val force=drift>mix(.070,if(front).15 else .145,trot) || abs(wrap(angle-d.yaw))>.58
        val settle=!active && (drift>.017 || abs(wrap(angle-d.yaw))>.15)
        val insideTurn=stepYaw*side>0
        val inner=if(insideTurn)1.0 else -1.0
        val duty=.625-.217*trot-.112*brakingBias+.044*pivot*inner
        val quiet=d.task==Task.SNIFF
        val smallTurn=pivot*(1-trot)
        // A slow pivot needs support. Preserve the stance of one foot in
        // each pair and release the other early enough to clear the body.
        val across=(planted!!-d.position).rot(-d.yaw).x*side
        val urgent=smallTurn>.18 && (across<.044 || across>.114)
        val want=due || (urgent || force) && age>mix(.055,.050,trot)
        if(!active && !settle)waiting=false
        if(progress>=1 && (active || settle) && (want || waiting)){
            // When braking into a reversal, re-establish a supporting
            // pair before the body stops. Otherwise all paws can be mid-swing.
            val reversing=abs(d.turnGoal)>1.15 && move<1.78
            if((move<.72 || reversing) && other.swinging && other.progress<.84)waiting=true
            else {
                waiting=false
                span=if(active)((1-duty)/hz).coerceIn(.107,mix(.245,.119,smallTurn)) else .139
                start=planted!!
                oldAngle=angle
                progress=0.0
                lift=if(active)(.018+.016*smallTurn+.018*drive+.027*trot+.022*brakingBias)*(1-.23*inner*smallTurn)*(if(front)1.0 else .79)*(if(quiet).71 else 1.0)
                     else min(.033,.014+drift*.18)
                fold=if(front).66+.26*brakingBias else .39+.15*brakingBias
                supportTime=duty/hz
            }
        }
        if(progress<1){
            // A very short first step after a change in gait avoids losing
            // support when accelerating from a standstill.
            val remaining=(1-progress)*span
            val lead=((remaining+supportTime*.41)*stepYaw).coerceIn(-.61,.61)
            val limited=when {
                d.task==Task.PERCH -> d.deckAngle(d.elapsed+remaining+supportTime*.38)-d.deckAngle(d.elapsed)
                else -> lead.coerceIn(min(.0,d.turnGoal),max(.0,d.turnGoal))
            }
            val nextYaw=d.yaw+limited
            val reach=(move*duty*.465/hz).coerceAtMost(.127)
            val project=d.route.firstOrNull()?.distance(d.position)?:Double.POSITIVE_INFINITY
            val planned=min(move*remaining,project)
            val future=if(d.task==Task.PERCH)d.onDeckAt(d.elapsed+remaining+supportTime*.38)
                       else d.position+face(d.yaw+limited*.42)*(if(d.backing)-planned else planned)
            val fore=if(d.task==Task.PERCH).0 else min(reach,max(.0,project-planned))+if(front).013*trot else .004*trot
            val goal=future+(home+Vec(side*(.016-.008*inner)*pivot,(if(d.backing)-fore else fore)+.012*brakingBias*(if(isLead)1 else -1))).rot(nextYaw)
            val follow=if(progress==.0)1.0 else min(1.0,dt*31)*(1-ramp(.56,.94,progress))
            end=end+(goal-end)*follow
            goalAngle=if(progress==.0)nextYaw else goalAngle+wrap(nextYaw-goalAngle)*follow
            progress=min(1.0,progress+dt/span)
            // Faster clearance just after lift-off and a relaxed last reach.
            val k=mix(ease(progress),ramp(.053,.937,progress),.42*trot)
            planted=start+(end-start)*k
            angle=oldAngle+wrap(goalAngle-oldAngle)*k
            age=0.0
        }else age+=dt
        val local=(planted!!-d.position).rot(-d.yaw)
        // Do not let a late retarget pull the tucked foot through the rib cage.
        val liftWeight=sin(PI*progress).pow(2)
        val dz=local.z-home.z
        // A planted foot may pass the body's centreline on a tight turn.
        // Enforce separation on the pair below, not against a moving lane.
        val x=local.x.coerceIn(-.181,.181)
        val forward=mix(dz,dz.coerceIn(-.135,if(front).148 else .084),liftWeight)
        val foot=Vec(x,(home.z+forward).coerceIn(if(front).005 else -.407,if(front).307 else -.079))
        val swing=sin(PI*progress)
        val clearance=if(front)sin(PI*progress.pow(.91)) else sin(PI*progress.pow(1.09))
        raised=lift*clearance*clearance
        val toe=fold*swing*sin(PI*min(1.0,progress*(if(front)1.44 else 1.73)))*(lift/.072).coerceAtMost(1.0)
        // A folded wrist leaves the toes below the heel. Keep the entire
        // pad clear until the paw levels and accepts weight.
        raised=max(raised,(if(front).053 else .067)*sin(toe))
        val run=gait.weight
        previous=foot
        var flex=toe
        if(run>.0){
            val flight=gait.sample(home,front,isLead,move,stepYaw)
            previous=foot+(flight.flat-foot)*run
            raised=mix(raised,flight.height,run)
            flex=mix(toe,flight.flex,run)
        }
        goal=P3(previous.x,raised,previous.z)
        resting=if(front)d.lyingChest else d.lyingHip
        flexion=turn(wrap(angle-d.yaw).coerceIn(-.52,.52)*(1-run))*pitch(flex)
        if(d.sit>.0 && !front){
            // Tuck the hind pads beside the hips, one a beat before the other.
            // The forepaws keep their original world contacts.
            val k=ramp(if(left).0 else .32,if(left).50 else .81,d.sit)
            resting=1.26*d.seated
            val liftOff=.017*sin(PI*k)
            goal=P3(mix(goal.x,.102*side,k),goal.y+liftOff,mix(goal.z,home.z+.165,k))
            flexion=turn(.17*side*k)
        }
        if(d.lie>.0){
            val k=if(front)ramp(if(left).0 else .07,.72,d.lie) else d.lyingHip
            // Slide the front pads forward. Flex the hocks out beside the
            // belly rather than folding the rear paws through each other.
            val restZ=home.z+if(front).201 else .006
            goal=P3(mix(goal.x,side*(if(front).083 else .109),k),goal.y,mix(goal.z,restZ,k))
            flexion=turn(side*(if(front).09 else .08)*k)
        }
    }

    fun landPair(right:Footwork,pose:ShibaPose){
        // Move the swinging paw around the planted paw. If both are in
        // flight, split the correction according to clearance and phase.
        val gap=goal.x-right.goal.x
        val extra=max(.0,.069-gap)
        val l=if(swinging) .002+raised else .0
        val r=if(right.swinging) .002+right.raised else .0
        val share=if(l+r>0)l/(l+r) else .5
        val first=(goal.x+extra*share).coerceIn(-.033,.176)
        val second=(right.goal.x-extra*(1-share)).coerceIn(-.176,min(.033,first-.069))
        pose.leg(joint,front,goal.copy(x=first),flexion,side,resting)
        pose.leg(right.joint,front,right.goal.copy(x=second),right.flexion,right.side,resting)
    }

    fun jump(d:DogSimulation,pose:ShibaPose,stride:JumpStride) {
        val up=stride.up
        val t=stride.air
        val trailing=side!=d.lead
        val u=t+(if(trailing)-.032 else .032)*sin(PI*t)
        val delay=if(trailing).0 else if(up).044 else .056
        val since=stride.land
        val touch=if(front)delay else (if(up && d.mount).159 else if(up).119 else .139)+delay*.72
        val landingSpan=if(up && !front).145 else .076
        val arrival=ramp(-.21,-.032,since)*(1-ramp(touch-landingSpan,touch,since))
        val reception=arrival*(if(front) .042*ramp(.0,.06,delay) else if(up).061 else .075)
        val tuck=if(front)ramp(.0,if(up).21 else .31,u)*(1-ramp(.44,.89,u)) else ramp(.07,.48,u)*(1-ramp(.65,1.0,u))
        val arc=sin(PI*u)
        val release=if(up || front)1.0 else ramp(.126,.32,u)
        val foldAir=if(front)(if(up).71 else .42)*tuck*(1-ramp(.36,.76,u)) else (if(up).63 else .82)*tuck*release
        val forward=when {
            front && up -> .045*stride.push+.031*tuck+.124*ramp(.21,.70,u)
            front -> .074*ramp(.0,.29,u)+.016*tuck
            up -> -.133*sin(PI*min(1.0,u/.78))+.046*ramp(.40,.84,u)-.021*stride.push
            else -> -.135*sin(PI*min(1.0,u/.79))+.035*ramp(.46,.84,u)
        }
        val v=previous+(home-previous)*ramp(.0,d.loadTime*.52,d.elapsed)
        val push=.046*(if(front && up).18 else 1.0)*stride.shift*(1-ramp(.0,.24,u))
        val frontStep=.08*(1-stride.settle)+.018*(if(trailing)-1 else 1)
        val z=if(front)mix(forward,frontStep,ramp(.74,1.0,u)) else forward*(1-ramp(.77,1.0,u))+.011*(if(trailing)-1 else 1)*ramp(.82,1.0,t)
        val h=d.space.landing!!.height
        val raise=when {
            front && up -> .113*tuck+.192*stride.push+.036*arc
            up -> .066*tuck+.020*arc
            // Once clear of the lip the forefeet can hang below the root.
            // The rear toes must remain above deck level until they pass it.
            front -> .034*tuck+.018*arc-min(d.height,.19*ramp(.22,.59,u))
            else -> .047*tuck+.016*arc+(h-d.height)*(1-ramp(.60,.764,t))
        }+reception
        raised=raise*release
        val extension=if(up || front)z-push else mix(-stride.advance(d.exitDistance),z-push,release)
        pose.leg(joint,front,P3(v.x,raised,v.z+extension),pitch(foldAir),side)
        if(t>=1) {
            planted=d.position+(home+Vec(.0,z)).rot(d.yaw)
            angle=d.yaw;age=.0;progress=1.0;lift=0.0;waiting=false
        }
    }
}
