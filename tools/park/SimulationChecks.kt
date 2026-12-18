import com.example.virtualdogwalk.p4e7a91c2.park.*
import kotlin.math.abs
import kotlin.random.Random

/** Headless checks of the real shared Kotlin domain. No Android or renderer dependency. */
fun main() {
    checkSit()
    checkTricks()
    checkRoom()
    checkAutonomy()
    val map=PocketPark.map()
    val spawn=PocketPark.spawn
    check(map.bounds.width*map.bounds.depth==200.0)
    check(!map.clear(Vec(10.0,0.0)))
    check(!map.clear(Vec(7.5,-.8)))
    check(!map.clear(Vec(1.5,-4.2)))
    check(!map.clear(Vec(5.66,1.66)))
    check(map.clear(Vec(6.5,2.25))) // centre of the open underside
    check(!map.clearOwner(Vec(6.5,2.25)))
    check(!map.clearThrow(Vec(6.5,.8),Vec(6.5,3.25)))
    check(map.ground(PocketPark.gate)==Ground.PATH)
    check(map.ground(spawn)==Ground.GRASS)
    val deck=checkNotNull(map.landing)
    check(!map.clear(deck.approach,deck.top))
    val nav=Navigator(map)
    for(cue in listOf(Cue.JUMP,Cue.MOUNT,Cue.FETCH)){
        val park=ParkSession()
        val dog=park.dog
        val mark=Vec(-5.45,2.15)
        check(!park.request(Cue.PAT) && !park.request(Cue.PAT,deck.top))
        check(park.request(cue,if(cue==Cue.FETCH)Vec(-3.1,-.68) else null))
        var directed=false
        repeat(90*16){
            park.advance(DogSimulation.STEP)
            if(!directed && (dog.airborne || dog.carrying)){
                check(park.request(Cue.PAT,mark))
                directed=true
            }
        }
        check(directed && !dog.carrying && dog.clip=="Lie" && dog.position==mark)
        check(park.request(Cue.PET) && dog.clip=="Pet")
        check(park.request(Cue.CALL))
        repeat(30){park.advance(DogSimulation.STEP);check(dog.position==mark)}
        check(park.request(Cue.GO,spawn))
        repeat(300){park.advance(DogSimulation.STEP)}
        check(dog.lie==.0 && dog.position==spawn)
    }
    val random=Random(2901)
    var paths=0
    repeat(125) {
        val a=Vec(random.nextDouble(-9.5,9.5),random.nextDouble(-4.5,4.5))
        val b=Vec(random.nextDouble(-9.5,9.5),random.nextDouble(-4.5,4.5))
        if(!map.clear(a) || !map.clear(b)) return@repeat
        val route=checkNotNull(nav.route(a,b)) { "$a -> $b" }
        var v=a
        for(step in route){ check(map.clear(v,step));v=step }
        check(v==b);paths++
    }
    val outside=SurfaceMap(Rect(Vec(.0,.0),5.0,5.0),emptyList(),
        listOf(Fixture(Kind.WALL,Rect(Vec(.0,.0),.24,5.0),2.0)))
    check(Navigator(outside).route(Vec(-1.0,0.0),Vec(1.0,0.0))==null)
    val host=DogSimulation(outside,Vec(-1.0,0.0),Vec(-1.0,1.0),emptyList())
    check(!host.command(Cue.JUMP) && !host.command(Cue.GO,Vec(1.0,.0)))
    val seen=mutableSetOf<Task>()
    val phases=mutableSetOf<String>()
    var biteSamples=0
    var minGap=Double.MAX_VALUE
    val pivotFeet=mutableSetOf<Int>()
    var deckSteps=false
    fun motion(d:DogSimulation){
        val pose=d.motion.pose
        phases+=d.clip
        check(pose.packed.all { it.isFinite() })
        if(d.carrying){
            val grip=d.motion.socket
            check(d.ball!!.distance(d.position+grip.flat().rot(d.yaw))<1e-7)
            check(abs(d.ballY-d.height-grip.y)<1e-7)
            val jaw=pose.delta[6].inverse()*pose.delta[11]
            check(abs(jaw.x-kotlin.math.sin(30.08*kotlin.math.PI/360))<1e-6)
            biteSamples++
        }
        if(d.task==Task.PERCH){
            if(d.clip=="Turn")d.motion.paws.filter { it.raised>.012 }.forEach { pivotFeet+=it.joint }
            if(d.speed>.18)deckSteps=true
        }
        for((i,j) in listOf(17 to 22,32 to 36,17 to 32,22 to 36)) {
            val gap=(pose.pos[i]-pose.pos[j]).length()
            minGap=minOf(minGap,gap)
            check(gap>.056) { "paws too close $i $j $gap ${d.clock}" }
        }
    }
    fun test(dt:Double, seconds:Int):ParkSession {
        val s=ParkSession()
        val d=s.dog
        repeat((seconds/dt).toInt()) {
            val p=d.position
            s.advance(dt)
            seen+=d.task
            motion(d)
            check(d.height>=0 && d.height<.86)
            if(!d.airborne && d.task!=Task.PERCH)check(map.clear(d.position))
            if(d.task==Task.PERCH)check(d.position.distance(deck.top)<.48 && d.height==.45)
            if((d.airborne || d.task==Task.PERCH) && map.ground(d.position)==Ground.PLATFORM)check(d.height>=deck.height-1e-6)
            check(d.position.distance(p)<3.0*(dt+.012))
            if(d.ball!=null)check(d.ballY>=.02899) { "y=${d.ballY} t=${d.clock}" }
        }
        check(d.jumps>=1 && d.retrieved>=2)
        return s
    }
    val a=test(1.0/30,50).dog
    val b=test(1.0/90,50).dog
    val c=test(1.0/60,50).dog
    check(c.position.distance(b.position)<1e-6 && abs(c.yaw-b.yaw)<1e-6)
    check(pivotFeet.size==4 && deckSteps && biteSamples>600)
    check(phases.containsAll(listOf("Idle","Turn","Walk","Trot","Gallop","Crouch","Leap","Land","Pick","Drop","Pant")))
    check(a.motion.pose.packed.contentEquals(c.motion.pose.packed))
    val interrupt=ParkSession()
    val pet=interrupt.dog
    check(interrupt.request(Cue.FETCH,Vec(-3.1,-.68)))
    while(pet.task!=Task.RETURN && pet.clock<12)interrupt.advance(1.0/90)
    check(pet.carrying)
    repeat(109){interrupt.advance(1.0/90)}
    check(interrupt.request(Cue.WAIT) && pet.carrying)
    repeat(250){interrupt.advance(1.0/90)}
    check(!pet.carrying && pet.ball!=null && pet.task==Task.REST)
    check(interrupt.request(Cue.PET))
    repeat(160){interrupt.advance(1.0/90)}
    check(pet.clip=="Pet")
    val rub=ParkSession()
    check(rub.request(Cue.PET))
    val face=rub.dog.motion
    repeat(18){rub.advance(1.0/90)}
    check(face.squint<.15)
    repeat(53){rub.advance(1.0/90)}
    check(face.squint>.94 && face.lids==.0)
    for(j in 7..8){
        val relative=face.pose.delta[6].inverse()*face.pose.delta[j]
        val tip=relative*P3(if(j==7).024 else -.024,.048,.0)
        check(abs(tip.y)<.017 && abs(tip.x)>.04)
    }
    check(rub.request(Cue.WAIT))
    repeat(45){rub.advance(1.0/90)}
    check(face.squint<.001)
    repeat(130){pet.advance(1.0/90)}
    check(pet.motion.squint<.001 && pet.task==Task.REST)
    println("Pet: lateral ear tips, delayed squint, interruption and release passed.")
    println("Motion: $phases. Grip samples $biteSamples, smallest paw joint separation ${(minGap*1000).toInt()} mm. Four-foot turn, deck walk, interrupted drop and pet passed.")
    check(a.position.distance(b.position)<1e-6 && abs(a.height-b.height)<1e-6)
    // Exercise uninterrupted routing here. SocialChecks covers rest breaks
    // on this same circuit with the normal cost per metre.
    val s=ParkSession(profile=com.example.virtualdogwalk.p4e7a91c2.park.autonomy.BehaviorProfile(activityCost=.0))
    val d=s.dog
    s.request(Cue.JUMP)
    while(!d.airborne && d.clock<5.0)s.advance(1.0/90)
    check(d.airborne)
    s.request(Cue.WAIT)
    repeat(600){s.advance(1.0/90)}
    check(d.task==Task.REST && d.height==0.0 && d.jumps==1)
    check(s.request(Cue.EXPLORE))
    var sniffed=false
    repeat(90*60){
        s.advance(1.0/90)
        check(map.clear(d.position))
        if (d.task==Task.SNIFF) sniffed=true
    }
    check(sniffed && d.distance>80.0)
    check(s.request(Cue.CALL))
    repeat(90*12){s.advance(1.0/90)}
    check(d.position.distance(d.owner)<1.0)
    // Moving, smelling, stopping, redirecting and mirroring a jump.
    val smell=ParkSession()
    val nose=smell.dog
    check(smell.request(Cue.GO,Vec(.0,1.2)))
    repeat(130){smell.advance(1.0/90)}
    check(nose.speed>1.0 && smell.request(Cue.SNIFF))
    var nearest=1.0
    repeat(330){
        smell.advance(1.0/90)
        check(map.clear(nose.position))
        nearest=minOf(nearest,nose.motion.socket.y)
    }
    check(nose.task==Task.REST && nearest in .008.. .023)
    check(smell.request(Cue.SNIFF))
    repeat(93){ smell.advance(1.0/90) }
    check(nose.clip=="Sniff" && smell.request(Cue.WAIT))
    repeat(60){ smell.advance(1.0/90) }
    check(nose.task==Task.REST && nose.motion.socket.y>.25)
    val directions=mutableSetOf<Int>()
    for(side in listOf(-1,1)){
        val sim=ParkSession()
        val dog=sim.dog
        dog.owner=deck.top+Vec(side*1.3,3.0)
        check(sim.request(Cue.JUMP))
        repeat(90*8){
            sim.advance(1.0/90)
            motion(dog)
            if(dog.task==Task.PERCH){
                directions.add(kotlin.math.sign(dog.deckAngle(1.5)).toInt())
                check(dog.motion.paws.any { it.raised<.004 })
                for(j in listOf(17,22,32,36)){
                    val paw=dog.position+dog.motion.pose.pos[j].flat().rot(dog.yaw)
                    check(map.ground(paw)==Ground.PLATFORM)
                }
            }
        }
        check(dog.jumps==1 && dog.height==.0)
    }
    check(directions.size==2)
    check(!host.command(Cue.MOUNT))
    for(cue in listOf(Cue.SPRINT,Cue.MOUNT,Cue.WAIT)){
        val sim=ParkSession()
        val dog=sim.dog
        check(sim.request(Cue.MOUNT))
        repeat(90*8){
            sim.advance(1.0/90)
            motion(dog)
            if(it>=90*6)check(dog.staying && dog.position.distance(deck.top)<.18 && dog.height==deck.height)
        }
        check(sim.request(cue))
        var topSpeed=.0
        repeat(90*10){
            sim.advance(1.0/90)
            if(dog.task==Task.SPRINT){
                check(map.clear(dog.position) && dog.height==.0 && dog.ball==null)
                topSpeed=maxOf(topSpeed,dog.speed)
            }
            motion(dog)
        }
        check(dog.jumps==1 && dog.height==.0 && dog.task==Task.REST)
        check((cue==Cue.SPRINT)==(topSpeed>3.8))
    }
    println("Mount, wait on deck, descent, queued sprint and stopping passed.")
    val reversal=ParkSession()
    reversal.request(Cue.GO,Vec(5.0,1.28))
    repeat(440){
        if(it==280)reversal.request(Cue.GO,Vec(-6.3,1.75))
        reversal.advance(1.0/90)
        val mover=reversal.dog
        if(mover.speed<.60 && abs(mover.motion.speedOfTurn)>1.0)
            check(mover.motion.paws.any { leg->leg.raised<.004 }) { "No supporting foot at $it" }
    }
    fun checkReaction(start:Task){
        val sim=ParkSession()
        val dog=sim.dog
        if(start==Task.ROAM)check(sim.request(Cue.EXPLORE))
        if(start==Task.SNIFF)check(sim.request(Cue.SNIFF))
        while(dog.task!=start && dog.clock<21.0)sim.advance(1.0/90)
        check(dog.task==start)
        repeat(if(start==Task.ROAM || start==Task.SNIFF)95 else 24){sim.advance(1.0/90)}
        check(dog.task==start)
        check(sim.request(Cue.SWAT) && !sim.automatic)
        var held=0
        var recovered=false
        repeat(840){tick->
            sim.advance(1.0/90)
            motion(dog)
            if(tick==8)check(dog.motion.lids>.65)
            if(dog.task==Task.DAZED){
                check(!dog.carrying && dog.height==.0)
                if(dog.elapsed in 1.0..2.0){
                    check(dog.speed==.0 && dog.clip=="Dazed")
                    check(dog.motion.lids in .30.. .40)
                    check(dog.motion.pose.pos[6].y<.395)
                    check(dog.motion.paws.all { it.raised<.003 })
                    held++
                }
                if(dog.clip=="Recover")recovered=true
            }
        }
        check(held>=88 && recovered && dog.task==Task.REST)
        check(dog.swatAge<0 && dog.motion.lids<.001)
    }
    for(start in listOf(Task.REST,Task.ROAM,Task.SNIFF,Task.UP,Task.PERCH,Task.PICK,Task.RETURN,Task.RELEASE)){
        checkReaction(start)
    }
    val repeated=ParkSession()
    repeat(2){
        check(repeated.request(Cue.SWAT))
        repeat(9){repeated.advance(1.0/90)}
        check(repeated.dog.clip=="Flinch")
        repeat(73){repeated.advance(1.0/90)}
        check(repeated.dog.clip=="Dazed")
    }
    check(repeated.request(Cue.PET))
    repeat(80){repeated.advance(1.0/90)}
    check(repeated.dog.clip=="Pet" && repeated.dog.motion.lids<.001)
    println("Passed: swat in eight states, held expression, grounded paws, automatic recovery, repeated cue and pet interruption")
    println("Passed: running into sniff, interrupted sniff, automatic sniff, both deck turns with support and clearance, low-speed reversal")
    println("Passed: $paths swept routes, blocked room, 30/60/90 Hz replay, jump clearance, queued wait, 60 s continuous roaming, recall")
    println("Auto: $seen")
}

private fun checkTricks(){
    val session=ParkSession()
    val dog=session.dog
    val yaw=dog.yaw
    val origin=dog.position
    repeat(3){check(session.request(Cue.PET)); session.advance(.10)}
    check(dog.task==Task.CHASE_TAIL)
    val closest=doubleArrayOf(1.0,1.0)
    val steps=mutableSetOf<Int>()
    repeat(460){
        session.advance(DogSimulation.STEP)
        val pose=dog.motion.pose
        check(pose.packed.all { v->v.isFinite() })
        check(dog.position==origin && dog.motion.paws.any { paw->paw.raised<.004 })
        dog.motion.paws.filter { paw->paw.raised>.012 }.forEach { paw->steps+=paw.joint }
        if(dog.task==Task.CHASE_TAIL){
            val lap=if(dog.elapsed<2.48)0 else 1
            closest[lap]=minOf(closest[lap],(dog.motion.socket-pose.pos[28]).length())
        }
    }
    check(steps.size==4 && closest.all { it<.028 }) { closest.contentToString() }
    check(dog.task==Task.REST && abs(dog.yaw-yaw+4*Math.PI)<1e-6)
    check(session.request(Cue.SNIFF))
    session.advance(.18)
    check(session.request(Cue.SNIFF) && dog.task==Task.SNEEZE)
    repeat(77){session.advance(DogSimulation.STEP)}
    check(dog.motion.squint>.70)
    repeat(100){session.advance(DogSimulation.STEP)}
    check(dog.task==Task.REST)
    check(session.request(Cue.CHASE_TAIL))
    repeat(80){session.advance(DogSimulation.STEP)}
    check(session.request(Cue.CALL) && dog.task==Task.RECALL)
    println("Hidden tricks passed: two pivots, four stepping paws, muzzle to tip (m) ${closest.contentToString()}, sneeze, release and recall")
}

private fun checkSit(){
    for(hz in listOf(30,60,90)){
        val park=ParkSession()
        val dog=park.dog
        fun seconds(n:Int)=repeat(n*hz){park.advance(1.0/hz)}
        park.enableAutonomy()
        check(park.request(Cue.SIT))
        seconds(2)
        check(!park.autonomous && dog.clip=="Sit" && dog.lie==.0 && dog.speed==.0)
        val origin=dog.position
        check(park.request(Cue.PET))
        seconds(1)
        check(dog.position==origin && dog.clip=="Pet" && dog.sit==1.0)
        check(park.request(Cue.CALL) && dog.clip=="Rise")
        park.advance(.15)
        check(dog.position==origin && dog.sit in .01.. .99)
        seconds(2)
        check(dog.sit==.0 && dog.position!=origin)
        check(park.request(Cue.SPRINT))
        seconds(1)
        check(park.request(Cue.SIT))
        seconds(2)
        check(dog.clip=="Sit")
        check(park.request(Cue.SIT))
        seconds(1)
        check(dog.task==Task.REST && dog.sit==.0)
        check(park.request(Cue.SIT))
        park.advance(.19)
        park.enableAutonomy()
        seconds(1)
        check(park.autonomous && dog.sit==.0)
    }
    println("Sit: hold, pet, stand, call, brake, resume at 30/60/90 Hz passed.")
}
