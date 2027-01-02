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
    PinMenuSettings()
    Entry(Art.Tune,"截图预览菜单",buttons.joinToString("  ·  "){it.title}){dialog=true}
    if(dialog) {
        var draft by remember{mutableStateOf(buttons)}
        var slot by remember{mutableIntStateOf(0)}
        AlertDialog(onDismissRequest={dialog=false},title={Text("截图预览菜单")},text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
                Text("设置临时预览的前三项。先选位置，再选功能。选择已有功能会交换位置。",fontSize=14.sp)
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    draft.forEachIndexed { i, action ->
                        val selected=i==slot
                        val shape=RoundedCornerShape(18.dp)
                        Column(Modifier.weight(1f).clip(shape).background(palette.surface)
                            .border(if(selected)2.dp else 1.dp,if(selected)palette.primary else palette.outlineVariant,shape)
                            .clickable{slot=i}.padding(vertical=10.dp),horizontalAlignment=Alignment.CenterHorizontally){
                            Text(listOf("第一项","第二项","第三项")[i],color=palette.onSurfaceVariant,fontSize=12.sp)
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

internal fun pinItems(c:Context)=PinAction.parse(PlusPrefs.prefs(c).getString("pin_menu",null))

@Composable private fun PinMenuSettings(){
    val c=LocalContext.current
    var selected by remember{mutableStateOf(pinItems(c))}
    var open by remember{mutableStateOf(false)}
    Entry(Art.Tune,"贴图菜单","首层 ${selected.size} 项 · 调整顺序与数量"){open=true}
    if(!open)return
    var draft by remember{mutableStateOf(selected)}
    val scroll=rememberScrollState()
    AlertDialog(onDismissRequest={open=false},title={Text("贴图菜单")},text={
        Column{
            Text("首层 ${draft.size} 项，至少保留一项。其余功能可在「更多操作」中找到。长截屏只用于本应用截图。",fontSize=13.sp,color=palette.onSurfaceVariant)
            Column(Modifier.weight(1f,fill=false).verticalScroll(scroll)){
                draft.forEachIndexed{i,item->
                    key(item){
                        fun move(d:Int){
                            draft=draft.toMutableList().apply{removeAt(i);add(i+d,item)}
                        }
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                            Text(item.title,Modifier.weight(1f),fontSize=14.sp)
                            TextButton(enabled=i>0,onClick={move(-1)},modifier=Modifier.width(46.dp),contentPadding=PaddingValues(0.dp)){Text("上移",fontSize=13.sp)}
                            TextButton(enabled=i<draft.lastIndex,onClick={move(1)},modifier=Modifier.width(46.dp),contentPadding=PaddingValues(0.dp)){Text("下移",fontSize=13.sp)}
                            TextButton(enabled=draft.size>1,onClick={draft=draft-item},modifier=Modifier.width(46.dp),contentPadding=PaddingValues(0.dp)){Text("移除",fontSize=13.sp,color=if(draft.size>1)palette.error else palette.onSurfaceVariant)}
                        }
                    }
                }
                HorizontalDivider()
                if(draft.size<PinAction.entries.size)Text("可添加",Modifier.padding(top=10.dp),color=palette.primary,fontSize=14.sp)
                PinAction.entries.filterNot{it in draft}.forEach{item->
                    Row(Modifier.fillMaxWidth().clickable{draft=draft+item}.heightIn(min=46.dp),verticalAlignment=Alignment.CenterVertically){
                        Text(item.title,Modifier.weight(1f),fontSize=14.sp)
                        Text("＋ 添加",color=palette.primary,fontSize=14.sp)
                    }
                }
            }
        }
    },dismissButton={
        TextButton(onClick={draft=PinAction.defaults}){Text("恢复默认")}
        TextButton(onClick={open=false}){Text("取消")}
    },confirmButton={Button(onClick={
        selected=draft
        PlusPrefs.prefs(c).edit().putString("pin_menu",draft.joinToString(","){it.name}).apply()
        PicturePin.updateActions()
        open=false
    }){Text("保存")}})
}
