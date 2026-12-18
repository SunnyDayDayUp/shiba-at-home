import com.example.virtualdogwalk.p4e7a91c2.park.*
import com.example.virtualdogwalk.p4e7a91c2.park.autonomy.*
import com.example.virtualdogwalk.p4e7a91c2.room.*
import kotlin.math.*

private val centre=Vec(.0,.0)
private val front=Vec(.0,-1.0)
private const val dt=DogSimulation.STEP

internal fun checkSocial(area:RoomFloor,owner:Vec){
    personalSpace(area,owner)
    for(rate in listOf(30,60,90))for(size in DogSize.entries)touch(area,owner,rate,size)
    recovery()
    roomRecovery(area,owner)
    blockedToy()
    println("Companion passed: yield, detour, following, stopping, hand motion, nuzzle, fatigue, rejected play, lost toy.")
}

private fun personalSpace(area:RoomFloor,owner:Vec){
    val still=RoomSession(area,centre,owner)
    var sidestep=false
    var nearest=10.0
    repeat(210){
        val p=owner+front*(it*dt)
        still.advance(dt,p)
        nearest=min(nearest,p.distance(still.position))
        sidestep=sidestep || still.dog.interaction=="ASIDE"
    }
    check(sidestep && nearest>.46){"frontal step $sidestep $nearest"}
    for(size in DogSize.entries){
        val start=Vec(-1.65,.0)
        val room=RoomSession(area,start+Vec(.0,.90),start,size)
        val dog=room.dog
        val end=start+Vec(2.55,.0)
        var following=0
        repeat(270){
            val p=start+Vec(2.55*it/270,.0)
            room.advance(dt,p)
            if(dog.companion.following)following++
            check((dog.space as IndoorSpace).fits(dog.position,dog.yaw))
        }
        check(following>150 && room.position.x>start.x+.6){"walk $size $following ${room.position}"}
        repeat(72){room.advance(dt,end)}
        check(!dog.companion.following && dog.speed<.1){"stop $size ${dog.speed} ${dog.task}"}
    }
    // The owner is standing across a route. An open room admits a detour,
    // a narrow passage requires waiting for them to clear it.
    for(width in listOf(5.0,1.2)){
        val space=SurfaceMap(Rect(centre,width,6.0),emptyList(),emptyList())
        val d=DogSimulation(space,Vec(.0,-1.75),centre,emptyList())
        d.interactiveMode=true
        val goal=Vec(.0,1.75)
        check(d.command(Cue.GO,goal))
        d.advance(dt)
        check(d.interaction==if(width>2)"ASIDE" else "YIELD")
        repeat(600){
            if(width<2 && it==70)d.owner=Vec(.0,-2.25)
            d.advance(dt)
            check(d.position.distance(d.owner)>.43)
        }
        check(d.position==goal){"detour $width ${d.task} ${d.position}"}
    }
}

private fun touch(area:RoomFloor,owner:Vec,hz:Int,size:DogSize){
    val room=RoomSession(area,centre,owner,size)
    val d=room.dog
    check(room.request(Cue.SIT,front))
    repeat(2*hz){room.advance(1.0/hz,owner)}
    val head=d.motion.pose.pos[6]
    val here=room.position+size.stage(head.flat().rot(d.yaw))
    val y=room.y+size.scale*head.y+.043
    val phases=mutableListOf<String?>()
    fun feed(dx:Double,left:Boolean=false){
        val palm=P3(here.x+dx,y,here.z)
        check(room.hands(d.clock,if(left)palm else null,if(left)null else palm)==null)
        room.advance(1.0/hz,owner)
        if(phases.lastOrNull()!=d.interaction)phases+=d.interaction
    }
    repeat(hz){feed(if(it%2==0).009 else -.009)}
    val bond=room.mind.drives.bond
    repeat(hz){feed(.0)}
    check(abs(room.mind.drives.bond-bond)<1e-6 && d.interaction=="HOLD" && "STROKE" !in phases){"hold $size $hz $phases"}
    repeat(2){
        repeat(hz){feed(.034*sin(2*PI*it/hz))}
        repeat(hz*2){feed(.0)}
    }
    check("STROKE" in phases && phases.count { it=="NUZZLE" }==1){"nuzzle $size $hz $phases"}
    check(room.mind.drives.bond>bond+.04 && d.task==Task.SIT && d.position==centre)
    // Alternating hands must not add up to a single rub.
    repeat(hz){feed(if(it%2==0).023 else -.023,it%2==0)}
    check(!d.pet)
    repeat(hz/3){feed(.0,true)}
    check(d.pet)
    repeat(hz/3){room.advance(1.0/hz,owner)}
    check(!d.pet && d.motion.squint<.05 && d.task==Task.SIT)
    if(hz==90 && size==DogSize.STANDARD)println("Hand phases $phases")
}

private fun recovery(){
    val circuit=ParkSession()
    check(circuit.request(Cue.EXPLORE))
    var rested=false
    var resumed=false
    repeat(90*40){
        circuit.advance(dt)
        if(circuit.dog.clip=="Lie"){
            check(circuit.dog.speed==.0)
            rested=true
        }
        if(rested && circuit.dog.task==Task.ROAM)resumed=true
    }
    check(rested && resumed && !circuit.autonomous)
    val tired=ParkSession(7319,BehaviorProfile(initialFatigue=.96))
    check(tired.request(Cue.WAIT))
    check(!tired.request(Cue.SPRINT) && tired.dog.interaction=="TIRED")
    repeat(130){tired.advance(dt)}
    check(tired.dog.restingLow && tired.dog.clip=="Lie")
    for(cue in listOf(Cue.FETCH,Cue.RETRIEVE,Cue.JUMP,Cue.MOUNT,Cue.CHASE_TAIL)){
        check(!tired.request(cue) && !tired.dog.rising && tired.dog.jumps==0)
    }
    check(tired.request(Cue.PET) && tired.dog.restingLow)
    repeat(7*90){tired.advance(dt)}
    check(!tired.dog.restingLow && tired.mind.drives.fatigue<=.33 && tired.request(Cue.SPRINT))
    val edge=ParkSession(1,BehaviorProfile(initialFatigue=.78))
    check(!edge.request(Cue.FETCH) && !edge.automatic && edge.dog.ball==null)
    repeat(2*90){edge.advance(dt)}
    check(!edge.request(Cue.FETCH) && edge.request(Cue.CALL))
    val shy=ParkSession(1,BehaviorProfile(initialBond=.10))
    check(shy.request(Cue.WAIT))
    repeat(180){
        check(shy.stroke(Vec(.04*sin(PI*min(it,90)/45),.0),.0))
        shy.advance(dt)
        check(shy.dog.interaction!="NUZZLE")
    }
}

private fun roomRecovery(area:RoomFloor,owner:Vec){
    // A long walk for the smallest dog. Exercise the real room controls
    // without overriding drives or inserting a synthetic fatigue value.
    val room=RoomSession(area,Vec(-2.25,.0),owner,DogSize.POCKET)
    check(room.request(Cue.WAIT,front))
    check(room.request(Cue.GO,front,Vec(2.25,.0)))
    repeat(90*17){if(room.dog.clip!="Lie")room.advance(dt,owner)}
    check(room.dog.restingLow && room.dog.clip=="Lie")
    check(!room.startBall(front) && room.game==null && !room.dog.rising)
    check(!room.request(Cue.FETCH,front) && room.dog.ball==null)
    check(!room.request(Cue.SPRINT,front) && room.dog.interaction=="TIRED")
    check(room.request(Cue.PET,front) && room.dog.restingLow)
    repeat(90*9){room.advance(dt,owner)}
    check(!room.dog.restingLow && room.startBall(front))
    room.stopBall()
}

private fun blockedToy(){
    val floor=SurfaceMap(Rect(centre,6.0,6.0),emptyList(),emptyList())
    val d=DogSimulation(floor,Vec(-1.5,.0),Vec(-2.0,1.0),emptyList())
    d.interactiveMode=true
    d.placeToy(Vec(1.5,.0))
    check(d.command(Cue.RETRIEVE))
    val wall=object:WalkSpace by floor{
        override fun clear(a:Vec,b:Vec,radius:Double)=a.x*b.x>.0 && floor.clear(a,b,radius)
    }
    check(!d.refreshSpace(wall) && d.asking && d.interaction=="HELP")
    repeat(55){d.advance(dt)}
    check(!d.retryToy() && d.asking)
    check(d.refreshSpace(floor) && d.retryToy() && !d.asking)
    check(!d.refreshSpace(wall) && d.asking)
    repeat(55){d.advance(dt)}
    check(d.refreshSpace(floor) && !d.retryToy())
    repeat(300){d.advance(dt)}
    check(!d.asking && !d.carrying && d.retrieved==0 && d.looseBall!=null)
    check(d.refreshSpace(floor) && d.command(Cue.RETRIEVE))
    repeat(900){d.advance(dt)}
    check(d.retrieved==1 && !d.offering)
}
