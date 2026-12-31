package com.zeshan.securesnap

import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** This exported preferences screen can never execute a capture via an intent. */
class TileModeActivity:ComponentActivity(){
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        val component=runCatching { @Suppress("DEPRECATION")
            intent.getParcelableExtra<ComponentName>(Intent.EXTRA_COMPONENT_NAME)
        }.getOrNull()
        if(component?.className==PinTileService::class.java.name){
            startActivity(Intent(this,PinShortcutActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            finish()
            return
        }
        if(component?.className==WatcherTileService::class.java.name){
            startActivity(Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            finish()
            return
        }
        setContent {
            SecureSnapTheme(ThemePrefs.get(this)){
                ModeSheet(CaptureMode.get(this),{finish()}){it.save(this);finish()}
            }
        }
    }
}

@Composable internal fun ModeButton(current:CaptureMode,open:()->Unit){
    Row(Modifier.clip(CircleShape).background(palette.primaryContainer)
        .semantics{contentDescription="默认操作，"+current.title}
        .press("选择默认操作",.94f,open).heightIn(min=48.dp).padding(horizontal=14.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
        AnimatedContent(current,label="mode"){Text(it.title,fontSize=14.sp,
            fontWeight=FontWeight.Bold,color=palette.onPrimaryContainer)}
        Glyph(Art.Arrows,16,palette.onPrimaryContainer)
    }
}

@Composable internal fun ModeSheet(current:CaptureMode,close:()->Unit,pick:(CaptureMode)->Unit){
    val c=LocalContext.current
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Box(Modifier.systemBarsPadding().padding(22.dp).widthIn(max=400.dp)){
            Panel(Modifier.verticalScroll(rememberScrollState()),20){
                Text("默认操作",fontWeight=FontWeight.Bold,fontSize=23.sp,color=palette.onSurface)
                Spacer(Modifier.height(5.dp))
                Text("点按 SnapPlus 磁贴执行，长按切换",fontSize=13.sp,color=palette.onSurfaceVariant)
                Spacer(Modifier.height(18.dp))
                CaptureMode.entries.forEach { item->
                    val checked=current==item
                    val enabled=item!=CaptureMode.VIDEO || Recorder.supported()
                    val hint=when{
                        !enabled -> "需要 Android 14 或更高版本"
                        item==CaptureMode.LONG && !android.provider.Settings.canDrawOverlays(c) -> "需要先允许显示悬浮窗"
                        else -> item.detail
                    }
                    Row(Modifier.fillMaxWidth().padding(vertical=3.dp).clip(RoundedCornerShape(23.dp))
                        .background(if(checked)palette.primaryContainer else palette.surfaceVariant)
                        .semantics{selected=checked}
                        .clickable(enabled=enabled,role=Role.RadioButton){pick(item)}
                        .heightIn(min=76.dp).padding(horizontal=14.dp,vertical=10.dp),
                        verticalAlignment=Alignment.CenterVertically){
                        Glyph(item.art,23,if(checked)palette.primary else palette.onSurfaceVariant)
                        Column(Modifier.weight(1f).padding(horizontal=12.dp)){
                            Text(item.title,color=palette.onSurface,fontSize=16.sp,fontWeight=FontWeight.Bold)
                            Text(hint,fontSize=12.sp,lineHeight=17.sp,color=palette.onSurfaceVariant)
                        }
                        RadioButton(checked,null,enabled=enabled)
                    }
                }
                Spacer(Modifier.height(13.dp))
                FilledTonalButton(onClick=close,modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){Text("关闭")}
            }
        }
    }
}
