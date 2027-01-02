package com.zeshan.securesnap

import kotlin.math.abs

/** Screen distances in dp, velocities in dp/s. Only used by the bottom centre grip. */
internal object PinSwipe {
    fun hit(x:Float,y:Float,width:Float,height:Float):Boolean =
        y >= height - minOf(30f,height*.38f) && abs(x-width/2) <= minOf(68f,width*.28f)

    fun vertical(dx:Float,dy:Float) = abs(dy) > abs(dx)*1.25f

    // A wider minimum travel range makes landscape images less twitchy.
    fun width(start:Float,height:Float,dy:Float) =
        start*(1f+dy/height.coerceIn(120f,420f))

    fun armed(width:Float,dy:Float,previous:Boolean) =
        dy <= -24f && width <= if(previous)104f else 94f

    fun flick(dx:Float,dy:Float,vx:Float,vy:Float) =
        dy <= -28f && vertical(dx,dy) && vy <= -950f && vertical(vx,vy)
}
