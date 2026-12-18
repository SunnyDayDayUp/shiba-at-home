package com.example.virtualdogwalk.p4e7a91c2.room

import com.example.virtualdogwalk.p4e7a91c2.park.*
import kotlin.math.*

internal data class Grip(val point:P3,val closed:Double,val origin:P3?=null,val ray:P3?=null,val pinch:P3?=null){
    fun distance(ball:P3)=min((point-ball).length(),pinch?.let{ (it-ball).length() }?:Double.MAX_VALUE)
    fun reaches(ball:P3):Boolean{
        if(distance(ball)<.245)return true
        val delta=ball-(origin?:return false)
        val axis=ray?:return false
        val along=delta.dot(axis)
        return along in .05..3.0 && (delta-axis*along).length()<.14+.055*along
    }
}

/** All readings and projectile integration are in stage metres, regardless of dog size. */
internal class HandBall(private val session:RoomSession,private val start:Vec,private var hover:P3?=null){
    private val dog get()=session.dog
    private val size get()=session.size
    private val radius=DogSimulation.RADIUS*size.scale
    private fun ground(p:Vec)=P3(p.x,session.y+radius,p.z)
    private fun onFloor(p:Vec)=session.ballFloor(p,max(.022,radius))
    val hovering get()=hover!=null && !held && !flying && !fetching
    var point=hover?:ground(start);private set
    var highlight=false;private set
    var status=if(hover==null)"球在脚边，伸手或指向球，捏合拿起" else "球在面前，张手再捏合拿起";private set
    private var left:Boolean?=null
    val held get()=left!=null
    var fetching=false;private set
    var flying=false;private set
    val waitingForPath get()=fetching && !quick && dog.canRecheckToy
    fun retryAfterScan():Boolean{
        if(!waitingForPath || !onFloor(landing))return false
        val toy=dog.looseBall?:return false
        if(size.stage(toy).distance(landing)>.001 || !dog.retryToy(manual=true))return false
        highlight=false
        assistUntil=-1.0
        fetchCount++
        status="路通了，小柴继续捡球"
        return true
    }
    private var last=-1.0
    private class Pickup {
        var openAt=-10.0
        var aimedAt=-10.0
        var closeAt=-10.0
        var last=-10.0
        fun ready(h:Grip?,now:Double,ball:P3,assist:Boolean):Boolean{
            if(h==null)return false
            if(now-last>.25 || now<=last){openAt=-10.0;aimedAt=-10.0;closeAt=-10.0}
            last=now
            if(h.reaches(ball))aimedAt=now
            if(h.closed<.44)openAt=now
            if(h.closed<.56 || h.distance(ball)>.20)closeAt=-10.0
            else if(closeAt<.0)closeAt=now
            // A hand can reappear already closed when the headset looks down.
            // A relaxed hand can still report around 60% curl after a throw.
            // Keep near pickup easy, but require a deliberate remote pinch.
            val threshold=if(!assist && h.distance(ball)>.38).76 else .56
            return h.closed>=threshold && (now-openAt<.95 && (assist || now-aimedAt<.32) ||
                closeAt>=.0 && now-closeAt>=.13)
        }
    }
    private var leftPick=Pickup()
    private var rightPick=Pickup()
    private var assistUntil=-1.0
    fun assist(now:Double){
        if(held || flying || (fetching && !waitingForPath) || waitingForFloor)return
        leftPick=Pickup();rightPick=Pickup()
        assistUntil=now+8.0
        status="辅助拿球 · 张开一只手，再捏合"
    }
    var detail="等待手进入视野";private set
    var grabs=0;private set
    private fun describe(h:Grip?,side:String)=if(h==null)"$side 未跟踪" else
        "$side ${(h.distance(point)*100).roundToInt()} cm 捏合 ${(h.closed*100).roundToInt()}%"

    // Fit a sustained part of the swing, not the last frame of the pinch.
    private data class Reading(val time:Double,val p:P3)
    private val history=ArrayDeque<Reading>()
    private var swingAgeMs=-1
    private var swingSpanMs=0
    private var resets=0
    private fun beginGrip(){
        history.clear()
        resets=0
    }
    private fun remember(now:Double,p:P3){
        val prior=history.lastOrNull()
        if(prior!=null){
            val dt=now-prior.time
            if(dt<=.002)return
            if(dt>.115 || (p-prior.p).length()>max(.085,dt*9)){
                history.clear()
                resets++
            }
        }
        history.addLast(Reading(now,p))
        while(history.isNotEmpty() && now-history.first().time>.400)history.removeFirst()
    }
    private fun swing(now:Double):P3 {
        swingAgeMs=-1
        swingSpanMs=0
        var best=P3()
        var score=.0
        for(j in history.lastIndex downTo 2){
            val end=history[j]
            val age=now-end.time
            if(age>.240+1e-9)break
            // Only an actual moving sample can end a swing. Appending still
            // frames must not turn an intentional set-down into a late throw.
            val prior=history[j-1]
            val tail=(end.p-prior.p).flat()
            if(tail.length()<.18*(end.time-prior.time))continue
            for(i in j-2 downTo 0){
                val start=history[i]
                val dt=end.time-start.time
                if(dt>.160 || now-start.time>.400)break
                if(dt<.042)continue
                val delta=end.p-start.p
                val horizontal=delta.flat()
                val travel=horizontal.length()
                if(travel<.035 || horizontal.x*tail.x+horizontal.z*tail.z<=.0)continue
                val speed=travel/dt
                // Keep light tosses, but only retain an older, pronounced
                // swing. Ignore a backswing followed by a change of direction.
                if(age>.145 && (travel<.075 || speed<.65))continue
                val after=(point-end.p).flat()
                if(after.x*horizontal.x+after.z*horizontal.z < -.05*travel)continue
                val merit=speed*min(1.0,dt/.078)*(1-1.35*age)
                if(merit>score){
                    score=merit
                    best=delta*(1/dt)
                    swingAgeMs=(age*1000).roundToInt()
                    swingSpanMs=(dt*1000).roundToInt()
                }
            }
        }
        return best
    }
    var report="";private set
    var releaseCount=0;private set
    var fetchCount=0;private set
    var horizontalDistance=.0;private set
    private var origin=point
    private var landing=start
    private var duration=.0
    private var time=.0
    private var chase=false
    private var previous=start
    private var observed=-1.0
    private var releasedAt=-1.0
    private var receiving:Boolean?=null
    private var takeSince=-1.0
    private var lastGrip=-1.0

    private fun receive(now:Double,l:Grip?,r:Grip?){
        val ball=dog.ball?:return
        val pos=size.stage(ball)
        val mouth=P3(pos.x,session.y+dog.ballY*size.scale,pos.z)
        fun ready(h:Grip?)=h!=null && h.closed>=.56 && h.distance(mouth)<.18
        val side=when {
            ready(l) -> true
            ready(r) -> false
            else -> { receiving=null;return }
        }
        if(receiving!=side || now-lastGrip>.10 || now<=lastGrip)takeSince=now
        receiving=side;lastGrip=now
        if(now-takeSince<.09 || !dog.takeBall())return
        val hand=if(side)l!! else r!!
        fetching=false
        receiving=null
        left=side;grabs++
        beginGrip()
        previous=if(onFloor(pos))pos else start
        point=hand.point
        time=.0;last=now;observed=now
        sync()
        status="接住了！挥手松开可再扔"
    }

    init { sync() }
    private fun sync(){
        dog.handToy(size.simulation(point.flat()),max(radius,point.y-session.y)/size.scale)
    }
    fun input(now:Double,l:Grip?,r:Grip?){
        if(waitingForFloor)return
        if((fetching && !waitingForPath) || flying){
            if(fetching && dog.offering)receive(now,l,r) else receiving=null
            return
        }
        highlight=false
        if(!held){
            if(now>=assistUntil)assistUntil=-1.0
            val assist=hovering || now<assistUntil
            val hitL=leftPick.ready(l,now,point,assist)
            val hitR=rightPick.ready(r,now,point,assist)
            highlight=now-max(leftPick.aimedAt,rightPick.aimedAt)<.32
            detail=describe(l,"左")+" · "+describe(r,"右")
            left=when{
                hitL -> true
                hitR -> false
                else -> {
                    if(waitingForPath && !assist && !highlight)return
                    if(hovering)status="球在面前，张手再捏合拿起"
                    else if(assist)status="辅助拿球 · 张开一只手，再捏合"
                    else if(highlight)status="已对准球，捏合拿起"
                    else if(now-releasedAt>1.5)status="伸手靠近或指向球，捏合拿起"
                    return
                }
            }
            detail="拾取前 $detail"
            grabs++
            assistUntil=-1.0
            highlight=false
            leftPick=Pickup();rightPick=Pickup()
            fetching=false
            dog.cancelHelp()
            dog.caress.reset()
            if(hover==null)previous=point.flat()
            beginGrip()
            last=-1.0
        }
        val hand=if(left==true)l else r
        if(hand==null || now-last>.24 && last>=.0){
            if(last>=.0 && now-last>.24){
                left=null;point=hover?:ground(previous);history.clear();sync()
                detail="手部追踪中断"
                status="手部追踪中断，球已放回";releasedAt=now
            }
            return
        }
        if(!hand.point.length().isFinite())return
        // Include the release frame unless the pose jumps as the hand opens.
        if(last>=.0)detail=if(left==true)"左手持球" else "右手持球"
        if(hand.closed<.32){
            val gap=now-last
            if(gap in .003.. .09 && (hand.point-point).length()<min(.15,8*gap)){
                point=hand.point.copy(y=max(hand.point.y,session.y+radius))
                remember(now,point)
            }
            left=null
            release(now)
            return
        }
        point=hand.point.copy(y=max(hand.point.y,session.y+radius))
        remember(now,point)
        last=now
        sync()
        status="挥手松开投球，原地松开可放下"
    }
    var quick=false;private set
    fun quickThrow(launch:Vec){
        quick=true
        origin=ground(launch)+P3(.0,.90,.0)
        point=origin
        time=.0;duration=.52
        chase=true;flying=true
        status="已向附近空地投球"
        sync()
    }
    private fun release(now:Double){
        releasedAt=now
        val p=point.flat()
        val velocity=swing(now)
        val v=velocity.flat()
        val speed=v.length()
        val deliberate=speed>=.32
        val up=if(deliberate)velocity.y.coerceIn(-1.8,3.6) else .0
        val height=max(.0,point.y-session.y-radius)
        duration=max(.08,(up+sqrt(up*up+19.62*height))/9.81)
        origin=point
        // Keep the fine control of a soft toss. Give faster throws up to
        // 20% more horizontal range, independently of the dog's size.
        val gain=1.38+.27*((speed-.65)/1.15).coerceIn(.0,1.0)
        val desired=if(deliberate)(speed*duration*gain).coerceIn(.12,5.5) else .0
        val axis=v.dir()
        var reason=if(deliberate)"clear" else "rest"
        landing=p
        // Only the ball's swept arc and a measured floor matter here.
        // Plan the dog's path once the ball actually comes to rest.
        if(deliberate){
            val steps=ceil(desired/.025).toInt()
            for(i in steps downTo 1){
                val q=p+axis*(desired*i/steps)
                if(!onFloor(q)){
                    // An obstacle can also cover the floor cells beneath it.
                    // Preserve a known collision as we search back to its rim.
                    if(reason=="clear")reason="floor"
                }
                else if(!session.clearArc(p,q,height,duration,max(radius,.022)))reason="obstacle"
                else{
                    landing=q
                    break
                }
            }
        }
        chase=deliberate && onFloor(landing)
        horizontalDistance=p.distance(landing)
        releaseCount++
        report="speedCm=${(speed*100).roundToInt()} desiredCm=${(desired*100).roundToInt()} actualCm=${(horizontalDistance*100).roundToInt()} reason=$reason chase=$chase " +
            "samples=${history.size} resets=$resets swingMs=$swingSpanMs delayMs=$swingAgeMs upCm=${(up*100).roundToInt()} heightCm=${(height*100).roundToInt()}"
        if(!onFloor(landing)){
            point=hover?:ground(previous);sync()
            status="没有可用落点，球已放回"
            return
        }
        hover=null
        flying=true;time=.0
        val distance="${(horizontalDistance*100).roundToInt()} 厘米"
        status=when(reason){
            "floor" -> "飞出 $distance · 已到扫描地面边缘"
            "obstacle" -> "飞出 $distance · 前方有遮挡"
            "rest" -> "轻轻放下"
            else -> "球已出手 · $distance"
        }
    }
    val canCollect get()=!session.paused && !quick && !held && !flying && !hovering &&
        !waitingForFloor && (!fetching || waitingForPath) && dog.looseBall!=null

    fun collect(){
        if(!canCollect)return
        landing=point.flat()
        assistUntil=-1.0
        highlight=false
        leftPick=Pickup();rightPick=Pickup()
        retrieve()
    }
    private fun retrieve(){
        val tired=session.mind.refuse(dog,Cue.RETRIEVE)
        val floorKnown=onFloor(landing)
        fetching=!tired && floorKnown && dog.command(Cue.RETRIEVE)
        if(!fetching && !tired){
            dog.askForHelp(newToy=!floorKnown)
            // Keep the landed toy available to retryToy on a fresh scan.
            // Otherwise the hand controller writes it back every frame.
            if(dog.asking)fetching=true
        }
        fetchCount++
        status=when{
            tired -> "小柴累了，先让它恢复体力"
            !floorKnown -> "请扫一下球落地的位置"
            dog.asking -> "小柴正在寻找另一条路"
            fetching -> "小柴正在捡球"
            else -> "小柴够不到球，请换个方向"
        }
    }
    private var waitingForFloor=false
    fun advance(dt:Double){
        if(waitingForFloor){
            if(session.paused)return
            waitingForFloor=false
            retrieve()
            return
        }
        if(fetching){
            if(dog.offering)status="伸手靠近嘴边的球，捏合接住"
            else if(dog.returnBlocked)status="小柴叼着球等路通，请扫一下回来的路"
            else if(dog.backing)status="小柴叼着球，正在退到能转身的位置"
            else if(dog.task==Task.RETURN)status="小柴正在把球叼回来"
            else if(dog.task==Task.FETCH)status="小柴正在捡球"
            else if(dog.task==Task.PICK)status="小柴在叼球"
            else if(dog.task==Task.RELEASE)status="小柴在放球"
            if(dog.asking || waitingForPath){
                if(waitingForPath && (highlight || assistUntil>=.0))return
                status=if(!onFloor(landing))"请扫一下球落地的位置" else when(dog.pickupReason){
                    "stance","pivot" -> "球边转不开身，正在重找站位"
                    "home" -> "请扫一下小柴回来的路和你的脚边"
                    else -> "去球边的路被挡住了，正在重找路线"
                }
                return
            }
            if(dog.task !in listOf(Task.FETCH,Task.PICK,Task.RETURN,Task.RELEASE) && !dog.carrying){
                fetching=false
                val p=dog.ball?.let(size::stage)
                // A missed pickup stays at the original landing, even if
                // that cell has temporarily disappeared from the scan.
                val missed=p!=null && p.distance(landing)<.001 && dog.task==Task.REST
                point=ground(if(missed)landing else if(p!=null && onFloor(p))p else start)
                sync()
                status=if(missed)"暂时够不到球，点辅助拿球可收回" else "可以再次拿球，或结束扔球"
            }
            return
        }
        if(held){
            if(observed==last)time+=dt else time=.0
            observed=last
            if(time>.26)input(last+time,null,null)
            return
        }
        if(!flying){
            point=hover?:ground(point.flat())
            sync()
            return
        }
        time+=dt
        val t=min(1.0,time/duration)
        val end=ground(landing)
        point=origin+(end-origin)*t+P3(.0,4.905*duration*duration*t*(1-t),.0)
        sync()
        if(t>=1.0){
            flying=false
            if(!chase)status="球已落地，捏合拿起"
            else if(session.paused){
                waitingForFloor=true
                status="球已落地，地面恢复后去捡"
            }else retrieve()
        }
    }
    fun stop(){
        if(!fetching){
            point=ground(if(held || flying || hovering)previous else point.flat())
            sync()
        }
    }
}
