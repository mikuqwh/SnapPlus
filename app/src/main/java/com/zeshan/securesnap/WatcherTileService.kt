package com.zeshan.securesnap

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Quick Settings tile that turns the watcher on or off. */
class WatcherTileService : TileService() {

    override fun onStartListening() {
        visible=this
        LogcatWatcher.panelVisible(this)
        update()
    }

    override fun onStopListening() {
        if(visible===this)visible=null
    }

    override fun onDestroy() {
        if(visible===this)visible=null
        super.onDestroy()
    }

    override fun onClick() {
        // Turned on but Shizuku isn't ready: close the shade and open where it can be fixed.
        LogcatWatcher.toggle(this)?.let { open(it) }
        update()
    }

    private fun open(intent: Intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            // Only Android 12 and 13 reach this branch. The PendingIntent overload requires API 34.
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(intent)
        }
    }

    private fun update() {
        val tile = qsTile ?: return
        val enabled=LogcatWatcher.isEnabled(this)
        val active=enabled && (LogcatWatcher.state==LogcatWatcher.State.Active ||
            LogcatWatcher.state==LogcatWatcher.State.Sleeping)
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        val label=watcherLabel(this)
        // ColorOS may omit secondary text. Show the real running state in the primary label.
        tile.label=when{
            !enabled -> "智能监听"
            LogcatWatcher.interrupted(this) -> "点按恢复"
            active -> label
            else -> "等待连接"
        }
        tile.subtitle=if(enabled)"智能监听" else label
        tile.contentDescription="SnapPlus 智能监听，"+label
        tile.stateDescription=label
        tile.updateTile()
    }

    companion object {
        private var visible:WatcherTileService?=null
        fun refresh(){
            // Non-active tiles are already bound while the panel is open. Publish to the
            // existing instance as soon as the foreground service and helper are ready.
            visible?.let{service->runCatching{service.update()}}
        }
    }
}

/** Short status shared by the tile and widget. */
fun watcherLabel(context: Context): String = when {
    !LogcatWatcher.isEnabled(context) -> context.getString(R.string.status_off)
    LogcatWatcher.interrupted(context) -> "点按恢复"
    LogcatWatcher.state == LogcatWatcher.State.Sleeping -> "休眠中"
    LogcatWatcher.state == LogcatWatcher.State.Active && LogcatWatcher.keysOnly -> "仅按键"
    LogcatWatcher.state == LogcatWatcher.State.Active -> context.getString(R.string.tile_watching)
    else -> context.getString(HelperAccess.text(R.string.tile_waiting))
}
