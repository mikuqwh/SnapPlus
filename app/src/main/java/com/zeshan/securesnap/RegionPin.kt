package com.zeshan.securesnap

import android.app.KeyguardManager
import android.content.Context
import android.graphics.*
import android.graphics.drawable.*
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.view.*
import android.widget.*
import kotlinx.coroutines.*
import kotlin.math.*

/** One frozen frame, held only in memory until the user accepts a rectangle. */
internal object RegionPin {
    private var session:Session?=null
    val active get()=session!=null
    fun cancel(){session?.close()}
    fun start(context:Context,source:Uri?=null):Boolean {
        val c=context.applicationContext
        val reason=when {
            active -> "请先完成当前框选"
            LongScroll.running -> "请先结束长截屏"
            !Settings.canDrawOverlays(c) -> "请先允许 SnapPlus 显示悬浮窗"
            source==null && SnapClient.status()!=SnapClient.Status.Ready -> "请先连接截图服务"
            else -> null
        }
        if(reason!=null){Toast.makeText(c,reason,Toast.LENGTH_SHORT).show();return false}
        PicturePin.setup(c)
        val s=Session(c)
        session=s
        s.start(source)
        return true
    }

    private class Session(val c:Context){
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
        val wm=c.getSystemService(WindowManager::class.java)
        val d=c.resources.displayMetrics.density
        fun px(n:Int)=(n*d).roundToInt()
        var root:View?=null
        var busy=false
        fun unlocked()=c.getSystemService(PowerManager::class.java).isInteractive &&
            !c.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        fun close(){
            if(session!==this)return
            session=null
            scope.cancel()
            root?.let{runCatching{wm.removeViewImmediate(it)}}
            root=null
            PicturePin.restore()
            if(unlocked())OrbService.visible(true)
        }
        fun start(source:Uri?){
            PicturePin.hideForShot()
            OrbService.visible(false)
            scope.launch {
                try{
                    val image=if(source==null){
                        delay(850)
                        if(!unlocked()){close();return@launch}
                        SnapClient.page(c)
                    }else withContext(Dispatchers.IO){Pictures.open(c,source,16000000)}
                    if(!unlocked()){close();return@launch}
                    attach(image)
                    delay(180000)
                    if(!busy)close()
                }catch(e:CancellationException){close()}
                catch(t:Throwable){
                    close()
                    Toast.makeText(c,"无法打开框选，请检查图片或悬浮窗权限",Toast.LENGTH_LONG).show()
                }
            }
        }
        fun attach(image:Bitmap){
            val panel=LinearLayout(c).apply{
                orientation=LinearLayout.VERTICAL
                setBackgroundColor(0xff10141c.toInt())
                setPadding(px(10),px(4),px(10),px(10))
                isFocusableInTouchMode=true
                setOnKeyListener{_,key,event->
                    if(key==KeyEvent.KEYCODE_BACK){
                        if(event.action==KeyEvent.ACTION_UP && !busy)close()
                        true
                    }else false
                }
            }
            val hint=TextView(c).apply{
                gravity=Gravity.CENTER
                textSize=14f
                setTextColor(Color.WHITE)
            }
            panel.addView(hint,-1,px(42))
            val bar=LinearLayout(c).apply{setPadding(0,px(10),0,0)}
            fun button(title:String,primary:Boolean=false,click:()->Unit):TextView{
                val key=TextView(c).apply{
                    text=title;gravity=Gravity.CENTER;textSize=15f
                    setTextColor(Color.WHITE);setTypeface(Typeface.DEFAULT,Typeface.BOLD)
                    val bg=GradientDrawable().apply{
                        cornerRadius=px(28).toFloat()
                        setColor(if(primary)0xff087cf6.toInt() else 0xff303643.toInt())
                    }
                    background=RippleDrawable(android.content.res.ColorStateList.valueOf(0x48ffffff),bg,null)
                    setOnClickListener{if(!busy)click()}
                }
                bar.addView(key,LinearLayout.LayoutParams(0,px(48),if(primary)1.5f else 1f).apply{setMargins(px(4),0,px(4),0)})
                return key
            }
            lateinit var done:TextView
            lateinit var reset:TextView
            val crop=Selection(c,image){r->
                hint.text=if(r==null)"拖动框选要贴到屏幕的区域" else
                    r.width().toString()+" × "+r.height()+" px  ·  拖动边角调整"
                done.isEnabled=r!=null;done.alpha=if(r==null).5f else 1f
                reset.isEnabled=r!=null;reset.alpha=done.alpha
            }
            panel.addView(crop,LinearLayout.LayoutParams(-1,0,1f))
            button("取消"){close()}
            reset=button("重选"){crop.reset()}
            done=button("贴到屏幕",true){
                val rect=crop.selected() ?: return@button
                busy=true;crop.isEnabled=false;hint.text="正在生成贴图…"
                scope.launch {
                    val uri=withContext(Dispatchers.IO){
                        runCatching{
                            val part=Bitmap.createBitmap(image,rect.left,rect.top,rect.width(),rect.height())
                            try{SharedPins.write(c,part)}finally{if(part!==image)part.recycle()}
                        }.getOrNull()
                    }
                    if(uri==null){
                        Toast.makeText(c,"无法生成贴图，请检查可用空间",Toast.LENGTH_SHORT).show()
                        close()
                    }else{
                        close()
                        if(unlocked())PicturePin.pin(c,uri)
                    }
                }
            }
            crop.reset()
            panel.addView(bar,-1,px(58))
            val flags=if(AppPrivacy.allowsOwnScreenshots(c))0 else WindowManager.LayoutParams.FLAG_SECURE
            val params=WindowManager.LayoutParams(-1,-1,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                flags,PixelFormat.OPAQUE).apply{title="SnapPlus Region";softInputMode=WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING}
            root=panel
            wm.addView(panel,params)
            panel.requestFocus()
            bar.translationY=px(18).toFloat()
            bar.animate().translationY(0f).setDuration(230).start()
        }
    }

    /** Bounds live in source pixels. Fitting the frame or rotating does not move the selection. */
    internal class Selection(c:Context,val frame:Bitmap,val update:(Rect?)->Unit):View(c){
        val d=resources.displayMetrics.density
        val bounds=RectF()
        val box=RectF()
        val initial=RectF()
        val brush=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        var downX=0f;var downY=0f
        var edge=0
        var ratio=1f
        fun selected():Rect?{
            if(box.width()<2 || box.height()<2)return null
            return Rect(floor(box.left).toInt(),floor(box.top).toInt(),
                ceil(box.right).toInt().coerceAtMost(frame.width),ceil(box.bottom).toInt().coerceAtMost(frame.height))
        }
        fun reset(){box.setEmpty();update(null);invalidate()}
        override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){
            ratio=min(w.toFloat()/frame.width,h.toFloat()/frame.height).coerceAtLeast(.0001f)
            val x=(w-frame.width*ratio)/2;val y=(h-frame.height*ratio)/2
            bounds.set(x,y,w-x,h-y)
        }
        override fun onDraw(canvas:Canvas){
            brush.style=Paint.Style.FILL
            brush.color=Color.WHITE
            canvas.drawBitmap(frame,null,bounds,brush)
            if(box.isEmpty)return
            val area=RectF(bounds.left+box.left*ratio,bounds.top+box.top*ratio,
                bounds.left+box.right*ratio,bounds.top+box.bottom*ratio)
            canvas.save();canvas.clipOutRect(area);canvas.drawColor(0x99040810.toInt());canvas.restore()
            brush.color=0xff0b83ff.toInt();brush.style=Paint.Style.STROKE;brush.strokeWidth=2*d
            canvas.drawRect(area,brush)
            brush.style=Paint.Style.FILL
            for(x in floatArrayOf(area.left,area.right))for(y in floatArrayOf(area.top,area.bottom)){
                brush.color=0xff0b83ff.toInt();canvas.drawCircle(x,y,7*d,brush)
                brush.color=Color.WHITE;canvas.drawCircle(x,y,4.5f*d,brush)
            }
        }
        private var multi=false
        private val pinch=ScaleGestureDetector(c,object:ScaleGestureDetector.SimpleOnScaleGestureListener(){
            override fun onScale(detector:ScaleGestureDetector):Boolean{
                if(box.isEmpty)return false
                val factor=detector.scaleFactor.coerceIn(.6f,1.6f)
                val w=(box.width()/factor).coerceIn(min(12f,frame.width.toFloat()),frame.width.toFloat())
                val h=(box.height()/factor).coerceIn(min(12f,frame.height.toFloat()),frame.height.toFloat())
                val u=((detector.focusX-bounds.left)/ratio-box.left).div(box.width()).coerceIn(0f,1f)
                val v=((detector.focusY-bounds.top)/ratio-box.top).div(box.height()).coerceIn(0f,1f)
                val l=(box.left+(box.width()-w)*u).coerceIn(0f,frame.width-w)
                val t=(box.top+(box.height()-h)*v).coerceIn(0f,frame.height-h)
                box.set(l,t,l+w,t+h);update(selected());invalidate()
                return true
            }
        }).apply{isQuickScaleEnabled=false}
        override fun onTouchEvent(e:MotionEvent):Boolean{
            if(!isEnabled)return true
            if(e.actionMasked==MotionEvent.ACTION_DOWN)multi=false
            if(e.pointerCount>1)multi=true
            pinch.onTouchEvent(e)
            if(multi)return true
            val x=((e.x-bounds.left)/ratio).coerceIn(0f,frame.width.toFloat())
            val y=((e.y-bounds.top)/ratio).coerceIn(0f,frame.height.toFloat())
            when(e.actionMasked){
                MotionEvent.ACTION_DOWN->{
                    initial.set(box);downX=x;downY=y;edge=0
                    val slop=17*d/ratio
                    if(!box.isEmpty && x in box.left-slop..box.right+slop && y in box.top-slop..box.bottom+slop){
                        edge=when{
                            abs(x-box.left)<=slop && x<box.centerX()->1
                            abs(x-box.right)<=slop->2
                            else->0
                        }
                        edge+=when{
                            abs(y-box.top)<=slop && y<box.centerY()->4
                            abs(y-box.bottom)<=slop->8
                            else->0
                        }
                        if(edge==0 && box.contains(x,y))edge=16
                    }
                }
                MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP->{
                    when(edge){
                        0 -> box.set(min(x,downX),min(y,downY),max(x,downX),max(y,downY))
                        16 -> {
                            box.set(initial)
                            box.offset((x-downX).coerceIn(-initial.left,frame.width-initial.right),
                                (y-downY).coerceIn(-initial.top,frame.height-initial.bottom))
                        }
                        else -> {
                            box.set(initial)
                            if(edge and 1!=0)box.left=min(x,box.right-2)
                            if(edge and 2!=0)box.right=max(x,box.left+2)
                            if(edge and 4!=0)box.top=min(y,box.bottom-2)
                            if(edge and 8!=0)box.bottom=max(y,box.top+2)
                        }
                    }
                    if(e.actionMasked==MotionEvent.ACTION_UP && selected()==null)box.set(initial)
                    update(selected());invalidate()
                }
                MotionEvent.ACTION_CANCEL->{box.set(initial);update(selected());invalidate()}
            }
            return true
        }
    }
}
