package com.zeshan.securesnap

import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.widget.*
import kotlinx.coroutines.*
import android.net.Uri
import kotlin.math.*

/** A visible, user-started session samples only after an outside touch or a manual retry. */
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
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT).apply{gravity=Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL;y=px(2);title="SnapPlus Long"}
        fun round(color:Int)=GradientDrawable().apply{setColor(color);cornerRadius=px(22).toFloat()}
        val root=LinearLayout(c).apply{
            orientation=LinearLayout.VERTICAL;setPadding(px(5),0,px(5),px(3))
            background=round(panel).apply{setStroke(px(1),0x32667392)}
            elevation=px(9).toFloat()
        }
        val status=TextView(c).apply{
            setTextColor(ink);gravity=Gravity.CENTER;textSize=12f;maxLines=1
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
            bar.addView(btn,LinearLayout.LayoutParams(0,px(38),1f).apply{setMargins(px(2),0,px(2),0)})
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
            status.text=message?:if(book.count<=1)"逐次上滑半屏 · 停稳自动拼接" else
                "已拼 ${book.count} 屏 · ${book.height} px · 自动拼接"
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
                    if(!closed){root.alpha=1f;root.visibility=if(picker==null)View.VISIBLE else View.INVISIBLE;render(msg)}
                }
            }
        }
        private var sourceApp:String?=null
        private var pending:Job?=null
        private var confirmUntil=0L
        private var automated=true
        private fun afterTouch(){
            if(closed || picker!=null || committing || !automated || book.count==0)return
            pending?.cancel()
            pending=scope.launch {
                delay(460)
                job?.join()
                if(!closed && !busy && picker==null && automated)sample()
            }
        }
        private fun sample(){
            runStep("正在核对画面…"){
                check(c.getSystemService(android.os.PowerManager::class.java).isInteractive &&
                    !c.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked){"请解锁后重试"}
                val owner=SnapClient.scrollOwner(c)
                if(sourceApp==null)sourceApp=owner
                check(owner==sourceApp){"已切换应用，请回原页面再继续"}
                val loc=IntArray(2)
                root.getLocationOnScreen(loc)
                val hide=book.covers(loc[1],loc[1]+root.height,wm.currentWindowMetrics.bounds.height())
                suspend fun grab():Bitmap{
                    if(hide){root.alpha=0f;delay(55)}
                    return try{frame()}finally{root.alpha=1f}
                }
                var last:Stripe?=null
                repeat(3){
                    val shot=grab()
                    try{
                        val sig=withContext(Dispatchers.Default){book.sample(shot)}
                        if(book.unchanged(sig))return@runStep
                        if(last?.similar(sig)==true){
                            check(SnapClient.scrollOwner(c)==sourceApp){"页面发生变化，请回原页面"}
                            withContext(Dispatchers.Default){book.append(shot)}
                            return@runStep
                        }
                        last=sig
                    }finally{shot.recycle()}
                    delay(125)
                }
                error("画面仍在变化，停稳后点补接")
            }
        }
        private fun review(){
            pending?.cancel()
            runStep("正在生成预览…"){
                val img=withContext(Dispatchers.IO){book.render(true)}
                if(closed)return@runStep
                val sheet=LinearLayout(c).apply{
                    orientation=LinearLayout.VERTICAL;setBackgroundColor(panel)
                    setPadding(px(8),px(8),px(8),px(12));isFocusableInTouchMode=true
                }
                val info=TextView(c).apply{textSize=14f;gravity=Gravity.CENTER;setTextColor(ink)}
                sheet.addView(info,-1,px(60))
                val crop=RegionPin.Selection(c,img){r->
                    if(r!=null)info.text="贴图范围 ${r.top.toLong()*book.height/img.height} – ${r.bottom.toLong()*book.height/img.height} px\n拖动上下边界 · 图库保留完整长图"
                }
                fun reset(){
                    crop.box.set(0f,0f,img.width.toFloat(),img.height.toFloat())
                    crop.update(crop.selected());crop.invalidate()
                }
                reset()
                sheet.addView(crop,LinearLayout.LayoutParams(-1,0,1f))
                val actions=LinearLayout(c)
                fun option(name:String,action:()->Unit){
                    actions.addView(TextView(c).apply{
                        text=name;gravity=Gravity.CENTER;textSize=14f;setTextColor(ink);background=round(accent)
                        setOnClickListener{if(!busy)action()}
                    },LinearLayout.LayoutParams(0,-1,1f).apply{setMargins(px(2),0,px(2),0)})
                }
                fun back(){dismissPicker();root.visibility=View.VISIBLE;render()}
                sheet.setOnKeyListener{_,key,e->
                    if(key!=KeyEvent.KEYCODE_BACK)false else{if(e.action==KeyEvent.ACTION_UP && !busy)back();true}
                }
                fun save(pin:Boolean){
                    val r=crop.selected()?:return
                    val range=r.top.toFloat()/img.height to r.bottom.toFloat()/img.height
                    info.text="正在保存长图…"
                    runStep("保存中"){
                        committing=true
                        try{
                            val uri=withContext(Dispatchers.IO+NonCancellable){book.finish()}
                            if(!closed){
                                end()
                                if(pin)PicturePin.pin(c,uri,range)
                                else SnapNotifier.show(c,SnapClient.SnapResult("长截屏已保存",uri))
                            }
                        }catch(e:Throwable){
                            info.text="未保存，请检查存储空间或返回撤回一屏";throw e
                        }
                    }
                }
                option("继续"){back()};option("还原"){reset()}
                option("存全图"){save(false)};option("存并贴图"){save(true)}
                sheet.addView(actions,-1,px(48))
                val window=WindowManager.LayoutParams(-1,-1,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_SECURE,PixelFormat.OPAQUE).apply{title="SnapPlus Long Review"}
                wm.addView(sheet,window);picker=sheet;sheet.requestFocus()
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
            root.addView(status,LinearLayout.LayoutParams(-1,px(26)))
            root.addView(bar,LinearLayout.LayoutParams(-1,px(38)))
            action("取消"){
                val now=android.os.SystemClock.elapsedRealtime()
                if(book.count>1 && now>confirmUntil){confirmUntil=now+3500;render("再次点取消将放弃拼接，首图保留")}
                else{end();Toast.makeText(c,"已取消，首图已保留",Toast.LENGTH_SHORT).show()}
            }
            action("撤销"){pending?.cancel();book.undo();render("已撤销 · 请滑回上次保留的位置")}
            action("补接"){pending?.cancel();sample()}
            action("完成"){review()}
            root.setOnTouchListener{_,event->
                if(event.actionMasked==MotionEvent.ACTION_OUTSIDE)afterTouch()
                false
            }
            place()
            wm.addView(root,params)
            SnapClient.cancelSnapLater()
            OrbService.visible(false)
            PicturePin.hideForShot()
            root.translationY=px(22).toFloat();root.alpha=0f
            root.animate().alpha(1f).translationY(0f).setDuration(220).start()
            runStep("正在读取首图…"){
                root.visibility=View.INVISIBLE
                try{
                    sourceApp=SnapClient.scrollOwner(c)
                    val first=withContext(Dispatchers.IO){Pictures.open(c,original)}
                    choose(first)
                }catch(e:Throwable){
                    if(!closed){end();Toast.makeText(c,if(e is IllegalStateException)e.message else "无法打开选区，首图已保留",Toast.LENGTH_SHORT).show()}
                    if(e is CancellationException)throw e
                }
            }
        }
        var picker:View?=null
        fun dismissPicker(){
            picker?.let{runCatching{wm.removeViewImmediate(it)}}
            picker=null
        }
        fun choose(first:Bitmap){
            val sheet=LinearLayout(c).apply{
                orientation=LinearLayout.VERTICAL
                setBackgroundColor(0xff11151d.toInt())
                setPadding(px(8),px(4),px(8),px(8))
                isFocusableInTouchMode=true
                setOnKeyListener{_,key,event->
                    if(key!=KeyEvent.KEYCODE_BACK) false else {
                        if(event.action==KeyEvent.ACTION_UP && !busy)end()
                        true
                    }
                }
            }
            val hint=TextView(c).apply{
                gravity=Gravity.CENTER;textSize=14f;setTextColor(Color.WHITE)
            }
            sheet.addView(hint,-1,px(58))
            val crop=RegionPin.Selection(c,first){r->
                hint.text="拖动边框，只保留滚动内容，避开标题和输入栏\n"+
                    (r?.let{"选区 ${it.width()} × ${it.height()} px"}?:"请重新选择范围")
                root.removeCallbacks(idle)
                root.postDelayed(idle,180000)
            }
            sheet.addView(crop,LinearLayout.LayoutParams(-1,0,1f))
            val controls=LinearLayout(c)
            fun option(title:String,action:()->Unit){
                controls.addView(TextView(c).apply{
                    text=title;gravity=Gravity.CENTER;textSize=15f
                    setTextColor(Color.WHITE)
                    background=round(if(title=="开始拼接")0xff097aef.toInt() else 0xff303744.toInt())
                    setOnClickListener{if(!busy)action()}
                },LinearLayout.LayoutParams(0,px(46),1f).apply{setMargins(px(3),0,px(3),0)})
            }
            fun chooseArea(top:Float,bottom:Float){
                crop.box.set(0f,first.height*top,first.width.toFloat(),first.height*bottom)
                crop.update(crop.selected());crop.invalidate()
            }
            option("取消"){end()}
            option("全屏"){chooseArea(0f,1f)}
            option("开始拼接"){
                val rect=crop.selected()
                if(rect==null || rect.width()<60 || rect.height()<200){
                    hint.text="选区过小，请扩大到至少 60 × 200 像素"
                }else runStep("准备首屏…"){
                    hint.text="正在准备首屏…"
                    crop.isEnabled=false
                    try{
                        withContext(Dispatchers.IO){book.start(first,rect)}
                        dismissPicker()
                    }finally{
                        if(!closed && picker!=null){
                            hint.text="无法准备首屏，请重试或取消"
                            crop.isEnabled=true
                        }
                    }
                }
            }
            sheet.addView(controls,-1,px(46))
            chooseArea(.11f,.93f)
            val flags=if(AppPrivacy.allowsOwnScreenshots(c))0 else WindowManager.LayoutParams.FLAG_SECURE
            val window=WindowManager.LayoutParams(-1,-1,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                flags,PixelFormat.OPAQUE).apply{title="SnapPlus Scroll Area"}
            wm.addView(sheet,window)
            picker=sheet
            sheet.requestFocus()
        }
        fun end(){
            if(closed)return
            closed=true
            pending?.cancel()
            dismissPicker()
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
