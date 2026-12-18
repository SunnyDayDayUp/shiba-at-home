import com.example.virtualdogwalk.p4e7a91c2.park.*
import com.example.virtualdogwalk.p4e7a91c2.room.*
import kotlin.math.*

fun checkRoom(){
    val owner=Vec(0.0,1.6)
    val front=Vec(0.0,-1.0)
    fun tile(x1:Double,z1:Double,x2:Double,z2:Double,y:Double,label:Surface)=Patch(
        arrayOf(P3(x1,y,z1),P3(x2,y,z1),P3(x2,y,z2),P3(x1,y,z2)),
        intArrayOf(0,1,2,0,2,3),Array(4){label})
    val floor=tile(-3.5,-3.0,3.5,3.0,.05,Surface.FLOOR)
    val table=tile(-.85,-.52,.85,.52,.82,Surface.SOLID)
    val wall=Patch(arrayOf(P3(-1.5,.0,-3.0),P3(-1.5,.0,1.0),P3(-1.5,2.3,-3.0)),
        intArrayOf(0,1,2),Array(3){Surface.SOLID})
    fun scan(vararg data:Patch)=RoomFloor.build(data.toList(),owner)
    check(scan().spawn(owner,front)==null)
    check(scan(table).spawn(owner,front)==null)
    check(scan(tile(-.5,-1.0,.5,1.0,.7,Surface.UNKNOWN)).spawn(owner,front)==null)
    val open=scan(floor)
    val lowFence=scan(floor,tile(-3.5,.12,3.5,.22,.25,Surface.SOLID))
    val highFence=scan(floor,tile(-3.5,.12,3.5,.22,1.35,Surface.SOLID))
    val edgeFloor=scan(tile(-3.5,-.40,3.5,3.0,.05,Surface.FLOOR))
    val rim=RoomFloor.build(listOf(tile(-1.40,-.68,1.40,2.2,.05,Surface.FLOOR)),owner,DogSize.SMALL)
    val divided=scan(tile(-1.40,-1.8,1.40,2.2,.05,Surface.FLOOR),tile(-1.4,.10,1.4,.20,.25,Surface.SOLID))
    checkReleaseAndPats(open,scan(),owner,front,lowFence,highFence,edgeFloor,rim,divided)
    checkHandBall(open,owner,front)
    checkSocial(open,owner)
    val seat=tile(-.62,-.38,.62,.38,.50,Surface.TABLE)
    val desk=scan(floor,seat)
    val top=checkNotNull(desk.furniture.at(Vec(.0,.0)))
    check(top.kind==Surface.TABLE && abs(top.height-.45)<.001)
    check(!desk.clear(Vec(.0,.0)))
    check(scan(table,floor).furniture.at(Vec(.0,.0))==null)
    val roomSize=DogSize.SMALL
    val testDog=RoomSession(desk,Vec(.0,1.14),owner,roomSize)
    val edge=Vec(.0,.30)
    val site=checkNotNull(desk.furniture.choose(edge,top,roomSize,testDog.dog.space as IndoorSpace,testDog.dog))
    check(desk.furniture.valid(site,roomSize,desk.forDog(roomSize)))
    fun twice(session:RoomSession,place:Vec,at:Double=1.0):Boolean?{
        var answer:Boolean?=null
        repeat(48){i->
            val palm=P3(place.x,.50+.055+.045*(1+cos(2*PI*i/24)),place.z)
            session.hands(at+i/60.0,null,palm)?.let { answer=it }
        }
        return answer
    }
    fun sensed(data:List<Patch>,old:RoomFloor?=null,origin:Vec=owner)=
        RoomFloor.build(data,origin,roomSize,old)
    // Exercise the same semantic map that is handed to the live planner.
    for((surface,kind) in listOf(Surface.TABLE to Kind.TABLE,Surface.SOFA to Kind.SOFA,
        Surface.CHAIR to Kind.CHAIR,Surface.BED to Kind.BED)){
        val objects=listOf(floor,tile(-.60,-.28,.60,.28,.50,surface))
        val first=sensed(objects)
        val second=sensed(objects,first,Vec(.32,.60))
        check(first.landmarks.isEmpty() && second.landmarks.single().kind==kind)
        check(second.landmarks.single().area.center.length()<.05)
        check(!second.clear(Vec(.0,.0)) && sensed(listOf(floor),second).landmarks.isEmpty())
        val curious=RoomSession(first,Vec(.0,1.26),Vec(.82,1.72),roomSize)
        check(curious.update(second))
        var approached=false
        var sniffed=false
        repeat(90*90){
            if(!sniffed){
                curious.advance(1.0/90,Vec(.82,1.72),front)
                if(curious.mind.landmark==kind){
                    if(curious.dog.task==Task.GO)approached=true
                    if(curious.dog.task==Task.SNIFF)sniffed=true
                }
                check(!curious.elevated && second.clear(curious.position,radius=.0))
            }
        }
        check(approached && sniffed){"No approach and sniff for $kind"}
    }
    val full=sensed(listOf(floor))
    val sniffNear=RoomSession(full,Vec(.0,.0),Vec(.0,.53),roomSize)
    check(sniffNear.request(Cue.SNIFF,front))
    repeat(210){sniffNear.advance(1.0/90,Vec(.0,.53),front)}
    check(sniffNear.position.length()<.001)
    val seen=RoomSession(full,Vec(.0,.82),owner,roomSize)
    check(seen.request(Cue.WAIT,front))
    val anchored=seen.position
    for(i in 0..60){
        val gaze=if(i%2==0)front else front*(-1.0)
        seen.advance(1.0/60,owner,gaze)
        check(seen.mind.canInvite(seen.dog)==(i%2==0))
        check(seen.position==anchored && seen.dog.task==Task.REST)
    }
    check(seen.extraBlock(Cue.RETRIEVE)!=null)
    for((cue,expected) in listOf(Cue.INVITE to Task.INVITE,Cue.CHASE_TAIL to Task.CHASE_TAIL,
        Cue.SNEEZE to Task.SNEEZE,Cue.SWAT to Task.DAZED,Cue.PAT to Task.PLACE)){
        check(seen.extraBlock(cue)==null && seen.request(cue,front,if(cue==Cue.PAT)seen.position else null))
        check(seen.dog.task==expected)
        check(seen.request(Cue.WAIT,front))
    }
    check(seen.startBall(front) && seen.extraBlock(Cue.SWAT)!=null)
    seen.stopBall()
    check(seen.extraBlock(Cue.RETRIEVE)==null)
    println("Room integration passed: 4 furniture types, autonomous approach and sniff, view-aware invitation, anchored wait, action guards.")
    val stable=sensed(listOf(floor),full)
    val partial=listOf(tile(-1.0,-1.0,-.04,1.0,.05,Surface.FLOOR),
        tile(.04,-1.0,1.0,1.0,.05,Surface.FLOOR))
    val hole=Vec(.02,.02)
    check(!sensed(partial,full).clear(hole,radius=.0))
    var faded=stable
    repeat(3){
        faded=sensed(partial,faded,Vec(.24,.72))
        check(faded.retained>0 && faded.clear(hole,radius=.0))
    }
    check(!sensed(partial,faded).clear(hole,radius=.0))
    check(!sensed(emptyList(),stable).clear(hole,radius=.0))
    check(!sensed(partial+tile(-.04,-.04,.04,.04,.52,Surface.SOLID),stable).clear(hole,radius=.0))

    // A 38 cm coffee table, one missing column and a flat, unlabelled half.
    val low=tile(-.42,-.29,.42,.29,.43,Surface.TABLE)
    val complete=sensed(listOf(floor,low))
    val halves=listOf(floor,tile(-.42,-.29,.0,.29,.43,Surface.TABLE),
        tile(.04,-.29,.42,.29,.43,Surface.UNKNOWN))
    val repaired=sensed(halves,complete)
    check(repaired.furniture.at(hole)!=null && sensed(halves,repaired).furniture.at(hole)==null)
    val coffee=RoomSession(complete,Vec(.0,1.14),owner,roomSize)
    check(coffee.update(repaired))
    fun tapAt(session:RoomSession,point:Vec,y:Double){
        repeat(48){i->
            val palm=P3(point.x,y+.074+.047*(1+cos(2*PI*i/24)),point.z)
            session.hands(1+i/60.0,null,palm)
        }
        check(session.patCount==1){session.diagnostics}
    }
    tapAt(coffee,Vec(-.04,.185),.43)
    check(coffee.site!=null){coffee.handHint+coffee.patReport}
    repeat(630){coffee.advance(1.0/90,owner)}
    check(coffee.dog.staying && abs(coffee.dog.height*roomSize.scale-.38)<.001)
    val narrow=sensed(listOf(tile(-.16,-1.0,.16,1.0,.05,Surface.FLOOR)))
    val recall=RoomSession(narrow,Vec(.0,-.46),owner,roomSize)
    check(recall.update(narrow))
    tapAt(recall,Vec(.0,.43),.05)
    check(recall.dog.task==Task.GO && !recall.free){recall.handHint+recall.patReport}
    repeat(480){recall.advance(1.0/90,owner)}
    check(recall.position.z>.35 && recall.dog.task==Task.REST){recall.dog.task.toString()}
    val handRoom=RoomSession(full,Vec(.76,.0),owner,roomSize)
    check(handRoom.startBall(front))
    val ball=checkNotNull(handRoom.game)
    val near=ball.point+P3(.23,.08,.0)
    val far=near+P3(.0,.75,.0)
    ball.input(.0,Grip(far,.9),Grip(near,.1))
    check(ball.highlight)
    ball.input(.12,Grip(far,.9),Grip(near+P3(.07,.0,.0),.60))
    check(ball.held && ball.grabs==1)
    ball.input(.49,null,null)
    // A relaxed, distant hand that happens to point at the ball must not
    // pull it back automatically after a throw.
    val ray=(ball.point-far).unit()
    ball.input(.50,Grip(far,.12,far,ray),null)
    ball.input(.52,Grip(far,.57,far,ray),null)
    check(!ball.held)
    ball.assist(.525)
    ball.input(.53,Grip(far,.9),null)
    check(!ball.held)
    ball.input(.56,Grip(far,.1),null)
    ball.input(.61,Grip(far,.65),null)
    check(ball.held && ball.grabs==2)
    ball.input(.96,null,null)
    repeat(10){ball.input(1.0+it*.02,null,Grip(ball.point+P3(.08,.08,.0),.68))}
    check(ball.held && ball.grabs==3)

    val pocketRoom=sensed(listOf(tile(-.49,-.56,.49,.56,.05,Surface.FLOOR)))
    val guest=Vec(.0,.18)
    val quick=RoomSession(pocketRoom,Vec(.0,-.18),guest,roomSize)
    check(quick.request(Cue.FETCH,Vec(1.0,.0)) && quick.game?.quick==true)
    repeat(900){quick.advance(1.0/90,guest)}
    check(quick.game==null && quick.dog.retrieved==1){quick.dog.task.toString()}
    println("Room recovery passed: bounded floor history, 38 cm mixed coffee table, narrow recall, assisted grips and one-tap retrieval.")
    // The route may disappear during the bite or after setting off home.
    // In both cases the dog keeps the ball and resumes when the wall is gone.
    val closed=sensed(listOf(floor,tile(-3.5,.49,3.5,.57,.79,Surface.SOLID)))
    for(blockAt in listOf(Task.PICK,Task.RETURN)){
        val session=RoomSession(full,Vec(.0,.91),owner,roomSize)
        val d=session.dog
        val toy=roomSize.simulation(Vec(.0,-.55))
        d.handToy(toy,DogSimulation.RADIUS)
        check(d.command(Cue.RETRIEVE))
        repeat(600){if(d.task!=blockAt)session.advance(1.0/90,owner)}
        check(d.task==blockAt && session.update(closed))
        repeat(270){session.advance(1.0/90,owner)}
        check(d.carrying && d.returnBlocked && !d.offering && d.retrieved==0)
        check(session.request(Cue.CALL,front) && d.carrying && d.returnBlocked)
        check(session.update(full))
        repeat(700){if(!d.offering)session.advance(1.0/90,owner)}
        check(d.offering && d.carrying && session.position.distance(owner)<.86)
        check(d.takeBall() && d.retrieved==1)
    }
    // The pickup itself fits but a U-turn by the ball does not.
    val alcove=sensed(listOf(tile(-.16,.0,.16,1.0,.05,Surface.FLOOR),
        tile(-.88,.76,.88,2.40,.05,Surface.FLOOR)))
    val visitor=Vec(.0,1.95)
    val retreat=RoomSession(alcove,Vec(.0,1.22),visitor,roomSize)
    val courier=retreat.dog
    courier.handToy(roomSize.simulation(Vec(.0,.22)),DogSimulation.RADIUS)
    check(courier.command(Cue.RETRIEVE))
    var reversed=false
    repeat(1200){
        if(!courier.offering)retreat.advance(1.0/90,visitor)
        if(courier.backing)reversed=true
        check((courier.space as IndoorSpace).fits(courier.position,courier.yaw))
    }
    check(reversed && courier.offering && courier.carrying){"reverse=$reversed task=${courier.task} reason=${courier.reason}"}
    println("Delivery passed: route blocked at bite or return, recall while carrying, restored offer and reverse out of narrow pickup.")
    // A low table at the HMD projection blocks every foot-level spawn ray.
    val seated=sensed(listOf(floor,tile(-.80,1.18,.80,2.0,.43,Surface.TABLE)))
    val handsFree=RoomSession(seated,Vec(.0,.50),owner,roomSize)
    check(handsFree.startBall(front,1.30))
    val offered=checkNotNull(handsFree.game)
    val fixed=offered.point
    check(offered.hovering && fixed.y>.43 && handsFree.dog.ball!=null)
    repeat(30){handsFree.advance(1.0/90,owner,Vec(1.0,.0))}
    check(offered.point==fixed)
    val hand=fixed+P3(.45,.0,.0)
    offered.input(.5,null,Grip(hand,.1))
    offered.input(.54,null,Grip(hand,.9))
    check(offered.held)
    offered.input(.90,null,null)
    check(offered.hovering && offered.point==fixed)
    handsFree.stopBall()
    check(seated.clear(roomSize.stage(checkNotNull(handsFree.dog.ball)),radius=.0))

    // The first approach disappears during the chase. There is still
    // room at the other side of the toy, so keep the same toy and intent.
    val reroute=RoomSession(full,Vec(.0,.94),owner,roomSize)
    val fetch=reroute.dog
    fetch.handToy(Vec(.0,.0),DogSimulation.RADIUS)
    check(fetch.command(Cue.RETRIEVE))
    val firstStance=fetch.route.last()
    val changed=sensed(listOf(floor,tile(-.04,.30,.04,.36,.82,Surface.SOLID)))
    check(reroute.update(changed))
    check(fetch.task==Task.FETCH && fetch.route.last()!=firstStance)
    repeat(1200){
        if(!fetch.offering)reroute.advance(1.0/90,owner)
        check((fetch.space as IndoorSpace).fits(fetch.position,fetch.yaw))
    }
    check(fetch.offering && fetch.carrying){"detour ${fetch.task} ${fetch.reason} ${fetch.pickupReason}"}
    // A straight aisle with no turning bay still permits a reverse delivery.
    val aisle=sensed(listOf(tile(-.14,-1.4,.14,1.76,.05,Surface.FLOOR)))
    val straight=RoomSession(aisle,Vec(.0,.95),owner,roomSize)
    val returning=straight.dog
    returning.handToy(roomSize.simulation(Vec(.0,-.42)),DogSimulation.RADIUS)
    check(returning.command(Cue.RETRIEVE)){returning.pickupReason}
    var reversedInAisle=false
    repeat(1500){
        if(!returning.offering)straight.advance(1.0/90,owner)
        if(returning.backing)reversedInAisle=true
        check((returning.space as IndoorSpace).fits(returning.position,returning.yaw))
    }
    check(reversedInAisle && returning.offering && straight.position.distance(owner)<.68)
    // 40 cm of usable top, 38 cm high, with a coplanar unlabelled seam.
    val slim=sensed(listOf(floor,tile(-.44,-.20,.0,.20,.43,Surface.TABLE),
        tile(.0,-.20,.04,.20,.43,Surface.SOLID),tile(.04,-.20,.44,.20,.43,Surface.TABLE)))
    val jumper=RoomSession(slim,Vec(.0,.95),owner,roomSize)
    check(jumper.update(slim))
    tapAt(jumper,Vec(.10,.16),.43)
    check(jumper.site!=null){jumper.handHint+jumper.patReport}
    repeat(630){
        jumper.advance(1.0/90,owner)
        if(jumper.dog.task==Task.PERCH)for(joint in listOf(17,22,32,36)){
            val paw=jumper.position+roomSize.stage(jumper.dog.motion.pose.pos[joint].flat().rot(jumper.dog.yaw))
            check(abs(paw.z)<.20 && abs(paw.x)<.44)
        }
    }
    check(jumper.dog.staying)
    check(jumper.request(Cue.CALL,front))
    repeat(750){jumper.advance(1.0/90,owner)}
    check(jumper.dog.jumps==1 && !jumper.elevated)
    println("Live-room cases passed: hovering pickup, changed stance, reverse delivery and narrow coffee table.")
    val unlabelled=scan(floor,tile(-.62,-.38,.62,.38,.50,Surface.UNKNOWN))
    val fallback=RoomSession(unlabelled,Vec(.0,1.14),owner,roomSize)
    check(fallback.update(unlabelled) && fallback.startBall(front))
    check(twice(fallback,edge)==true && fallback.game==null && fallback.site?.kind==Surface.FLAT)
    check(testDog.update(desk) && testDog.startBall(front))
    check(twice(testDog,edge)==true){testDog.handHint}
    repeat(600){i->
        if(i%40==0)check(testDog.update(desk))
        testDog.advance(1.0/90,owner)
    }
    check(testDog.dog.staying && abs(testDog.dog.height*roomSize.scale-.45)<.001)
    val pinned=testDog.position
    check(!testDog.update(open) && testDog.paused)
    testDog.advance(.08,owner)
    check(testDog.position==pinned && testDog.update(desk))
    check(testDog.request(Cue.CALL,front))
    repeat(700){i->
        if(i%40==0)check(testDog.update(desk))
        testDog.advance(1.0/90,owner)
    }
    check(testDog.dog.jumps==1 && testDog.dog.height==.0 && testDog.site==null)
    check(desk.clear(testDog.position,radius=.17*roomSize.scale))
    val pocket=RoomSession(desk,Vec(.0,1.14),owner,DogSize.POCKET)
    check(pocket.update(desk) && twice(pocket,edge)==false && pocket.site==null)
    val mini=RoomSession(desk,Vec(.0,1.14),owner,DogSize.MINI)
    check(mini.update(desk) && twice(mini,edge)==true){mini.handHint}
    repeat(720){mini.advance(1.0/90,owner)}
    check(mini.dog.staying && abs(mini.dog.height*.40-.45)<.001)
    // A throw may pass OVER the top, never through it.
    val a=Vec(.0,1.0);val b=Vec(.0,-1.0)
    check(desk.furniture.clearArc(a,b,.90,.45,.025))
    check(!desk.furniture.clearArc(a,b,.12,.15,.025))
    val box=tile(-.12,-.2,.12,.24,.76,Surface.SOLID)
    val clutter=scan(box,floor,seat)
    check(!clutter.furniture.valid(site,roomSize,clutter.forDog(roomSize)))
    for(label in listOf(Surface.TABLE,Surface.CHAIR,Surface.BED,Surface.SOFA)){
        val tinySeat=scan(tile(-.095,-.09,.095,.09,.50,label),floor)
        val surface=checkNotNull(tinySeat.furniture.at(Vec(.0,.0)))
        check(surface.kind==label)
        check(tinySeat.furniture.choose(Vec(.0,.0),surface,roomSize,tinySeat.forDog(roomSize),testDog.dog)==null)
    }
    println("Furniture passed: support, edge offset, labels, clutter, insufficient area and floor separation.")
    val strip=scan(tile(-.24,-1.0,.24,1.0,.05,Surface.FLOOR))
    val tiny=scan(tile(-.13,-.13,.13,.13,.05,Surface.FLOOR))
    // An adult fits lengthwise, but not crosswise. It must stop before turning into a wall.
    val corridor=strip.forDog(DogSize.STANDARD)
    val centre=Vec(.0,.0)
    check(corridor.fits(centre,.0) && !corridor.fits(centre,PI/2))
    check(!corridor.canTurn(centre,.0,PI))
    check(strip.spawn(owner,front)!=null)
    val walker=RoomSession(strip,Vec(.0,-.42),owner)
    check(walker.dog.command(Cue.GO,Vec(.0,.42)))
    repeat(160){
        walker.advance(1.0/90,owner)
        check(corridor.fits(walker.position,walker.dog.yaw))
    }
    check(walker.position.z>.38)
    val reverseStart=RoomSession(strip,Vec(.0,.42),owner)
    check(cos(reverseStart.dog.yaw)<-.9)
    repeat(90*30){
        reverseStart.advance(1.0/90,owner)
        check(corridor.fits(reverseStart.position,reverseStart.dog.yaw))
    }
    check(reverseStart.dog.distance>.24){"No autonomous progress in the aisle"}
    val partition=scan(floor,tile(-3.5,.09,3.5,.21,.82,Surface.SOLID))
    val sameSide=checkNotNull(partition.spawn(owner,front))
    check(sameSide.z>.21)
    val separated=RoomSession(partition,Vec(.0,-1.0),owner)
    check(!separated.request(Cue.CALL,front) && separated.dog.task!=Task.RECALL)
    val stay=RoomSession(open,centre,owner)
    check(stay.request(Cue.WAIT,front))
    repeat(6){
        check(!stay.update(scan()) && stay.paused)
        stay.advance(.09,Vec(.0,-1.5))
        check(stay.position==centre && stay.dog.clock==.0)
        check(stay.update(open) && !stay.paused && !stay.free)
    }
    check(tiny.spawn(owner,front,DogSize.MINI)==null)
    check(tiny.spawn(owner,front,DogSize.POCKET)!=null)
    check(DogSize.entries.map{it.sideCm}==listOf(18,33,52,85))
    for(size in DogSize.entries){
        val area=RoomFloor.build(listOf(if(size.percent<=40)
            tile(-.20,-1.0,.20,1.0,.05,Surface.FLOOR) else floor),owner,size)
        check(area.cell==size.cell)
        check(scan().spawn(owner,front,size)==null && scan(table).spawn(owner,front,size)==null)
        val spot=checkNotNull(area.spawn(owner,front,size))
        val live=RoomSession(area,spot,owner,size)
        check(live.position.distance(spot)<1e-6 && live.update(area))
        check(live.dog.space.clear(live.dog.position))
        check(!live.update(scan()))
        check(live.update(area))
        val target=Vec(.04,-.36)
        if(size==DogSize.MINI){
            // Standing fits this strip, lying down requires a wider patch.
            check(!live.request(Cue.PAT,front,target))
            check(live.update(open))
        }
        check(live.request(Cue.PAT,front,target)){ "pat rejected for $size" }
        repeat(720){
            live.advance(1.0/90,owner)
            check(live.dog.space.clear(live.dog.position))
        }
        check(live.position.distance(target)<.012 && live.dog.clip=="Lie")
        val head=live.dog.motion.pose.pos[6]
        val touch=live.position+size.stage(head.flat().rot(live.dog.yaw))
        repeat(20){ live.hands(it/90.0,P3(touch.x,live.y+head.y*size.scale+.04,touch.z),null) }
        check(live.dog.clip=="Pet")
        // Transition from a patted lie to a seated hold without losing the target.
        check(live.request(Cue.SIT,front))
        repeat(180){live.advance(1.0/90,owner)}
        check(!live.free && live.dog.clip=="Sit" && live.position.distance(target)<.012)
        val seatedHead=live.dog.motion.pose.pos[6]
        val palm=live.position+size.stage(seatedHead.flat().rot(live.dog.yaw))
        repeat(20){live.hands(3+it/90.0,null,P3(palm.x,live.y+seatedHead.y*size.scale+.04,palm.z))}
        check(live.dog.clip=="Pet" && live.dog.sit==1.0)
        check(live.request(Cue.EXPLORE,front))
        repeat(60){live.advance(1.0/90,owner)}
        check(live.free && live.dog.sit==.0)
        val split=scan(floor,table).forDog(size)
        check(!split.clear(size.simulation(owner),size.simulation(Vec(.0,-1.6))))
        check(!split.clearThrow(size.simulation(owner),size.simulation(Vec(.0,-1.6))))
    }
    println("Room sizes passed: tight floors, spawn, rescan, obstacles, pat and head touch.")
    val tricks=RoomSession(open,Vec(.0,.0),owner)
    repeat(3){ check(tricks.request(Cue.PET,front)); tricks.advance(.08,owner) }
    check(tricks.dog.task==Task.CHASE_TAIL)
    // A rescan can invalidate the wider pivot while the standing dog still fits.
    val tight=scan(tile(-.47,-.47,.47,.47,.05,Surface.FLOOR))
    check(tricks.update(tight))
    tricks.advance(.05,owner)
    check(tricks.dog.task==Task.REST && !tricks.dog.command(Cue.CHASE_TAIL))
    repeat(2){ check(tricks.request(Cue.SNIFF,front)); tricks.advance(.08,owner) }
    check(tricks.dog.task==Task.SNEEZE)
    val map=scan(wall,table,floor)
    check(abs(map.level-.05)<.001)
    check(map.landing==null && map.clear(owner) && !map.clear(Vec(.0,.0)))
    check(!map.clear(Vec(-2.0,.5),Vec(-1.0,.5)) && !map.clear(Vec(3.4,.0)))
    check(!map.clearThrow(owner,Vec(.0,-2.0)))
    val spawn=checkNotNull(map.spawn(owner,front))
    check(map.clear(spawn))
    val goal=Vec(.0,-1.8)
    val route=checkNotNull(Navigator(map).route(owner,goal))
    check(route.size>1 && route.last()==goal)
    var last=owner
    for(p in route){check(map.clear(last,p));last=p}
    val blocked=RoomSession(open,owner,goal)
    check(blocked.dog.command(Cue.GO,goal))
    check(blocked.update(map) && blocked.dog.route.size>1)
    check(blocked.dog.route.last()==goal)
    check(!blocked.update(scan()))
    val play=RoomSession(open,Vec(1.0,.0),owner)
    check(play.request(Cue.FETCH,front))
    repeat(900){play.advance(1.0/90,owner)}
    check(play.dog.retrieved==1)
    val room=RoomSession(map,spawn,owner)
    var maxSpeed=.0
    val tasks=mutableSetOf<Task>()
    repeat(90*90){step->
        if(step%90==0)check(room.update(map))
        room.advance(1.0/90,owner)
        val dog=room.dog
        check((dog.space as IndoorSpace).fits(dog.position,dog.yaw) && dog.motion.pose.packed.all{ it.isFinite() })
        tasks.add(dog.task)
        maxSpeed=max(maxSpeed,dog.speed)
    }
    check(room.dog.distance>4 && maxSpeed>1 && Task.GO in tasks)
    check(room.request(Cue.WAIT,front))
    repeat(270){room.advance(1.0/90,owner)}
    check(!room.free && room.dog.speed==.0)
    check(room.request(Cue.EXPLORE,front) && room.free)
    checkPats(map,owner,goal)
    println("Room: 90s, travel=${room.dog.distance}, peak=$maxSpeed, tasks=$tasks. Blocked edges, detour, rescan, fetch, stop and resume passed.")
}

private fun checkPats(map:RoomFloor,owner:Vec,goal:Vec) {
    val index=P3(-.035,.0,-.078)
    val little=P3(.035,.0,-.073)
    val tip=P3(.0,.0,-.171)
    check(PatDetector.openDown(false,P3(),index,little,tip))
    check(PatDetector.openDown(true,P3(),little,index,tip))
    check(!PatDetector.openDown(true,P3(),index,little,tip))
    check(!PatDetector.openDown(false,P3(),index,little,tip*.36))
    check(!PatDetector.openDown(false,P3(),index,little,P3(.0,.16,.0)))
    for(hz in listOf(30,60,90)){
        val session=RoomSession(map,owner,owner)
        val dog=session.dog
        var t=.0
        val hits=mutableListOf<Boolean>()
        fun feed(p:P3?,left:Boolean){
            t+=1.0/hz
            session.hands(t,if(left)p else null,if(left)null else p)?.let { hits+=it }
        }
        fun pat(pt:Vec,left:Boolean=true,base:Double=.083,span:Double=.146){
            val n=hz*2/5
            repeat(n){ i->
                val y=base+span*(1+cos(2*PI*i/n))*.5
                feed(P3(pt.x+.009*sin(i.toDouble()),map.level+y,pt.z),left)
            }
        }
        repeat(2){pat(goal,base=.47)} // high wave
        repeat(2){pat(goal,span=.025)} // jitter
        pat(goal);pat(goal,false)
        feed(null,true);feed(null,false)
        pat(goal);pat(goal+Vec(.33,.0))
        feed(null,true);pat(goal)
        t+=.3;pat(goal)
        check(hits.isEmpty() && session.free)
        t+=1.0;repeat(2){pat(Vec(.0,.0))}
        check(hits==listOf(false) && session.free) // the scanned table
        t+=1.5;repeat(4){pat(goal,false)}
        check(hits==listOf(false,true) && !session.free && dog.task==Task.PLACE && dog.route.size>1)
        val clips=mutableSetOf<String>()
        repeat(12*hz){
            session.advance(1.0/hz,owner)
            check((dog.space as IndoorSpace).fits(dog.position,dog.yaw))
            clips+=dog.clip
        }
        check(dog.position.distance(goal)<.012 && dog.clip=="Lie" && "Watch" in clips && "LieDown" in clips)
        check(!session.request(Cue.PAT,Vec(.0,.0),Vec(.0,.0)) && dog.clip=="Lie")
        t+=12.0
        val head=dog.motion.pose.pos[6]
        val touch=dog.position+head.flat().rot(dog.yaw)
        repeat(hz/4){ feed(P3(touch.x,session.y+head.y+.05,touch.z),true) }
        check(dog.clip=="Pet" && dog.lie==1.0)
        repeat(hz){
            val dx=.035*sin(it*2*PI/hz)
            feed(P3(touch.x+dx,session.y+head.y+.05,touch.z),true)
            session.advance(1.0/hz,owner)
        }
        check(dog.motion.squint>.5 && dog.position.distance(goal)<.012){"rub $hz ${dog.interaction} ${dog.motion.squint} ${dog.caress.strength}"}
        repeat(hz/3){session.advance(1.0/hz,owner)}
        check(!dog.pet && dog.motion.squint<.05)
        repeat(4*hz){session.advance(1.0/hz,owner)}
        check(dog.clip=="Lie")
        check(session.request(Cue.EXPLORE,Vec(.0,-1.0)) && session.free)
        session.advance(.06,owner)
        check(dog.clip=="Rise" && dog.speed==.0)
        repeat(hz){session.advance(1.0/hz,owner)}
        check(dog.lie==.0 && dog.task!=Task.SETTLE)
    }
    println("Room gesture: both hands, orientation, hand loss, cooldown, reachable floor, lie, pet and release passed at 30/60/90 Hz.")
}

private fun checkHandBall(area:RoomFloor,owner:Vec,front:Vec){
    for(size in DogSize.entries){
        val room=RoomSession(area,Vec(.9,.0),owner,size)
        check(room.startBall(front))
        val game=checkNotNull(room.game)
        val initial=game.point
        game.input(.01,null,Grip(initial,.0))
        check(game.highlight)
        game.input(.04,null,Grip(initial,1.0))
        check(game.held)
        game.input(.35,null,null)
        check(!game.held && !game.flying && game.point==initial)
        val high=initial+P3(.0,.75,.0)
        fun grab(now:Double){
            val target=game.point
            game.input(now,Grip(high,.0,high,(target-high).unit()),null)
            game.input(now+.03,Grip(high,1.0,high,(target-high).unit()),null)
            check(game.held)
        }
        grab(.5)
        game.input(.56,Grip(high,.0),null)
        repeat(50){room.advance(1.0/90,owner)}
        check(!game.held && !game.flying && !game.fetching && game.point.flat()==initial.flat())
        grab(1.2)
        for(i in 1..6)game.input(1.23+i*.02,Grip(high+P3(.0,.01*i,-.055*i),1.0),null)
        game.input(1.37,Grip(high,.0),null)
        check(game.flying)
        val dog=room.dog
        repeat(90*15){if(!dog.offering)room.advance(1.0/90,owner)}
        check(dog.offering && dog.carrying && !game.held){"no offer $size ${dog.task} ${game.status}"}
        fun mouth():P3{
            val p=size.stage(checkNotNull(dog.ball))
            return P3(p.x,room.y+dog.ballY*size.scale,p.z)
        }
        // No remote or single-frame grab. Different hands cannot share the timer.
        repeat(18){
            val now=dog.clock+2
            val close=Grip(mouth(),1.0)
            val far=Grip(mouth()+P3(.0,.30,.0),1.0)
            game.input(now,if(it%2==0)close else far,if(it%2!=0)close else far)
            room.advance(1.0/90,owner)
            check(dog.offering && !game.held)
        }
        val hand=mouth()
        repeat(12){
            game.input(dog.clock+2,null,Grip(hand,1.0))
            room.advance(1.0/90,owner)
        }
        check(game.held && game.point==hand && !game.fetching && !dog.carrying && dog.retrieved==1)
        val release=dog.clock+2
        for(i in 1..7)game.input(release+i*.02,null,Grip(hand+P3(.0,.025*i,-.045*i),1.0))
        game.input(release+.16,null,Grip(hand,.0))
        check(game.flying)
        repeat(90*16){room.advance(1.0/90,owner)}
        check(dog.retrieved==2 && !game.fetching && !dog.carrying){"hand throw $size ${dog.task} ${game.status}"}
        room.stopBall()
    }
    println("Hand ball passed: grab, ray pickup, tracking loss, drop, throw, offer, catch, rethrow and timeout.")
}

private fun checkReleaseAndPats(area:RoomFloor,missing:RoomFloor,owner:Vec,front:Vec,
    lowFence:RoomFloor,highFence:RoomFloor,edgeFloor:RoomFloor,rim:RoomFloor,divided:RoomFloor){
    fun release(pause:Int,speed:Double,raised:Double,map:RoomFloor=area,up:Double=.0):Pair<RoomSession,HandBall>{
        val session=RoomSession(map,Vec(.85,.83),owner,DogSize.SMALL)
        check(session.startBall(front))
        val game=checkNotNull(session.game)
        val origin=game.point+P3(.0,raised-.12*up,.0)
        game.input(.0,Grip(origin,.0,origin,P3(.0,-1.0,.0)),null)
        game.input(.02,Grip(origin,1.0,origin,P3(.0,-1.0,.0)),null)
        check(game.held)
        for(i in 1..6+pause){
            val point=origin+P3(.0,.02*up*min(i,6),-.02*speed*min(i,6))
            game.input(.02+i*.02,Grip(point,1.0),null)
        }
        game.input(.16+pause*.02,Grip(origin+P3(.0,.12*up,-.12*speed),.0),null)
        return session to game
    }
    for(i in 0..11){
        val (s,g)=release(i,2.5,1.0)
        val expected=2.5*sqrt(2.0/9.81)*1.65
        check(abs(g.horizontalDistance-expected)<.001){g.report}
        check("delayMs=${(i+1)*20}" in g.report){g.report}
        repeat(90*16){s.advance(1.0/90,owner)}
        check(s.dog.retrieved==1 && g.fetchCount==1){g.report}
    }
    // The headset logged 2.81 m/s. Use a synthetic 60 cm horizontal
    // release so the old gain would give about 1.35 m. The ball clears a
    // low fence even though the dog has no path across the room.
    val (_,openThrow)=release(0,2.81,.60)
    val (blocked,over)=release(10,2.81,.60,lowFence)
    check(over.horizontalDistance in 1.60..1.64 && "reason=clear" in over.report){over.report}
    check(abs(over.horizontalDistance-openThrow.horizontalDistance)<.001)
    check(over.fetchCount==0 && !over.fetching && blocked.dog.pickupReason.isEmpty())
    repeat(18){blocked.advance(1.0/90,owner)}
    check(over.flying && over.fetchCount==0 && blocked.dog.task!=Task.FETCH)
    repeat(95){blocked.advance(1.0/90,owner)}
    check(over.fetchCount==1 && blocked.dog.asking && !blocked.dog.carrying && over.point.z<.0)
    check(blocked.position.z>.22 && blocked.dog.retrieved==0)
    check(blocked.update(area))
    repeat(1200){blocked.advance(1.0/90,owner)}
    check(blocked.dog.retrieved==1 && !over.fetching)
    val (_,stopped)=release(0,2.81,.60,highFence)
    check(stopped.horizontalDistance in .45.. .63 && "reason=obstacle" in stopped.report){stopped.report}
    val (_,edge)=release(0,2.81,.60,edgeFloor)
    check(edge.horizontalDistance in 1.10..1.25 && "reason=floor" in edge.report){edge.report}
    println("Ball range passed: open=${openThrow.horizontalDistance}, low fence=${over.horizontalDistance}, wall=${stopped.horizontalDistance}, floor edge=${edge.horizontalDistance}.")
    // Replay measured release speeds and heights with synthetic geometry.
    val (edgeRoom,atRim)=release(0,3.18,.83,rim,.19)
    check(atRim.horizontalDistance in 1.37..1.45 && "reason=floor" in atRim.report){atRim.report}
    repeat(1200){if(!edgeRoom.dog.offering)edgeRoom.advance(1.0/90,owner)}
    check(edgeRoom.dog.offering && edgeRoom.dog.carrying){atRim.status+edgeRoom.dog.pickupReason}
    val (late,manual)=release(5,2.48,.53,area,-.74)
    check(manual.horizontalDistance in 1.06..1.10){manual.report}
    repeat(40){late.advance(1.0/90,owner)}
    check(late.dog.task==Task.FETCH)
    val landed=manual.point
    check(late.update(divided))
    repeat(590){late.advance(1.0/90,owner)}
    check(!late.dog.asking && manual.waitingForPath && manual.point==landed && late.dog.retrieved==0)
    check(late.update(area) && late.dog.task==Task.FETCH && manual.fetchCount==2)
    repeat(1200){if(!late.dog.offering)late.advance(1.0/90,owner)}
    check(late.dog.offering && manual.fetching)
    repeat(310){late.advance(1.0/90,owner)}
    check(late.dog.retrieved==1 && !manual.fetching)
    for(reclaim in listOf(true,false)){
        val (room,g)=release(5,2.48,.53,area,-.74)
        repeat(40){room.advance(1.0/90,owner)}
        check(room.update(divided))
        repeat(if(reclaim)400 else 1150){room.advance(1.0/90,owner)}
        check(g.waitingForPath==reclaim && (g.point-landed).length()<1e-6){
            "reclaim=$reclaim waiting=${g.waitingForPath} task=${room.dog.task} delta=${g.point-landed}"
        }
        if(reclaim){
            g.assist(5.0)
            val palm=landed+P3(.0,.7,.0)
            g.input(5.1,Grip(palm,.0),null)
            g.input(5.2,Grip(palm,1.0),null)
            check(g.held && !g.fetching)
        }
        check(room.update(area) && g.fetchCount==1 && room.dog.task!=Task.FETCH)
    }
    println("Manual fetch passed: rim=${atRim.horizontalDistance}, replan=${manual.horizontalDistance}, late scan after 6.55s, regrab and expiry.")
    val (short,ball)=release(3,.48,.09)
    check(ball.horizontalDistance in .025.. .14){ball.report}
    repeat(90*16){short.advance(1.0/90,owner)}
    check(short.dog.retrieved==1 && ball.fetchCount==1)
    val (recall,placed)=release(13,2.5,1.0)
    check(!placed.canCollect)
    repeat(90){recall.advance(1.0/90,owner)}
    val sameBall=recall.dog.ball
    check(placed.canCollect && placed.fetchCount==0)
    placed.collect()
    check(placed.fetching && !placed.canCollect && recall.dog.ball==sameBall && placed.releaseCount==1)
    repeat(1100){if(!recall.dog.offering)recall.advance(1.0/90,owner)}
    check(recall.dog.offering && placed.fetchCount==1)
    val (still,drop)=release(13,2.5,1.0)
    repeat(90){still.advance(1.0/90,owner)}
    check(drop.horizontalDistance==.0 && drop.fetchCount==0)
    fun tap(s:RoomSession){
        repeat(48){i->
            val hand=P3(-.55,area.level+.055+.036*(1+cos(2*PI*i/24)),.25)
            s.hands(2+i/60.0,null,hand)
        }
        check(s.firstCount>=1 && s.patCount==1){s.handHint}
    }
    tap(still)
    check(still.game==null && still.dog.task==Task.PLACE)
    val recovering=RoomSession(area,Vec(.85,.0),owner,DogSize.SMALL)
    check(!recovering.update(missing))
    tap(recovering)
    check(recovering.paused && recovering.dog.clock==.0)
    check(recovering.update(area) && recovering.dog.task==Task.PLACE)
    val expired=RoomSession(area,Vec(.85,.0),owner,DogSize.SMALL)
    check(!expired.update(missing))
    tap(expired)
    repeat(55){expired.advance(.1,owner)}
    check(expired.update(area) && expired.dog.task!=Task.PLACE)
    println("Release passed: 20–240 ms, short retrieve, intentional drop, ball-to-pat, paused input and expiry.")
}
