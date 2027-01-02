package com.zeshan.securesnap

import android.content.*
import android.os.PowerManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay

@Composable internal fun resumedNow():Boolean{
    val life=LocalLifecycleOwner.current.lifecycle
    var live by remember(life){mutableStateOf(life.currentState.isAtLeast(Lifecycle.State.RESUMED))}
    DisposableEffect(life){
        val listener=LifecycleEventObserver{_,_->live=life.currentState.isAtLeast(Lifecycle.State.RESUMED)}
        life.addObserver(listener)
        onDispose{life.removeObserver(listener)}
    }
    return live
}

internal data class BatteryFlags(val saver:Boolean=false,val low:Boolean=false)
@Composable internal fun batteryFlags(live:Boolean):BatteryFlags{
    val c=LocalContext.current
    var value by remember{mutableStateOf(BatteryFlags())}
    DisposableEffect(live,c){
        fun read(){
            val level=c.getSystemService(android.os.BatteryManager::class.java)
                .getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
            value=BatteryFlags(c.getSystemService(PowerManager::class.java).isPowerSaveMode,level in 0..20)
        }
        val receiver=object:BroadcastReceiver(){
            override fun onReceive(context:Context,intent:Intent){read()}
        }
        if(live){
            read()
            ContextCompat.registerReceiver(c,receiver,IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED).apply{
                addAction(Intent.ACTION_BATTERY_CHANGED)
            },ContextCompat.RECEIVER_NOT_EXPORTED)
        }
        onDispose{if(live)c.unregisterReceiver(receiver)}
    }
    return value
}

@Composable internal fun RecordingProfiles(){
    val c=LocalContext.current
    val rate=remember(Recorder.profileChange){Recorder.fps(c)}
    val quality=VideoPreset.forRate(rate)
    Choice(listOf(Art.Bolt to "省电",Art.Video to "均衡",Art.Magic to "高清"),quality.ordinal){
        Recorder.setFps(c,VideoPreset.entries[it].fps)
    }
    Text(quality.description,Modifier.padding(top=9.dp),fontSize=13.sp,color=palette.onSurfaceVariant)
    Text("无声录屏最长 120 秒，暂停不计时。请允许通知。在支持的 ColorOS 机型上，打开「流体云显示实时活动」即可尝试显示录屏状态。",Modifier.padding(top=6.dp),fontSize=13.sp,color=palette.onSurfaceVariant)
    TextButton(onClick={
        runCatching{c.startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,c.packageName))}
            .onFailure{android.widget.Toast.makeText(c,"请在系统设置中打开 SnapPlus 的通知管理",android.widget.Toast.LENGTH_SHORT).show()}
    }){Text("录屏通知与流体云设置")}
    if(Recorder.state!=Recorder.State.Idle)Text("下次录屏时生效",fontSize=12.sp,color=palette.primary)
}

private fun duration(ms:Long):String{
    val n=ms/1000
    return when{
        n>=3600 -> (n/3600).toString()+" 时 "+(n%3600/60)+" 分"
        n>=60 -> (n/60).toString()+" 分 "+(n%60)+" 秒"
        else -> n.toString()+" 秒"
    }
}
@Composable private fun RowScope.Metric(name:String,value:String,main:Boolean){
    Column(Modifier.weight(1f).clip(RoundedCornerShape(23.dp))
        .background(if(main)palette.primaryContainer else palette.surfaceVariant).padding(15.dp)){
        Text(name,color=palette.onSurfaceVariant,fontSize=13.sp)
        Spacer(Modifier.height(6.dp))
        Text(value,fontSize=19.sp,fontWeight=FontWeight.Bold,color=if(main)palette.onPrimaryContainer else palette.onSurface)
    }
}

@Composable internal fun EnergyPage(p:Policy,flags:BatteryFlags,live:Boolean,change:(Policy)->Unit,close:()->Unit){
    val c=LocalContext.current
    val state=LogcatWatcher.state
    val label=when(state){
        LogcatWatcher.State.Sleeping -> "休眠中"
        LogcatWatcher.State.Off -> "未开启"
        LogcatWatcher.State.Waiting -> "等待连接"
        LogcatWatcher.State.Active -> if(LogcatWatcher.keysOnly)"仅按键" else "监听中"
    }
    var stats by remember{mutableStateOf(PowerStats.read(c))}
    LaunchedEffect(live,state,PlusPrefs.version){
        if(live)while(true){stats=PowerStats.read(c);delay(5000)}
    }
    BackHandler{close()}
    Box(Modifier.fillMaxSize().background(palette.background).systemBarsPadding().displayCutoutPadding(),contentAlignment=Alignment.TopCenter){
        Column(Modifier.widthIn(max=600.dp).fillMaxSize()){
            Row(Modifier.height(68.dp).padding(horizontal=14.dp),verticalAlignment=Alignment.CenterVertically){
                Box(Modifier.size(46.dp).clip(CircleShape).background(palette.surface).press("返回",action=close),
                    contentAlignment=Alignment.Center){Box(Modifier.rotate(180f)){Glyph(Art.Chevron,24)}}
                Text("运行与功耗",Modifier.padding(start=14.dp),fontSize=24.sp,fontWeight=FontWeight.Bold,color=palette.onSurface)
            }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=16.dp)
                .padding(top=6.dp,bottom=32.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                Panel(pad=17){
                    LineTitle(Art.Chart,"今日运行"){Spacer(Modifier.weight(1f));Badge(label,state==LogcatWatcher.State.Active)}
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement=Arrangement.spacedBy(9.dp)){
                        Metric("监听时长",duration(stats.active),true)
                        Metric("休眠时长",duration(stats.asleep),false)
                    }
                    Spacer(Modifier.height(9.dp))
                    Row(horizontalArrangement=Arrangement.spacedBy(9.dp)){
                        Metric("自动补截",stats.shots.toString()+" 次",false)
                        Metric("异常重试",stats.retries.toString()+" 次",false)
                    }
                    Text("仅统计今天的服务运行时间，手动关闭不计入休眠。",Modifier.padding(top=12.dp),
                        fontSize=12.sp,lineHeight=17.sp,color=palette.onSurfaceVariant)
                }
                Panel(pad=17){
                    LineTitle(Art.Bolt,"功耗策略")
                    Spacer(Modifier.height(14.dp))
                    Choice(listOf(Art.Bolt to "极致省电",Art.Pulse to "智能均衡",Art.Scan to "完整监听"),p.mode.ordinal){
                        change(p.copy(mode=PowerMode.entries[it]))
                    }
                    val note=when{
                        p.mode==PowerMode.ECONOMY || (p.followSaver && flags.saver) ->
                            "仅监听电源键＋音量下，锁屏后休眠。三指手势及控制中心补截不可用。"
                        p.mode==PowerMode.FULL -> "锁屏时继续运行监听进程，锁屏期间不截图。"
                        else -> "亮屏解锁后支持手势和组合键。锁屏或息屏时暂停两路监听。"
                    }
                    Text(note,Modifier.padding(top=12.dp,bottom=8.dp),fontSize=13.sp,lineHeight=20.sp,color=palette.onSurfaceVariant)
                    if(p.mode!=PowerMode.ECONOMY){
                        Entry(Art.Phone,"息屏自动休眠","关闭时切换至完整监听",p.mode==PowerMode.SMART){
                            change(p.copy(mode=if(p.mode==PowerMode.FULL)PowerMode.SMART else PowerMode.FULL))
                        }
                    }
                    Entry(Art.Bolt,"跟随系统省电模式",if(p.followSaver && flags.saver)"已临时切换为极致省电" else "系统省电时临时只监听组合键",p.followSaver){
                        change(p.copy(followSaver=!p.followSaver))
                    }
                }
                Panel(pad=17){
                    Entry(Art.Magic,"低电量减少动效","电量 ≤ 20% 或省电时暂停循环动画",p.reduceMotion){
                        change(p.copy(reduceMotion=!p.reduceMotion))
                    }
                    Entry(Art.Photo,"后台释放图库缓存","离开应用时释放缩略图缓存",p.dropCache){
                        change(p.copy(dropCache=!p.dropCache))
                    }
                }
                Panel(pad=17){
                    Entry(Art.Shield,"后台运行","查看系统的后台运行和电池设置"){
                        runCatching{c.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            android.net.Uri.parse("package:"+c.packageName)))}
                    }
                    Text("若清理任务后监听中断，展开控制中心显示 SnapPlus 磁贴可尝试恢复。仍未连接时点按一次智能监听。部分系统需在最近任务里锁定应用。",fontSize=13.sp,lineHeight=20.sp,color=palette.onSurfaceVariant)
                }
                if(Recorder.supported())Panel(pad=17){
                    LineTitle(Art.Video,"录屏画质")
                    Spacer(Modifier.height(12.dp))
                    RecordingProfiles()
                }
            }
        }
    }
}
