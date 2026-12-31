package com.zeshan.securesnap

import android.content.Context
import android.content.Intent
import android.content.ClipData
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

internal enum class QuickAction(val title:String,val art:Art) {
    PIN("贴图",Art.Photo), LONG("长截屏",Art.Phone), MORE("更多",Art.Dash),
    EDIT("编辑",Art.Tune), SHARE("分享",Art.Bolt), SAVE("另存",Art.Folder), ZOOM("缩放",Art.Scan),
    REGION("区域贴图",Art.Crop);
    companion object {
        val defaults = listOf(PIN,LONG,MORE)
        fun get(c:Context):List<QuickAction> {
            val raw=PlusPrefs.prefs(c).getString("picture_actions",null) ?: return defaults
            return raw.split(',').mapNotNull { name -> entries.find{it.name==name} }
                .takeIf{it.size==3 && it.distinct().size==3} ?: defaults
        }
        fun put(c:Context,actions:List<QuickAction>){
            PlusPrefs.prefs(c).edit().putString("picture_actions",actions.joinToString(","){it.name}).apply()
            PicturePin.updateActions()
        }
    }
}

internal fun sharePicture(c:Context,uri:Uri) {
    val share=Intent(Intent.ACTION_SEND).setType(c.contentResolver.getType(uri)?:"image/*")
        .putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        .apply{clipData=ClipData.newRawUri(null,uri)}
    c.startActivity(Intent.createChooser(share,"分享图片").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

@Composable internal fun ToolbarSettings(){
    val c=LocalContext.current
    var buttons by remember{mutableStateOf(QuickAction.get(c))}
    var dialog by remember {mutableStateOf(false)}
    Entry(Art.Tune,"小窗按钮",buttons.joinToString("  ·  "){it.title}){dialog=true}
    if(dialog) {
        var draft by remember{mutableStateOf(buttons)}
        var slot by remember{mutableIntStateOf(0)}
        AlertDialog(onDismissRequest={dialog=false},title={Text("小窗按钮")},text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
                Text("先选位置，再选功能。选择已有功能会交换位置。",fontSize=14.sp)
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    draft.forEachIndexed { i, action ->
                        val selected=i==slot
                        val shape=RoundedCornerShape(18.dp)
                        Column(Modifier.weight(1f).clip(shape).background(palette.surface)
                            .border(if(selected)2.dp else 1.dp,if(selected)palette.primary else palette.outlineVariant,shape)
                            .clickable{slot=i}.padding(vertical=10.dp),horizontalAlignment=Alignment.CenterHorizontally){
                            Text(listOf("左","中","右")[i],color=palette.onSurfaceVariant,fontSize=12.sp)
                            Text(action.title,fontWeight=FontWeight.SemiBold,color=palette.onSurface,fontSize=15.sp)
                        }
                    }
                }
                QuickAction.entries.forEach{a->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable{
                        val next=draft.toMutableList()
                        val old=next.indexOf(a)
                        if(old>=0)next[old]=next[slot]
                        next[slot]=a;draft=next
                    }.heightIn(min=42.dp),verticalAlignment=Alignment.CenterVertically){
                        Glyph(a.art,20);Spacer(Modifier.width(12.dp))
                        Text(if(a==QuickAction.REGION)"截取区域贴图" else a.title,Modifier.weight(1f))
                        if(draft[slot]==a) Glyph(Art.Check,20,palette.primary)
                    }
                }
                TextButton(onClick={draft=QuickAction.defaults;slot=0}){Text("恢复默认")}
            }
        },dismissButton={TextButton(onClick={dialog=false}){Text("取消")}},
        confirmButton={Button(onClick={buttons=draft;QuickAction.put(c,draft);dialog=false}){Text("保存")}})
    }
}
