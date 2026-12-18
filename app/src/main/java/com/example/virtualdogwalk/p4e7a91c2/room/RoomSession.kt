package com.example.virtualdogwalk.p4e7a91c2.room

import com.example.virtualdogwalk.p4e7a91c2.park.*
import com.example.virtualdogwalk.p4e7a91c2.park.autonomy.*

internal class RoomSession(floor:RoomFloor,place:Vec,owner:Vec,val size:DogSize=DogSize.STANDARD){
    val dog=DogSimulation(floor.forDog(size),size.simulation(place),size.simulation(owner),emptyList())
    val position get()=size.stage(dog.position)
    val mind=AutonomousBehavior(7319,BehaviorProfile(compactSpace=true,ownerRange=maxOf(4.9,2.2/size.scale),
        catchUpRange=maxOf(2.55,1.25/size.scale),weights=BehaviorProfile.Weights(run=1.42,jump=.0)))
    val scentName get()=when(mind.landmark){
        Kind.SOFA -> "沙发"
        Kind.BED -> "床"
        Kind.CHAIR -> "椅子"
        Kind.TABLE -> "桌子"
        else -> null
    }
    val activity get()=when{
        game!=null -> "玩球中"
        !free -> "听指令"
        mind.intent==Intent.DIRECTED -> "执行指令"
        mind.reason==Motivation.TIRED -> "恢复体力"
        mind.reason==Motivation.BREAK -> "小憩"
        mind.reason==Motivation.ZOOMIES -> "兴奋折返"
        mind.reason==Motivation.CATCH_UP -> "追上你"
        mind.reason==Motivation.NO_ROUTE -> "等待路线"
        mind.intent==Intent.INVESTIGATE -> "探索家具"
        else -> "自主"
    }
    var free=true;private set
    var y=floor.level;private set
    private var map=floor
    private var prior:RoomFloor?=null
    fun clearArc(a:Vec,b:Vec,h:Double,duration:Double,radius:Double)=
        map.furniture.clearArc(a,b,h,duration,radius)
    fun ballFloor(p:Vec,radius:Double)=map.clear(p,radius=radius)
    var site:JumpSite?=null;private set
    val elevated get()=dog.airborne || dog.task==Task.PERCH
    private val leftPat=PatDetector()
    private val rightPat=PatDetector()
    private var lastPat=-2.0
    var handHint="等待手掌进入视野";private set
    var marker:P3?=null;private set
    var diagnostics="等待手掌";private set
    var patReport="";private set
    var patCount=0;private set
    var firstCount=0;private set
    private data class PendingPat(val point:Vec,val top:TableTop?,val expires:Double)
    private var deferred:PendingPat?=null
    private var inputTime=.0
    private var pausedTime=.0
    val pauseSeconds get()=pausedTime.toInt()
    fun cancelDeferred(){ deferred=null }
    private var firstSeen=false
    val pauseReason get()=when{
        !paused -> ""
        elevated -> "台面或下跳区不稳定"
        !map.clear(position,radius=.0) -> "小柴脚下的地面未确认"
        else -> "小柴身边的空地不足"
    }
    private var feedbackUntil=.0
    fun hint(now:Double,text:String,hold:Double=.0){
        if(hold>.0 || now>=feedbackUntil){
            handHint=text
            feedbackUntil=now+hold
        }
    }
    internal fun clearHands(){
        diagnostics="等待手掌"
        firstSeen=false
        marker=null
        feedbackUntil=.0
        handHint="等待手掌进入视野"
        leftPat.reset();rightPat.reset()
        dog.caress.reset()
    }
    /** Null means no new destination. The head gets priority over the floor. */
    internal fun hands(now:Double,left:P3?,right:P3?,tracked:Boolean=false):Boolean?{
        marker=null
        inputTime=now
        val ball=game
        if(ball?.held==true){
            leftPat.reset();rightPat.reset();firstSeen=false
            diagnostics="手中有球 · 松开后恢复拍击"
            return null
        }
        val touch=dog.caress
        if(!paused && touch.available(dog) && ball?.flying!=true && ball?.fetching!=true){
            val head=dog.motion.pose.pos[6]
            val centre=position+size.stage(head.flat().rot(dog.yaw))
            val radius=maxOf(.06,.117*size.scale)
            fun touching(p:P3?)=p!=null && p.flat().distance(centre)<radius+(if(touch.active).025 else .0) &&
                p.y-y-head.y*size.scale in -.018..maxOf(.065,.142*size.scale)
            val palm=left?.takeIf { touching(it) } ?: right?.takeIf { touching(it) }
            if(palm!=null){
                leftPat.reset();rightPat.reset();firstSeen=false
                diagnostics="已接触头顶"
                val offset=(palm.flat()-centre).rot(-dog.yaw)
                touch.sample(dog,now,if(palm===left)0 else 1,palm.flat(),offset.x/radius)
                hint(now,when(touch.phase){
                    "STROKE" -> "顺着手掌轻轻靠过来"
                    "NUZZLE" -> "小柴又蹭了蹭你的手"
                    "HOLD" -> "手掌停住了，轻轻来回摸摸"
                    else -> "手掌已靠近小柴头顶"
                })
                return null
            }
        }
        val leftTop=left?.let { map.furniture.handSurface(it.flat()) }
        val rightTop=right?.let { map.furniture.handSurface(it.flat()) }
        val a=leftPat.sample(now,y+(leftTop?.height?:.0),left)
        val b=rightPat.sample(now,y+(rightTop?.height?:.0),right)
        val useLeft=left!=null && (right==null || leftPat.awaitingSecond ||
            (!rightPat.awaitingSecond && left.y-(leftTop?.height?:.0)<right.y-(rightTop?.height?:.0)))
        val active=if(useLeft)left else right
        val detector=if(useLeft)leftPat else rightPat
        val hand=if(useLeft)"左手" else "右手"
        val surface=if(useLeft)leftTop else rightTop
        val level=y+(surface?.height?:.0)
        val unknown=surface==null && active!=null && !map.clear(active.flat(),radius=.0)
        val label=surface?.let { "${it.kind.title} ${kotlin.math.round(it.height*100).toInt()} cm" }
            ?:if(unknown)"未知表面" else "地板"
        val first=leftPat.awaitingSecond || rightPat.awaitingSecond
        if(first && !firstSeen)firstCount++
        firstSeen=first
        val height=if(active==null)0 else kotlin.math.round((active.y-level)*100).toInt()
        val readiness=when{
            paused -> "重扫中"
            surface!=null && surface.height !in .12..<DogSimulation.roomLimit(size.scale) -> "高度不符"
            surface!=null && (active==null || prior?.furniture?.handSurface(active.flat())==null) -> "待复扫"
            surface!=null && active!=null && !map.furniture.hasPad(active.flat(),surface,size) -> "请移到更宽处"
            surface!=null -> "可试跳 · 双拍确认路线"
            unknown -> "请补扫"
            else -> "双拍召回"
        }
        diagnostics=when{
            active==null && !tracked -> "未看到手"
            active==null -> "已看到手 · 请张开手掌朝下"
            else -> "${hand}朝下 · $label · 掌距 ${height} cm · ${if(first)1 else 0}/2 · $readiness"
        }
        if(active!=null && !unknown && active.y-level in -.065.. .64)marker=P3(active.x,level+.009,active.z)
        hint(now,when{
            active==null -> diagnostics
            detector.awaitingSecond -> "$hand · 已拍一次，请在原处再拍一次"
            unknown -> "$hand · 未识别到地面或家具，请环视台面和边缘"
            active.y-level>.30 -> "$hand · 请靠近$label"
            detector.descending -> "$hand · 请抬起手掌"
            else -> "$hand · $label · 掌心朝下轻拍两次"
        })
        val point=a?:b?:return null
        if(now-lastPat<=1.25)return null
        lastPat=now
        patCount++
        val tapped=map.furniture.handSurface(point)
        patReport="surface=${tapped?.kind?:"floor"} heightCm=${((tapped?.height?:.0)*100).toInt()} measured=${map.clear(point,radius=.0)}"
        val lowSurface=if(a!=null)leftTop else rightTop
        if(!sameSurface(tapped,lowSurface)){
            hint(now,"已识别两拍，请对准同一块空地或台面",1.8)
            return false
        }
        diagnostics="$label · 2/2"
        if(paused){
            deferred=PendingPat(point,tapped,now+4.0)
            hint(now,"已收到两拍，等地面恢复后再检查落点",2.0)
            return null
        }
        return applyPat(now,point,tapped)
    }
    private fun sameSurface(a:TableTop?,b:TableTop?):Boolean{
        if(a==null || b==null)return a==b
        return kotlin.math.abs(a.height-b.height)<.05 &&
            (a.kind==b.kind || a.kind==Surface.FLAT || b.kind==Surface.FLAT)
    }
    private fun applyPat(now:Double,point:Vec,tapped:TableTop?):Boolean{
        if(game!=null)stopBall()
        if(tapped!=null)return jump(now,point,tapped)
        val space=dog.space as IndoorSpace
        val nav=Navigator(space,maxOf(.14,.055/size.scale))
        val zero=Vec(.0,.0)
        // Search only on the tapped side. A small hole under the hand is OK,
        // but the entire route to the chosen stance must be measured.
        val measured=map.clear(point,radius=.0)
        val candidates=mutableListOf<Vec>()
        for(r in 0..6)for(i in 0 until (if(r==0)1 else 16)){
            val p=point+face((position-point).yaw()+i*kotlin.math.PI/8)*(.08*r)
            if(!space.clear(size.simulation(p)))continue
            if(measured){
                if(!map.clear(point,p,.0))continue
            }else if(!space.ownerVisible(size.simulation(p),size.simulation(point)))continue
            candidates.add(p)
        }
        patReport+=" stances=${candidates.size}"
        for(lie in listOf(true,false)){
            var attempts=0
            for(p in candidates){
                val goal=size.simulation(p)
                if(lie && !space.clear(goal,radius=.41))continue
                if(++attempts>8)break
                if(nav.route(dog.position,goal,dog.yaw)==null)continue
                if(!request(if(lie)Cue.PAT else Cue.GO,zero,p))continue
                if(!lie){free=false;waitAt=goal}
                hint(now,if(lie)"拍地成功，小柴到附近卧下" else "这里较窄，小柴到附近等你",2.2)
                return true
            }
        }
        if(map.furniture.unobstructed(point,point) && request(Cue.CALL,zero)){
            hint(now,"拍击处站不下，小柴回到你身边",2.2)
            return true
        }
        hint(now,if(candidates.isEmpty())"拍击处没有可站立的空地，请扫一下脚边" else "通往拍击处的路线被挡住了",2.5)
        return false
    }
    private var waitAt:Vec?=null
    private fun jump(now:Double,point:Vec,top:TableTop):Boolean{
        fun reject(reason:String):Boolean{hint(now,reason,2.5);return false}
        if(game!=null || elevated || dog.carrying || dog.task in listOf(Task.PICK,Task.RELEASE,Task.APPROACH))
            return reject("小柴正在忙，请等它回到地面")
        if(mind.refuse(dog,Cue.MOUNT))return reject("小柴累了，等恢复体力再跳")
        val limit=DogSimulation.roomLimit(size.scale)
        if(top.height<.12 || top.height>=limit)
            return reject("台面高 ${(100*top.height).toInt()} 厘米，需至少 12 厘米且低于 ${(100*limit).toInt()} 厘米")
        val space=map.forDog(size)
        val old=prior?:return reject("请再扫一下${top.kind.title}和旁边地面，稳定后再拍")
        val before=old.forDog(size)
        val search=Furniture.Search()
        val goal=map.furniture.choose(point,top,size,space,dog,search){
            old.furniture.valid(it,size,before)
        }
        patReport+=" $search"
        if(goal==null)return reject(search.reason)
        dog.refreshSpace(goal.attach(space,size))
        if(!dog.command(Cue.MOUNT)){
            dog.refreshSpace(space)
            return reject("没有找到通往台面的路线")
        }
        waitAt=null
        site=goal
        free=false;mind.directed(dog.clock)
        hint(now,"已识别${top.kind.title}，小柴准备跳上去",2.2)
        return true
    }
    init {
        dog.policy=mind
        dog.mood=mind.drives
        mind.resume(dog.clock)
    }
    var game:HandBall?=null;private set
    var ballReason="";private set
    fun startBall(aim:Vec,headHeight:Double=y+1.3):Boolean{
        fun reject(text:String):Boolean{ballReason=text;return false}
        if(paused)return reject(pauseReason)
        if(dog.carrying || dog.airborne || dog.task in listOf(Task.PICK,Task.RELEASE,Task.PERCH,Task.APPROACH))
            return reject("请等小柴回到地面并放下球")
        if(game!=null)return true
        if(mind.refuse(dog,Cue.FETCH))return reject("小柴累了，先歇一会儿")
        val owner=size.stage(dog.owner)
        fun begin(p:Vec,hover:P3?=null):Boolean{
            if(!dog.command(Cue.WAIT))return reject("小柴还没站稳，请稍后再试")
            clearHands()
            waitAt=null
            game=HandBall(this,p,hover)
            ballReason=if(hover==null)"floor" else "hover"
            dog.watchingToy=true
            return true
        }
        for(range in listOf(.42,.32,.52,.65,.80,1.0))for(side in listOf(.0,.48,-.48,.87,-.87)){
            val p=owner+aim.rot(side)*range
            if(map.clear(p,radius=.035) && map.furniture.unobstructed(owner,p))return begin(p)
        }
        // A chair or the user's body can hide every floor ray from the HMD.
        // Offer a stationary virtual ball at hand level, never at an unknown
        // floor height. Keep a measured floor fallback for ending the game.
        for(drop in listOf(.32,.16))for(range in listOf(.42,.30))for(turn in listOf(.0,.52,-.52)){
            val p=owner+aim.rot(turn)*range
            val height=maxOf(.24,headHeight-y-drop)
            if(map.furniture.unobstructed(owner,p,height-.06))
                return begin(position,P3(p.x,y+height,p.z))
        }
        return reject("面前有遮挡，请面向空处再点扔球")
    }
    fun stopBall(){
        game?.stop()
        game=null;dog.watchingToy=false
        clearHands()
    }
    var paused=false;private set
    fun update(floor:RoomFloor,now:Double=inputTime):Boolean{
        inputTime=maxOf(now,inputTime)
        prior=map;map=floor
        val ground=floor.forDog(size)
        val target=site
        val valid=target!=null && floor.furniture.valid(target,size,ground)
        if(target!=null && !valid && !elevated){
            dog.command(Cue.WAIT);site=null
        }
        val space=if(target!=null && valid)target.attach(ground,size) else ground
        paused=if(elevated)!valid else !space.fits(dog.position,dog.yaw)
        if(paused)return false
        pausedTime=.0
        y+=.35*(floor.level-y)
        val active=game
        if(!dog.refreshSpace(space))mind.resume(dog.clock)
        else if(active?.retryAfterScan() ?: dog.retryToy())mind.directed(dog.clock)
        val saved=deferred
        if(saved!=null){
            deferred=null
            val surface=map.furniture.handSurface(saved.point)
            if(inputTime<=saved.expires && sameSurface(surface,saved.top)){
                applyPat(inputTime,saved.point,surface)
            }else hint(inputTime,"地面已恢复，请再拍两次",2.0)
        }
        return true
    }
    // Additional panel actions use the same command path as manual cues.
    // In particular, they must not take a toy out of the dog's mouth.
    fun extraBlock(cue:Cue):String?=when{
        paused -> pauseReason
        game!=null -> "请先结束扔球"
        site!=null || elevated || dog.carrying || dog.task in listOf(Task.PICK,Task.FETCH,Task.RELEASE) ->
            "请等小柴回到地面、放好球"
        cue==Cue.RETRIEVE && dog.looseBall==null -> "先扔一次球，等球落地再试"
        cue==Cue.CHASE_TAIL && !dog.space.clear(dog.position,radius=.48) -> "这里转不开身，请换块空地"
        cue==Cue.PAT && !dog.space.clear(dog.position,radius=.41) -> "这里太窄，换块空地再卧下"
        cue==Cue.INVITE && !(dog.space as IndoorSpace).canTurn(dog.position,dog.yaw,(dog.owner-dog.position).yaw()) ->
            "这里转不开身，先让小柴面向你"
        cue in listOf(Cue.CHASE_TAIL,Cue.SNEEZE) && dog.task in listOf(Task.SETTLE,Task.SIT,Task.PLACE) ->
            "点等候，让小柴先站起来"
        else -> null
    }
    fun request(cue:Cue,forward:Vec,point:Vec?=null):Boolean{
        if(paused)return false
        if(cue!=Cue.EXPLORE && mind.refuse(dog,cue))return false
        if(game!=null)stopBall()
        if(site!=null && !elevated && cue!=Cue.MOUNT){
            site=null;dog.command(Cue.WAIT);dog.refreshSpace(map.forDog(size))
        }
        waitAt=null
        if(cue==Cue.EXPLORE){
            dog.releaseContinuousCommand()
            free=true
            mind.resume(dog.clock)
            return true
        }
        var accepted=dog.interactive(cue,if(cue==Cue.FETCH)dog.owner+forward*3.5 else point?.let(size::simulation))
        if(!accepted && cue==Cue.FETCH && !elevated && !dog.carrying && dog.task==Task.REST){
            // A one-tap toss needs a ball-sized landing and a separate reachable
            // stance for the muzzle. The player may be standing on unmeshed floor.
            val launch=size.stage(dog.owner)
            search@ for(range in listOf(2.1,1.6,1.2,.90,.66,.46,.32)){
                for(angle in listOf(.0,.37,-.37,.78,-.78,1.2,-1.2)){
                    val p=launch+forward.rot(angle)*range
                    if(!map.clear(p,radius=.045) || !clearArc(launch,p,.90,.52,.045))continue
                    if(!dog.canRetrieveAt(size.simulation(p)))continue
                    game=HandBall(this,p).also { it.quickThrow(launch) }
                    dog.watchingToy=true
                    accepted=true
                    break@search
                }
            }
        }
        if(accepted){
            if(cue==Cue.SIT || cue==Cue.WAIT || cue==Cue.PAT)free=false
            mind.directed(dog.clock)
        }
        return accepted
    }
    fun advance(dt:Double,owner:Vec,forward:Vec?=null){
        if(paused){
            pausedTime+=dt.coerceIn(.0,.20)
            inputTime+=dt.coerceIn(.0,.20)
            game?.advance(dt.coerceIn(.0,.09))
            return
        }
        dog.owner=size.simulation(owner)
        mind.ownerForward=forward?.takeIf { it.length()>.05 }?.dir()
        dog.advance(dt.coerceAtMost(.09)){
            if(site!=null && !elevated && dog.task!=Task.APPROACH && !dog.rising){
                site=null
                dog.refreshSpace(map.forDog(size))
            }
            game?.advance(DogSimulation.STEP)
            val ball=game
            if(ball!=null && ball.quick && !ball.flying && (ball.fetching || ball.fetchCount>0))stopBall()
            dog.watchingToy=game?.fetching==false
            waitAt?.let { goal->
                if(dog.task==Task.GREET || dog.task==Task.REST){
                    waitAt=null
                    if(goal.distance(dog.position)<.08)
                        dog.command(if((dog.space as IndoorSpace).roomy(dog.position))Cue.SIT else Cue.WAIT)
                }
            }
            mind.tick(dog,DogSimulation.STEP,free && game==null,map.landmarks)
        }
    }
}
