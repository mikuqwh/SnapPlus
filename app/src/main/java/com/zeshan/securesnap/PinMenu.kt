package com.zeshan.securesnap

import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.widget.*
import androidx.core.graphics.PathParser
import kotlin.math.roundToInt

/** A measured, independently rounded menu. Opening it never resizes or hides the image. */
internal class PinMenu(c:Context,val ink:Int,bg:Int,val outside:()->Unit):ScrollView(c) {
    private val density=resources.displayMetrics.density
    private fun dp(n:Int)=(n*density).roundToInt()
    private val list=LinearLayout(c).apply{orientation=LinearLayout.VERTICAL}
    private val glyphPaint=Paint(Paint.ANTI_ALIAS_FLAG).apply{
        color=ink;style=Paint.Style.STROKE;strokeJoin=Paint.Join.ROUND;strokeCap=Paint.Cap.ROUND
    }
    init{
        background=GradientDrawable().apply{setColor(bg);cornerRadius=dp(24).toFloat()}
        clipToOutline=true
        setPadding(dp(6),dp(7),dp(6),dp(7))
        addView(list)
        overScrollMode=OVER_SCROLL_IF_CONTENT_SCROLLS
    }
    override fun dispatchTouchEvent(e:MotionEvent):Boolean{
        if(e.actionMasked==MotionEvent.ACTION_OUTSIDE){outside();return true}
        return super.dispatchTouchEvent(e)
    }
    fun reset(){list.removeAllViews();scrollTo(0,0)}
    fun separator(){
        list.addView(View(context).apply{setBackgroundColor((ink and 0xffffff) or 0x25000000)},
            LinearLayout.LayoutParams(-1,dp(1)).apply{setMargins(dp(13),dp(4),dp(13),dp(4))})
    }
    fun row(icon:PinGlyph,title:String,click:()->Unit){
        val path=PathParser.createPathFromPathData(icon.path)
        val line=LinearLayout(context).apply{
            gravity=Gravity.CENTER_VERTICAL
            minimumHeight=dp(42)
            setPadding(dp(13),dp(5),dp(8),dp(5))
            background=android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x33808080),null,
                GradientDrawable().apply{setColor(Color.WHITE);cornerRadius=dp(15).toFloat()})
            setOnClickListener{click()}
        }
        line.addView(object:View(context){
            override fun onDraw(canvas:Canvas){
                canvas.scale(width/24f,height/24f)
                glyphPaint.strokeWidth=if(icon==PinGlyph.MORE)2.9f else 1.65f
                canvas.drawPath(path,glyphPaint)
            }
        },dp(20),dp(20))
        line.addView(TextView(context).apply{
            text=title;textSize=15f;setTextColor(ink);setPadding(dp(13),0,0,0)
        },-1,-2)
        list.addView(line,-1,-2)
    }
    fun opacity(value:Float,change:(Float)->Unit){
        val title=TextView(context).apply{textSize=14f;gravity=Gravity.CENTER;setTextColor(ink)}
        fun display(v:Int){title.text="透明度 · $v%"}
        display((value*100).roundToInt())
        list.addView(title,-1,dp(36))
        list.addView(SeekBar(context).apply{
            min=20;max=100;progress=(value*100).roundToInt();contentDescription="透明度"
            setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
                override fun onProgressChanged(s:SeekBar,p:Int,user:Boolean){if(user){display(p);change(p/100f)}}
                override fun onStartTrackingTouch(s:SeekBar){}
                override fun onStopTrackingTouch(s:SeekBar){}
            })
        },-1,dp(46))
    }
}
