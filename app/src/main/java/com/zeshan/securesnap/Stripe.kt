package com.zeshan.securesnap

import kotlin.math.*

/** Vote with moving edge patches. Stationary wallpaper is not evidence for a shift.
 * All offsets and seam coordinates are in pixels of the selected viewport. */
internal class Stripe(val width:Int,val height:Int,val rows:IntArray) {
    companion object { const val N=60 }
    data class Match(val shift:Int,val seam:Int)

    fun similar(next:Stripe):Boolean {
        if(width!=next.width || height!=next.height)return false
        var changed=0
        for(i in rows.indices step 3)if(abs(rows[i]-next.rows[i])>14 && ++changed>rows.size/180)return false
        return true
    }

    fun locate(next:Stripe):Match? {
        val h=height
        if(width!=next.width || h!=next.height || h<160)return null
        val a=rows
        val b=next.rows
        val votes=IntArray(h)
        val support=IntArray(h)
        val step=max(1,h/850)
        // A patch must have vertical texture and must have changed in at least one frame.
        for(y in 3 until h-4 step step){
            val start=y*N
            for(x in 2 until N-2 step 2){
                val j=start+x
                if(abs(b[j-2*N]-b[j])+abs(b[j+2*N]-b[j])<26)continue
                val still=abs(a[j]-b[j])+abs(a[j-2*N]-b[j-2*N])+abs(a[j+2*N]-b[j+2*N])
                for(d in 10 until h-y-3){
                    val i=j+d*N
                    if(abs(a[i]-b[j])>10 || abs(a[i-N*2]-b[j-N*2])>11 ||
                        abs(a[i+N*2]-b[j+N*2])>11)continue
                    if(still<40 && abs(a[i]-b[i])+abs(a[i-2*N]-b[i-2*N])+abs(a[i+2*N]-b[i+2*N])<40)continue
                    val error=abs(a[i-1]-b[j-1])+abs(a[i+1]-b[j+1])+abs(a[i-N]-b[j-N])+abs(a[i+N]-b[j+N])
                    if(error<=36)votes[d]+=if(error<12)3 else 1
                }
            }
        }
        val best=votes.indices.maxByOrNull{votes[it]}?:return null
        val span=h-best
        if(votes[best]<42 || span<max(60,h/10))return null
        if(votes.indices.any{abs(it-best)>4 && votes[it]>.82*votes[best]})return null
        // Verify spatial coverage, so a moving icon cannot align an entire page.
        var first=h
        var last=0
        var hits=0
        var possible=0
        for(y in 2 until span-2){
            for(x in 1 until N-1){
                val j=y*N+x
                val i=j+best*N
                if(abs(b[j-2*N]-b[j])+abs(b[j+2*N]-b[j])<24)continue
                if(abs(a[j]-b[j])+abs(a[i]-b[i])<24)continue
                possible++
                if(abs(a[i]-b[j])+abs(a[i-N]-b[j-N])+abs(a[i+N]-b[j+N])<27){
                    hits++
                    support[y]++
                }
            }
            if(support[y]>=2){first=min(first,y);last=y}
        }
        if(last-first<max(22,h/40) || hits<max(38,possible/14))return null
        val mid=span/2
        val band=max(2,h/420)
        var seam=mid
        var cost=Double.MAX_VALUE
        for(y in span/8 until span-span/8){
            var err=0
            for(r in y-band..y+band)for(x in 1 until N-1){
                val j=r*N+x
                err+=abs(a[j+best*N]-b[j]).coerceAtMost(80)
            }
            val score=err+abs(y-mid)*.85
            if(score<cost){cost=score;seam=y}
        }
        return Match(best,seam)
    }
}
