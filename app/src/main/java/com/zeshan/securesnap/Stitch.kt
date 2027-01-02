package com.zeshan.securesnap

import android.content.Context
import android.graphics.*
import android.net.Uri
import java.io.File
import java.io.OutputStream
import kotlin.math.*

        private fun signature(bitmap:Bitmap):Stripe{
            val h=bitmap.height
            val small=Bitmap.createScaledBitmap(bitmap,Stripe.N,h,true)
            val data=IntArray(Stripe.N*h)
            small.getPixels(data,0,Stripe.N,0,0,Stripe.N,h)
            if(small!==bitmap)small.recycle()
            for(i in data.indices){
                val v=data[i]
                data[i]=((v shr 16 and 255)*3+(v shr 8 and 255)*5+(v and 255)*2)/10
            }
            return Stripe(bitmap.width,h,data)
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
    private var area:Rect?=null
    private var sourceWidth=0
    private var sourceHeight=0
    fun start(first:Bitmap,rect:Rect){
        check(count==0)
        area=Rect(rect)
        sourceWidth=first.width
        sourceHeight=first.height
        append(first)
    }
    fun covers(top:Int,bottom:Int,screen:Int):Boolean {
        val r=area?:return true
        return r.bottom.toLong()*screen>top.toLong()*sourceHeight && r.top.toLong()*screen<bottom.toLong()*sourceHeight
    }
    fun sample(frame:Bitmap):Stripe{
        val r=requireNotNull(area)
        require(frame.width==sourceWidth && frame.height==sourceHeight){"画面大小变化，请恢复原方向"}
        val part=Bitmap.createBitmap(frame,r.left,r.top,r.width(),r.height())
        return try{signature(part)}finally{if(part!==frame)part.recycle()}
    }
    fun unchanged(sig:Stripe)=pieces.last().signature.similar(sig)
    fun append(frame:Bitmap){
        val r=checkNotNull(area)
        require(frame.width==sourceWidth && frame.height==sourceHeight){"画面大小变化，请恢复原方向"}
        val cut=Bitmap.createBitmap(frame,r.left,r.top,r.width(),r.height())
        try{store(cut)}finally{if(cut!==frame)cut.recycle()}
    }
    private fun store(b:Bitmap) {
        val sig=signature(b)
        val prev=pieces.lastOrNull()
        val match=if(prev==null) Stripe.Match(0,0) else {
            require(prev.signature.width==b.width && prev.signature.height==b.height){"尺寸已变化，请恢复原方向"}
            prev.signature.locate(sig) ?: throw IllegalStateException("重合不足或内容重复，请回滑，保留半屏不同内容")
        }
        if(prev!=null){
            require(match.shift>=max(12,b.height/32)){"移动距离太小，请再滑动一点"}
            require(pieces.none{it.signature.similar(sig)}){"已采集此处，请向下滚动"}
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
    fun render(preview:Boolean):Bitmap{
        check(count>=1)
        val w=pieces.first().signature.width
        val budget=(Runtime.getRuntime().maxMemory()/17).coerceIn(7500000L,19500000L)
        val factor=if(preview)minOf(1.0,3600.0/height,800.0/w)
            else minOf(1.0,15000.0/height,sqrt(budget.toDouble()/w/height))
        val out=Bitmap.createBitmap((w*factor).roundToInt(),(height*factor).roundToInt(),Bitmap.Config.ARGB_8888)
        try{
            val canvas=Canvas(out)
            val paint=Paint(Paint.FILTER_BITMAP_FLAG)
            pieces.forEach {part->
                val b=BitmapFactory.decodeFile(part.file.path)?:error("临时图片缺失")
                val src=Rect(0,part.cut-part.offset,b.width,b.height)
                val dst=Rect(0,(part.cut*factor).roundToInt(),out.width,((part.offset+b.height)*factor).roundToInt())
                canvas.drawBitmap(b,src,dst,paint);b.recycle()
            }
            return out
        }catch(e:Throwable){out.recycle();throw e}
    }
    fun finish():Uri{
        val out=render(false)
        val fresh=try{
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
