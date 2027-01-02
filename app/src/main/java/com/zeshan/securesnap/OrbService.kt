package com.zeshan.securesnap

import android.app.*
import android.content.*
import android.content.res.Configuration
import android.content.pm.ServiceInfo
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.provider.Settings
import android.view.*
import android.widget.ImageView
import android.widget.Toast
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlin.math.*

class SnapPlusApp: Application() {
    override fun onTrimMemory(level:Int){
        super.onTrimMemory(level)
        if(level>=android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN &&
            (level>android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN || PowerPrefs.read(this).dropCache))Thumbs.release()
    }
    override fun onCreate() {
        super.onCreate()
        HelperAccess.init(this)
        SharedPins.cleanup(this)
        cacheDir.listFiles()?.filter{it.isDirectory && it.name.startsWith("scroll-")}?.forEach{ dir-> dir.listFiles()?.filter{it.name.matches(Regex("part[0-9]+[.]png"))}?.forEach{it.delete()};dir.delete() }
    }
}

object PlusPrefs {
    fun prefs(c: Context) = c.getSharedPreferences("plus", Context.MODE_PRIVATE)
    var version by mutableIntStateOf(0)
    fun record(c: Context, source: String) {
        if(source=="watcher") PowerStats.checkpoint(c,shot=true)
        val key = if(source=="watcher") "auto" else "manual"
        val p = prefs(c)
        p.edit().putInt(key, p.getInt(key,0)+1).putLong("last",System.currentTimeMillis()).apply()
        version++
    }
}

internal object Take {
    private val scope = CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var busy = false
    fun now(context: Context, source: String, wait: Long = 0L, scroll:Boolean=false) {
        if (busy || LongScroll.running || RegionPin.active) return
        val c = context.applicationContext
        busy = true
        scope.launch {
            try {
                if (wait > 0) delay(wait)
                if (SnapClient.status()!=SnapClient.Status.Ready) {
                    Toast.makeText(c,"请先在 SnapPlus 完成授权",Toast.LENGTH_SHORT).show()
                } else {
                    if(scroll && runCatching{SnapClient.scrollOwner(c)}.isFailure){
                        Toast.makeText(c,"无法确认页面或内容受保护，未开始长截屏",Toast.LENGTH_LONG).show()
                        return@launch
                    }
                    val result = SnapClient.snap(c,source)
                    if (result.uri!=null && PlusPrefs.prefs(c).getBoolean("vibrate",true)) {
                        c.getSystemService(VibratorManager::class.java).defaultVibrator.vibrate(
                            VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
                    }
                    if(!scroll || result.uri==null || !LongScroll.begin(c,result.uri)) SnapNotifier.show(c,result)
                }
            } finally { busy = false }
        }
    }
}

class OrbService : Service() {
    companion object {
        private var instance: OrbService? = null
        var active by mutableStateOf(false)
            private set
        fun visible(show: Boolean): Boolean {
            val s = instance ?: return false
            val v = s.ball ?: return false
            v.visibility = if(show) View.VISIBLE else View.INVISIBLE
            return true
        }
        fun set(c: Context, on: Boolean) {
            val i=Intent(c,OrbService::class.java)
            if(!on) c.stopService(i)
            else runCatching { c.startForegroundService(i) }.onFailure {
                Toast.makeText(c,"无法启动悬浮球，请检查后台运行权限",Toast.LENGTH_SHORT).show()
            }
        }
        fun update() { instance?.applyStyle() }
    }
    private var ball: ImageView? = null
    private lateinit var lp: WindowManager.LayoutParams
    private val wm by lazy { getSystemService(WindowManager::class.java) }
    private val pref by lazy { PlusPrefs.prefs(this) }
    private val dp get() = resources.displayMetrics.density
    private var maxX=0
    private var maxY=0
    private val receiver=object: BroadcastReceiver(){
        override fun onReceive(c: Context,i: Intent) {
            if(i.action==Intent.ACTION_SCREEN_OFF) visible(false)
            else if(!getSystemService(KeyguardManager::class.java).isKeyguardLocked) visible(true)
        }
    }
    override fun onBind(intent: Intent?) = null
    override fun onCreate(){
        super.onCreate()
        val nm=getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("orb","悬浮球",NotificationManager.IMPORTANCE_LOW))
        val stop=PendingIntent.getService(this,21,Intent(this,OrbService::class.java).setAction("dismiss"),PendingIntent.FLAG_IMMUTABLE)
        val open=PendingIntent.getActivity(this,22,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE)
        val note=Notification.Builder(this,"orb").setSmallIcon(R.drawable.ic_snap)
            .setContentTitle("截图悬浮球").setContentText("轻点截图 · 拖动贴边 · 长按关闭")
            .setContentIntent(open).setOngoing(true).addAction(Notification.Action.Builder(null,"关闭",stop).build()).build()
        startForeground(71,note,ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        androidx.core.content.ContextCompat.registerReceiver(this,receiver,IntentFilter(Intent.ACTION_SCREEN_OFF).apply{
            addAction(Intent.ACTION_USER_PRESENT); addAction(Intent.ACTION_SCREEN_ON)
        },androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
    }
    override fun onStartCommand(intent: Intent?,flags: Int,startId: Int): Int {
        if(intent?.action=="dismiss" || !Settings.canDrawOverlays(this)) {
            stopSelf();return START_NOT_STICKY
        }
        if(ball==null) runCatching { attach() }.onFailure {
            Toast.makeText(this,"悬浮球启动失败，请重新检查悬浮窗权限",Toast.LENGTH_SHORT).show()
            stopSelf()
        }
        return START_NOT_STICKY
    }
    private fun applyStyle() {
        val v=ball?:return
        val size=(pref.getInt("size",52)*dp).roundToInt()
        val b=wm.currentWindowMetrics
        val insets=b.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        maxX=(b.bounds.width()-size-insets.left-insets.right).coerceAtLeast(0)
        maxY=(b.bounds.height()-size-insets.top-insets.bottom).coerceAtLeast(0)
        lp.width=size;lp.height=size
        lp.x=if(pref.getBoolean("right",true)) maxX else 0
        lp.y=(maxY*pref.getFloat("ratio",0.55f)).roundToInt()
        lp.alpha=pref.getFloat("opacity",0.88f)
        val pad=(size*.255f).toInt()
        v.setPadding(pad,pad,pad,pad)
        if(v.isAttachedToWindow) wm.updateViewLayout(v,lp)
    }
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        ball?.post { applyStyle() }
    }
    @Suppress("ClickableViewAccessibility")
    private fun attach(){
        lp=WindowManager.LayoutParams(1,1,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,PixelFormat.TRANSLUCENT)
        lp.gravity=Gravity.TOP or Gravity.LEFT
        lp.title="SnapPlus Orb"
        val v=ImageView(this)
        ball=v
        v.background=GradientDrawable().apply{
            shape=GradientDrawable.OVAL;setColor(0xff087df6.toInt());setStroke((1.5f*dp).toInt(),0x66ffffff)
        }
        v.setImageResource(R.drawable.ic_plus_capture)
        v.contentDescription="立即截图，长按关闭悬浮球"
        v.setColorFilter(Color.WHITE)
        v.setOnClickListener { Take.now(this,"orb") }
        var x=0f;var y=0f;var ox=0;var oy=0;var drag=false;var held=false
        val slop=ViewConfiguration.get(this).scaledTouchSlop
        val hold=Runnable { held=true;v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);stopSelf() }
        var dock: android.animation.ValueAnimator?=null
        v.setOnTouchListener { _,m ->
            when(m.actionMasked){
                MotionEvent.ACTION_DOWN -> {
                    dock?.cancel()
                    x=m.rawX;y=m.rawY;ox=lp.x;oy=lp.y;drag=false;held=false
                    v.animate().scaleX(.87f).scaleY(.87f).setDuration(95).start()
                    v.postDelayed(hold,650)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx=m.rawX-x;val dy=m.rawY-y
                    if(hypot(dx,dy)>slop) {drag=true;v.removeCallbacks(hold)}
                    if(drag && !held) {
                        lp.x=(ox+dx.toInt()).coerceIn(0,maxX);lp.y=(oy+dy.toInt()).coerceIn(0,maxY)
                        wm.updateViewLayout(v,lp)
                    }
                }
                MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> {
                    v.removeCallbacks(hold)
                    v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                    if(drag) {
                        val right=lp.x>maxX/2
                        pref.edit().putBoolean("right",right).putFloat("ratio",lp.y.toFloat()/maxY.coerceAtLeast(1)).apply()
                        dock=android.animation.ValueAnimator.ofInt(lp.x,if(right) maxX else 0).apply{
                            duration=230
                            interpolator=android.view.animation.DecelerateInterpolator(2f)
                            addUpdateListener { if(v.isAttachedToWindow){lp.x=it.animatedValue as Int;wm.updateViewLayout(v,lp)} }
                            start()
                        }
                    } else if(!held && m.actionMasked==MotionEvent.ACTION_UP) v.performClick()
                }
            }
            true
        }
        applyStyle()
        wm.addView(v,lp)
        instance=this;active=true
        v.scaleX=.3f;v.scaleY=.3f
        v.animate().scaleX(1f).scaleY(1f).setInterpolator(android.view.animation.OvershootInterpolator()).setDuration(270).start()
    }
    override fun onDestroy(){
        instance=null;active=false
        unregisterReceiver(receiver)
        ball?.let { runCatching { wm.removeViewImmediate(it) } }
        ball=null
        super.onDestroy()
    }
}
