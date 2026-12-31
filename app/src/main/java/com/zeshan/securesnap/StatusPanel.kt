package com.zeshan.securesnap

import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.*

@Composable
internal fun StatusPanel(on:Boolean,wanted:Boolean,ready:Boolean,status:SnapClient.Status,access:String,dest:String,
    watch:()->Unit,authorize:()->Unit,animate:Boolean){
    var visible by remember{mutableStateOf(false)}
    val running=on && animate && visible
    val angle=if(running){
        rememberInfiniteTransition(label="监听中").animateFloat(
            initialValue=0f,targetValue=360f,
            animationSpec=infiniteRepeatable(tween(13500,easing=LinearEasing)),label="花瓣旋转")
    } else remember { mutableFloatStateOf(0f) }
    val k by animateFloatAsState(if(on)1f else 0f,spring(.77f,180f),label="petals")
    val cloud by animateColorAsState(if(on)palette.primaryContainer.copy(alpha=.72f) else palette.surfaceVariant,tween(400),label="surface")
    val label=when {
        on && LogcatWatcher.keysOnly -> "仅按键"
        on -> "监听中"
        wanted && LogcatWatcher.state==LogcatWatcher.State.Sleeping -> "休眠中"
        !ready -> if(status==SnapClient.Status.NeedsPermission)"待授权" else "未连接"
        wanted -> "启动中"
        else -> "未开启"
    }
    val hint=when{
        on -> "暂停监听"
        wanted -> "关闭监听"
        ready -> "开启监听"
        else -> "连接 $access"
    }
    val blue=palette.primary
    val f=palette.onPrimary
    val p=PlusPrefs.prefs(LocalContext.current)
    val last=remember(PlusPrefs.version){p.getLong("last",0)}
    Panel(pad=0){
        Box(Modifier.fillMaxWidth()){
            Petal(1f,cloud,Modifier.matchParentSize().graphicsLayer{
                scaleX=1.88f;scaleY=1.84f;translationX=size.width*.51f;translationY=-size.height*.45f;rotationZ=k*19f
            })
            Column(Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=17.dp)){
                LineTitle(Art.Pulse,"智能监听"){ if(running){
                    Box(Modifier.size(7.dp).graphicsLayer{
                        val wave=sin(Math.toRadians(angle.value*5.0)).toFloat()
                        alpha=.74f+.24f*wave;scaleX=1f+wave*.14f;scaleY=scaleX
                    }.background(LocalSuccessColor.current,CircleShape))
                }
                Badge(label,on) }
                Spacer(Modifier.height(7.dp))
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).press("管理授权",.97f,authorize)){
                        Text(access,fontWeight=FontWeight.Bold,fontSize=23.sp,color=palette.onSurface,maxLines=1)
                        Spacer(Modifier.height(7.dp))
                        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                            Badge("系统优先")
                            Badge(if(ready)"已授权" else "去连接",ready)
                        }
                    }
                    Box(Modifier.size(88.dp).onGloballyPositioned{visible=it.boundsInWindow().height>1}.semantics{contentDescription=hint}.press(hint,.88f,watch),contentAlignment=Alignment.Center){
                        Box(Modifier.size(74.dp).shadow(14.dp,CircleShape,spotColor=blue,ambientColor=blue).background(blue,CircleShape))
                        Petal(k,blue,Modifier.fillMaxSize().graphicsLayer{rotationZ=angle.value})
                        Crossfade(wanted,label="toggle"){Glyph(if(it)Art.Pause else Art.Play,32,f)}
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth()){
                    Column(Modifier.weight(1f)){
                        Text("最近截图",fontSize=13.sp,color=palette.onSurfaceVariant)
                        Text(if(last==0L)"—" else SimpleDateFormat("MM/dd HH:mm",Locale.CHINA).format(Date(last)),fontWeight=FontWeight.Bold,fontSize=15.sp,color=palette.onSurface)
                    }
                    Column(Modifier.weight(1f)){
                        Text("保存位置",fontSize=13.sp,color=palette.onSurfaceVariant)
                        Text(dest,fontWeight=FontWeight.Bold,fontSize=15.sp,color=palette.onSurface)
                    }
                }
            }
        }
    }
}
@Composable internal fun Numbers(){
    val p=PlusPrefs.prefs(LocalContext.current)
    Panel(pad=16) {
        LineTitle(Art.Chart,"截图统计")
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){
            listOf("auto","manual").forEachIndexed { i,key ->
                val n=remember(PlusPrefs.version){p.getInt(key,0)}
                val pop=remember{Animatable(0f)}
                var previous by remember{mutableIntStateOf(n)}
                LaunchedEffect(n){
                    if(n!=previous){
                        previous=n
                        pop.animateTo(1f,tween(130))
                        pop.animateTo(0f,spring(.64f,240f))
                    }
                }
                Column(Modifier.weight(1f).clip(RoundedCornerShape(24.dp)).background(palette.surfaceVariant).padding(horizontal=16.dp,vertical=11.dp)){
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        Box(Modifier.graphicsLayer{scaleX=1f+.23f*pop.value;scaleY=scaleX;rotationZ=pop.value*20f}){
                            Glyph(if(i==0)Art.Magic else Art.Scan,17,if(i==0)palette.primary else palette.onSurfaceVariant)
                        }
                        Text(if(i==0)"自动补截" else "手动截图",fontWeight=FontWeight.Medium,fontSize=13.sp,color=palette.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(7.dp))
                    Row(verticalAlignment=Alignment.CenterVertically){
                        AnimatedContent(n,transitionSpec={ (slideInVertically{it}+fadeIn()) togetherWith (slideOutVertically{-it}+fadeOut()) },label="count"){
                            Text(it.toString(),fontSize=29.sp,fontWeight=FontWeight.Bold,color=palette.onSurface)
                        }
                        Text(" 张",fontSize=14.sp,color=palette.onSurfaceVariant)
                    }
                }
            }
        }
    }
}














