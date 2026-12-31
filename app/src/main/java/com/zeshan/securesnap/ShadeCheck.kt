package com.zeshan.securesnap

/** Match the focused SystemUI shade and the exact visible activity below it, never an
 * unrelated secure window in the same process. The token only identifies this window pair. */
internal object ShadeCheck {
    private val activity=Regex("""mFocusedApp=ActivityRecord\{\S+ (u\d+) ([^}\s]+/[^}\s]+)""")
    private val window=Regex("""Window\{(\S+) (u\d+) ([^}\s]+)""")
    private val flags=Regex("""(?m)^\s*fl=([^\n]*)""")
    private val owner=Regex("""\bpackage=(\S+)""")
    private val shade=Regex("""\bty=NOTIFICATION_SHADE\b""")
    private val app=Regex("""\bty=(BASE_APPLICATION|APPLICATION)\b""")
    private fun visible(block:String)=block.contains("isVisible=true") &&
        block.contains("mHasSurface=true") && !block.contains("isOnScreen=false")

    fun match(focus:String,id:String,blocks:List<String>,secure:(String)->Boolean):String?{
        val top=blocks.firstOrNull{it.substringBefore('\n').contains("Window{$id ")} ?: return null
        if(!shade.containsMatchIn(top) || !visible(top) ||
            owner.find(top)?.groupValues?.get(1)!="com.android.systemui")return null
        val target=activity.find(focus)?.groupValues ?: return null
        for(b in blocks){
            val w=window.find(b.substringBefore('\n'))?.groupValues ?: continue
            if(w[2]!=target[1] || w[3]!=target[2] || !visible(b) || !app.containsMatchIn(b))continue
            if(owner.find(b)?.groupValues?.get(1)!=target[2].substringBefore('/'))continue
            if(!secure(flags.find(b)?.groupValues?.get(1) ?: continue))continue
            return "secure=false focus=shade pair="+id+"-"+w[1]
        }
        return null
    }

    fun isShade(screen:String)=screen.startsWith("secure=false focus=shade pair=")
    fun refused(triggerAt:Long,refusalAt:Long)=refusalAt>0 && refusalAt-triggerAt in -350L..800L
}
