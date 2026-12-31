package com.zeshan.securesnap

/** Policy stays independent of Android so lock, saver and retry transitions can be tested. */
internal enum class PowerMode(val title:String){ ECONOMY("极致省电"), SMART("智能均衡"), FULL("完整监听") }
internal enum class WatchPlan { SLEEP, KEYS, BOTH }
internal data class Policy(
    val mode:PowerMode=PowerMode.SMART,
    val followSaver:Boolean=false,
    val reduceMotion:Boolean=true,
    val dropCache:Boolean=true
){
    fun plan(interactive:Boolean,locked:Boolean,saver:Boolean):WatchPlan{
        val lean=mode==PowerMode.ECONOMY || (followSaver && saver)
        if((!interactive || locked) && (mode!=PowerMode.FULL || lean)) return WatchPlan.SLEEP
        return if(lean)WatchPlan.KEYS else WatchPlan.BOTH
    }
    companion object{
        fun backoff(attempt:Int):Long=minOf(60000L,3000L shl attempt.coerceIn(0,5))
        fun today(total:Long,elapsed:Long,sinceMidnight:Long):Long=
            (total+elapsed.coerceAtLeast(0)).coerceIn(0,sinceMidnight.coerceAtLeast(0))
    }
}

internal enum class VideoPreset(val title:String,val fps:Int,val width:Int,val mbps:Int){
    ECO("省电",15,720,3),STANDARD("均衡",20,1080,6),HIGH("高清",30,1080,10);
    val description get()="目标短边 "+width+" px · "+fps+" FPS · "+mbps+" Mbps"
    companion object{fun forRate(rate:Int)=entries.find{it.fps==rate}?:STANDARD}
}
