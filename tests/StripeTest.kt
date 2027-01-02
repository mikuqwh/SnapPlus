package com.zeshan.securesnap
import java.io.File
fun main(args:Array<String>){
    fun stripe(arr:IntArray)=Stripe(1272,arr.size/60,arr)
    val random=kotlin.random.Random(747)
    val content=IntArray(60*2400){random.nextInt(256)}
    fun page(start:Int)=stripe(content.copyOfRange(start*60,(start+1000)*60))
    for(d in listOf(60,333,580,800))check(page(0).locate(page(d))?.shift==d)
    check(page(0).locate(page(0))==null)
    check(page(0).locate(page(1200))==null)
    check(page(400).locate(page(0))==null)
    check(stripe(IntArray(60000)).locate(stripe(IntArray(60000)))==null)
    fun repeated(offset:Int)=stripe(IntArray(60000){content[(it+offset*60)%2400]})
    check(repeated(0).locate(repeated(16))==null)
    println("PASS synthetic")
    for(i in args.indices step 2){
        fun read(j:Int)=stripe(File(args[j]).readBytes().map{it.toInt() and 255}.toIntArray())
        println(read(i).locate(read(i+1)))
    }
}
