package com.zeshan.securesnap

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast

internal enum class CaptureMode(val title:String, val icon:Int, val art:Art, val detail:String) {
    SHOT("截屏",R.drawable.ic_plus_capture,Art.Scan,"收起控制中心，保存一张截图"),
    LONG("长截屏",R.drawable.ic_long_capture,Art.Scroll,"框选正文，手动上滑停稳后自动拼接"),
    VIDEO("录屏",R.drawable.ic_record,Art.Video,"倒计时后开始，再点磁贴停止");

    fun save(c:Context){
        PlusPrefs.prefs(c).edit().putString(KEY,name).apply()
        SnapTileService.refresh()
    }
    companion object {
        private const val KEY="capture_tile_mode"
        fun get(c:Context):CaptureMode = entries.firstOrNull {
            it.name==PlusPrefs.prefs(c).getString(KEY,null) && (it!=VIDEO || Recorder.supported())
        } ?: SHOT
    }
}

/** Keep the old tile's component name so upgrades preserve its position. */
class SnapTileService : TileService() {
    override fun onStartListening(){ listening=this; LogcatWatcher.panelVisible(this); update() }
    override fun onStopListening(){ if(listening===this)listening=null }
    override fun onDestroy(){ if(listening===this) listening=null; super.onDestroy() }

    private fun update(){
        val current=Recorder.state
        val mode=if(current==Recorder.State.Idle)CaptureMode.get(this) else CaptureMode.VIDEO
        qsTile?.apply {
            label=when(current){
                is Recorder.State.Countdown -> "取消录屏"
                is Recorder.State.Recording -> if(current.paused) "已暂停 · 停止保存" else "停止录屏"
                Recorder.State.Finishing -> "保存中"
                else -> mode.title
            }
            subtitle="长按切换"
            contentDescription="SnapPlus，$label，长按切换模式"
            icon=Icon.createWithResource(this@SnapTileService,mode.icon)
            state=when(current){
                Recorder.State.Idle -> Tile.STATE_INACTIVE
                Recorder.State.Finishing -> Tile.STATE_UNAVAILABLE
                else -> Tile.STATE_ACTIVE
            }
            updateTile()
        }
    }

    override fun onClick(){
        if(Recorder.state!=Recorder.State.Idle){
            if(Recorder.state!=Recorder.State.Finishing)Recorder.stop(this)
            return
        }
        if(isLocked){ unlockAndRun { if(!isLocked) launchSelection() };return }
        launchSelection()
    }

    private fun launchSelection(){
        if(LongScroll.running){
            Toast.makeText(this,"请先完成当前长截屏",Toast.LENGTH_SHORT).show()
            return
        }
        val mode=CaptureMode.get(this)
        val target=when(mode){
            CaptureMode.VIDEO -> RecordActivity::class.java
            CaptureMode.LONG -> if(!Settings.canDrawOverlays(this)) {
                Toast.makeText(this,"长截屏需要悬浮窗权限，请在 SnapPlus 开启截图小窗",Toast.LENGTH_LONG).show()
                MainActivity::class.java
            } else SnapActivity::class.java
            else -> SnapActivity::class.java
        }
        val action=Intent(this,target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("long_scroll",mode==CaptureMode.LONG)
        if(Build.VERSION.SDK_INT>=34){
            startActivityAndCollapse(PendingIntent.getActivity(this,mode.ordinal,action,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        }else{
            // Only Android 12 and 13 reach this branch. The PendingIntent overload requires API 34.
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(action)
        }
    }
    companion object {
        private var listening:SnapTileService?=null
        fun refresh(){ listening?.update() }
    }
}
