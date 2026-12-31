package com.zeshan.securesnap

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Keep just one small grid of decoded images. Never recycle a displayed bitmap. */
internal object Thumbs{
    private val cache=object:LruCache<String,Bitmap>(12*1024*1024){
        override fun sizeOf(key:String,value:Bitmap)=value.allocationByteCount
    }
    private val decodes=Semaphore(2)
    @Volatile private var epoch=0L
    @Synchronized fun release(){epoch++;cache.evictAll()}
    suspend fun get(c:Context,item:CaptureStore.Item):Bitmap?{
        val key=item.uri.toString()+"/"+item.date
        val current=epoch
        cache.get(key)?.let{return it}
        return decodes.withPermit{
            cache.get(key)?.let{return@withPermit it}
            val b=withContext(Dispatchers.IO){CaptureStore.thumbnail(c,item.uri,400,560)}
            synchronized(this){if(current==epoch && b!=null)cache.put(key,b)}
            b
        }
    }
}
