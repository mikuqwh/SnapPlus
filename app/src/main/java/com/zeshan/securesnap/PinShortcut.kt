package com.zeshan.securesnap

import android.app.*
import android.appwidget.*
import android.content.*
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.service.quicksettings.TileService
import android.widget.RemoteViews
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable internal fun PinMenu(close:()->Unit,region:()->Unit,pick:(Boolean)->Unit){
    AlertDialog(onDismissRequest=close,title={Text("自定义贴图",fontWeight=FontWeight.Bold)},text={
        Column(Modifier.verticalScroll(rememberScrollState())){
            Entry(Art.Crop,"截取区域贴图","返回上一屏，框选后贴到屏幕",click=region)
            HorizontalDivider(Modifier.padding(vertical=6.dp),color=palette.surfaceVariant)
            Entry(Art.Photo,"从相册贴图","直接贴出完整图片"){pick(false)}
            Entry(Art.Scan,"框选相册图片","只贴局部，不改原图"){pick(true)}
        }
    },confirmButton={TextButton(onClick=close){Text("取消")}})
}

internal fun launchPin(c:Context)=Intent(c,PinShortcutActivity::class.java)
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
private fun pinIntent(c:Context)=PendingIntent.getActivity(c,403,launchPin(c),PendingIntent.FLAG_IMMUTABLE)

class PinWidget:AppWidgetProvider(){
    override fun onUpdate(context:Context,manager:AppWidgetManager,ids:IntArray){
        val valid=manager.getAppWidgetIds(ComponentName(context,PinWidget::class.java))
        if(valid.isEmpty())return
        val views=RemoteViews(context.packageName,R.layout.widget_pin)
        views.setOnClickPendingIntent(R.id.pin_widget,pinIntent(context))
        manager.updateAppWidget(valid,views)
    }
}

internal fun Context.requestPinWidget(){
    val manager=AppWidgetManager.getInstance(this)
    val ok=runCatching{
        manager.isRequestPinAppWidgetSupported && manager.requestPinAppWidget(ComponentName(this,PinWidget::class.java),null,null)
    }.getOrDefault(false)
    if(!ok)Toast.makeText(this,"长按桌面，在小组件中找到 SnapPlus 的自定义贴图",Toast.LENGTH_LONG).show()
}

class PinTileService:TileService(){
    override fun onStartListening(){
        LogcatWatcher.panelVisible(this)
        qsTile?.apply{
            state=android.service.quicksettings.Tile.STATE_INACTIVE
            label="自定义贴图"
            contentDescription="SnapPlus 自定义贴图"
            subtitle="相册或框选"
            updateTile()
        }
    }
    override fun onClick(){
        if(isLocked)unlockAndRun{if(!isLocked)open()} else open()
    }
    private fun open(){
        if(Build.VERSION.SDK_INT>=34)startActivityAndCollapse(pinIntent(this))
        else{
            // Only Android 12 and 13 reach this branch. The PendingIntent overload requires API 34.
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(launchPin(this))
        }
    }
}

/** No data from the launching intent is consumed. The user explicitly chooses a source. */
class PinShortcutActivity:ComponentActivity(){
    private var part=false
    private val photos=registerForActivityResult(PickVisualMedia()){uri->
        if(uri!=null){
            if(part)RegionPin.start(applicationContext,uri) else PicturePin.pin(applicationContext,uri)
            finish()
        }
    }
    override fun onSaveInstanceState(out:Bundle){
        out.putBoolean("part",part)
        super.onSaveInstanceState(out)
    }
    private fun ready():Boolean{
        if(Settings.canDrawOverlays(this))return true
        Toast.makeText(this,"请先允许 SnapPlus 显示悬浮窗",Toast.LENGTH_LONG).show()
        runCatching{startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+packageName)))}
        return false
    }
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        part=state?.getBoolean("part")?:false
        setContent{
            SecureSnapTheme(ThemePrefs.get(this)){
                PinMenu({finish()},{
                    if(ready() && RegionPin.start(applicationContext))finish()
                }){crop->
                    if(ready()){
                        part=crop
                        runCatching{photos.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))}.onFailure{
                            Toast.makeText(this,"无法打开系统相册",Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }
    }
}
