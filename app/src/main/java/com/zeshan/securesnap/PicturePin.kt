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

/** One temporary preview and up to six independent pins. No photo library queries. */
object PicturePin {
    private val ui=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var preview: FloatingPicture?=null
    private val pinned=mutableListOf<FloatingPicture>()
    private var sequence=0
    private fun arrange(){
        val dock=pinned.filter{it.number>0}.sortedBy{it.number}
        if(dock.isEmpty())sequence=0
        dock.forEachIndexed{i,item->item.slot=i;item.layout()}
    }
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
                else {preview?.layout();pinned.toList().forEach{it.layout()};LongScroll.reposition()}
            }
        }, IntentFilter(Intent.ACTION_SCREEN_OFF).apply {addAction(Intent.ACTION_CONFIGURATION_CHANGED)},ContextCompat.RECEIVER_NOT_EXPORTED)
    }
    fun updateActions(){ preview?.buttons();pinned.forEach{it.buttons()} }
    fun clear(){
        RegionPin.cancel()
        LongScroll.cancel()
        epoch++
        previewJob?.cancel();pinJob?.cancel()
        preview?.close(); pinned.toList().forEach{it.close()}
    }
    fun remove(uri:Uri){
        preview?.takeIf{it.uri==uri}?.close()
        pinned.filter{it.uri==uri}.forEach{it.close()}
    }
    fun hideForShot():Boolean {
        hidden=true
        previewJob?.cancel()
        val had=preview!=null || pinned.isNotEmpty()
        preview?.close()
        pinned.forEach{it.show(false)}
        return had
    }
    fun restore(){hidden=false;pinned.forEach{it.show(true)}}
    fun auto(c:Context,uri:Uri){
        if(PlusPrefs.prefs(c).getBoolean("preview",true) && Settings.canDrawOverlays(c)) show(c,uri,false)
    }
    fun pin(c:Context,uri:Uri,range:Pair<Float,Float>?=null){
        if(!Settings.canDrawOverlays(c)){
            Toast.makeText(c,"请先允许 SnapPlus 显示悬浮窗，然后再点贴图",Toast.LENGTH_LONG).show()
            runCatching{c.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+c.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))}
            return
        }
        show(c,uri,true,range)
    }
    private fun show(context:Context,uri:Uri,keep:Boolean,range:Pair<Float,Float>?=null){
        val c=context.applicationContext
        setup(c)
        val now=epoch
        val job=ui.launch(start=CoroutineStart.LAZY){
            val bitmap=withContext(Dispatchers.IO){
                runCatching {
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver,uri)){ decoder,info,_ ->
                        val w=info.size.width;val h=info.size.height
                        val scale=minOf(1f,7600f/max(w,h),sqrt(4000000f/w/h))
                        decoder.setTargetSize((w*scale).roundToInt().coerceAtLeast(1),(h*scale).roundToInt().coerceAtLeast(1))
                    }
                }.getOrNull()
            }
            if(now!=epoch || !Settings.canDrawOverlays(c) || c.getSystemService(KeyguardManager::class.java).isKeyguardLocked ||
                !c.getSystemService(PowerManager::class.java).isInteractive)return@launch
            if(bitmap==null){if(keep)Toast.makeText(c,"无法读取图片",Toast.LENGTH_SHORT).show();return@launch}
            if(keep && pinned.size>=6){
                Toast.makeText(c,"最多同时贴 6 张，请先关闭一张",Toast.LENGTH_SHORT).show()
                return@launch
            }
            if(!keep)preview?.close()
            val item=FloatingPicture(c,uri,bitmap,keep)
            range?.let{
                val top=(bitmap.height*it.first).toInt().coerceIn(0,bitmap.height-1)
                item.clip.set(0,top,bitmap.width,(bitmap.height*it.second).roundToInt().coerceIn(top+1,bitmap.height))
                item.reading=true;item.vh=item.px(380)
            }
            if(keep)pinned.add(item) else preview=item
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
        fun px(n:Int)=(n*dp).roundToInt()
        val flags=WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        fun params()=WindowManager.LayoutParams(-2,-2,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,PixelFormat.TRANSLUCENT).apply {gravity=Gravity.LEFT or Gravity.TOP;title="SnapPlus Pin"}
        val lp=params()
        val dark=c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK==Configuration.UI_MODE_NIGHT_YES
        val bg=if(dark)0xff232631.toInt() else 0xfffafbff.toInt()
        val ink=if(dark)Color.WHITE else 0xff192339.toInt()
        fun pill(color:Int,r:Int=16)=GradientDrawable().apply{setColor(color);cornerRadius=px(r).toFloat()}
        val root=FrameLayout(c).apply {background=pill(0x01000000);clipToOutline=true}
        fun label(title:String)=TextView(c).apply{
            text=title;setTextColor(ink);textSize=14f;gravity=Gravity.CENTER
            background=android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x22438afa),null,pill(bg))
        }
        val handle=FrameLayout(c).apply{
            contentDescription="拖动移动，点按打开菜单"
            addView(label("• • •").apply{
                background=pill(0x9921242a.toInt(),9);setTextColor(Color.WHITE);textSize=10f
            },FrameLayout.LayoutParams(px(38),px(16),Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply{topMargin=px(3)})
        }
        private var gripArmed=false
        private var menuOpen=false
        private var lastOutside=0L
        private val menu:PinMenu=PinMenu(c,ink,if(dark)bg else Color.WHITE){
            lastOutside=SystemClock.uptimeMillis()
            hideMenu()
        }
        val restore=label("接管").apply{background=pill(bg);setOnClickListener{passthrough(false)}}
        val badge=label("").apply{setTextColor(Color.WHITE);background=pill(0xee244c9d.toInt());visibility=View.GONE}
        val hint=label("").apply{setTextColor(Color.WHITE);background=pill(0xdc14243c.toInt());visibility=View.GONE}
        var number=0
        var slot=0
        var right=false
        var locked=false
        var mini=false
        var closed=false
        var through=false
        var opacity=1f
        var sw=0;var sh=0
        var w=px(if(keep)232 else 150)
        var vh=px(if(keep)350 else 186)
        var savedWidth=0
        var first=true
        var clip=Rect(0,0,bmp.width,bmp.height)
        var reading=bmp.height>bmp.width*2.25f
        var overview=false
        var zoom=1f
        var fx=.5f;var fy=0f
        var crop:View?=null
        val timeout=Runnable{if(!keep)close()}
        fun timer(){
            root.removeCallbacks(timeout)
            if(!keep && !menuOpen && crop==null)root.postDelayed(timeout,7000)
        }
        fun close(){
            if(closed)return
            closed=true
            hideMenu();endInk();root.animate().cancel()
            root.removeCallbacks(timeout)
            if(preview===this)preview=null
            pinned.remove(this)
            runCatching{wm.removeViewImmediate(root)}
            if(restore.isAttachedToWindow)runCatching{wm.removeViewImmediate(restore)}
            if(number!=0)arrange()
        }
        fun promote():Boolean{
            if(keep)return true
            if(pinned.size>=6){Toast.makeText(c,"已贴 6 张，请先关闭一张",Toast.LENGTH_SHORT).show();timer();return false}
            preview=null;keep=true;pinned.add(this)
            root.removeCallbacks(timeout)
            return true
        }
        fun show(value:Boolean){
            if(!value)hideMenu()
            root.visibility=if(value)View.VISIBLE else View.INVISIBLE
            restore.visibility=root.visibility
            tools?.visibility=root.visibility
        }
        fun passthrough(on:Boolean){
            if(on && !promote())return
            if(on){
                val p=params().apply{width=px(62);height=px(40);x=lp.x;y=lp.y}
                if(runCatching{wm.addView(restore,p)}.isFailure)return
            }else if(restore.isAttachedToWindow)runCatching{wm.removeViewImmediate(restore)}
            through=on
            lp.flags=if(on)flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else flags
            layout()
        }
        val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val drawn=RectF()
        val image=object:View(c){
            override fun onDraw(canvas:Canvas){
                val x=width.toFloat();val y=height.toFloat()
                paint.color=Color.WHITE
                val fit=min(x/clip.width(),y/clip.height())
                val scale=if(reading && !overview && !mini)x/clip.width()*zoom else fit
                val ww=scale*clip.width();val hh=scale*clip.height()
                fun start(view:Float,total:Float,f:Float)=if(total<=view)(view-total)/2 else
                    (view/2-total*f).coerceIn(view-total,0f)
                val l=start(x,ww,fx);val t=start(y,hh,fy)
                drawn.set(l,t,l+ww,t+hh)
                canvas.drawBitmap(bmp,clip,drawn,paint)
                marks.draw(canvas,drawn,clip)
                if(mini || !keep || tools!=null || through)return
                if(reading && !overview && hh>y){
                    paint.color=0xaf2075ed.toInt()
                    val len=max(px(22).toFloat(),y*y/hh)
                    val top=(y-len)*(-t)/(hh-y)
                    canvas.drawRoundRect(x-px(7),top,x-px(3),top+len,3*dp,3*dp,paint)
                }
                // A low-contrast keyline keeps the grip legible on both light and dark pictures.
                val half=min(x/6,48*dp)
                val cy=y-min(6*dp,y*.14f)
                paint.color=0xaaffffff.toInt()
                canvas.drawRoundRect(x/2-half-dp,cy-2.6f*dp,x/2+half+dp,cy+2.6f*dp,3*dp,3*dp,paint)
                paint.color=if(gripArmed)0xffff3838.toInt() else 0xff88898c.toInt()
                canvas.drawRoundRect(x/2-half,cy-1.7f*dp,x/2+half,cy+1.7f*dp,2*dp,2*dp,paint)
                paint.color=Color.WHITE
            }
        }
        fun animate(){
            root.animate().cancel()
            root.scaleX=.86f;root.scaleY=.86f
            root.animate().scaleX(1f).scaleY(1f).setDuration(220)
                .setInterpolator(android.view.animation.OvershootInterpolator(.85f)).start()
        }
        fun layout(){
            if(closed)return
            val m=wm.currentWindowMetrics
            val safe=m.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            sw=max(1,m.bounds.width()-safe.left-safe.right)
            sh=max(1,m.bounds.height()-safe.top-safe.bottom)
            val ratio=clip.height().toFloat()/clip.width()
            val maxW=if(reading)sw else min(sw,(sh/ratio).toInt()).coerceAtLeast(1)
            w=w.coerceIn(min(maxW,px(60)),maxW)
            vh=vh.coerceIn(min(sh,px(116)),sh)
            var ww=w
            var hh=if(reading)vh else (w*ratio).roundToInt().coerceAtLeast(1)
            if(first){
                first=false
                if(!keep && !reading && hh>sh/3){
                    w=(sh/3/ratio).toInt().coerceAtLeast(1);ww=w;hh=sh/3
                }
                lp.x=px(12+max(0,pinned.size-1)*14)
                lp.y=if(keep)px(48+max(0,pinned.size-1)*26) else sh-hh-px(34)
            }
            when{
                number>0->{
                    ww=px(36);hh=min(px(46),sh/6).coerceAtLeast(1)
                    lp.x=if(right)sw-ww else 0;lp.y=slot*hh+max(0,(sh-6*hh)/2)
                }
                mini->{
                    ww=px(82);hh=if(reading)px(97) else (ww*ratio).roundToInt().coerceAtLeast(1)
                    if(hh>px(120)){hh=px(120);ww=max(1,(hh/ratio).toInt())}
                }
                crop!=null->{ww=sw;hh=sh}
            }
            lp.width=min(sw,ww);lp.height=min(sh,hh)
            lp.x=lp.x.coerceIn(0,sw-lp.width);lp.y=lp.y.coerceIn(0,sh-lp.height)
            lp.alpha=when{through->min(.65f,opacity);number!=0 || tools!=null || crop!=null->1f;else->opacity}
            handle.visibility=if(mini || number>0 || crop!=null || tools!=null || through)View.GONE else View.VISIBLE
            badge.visibility=if(number>0)View.VISIBLE else View.GONE
            image.visibility=if(number!=0 || crop!=null)View.INVISIBLE else View.VISIBLE
            image.invalidate()
            if(root.isAttachedToWindow)runCatching{wm.updateViewLayout(root,lp)}.onFailure{close()}
            if(tools!=null)placeInk()
        }
        fun dock(toRight:Boolean){
            if(!promote())return
            right=toRight;number=++sequence;badge.text=number.toString()
            arrange();animate()
        }
        fun expand(){
            if(number>0){number=0;arrange()}
            mini=false;layout();animate()
        }
        fun toggle(){
            if(reading){overview=!overview}
            else if(savedWidth!=0){w=savedWidth;savedWidth=0}
            else {savedWidth=w;w=sw}
            layout();animate()
        }
        private enum class Page { HOME, TOOLS, EXTRA, ALPHA }
        private var returnPage=Page.HOME
        private var page=Page.HOME
        private fun hideMenu(){
            if(!menuOpen)return
            menuOpen=false
            menu.animate().cancel()
            runCatching{wm.removeViewImmediate(menu)}
            if(!closed)timer()
        }
        private fun openMenu(target:Page=Page.HOME){
            if(closed)return
            root.removeCallbacks(timeout)
            page=target
            buttons()
            val mw=min(sw,px(176))
            menu.measure(View.MeasureSpec.makeMeasureSpec(mw,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(sh,View.MeasureSpec.AT_MOST))
            val mh=menu.measuredHeight
            val p=params().apply{
                title="SnapPlus Pin Menu"
                flags=flags or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                width=mw;height=mh
                x=(lp.x+(lp.width-width)/2).coerceIn(0,sw-width)
                y=(lp.y+px(6)).coerceIn(0,sh-height)
            }
            runCatching{
                if(menuOpen)wm.updateViewLayout(menu,p)
                else{
                    wm.addView(menu,p)
                    menuOpen=true
                    menu.pivotX=mw/2f;menu.pivotY=0f
                    menu.alpha=0f;menu.scaleX=.9f;menu.scaleY=.9f
                    menu.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(155)
                        .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
                }
            }.onFailure{hideMenu();timer()}
        }
        private val marks=PinInk(bmp.width,bmp.height)
        private var tools:LinearLayout?=null
        private var saving=false
        private fun endInk(){
            tools?.let{runCatching{wm.removeViewImmediate(it)}}
            tools=null
            if(!closed)layout()
        }
        private fun placeInk(){
            val strip=tools?:return
            val p=params().apply{
                title="SnapPlus Markup"
                width=min(sw,px(308));height=px(46)
                x=(lp.x+(lp.width-width)/2).coerceIn(0,sw-width)
                val bottom=lp.y+lp.height+px(5)
                y=if(bottom+height<=sh)bottom else max(0,lp.y-height-px(5))
            }
            runCatching{
                if(strip.isAttachedToWindow)wm.updateViewLayout(strip,p) else wm.addView(strip,p)
            }.onFailure{tools=null;Toast.makeText(c,"无法打开标注工具",Toast.LENGTH_SHORT).show()}
        }
        private fun beginInk(){
            val strip=LinearLayout(c).apply{
                background=pill(if(dark)0xff303035.toInt() else Color.WHITE,23)
                setPadding(px(5),0,px(5),0)
            }
            fun action(text:String,weight:Float=1f,click:TextView.()->Unit){
                strip.addView(label(text).apply{
                    textSize=13f;setOnClickListener{click();image.invalidate()}
                },LinearLayout.LayoutParams(0,-1,weight))
            }
            fun TextView.swatch(){
                val dot=GradientDrawable().apply{
                    shape=GradientDrawable.OVAL;setSize(px(21),px(21))
                    setColor(marks.color);setStroke(px(1),0x55777777)
                }
                foreground=dot;foregroundGravity=Gravity.CENTER;contentDescription="切换画笔颜色"
            }
            action(""){marks.cycle();swatch()}
            (strip.getChildAt(0) as TextView).swatch()
            action("撤销"){marks.undo()}
            action("清空"){marks.clear()}
            action("存副本",1.35f){
                if(saving)return@action
                val task=marks.snapshot(c,uri,clip)
                if(task==null){Toast.makeText(c,"请先在图上标注",Toast.LENGTH_SHORT).show();return@action}
                val where=CaptureStore.locationLabel(c)
                saving=true;text="保存中"
                ui.launch{
                    val ok=withContext(Dispatchers.IO){runCatching{task()}.isSuccess}
                    saving=false;text="存副本"
                    Toast.makeText(c,if(ok)"标注副本已保存到$where" else "保存失败，原图未改动",Toast.LENGTH_SHORT).show()
                }
            }
            action("完成"){endInk()}
            tools=strip
            layout()
        }
        fun resetView(){
            reading=clip.height()>clip.width()*2.25f;overview=false;fx=.5f;fy=0f;zoom=1f;savedWidth=0
        }
        fun edit(){
            if(!promote())return
            val x=lp.x;val y=lp.y
            val box=RegionPin.Selection(c,bmp){}
            box.box.set(clip)
            val panel=LinearLayout(c).apply{orientation=LinearLayout.VERTICAL;setBackgroundColor(bg)}
            panel.addView(box,LinearLayout.LayoutParams(-1,0,1f))
            val strip=LinearLayout(c)
            fun done(apply:Boolean){
                if(apply){clip=box.selected()?:return;resetView()}
                root.removeView(panel);crop=null;lp.x=x;lp.y=y;layout()
            }
            for(title in listOf("取消","选取全图","完成"))strip.addView(label(title).apply{
                setOnClickListener{when(title){
                    "选取全图"->{box.box.set(0f,0f,bmp.width.toFloat(),bmp.height.toFloat());box.invalidate()}
                    else->done(title=="完成")
                }}
            },LinearLayout.LayoutParams(0,-1,1f))
            panel.addView(strip,-1,px(50));crop=panel;root.addView(panel,-1,-1);layout()
        }
        fun buttons(){
            menu.reset()
            fun row(icon:PinGlyph,name:String,work:()->Unit){
                menu.row(icon,name){
                    hideMenu()
                    runCatching{work()}.onFailure{Toast.makeText(c,"操作失败，请重试",Toast.LENGTH_SHORT).show()}
                }
            }
            fun back(to:Page){menu.row(PinGlyph.BACK,"返回"){openMenu(to)}}
            fun quick(){
                val external=uri.pathSegments.firstOrNull() in listOf("picker","shared_pins","document") ||
                    (uri.authority!=c.packageName+".files" && uri.authority!="media")
                for(action in QuickAction.get(c)){
                    if((action==QuickAction.PIN && keep) || (action==QuickAction.LONG && external))continue
                    val icon=when(action){
                        QuickAction.PIN->PinGlyph.PIN
                        QuickAction.ZOOM->PinGlyph.FIT
                        QuickAction.REGION->PinGlyph.CROP
                        QuickAction.LONG->PinGlyph.LONG
                        QuickAction.SHARE->PinGlyph.SHARE
                        QuickAction.EDIT->PinGlyph.EDIT
                        QuickAction.SAVE->PinGlyph.SAVE
                        QuickAction.MORE->PinGlyph.PHOTO
                    }
                    row(icon,if(action==QuickAction.MORE)"图片工具" else action.title){
                        when(action){
                            QuickAction.PIN->{promote();layout()}
                            QuickAction.ZOOM->if(promote())toggle()
                            QuickAction.REGION->RegionPin.start(c,uri)
                            QuickAction.LONG->if(LongScroll.begin(c,uri))close()
                            QuickAction.SHARE->{sharePicture(c,uri);if(!keep)close()}
                            else->{StudioActivity.open(c,uri,action);close()}
                        }
                    }
                }
            }
            val first=pinItems(c)
            val rest=PinAction.entries.filterNot{it in first}
            fun item(a:PinAction){
                if(a==PinAction.LONG && (uri.pathSegments.firstOrNull() in listOf("picker","shared_pins","document") ||
                    (uri.authority!=c.packageName+".files" && uri.authority!="media")))return
                if(a==PinAction.OPACITY){
                    menu.row(a.icon,a.title){returnPage=page;openMenu(Page.ALPHA)}
                    return
                }
                val name=when{
                    a==PinAction.LOCK && locked->"解锁位置"
                    a==PinAction.READ && reading->"普通贴图"
                    a==PinAction.FIT && reading->if(overview)"返回阅读" else "查看全图"
                    a==PinAction.FIT && savedWidth!=0->"还原大小"
                    else->a.title
                }
                row(if(a==PinAction.LOCK && locked)PinGlyph.UNLOCK else a.icon,name){
                    if(a!=PinAction.CLOSE && !promote())return@row
                    when(a){
                        PinAction.FIT->toggle()
                        PinAction.MINI->{mini=true;layout();animate()}
                        PinAction.CLOSE->close()
                        PinAction.DRAW->beginInk()
                        PinAction.CROP->edit()
                        PinAction.READ->{reading=!reading;overview=false;layout()}
                        PinAction.DOCK->dock(lp.x+w/2>sw/2)
                        PinAction.LOCK->locked=!locked
                        PinAction.TOUCH->passthrough(true)
                        PinAction.RESET->{clip.set(0,0,bmp.width,bmp.height);resetView();layout()}
                        PinAction.SHARE->sharePicture(c,uri)
                        PinAction.REGION->RegionPin.start(c,uri)
                        PinAction.LONG->if(LongScroll.begin(c,uri))close()
                        PinAction.TOOLS,PinAction.EDIT,PinAction.SAVE->{
                            val action=when(a){
                                PinAction.EDIT->QuickAction.EDIT
                                PinAction.SAVE->QuickAction.SAVE
                                else->QuickAction.MORE
                            }
                            StudioActivity.open(c,uri,action)
                        }
                        PinAction.OPACITY->Unit
                    }
                }
            }
            when(page){
                Page.HOME->{
                    if(keep)first.forEachIndexed{i,a->
                        if(i>0 && a==PinAction.OPACITY)menu.separator()
                        item(a)
                    }else{
                        quick()
                        row(PinGlyph.CLOSE,"关闭"){close()}
                        menu.separator()
                    }
                    if(rest.isNotEmpty() || !keep)menu.row(PinGlyph.MORE,"更多操作"){
                        if(promote()){layout();openMenu(Page.TOOLS)}
                    }
                }
                Page.ALPHA->{
                    menu.opacity(opacity){opacity=it;layout()}
                    menu.separator()
                    back(returnPage)
                }
                Page.TOOLS->{
                    back(Page.HOME)
                    rest.take(5).forEach(::item)
                    if(rest.size>5)menu.row(PinGlyph.MORE,"其他工具"){openMenu(Page.EXTRA)}
                }
                Page.EXTRA->{
                    back(Page.TOOLS)
                    rest.drop(5).forEach(::item)
                }
            }
        }
        private var tapTime=0L
        private var tapX=0f;private var tapY=0f
        private fun tap(x:Float,y:Float){
            if(!keep){promote();layout();return}
            val now=SystemClock.uptimeMillis()
            if(now-tapTime<=ViewConfiguration.getDoubleTapTimeout() && hypot(x-tapX,y-tapY)<px(42)){
                tapTime=0;toggle()
            }else{
                tapTime=now;tapX=x;tapY=y
                if(reading && overview && drawn.contains(x,y)){
                    fy=(y-drawn.top)/drawn.height();fx=(x-drawn.left)/drawn.width()
                    overview=false;zoom=1f;image.invalidate()
                }
            }
        }
        private enum class Touch { GRIP, IGNORE, MOVE, LEFT, RIGHT, READ, SEEK, PINCH, DOCK }
        @Suppress("ClickableViewAccessibility")
        fun attach(){
            root.addView(image,-1,-1)
            root.addView(handle,FrameLayout.LayoutParams(px(58),px(30),Gravity.TOP or Gravity.CENTER_HORIZONTAL))
            root.addView(badge,-1,-1)
            root.addView(hint,FrameLayout.LayoutParams(-1,px(32),Gravity.CENTER))
            layout()
            var mode=Touch.MOVE
            var sx=0f;var sy=0f;var xx=0;var yy=0;var ww=0;var hh=0;var ox=0f;var oy=0f
            var drag=false;var edge=0;var shrink=false;var span=1f;var base=1f
            var anchorX=0f;var anchorY=0f
            val slop=ViewConfiguration.get(c).scaledTouchSlop
            fun feedback(){
                hint.visibility=if(shrink || edge!=0)View.VISIBLE else View.GONE
                hint.text=if(shrink)"松手迷你" else "松手收纳"
            }
            fun contentPos(center:Float,total:Float,view:Int):Float{
                if(total<=view)return .5f
                val margin=view/(2*total)
                return center.coerceIn(margin,1-margin)
            }
            var tracker:VelocityTracker?=null
            var exiting=false
            var initialHeight=0
            var originalSavedWidth=0
            fun grip(dy:Float){
                val raw=PinSwipe.width(ww/dp,initialHeight/dp,dy/dp)
                val armed=PinSwipe.armed(raw,dy/dp,gripArmed)
                if(armed && !gripArmed)root.performHapticFeedback(HapticFeedbackConstants.GESTURE_START)
                gripArmed=armed
                val maxWidth=if(reading)sw else min(sw,(sh.toFloat()*clip.width()/clip.height()).toInt()).coerceAtLeast(1)
                val limit=if(locked)min(maxWidth,sw-xx).coerceAtLeast(1) else maxWidth
                w=(raw*dp).roundToInt().coerceIn(min(px(74),limit),limit)
                if(reading)vh=(hh*(w.toFloat()/ww)).roundToInt()
                lp.x=if(locked)xx else xx+(ww-w)/2
                lp.y=yy
                savedWidth=0
                layout()
            }
            fun dismiss(){
                exiting=true
                root.animate().translationY(-min(lp.height*.45f,px(132).toFloat()))
                    .scaleX(.23f).scaleY(.23f).alpha(0f)
                    .setInterpolator(android.view.animation.AccelerateDecelerateInterpolator()).setDuration(175)
                    .withEndAction{close()}.start()
            }
            val touch=View.OnTouchListener { v,e->
                if(exiting)return@OnTouchListener true
                if(v===image && tools!=null){
                    marks.input(e,drawn,clip,dp)
                    image.invalidate()
                    return@OnTouchListener true
                }
                if(e.actionMasked==MotionEvent.ACTION_DOWN && (menuOpen || SystemClock.uptimeMillis()-lastOutside<80)){
                    hideMenu();mode=Touch.IGNORE
                    return@OnTouchListener true
                }
                if(e.actionMasked!=MotionEvent.ACTION_DOWN && mode==Touch.IGNORE)return@OnTouchListener true
                fun sample(){
                    val raw=MotionEvent.obtain(e)
                    raw.setLocation(e.rawX,e.rawY)
                    tracker?.addMovement(raw);raw.recycle()
                }
                when(e.actionMasked){
                    MotionEvent.ACTION_DOWN->{
                        root.animate().cancel();root.scaleX=1f;root.scaleY=1f;root.translationY=0f;root.alpha=1f
                        root.removeCallbacks(timeout)
                        sx=e.rawX;sy=e.rawY;xx=lp.x;yy=lp.y;ww=w;hh=vh
                        drag=false;shrink=false;edge=0
                        ox=contentPos(fx,drawn.width(),lp.width);oy=contentPos(fy,drawn.height(),lp.height)
                        mode=when{
                            number>0->Touch.DOCK
                            v===handle || mini || !keep->Touch.MOVE
                            PinSwipe.hit(e.x/dp,e.y/dp,v.width/dp,v.height/dp)->Touch.GRIP
                            e.y>v.height-px(34) && e.x<px(36)->Touch.LEFT
                            e.y>v.height-px(34) && e.x>v.width-px(36)->Touch.RIGHT
                            reading && !overview && e.x>v.width-px(20)->Touch.SEEK
                            reading->Touch.READ
                            else->Touch.MOVE
                        }
                        if(mode==Touch.GRIP){
                            initialHeight=lp.height;originalSavedWidth=savedWidth
                            tracker=VelocityTracker.obtain();sample()
                        }
                    }
                    MotionEvent.ACTION_POINTER_DOWN->if(e.pointerCount==2 && v===image && !mini && promote()){
                        if(mode==Touch.GRIP){
                            tracker?.recycle();tracker=null;gripArmed=false;image.invalidate()
                            if(overview){mode=Touch.IGNORE;return@OnTouchListener true}
                        }
                        if(overview)return@OnTouchListener true
                        mode=Touch.PINCH;drag=true;shrink=false;edge=0;feedback()
                        span=hypot(e.x-e.getX(1),e.y-e.getY(1)).coerceAtLeast(1f)
                        val x=(e.x+e.getX(1))/2;val y=(e.y+e.getY(1))/2
                        anchorX=(x-drawn.left)/drawn.width().coerceAtLeast(1f)
                        anchorY=(y-drawn.top)/drawn.height().coerceAtLeast(1f)
                        base=zoom;ww=w;xx=lp.x;yy=lp.y
                    }
                    MotionEvent.ACTION_MOVE->{
                        val dx=e.rawX-sx;val dy=e.rawY-sy
                        if(mode==Touch.GRIP)sample()
                        if(!drag && hypot(dx,dy)>slop){
                            drag=true
                            if(mode==Touch.GRIP && !PinSwipe.vertical(dx,dy)){
                                tracker?.recycle();tracker=null
                                mode=if(reading)Touch.READ else Touch.MOVE
                            }
                        }
                        if(!drag)return@OnTouchListener true
                        when(mode){
                            Touch.IGNORE->Unit
                            Touch.GRIP->grip(dy)
                            Touch.DOCK->if(if(right)dx< -px(20) else dx>px(20))expand()
                            Touch.SEEK->{fy=(e.y/v.height).coerceIn(0f,1f);image.invalidate()}
                            Touch.READ->if(!overview){
                                fx=contentPos(ox-dx/drawn.width(),drawn.width(),lp.width)
                                fy=contentPos(oy-dy/drawn.height(),drawn.height(),lp.height)
                                image.invalidate()
                            }
                            Touch.PINCH->if(e.pointerCount==2){
                                val scale=hypot(e.x-e.getX(1),e.y-e.getY(1))/span
                                val x=(e.x+e.getX(1))/2;val y=(e.y+e.getY(1))/2
                                if(reading){
                                    zoom=(base*scale).coerceIn(1f,5f)
                                    fx=anchorX+(lp.width/2f-x)/(lp.width*zoom)
                                    fy=anchorY+(lp.height/2f-y)/(lp.width*zoom*clip.height()/clip.width())
                                    image.invalidate()
                                }else{
                                    val raw=ww*scale
                                    shrink=raw<px(if(shrink)115 else 96)
                                    w=raw.roundToInt().coerceIn(min(px(88),sw),sw)
                                    val h=w.toFloat()*clip.height()/clip.width()
                                    if(!locked){
                                        lp.x=(e.rawX-e.x+x-anchorX*w).toInt()
                                        lp.y=(e.rawY-e.y+y-anchorY*h).toInt()
                                    }
                                    savedWidth=0;layout();feedback()
                                }
                            }
                            Touch.LEFT,Touch.RIGHT->{
                                val left=mode==Touch.LEFT
                                val move=if(left)-dx else dx
                                val r=clip.height().toFloat()/clip.width()
                                val raw=ww+if(reading)move else (move+r*dy)/(1+r*r)
                                shrink=raw<px(if(shrink)118 else 94)
                                savedWidth=0
                                w=raw.roundToInt().coerceAtLeast(min(px(90),sw)).coerceAtMost(if(left)xx+ww else sw-xx)
                                if(left && !locked)lp.x=xx+ww-w
                                lp.y=yy
                                if(reading)vh=hh+dy.toInt()
                                layout();feedback()
                            }
                            Touch.MOVE->if(!locked && !menuOpen){
                                val raw=xx+dx.toInt()
                                edge=when{raw< -px(42)->-1;raw+lp.width>sw+px(42)->1;else->0}
                                lp.x=raw;lp.y=yy+dy.toInt()
                                layout();feedback()
                            }
                        }
                    }
                    MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{
                        hint.visibility=View.GONE
                        if(mode==Touch.GRIP){
                            sample()
                            tracker?.computeCurrentVelocity(1000)
                            val dx=e.rawX-sx;val dy=e.rawY-sy
                            val flick=PinSwipe.flick(dx/dp,dy/dp,(tracker?.xVelocity?:0f)/dp,(tracker?.yVelocity?:0f)/dp)
                            tracker?.recycle();tracker=null
                            if(e.actionMasked==MotionEvent.ACTION_CANCEL){
                                w=ww;vh=hh;lp.x=xx;lp.y=yy;savedWidth=originalSavedWidth
                                gripArmed=false;layout()
                            }else if(drag || flick){
                                grip(dy)
                                if(gripArmed || flick)dismiss()
                            }
                            timer()
                            return@OnTouchListener true
                        }
                        if(e.actionMasked==MotionEvent.ACTION_CANCEL){
                            lp.x=xx;lp.y=yy;w=ww;vh=hh;layout()
                        }else when{
                            !drag && number>0->expand()
                            !drag && mini->expand()
                            !drag && v===handle->openMenu()
                            !drag->tap(e.x,e.y)
                            edge!=0->dock(edge>0)
                            shrink->{w=ww;vh=hh;mini=true;layout();animate()}
                            mode==Touch.MOVE && !locked->{
                                promote()
                                if(lp.x<px(14))lp.x=0 else if(sw-lp.x-lp.width<px(14))lp.x=sw-lp.width
                                layout()
                            }
                        }
                        timer()
                    }
                }
                true
            }
            for(v in listOf(handle,image,badge))v.setOnTouchListener(touch)
            show(!hidden)
            wm.addView(root,lp)
            animate();timer()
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
