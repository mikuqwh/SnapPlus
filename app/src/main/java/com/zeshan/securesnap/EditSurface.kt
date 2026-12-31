package com.zeshan.securesnap

import android.content.Context
import android.graphics.*
import android.view.*
import kotlin.math.*

internal enum class Tool(val title:String){
    MOVE("移动"),CROP("裁剪"),PEN("画笔"),ARROW("箭头"),BOX("方框"),PIXEL("马赛克"),COVER("遮挡"),TEXT("文字")
}

/** Marks live in source pixel coordinates. Undo stores geometry rather than bitmaps. */
internal class EditSurface(c:Context,val image:Bitmap) : View(c){
    var tool=Tool.PEN
    var ink=0xfff33551.toInt()
    var brush=1f
    var changed:(Boolean,Boolean)->Unit={_,_->}
    var requestText:((String)->Unit)->Unit={}
    private val all=RectF(0f,0f,image.width.toFloat(),image.height.toFloat())
    private val ops=mutableListOf<Mark>()
    private val redo=mutableListOf<Mark>()
    private var pending:Mark?=null
    private var scale=1f
    private var dx=0f
    private var dy=0f
    private var moved=false
    private var lastX=0f
    private var lastY=0f
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val crop:RectF get()=ops.lastOrNull{it.type==Tool.CROP}?.rect()?:all
    private val base get()=min(width/crop.width(),height/crop.height()).coerceAtLeast(.0001f)
    private val ox get()=width/2f-crop.centerX()*scale+dx
    private val oy get()=height/2f-crop.centerY()*scale+dy
    private data class Mark(val type:Tool,val x:Float,val y:Float,val color:Int,val sw:Float){
        var right=x;var bottom=y
        var label=""
        val line=Path().apply{moveTo(x,y)}
        fun rect()=RectF(min(x,right),min(y,bottom),max(x,right),max(y,bottom))
        fun render(canvas:Canvas,bmp:Bitmap){
            val p=Paint(Paint.ANTI_ALIAS_FLAG).apply{
                color=this@Mark.color;style=Paint.Style.STROKE
                strokeWidth=sw;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND
            }
            when(type){
                Tool.PEN->{canvas.drawPath(line,p);canvas.drawPoint(x,y,p)}
                Tool.ARROW->{
                    val angle=atan2(bottom-y,right-x)
                    val len=min(sw*4.5f,hypot(bottom-y,right-x)*.5f)
                    canvas.drawLine(x,y,right,bottom,p)
                    for(d in listOf(-.54f,.54f))canvas.drawLine(right,bottom,right-len*cos(angle+d),bottom-len*sin(angle+d),p)
                }
                Tool.BOX->canvas.drawRect(rect(),p)
                Tool.COVER->{p.style=Paint.Style.FILL;canvas.drawRect(rect(),p)}
                Tool.TEXT->{
                    p.style=Paint.Style.FILL;p.typeface=Typeface.DEFAULT_BOLD;p.textSize=sw*5f
                    canvas.drawText(label,x,y-p.ascent(),p)
                }
                Tool.PIXEL->{
                    val r=rect()
                    val size=max(6,max((sw*2.4f).roundToInt(),(max(r.width(),r.height())/180).toInt()))
                    p.style=Paint.Style.FILL;p.isAntiAlias=false
                    canvas.save();canvas.clipRect(r)
                    for(j in r.top.toInt() until r.bottom.toInt() step size)
                        for(i in r.left.toInt() until r.right.toInt() step size){
                            p.color=bmp.getPixel(min(i+size/2,bmp.width-1),min(j+size/2,bmp.height-1))
                            canvas.drawRect(i.toFloat(),j.toFloat(),(i+size).toFloat(),(j+size).toFloat(),p)
                        }
                    canvas.restore()
                }
                else->Unit
            }
        }
    }
    init {
        if(image.height>7900 || image.width>7900)setLayerType(LAYER_TYPE_SOFTWARE,null)
        contentDescription="截图编辑画布，双指缩放"
    }
    private fun reset(){dx=0f;dy=0f;scale=base;invalidate()}
    override fun onSizeChanged(w:Int,h:Int,ow:Int,oh:Int){reset()}
    private fun clamp(){
        val x=max(0f,(crop.width()*scale-width)/2)
        val y=max(0f,(crop.height()*scale-height)/2)
        dx=dx.coerceIn(-x,x);dy=dy.coerceIn(-y,y)
    }
    private val detector=ScaleGestureDetector(c,object:ScaleGestureDetector.SimpleOnScaleGestureListener(){
        override fun onScale(d:ScaleGestureDetector):Boolean{
            val old=scale
            scale=(scale*d.scaleFactor).coerceIn(base,max(base*10f,3f))
            dx=(dx+width/2f-d.focusX)*scale/old-width/2f+d.focusX
            dy=(dy+height/2f-d.focusY)*scale/old-height/2f+d.focusY
            clamp();invalidate();return true
        }
    })
    private fun state(){changed(ops.isNotEmpty(),redo.isNotEmpty());invalidate()}
    private fun push(m:Mark){ops.add(m);redo.clear();if(m.type==Tool.CROP)reset();state()}
    fun undo(){if(ops.isNotEmpty()){val m=ops.removeAt(ops.lastIndex);redo.add(m);if(m.type==Tool.CROP)reset();state()}}
    fun forward(){if(redo.isNotEmpty()){val m=redo.removeAt(redo.lastIndex);ops.add(m);if(m.type==Tool.CROP)reset();state()}}
    override fun onDraw(canvas:Canvas){
        canvas.save()
        canvas.translate(ox,oy);canvas.scale(scale,scale);canvas.clipRect(crop)
        canvas.drawBitmap(image,0f,0f,paint)
        ops.forEach{it.render(canvas,image)}
        pending?.let{m->
            if(m.type==Tool.CROP){
                val r=m.rect()
                canvas.save();canvas.clipOutRect(r);canvas.drawColor(0x99000000.toInt());canvas.restore()
                val border=Paint().apply{color=Color.WHITE;style=Paint.Style.STROKE;strokeWidth=3f/scale}
                canvas.drawRect(r,border)
                for(i in 1..2){
                    val x=r.left+r.width()*i/3;val y=r.top+r.height()*i/3
                    canvas.drawLine(x,r.top,x,r.bottom,border);canvas.drawLine(r.left,y,r.right,y,border)
                }
            }else m.render(canvas,image)
        }
        canvas.restore()
    }
    override fun performClick():Boolean{super.performClick();return true}
    override fun onTouchEvent(e:MotionEvent):Boolean{
        detector.onTouchEvent(e)
        val x=((e.x-ox)/scale).coerceIn(crop.left,crop.right)
        val y=((e.y-oy)/scale).coerceIn(crop.top,crop.bottom)
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN->{
                lastX=e.x;lastY=e.y;moved=false
                if(tool!=Tool.MOVE)pending=Mark(tool,x,y,ink,(image.width/115f).coerceIn(2f,28f)*brush)
            }
            MotionEvent.ACTION_POINTER_DOWN->{pending=null;moved=true}
            MotionEvent.ACTION_POINTER_UP->{val n=if(e.actionIndex==0)1 else 0;lastX=e.getX(n);lastY=e.getY(n)}
            MotionEvent.ACTION_CANCEL->pending=null
            MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP->{
                if((tool==Tool.MOVE || moved) && e.pointerCount==1){
                    dx+=e.x-lastX;dy+=e.y-lastY
                    clamp();lastX=e.x;lastY=e.y
                }
                pending?.let{m->
                    m.right=x;m.bottom=y;m.line.lineTo(x,y)
                    if(e.actionMasked==MotionEvent.ACTION_UP){
                        pending=null
                        when(m.type){
                            Tool.TEXT->requestText{value->if(value.isNotBlank()){m.label=value;push(m)}}
                            Tool.CROP->if(m.rect().width()>16 && m.rect().height()>16)push(m)
                            Tool.PEN->push(m)
                            else->if(hypot(m.right-m.x,m.bottom-m.y)>2)push(m)
                        }
                    }
                }
                if(e.actionMasked==MotionEvent.ACTION_UP)performClick()
            }
        }
        invalidate();return true
    }
    /** Capture a consistent version on the UI thread, rasterize on a worker. */
    fun renderTask():()->Bitmap{
        val r=RectF(crop)
        val marks=ops.toList()
        return {
            val out=Bitmap.createBitmap(r.width().roundToInt(),r.height().roundToInt(),Bitmap.Config.ARGB_8888)
            val canvas=Canvas(out)
            canvas.translate(-r.left.roundToInt().toFloat(),-r.top.roundToInt().toFloat())
            canvas.drawBitmap(image,0f,0f,null)
            marks.forEach{it.render(canvas,image)}
            out
        }
    }
}
