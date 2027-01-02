package com.zeshan.securesnap

/** One monotonic timebase for the helper, MP4 presentation timestamps and controls. */
internal class RecordingClock(private val start:Long) {
    private var frozen:Long?=null
    private var removed=0L
    private var epoch=0L
    @Synchronized fun elapsed(now:Long)=((frozen?:now)-start-removed).coerceAtLeast(0)
    @Synchronized fun ticket()=if(frozen==null) epoch else -1L
    @Synchronized fun pause(value:Boolean,now:Long) {
        if(value==(frozen!=null))return
        if(value) frozen=now else {
            removed+=(now-requireNotNull(frozen)).coerceAtLeast(0)
            frozen=null
        }
        epoch++
    }
    @Synchronized fun sampleUs(token:Long,now:Long):Long? =
        if(frozen==null && token==epoch) elapsed(now)*1000 else null
}
