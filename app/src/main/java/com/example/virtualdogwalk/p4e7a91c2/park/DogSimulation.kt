package com.example.virtualdogwalk.p4e7a91c2.park

import kotlin.math.*
import com.example.virtualdogwalk.p4e7a91c2.park.autonomy.*

enum class Task { REST, SNIFF, GO, ROAM, RECALL, FETCH, PICK, RETURN, RELEASE, APPROACH, UP, PERCH, DOWN, GREET, DAZED, SPRINT, INVITE, PLACE, SETTLE, CHASE_TAIL, SNEEZE, SIT }
enum class Cue { EXPLORE, GO, CALL, FETCH, JUMP, WAIT, PET, SNIFF, SWAT, SPRINT, MOUNT, RETRIEVE, INVITE, PAT, CHASE_TAIL, SNEEZE, SIT }
data class Request(val cue:Cue, val point:Vec?=null)

/**
 * World-space simulation. Seconds, metres, +Y up and yaw 0 along +Z. The host owns
 * input and rendering. A new environment snapshot can replace the authored park.
 */
class DogSimulation(space:WalkSpace, spawn:Vec, var owner:Vec, private val circuit:List<Vec>) {
    var space=space;private set
    private val indoor get()=space as? IndoorSpace
    private fun navigator(map:WalkSpace)=Navigator(map,if(map is IndoorSpace)max(.14,.055/map.scale) else .25)
    private var nav=navigator(space)
    /** Install one complete rescan between ticks, retaining gait and drives.
     * Revalidate all segments, including the small forward steps while sniffing. */
    internal fun refreshSpace(floor:WalkSpace):Boolean {
        val above=airborne || task==Task.PERCH
        if(above)require(floor.landing!=null)
        else require((floor as? IndoorSpace)?.fits(position,yaw)?:floor.clear(position))
        space=floor
        nav=navigator(floor)
        if(above)return true
        var prev=position
        for(p in route){
            if(!floor.clear(prev,p)){
                if(task==Task.RETURN && carrying && floor is IndoorSpace){
                    speed=.0
                    return recall(Task.RETURN)
                }
                if(task==Task.FETCH && floor is IndoorSpace && !ballLive){
                    // A changed cell may invalidate just one stance. Search
                    // around the same ball before abandoning the chase.
                    speed=.0
                    val alternate=pickupSpot(target)
                    if(alternate!=null && go(alternate,Task.FETCH))return true
                    fail()
                    reason="fetch-rescan-$pickupReason"
                    return false
                }
                val goal=route.last()
                val detour=if(floor is IndoorSpace)nav.route(position,goal,yaw) else null
                if(detour!=null){route=detour;return true}
                speed=.0
                fail()
                return false
            }
            prev=p
        }
        if(task==Task.SNIFF && sniffOrigin!=null && !floor.clear(position,position+face(yaw)*.205)){
            sniffOrigin=position
            sniffStep=.0
        }
        return true
    }
    var position=spawn; private set
    var yaw=indoor?.initialYaw(spawn)?:0.0; private set
    var height=0.0; private set
    var speed=0.0; private set
    var task=Task.REST; private set
    var ball:Vec?=null; private set
    var ballY=0.0; private set
    var carrying=false; private set
    var retrieved=0; private set
    var jumps=0; private set
    var distance=0.0; private set
    var clock=0.0; private set
    var reason=""; private set
    var route:List<Vec> = emptyList(); private set
    internal var investigating=false;private set
    private var exploring=false
    private var recallOwner=owner
    private var lastPlan=.0
    internal var backing=false;private set
    private var reverseOffer=false
    internal var pickupReason="";private set
    internal var returnBlocked=false;private set
    internal val pursuing get()=task==Task.RECALL && mood!=null && position.distance(owner)>2.55
    val airborne get()=task==Task.UP || task==Task.DOWN
    companion object {
        const val STEP=1.0/90
        const val RADIUS=.029
        const val REACH=.297
        // Standing withers of the runtime Shiba, independent of pose and root elevation.
        const val WITHERS_CM=40
        const val JUMP_LIMIT=WITHERS_CM*1.5/100.0
        fun canMount(height:Double)=height>=.12 && height<JUMP_LIMIT
        // A stylised jump for scaled pets. Keep the full-size physical ceiling.
        fun roomLimit(scale:Double)=min(JUMP_LIMIT,1.35*scale)
    }
    internal var mood:Drives?=null
    // Manual sessions also have drives, even when gait modulation is off.
    internal var policy:AutonomousBehavior?=null
    internal val motion=ShibaMotion()
    internal var elapsed=.0; private set
    internal var turnGoal=.0; private set
    internal val caress=Caress()
    internal var pet=false
        get()=field || caress.active
        private set
    internal val companion=Companion(indoor?.scale?:1.0)
    internal var interactiveMode=indoor!=null
    private var offeringSince=-1.0
    val offering get()=offeringSince>=.0 && carrying && task==Task.RETURN && pending==null
    internal val offerAge get()=clock-offeringSince
    private var helpSince=-10.0
    private var retried=false
    internal val helpAge get()=clock-helpSince
    private val waitingForToy get()=helpSince>=.0 && !carrying && ball!=null && task==Task.REST
    val asking get()=waitingForToy && helpAge<3.1
    // Hand play suspends the autonomous planner. Retain this specific toy
    // through several map updates, without looping the help animation.
    internal val canRecheckToy get()=waitingForToy && !retried && helpAge<12.0
    internal var refusalUntil=-1.0
    val interaction get()=when {
        returnBlocked -> "RETURN_BLOCKED"
        offering -> "OFFER"
        asking -> "HELP"
        caress.active -> caress.phase
        clock<refusalUntil -> "TIRED"
        companion.waiting -> "YIELD"
        companion.aside && route.isNotEmpty() -> "ASIDE"
        companion.following -> "FOLLOW"
        else -> null
    }
    internal fun takeBall():Boolean {
        if(!offering)return false
        carrying=false;gripRotation=null;drop=null;ball=null
        retrieved++
        enter(Task.GREET)
        return true
    }
    internal fun askForHelp(newToy:Boolean=false){
        if(ball==null || carrying || airborne || task==Task.PERCH || rising)return
        if(task!=Task.REST)return
        if(newToy){retried=false;pickupReason="floor"}
        helpSince=clock
    }
    // A rescan may expose a new corridor. Test for a complete route without
    // restarting the help timer on every unavailable map.
    internal fun retryToy(manual:Boolean=false):Boolean{
        if(!canRecheckToy || (!manual && !asking) || helpAge<.5 || pet)return false
        val item=looseBall?:return false
        val stand=pickupSpot(item)?:return false
        if(nav.route(position,stand,yaw)==null || policy?.refuse(this,Cue.RETRIEVE)==true)return false
        val accepted=command(Cue.RETRIEVE)
        retried=true
        return accepted
    }
    internal fun cancelHelp(){helpSince=-10.0}
    internal var sit=.0; private set
    internal val seated get()=ramp(.08,.96,sit)
    internal var lie=.0; private set
    private var waitingSince=.0
    internal var restingLow=false; private set
    internal val rising get()=(task==Task.SETTLE || task==Task.SIT) && pending!=null
    internal fun lieForRecovery():Boolean {
        if(restingLow)return true
        if(!command(Cue.WAIT))return false
        enter(Task.SETTLE)
        restingLow=true
        return true
    }
    internal val lyingChest get()=ramp(.0,.76,lie)
    internal val lyingHip get()=ramp(.28,1.0,lie)
    internal var mount=false; private set
    private var leave=false
    val staying get()=mount && task==Task.PERCH && !leave && pending==null
    private var launchPoint=spawn
    internal val loadTime get()=if(task!=Task.UP).255 else if(mount).277 else .311
    internal val flightTime get():Double {
        val normal=if(task!=Task.UP).513 else if(mount).406 else .446
        return if(indoor==null)normal else normal*sqrt(max(1.0,(deck?.height?:.45)/.55))
    }
    internal var lead=1.0; private set
    private var nextLead:Double?=null
    private var resumeCircuit=false
    private var sniffOrigin:Vec?=null
    private var sniffStep=.0
    private var turnSpeed=.0
    private var still=.0
    private var pending:Request?=null
    // The first reflex is immediate, even while finishing a jump or putting
    // the ball down. Only the standing pose has to wait for stable support.
    private var swatAt=.0
    internal val swatAge get()=if(task==Task.DAZED || pending?.cue==Cue.SWAT) clock-swatAt else -1.0
    private var circuitIndex=0
    private var carryTime=.0
    internal var ballRotation=Q(); private set
    private var gripRotation:Q?=null
    private var drop:Vec?=null
    private var dropTime=.0
    private var perchStart=.0
    private var turnSide=1.0
    // Finish the last walking step with the toes about 20 cm inside the rim.
    private val deckStep get()=if(indoor!=null).0 else ((deck?.let { it.approach.distance(it.top) }?:.0)-1.05).coerceAtLeast(.0)
    private val lip get()=deck!!.top+Vec(.0,deckStep)
    internal fun deckAngle(seconds:Double):Double {
        // The short hop finishes broadside, like the bench reference.
        // Ease to a stop there. A later command completes the other half.
        val k=if(!mount)ramp(.21,1.61,seconds)
            else .5*ramp(.02,.98,seconds)+(if(staying).0 else .5*ramp(.98,1.66,seconds))
        // Momentary reduction in angular speed between the three main steps.
        return turnSide*(PI*k-.044*sin(6*PI*k))
    }
    // Land inside the edge, then walk into the turn instead of flying
    // all the way to the centre. Keep the hind paws inside shallow decks.
    private val stepIn get()=min(.19,deckStep*.41)
    internal fun onDeckAt(seconds:Double):Vec{
        if(indoor!=null)return deck!!.top
        val k=deckAngle(seconds)/(turnSide*PI)
        return deck!!.top+Vec(-turnSide*.152*sin(PI*k).pow(2),stepIn*(1-ramp(.0,if(mount).98 else 1.12,seconds))-.082*sin(2*PI*k)+deckStep*ramp(1.54,2.28,seconds))
    }
    val clip get()=when {
        caress.active -> "Pet"
        task==Task.CHASE_TAIL -> "ChaseTail"
        task==Task.SNEEZE -> "Sneeze"
        task==Task.DAZED -> when {
            swatAge<.30 -> "Flinch"
            elapsed<2.68 -> "Dazed"
            else -> "Recover"
        }
        airborne -> if(elapsed<loadTime)"Crouch" else if(elapsed<loadTime+flightTime)"Leap" else "Land"
        task==Task.SNIFF -> "Sniff"
        task==Task.PICK -> "Pick"
        task==Task.RELEASE -> "Drop"
        task==Task.SIT -> when {
            rising -> "Rise"
            pet -> "Pet"
            sit<1 -> "SitDown"
            else -> "Sit"
        }
        task==Task.SETTLE -> when {
            pending!=null -> "Rise"
            pet -> "Pet"
            lie>=1 -> "Lie"
            lie>.0 || restingLow -> "LieDown"
            else -> "Watch"
        }
        speed<.38 && abs(motion.speedOfTurn)>.34 -> "Turn"
        motion.sprinting -> "Gallop"
        speed>.9 -> "Trot"
        speed>.06 -> "Walk"
        pet && task==Task.GREET -> "Pet"
        task==Task.GREET || task==Task.PERCH -> "Pant"
        else -> "Idle"
    }
    private var launch=Vec(0.0,0.0)
    private var target=Vec(0.0,0.0)
    private var flight=0.0
    private var flightDuration=0.0
    private var ballLive=false
    val looseBall get()=if(!ballLive && !carrying && (drop==null || clock-dropTime>=.64))ball else null
    internal var watchingToy=false
    internal fun handToy(at:Vec,y:Double){
        check(indoor!=null && !carrying)
        ballLive=false;drop=null;ball=at;ballY=y
    }
    internal fun placeToy(at:Vec){
        if(clock==.0 && ball==null && space.clear(at)){ball=at;ballY=RADIUS}
    }
    private var accumulator=0.0
    internal val deck get()=space.landing?.takeIf {
        val room=indoor
        if(room==null)canMount(it.height)
        else it.height*room.scale>=.12 && it.height*room.scale<roomLimit(room.scale)
    }
    init { require(space.clear(spawn));motion.sample(this,STEP) }
    private fun enter(next:Task) {
        elapsed=0.0
        offeringSince=-1.0
        helpSince=-10.0
        task=next
        backing=false;returnBlocked=false;reverseOffer=false
        restingLow=false
        if(next!=Task.GREET)pet=false
    }
    internal fun releaseContinuousCommand(){
        // A long-running instruction can also be queued behind a landing.
        if(pending?.cue==Cue.EXPLORE || pending?.cue==Cue.MOUNT || pending?.cue==Cue.PAT || pending?.cue==Cue.SIT)pending=null
        if(task==Task.ROAM || (task==Task.SNIFF && resumeCircuit) || staying ||
            task==Task.PLACE || task==Task.SETTLE || task==Task.SIT ||
            (mount && (task==Task.UP || task==Task.APPROACH)))command(Cue.WAIT)
    }
    // Only deliberate user taps count. Autonomous sniffing and tracked palms
    // must never accumulate taps or perturb the seeded decision stream.
    private var lastTap:Cue?=null
    private var tapStart=.0
    private var taps=0
    internal fun interactive(cue:Cue,point:Vec?=null):Boolean {
        if(cue==Cue.SIT && task==Task.SIT && !rising)return command(Cue.WAIT)
        if(lastTap!=cue || clock-tapStart>.88){
            tapStart=clock
            taps=0
        }
        lastTap=cue
        taps++
        val surprise=when {
            cue==Cue.PET && taps==3 && task==Task.GREET -> Cue.CHASE_TAIL
            cue==Cue.SNIFF && taps==2 && task==Task.SNIFF -> Cue.SNEEZE
            else -> null
        }
        if(surprise!=null){
            taps=0
            if(policy?.refuse(this,surprise)!=true && command(surprise))return true
        }
        return command(cue,point)
    }
    fun command(cue:Cue, point:Vec?=null):Boolean {
        if(cue==Cue.CHASE_TAIL || cue==Cue.SNEEZE){
            if(airborne || carrying || pending!=null || task==Task.PERCH || task==Task.SETTLE || task==Task.SIT ||
                task==Task.PICK || task==Task.RELEASE || task==Task.PLACE || ballLive)return false
            if(cue==Cue.CHASE_TAIL && !space.clear(position,radius=.48))return false
        }
        if (point!=null && !(point.x.isFinite() && point.z.isFinite())) return false
        if ((cue==Cue.JUMP || cue==Cue.MOUNT) && deck==null) {reason="no-platform";return false}
        if (cue==Cue.GO && point==null) return false
        // A pat refers to this exact spot. Never silently snap to another
        // patch on the far side of an obstacle, or abandon an existing stay.
        if(cue==Cue.PAT && (point==null || !space.clear(point,point,.41) ||
                (!airborne && task!=Task.PERCH && nav.route(position,point)==null)))return false
        companion.cancel()
        caress.reset()
        if(cue!=Cue.WAIT)refusalUntil=-1.0
        if(cue==Cue.SWAT)swatAt=clock
        if(task==Task.SIT && cue==Cue.SIT){pending=null;return true}
        if(task==Task.SETTLE || task==Task.SIT){
            if(cue==Cue.PET){
                pending=null
                pet=true
                elapsed=.0
                return true
            }
            if(lie>.0 || sit>.0){
                pending=Request(cue,point)
                pet=false
                return true
            }
        }
        if(staying && (cue==Cue.MOUNT || cue==Cue.JUMP)){
            leave=true  // Finish the turn before leaving the platform.
            return true
        }
        // Calling a dog with a toy means bring it here, not drop it first.
        if(indoor!=null && cue==Cue.CALL && (task==Task.PICK || task==Task.RETURN)){
            pending=null
            if(task==Task.RETURN && !offering)recall(Task.RETURN)
            return true
        }
        if (airborne || task==Task.PERCH || task==Task.PICK || task==Task.RELEASE) {
            pending=Request(cue,point)
            return true
        }
        // Complete a safe set-down before obeying a new instruction.
        if (carrying) {
            pending=Request(cue,point)
            route=emptyList()
            return true
        }
        reason=""
        resumeCircuit=false
        exploring=false
        investigating=false
        nextLead=null
        route=emptyList()
        return when(cue){
            Cue.CHASE_TAIL -> {enter(Task.CHASE_TAIL);true}
            Cue.SNEEZE -> {enter(Task.SNEEZE);true}
            Cue.SWAT -> {enter(Task.DAZED);true}
            Cue.SIT -> {enter(Task.SIT);true}
            Cue.WAIT -> {enter(Task.REST);true}
            Cue.SNIFF -> {sniffOrigin=null;enter(Task.SNIFF);true}
            Cue.PET -> {enter(Task.GREET);pet=true;true}
            Cue.CALL -> recall(Task.RECALL)
            Cue.GO -> go(point!!,Task.GO)
            Cue.PAT -> go(point!!,Task.PLACE)
            Cue.EXPLORE -> tour()
            Cue.INVITE -> {enter(Task.INVITE);true}
            Cue.RETRIEVE -> {retried=false;retrieve()}
            Cue.SPRINT -> if(point==null)sprint() else if(space.clear(position,point))go(point,Task.SPRINT) else fail()
            Cue.JUMP, Cue.MOUNT -> {
                val platform=deck!!
                mount=cue==Cue.MOUNT
                leave=false
                // Shorter hop from just outside the edge. Keep the safe
                // long approach if a scanned obstacle blocks this spot.
                val near=platform.approach+(platform.top-platform.approach).dir()*.13
                launchPoint=if(indoor==null && mount && space.clear(platform.approach,near))near else platform.approach
                go(launchPoint,Task.APPROACH)
            }
            Cue.FETCH -> {retried=false;toss(point)}
        }
    }
    private fun fail():Boolean {
        val lostToy=task==Task.FETCH
        companion.cancel()
        reason="unreachable";route=emptyList();speed=0.0
        if(carrying && indoor!=null && pending==null && (task==Task.RETURN || task==Task.PICK)){
            // Losing a route is not a delivery. Hold the toy through rescans.
            enter(Task.RETURN)
            returnBlocked=true
            lastPlan=clock
            reason="return-blocked"
            return false
        }
        if(carrying){enter(Task.RELEASE);return false}
        enter(Task.REST)
        if(lostToy)askForHelp()
        return false
    }
    private fun go(wanted:Vec,next:Task):Boolean {
        val goal=nav.nearest(wanted) ?: return fail()
        route=nav.route(position,goal,yaw) ?:return fail()
        if(speed<.30){
            val bend=wrap((route.first()-position).yaw()-yaw)
            if(abs(bend)>.06)lead=if(next==Task.SPRINT)-sign(bend) else sign(bend)
        }
        enter(next)
        return true
    }
    // Prefer an uninterrupted straight lane. Test the swept body against
    // the actual room so the same command works away from the park spawn.
    private fun sprint():Boolean {
        var best:Vec?=null
        var score=.0
        for(i in 0 until 24){
            val heading=PI/2+i*PI/12
            val ray=face(heading)
            for(step in 21 downTo 4){
                val distance=step*.5
                val merit=distance-.35*abs(wrap(heading-yaw))
                if(merit<=score)break
                val there=position+ray*distance
                if(space.clear(position,there)){
                    best=there;score=merit;break
                }
            }
        }
        return if(best!=null)go(best,Task.SPRINT) else fail()
    }
    internal fun goExploring(point:Vec,inspect:Boolean):Boolean {
        if(!command(Cue.GO,point))return false
        exploring=true
        investigating=inspect
        return true
    }
    internal fun sprintVia(pivot:Vec,goal:Vec):Boolean {
        if(!space.clear(position,pivot,.46) || !space.clear(pivot,goal,.46))return false
        if(!command(Cue.SPRINT,pivot))return false
        route=route+goal
        return true
    }
    internal fun follow(point:Vec):Boolean {
        val path=nav.route(position,point,yaw)?:return false
        route=path
        exploring=false;investigating=false
        if(task!=Task.GO)enter(Task.GO)
        companion.markPlan(this)
        return true
    }
    internal fun finishFollowing(){
        companion.cancel()
        route=emptyList()
        enter(Task.GREET)
    }
    private data class HomeRoute(val legs:List<Vec>,val reverse:Boolean=false)
    private fun homeRoute(room:IndoorSpace,from:Vec,heading:Double,deliver:Boolean):HomeRoute?{
        val d=from-owner
        val stop=room.recallDistance
        val axis=if(d.length()<.001)face(heading) else d.dir()
        fun visible(p:Vec)=if(deliver)room.canOffer(p,owner) else room.ownerVisible(p,owner)
        fun facing(p:Vec,y:Double)=!deliver || p.distance(owner)<.001 || room.canTurn(p,y,(owner-p).yaw())
        if(d.length()<=stop && visible(from) && facing(from,heading))
            return HomeRoute(listOf(from))
        // The usual ring can intersect a table on every sampled bearing.
        // Try nearby distances too, leaving space for the user and the muzzle.
        val radii=listOf(stop,stop-.10/room.scale,stop+min(.22,.12/room.scale))
        val stops=mutableListOf<Vec>()
        for(radius in radii)for(k in 0..15){
            val q=owner+axis.rot(((k+1)/2)*(if(k%2==0)1 else -1)*PI/8)*radius
            if(!room.clear(q) || !visible(q))continue
            val toward=(q-from).yaw()
            if(room.clear(from,q) && room.canTurn(from,heading,toward) && facing(q,toward))
                return HomeRoute(listOf(q))
            stops.add(q)
        }
        if(stops.isEmpty() && !deliver)return null
        fun plan(start:Vec,angle:Double):List<Vec>?{
            var searches=0
            for(q in stops){
                val direct=start!=from && room.clear(start,q) && room.canTurn(start,angle,(q-start).yaw())
                if(!direct && ++searches>6)continue
                val path=if(direct)listOf(q) else nav.route(start,q,angle)?:continue
                val prev=path.getOrNull(path.lastIndex-1)?:start
                val arrival=if(prev.distance(q)<.001)angle else (q-prev).yaw()
                if(facing(q,arrival))return path
            }
            return null
        }
        plan(from,heading)?.let { return HomeRoute(it) }
        if(!deliver || room.roomy(from))return null
        // Back out of a tight pickup stance until there is room to turn.
        // This leg uses the current heading and the same swept-body checks.
        var offer:Vec?=null
        var bays=0
        for(i in 1..24){
            val pivot=from-face(heading)*(.075*i/room.scale)
            if(!room.clear(from,pivot))break
            if(pivot.distance(owner)*room.scale<.50)break
            if(pivot.distance(owner)<=stop && visible(pivot))offer=pivot
            if(!room.roomy(pivot) || bays>=2)continue
            bays++
            val path=plan(pivot,heading)?:continue
            return HomeRoute(listOf(pivot)+path,true)
        }
        // A straight aisle may have no turning bay at all. Back up to
        // handoff range and wait without forcing a collision-prone pivot.
        return offer?.let { HomeRoute(listOf(it),true) }
    }
    private fun recall(next:Task):Boolean {
        offeringSince=-1.0
        recallOwner=owner
        lastPlan=clock
        val d=position-owner
        val room=indoor ?: return go(if(d.length()<=.84) position else owner+d.dir()*.84,next)
        val home=homeRoute(room,position,yaw,next==Task.RETURN)?:return fail()
        route=home.legs
        reason=""
        enter(next)
        backing=home.reverse
        reverseOffer=home.reverse && home.legs.size==1
        return true
    }
    private fun tour():Boolean {
        if(circuit.isEmpty())return fail()
        for(i in circuit.indices) {
            val next=circuit[circuitIndex%circuit.size]
            circuitIndex=(circuitIndex+1)%circuit.size
            if(position.distance(next)>.48 && next.distance(owner)>.55 && go(next,Task.ROAM))return true
        }
        return fail()
    }
    // Launch towards a valid patch of ground. Shorten blocked throws before release.
    internal fun canRetrieveAt(p:Vec)=pickupSpot(p)!=null

    // Keep the ball where it landed. When the ordinary stance would put
    // the nose past a boundary, reach a few cm farther with the neck.
    private val extendedReach=REACH+.04
    internal val biteReach get()=if(task==Task.PICK && indoor!=null)
        position.distance(target).coerceIn(REACH,extendedReach) else REACH

    private fun pickupSpot(p:Vec):Vec? {
        val room=indoor
        val toward=(p-position).yaw()
        var fitted=false;var reached=false;var turned=false
        val slices=if(room==null)12 else 24
        val reaches=if(room==null)listOf(REACH) else listOf(REACH,extendedReach)
        for(reach in reaches)for(k in 0 until slices){
            val a=toward+((k+1)/2)*(if(k%2==0) 1 else -1)*2*PI/slices
            val v=p-Vec(sin(a),cos(a))*reach
            if(room==null){
                if(space.clear(v,p))return v
                continue
            }
            // Only the muzzle reaches the ball. Check the actual stance, approach
            // and final turn, rather than pushing the entire dog past the toy.
            // fits already covers the full head and body at this yaw.
            // Only the ball needs clearance at the tip of the muzzle.
            if(!room.fits(v,a) || !room.clear(v,p,RADIUS))continue
            fitted=true
            val path=nav.route(position,v,yaw)?:continue
            reached=true
            val prev=path.getOrNull(path.lastIndex-1)?:position
            val arrival=if(prev.distance(v)<.001)yaw else (v-prev).yaw()
            if(!room.canTurn(v,arrival,a))continue
            turned=true
            if(homeRoute(room,v,a,true)!=null){
                pickupReason="ready"
                return v
            }
        }
        pickupReason=when{
            !fitted -> "stance"
            !reached -> "approach"
            !turned -> "pivot"
            else -> "home"
        }
        return null
    }
    // Chase a stationary toy without throwing a second one from the owner.
    private fun retrieve():Boolean {
        val item=looseBall ?: return fail()
        val stand=pickupSpot(item)
        if(stand==null || !go(stand,Task.FETCH)){
            if(stand==null)fail()
            askForHelp()
            return false
        }
        target=item
        drop=null
        return true
    }
    private fun toss(point:Vec?):Boolean {
        launch=nav.nearest(owner) ?:return fail()
        val goal=point ?: (owner+Vec(3.6,-4.9))
        val ray=goal-launch
        var reach=min(ray.length(),8.0)
        while(reach>.8) {
            val landing=launch+ray.dir()*reach
            val stand=if(space.clear(landing) && space.clearThrow(launch,landing)) pickupSpot(landing) else null
            if(stand!=null && nav.route(position,stand)!=null){
                target=landing
                flightDuration=(.56+reach*.077).coerceAtMost(1.15)
                drop=null;flight=0.0;ballRotation=turn(ray.yaw());ball=launch;ballY=1.12;ballLive=true
                return go(stand,Task.FETCH)
            }
            reach-=.16
        }
        return fail()
    }
    private fun updateBall(dt:Double) {
        if(carrying) {
            val m=motion.socket
            ball=position+m.flat().rot(yaw)
            ballY=m.y+height
            val head=turn(yaw)*motion.pose.delta[6]
            if(gripRotation==null)gripRotation=head.inverse()*ballRotation
            ballRotation=head*gripRotation!!
        } else if(ballLive) {
            flight+=dt
            ballRotation=ballRotation*pitch(7.5*dt)
            val t=min(1.0,flight/flightDuration)
            ball=launch+(target-launch)*t
            val bounce=flight-flightDuration
            ballY=RADIUS+(1.12-RADIUS)*(1-t)+4.905*flightDuration*flightDuration*t*(1-t)
            if(bounce>0)ballY+=4.905*bounce*max(.32-bounce,0.0)
            if(bounce>=.32)ballLive=false
        } else if(drop!=null){
            // Move clear of the lower jaw after opening, then roll to rest.
            val t=ramp(.13,.64,clock-dropTime)
            val p=drop!!+face(dropHeading)*(.115*t)
            if(space.clear(drop!!,p,RADIUS)){
                val angle=ball!!.distance(p)/RADIUS
                if(angle>.0)ballRotation=turn(dropHeading)*pitch(angle)*turn(-dropHeading)*ballRotation
                ball=p
            }
            ballY=RADIUS
        }
    }
    private var dropHeading=.0
    private fun turnTo(p:Vec,dt:Double):Double {
        if(p.distance(position)<.0001)return .0
        val error=wrap((p-position).yaw()-yaw)
        turnGoal=error
        // Head starts looking into the turn before the standing body steps.
        val anticipation=if(speed<.08 && abs(error)>.52)ramp(.034,.165,elapsed) else 1.0
        val limit=((if(task==Task.FETCH)4.42 else 3.92)-.47*speed)*anticipation
        val target=sign(error)*min(limit,sqrt(30*abs(error)))
        turnSpeed+=(target-turnSpeed).coerceIn(-dt*18,dt*18)
        val step=turnSpeed*dt
        if(abs(step)>=abs(error) && step*error>=.0){
            turnSpeed=.0
            yaw+=error
        }else yaw+=step
        return abs(error)
    }
    private fun brake(dt:Double){
        val v=max(.0,speed-7.4*dt)
        val next=position+face(yaw)*((speed+v)*.5*dt)
        if(space.clear(position,next)){
            distance+=position.distance(next);position=next;speed=v
        }else speed=.0
    }
    private fun walkPath(dt:Double){
        if(interactiveMode){
            val bypass=companion.avoid(this,route.first())
            if(bypass!=null && backing){fail();return}
            if(bypass!=null)route=listOf(bypass)+route
            if(companion.waiting){
                // Wait in place in a narrow aisle. A rejected leg cannot
                // silently complete an approach, bite or jump.
                speed=.0
                if(companion.expired(clock)){
                    fail()
                    reason="owner-in-path"
                }
                return
            }
        }
        val next=route.first()
        val d=next.distance(position)
        if(backing){
            val before=position
            speed=min(.52,min(speed+dt*1.6,sqrt(3*d)))
            position=if(d<=speed*dt+.00002)next else position+(next-position).dir()*(speed*dt)
            distance+=before.distance(position)
            if(position==next){route=route.drop(1);backing=false;speed=.0}
            return
        }
        // Anticipate a corner, but keep a clear swept segment around furniture.
        val bend=route.getOrNull(1)
        val cut=if(task==Task.SPRINT).56*ramp(1.14,.24,d) else .31*ramp(.67,.15,d)
        val leadIn=if(indoor==null && bend!=null && cut>.0)next+(bend-next).dir()*cut else next
        val angle=turnTo(if(space.clear(position,leadIn))leadIn else next,dt)
        val tired=ramp(.30,.78,mood?.fatigue?:.0)
        val top=when(task) {
            Task.GO -> if(companion.following)companion.pace(this) else if(!exploring)2.23 else {
                val cruise=1.84-.91*tired
                if(investigating && bend==null)mix(.67,cruise,ramp(.17,1.18,d)) else cruise
            }
            Task.RECALL -> if(mood==null)2.23 else
                mix(1.02,3.28-.94*tired,ramp(1.02,3.95,position.distance(owner)))
            Task.SPRINT -> 3.9
            Task.FETCH -> 2.78
            Task.RETURN -> 2.08
            Task.ROAM -> 1.78+.52*(.5+.5*cos(clock*.96))
            else -> 2.23
        }
        val out=route.getOrNull(1)
        val corner=if(indoor==null && out!=null && d>.005)max(.0,cos(wrap((out-next).yaw()-(next-position).yaw())))*1.58 else .0
        val brakeRate=when(task){Task.RETURN,Task.RECALL->3.35; Task.FETCH,Task.SPRINT->5.35;else->4.48}
        val pace=if(interactiveMode && companion.aside)min(1.55,top) else top
        val desired=min(pace,sqrt(2*brakeRate*d+corner*corner))*ramp(1.47,.31,angle)
        speed+=(desired-speed).coerceIn(-dt*7.2,dt*4.8)
        // Aim around a bend only if BOTH the curved step and the remaining
        // corridor are clear. Exact arrival is important for the bite.
        val room=indoor
        if(interactiveMode){
            val scale=room?.scale?:1.0
            val gap=position.distance(owner)*scale
            speed=min(speed,(.65+max(.0,gap-.45)*3.0)/scale)
        }
        if(room!=null){
            if(!room.roomy(position))speed=min(speed,.88)
            if(angle>(if(room.roomy(position)).09 else .015)){speed=.0;return}
        }
        val travel=min(d,speed*dt)
        val straight=position+(next-position).dir()*travel
        val arc=position+face(yaw)*travel
        val p=when {
            d<=travel+.00002 -> next
            room==null && angle>.05 && d>.18 && space.clear(position,arc) && space.clear(arc,next) -> arc
            angle>1.38 -> position
            else -> straight
        }
        distance+=position.distance(p)
        position=p
        if(position==next)route=route.drop(1)
        // A rounded corner deliberately misses the pivot. Retire it before
        // the look-ahead target passes behind the dog, or it will circle it.
        else if(room==null && out!=null && d<(if(task==Task.SPRINT).71 else .34) && space.clear(position,out)){
            if(task==Task.SPRINT)nextLead=if(wrap((out-position).yaw()-yaw)>.0)-1.0 else 1.0
            route=route.drop(1)
        }
    }
    private fun nextCommand(){
        val next=pending?:return
        pending=null
        // A jump or a return may have exhausted the dog while this was queued.
        if(policy?.refuse(this,next.cue)==true)return
        // Don't replay the initial reflex after the deferred action.
        if(next.cue==Cue.SWAT)enter(Task.DAZED) else command(next.cue,next.point)
    }
    private fun leap(){
        val landing=deck!!
        val up=task==Task.UP
        val stride=jumpStride
        val start=if(up)launchPoint else lip
        val end=if(up)onDeckAt(.0) else landing.approach
        // Last 8 cm of travel happens after the forefeet touch, as the
        // shoulders decelerate over them. Leave space to swing the hind feet.
        val recovery=stride.land
        val z=stride.advance(start.distance(end))/start.distance(end)
        position=start+(end-start)*z
        height=stride.height(landing.height)
        if(recovery>=.305){
            position=end
            if(up){
                height=landing.height
                perchStart=yaw
                turnSide=if((owner-position).x>.0)-1.0 else 1.0
                enter(Task.PERCH)
            }else{
                height=.0;jumps++;enter(Task.GREET);nextCommand()
            }
        }
    }
    internal val jumpStride get()=JumpStride(task==Task.UP,elapsed,loadTime,flightTime)
    internal val exitDistance get()=lip.distance(deck!!.approach)
    private fun onDeck(){
        if(staying)elapsed=min(elapsed,.98)
        val t=elapsed
        val a=deckAngle(t)
        // Follow a small curved path across the deck. The head leads
        // while the outer feet travel around the load-bearing inner pair.
        yaw=perchStart+a
        turnGoal=deckAngle(t+.18)-a
        val prior=position
        position=onDeckAt(t)
        speed=if(t>=1.59)position.distance(prior)*90 else .0
        if(t>=2.51 && !staying){
            position=lip
            speed=.0
            turnGoal=.0
            enter(Task.DOWN)
        }
    }
    fun advance(seconds:Double, afterStep:(()->Unit)?=null) {
        if(!seconds.isFinite())return
        accumulator+=seconds.coerceIn(0.0,.20)
        val dt=STEP
        while(accumulator+1e-10>=dt) {
            step(dt)
            accumulator-=dt
            afterStep?.invoke()
        }
    }
    private fun step(dt:Double){
        clock+=dt
        elapsed+=dt
        turnGoal=.0
        companion.sample(this)
        caress.step(this,dt)
        val onFloor=!airborne && task!=Task.PERCH
        val oldPosition=position
        val oldYaw=yaw
        val oldDistance=distance
        advanceIntent(dt)
        val room=indoor
        // Check the actual integrated translation and turn before posing or rendering.
        if(room!=null && onFloor && (oldPosition!=position || oldYaw!=yaw) &&
            !room.sweptPose(oldPosition,oldYaw,position,yaw)){
            position=oldPosition;yaw=oldYaw;distance=oldDistance
            turnSpeed=.0;turnGoal=.0
            fail()
            reason="swept-pose"
        }
        // Swap leading paws through the supported, low-speed part of the
        // pivot. Switching at the waypoint can move a planted paw abruptly.
        if(nextLead!=null && (speed<.76 || abs(motion.speedOfTurn)>3.0)){
            lead=nextLead!!
            nextLead=null
        }
        if(turnGoal==.0)turnSpeed=.0
        motion.sample(this,dt)
        updateBall(dt)
    }
    private fun noseWork(dt:Double) {
        if(sniffOrigin==null) {
            if(speed>.0){brake(dt);elapsed=.0;return}
            sniffOrigin=position
            sniffStep=if(space.clear(position,position+face(yaw)*.205,.395)) .205 else .0
            elapsed=.0
        }
        // Sniffing has its own two small steps outside walkPath. Apply
        // the same personal-space check even if the owner moved mid-sniff.
        if(indoor!=null && sniffStep>.0 &&
            companion.conflict(position,sniffOrigin!!+face(yaw)*sniffStep,owner)){
            sniffOrigin=position
            sniffStep=.0
        }
        val progress=.43*ramp(.53,1.15,elapsed)+.57*ramp(1.36,2.12,elapsed)
        val next=sniffOrigin!!+face(yaw)*(sniffStep*progress)
        speed=position.distance(next)/dt
        distance+=position.distance(next)
        position=next
        if(elapsed>2.78) {
            sniffOrigin=null
            if(resumeCircuit){resumeCircuit=false;tour()} else enter(Task.REST)
        }
    }
    private fun advanceIntent(dt:Double) {
        if(task==Task.CHASE_TAIL || task==Task.SNEEZE){
            if(speed>0){
                brake(dt)
                elapsed=.0
            }else if(task==Task.CHASE_TAIL){
                if(!space.clear(position,radius=.48)){enter(Task.REST);return}
                yaw+=Tricks.angle(elapsed-dt)-Tricks.angle(elapsed)
                if(elapsed>=4.98)enter(Task.REST)
            }else if(elapsed>=1.72)enter(Task.REST)
            return
        }
        if(caress.active){
            if(speed>.0)brake(dt)
            return
        }
        if(task==Task.SNIFF){noseWork(dt);return}
        if(airborne){leap();return}
        if(task==Task.PERCH){onDeck();return}
        if(task==Task.RECALL && !companion.aside && mood!=null && clock-lastPlan>=.32 && owner.distance(recallOwner)>.56){
            if(!recall(Task.RECALL))return
        }
        if(route.isNotEmpty()) {
            walkPath(dt)
            still=.0
            if(route.isNotEmpty())return
            speed=.0
        }else if(speed>.0){
            brake(dt)
            return
        }
        still+=dt
        when(task) {
            Task.ROAM -> if(circuitIndex%4==3) {
                resumeCircuit=true;sniffOrigin=null;enter(Task.SNIFF)
            }else tour()
            Task.APPROACH -> if(turnTo(deck!!.top,dt)<.008 && still>.22 && abs(motion.speedOfTurn)<.95)enter(Task.UP)
            Task.FETCH -> if(turnTo(target,dt)<.005 && !ballLive && still>.11)enter(Task.PICK)
            Task.PICK -> {
                if(elapsed>=.54)carrying=true
                if(elapsed>=1.04) {
                    carryTime=clock
                    if(pending!=null)enter(Task.RELEASE) else recall(Task.RETURN)
                }
            }
            Task.RELEASE -> {
                if(elapsed>=.50 && carrying) {
                    carrying=false;gripRotation=null;dropTime=clock;dropHeading=yaw
                    drop=ball
                    if(position.distance(owner)<(indoor?.recallDistance?:.84)+.28)retrieved++
                }
                if(elapsed>=1.04){enter(Task.GREET);nextCommand()}
            }
            Task.RETURN -> if(clock>carryTime+.13){
                if(pending!=null)enter(Task.RELEASE)
                else if(returnBlocked){
                    if(clock-lastPlan>=.75)recall(Task.RETURN)
                }
                else if(position.distance(owner)>(indoor?.recallDistance?:.84)+.26 ||
                    indoor?.canOffer(position,owner)==false)recall(Task.RETURN)
                else if((reverseOffer || turnTo(owner,dt)<.008) && still>.16){
                    if(!interactiveMode)enter(Task.RELEASE)
                    else if(!offering)offeringSince=clock
                    else if(offerAge>=1.65)enter(Task.RELEASE)
                }
            }
            Task.RECALL -> if(position.distance(owner)>(indoor?.recallDistance?:.84)+.26) recall(Task.RECALL) else enter(Task.GREET)
            Task.PLACE -> {
                if((position.distance(owner)<.08 || turnTo(owner,dt)<.08) && abs(motion.speedOfTurn)<.38){
                    waitingSince=clock
                    enter(Task.SETTLE)
                }
            }
            Task.SIT -> {
                if(rising){
                    sit=max(.0,sit-dt/.56)
                    if(sit==.0){enter(Task.REST);nextCommand()}
                }else{
                    // Finish braking and let the last supporting paw settle.
                    if(still>.13)sit=min(1.0,sit+dt/.78)
                    if(pet && elapsed>=2.75)pet=false
                }
            }
            Task.SETTLE -> {
                if(pending!=null){
                    lie=max(.0,lie-dt/.58)
                    if(lie==.0){ enter(Task.REST);nextCommand() }
                }else{
                    if(pet && elapsed>=2.75)pet=false
                    if(restingLow || clock-waitingSince>1.08)lie=min(1.0,lie+dt/.94)
                }
            }
            Task.INVITE -> {
                turnTo(owner,dt)
                if(elapsed>=2.65)enter(Task.REST)
            }
            Task.DAZED -> if(elapsed>=3.65)enter(Task.REST)
            Task.GO, Task.SPRINT -> enter(Task.GREET)
            Task.GREET -> {
                if(elapsed>.14 && (!pet || position.distance(owner)>.25))turnTo(owner,dt)
                if(elapsed>2.75)enter(Task.REST)
            }
            else -> Unit
        }
    }
}

/** A cancellable preview tour. Manual commands always take priority. */
class ParkSession(seed:Int=1, profile:BehaviorProfile=BehaviorProfile()) {
    val map=PocketPark.map()
    val dog=DogSimulation(map,PocketPark.spawn,PocketPark.gate,listOf(
        Vec(-2.6,1.2),Vec(3.8,-2.4),Vec(8.8,-1.5),Vec(6.5,2.25),
        Vec(4.4,3.45),Vec(-5.8,3.48),Vec(-7.6,-2.1),Vec(-4.35,.68)))
    val mind=AutonomousBehavior(seed,profile)
    init { dog.policy=mind }
    var autonomous=false; private set
    var automatic=true; private set
    fun enableAutonomy(){
        automatic=false
        dog.interactiveMode=true
        autonomous=true
        if(dog.clock==.0)dog.placeToy(PocketPark.gate+Vec(2.85,-1.95))
        // A held platform or endless circuit needs a safe exit. Finite
        // interactions can simply finish before the next decision.
        dog.releaseContinuousCommand()
        dog.mood=mind.drives
        mind.resume(dog.clock)
    }
    private var index=0
    private var due=2.5
    private var watching=false
    fun request(c:Cue,p:Vec?=null):Boolean {
        if(mind.refuse(dog,c)){
            automatic=false
            dog.interactiveMode=true
            return false
        }
        if(!dog.interactive(c,p))return false
        dog.interactiveMode=true
        automatic=false
        if(c==Cue.SIT || c==Cue.WAIT || c==Cue.MOUNT || c==Cue.EXPLORE || c==Cue.PAT)autonomous=false
        if(!autonomous)dog.mood=null
        mind.directed(dog.clock)
        return true
    }
    fun advance(dt:Double) {
        dog.advance(dt, ::schedule)
    }
    internal fun stroke(point:Vec,side:Double):Boolean{
        if(!dog.caress.available(dog))return false
        automatic=false
        dog.interactiveMode=true
        dog.caress.sample(dog,dog.clock,0,point,side)
        return true
    }
    private fun schedule() {
        mind.tick(dog,DogSimulation.STEP,autonomous,map.objects)
        if(!automatic)return
        if(watching) {
            if(dog.task==Task.GREET || dog.task==Task.REST) {
                watching=false;due=dog.clock+1.45
            }
            return
        }
        if(dog.clock<due)return
        when(index++%6) {
            0 -> dog.command(Cue.JUMP)
            1 -> dog.command(Cue.FETCH,Vec(-3.1,-.68))
            2 -> dog.command(Cue.GO,Vec(-7.9,-2.29))
            3 -> dog.command(Cue.CALL)
            4 -> dog.command(Cue.FETCH,Vec(-6.8,-2.45))
            else -> dog.command(Cue.CALL)
        }
        watching=true
    }
}
