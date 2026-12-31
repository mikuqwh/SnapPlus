package com.zeshan.securesnap

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlin.math.*

internal enum class Art(val d:String, val solid:Boolean=false) {
    Dash("M3 6 Q3 3 6 3 H11 V11 H3 Z M14 3 H18 Q21 3 21 6 V9 H14 Z M3 14 H9 V21 H6 Q3 21 3 18 Z M12 12 H21 V18 Q21 21 18 21 H12 Z",true),
    Bolt("M13 2 L4 14 H11 L10 22 L20 9 H13 Z"),
    Photo("M6 3 H18 Q21 3 21 6 V18 Q21 21 18 21 H6 Q3 21 3 18 V6 Q3 3 6 3 Z M3 16 L8 11 L13 16 L16 13 L21 18 M15 8 A1 1 0 1 1 17 8 A1 1 0 1 1 15 8"),
    Tune("M3 6 H8 M13 6 H21 M3 17 H13 M18 17 H21 M8 6 A2.5 2.5 0 1 0 13 6 A2.5 2.5 0 1 0 8 6 M13 17 A2.5 2.5 0 1 0 18 17 A2.5 2.5 0 1 0 13 17"),
    Scan("M8 4 H6 Q4 4 4 6 V8 M16 4 H18 Q20 4 20 6 V8 M4 16 V18 Q4 20 6 20 H8 M16 20 H18 Q20 20 20 18 V16 M8.6 12 H15.4 M12 8.6 V15.4"),
    Pulse("M7 3 H17 Q21 3 21 7 V17 Q21 21 17 21 H7 Q3 21 3 17 V7 Q3 3 7 3 Z M6 12 H9 L11 8 L14 16 L16 12 H18"),
    Play("M7 5 Q7 3 9 4 L20 11 Q21.5 12 20 13 L9 20 Q7 21 7 19 Z",true),
    Pause("M6 5 H10 V19 H6 Z M14 5 H18 V19 H14 Z",true),
    Shield("M12 2 L20 5 V11 Q20 18 12 22 Q4 18 4 11 V5 Z M9 12 L11 14 L15 10"),
    Chart("M4 19 V12 M11 19 V5 M18 19 V9"),
    Magic("M10 3 Q10 12 2 12 Q10 12 10 21 Q10 12 18 12 Q10 12 10 3 Z M19 3 V8 M16.5 5.5 H21.5"),
    Timer("M5 13 A7.5 7.5 0 1 0 20 13 A7.5 7.5 0 1 0 5 13 M10 2 H15 M12.5 13 V9 M18 7 L20 5"),
    Bubble("M3 12 A9 9 0 1 0 21 12 A9 9 0 1 0 3 12 M9 12 A3 3 0 1 0 15 12 A3 3 0 1 0 9 12"),
    Folder("M3 6 Q3 4 5 4 H10 L12 7 H19 Q21 7 21 9 V17 Q21 20 18 20 H6 Q3 20 3 17 Z M4 10 H20"),
    Crop("M6 3 V16 Q6 18 8 18 H21 M3 6 H16 Q18 6 18 8 V21 M10 14 L14 10"),
    Arrows("M7 9 L12 4 L17 9 M7 15 L12 20 L17 15"),
    Scroll("M8 3 H4 V8 M16 3 H20 V8 M4 16 V21 H8 M20 16 V21 H16 M12 5 V18 M8 14 L12 18 L16 14"),
    Chevron("M9 6 L15 12 L9 18"),
    Add("M12 4 V20 M4 12 H20"),
    Check("M5 12 L10 17 L20 7"),
    Info("M3 12 A9 9 0 1 0 21 12 A9 9 0 1 0 3 12 M12 11 V16 M12 7 V7.5"),
    Phone("M6 5 Q6 2 9 2 H15 Q18 2 18 5 V19 Q18 22 15 22 H9 Q6 22 6 19 Z M11 18 H13"),
    Video("M4 6 H13 Q15 6 15 8 V16 Q15 18 13 18 H4 Q2 18 2 16 V8 Q2 6 4 6 M15 10 L21 7 V17 L15 14")
}
internal val palette @Composable get()=MaterialTheme.colorScheme
@Composable internal fun Glyph(icon:Art, size:Int=22, tint:Color=palette.onSurfaceVariant){
    val path=remember(icon){PathParser().parsePathString(icon.d).toPath()}
    Canvas(Modifier.size(size.dp)){
        scale(this.size.width/24f,pivot=Offset.Zero){
            drawPath(path,tint,style=if(icon.solid) Fill else Stroke(1.95f,cap=StrokeCap.Round,join=StrokeJoin.Round))
        }
    }
}
@Composable internal fun Modifier.press(label:String,down:Float=.94f,action:()->Unit):Modifier {
    val source=remember{MutableInteractionSource()}
    val pressed by source.collectIsPressedAsState()
    val z by animateFloatAsState(if(pressed) down else 1f,spring(.7f,590f),label="press")
    return this.graphicsLayer {scaleX=z;scaleY=z}
        .clickable(source,null,role=Role.Button,onClickLabel=label,onClick=action)
}
@Composable internal fun Panel(mod:Modifier=Modifier,pad:Int=20,body:@Composable ColumnScope.()->Unit){
    val r=RoundedCornerShape(34.dp)
    Column(mod.fillMaxWidth().shadow(5.dp,r,ambientColor=Color(0x30443C50),spotColor=Color(0x25443C50))
        .clip(r).background(palette.surface).padding(pad.dp),content=body)
}
@Composable internal fun LineTitle(art:Art,title:String,extra:@Composable RowScope.()->Unit={}){
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)){
        Glyph(art,18)
        Text(title,fontSize=15.sp,fontWeight=FontWeight.Bold,color=palette.onSurface)
        extra()
    }
}
@Composable internal fun Badge(text:String,active:Boolean=false){
    val c=palette
    val dark=c.background.luminance()<.35
    val bg by animateColorAsState(if(active) if(dark) Color(0xff204a33) else Color(0xffd6edcf) else c.surfaceVariant,label="badge")
    Text(text,Modifier.clip(CircleShape).background(bg).padding(horizontal=11.dp,vertical=5.dp),
        color=if(active) LocalSuccessColor.current else c.onSurfaceVariant,fontSize=12.sp,fontWeight=FontWeight.SemiBold,maxLines=1)
}
@Composable internal fun Petal(active:Float,tint:Color,mod:Modifier){
    val p=remember {Path()}
    Canvas(mod){
        p.reset()
        val r=size.minDimension*.5f
        for(i in 0..160){
            val a=i*PI/80.0
            val radius=r*(1f-active*(.035f+.035f*cos(a*10+active*PI).toFloat()))
            val x=center.x+radius*cos(a).toFloat()
            val y=center.y+radius*sin(a).toFloat()
            if(i==0)p.moveTo(x,y) else p.lineTo(x,y)
        }
        p.close()
        drawPath(p,tint)
    }
}
@Composable internal fun Choice(options:List<Pair<Art,String>>,selected:Int,choose:(Int)->Unit){
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){
        options.forEachIndexed { i, (art,title) ->
            val chosen=i==selected
            val progress by animateFloatAsState(if(chosen)1f else 0f,spring(.72f,410f),label="shape")
            val bg by animateColorAsState(if(chosen)palette.primary else palette.surfaceVariant,label="chip")
            val fg by animateColorAsState(if(chosen)palette.onPrimary else palette.onSurfaceVariant,label="text")
            val outer=32.dp; val inner=(11+20*progress).dp
            Column(Modifier.weight(1f).semantics{this.selected=chosen}.press(title){choose(i)}
                .clip(RoundedCornerShape(if(i==0)outer else inner,if(i==options.lastIndex)outer else inner,
                    if(i==options.lastIndex)outer else inner,if(i==0)outer else inner))
                .background(bg).heightIn(min=60.dp).padding(6.dp),
                verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally){
                Glyph(art,19,fg)
                Text(title,color=fg,fontSize=12.sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
        }
    }
}
@Composable internal fun Entry(art:Art,title:String,detail:String,toggle:Boolean?=null,click:()->Unit){
    Row(Modifier.fillMaxWidth().heightIn(min=64.dp).clip(RoundedCornerShape(18.dp))
        .then(if(toggle!=null)Modifier.semantics{stateDescription=if(toggle)"已开启" else "已关闭"} else Modifier)
        .press(title,.97f,click).padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically){
        Box(Modifier.size(44.dp),contentAlignment=Alignment.Center){
            Petal(1f,if(toggle==true)palette.primary else palette.primaryContainer,Modifier.fillMaxSize())
            Glyph(art,22,if(toggle==true)palette.onPrimary else palette.onPrimaryContainer)
        }
        Column(Modifier.weight(1f).padding(horizontal=12.dp)){
            Text(title,fontWeight=FontWeight.SemiBold,fontSize=16.sp,color=palette.onSurface)
            Text(detail,fontSize=12.sp,lineHeight=17.sp,color=palette.onSurfaceVariant)
        }
        if(toggle==null)Glyph(Art.Chevron,20) else Switch(toggle,onCheckedChange=null)
    }
}
