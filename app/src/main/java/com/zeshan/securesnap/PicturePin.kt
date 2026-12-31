package com.zeshan.securesnap

import android.app.*
import android.content.*
import android.content.res.Configuration
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.view.*
import android.widget.*
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import kotlin.math.*

/** One temporary preview and one independently pinned image. No photo library queries. */
object PicturePin {
    private val ui=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var preview: FloatingPicture?=null
    private var pinned: FloatingPicture?=null
    private var previewJob: Job?=null
    private var pinJob: Job?=null
    private var hidden=false
    private var installed=false
    private var epoch=0
    internal fun setup(c:Context){
        if(installed)return
        installed=true
        ContextCompat.registerReceiver(c,object:BroadcastReceiver(){
            override fun onReceive(context:Context,i:Intent){
                if(i.action==Intent.ACTION_SCREEN_OFF) clear()
                else {preview?.layout();pinned?.layout();LongScroll.reposition()}
            }
        }, IntentFilter(Intent.ACTION_SCREEN_OFF).apply {addAction(Intent.ACTION_CONFIGURATION_CHANGED)},ContextCompat.RECEIVER_NOT_EXPORTED)
    }
    fun updateActions(){ preview?.buttons();pinned?.buttons() }
    fun clear(){
        RegionPin.cancel()
        LongScroll.cancel()
        epoch++
        previewJob?.cancel();pinJob?.cancel()
        preview?.close(); pinned?.close()
    }
    fun remove(uri:Uri){
        preview?.takeIf{it.uri==uri}?.close()
        pinned?.takeIf{it.uri==uri}?.close()
    }
    fun hideForShot():Boolean {
        hidden=true
        previewJob?.cancel()
        val had=preview!=null || pinned!=null
        preview?.close()
        pinned?.root?.visibility=View.INVISIBLE
        return had
    }
    fun restore(){hidden=false;pinned?.root?.visibility=View.VISIBLE}
    fun auto(c:Context,uri:Uri){
        if(PlusPrefs.prefs(c).getBoolean("preview",true) && Settings.canDrawOverlays(c)) show(c,uri,false)
    }
    fun pin(c:Context,uri:Uri){
        if(!Settings.canDrawOverlays(c)){
            Toast.makeText(c,"请先允许 SnapPlus 显示悬浮窗，然后再点贴图",Toast.LENGTH_LONG).show()
            runCatching{c.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+c.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))}
            return
        }
        show(c,uri,true)
    }
    private fun show(context:Context,uri:Uri,keep:Boolean){
        val c=context.applicationContext
        setup(c)
        val now=epoch
        val job=ui.launch(start=CoroutineStart.LAZY){
            val bitmap=withContext(Dispatchers.IO){
                runCatching {
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver,uri)){ decoder,info,_ ->
                        val w=info.size.width;val h=info.size.height
                        val scale=min(1f,2200f/max(w,h))
                        decoder.setTargetSize((w*scale).roundToInt().coerceAtLeast(1),(h*scale).roundToInt().coerceAtLeast(1))
                    }
                }.getOrNull()
            }
            if(now!=epoch || !Settings.canDrawOverlays(c) || c.getSystemService(KeyguardManager::class.java).isKeyguardLocked ||
                !c.getSystemService(PowerManager::class.java).isInteractive)return@launch
            if(bitmap==null){if(keep)Toast.makeText(c,"无法读取图片",Toast.LENGTH_SHORT).show();return@launch}
            if(keep)pinned?.close() else preview?.close()
            val item=FloatingPicture(c,uri,bitmap,keep)
            if(keep)pinned=item else preview=item
            runCatching {item.attach()}.onFailure{
                item.close()
                Toast.makeText(c,"无法显示贴图，请检查悬浮窗权限",Toast.LENGTH_SHORT).show()
            }
        }
        if(keep){pinJob?.cancel();pinJob=job}else{previewJob?.cancel();previewJob=job}
        job.start()
    }
    private class FloatingPicture(val c:Context,val uri:Uri,val bmp:Bitmap,var keep:Boolean){
        val wm=c.getSystemService(WindowManager::class.java)
        val dp=c.resources.displayMetrics.density
        fun px(x:Int)=(x*dp).roundToInt()
        val dark=c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK==Configuration.UI_MODE_NIGHT_YES
        val bg=if(dark) 0xff26262e.toInt() else 0xfffffbfd.toInt()
        val ink=if(dark) Color.WHITE else 0xff21232b.toInt()
        fun round(color:Int,r:Int)=GradientDrawable().apply{setColor(color);cornerRadius=px(r).toFloat()}
        val root=LinearLayout(c).apply{
            orientation=LinearLayout.VERTICAL
            gravity=Gravity.CENTER_HORIZONTAL
            background=round(bg,19).apply{setStroke(max(1,px(1)),0x22666d80)}
            setPadding(px(5),px(5),px(5),px(4))
            elevation=px(8).toFloat()
        }
        val image=ImageView(c).apply{
            scaleType=ImageView.ScaleType.FIT_CENTER
            background=round(if(dark)0xff141418.toInt() else 0xffeeedf2.toInt(),14)
            clipToOutline=true
            contentDescription="轻点贴图，再点缩放，长按更多"
            setOnLongClickListener{StudioActivity.open(c,uri,QuickAction.MORE);close();true}
            setImageBitmap(bmp)
        }
        val bar=LinearLayout(c).apply{gravity=Gravity.CENTER;orientation=LinearLayout.HORIZONTAL}
        val lp=WindowManager.LayoutParams(-2,-2,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,PixelFormat.TRANSLUCENT)
        var width=px(if(keep)204 else 182)
        var first=true
        var closed=false
        val timeout=Runnable{if(!keep)close()}
        fun timer(){
            root.removeCallbacks(timeout)
            if(!keep)root.postDelayed(timeout,7000)
        }
        fun close(){
            if(closed)return
            closed=true
            root.removeCallbacks(timeout)
            if(preview===this)preview=null
            if(pinned===this)pinned=null
            runCatching{wm.removeViewImmediate(root)}
            image.setImageDrawable(null)
        }
        fun promote(){
            if(keep)return
            pinned?.close();pinned=this;preview=null;keep=true
            root.removeCallbacks(timeout)
            width=max(width,px(178))
            lp.title="SnapPlus Pin"
            buttons();layout()
            root.animate().scaleX(.94f).scaleY(.94f).setDuration(75).withEndAction{
                root.animate().scaleX(1f).scaleY(1f).setDuration(230).setInterpolator(android.view.animation.OvershootInterpolator()).start()
            }.start()
        }
        val stage=FrameLayout(c)
        fun buttons(){
            bar.removeAllViews()
            val tone=if(dark) 0xff243d5d.toInt() else 0xffe1edff.toInt()
            val textInk=if(dark) 0xffcde1ff.toInt() else 0xff0d509c.toInt()
            val actions=QuickAction.get(c)
            val external=uri.pathSegments.firstOrNull() in listOf("picker","shared_pins","document") ||
                (uri.authority!=c.packageName+".files" && uri.authority!="media")
            val substitute=listOf(QuickAction.ZOOM,QuickAction.EDIT,QuickAction.SHARE).firstOrNull{it !in actions}
            for (configured in actions) {
                val action=if(external && configured==QuickAction.LONG)substitute?:configured else configured
                val label=if(action==QuickAction.PIN && keep)"收起" else action.title
                bar.addView(TextView(c).apply{
                    text=label;contentDescription=label;gravity=Gravity.CENTER
                    textSize=13f;setSingleLine();setTextColor(textInk)
                    setTypeface(Typeface.DEFAULT,Typeface.BOLD)
                    setAutoSizeTextTypeUniformWithConfiguration(10,13,1,android.util.TypedValue.COMPLEX_UNIT_SP)
                    background=android.graphics.drawable.RippleDrawable(
                        android.content.res.ColorStateList.valueOf(0x440880ff),
                        round(tone,15).apply { setStroke(max(1,px(1)),0x302e85eb) },null)
                    if(action==QuickAction.PIN)setOnLongClickListener{
                        root.removeCallbacks(timeout)
                        if(!RegionPin.start(c,uri))timer()
                        true
                    }
                    setOnClickListener{
                        root.removeCallbacks(timeout)
                        runCatching {
                            when(action){
                                QuickAction.PIN -> if(keep)close() else promote()
                                QuickAction.REGION -> if(!RegionPin.start(c,uri))timer()
                                QuickAction.ZOOM -> toggle()
                                QuickAction.LONG -> if(LongScroll.begin(c,uri))close() else timer()
                                QuickAction.SHARE -> {sharePicture(c,uri);if(!keep)close()}
                                else -> {StudioActivity.open(c,uri,action);close()}
                            }
                        }.onFailure{timer();Toast.makeText(c,"操作失败，请从图库重试",Toast.LENGTH_SHORT).show()}
                    }
                },LinearLayout.LayoutParams(0,px(42),1f).apply{setMargins(px(2),0,px(2),0)})
            }
        }
        fun toggle(){
            if(!keep){promote();return}
            val before=width
            width=if(width>px(225))px(182) else px(286)
            layout()
            root.scaleX=before.toFloat()/width;root.scaleY=root.scaleX
            root.animate().scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(android.view.animation.OvershootInterpolator(.65f)).start()
        }
        fun layout(){
            if(closed)return
            val m=wm.currentWindowMetrics
            val safe=m.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val sw=(m.bounds.width()-safe.left-safe.right).coerceAtLeast(px(174))
            val sh=(m.bounds.height()-safe.top-safe.bottom).coerceAtLeast(px(130))
            width=width.coerceIn(px(164),sw-px(10))
            val hh=min((width.toFloat()*bmp.height/bmp.width).roundToInt(),(sh*if(keep).74f else .33f).toInt()).coerceAtLeast(px(50))
            stage.layoutParams=LinearLayout.LayoutParams(width,hh)
            lp.width=width+px(10);lp.height=hh+px(59)
            if(first){
                lp.x=px(10)
                lp.y=if(keep)px(44) else sh-lp.height-px(32)
                first=false
            }
            lp.x=lp.x.coerceIn(0,(sw-lp.width).coerceAtLeast(0))
            lp.y=lp.y.coerceIn(0,(sh-lp.height).coerceAtLeast(0))
            if(root.isAttachedToWindow)runCatching{wm.updateViewLayout(root,lp)}.onFailure{close()}
        }
        @Suppress("ClickableViewAccessibility")
        fun attach(){
            lp.gravity=Gravity.TOP or Gravity.LEFT
            lp.title=if(keep)"SnapPlus Pin" else "SnapPlus Preview"
            stage.addView(image,FrameLayout.LayoutParams(-1,-1))
            stage.addView(TextView(c).apply{
                text="×";textSize=21f;gravity=Gravity.CENTER;setTextColor(Color.WHITE)
                contentDescription="关闭小窗";background=round(0xc62a303c.toInt(),24)
                setOnClickListener{close()}
            },FrameLayout.LayoutParams(px(36),px(36),Gravity.TOP or Gravity.END).apply{setMargins(0,px(5),px(5),0)})
            root.addView(stage)
            root.addView(bar,LinearLayout.LayoutParams(-1,px(50)))
            buttons();layout()
            val detector=ScaleGestureDetector(c,object:ScaleGestureDetector.SimpleOnScaleGestureListener(){
                override fun onScale(detector:ScaleGestureDetector):Boolean {
                    promote()
                    width=(width*detector.scaleFactor).roundToInt()
                    layout();return true
                }
            })
            var sx=0f;var sy=0f;var xx=0;var yy=0;var drag=false;var multi=false
            val slop=ViewConfiguration.get(c).scaledTouchSlop
            val options=Runnable{if(!closed && !drag && !multi)image.performLongClick()}
            image.setOnClickListener{toggle()}
            image.setOnTouchListener { v,e ->
                detector.onTouchEvent(e)
                when(e.actionMasked){
                    MotionEvent.ACTION_DOWN ->{
                        root.removeCallbacks(timeout)
                        image.postDelayed(options,600);sx=e.rawX;sy=e.rawY;xx=lp.x;yy=lp.y;drag=false;multi=false
                    }
                    MotionEvent.ACTION_POINTER_DOWN -> multi=true
                    MotionEvent.ACTION_MOVE -> if(!multi){
                        val dx=e.rawX-sx;val dy=e.rawY-sy
                        if(hypot(dx,dy)>slop){drag=true;v.removeCallbacks(options)}
                        if(drag){
                            lp.x=xx+dx.toInt();lp.y=yy+dy.toInt()
                            layout()
                        }
                    }
                    MotionEvent.ACTION_UP -> {
                        v.removeCallbacks(options)
                        if(closed)return@setOnTouchListener true
                        if(!drag && !multi)v.performClick()
                        else if(!keep && e.rawX-sx< -px(58))close()
                        else promote()
                    }
                    MotionEvent.ACTION_CANCEL -> {v.removeCallbacks(options);timer()}
                }
                true
            }
            if(hidden)root.visibility=View.INVISIBLE
            root.alpha=0f;root.scaleX=.73f;root.scaleY=.73f
            wm.addView(root,lp)
            root.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(240)
                .setInterpolator(android.view.animation.DecelerateInterpolator(1.7f)).start()
            timer()
        }
    }
}

/** Only the app's own immutable notification pending intent can open this screen. */
class PinActivity: Activity(){
    override fun onCreate(b: Bundle?){
        super.onCreate(b)
        intent.data?.let{PicturePin.pin(this,it)}
        finish()
    }
}
