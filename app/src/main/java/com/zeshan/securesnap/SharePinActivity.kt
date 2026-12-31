package com.zeshan.securesnap

import android.content.*
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import java.io.File

/** Grants from ACTION_SEND expire when the sending task closes. Cache only confirmed pins. */
internal object SharedPins {
    private fun dir(c:Context)=File(c.cacheDir,"shared-pins")
    fun cleanup(c:Context){
        val cutoff=System.currentTimeMillis()-86400000L
        dir(c).listFiles()?.filter{it.name.startsWith("pin-") && it.lastModified()<cutoff}?.forEach{it.delete()}
    }
    fun cache(c:Context,source:Uri):Uri{
        val image=Pictures.open(c,source,10000000L)
        return try{write(c,image)}finally{image.recycle()}
    }
    fun write(c:Context,image:Bitmap):Uri{
        cleanup(c)
        val file=File.createTempFile("pin-",".png",dir(c).apply{mkdirs()})
        try{
            file.outputStream().buffered().use { Pictures.write(image,it) }
            return FileProvider.getUriForFile(c,c.packageName+".files",file)
        }catch(t:Throwable){file.delete();throw t}
    }
}

class SharePinActivity:ComponentActivity(){
    private fun incoming():Uri?=runCatching {
        if(intent.action!=Intent.ACTION_SEND || intent.type?.startsWith("image/")!=true)return null
        @Suppress("DEPRECATION")
        val uri=intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) ?: intent.clipData?.takeIf{it.itemCount==1}?.getItemAt(0)?.uri ?: return null
        if(uri.scheme!="content" || uri.authority.isNullOrBlank() || uri.authority==packageName+".files")return null
        if(checkUriPermission(uri,Process.myPid(),Process.myUid(),Intent.FLAG_GRANT_READ_URI_PERMISSION)
            !=PackageManager.PERMISSION_GRANTED)return null
        uri
    }.getOrNull()

    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        val uri=incoming()
        if(uri==null){
            Toast.makeText(this,"未收到可读取的图片，请从首页点「贴图」选择",Toast.LENGTH_LONG).show()
            finish()
            return
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            SecureSnapTheme(ThemePrefs.get(this)){ Preview(uri) }
        }
    }

    @Composable private fun Preview(uri:Uri){
        var bitmap by remember{mutableStateOf<Bitmap?>(null)}
        var busy by remember{mutableStateOf(false)}
        var error by remember{mutableStateOf<String?>(null)}
        val scope=rememberCoroutineScope()
        LaunchedEffect(uri){
            bitmap=withContext(Dispatchers.IO){
                runCatching { Pictures.open(applicationContext,uri,900000L) }.getOrNull()
            }
            if(bitmap==null)error="无法打开图片，请从首页重新选图"
        }
        fun confirm(){
            if(!Settings.canDrawOverlays(this)){
                runCatching{startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+packageName)))}
                error="请允许 SnapPlus 显示悬浮窗，再点一次贴图"
                return
            }
            busy=true
            scope.launch{
                val pin=withContext(Dispatchers.IO){runCatching{SharedPins.cache(applicationContext,uri)}.getOrNull()}
                if(pin==null){busy=false;error="贴图失败，请检查存储空间或换一张图片";return@launch}
                if(!hasWindowFocus() && !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)){
                    busy=false;return@launch
                }
                PicturePin.pin(applicationContext,pin)
                finish()
            }
        }
        Dialog(onDismissRequest={finish()},properties=DialogProperties(usePlatformDefaultWidth=false,securePolicy=SecureFlagPolicy.SecureOn)){
            Box(Modifier.systemBarsPadding().padding(22.dp).widthIn(max=400.dp)){
                Panel(Modifier.verticalScroll(rememberScrollState()),20){
                    LineTitle(Art.Photo,"贴到屏幕")
                    Spacer(Modifier.height(16.dp))
                    Box(Modifier.fillMaxWidth().height(230.dp).clip(RoundedCornerShape(24.dp))
                        .background(palette.surfaceVariant),contentAlignment=Alignment.Center){
                        val image=bitmap
                        if(image!=null)Image(image.asImageBitmap(),"分享的图片",Modifier.fillMaxSize().padding(8.dp))
                        else if(error==null)CircularProgressIndicator()
                        else Glyph(Art.Info,36)
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(error?:"拖动可移位，双指缩放。锁屏时自动收起。",fontSize=13.sp,
                        color=if(error!=null)palette.error else palette.onSurfaceVariant)
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                        FilledTonalButton({finish()},Modifier.weight(1f).heightIn(min=48.dp)){Text("取消")}
                        Button(::confirm,Modifier.weight(1.5f).heightIn(min=48.dp),enabled=bitmap!=null && !busy){
                            Text(if(busy)"准备中…" else "贴到屏幕",fontWeight=FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
