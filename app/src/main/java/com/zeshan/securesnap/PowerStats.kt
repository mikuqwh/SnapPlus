package com.zeshan.securesnap

import android.content.Context
import android.os.SystemClock
import java.time.LocalDate
import java.time.ZoneId

internal object PowerPrefs{
    fun read(c:Context):Policy{
        val p=PlusPrefs.prefs(c)
        return Policy(PowerMode.entries.firstOrNull{it.name==p.getString("power_mode",null)}?:PowerMode.SMART,
            p.getBoolean("follow_saver",false),p.getBoolean("low_motion",true),p.getBoolean("release_thumbs",true))
    }
    fun write(c:Context,v:Policy){
        PlusPrefs.prefs(c).edit().putString("power_mode",v.mode.name).putBoolean("follow_saver",v.followSaver)
            .putBoolean("low_motion",v.reduceMotion).putBoolean("release_thumbs",v.dropCache).apply()
        LogcatWatcher.powerChanged()
    }
}

/** Event-based totals, no background tick. Do not infer runtime between process lifetimes. */
internal object PowerStats{
    data class Totals(val active:Long=0,val asleep:Long=0,val shots:Int=0,val retries:Int=0)
    private var started=SystemClock.elapsedRealtime()
    private var state=LogcatWatcher.State.Off
    private fun prefs(c:Context)=c.getSharedPreferences("power_today",Context.MODE_PRIVATE)
    private fun data(c:Context,day:LocalDate,now:Long):Totals{
        val p=prefs(c)
        val same=p.getString("date",null)==day.toString()
        val midnight=day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val span=System.currentTimeMillis()-midnight
        fun time(key:String,s:LogcatWatcher.State)=Policy.today(if(same)p.getLong(key,0) else 0,
            if(state==s) now-started else 0,span)
        return Totals(time("active",LogcatWatcher.State.Active),time("sleep",LogcatWatcher.State.Sleeping),
            if(same)p.getInt("shots",0) else 0,if(same)p.getInt("retries",0) else 0)
    }
    @Synchronized fun read(c:Context)=data(c,LocalDate.now(),SystemClock.elapsedRealtime())
    @Synchronized fun checkpoint(c:Context,next:LogcatWatcher.State?=null,shot:Boolean=false,retry:Boolean=false){
        val now=SystemClock.elapsedRealtime()
        val day=LocalDate.now()
        val t=data(c,day,now)
        prefs(c).edit().putString("date",day.toString()).putLong("active",t.active).putLong("sleep",t.asleep)
            .putInt("shots",t.shots+if(shot)1 else 0).putInt("retries",t.retries+if(retry)1 else 0).apply()
        started=now
        if(next!=null)state=next
    }
}
