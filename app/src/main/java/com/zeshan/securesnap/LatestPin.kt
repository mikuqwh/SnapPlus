package com.zeshan.securesnap

import android.Manifest
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext

internal object LatestPin {
    private const val KEY="clover_latest_image"
    fun allowed(c:Context)=Build.VERSION.SDK_INT>=35 &&
        c.checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES)==PackageManager.PERMISSION_GRANTED
    fun enabled(c:Context)=allowed(c) && PlusPrefs.prefs(c).getBoolean(KEY,false)
    fun set(c:Context,on:Boolean)=PlusPrefs.prefs(c).edit().putBoolean(KEY,on).apply()

    // Only query the public image collection on demand. Never pass the URI or pixels to CloverKey.
    fun find(c:Context):Uri?{
        check(enabled(c))
        val base=MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val args=Bundle().apply{
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION,"is_pending=0 AND is_trashed=0 AND _size>0")
            putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER,"date_added DESC, _id DESC")
            putInt(ContentResolver.QUERY_ARG_LIMIT,1)
        }
        return c.contentResolver.query(base,arrayOf(MediaStore.Images.Media._ID),args,null)?.use{
            if(it.moveToFirst())ContentUris.withAppendedId(base,it.getLong(0)) else null
        }
    }
}

@Composable internal fun LatestPinSettings(){
    if(Build.VERSION.SDK_INT<35)return
    val c=LocalContext.current
    var show by remember{mutableStateOf(false)}
    var on by remember{mutableStateOf(LatestPin.enabled(c))}
    val launcher=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){
        on=LatestPin.allowed(c)
        LatestPin.set(c,on)
        if(!on)Toast.makeText(c,"需要允许访问所有照片。也可以用自定义贴图手选一张。",Toast.LENGTH_LONG).show()
    }
    val owner=androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner){
        val observer=androidx.lifecycle.LifecycleEventObserver{_,event->
            if(event==androidx.lifecycle.Lifecycle.Event.ON_RESUME)on=LatestPin.enabled(c)
        }
        owner.lifecycle.addObserver(observer)
        onDispose{owner.lifecycle.removeObserver(observer)}
    }
    fun settings(){
        runCatching{c.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+c.packageName)))}
    }
    Entry(Art.Photo,"四叶键贴最新图片",if(on)"已启用 · 仅收到按键请求时读取" else "未启用 · 需要访问所有照片"){show=true}
    if(show)AlertDialog(onDismissRequest={show=false},title={Text("四叶键贴最新图片")},text={
        Text("仅在你触发四叶键的对应动作时，贴出系统相册最新加入的一张本地图片，可能包含私人内容。按入库时间排序，不含视频、云端或私有图库。图片不会发给四叶键。\n\n只选部分照片无法确定最新一张，可改用「自定义贴图」。关闭此功能后可到系统权限页撤销照片权限。")
    },confirmButton={TextButton(onClick={
        show=false
        if(on || LatestPin.allowed(c)){on=!on;LatestPin.set(c,on)}
        else launcher.launch(arrayOf(Manifest.permission.READ_MEDIA_IMAGES,Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED))
    }){Text(if(on)"关闭功能" else "开启功能")}},
        dismissButton={TextButton(onClick={show=false;settings()}){Text("系统权限")};TextButton(onClick={show=false}){Text("取消")}})
}
