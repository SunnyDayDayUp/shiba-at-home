import com.example.virtualdogwalk.p4e7a91c2.park.*
import com.example.virtualdogwalk.p4e7a91c2.park.autonomy.*

fun checkAutonomy() {
    checkDailyBehavior()
    checkRestAndDeck()
    fun run(seed:Int,rate:Int):List<String>{
        val s=ParkSession(seed)
        s.enableAutonomy()
        val d=s.dog
        val sequence=mutableListOf<String>()
        repeat(rate*80){
            s.advance(1.0/rate)
            val v=s.mind.drives
            check(listOf(v.excitement,v.fatigue,v.curiosity,v.bond).all {it in .0..1.0})
            check(d.motion.pose.packed.all {it.isFinite()})
            check(d.airborne || d.task==Task.PERCH || s.map.clear(d.position))
            if((it+1)%rate==0)sequence.add("${s.mind.intent} ${d.position} ${d.yaw} ${v.curiosity}")
        }
        check(s.mind.decisions>8 && !s.automatic && s.autonomous)
        return sequence
    }
    val ref=run(7319,30)
    check(ref==run(7319,90) && ref!=run(42,30))

    val tired=ParkSession(7319,BehaviorProfile(initialFatigue=.99))
    tired.enableAutonomy()
    repeat(3*90){tired.advance(DogSimulation.STEP)}
    check(tired.mind.reason==Motivation.TIRED && tired.dog.distance==.0)
    repeat(7*90){tired.advance(DogSimulation.STEP)}
    check(tired.mind.decisions>1 && tired.dog.distance>.1)

    val follow=ParkSession(42)
    follow.enableAutonomy()
    follow.dog.owner=Vec(4.2,1.55)
    repeat(90){follow.advance(DogSimulation.STEP)}
    check(follow.mind.reason==Motivation.FAR && follow.dog.task==Task.RECALL)
    repeat(135){follow.advance(DogSimulation.STEP)}
    check(follow.dog.owner.distance(follow.dog.position)<9.0)

    val hand=ParkSession(7319)
    hand.enableAutonomy()
    check(hand.request(Cue.PET))
    repeat(90){hand.advance(DogSimulation.STEP)}
    check(hand.mind.drives.bond>.59 && hand.mind.intent==Intent.DIRECTED && hand.dog.pet)
    repeat(250){hand.advance(DogSimulation.STEP)}
    check(hand.autonomous && hand.mind.decisions>0)
    check(hand.request(Cue.WAIT))
    val count=hand.mind.decisions
    repeat(450){hand.advance(DogSimulation.STEP)}
    check(!hand.autonomous && hand.dog.task==Task.REST && hand.mind.decisions==count)
    check(hand.request(Cue.MOUNT))
    repeat(90*16){hand.advance(DogSimulation.STEP)}
    check(hand.dog.staying && !hand.autonomous)
    hand.enableAutonomy()
    repeat(90*6){hand.advance(DogSimulation.STEP)}
    check(hand.dog.jumps>0 && hand.mind.decisions>count)

    val interrupt=ParkSession(5)
    check(interrupt.request(Cue.JUMP))
    while(!interrupt.dog.airborne && interrupt.dog.clock<6)interrupt.advance(DogSimulation.STEP)
    check(interrupt.dog.airborne && interrupt.request(Cue.EXPLORE))
    interrupt.enableAutonomy()
    repeat(90*9){interrupt.advance(DogSimulation.STEP)}
    check(interrupt.dog.jumps==1 && interrupt.mind.decisions>0 && interrupt.dog.task!=Task.ROAM)

    // No landmarks, no deck, no ball, and not enough room to run.
    val room=SurfaceMap(Rect(Vec(.0,.0),1.5,1.5),emptyList(),emptyList())
    val small=DogSimulation(room,Vec(.0,.0),Vec(.0,.1),emptyList())
    val policy=AutonomousBehavior(7,BehaviorProfile(weights=BehaviorProfile.Weights(
        sniff=.0,invite=.0,rest=.0)))
    repeat(90*12){
        small.advance(DogSimulation.STEP){policy.tick(small,DogSimulation.STEP,true,room.objects)}
        check(small.task==Task.REST && policy.reason==Motivation.NO_ROUTE)
    }
    check(policy.decisions in 2..12)
    println("Autonomy passed: deterministic 30/90 Hz, seed divergence, fatigue, owner, pet, wait, deck, queues, confined room.")
}

/** Check effects on the simulated bones, not just the reason in the UI. */
private fun checkDailyBehavior(){
    fun ParkSession.steps(n:Int){ repeat(n){advance(DogSimulation.STEP)} }
    fun ParkSession.look()=dog.motion.pose.delta[6]*P3(.0,.0,1.0)
    fun ParkSession.chest()=dog.motion.pose.pos[3].y
    fun initial(seed:Int=7319,fatigue:Double=.12)=ParkSession(seed,
        BehaviorProfile(initialFatigue=fatigue)).also { it.enableAutonomy() }

    val walk=initial()
    var peak=.0
    var near=.0
    var sniffed=false
    var glance=.0
    repeat(520){
        walk.steps(1)
        val d=walk.dog
        if(d.task==Task.GO && !sniffed){
            peak=maxOf(peak,d.speed)
            if(d.position.distance(walk.mind.target!!)<.24)near=maxOf(near,d.speed)
        }
        if(d.task==Task.SNIFF)sniffed=true
        if(sniffed && d.task==Task.REST)glance=maxOf(glance,kotlin.math.abs(walk.look().x))
    }
    check(sniffed && peak>1.25 && near in .45.. .87 && glance>.60)

    val follow=initial()
    var speed=.0
    var startDistance=.0
    repeat(580){i->
        if(i<280)follow.dog.owner=PocketPark.gate+Vec(i*.024,.0)
        follow.steps(1)
        val d=follow.dog
        if(follow.mind.reason==Motivation.CATCH_UP){
            if(startDistance==.0)startDistance=d.owner.distance(d.position)
            speed=maxOf(speed,d.speed)
        }
    }
    check(startDistance in 4.6..7.99 && speed>2.9 && follow.dog.task==Task.GREET)
    check(follow.dog.position.distance(follow.dog.owner)<1.1)
    // The same stationary owner must not be treated as walking away.
    val turn=initial(1)
    var started=-1.0
    var bendYaw=.0
    var braking=4.0
    var exitSpeed=.0
    var supported=0
    repeat(18*90){
        val dog=turn.dog
        turn.steps(1)
        check(turn.mind.reason!=Motivation.CATCH_UP)
        if(turn.mind.reason==Motivation.ZOOMIES && dog.task==Task.SPRINT){
            check(turn.map.clear(dog.position))
            if(started<0)started=dog.clock
            if(dog.route.size==2 && dog.speed>3.0)bendYaw=dog.yaw
            if(dog.route.size==1){
                braking=minOf(braking,dog.speed)
                if(dog.speed<1.5 && dog.motion.paws.any { it.raised<.004 })supported++
                if(kotlin.math.abs(wrap(dog.yaw-bendYaw))>1.85)exitSpeed=maxOf(exitSpeed,dog.speed)
            }
            check(dog.clock-started<5)
        }
    }
    check(started>0 && braking<1.6 && supported>4 && exitSpeed>3.0 && turn.dog.task!=Task.SPRINT)

    val play=ParkSession()
    val standing=play.chest()
    check(play.request(Cue.INVITE))
    play.steps(78)
    val low=play.chest()
    check(standing-low>.055 && play.look().y>.20 && play.dog.motion.paws.all { it.raised<.004 })
    play.steps(34)
    check(play.chest()>low+.012)
    play.steps(44)
    check(play.chest()<low+.009)
    play.steps(100)
    check(play.dog.task==Task.REST)
    check(play.request(Cue.PET))
    play.steps(72)
    val first=play.dog.motion.squint
    play.steps(42)
    val middle=play.dog.motion.squint
    play.steps(49)
    val second=play.dog.motion.squint
    check(first>.92 && middle<.70 && second>.88)
    play.steps(86)
    check(play.dog.motion.squint<.01)

    val tired=initial(fatigue=.97)
    tired.steps(185)
    check(tired.mind.reason==Motivation.TIRED && tired.dog.motion.lids>.50 && tired.look().y<-.10)
    tired.steps(450)
    check(tired.dog.rising && tired.mind.drives.fatigue<=.33)
    tired.steps(53)
    check(tired.dog.motion.lids<.025 && tired.mind.reason!=Motivation.TIRED)
    for(side in listOf(-1.0,1.0)){
        val startle=ParkSession()
        startle.dog.owner=PocketPark.spawn+Vec(side,1.0)
        check(startle.request(Cue.SWAT))
        startle.steps(73)
        check(startle.look().x*side<-.70)
        startle.steps(130)
        check(startle.dog.motion.lids>.84 && kotlin.math.abs(startle.look().x)<.44)
        startle.steps(72)
        check(startle.dog.motion.lids in .25.. .40)
        startle.steps(90)
        check(startle.dog.motion.lids<.01 && startle.dog.task==Task.REST)
    }
    println("Daily behavior passed. Approach $peak -> $near, catch-up $startDistance m at $speed m/s, "+
        "turn $started s / $supported supported ticks, chest dip ${standing-low} m, pet $first / $middle / $second.")
}

private fun checkRestAndDeck(){
    fun dogAt(fatigue:Double)=ParkSession(7319,BehaviorProfile(initialFatigue=fatigue)).also {
        it.enableAutonomy()
        repeat(180){ _ -> it.advance(DogSimulation.STEP) }
    }
    val ordinary=dogAt(.90)
    check(ordinary.mind.reason==Motivation.TIRED && ordinary.dog.task==Task.REST)
    val low=dogAt(.91)
    check(low.dog.restingLow && low.dog.clip=="Lie" && low.dog.position==PocketPark.spawn)
    check(low.dog.motion.pose.pos[3].y<ordinary.dog.motion.pose.pos[3].y-.12)
    check(low.request(Cue.PET))
    repeat(260){ low.advance(DogSimulation.STEP) }
    check(low.dog.clip=="Lie" && low.dog.restingLow)
    check(low.request(Cue.CALL) && low.dog.clip=="Rise")
    repeat(60){ low.advance(DogSimulation.STEP) }
    check(!low.dog.restingLow && low.dog.lie==.0 && low.dog.task==Task.RECALL)
    val natural=ParkSession(7319)
    natural.enableAutonomy()
    repeat(90*43){natural.advance(DogSimulation.STEP)}
    check(natural.dog.restingLow && natural.dog.clip=="Lie")
    repeat(90*7){natural.advance(DogSimulation.STEP)}
    check(!natural.dog.restingLow && natural.mind.decisions>8)
    val map=PocketPark.map()
    for(h in listOf(.45,.5999,.60,.61)){
        val valid=h<.60
        val scene=SurfaceMap(map.bounds,map.paths,map.objects.map { if(it.kind==Kind.DECK)it.copy(height=h) else it })
        check((scene.landing!=null)==valid)
        // A custom WalkSpace may expose a landing without SurfaceMap filtering.
        val space=object:WalkSpace by map { override val landing=map.landing!!.copy(height=h) }
        val d=DogSimulation(space,PocketPark.spawn,PocketPark.gate,emptyList())
        val view=Perception(BehaviorProfile(),DecisionRandom(7319)).survey(d,map.objects)
        check((view.deck!=null)==valid)
        check(d.command(Cue.JUMP)==valid && d.command(Cue.MOUNT)==valid)
        if(!valid)check(d.task==Task.REST)
    }
    println("Rest and deck passed: strict 90 / 60 cm boundaries, lying, pet, rise, recall and natural recovery.")
}
