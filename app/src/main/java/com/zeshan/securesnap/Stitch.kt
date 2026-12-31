package com.zeshan.securesnap

import android.content.Context
import android.graphics.*
import android.net.Uri
import java.io.File
import java.io.OutputStream
import kotlin.math.*

/** Integer-pixel vertical registration. Fixed headers/footers are absent from most
 * informative rows. Reject uniformly blank or ambiguous overlaps rather than guessing. */
internal class Stripe(val width:Int,val height:Int,val rows:IntArray) {
    companion object {
        const val N=60
        fun of(bitmap:Bitmap):Stripe{
            val h=bitmap.height
            val small=Bitmap.createScaledBitmap(bitmap,N,h,true)
            val data=IntArray(N*h)
            small.getPixels(data,0,N,0,0,N,h)
            if(small!==bitmap)small.recycle()
            for(i in data.indices){
                val v=data[i]
                data[i]=((v shr 16 and 255)*3+(v shr 8 and 255)*5+(v and 255)*2)/10
            }
            return Stripe(bitmap.width,h,data)
        }
    }
    data class Match(val shift:Int,val seam:Int)
    private fun delta(y:Int,b:Stripe,z:Int):Int{
        var total=0
        val off=y*N;val other=z*N
        for(i in 2 until N-2) total+=abs(rows[off+i]-b.rows[other+i]).coerceAtMost(90)
        return total
    }
    private fun detail(y:Int):Boolean{
        val base=y*N
        var lo=255;var hi=0
        for(x in 3 until N-3){
            val t=rows[base+x]
            if(t<lo)lo=t
            if(t>hi)hi=t
            if(hi-lo>18)return true
        }
        return false
    }
    fun locate(next:Stripe):Match?{
        if(width!=next.width || height!=next.height || height<200)return null
        val h=height
        val changed=BooleanArray(h){y->delta(y,next,y)>100}
        val changedRows=(h/24 until h-h/30).filter{changed[it]}
        if(changedRows.size<h/85)return null
        val low=changedRows[changedRows.size/60]
        val high=changedRows[changedRows.size-1-changedRows.size/60]
        val informative=BooleanArray(h){detail(it)}
        val other=BooleanArray(h){next.detail(it)}
        val scores=DoubleArray(h)
        val step=max(2,h/450)
        val minSpan=max(h/14,60)
        var best=0
        for(d in max(12,h/100)..(high-low-minSpan)){
            var count=0;var good=0;var credit=0.0;var first=-1;var last=-1
            for(y in low..high-d step step){
                if(!changed[y] && !changed[y+d])continue
                if(!other[y] && !informative[y+d])continue
                val err=delta(y+d,next,y)
                count++
                if(err<190){
                    if(first<0)first=y
                    last=y
                    good++
                    credit+=1.0-err/380.0
                }
            }
            if(good<max(5,h/(step*120)) || last-first<h/40 || good<count*.62)continue
            val quality=credit/count
            val score=quality*sqrt(good.toDouble())
            scores[d]=score
            if(score>scores[best])best=d
        }
        if(best==0)return null
        if(scores.indices.any { abs(it-best)>max(8,h/125) && scores[it]>.958*scores[best] })return null
        val from=low+3;val to=high-best-3
        val mid=(from+to)/2
        // Prefer a seam away from fixed bars and animations, in a quiet matching band.
        val band=max(2,h/400)
        var seam=mid;var cost=Double.MAX_VALUE
        for(y in from+band..to-band){
            var err=0
            for(i in y-band..y+band)err+=delta(i+best,next,i)
            val cur=err.toDouble() + abs(mid-y)*.6
            if(cur<cost){cost=cur;seam=y}
        }
        return Match(best,seam)
    }
}

internal object Pictures {
    fun open(c:Context,uri:Uri,maxPixels:Long=20000000L):Bitmap {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver,uri)){ decoder,info,_ ->
            decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
            val w=info.size.width;val h=info.size.height
            val f=minOf(1.0,sqrt(maxPixels.toDouble()/w/h),15500.0/max(w,h))
            if(f<1)decoder.setTargetSize((w*f).toInt().coerceAtLeast(1),(h*f).toInt().coerceAtLeast(1))
        }
    }
    fun write(bmp:Bitmap,out:OutputStream):Long {
        var bytes=0L
        val sink=object:OutputStream(){
            override fun write(b:Int){out.write(b);bytes++}
            override fun write(b:ByteArray,off:Int,len:Int){out.write(b,off,len);bytes+=len}
            override fun flush()=out.flush()
        }
        check(bmp.compress(Bitmap.CompressFormat.PNG,100,sink))
        sink.flush();return bytes
    }
    fun save(c:Context,bmp:Bitmap,target:CaptureStore.Mode):Uri =
        CaptureStore.saveAt(c,target){write(bmp,it)}.uri

    fun owned(c:Context,uri:Uri):Boolean {
        if(uri.authority==c.packageName+".files")return uri.pathSegments.firstOrNull()=="captures" &&
            uri.lastPathSegment?.startsWith("SnapPlus_")==true
        if(uri.authority!="media" || !uri.path.orEmpty().contains("/images/media/"))return false
        return runCatching {
            c.contentResolver.query(uri,arrayOf("owner_package_name","_display_name"),null,null,null)?.use{
                it.moveToFirst() && it.getString(0)==c.packageName && it.getString(1).startsWith("SnapPlus_")
            }==true
        }.getOrDefault(false)
    }
}

/** Only temporary parts live in the sandbox. A successful conversion publishes one
 * verified PNG before retiring its SnapPlus-owned source. Never retire picker images. */
internal class ScrollBook(private val c:Context,private val original:Uri) {
    private data class Piece(val file:File,val offset:Int,val cut:Int,val signature:Stripe)
    private val pieces=mutableListOf<Piece>()
    private val folder=File(c.cacheDir,"scroll-"+java.util.UUID.randomUUID()).apply{mkdirs()}
    val count get()=pieces.size
    val height get()=pieces.lastOrNull()?.let{it.offset+it.signature.height}?:0
    fun load(){
        val b=Pictures.open(c,original)
        try{append(b)}finally{b.recycle()}
    }
    fun append(b:Bitmap) {
        val sig=Stripe.of(b)
        val prev=pieces.lastOrNull()
        val match=if(prev==null) Stripe.Match(0,0) else {
            require(prev.signature.width==b.width && prev.signature.height==b.height){"尺寸已变化，请恢复原方向"}
            prev.signature.locate(sig) ?: throw IllegalStateException("未对齐，请回滑一点或换个位置")
        }
        val off=(prev?.offset?:0)+match.shift
        require(off+b.height<=35000 && count<24){"长度已达上限，请完成"}
        val f=File(folder,"part$count.png")
        f.outputStream().buffered().use{Pictures.write(b,it)}
        pieces+=Piece(f,off,off+match.seam,sig)
    }
    fun undo(){
        if(count>1)pieces.removeAt(pieces.lastIndex).file.delete()
    }
    fun finish():Uri{
        check(count>1)
        val w=pieces.first().signature.width
        val budget=(Runtime.getRuntime().maxMemory()/17).coerceIn(7500000L,19500000L)
        val factor=minOf(1.0,15000.0/height,sqrt(budget.toDouble()/w/height))
        val out=Bitmap.createBitmap((w*factor).roundToInt(),(height*factor).roundToInt(),Bitmap.Config.ARGB_8888)
        val fresh=try{
            val canvas=Canvas(out)
            val paint=Paint(Paint.FILTER_BITMAP_FLAG)
            pieces.forEach {part->
                val b=BitmapFactory.decodeFile(part.file.path)?:error("临时图片缺失")
                val src=Rect(0,part.cut-part.offset,b.width,b.height)
                val dst=Rect(0,(part.cut*factor).roundToInt(),out.width,((part.offset+b.height)*factor).roundToInt())
                canvas.drawBitmap(b,src,dst,paint);b.recycle()
            }
            val target=if(original.authority==c.packageName+".files")CaptureStore.Mode.App else CaptureStore.mode(c).let {
                if(Pictures.owned(c,original))CaptureStore.Mode.Gallery else it
            }
            val uri=Pictures.save(c,out,target)
            try{
                val opts=BitmapFactory.Options().apply{inJustDecodeBounds=true}
                c.contentResolver.openInputStream(uri)?.use{BitmapFactory.decodeStream(it,null,opts)}
                check(opts.outHeight==out.height && opts.outWidth==out.width){"长图校验失败"}
            }catch(e:Exception){CaptureStore.delete(c,uri);throw e}
            uri
        }finally{out.recycle()}
        if(Pictures.owned(c,original) && !CaptureStore.delete(c,original)){
            CaptureStore.delete(c,fresh)
            error("首图未能替换，请重试")
        }
        return fresh
    }
    fun dispose(){
        folder.listFiles()?.forEach{it.delete()}
        folder.delete()
        pieces.clear()
    }
}
