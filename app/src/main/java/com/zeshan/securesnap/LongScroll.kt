package com.zeshan.securesnap

import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.widget.*
import kotlinx.coroutines.*
import android.net.Uri
import kotlin.math.*

/** Each press takes a single new frame. No timers sample screen content. */
internal object LongScroll {
    private var session:Session?=null
    val running get()=session!=null
    fun cancel(){session?.end()}
    fun reposition(){session?.place()}
    fun begin(context:Context,uri:Uri,frame:suspend ()->Bitmap={SnapClient.page(context.applicationContext)}):Boolean {
        val c=context.applicationContext
        if(running){Toast.makeText(c,"已有长截屏进行中",Toast.LENGTH_SHORT).show();return false}
        PicturePin.setup(c)
        val s=Session(c,uri,frame)
        session=s
        return runCatching{s.attach();true}.getOrElse{
            s.end();Toast.makeText(c,"无法打开长截屏，请检查悬浮窗权限",Toast.LENGTH_LONG).show();false
        }
    }
    private class Session(val c:Context,val original:Uri,val frame:suspend ()->Bitmap){
        val book=ScrollBook(c,original)
        val wm=c.getSystemService(WindowManager::class.java)
        val dp=c.resources.displayMetrics.density
        fun px(n:Int)=(n*dp).roundToInt()
        val scope=CoroutineScope(Dispatchers.Main.immediate+SupervisorJob())
        val dark=c.resources.configuration.uiMode and 48 == 32
        val ink=if(dark)Color.WHITE else 0xff182539.toInt()
        val panel=if(dark)0xff1b1e27.toInt() else 0xfffcfaff.toInt()
        val accent=if(dark)0xff24456e.toInt() else 0xffdeecff.toInt()
        val params=WindowManager.LayoutParams(-2,-2,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT).apply{gravity=Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL;y=px(24);title="SnapPlus Long"}
        fun round(color:Int)=GradientDrawable().apply{setColor(color);cornerRadius=px(22).toFloat()}
        val root=LinearLayout(c).apply{
            orientation=LinearLayout.VERTICAL;setPadding(px(8),px(6),px(8),px(8))
            background=round(panel).apply{setStroke(px(1),0x32667392)}
            elevation=px(9).toFloat()
        }
        val status=TextView(c).apply{
            setTextColor(ink);gravity=Gravity.CENTER;textSize=13f;maxLines=2
        }
        val bar=LinearLayout(c)
        val keys=mutableListOf<TextView>()
        var job:Job?=null
        var closed=false
        var committing=false
        var busy=false
        val idle=Runnable{if(!busy){end();Toast.makeText(c,"长截屏已超时，首图已保留",Toast.LENGTH_SHORT).show()}}
        fun action(label:String,work:()->Unit){
            val btn=TextView(c).apply{
                text=label;gravity=Gravity.CENTER;textSize=14f;setTypeface(Typeface.DEFAULT,Typeface.BOLD)
                setTextColor(ink)
                background=android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x44057aff),round(accent),null)
                setOnClickListener{work()}
            }
            bar.addView(btn,LinearLayout.LayoutParams(0,px(44),if(label=="接一屏")1.3f else 1f).apply{setMargins(px(2),0,px(2),0)})
            keys+=btn
        }
        fun place(){
            val m=wm.currentWindowMetrics
            params.width=min(px(345),m.bounds.width()-px(14))
            params.y=params.y.coerceIn(0,(m.bounds.height()-px(165)).coerceAtLeast(0))
            if(root.isAttachedToWindow)runCatching{wm.updateViewLayout(root,params)}.onFailure{end()}
        }
        fun render(message:String?=null){
            if(closed)return
            status.text=message?:if(book.count<=1)"向上滑动约半屏，停稳后点「接一屏」" else
                "已拼 ${book.count} 屏 · ${book.height} px  ·  完成后替换首图"
            keys.forEachIndexed{i,v->
                v.isEnabled=!busy && (i==0 || (i==2 && book.count>0) || book.count>=2)
                v.alpha=if(v.isEnabled)1f else .43f
            }
            root.removeCallbacks(idle)
            if(!busy)root.postDelayed(idle,180000)
        }
        fun runStep(note:String,block:suspend ()->Unit){
            if(busy || closed)return
            busy=true;render(note)
            job=scope.launch {
                var msg:String?=null
                try{block()}
                catch(e:CancellationException){if(e is TimeoutCancellationException)msg="截图超时，请重试" else throw e}
                catch(e:OutOfMemoryError){msg="内存不足，请减少屏数"}
                catch(e:Exception){msg=if(e is IllegalArgumentException || e is IllegalStateException)e.message?.take(30) else "处理失败，请重试或取消"}
                finally{
                    busy=false;committing=false
                    if(!closed){root.visibility=View.VISIBLE;render(msg)}
                }
            }
        }
        @Suppress("ClickableViewAccessibility")
        fun attach(){
            var y=0f;var start=0
            status.setOnTouchListener{_,e->
                if(e.actionMasked==MotionEvent.ACTION_DOWN){y=e.rawY;start=params.y}
                if(e.actionMasked==MotionEvent.ACTION_MOVE){params.y=start+(y-e.rawY).roundToInt();place()}
                true
            }
            root.addView(status,LinearLayout.LayoutParams(-1,px(39)))
            root.addView(bar,LinearLayout.LayoutParams(-1,px(44)))
            action("取消"){end();Toast.makeText(c,"已取消，首图已保留",Toast.LENGTH_SHORT).show()}
            action("撤回"){book.undo();render("已撤回 · 请滑回上次保留的位置")}
            action("接一屏"){
                runStep("正在寻找重合区域…"){
                    root.visibility=View.INVISIBLE
                    delay(180)
                    val next=frame()
                    try {
                        withContext(Dispatchers.Default){book.append(next)}
                    }finally{next.recycle()}
                }
            }
            action("完成"){
                runStep("正在保存长图…"){
                    committing=true
                    val uri=withContext(Dispatchers.IO+NonCancellable){book.finish()}
                    if(!closed){
                        end()
                        SnapNotifier.show(c,SnapClient.SnapResult("长截屏已保存",uri))
                    }
                }
            }
            place()
            wm.addView(root,params)
            SnapClient.cancelSnapLater()
            OrbService.visible(false)
            PicturePin.hideForShot()
            root.translationY=px(22).toFloat();root.alpha=0f
            root.animate().alpha(1f).translationY(0f).setDuration(220).start()
            runStep("正在读取首图…"){
                withContext(Dispatchers.IO){book.load()}
            }
        }
        fun end(){
            if(closed)return
            closed=true
            root.removeCallbacks(idle)
            runCatching{wm.removeViewImmediate(root)}
            if(session===this)session=null
            if(!committing)job?.cancel()
            val last=job
            scope.launch {
                last?.join()
                withContext(Dispatchers.IO){book.dispose()}
                scope.cancel()
            }
            PicturePin.restore()
            OrbService.visible(true)
        }
    }
}
