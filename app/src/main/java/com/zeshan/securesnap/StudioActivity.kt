package com.zeshan.securesnap

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.*

/** Temporary screenshot actions. Never accepts intents from another application. */
class StudioActivity:ComponentActivity(){
    companion object {
        internal fun open(c:Context,uri:Uri,action:QuickAction){
            c.startActivity(Intent(c,StudioActivity::class.java).setData(uri).putExtra("action",action.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK))
        }
    }
    override fun onCreate(b:Bundle?){
        super.onCreate(b)
        val source=intent.data ?: return finish()
        val action=QuickAction.entries.find{it.name==intent.getStringExtra("action")}?:QuickAction.MORE
        enableEdgeToEdge()
        AppPrivacy.applyWindowFlags(window,AppPrivacy.allowsOwnScreenshots(this))
        setContent { SecureSnapTheme(ThemePrefs.get(this)){ Studio(source,action) } }
    }
    private fun tip(s:String)=Toast.makeText(this,s,Toast.LENGTH_SHORT).show()
    @Composable private fun Studio(uri:Uri,action:QuickAction){
        val c=this
        val scope=rememberCoroutineScope()
        var image by remember{mutableStateOf<Bitmap?>(null)}
        var error by remember{mutableStateOf(false)}
        var edit by remember{mutableStateOf(action==QuickAction.EDIT)}
        var save by remember{mutableStateOf(action==QuickAction.SAVE)}
        var busy by remember{mutableStateOf(false)}
        var dirty by remember{mutableStateOf(false)}
        var discard by remember{mutableStateOf(false)}
        var view by remember{mutableStateOf<EditSurface?>(null)}
        var customTask by remember{mutableStateOf<(() -> Bitmap)?>(null)}
        val isPrivate=uri.authority==packageName+".files"
        LaunchedEffect(uri){
            image=withContext(Dispatchers.IO){runCatching{Pictures.open(c,uri,19500000)}.getOrNull()}
            error=image==null
        }
        fun back(){
            if(busy)return
            if(edit && dirty)discard=true else if(edit){edit=false;view=null}else finish()
        }
        BackHandler{back()}
        fun commit(target:CaptureStore.Mode?,file:Uri?,render:(()->Bitmap)?){
            if(busy)return
            busy=true;save=false
            scope.launch {
                val result=withContext(Dispatchers.IO+NonCancellable){
                    runCatching{
                        val output=render?.invoke()
                        try {
                            if(file!=null){
                                contentResolver.openOutputStream(file,"wt")?.use{stream->
                                    if(output!=null)Pictures.write(output,stream)
                                    else if(contentResolver.getType(uri)=="image/png") {
                                        contentResolver.openInputStream(uri)!!.use{check(it.copyTo(stream)>0)}
                                    }else Pictures.write(checkNotNull(image),stream)
                                }?:error("无法打开位置")
                                file
                            }else if(output!=null)Pictures.save(c,output,checkNotNull(target))
                            else if(contentResolver.getType(uri)=="image/png")CaptureStore.saveAt(c,checkNotNull(target)){out->
                                contentResolver.openInputStream(uri)!!.use{it.copyTo(out)}
                            }.uri else Pictures.save(c,checkNotNull(image),checkNotNull(target))
                        }finally{output?.recycle()}
                    }
                }
                busy=false
                result.onSuccess{out->
                    tip(if(file!=null)"已另存到所选位置" else if(target==CaptureStore.Mode.App)"已存入应用私有图库" else "已保存到系统相册")
                    if(file==null && edit)PicturePin.auto(c,out)
                    finish()
                }.onFailure{tip("保存失败，原图已保留")}
            }
        }
        val choose=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")){out->
            if(out!=null && out!=uri)commit(null,out,customTask)
            customTask=null
        }
        if(discard)AlertDialog(onDismissRequest={discard=false},title={Text("放弃编辑？")},text={Text("原图不会改变。")},
            confirmButton={TextButton(onClick={dirty=false;discard=false;edit=false;view=null}){Text("放弃")}},
            dismissButton={TextButton(onClick={discard=false}){Text("继续编辑")}})
        if(save && image!=null)AlertDialog(onDismissRequest={save=false},title={Text(if(edit)"保存编辑副本" else "另存图片")},text={
            Column{
                Text("仅本次生效，保留原图。",fontSize=14.sp,color=palette.onSurfaceVariant)
                Entry(Art.Photo,"系统相册","Pictures / Screenshots"){commit(CaptureStore.Mode.Gallery,null,if(edit)view?.renderTask() else null)}
                Entry(Art.Shield,"应用私有","仅在 SnapPlus 中显示"){commit(CaptureStore.Mode.App,null,if(edit)view?.renderTask() else null)}
                Entry(Art.Folder,"选择位置","指定文件夹和文件名"){
                    save=false;customTask=if(edit)view?.renderTask() else null
                    runCatching { choose.launch("SnapPlus_${System.currentTimeMillis()}.png") }.onFailure{tip("无法打开文件选择器")}
                }
            }
        },confirmButton={TextButton(onClick={save=false}){Text("取消")}})
        Box(Modifier.fillMaxSize().background(palette.background).systemBarsPadding().displayCutoutPadding().imePadding()){
            Column(Modifier.fillMaxSize()){
                Row(Modifier.fillMaxWidth().height(62.dp).padding(horizontal=10.dp),verticalAlignment=Alignment.CenterVertically){
                    IconButton(onClick=::back){Box(Modifier.rotate(180f)){Glyph(Art.Chevron,25)}}
                    Text(if(edit)"编辑截图" else "截图操作",Modifier.weight(1f),fontSize=21.sp,fontWeight=FontWeight.Bold,color=palette.onSurface)
                    if(edit) Button(enabled=dirty&&!busy,onClick={save=true}){Text("保存")}
                    else TextButton(onClick={finish()}){Text("完成")}
                }
                val b=image
                if(b==null){
                    Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){
                        if(error)Text("图片已移除或无法打开",color=palette.onSurface) else CircularProgressIndicator()
                    }
                }else if(edit){
                    Editor(b,{view=it},{dirty=it})
                }else{
                    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal=16.dp)){
                        val wide=maxWidth>maxHeight
                        val menuHeight=maxHeight*.56f
                        val preview:@Composable (Modifier)->Unit={mod->
                            Column(mod,horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)){
                                Image(b.asImageBitmap(),"截图预览",Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(24.dp))
                                    .background(palette.surfaceVariant).clickable{edit=true}.padding(8.dp))
                                Text("${b.width} × ${b.height}  ·  "+when{isPrivate->"应用私有";uri.authority=="media"->"系统相册";else->"所选图片"},
                                    color=palette.onSurfaceVariant,fontSize=13.sp)
                            }
                        }
                        val menu:@Composable (Modifier)->Unit={mod->
                            Column(mod.verticalScroll(rememberScrollState()).padding(vertical=10.dp)){
                                Panel(pad=13){
                                    Entry(Art.Tune,"编辑","裁剪、标注或遮挡"){edit=true}
                                    Entry(Art.Bolt,"分享","发送当前图片"){runCatching{sharePicture(c,uri)}.onFailure{tip("无法分享")}}
                                    Entry(Art.Folder,"保存位置","另存到相册、应用私有或文件夹"){save=true}
                                    Entry(Art.Crop,"截取区域贴图","只贴选中部分，保留原图"){if(RegionPin.start(c,uri))finish()}
                                    Entry(Art.Photo,"贴图","悬浮在其他应用上方"){PicturePin.pin(c,uri);finish()}
                                }
                            }
                        }
                        if(wide) Row(Modifier.fillMaxSize(),horizontalArrangement=Arrangement.spacedBy(14.dp)){
                            preview(Modifier.weight(1f).fillMaxHeight());menu(Modifier.weight(1f))
                        }else Column(Modifier.fillMaxSize()){
                            preview(Modifier.weight(1f));menu(Modifier.heightIn(max=menuHeight))
                        }
                    }
                }
            }
            if(busy)Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha=.36f)).clickable{},contentAlignment=Alignment.Center){CircularProgressIndicator()}
        }
    }

    @Composable private fun ColumnScope.Editor(b:Bitmap,connect:(EditSurface)->Unit,modified:(Boolean)->Unit){
        var undo by remember{mutableStateOf(false)}
        var redo by remember{mutableStateOf(false)}
        var tool by remember{mutableStateOf(Tool.PEN)}
        var color by remember{mutableIntStateOf(0xfff33551.toInt())}
        var wide by remember{mutableStateOf(false)}
        var prompt by remember{mutableStateOf<((String)->Unit)?>(null)}
        val surface=remember(b){EditSurface(this@StudioActivity,b)}
        DisposableEffect(surface){
            connect(surface)
            surface.changed={u,r->undo=u;redo=r;modified(u)}
            surface.requestText={prompt=it}
            onDispose{surface.requestText={};surface.changed={_,_->}}
        }
        if(prompt!=null){
            var label by remember{mutableStateOf("")}
            AlertDialog(onDismissRequest={prompt=null},title={Text("添加文字")},
                text={OutlinedTextField(value=label,onValueChange={label=it.take(100)},singleLine=true)},
                confirmButton={TextButton(onClick={prompt?.invoke(label);prompt=null}){Text("添加")}},
                dismissButton={TextButton(onClick={prompt=null}){Text("取消")}})
        }
        AndroidView(factory={surface},modifier=Modifier.weight(1f).fillMaxWidth().padding(horizontal=8.dp)
            .clip(RoundedCornerShape(16.dp)).background(Color(0xff20232c)),update={it.tool=tool;it.ink=color;it.brush=if(wide)1.85f else 1f})
        val hint=when(tool){
            Tool.CROP->"拖出保留区域，松手裁剪"
            Tool.MOVE->"双指缩放，单指移动"
            Tool.TEXT->"点按图片放置文字"
            Tool.PIXEL->"拖出打码区域，敏感信息建议用遮挡"
            Tool.COVER->"拖动添加不透明色块"
            else->"单指绘制，双指缩放"
        }
        Row(Modifier.fillMaxWidth().padding(horizontal=14.dp),verticalAlignment=Alignment.CenterVertically){
            Text(hint,Modifier.weight(1f),fontSize=12.sp,color=palette.onSurfaceVariant,lineHeight=16.sp)
            TextButton(enabled=undo,onClick={surface.undo()}){Text("撤销")}
            TextButton(enabled=redo,onClick={surface.forward()}){Text("重做")}
        }
        if(tool !in listOf(Tool.CROP,Tool.MOVE)){
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=15.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                if(tool!=Tool.PIXEL)listOf(0xfff33551,0xffffa800,0xff15b479,0xff087df6,0xff16181c,0xffffffff).forEach{v->
                    Box(Modifier.size(34.dp).clip(CircleShape).border(if(color==v.toInt())2.dp else 1.dp,if(color==v.toInt())palette.primary else palette.outlineVariant,CircleShape)
                        .clickable{color=v.toInt()}.padding(4.dp).background(Color(v),CircleShape))
                }
                TextButton(onClick={wide=!wide}){Text(if(wide)"粗" else "细")}
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(12.dp),horizontalArrangement=Arrangement.spacedBy(7.dp)){
            Tool.entries.forEach{t->
                val selected=tool==t
                val bg by animateColorAsState(if(selected)palette.primary else palette.surface,label="编辑工具")
                Text(t.title,Modifier.clip(CircleShape).background(bg).clickable{tool=t}.padding(horizontal=16.dp,vertical=13.dp),
                    color=if(selected)palette.onPrimary else palette.onSurface,fontSize=14.sp,fontWeight=FontWeight.SemiBold)
            }
        }
    }
}
