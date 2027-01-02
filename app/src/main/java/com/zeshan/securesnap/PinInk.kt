package com.zeshan.securesnap

import android.content.Context
import android.graphics.*
import android.net.Uri
import android.view.MotionEvent
import kotlin.math.roundToInt

/** Strokes are in the uncropped preview bitmap's coordinates, never in window coordinates. */
internal class PinInk(private val width:Int,private val height:Int) {
    private data class Stroke(val line:Path,val color:Int,val weight:Float)
    private val strokes=mutableListOf<Stroke>()
    private var pending:Stroke?=null
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{
        style=Paint.Style.STROKE;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND
    }
    private val palette=intArrayOf(0xfffb403c.toInt(),0xffffc322.toInt(),0xff2587ff.toInt(),Color.WHITE,Color.BLACK)
    private var index=0
    val color get()=palette[index]
    fun cycle(){index=(index+1)%palette.size}
    fun undo(){strokes.removeLastOrNull()}
    fun clear(){pending=null;strokes.clear()}
    fun input(event:MotionEvent,r:RectF,clip:Rect,dp:Float){
        if(r.isEmpty)return
        val scale=clip.width()/r.width()
        fun x(v:Float)=clip.left+(v-r.left)*scale
        fun y(v:Float)=clip.top+(v-r.top)*clip.height()/r.height()
        when(event.actionMasked){
            MotionEvent.ACTION_DOWN->if(r.contains(event.x,event.y)){
                val line=Path().apply{moveTo(x(event.x),y(event.y));rLineTo(.01f,.01f)}
                pending=Stroke(line,color,dp*2.8f*scale)
            }
            MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP->pending?.let{stroke->
                for(i in 0 until event.historySize)stroke.line.lineTo(x(event.getHistoricalX(i)),y(event.getHistoricalY(i)))
                stroke.line.lineTo(x(event.x),y(event.y))
                if(event.actionMasked==MotionEvent.ACTION_UP){strokes.add(stroke);pending=null}
            }
            MotionEvent.ACTION_CANCEL,MotionEvent.ACTION_POINTER_DOWN->pending=null
        }
    }
    fun draw(canvas:Canvas,rect:RectF,clip:Rect){
        if(strokes.isEmpty() && pending==null)return
        canvas.save()
        canvas.clipRect(rect)
        canvas.translate(rect.left,rect.top)
        canvas.scale(rect.width()/clip.width(),rect.height()/clip.height())
        canvas.translate(-clip.left.toFloat(),-clip.top.toFloat())
        fun plot(s:Stroke){
            paint.strokeWidth=s.weight;paint.color=s.color
            canvas.drawPath(s.line,paint)
        }
        strokes.forEach{plot(it)}
        pending?.let{plot(it)}
        canvas.restore()
    }
    fun snapshot(c:Context,uri:Uri,clip:Rect): (()->Uri)? {
        if(strokes.isEmpty())return null
        val copy=PinInk(width,height)
        copy.strokes.addAll(strokes)
        val area=Rect(clip)
        val target=CaptureStore.mode(c)
        return {
            val src=Pictures.open(c,uri,12000000L)
            try{
                fun map(v:Int,n:Int,ref:Int)=(v.toFloat()*n/ref).roundToInt()
                val l=map(area.left,src.width,width).coerceIn(0,src.width-1)
                val t=map(area.top,src.height,height).coerceIn(0,src.height-1)
                val bounds=Rect(l,t,map(area.right,src.width,width).coerceIn(l+1,src.width),
                    map(area.bottom,src.height,height).coerceIn(t+1,src.height))
                val out=Bitmap.createBitmap(bounds.width(),bounds.height(),Bitmap.Config.ARGB_8888)
                try{
                    val canvas=Canvas(out)
                    val dest=RectF(0f,0f,out.width.toFloat(),out.height.toFloat())
                    canvas.drawBitmap(src,bounds,dest,null)
                    copy.draw(canvas,dest,area)
                    Pictures.save(c,out,target)
                }finally{out.recycle()}
            }finally{src.recycle()}
        }
    }
}
