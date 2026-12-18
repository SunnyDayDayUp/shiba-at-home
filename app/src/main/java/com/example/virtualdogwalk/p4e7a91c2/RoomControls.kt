package com.example.virtualdogwalk.p4e7a91c2

import android.app.Activity
import android.content.ContextWrapper
import android.util.Log
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.example.virtualdogwalk.p4e7a91c2.park.Cue
import com.example.virtualdogwalk.p4e7a91c2.room.*
import com.pico.spatial.ui.design.*
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import java.util.concurrent.ConcurrentLinkedQueue

internal const val ROOM_PANEL="ShibaControls"
internal val extraActions=listOf(
    "邀玩" to Cue.INVITE,"追尾巴" to Cue.CHASE_TAIL,"打喷嚏" to Cue.SNEEZE,
    "受惊回看" to Cue.SWAT,"原地卧下" to Cue.PAT,"捡回球" to Cue.RETRIEVE)
internal const val PANEL_TAG="controls"

// The two PICO containers have separate activities. Never retain either activity here.
internal class RoomControls {
    val commands=ConcurrentLinkedQueue<Cue>()
    var selected by mutableStateOf<DogSize?>(null)
    var choosing by mutableStateOf(true)
    var access by mutableStateOf(false)
    var handAccess by mutableStateOf(false)
    var handStatus by mutableStateOf("等待手掌进入视野")
    var ballMode by mutableStateOf(false)
    var handEnabled by mutableStateOf(true)
    var handDetail by mutableStateOf("等待手掌")
    var throwDetail by mutableStateOf("")
    var assistPickup by mutableStateOf(false)
    var collectBall by mutableStateOf(false)
    var canCollect by mutableStateOf(false)
    var rescan by mutableIntStateOf(0)
    var paused by mutableStateOf(false)
    var present by mutableStateOf(false)
    var energy by mutableStateOf("")
    var message by mutableStateOf("请看向前方空地，缓慢环视地板和家具")
    var visible by mutableStateOf(false)
    var exit by mutableStateOf(false)
    var reset by mutableIntStateOf(0)
    var open by mutableIntStateOf(0)
}

@Composable
internal fun RoomControls.Window(modifier:Modifier){
    val nav=LocalSpatialNavigator.current
    val context=LocalContext.current
    val activity=remember(context){
        generateSequence(context) { (it as? ContextWrapper)?.baseContext }
            .filterIsInstance<Activity>().firstOrNull()
    }
    // A stopped PICO panel can stay composed while its stage is resumed.
    // Track the actual window lifecycle so a hidden panel can be restored.
    DisposableEffect(activity){
        val lifecycle=(activity as? LifecycleOwner)?.lifecycle
        val observer=LifecycleEventObserver { _,event ->
            when(event){
                Lifecycle.Event.ON_START -> { visible=true;Log.i(TAG,"native window visible") }
                Lifecycle.Event.ON_STOP -> { visible=false;Log.i(TAG,"native window hidden") }
                else -> Unit
            }
        }
        if(lifecycle==null)visible=true else lifecycle.addObserver(observer)
        Log.i(TAG,"native window ready")
        onDispose {
            lifecycle?.removeObserver(observer)
            visible=false
        }
    }
    fun request(name:String,code:Int){
        activity?.let { ActivityCompat.requestPermissions(it,arrayOf(name),code) }
    }
    fun ballToggle(){
        assistPickup=false;collectBall=false;canCollect=false
        ballMode=!ballMode
        if(ballMode){
            handEnabled=true
            if(!handAccess)request(handPermission,472)
        }
        Log.i(TAG,"ballMode=$ballMode hands=$handEnabled")
    }
    val size=selected
    var more by remember(size,ballMode) { mutableStateOf(false) }
    val colors=PicoTheme.colorScheme
    val type=PicoTheme.typography
    Column(modifier
        .fillMaxSize().verticalScroll(rememberScrollState()).padding(28.dp),
        verticalArrangement=Arrangement.spacedBy(16.dp)){
        Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
            Text("小柴到家",style=type.titleLarge,modifier=Modifier.weight(1f))
            if(size!=null && !choosing)Button(onClick={choosing=true}){Text("大小 · ${size.percent}%")}
            Button(onClick={nav.closeWindowContainer()}){Text("收起")}
            Button(onClick={exit=true}){Text("退出应用")}
        }
        if(choosing || size==null){
            Text("选择小柴的体型",style=type.bodyLarge)
            Text("小房间推荐迷你。下方标注的是建议预留的方形空地。",style=type.bodyMedium,color=colors.labelSecondary)
            for(pair in DogSize.entries.chunked(2))Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
                for(option in pair)Button(modifier=Modifier.weight(1f),onClick={
                    if(selected!=option)ballMode=false
                    selected=option
                    choosing=false
                    if(!access)request(permission,471)
                    Log.i(TAG,"size=${option.percent}%")
                }){ Text("${option.title} ${option.percent}%   ·   ${option.sideCm} 厘米") }
            }
        }else if(!access){
            Text("请允许使用空间数据，识别地面和家具",style=type.bodyLarge)
            Button(onClick={request(permission,471)}){Text("允许空间识别")}
        }else{
            Text(message,style=type.bodyLarge,color=colors.labelPrimary)
            if(present && !ballMode){
                Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    Text(energy,modifier=Modifier.weight(1f),style=type.bodyMedium,color=colors.labelSecondary)
                    Button(onClick={more=!more}){Text(if(more)"常用动作" else "更多动作")}
                }
            }
            if(handEnabled && handAccess && (!more || !present)){
                Text(handDetail,style=type.bodyMedium,color=colors.labelPrimary)
                Text(handStatus,style=type.bodyMedium,color=colors.labelSecondary)
            }
            if(ballMode && handAccess)Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                Button(onClick={assistPickup=true}){Text("辅助拿球 · 张手后捏合")}
                if(canCollect)Button(onClick={collectBall=true}){Text("捡回这颗球")}
            }
            if(throwDetail.isNotEmpty() && ballMode)Text(throwDetail,style=type.labelMedium,color=colors.labelSecondary)
            if(present){
                val actions=if(more)extraActions+listOf("等候" to Cue.WAIT,"自主" to Cue.EXPLORE)
                    else listOf("召回" to Cue.CALL,"摸摸" to Cue.PET,"扔球" to Cue.FETCH,
                    "快跑" to Cue.SPRINT,"闻闻" to Cue.SNIFF,"坐下 / 起身" to Cue.SIT,
                    "等候" to Cue.WAIT,"自主" to Cue.EXPLORE)
                for(group in actions.chunked(4))Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    for((name,cue) in group)Button(modifier=Modifier.weight(1f),
                        onClick={if(cue==Cue.FETCH)ballToggle() else {ballMode=false;commands.offer(cue)}}){
                        Text(if(cue==Cue.FETCH && ballMode)"结束扔球" else name)
                    }
                }
            }
            Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
                val active=handEnabled && handAccess
                Button(onClick={
                    ballMode=false
                    handEnabled=!active
                    if(!handAccess)request(handPermission,472)
                    Log.i(TAG,"hands=$handEnabled permission=$handAccess")
                }){Text(if(active)"关闭手势" else "开启手势")}
                if(paused)Button(onClick={rescan++}){Text("重新扫描")}
                else if(present)Button(onClick={ballMode=false;commands.offer(Cue.FETCH)}){Text("一键扔球")}
                Button(onClick={ballMode=false;commands.clear();reset++}){Text("重新放置")}
            }
            if(!handAccess || !handEnabled)Text("开启手势后可拍地、拍家具或摸头。",style=type.bodyMedium,color=colors.labelSecondary)
        }
    }
}
