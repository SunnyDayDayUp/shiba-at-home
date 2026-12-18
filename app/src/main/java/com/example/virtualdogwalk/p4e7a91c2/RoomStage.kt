package com.example.virtualdogwalk.p4e7a91c2

import android.content.pm.PackageManager
import android.util.Log
import android.app.Activity
import android.content.ContextWrapper
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.core.util.Consumer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.PicoTheme
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.example.virtualdogwalk.p4e7a91c2.park.*
import com.example.virtualdogwalk.p4e7a91c2.room.*
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.event.AnimationEvents
import com.pico.spatial.core.ecs.event.SceneEvents
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.*
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.pico.spatial.tracking.hand.HandTrackingProvider
import com.pico.spatial.tracking.hand.HandTrackingData
import com.pico.spatial.tracking.hand.HandPose
import com.pico.spatial.tracking.hand.HandAim
import com.pico.spatial.tracking.hand.HandPinch
import com.pico.spatial.tracking.hand.HandJoint.Index
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import kotlinx.coroutines.delay
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.*

internal const val permission="com.picovr.permission.SPATIAL_DATA"
internal const val handPermission="com.picovr.permission.HAND_TRACKING"
private fun HandPose.openPalm(left:Boolean):P3?{
    fun p(joint:Index)=get(joint).position.let { P3(it.x.toDouble(),it.y.toDouble(),it.z.toDouble()) }
    if(!PatDetector.openDown(left,p(Index.WRIST),p(Index.INDEX_PROXIMAL),p(Index.LITTLE_PROXIMAL),
            p(Index.MIDDLE_TIP)))return null
    return p(Index.PALM)
}
private fun Vector3.point3()=P3(x.toDouble(),y.toDouble(),z.toDouble())
private fun HandPose.grip(pinch:HandPinch?,aim:HandAim?):Grip?{
    val palm=get(Index.PALM).position.point3()
    val thumb=get(Index.THUMB_TIP).position.point3()
    val finger=get(Index.INDEX_TIP).position.point3()
    val middle=get(Index.MIDDLE_TIP).position.point3()
    val distance=(thumb-finger).length()
    val curl=(palm-middle).length()
    if(!distance.isFinite() || !curl.isFinite() || (palm-get(Index.WRIST).position.point3()).length()<.015)return null
    val sdk=pinch?.takeIf { it.isReady }?.pinchValue?.toDouble()?.takeIf { it.isFinite() }?:.0
    val closed=maxOf(sdk.coerceIn(.0,1.0),
        ((.058-distance)/.038).coerceIn(.0,1.0),((.075-curl)/.048).coerceIn(.0,1.0))
    val ray=aim?.takeIf{it.isReady}?.aimPose
    return Grip(palm,closed,ray?.position?.point3(),ray?.rotation?.rotateVector(Vector3(0f,0f,-1f))?.point3(),(thumb+finger)*.5)
}
private fun Vec.stage(y:Double)=Vector3(x.toFloat(),y.toFloat(),z.toFloat())
private fun Entity.pose()=requireNotNull(components[TransformComponent::class.java])
private fun turnY(angle:Double)=Quat(0f,sin(angle*.5).toFloat(),0f,cos(angle*.5).toFloat())

@Composable
internal fun RoomControls.RoomStage(){
    val context=LocalContext.current
    val activity=remember(context) {
        generateSequence(context) { (it as? ContextWrapper)?.baseContext }
            .filterIsInstance<Activity>().firstOrNull()
    }
    val scan=remember { RoomScan() }
    val hmd=remember { HMDTrackingProvider() }
    val hands=remember { AtomicReference<HandTrackingData?>(null) }
    val contacts=remember { mutableMapOf<Entity,Cue>() }
    val nav=LocalSpatialNavigator.current
    var foreground by remember(activity){mutableStateOf(activity !is ComponentActivity)}
    DisposableEffect(activity){
        val stage=activity as? ComponentActivity
        val observer=LifecycleEventObserver { _,event ->
            when(event){
                Lifecycle.Event.ON_START -> {
                    // The composition can be suspended for the entire stop/start
                    // pair. Advance the request even if foreground reads true again.
                    foreground=true
                    open++
                    Log.i(TAG,"stage started request=$open panelVisible=$visible")
                }
                Lifecycle.Event.ON_STOP -> foreground=false
                else -> Unit
            }
        }
        val relaunch=Consumer<Intent> { intent ->
            if(intent.action==Intent.ACTION_MAIN && !exit)open++
        }
        stage?.lifecycle?.addObserver(observer)
        stage?.addOnNewIntentListener(relaunch)
        onDispose {
            stage?.removeOnNewIntentListener(relaunch)
            stage?.lifecycle?.removeObserver(observer)
        }
    }
    // Trigger only on stage entry or an explicit open. Closing the panel
    // while playing must not immediately bring it back.
    LaunchedEffect(foreground,open,exit){
        if(!foreground || exit || visible)return@LaunchedEffect
        val restored=open>1 && nav.restoreWindowContainer(ROOM_PANEL,PANEL_TAG)
        Log.i(TAG,"panel restore=$restored request=$open")
        if(restored)delay(750)
        if(!visible && foreground && !exit){
            nav.openWindowContainer(ROOM_PANEL,PANEL_TAG)
            Log.i(TAG,"panel open requested")
        }
    }
    LaunchedEffect(exit){
        if(exit){
            nav.closeWindowContainer(ROOM_PANEL,PANEL_TAG)
            nav.closeStage()
            activity?.finish()
        }
    }
    DisposableEffect(Unit){
        onDispose {
            commands.clear()
            if(activity?.isChangingConfigurations!=true){
                selected=null;choosing=true;handEnabled=true;ballMode=false;present=false;paused=false;exit=false
            }
        }
    }
    LaunchedEffect(context) {
        while(true){
            val granted=ContextCompat.checkSelfPermission(context,permission)==PackageManager.PERMISSION_GRANTED
            if(access!=granted)Log.i(TAG,"permission=$granted")
            access=granted
            handAccess=ContextCompat.checkSelfPermission(context,handPermission)==PackageManager.PERMISSION_GRANTED
            delay(450)
        }
    }
    LaunchedEffect(selected){selected?.let(scan::resize)}
    if(access && selected!=null)LaunchedEffect(scan){ scan.track() }
    // The scene subscription outlives the first composition / permission prompt.
    val patting by rememberUpdatedState(access && selected!=null && handAccess && handEnabled)
    if(patting){
        val provider=remember { HandTrackingProvider() }
        DisposableEffect(provider){
            Log.i(TAG,"hand tracking started")
            provider.start()
            onDispose { provider.stop();hands.set(null);Log.i(TAG,"hand tracking stopped") }
        }
        LaunchedEffect(provider){provider.dataFlow.collect { hands.set(it) }}
    }
    DisposableEffect(hmd){
        hmd.start()
        onDispose { hmd.stop();contacts.clear() }
    }
    LaunchedEffect(hmd){
        hmd.dataFlow.collect {
            val p=it.hmdPose.position
            val v=it.hmdPose.rotation.rotateVector(Vector3(0f,0f,-1f))
            val dir=Vec(v.x.toDouble(),v.z.toDouble())
            if(dir.length()>.06)scan.head.set(Head(Vec(p.x.toDouble(),p.z.toDouble()),p.y.toDouble(),dir.dir()))
        }
    }
    SpatialView(
        modifier=Modifier.pointerInput(Unit){
            detectSpatialTapGesture(context,TargetEntity.any()){ hit ->
                contacts[hit.targetEntity]?.let { if(!visible)open++ else commands.offer(it) }
            }
        },
        attachments={
            AttachmentPanel(id="hand-target"){
                Box(Modifier.size(96.dp).border(6.dp,PicoTheme.colorScheme.passable,CircleShape))
            }
            AttachmentPanel(id="room-controls"){
                Button(onClick={open++}){Text("打开控制台")}
            }
        },
        initial={content,attachments->
            val root=Entity()
            content.addEntity(root)
            fun place(t:TransformComponent,p:Vec,y:Double)=t.setPosition(root.convertPositionFrom(p.stage(y),null))
            fun rotate(t:TransformComponent,q:Quat)=t.setQuaternion(root.convertRotationFrom(q,null))
            val ring=attachments.entity("hand-target")
            ring?.let { it.enabled=false;root.addChild(it) }
            var lastDecision=-1
            var deliveryState=""
            var lastSample=-1.0
            var lastHandLog=-1.0
            var lastDetail=-1.0
            var reloadAt=.0
            var scanRequest=rescan
            var releases=0
            var observedGame:HandBall?=null
            var fetches=0
            var lastDiagnostic=""
            val menu=attachments.entity("room-controls")
            menu?.let { it.pose().setPosition(Vector3(.0f,1.22f,-1.6f));root.addChild(it) }
            val pet=Entity.loadSuspend("asset://park/shiba.glb")
            val ball=Entity.loadSuspend("asset://park/ball.glb")
            ball.enabled=false
            root.addChild(pet);root.addChild(ball)
            fun light(pitch:Double,yaw:Double,power:Float){
                val l=Entity()
                l.components.set(DirectionalLightComponent(Color4.WHITE,power,false))
                val a=pitch*.5;val b=yaw*.5
                l.pose().setQuaternion(Quat((sin(a)*cos(b)).toFloat(),(cos(a)*sin(b)).toFloat(),
                    (-sin(a)*sin(b)).toFloat(),(cos(a)*cos(b)).toFloat()))
                root.addChild(l)
            }
            light(-.94,-.73,1600f);light(-.48,2.44,750f);light(1.08,.32,380f)
            fun hit(cue:Cue,size:Vector3):Entity{
                val entity=Entity()
                entity.components.set(InteractableComponent())
                entity.components.set(CollisionComponent(collisionShape=listOf(ShapeResource.createBox(size)),
                    physicsMaterial=PhysicsMaterialResource()))
                entity.enabled=false
                contacts[entity]=cue
                root.addChild(entity)
                return entity
            }
            val petHit=hit(Cue.PET,Vector3(.47f,.53f,.65f))
            val ballHit=hit(Cue.FETCH,Vector3(.22f,.20f,.22f))
            // Look up and bind before hiding for scanning. Disabled descendants
            // are omitted by the SDK's default mesh query.
            val skins=pet.findSkinnedMeshEntity(includeDisabled=true).map { mesh ->
                val pose=SkeletonPoseComponent()
                mesh.components.set(pose)
                val names=pose.getJointNames()
                check("Head" in names)
                Triple(pose,names.map{jointNames.indexOf(it)},pose.getJointTransforms())
            }
            pet.enabled=false
            Log.i(TAG,"ready skins=${skins.size} menu=${menu!=null} activity=${activity!=null}")
            val transforms=Array(jointNames.size){ Transform() }
            val unit=Vector3(1f,1f,1f)
            var session:RoomSession?=null
            var floor:RoomFloor?=null
            var last:Task?=null
            var nextLog=.0
            var until=.0
            var posed=false
            var menuRequest=-1
            var generation=reset
            var attempted:RoomFloor?=null
            var refreshLabel=.0
            var direction=""
            content.subscribe(AnimationEvents.PostSystemUpdate::class.java){
                val data=session?.dog?.motion?.pose?.packed ?:return@subscribe
                for(i in transforms.indices){
                    val j=i*7
                    transforms[i]=Transform(Vector3(data[j].toFloat(),data[j+1].toFloat(),data[j+2].toFloat()),
                        Quat(data[j+3].toFloat(),data[j+4].toFloat(),data[j+5].toFloat(),data[j+6].toFloat()),unit)
                }
                var applied=0
                for((pose,order,rest) in skins){
                    if(pose.setJointTransforms(order.mapIndexed{ j,i->if(i<0)rest[j] else transforms[i] }))applied++
                }
                if(!posed && applied>0){
                    posed=applied==skins.size
                    Log.i(TAG,"skeleton applied=$applied/${skins.size}")
                }
            }
            content.subscribe(SceneEvents.Update::class.java){e->
                val head=scan.head.get()?:return@subscribe
                val at=head.point
                val aim=head.forward
                val elapsed=e.deltaTime.toDouble()
                // Re-anchor just the restore button when the panel is hidden.
                // The dog and the ball remain in their stage coordinates.
                menu?.enabled=!visible
                if(visible)menuRequest=-1
                if(!visible && menuRequest!=open && menu!=null){
                    val wanted=at+aim*1.25+Vec(-aim.z,aim.x)*.45
                    place(menu.pose(),wanted,head.height-.26)
                    rotate(menu.pose(),turnY((at-wanted).yaw()))
                    menuRequest=open
                }
                val size=selected
                if(!access || floor?.cell!=size?.cell){floor=null;attempted=null}
                if((session!=null && session?.size!=size) || generation!=reset){
                    session=null;attempted=null;generation=reset
                    commands.clear()
                    throwDetail="";energy="";lastDecision=-1
                }
                if(access && size!=null){
                    val fresh=scan.pending.getAndSet(null)
                    if(fresh!=null && fresh.cell==size.cell){
                        floor=fresh
                        session?.let { current->
                            val wasPaused=current.paused
                            val hadGame=current.game!=null
                            current.update(fresh,android.os.SystemClock.elapsedRealtimeNanos()*1e-9)
                            if(current.paused!=wasPaused){
                                Log.i(TAG,"tracking paused=${current.paused} retained=true ${current.pauseReason}")
                                reloadAt=.0
                                if(!current.paused){
                                    if(hadGame && current.game==null)ballMode=false
                                    message=current.handHint
                                    until=current.dog.clock+1.2
                                    Log.i(TAG,"resumed ${current.patReport} ${current.handHint}")
                                }
                            }
                        }
                    }
                    val room=floor
                    if(room!=null && session==null && attempted!==room){
                        attempted=room
                        room.spawn(at,aim,size)?.let { spot->
                            val k=size.scale.toFloat()
                            val scale=Vector3(k,k,k)
                            for(entity in listOf(pet,petHit,ball,ballHit))entity.pose().setScaleVector(scale)
                            posed=false
                            session=RoomSession(room,spot,at,size)
                            nextLog=.0;refreshLabel=.0;until=.0;last=null
                            Log.i(TAG,"spawn size=${size.percent}% floorCells=${room.floorCells} range=${spot.distance(at)}")
                        }
                    }
                }
                ring?.enabled=false
                val live=session
                paused=live?.paused==true
                present=live!=null && !live.paused && access && floor!=null
                if(live==null || !access || floor==null){
                    canCollect=false;collectBall=false
                    hands.set(null)
                    pet.enabled=false;petHit.enabled=false;ball.enabled=false;ballHit.enabled=false
                    commands.clear()
                    message=when {
                        size==null || (floor?.floorCells?:0)==0 -> "请缓慢环视前方地板和家具"
                        size==DogSize.POCKET -> "请看向前方约 ${size.sideCm} 厘米见方的空地"
                        else -> "需要约 ${size.sideCm} 厘米见方的空地，可换更小的柴犬"
                    }
                    return@subscribe
                }
                val dog=live.dog
                val sample=hands.getAndSet(null)
                val now=android.os.SystemClock.elapsedRealtimeNanos()*1e-9
                val lookingForPath=dog.asking || live.game?.waitingForPath==true
                if((live.paused || dog.returnBlocked || lookingForPath) && (now>=reloadAt || rescan!=scanRequest)){
                    scanRequest=rescan
                    reloadAt=now+2.5
                    scan.requestRefresh()
                    Log.i(TAG,"refresh after=${live.pauseSeconds}s reason=${if(live.paused)live.pauseReason else if(lookingForPath)"fetch-blocked" else "return-blocked"}")
                }
                if(ballMode && handAccess && live.game==null && !live.paused){
                    releases=0;throwDetail=""
                    val created=live.startBall(aim,head.height)
                    Log.i(TAG,"ballStart=$created reason=${live.ballReason} task=${dog.task}")
                    if(!created){
                        ballMode=false
                        message=live.ballReason
                        until=dog.clock+2
                    }
                }
                if(live.game?.quick==true && ballMode)ballMode=false
                if((!ballMode || !handAccess) && live.game?.quick==false)live.stopBall()
                val game=live.game
                if(observedGame!==game){
                    observedGame=game
                    fetches=0
                }
                canCollect=game?.canCollect==true
                if(collectBall){
                    collectBall=false
                    if(game?.canCollect==true){
                        game.collect()
                        Log.i(TAG,"collect existing ball task=${dog.task} pickup=${dog.pickupReason}")
                    }
                }
                if(assistPickup && game!=null){
                    assistPickup=false
                    game.assist(now)
                }
                if(patting){
                    if(sample!=null){
                        lastSample=now
                        val wasHeld=game?.held==true
                        game?.input(now,sample.left?.grip(sample.leftPinch,sample.leftAim),
                            sample.right?.grip(sample.rightPinch,sample.rightAim))
                        if(game!=null && wasHeld!=game.held)
                            Log.i(TAG,"held=${game.held} grabs=${game.grabs} ${game.detail} ${game.status}")
                        if(game!=null && releases!=game.releaseCount){
                            releases=game.releaseCount
                            throwDetail=game.status
                            Log.i(TAG,"release ${game.report}")
                        }
                        // While a hand owns the ball, its release cannot count as a pat.
                        // Otherwise the same stream remains available to BOTH detectors.
                        val first=live.firstCount
                        val pairs=live.patCount
                        val pat=live.hands(now,if(wasHeld)null else sample.left?.openPalm(true),
                            if(wasHeld)null else sample.right?.openPalm(false),
                            sample.left!=null || sample.right!=null)
                        if(game!=null && live.game==null)ballMode=false
                        if(live.firstCount!=first)Log.i(TAG,"first pat ${live.diagnostics}")
                        if(live.patCount!=pairs){
                            message=live.handHint
                            until=dog.clock+1.6
                            Log.i(TAG,"double pat accepted=$pat paused=${live.paused} ${live.patReport} ${live.handHint}")
                        }
                    }else if(now-lastSample>.30){
                        live.clearHands()
                        live.hint(now,"未收到手部数据，请检查头显手部追踪")
                    }
                    val pickup=live.game?.takeUnless { it.flying || (it.fetching && !it.waitingForPath) }
                    val status=if(now-lastSample>.30)live.handHint else pickup?.status?:live.handHint
                    if(now-lastHandLog>(if(pickup==null)2.5 else .55) || lastDiagnostic!=status && now-lastHandLog>.32){
                        Log.i(TAG,"gesture=$status detail=${live.diagnostics} grip=${pickup?.detail} ball=${live.game!=null} paused=${live.paused}")
                        lastDiagnostic=status;lastHandLog=now
                    }
                    if(now-lastDetail>.10){
                        handDetail=if(now-lastSample>.30)live.diagnostics else pickup?.detail?:live.diagnostics
                        lastDetail=now
                    }
                    handStatus=status
                    val mark=if(game?.highlight==true && !game.hovering && live.game!=null)
                        game.point.copy(y=live.y+.009) else live.marker
                    if(ring!=null && mark!=null){
                        place(ring.pose(),mark.flat(),mark.y)
                        rotate(ring.pose(),Quat(-.7071068f,0f,0f,.7071068f))
                        ring.enabled=true
                    }
                }else{
                    live.clearHands()
                    live.cancelDeferred()
                }
                while(true){
                    val cue=commands.poll()?:break
                    ballMode=false
                    val block=if(extraActions.any { it.second==cue })live.extraBlock(cue) else null
                    val ok=block==null && live.request(cue,aim,if(cue==Cue.PAT)live.position else null)
                    Log.i(TAG,"cue=$cue ok=$ok quick=${live.game?.quick==true} reason=${if(ok)"" else block?:dog.reason}")
                    if(!ok){
                        until=dog.clock+1.7
                        message=block?:if(dog.clock<dog.refusalUntil)"小柴累了，先歇一会儿" else "这里空间不够，请换个方向"
                    }
                }
                live.advance(elapsed,at,aim)
                val mind=live.mind
                if(lastDecision!=mind.decisions){
                    lastDecision=mind.decisions
                    Log.i(TAG,"decision=$lastDecision intent=${mind.intent} reason=${mind.reason} landmark=${mind.landmark} task=${dog.task}")
                }
                if(game!=null && game.fetchCount!=fetches){
                    fetches=game.fetchCount
                    Log.i(TAG,"retrieve accepted=${game.fetching && !dog.asking} quick=${game.quick} attempt=${game.fetchCount} result=${game.status} pickup=${dog.pickupReason} reason=${dog.reason}")
                }
                val scale=live.size.scale
                val delivery=when{
                    dog.asking || live.game?.waitingForPath==true -> "fetch-blocked"
                    dog.offering -> "offer"
                    dog.returnBlocked -> "blocked"
                    dog.backing -> "reverse"
                    dog.carrying -> "carrying"
                    else -> ""
                }
                if(deliveryState!=delivery){
                    deliveryState=delivery
                    Log.i(TAG,"delivery=${delivery.ifEmpty { "end" }} task=${dog.task} ownerCm=${(dog.position.distance(dog.owner)*scale*100).roundToInt()} returned=${dog.retrieved} reason=${dog.reason} pickup=${dog.pickupReason}")
                }
                val position=live.position
                place(pet.pose(),position,live.y+scale*dog.height)
                place(petHit.pose(),position,live.y+scale*(dog.height+.26-.10*dog.lyingChest))
                val q=turnY(dog.yaw)
                rotate(pet.pose(),q);rotate(petHit.pose(),q)
                pet.enabled=true;petHit.enabled=!live.paused
                val toy=dog.ball
                ball.enabled=toy!=null;ballHit.enabled=toy!=null && !dog.carrying && live.game==null && !live.paused
                if(toy!=null){
                    // Keep the ball easy to spot while it belongs to the user.
                    val ballScale=if(live.game?.fetching==false)max(.75,scale) else scale
                    val k=ballScale.toFloat()
                    ball.pose().setScaleVector(Vector3(k,k,k))
                    place(ball.pose(),live.size.stage(toy),live.y+max(scale*dog.ballY,ballScale*DogSimulation.RADIUS))
                    place(ballHit.pose(),live.size.stage(toy),live.y+scale*dog.ballY)
                    val r=dog.ballRotation
                    rotate(ball.pose(),Quat(r.x.toFloat(),r.y.toFloat(),r.z.toFloat(),r.w.toFloat()))
                }
                if(live.paused){
                    message=if(live.pauseSeconds>=6)"${live.pauseReason} · 请扫一下小柴脚边，或点重新放置"
                        else "${live.pauseReason} · 正在重扫 ${live.pauseSeconds} 秒，仍可拍击"
                    return@subscribe
                }
                // Help find a dog outside the narrow field of view, without
                // drawing a virtual floor or a marker on top of real objects.
                if(dog.clock>=refreshLabel){
                    refreshLabel=dog.clock+.35
                    val state=mind.drives
                    fun points(v:Double)=(100*v).roundToInt()
                    energy="${live.activity}  ·  体力 ${points(1-state.fatigue)}  ·  兴奋 ${points(state.excitement)}  ·  好奇 ${points(state.curiosity)}  ·  亲密 ${points(state.bond)}"
                    val delta=position-at
                    val angle=atan2(-aim.z*delta.x+aim.x*delta.z,aim.x*delta.x+aim.z*delta.z)
                    val where=when {
                        delta.length()<.57->"脚边"
                        abs(angle)>2.37->"身后"
                        angle>.61->"右边"
                        angle<-.61->"左边"
                        else->"前方"
                    }
                    direction="  ·  "+where+" "+(delta.length()*10).roundToInt()/10.0+" m"
                }
                val feedback=when(dog.interaction){
                    "RETURN_BLOCKED" -> "小柴叼着球等路通，请扫一下回来的路"
                    "OFFER" -> if(game!=null)"靠近球捏合，接住小柴递来的球" else "小柴把球送回来了"
                    "HELP" -> live.game?.status?:"球被挡住了，小柴在向你求助"
                    "YIELD" -> "停步让你先走"
                    "ASIDE" -> "绕到你身旁"
                    "FOLLOW" -> "跟着你散步"
                    "NUZZLE" -> "蹭蹭你的手"
                    "STROKE" -> "享受抚摸"
                    "TIRED" -> "小柴累了，先歇一会儿"
                    else -> null
                }
                if(feedback!=null)message=feedback+direction
                else if(live.game!=null)message=live.game!!.status
                else if(until<=dog.clock)message=when(dog.task){
                    Task.APPROACH->"正在走向起跳点"
                    Task.UP->"正在跳上${live.site?.kind?.title?:"台面"}"
                    Task.PERCH->"在${live.site?.kind?.title?:"台面"}上，点召回可下来"
                    Task.DOWN->"正在跳回地面"
                    Task.RECALL->"正在跑向你"
                    Task.SPRINT->"快跑"
                    Task.SNIFF->live.scentName?.let { "在${it}旁闻闻" }?:"正在闻闻"
                    Task.DAZED->"受惊后回头看你"
                    Task.GO->live.scentName?.let { "正走到${it}旁闻闻" }?:"四处逛逛"
                    Task.PLACE->"跑向拍地的位置"
                    Task.SIT->when(dog.clip){
                        "Rise"->"正在起身"
                        "SitDown"->"正在坐下"
                        "Pet"->"坐着享受摸摸"
                        else->"坐着等你"
                    }
                    Task.SETTLE->when(dog.clip){
                        "Pet"->"享受摸摸"
                        "LieDown"->"正在卧下"
                        "Rise"->"正在起身"
                        "Lie"->if(dog.restingLow)"卧地恢复体力" else "卧着等摸摸"
                        else->"在等你摸摸"
                    }
                    Task.CHASE_TAIL->"追着自己的尾巴转圈"
                    Task.SNEEZE->"阿嚏！"
                    Task.INVITE->"想和你玩"
                    Task.PICK,Task.FETCH,Task.RETURN,Task.RELEASE->"捡球中"
                    Task.GREET->if(dog.pet)"享受摸摸" else "看着你"
                    else->if(live.free)"自主活动中" else "在等你"
                }+direction
                if(last!=dog.task || dog.clock>=nextLog){
                    Log.i(TAG,"task=${dog.task} motion=${dog.clip} reason=${dog.reason} legs=${dog.route.size} distance=${dog.distance*scale} speed=${dog.speed*scale} safe=${if(live.elevated)live.site!=null else (dog.space as IndoorSpace).fits(dog.position,dog.yaw)}")
                    last=dog.task;nextLog=dog.clock+if(dog.route.isNotEmpty()).64 else 4.0
                }
            }
        })
}
