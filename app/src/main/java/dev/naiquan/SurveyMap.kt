package dev.naiquan

import android.content.pm.PackageManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.*

@Composable internal fun ControlsUi.surveyMap(game:Club){
    val walk=game.arena.walk
    val deck=game.arena.keys
    val guide=game.scanGuide
    val hands=game.context.checkSelfPermission(Motion.HAND)==PackageManager.PERMISSION_GRANTED
    val pads=game.motion.controllers
    val drawTick=remember(walk){mutableIntStateOf(0)}
    DisposableEffect(walk){
        walk.redraw={drawTick.intValue++}
        onDispose{
            deck.mapBounds=Rect.Zero
            walk.redraw=null
            walk.end()
        }
    }
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(18.dp)){
        Canvas(Modifier.size(SurveyProjection.WIDTH.dp,SurveyProjection.HEIGHT.dp)
            .clip(RoundedCornerShape(18.dp)).background(ink.copy(alpha=.80f))
            .semantics{contentDescription="擂台俯视图，可拖动围绳或角点"}
            .onGloballyPositioned{
                val pos=it.positionInRoot()
                deck.mapBounds=Rect(pos.x,pos.y,pos.x+it.size.width,pos.y+it.size.height)
            }
            .pointerInput(walk){
                // One platform pointer owns a ray stroke. A physical poke
                // acquired by KeyDeck must not be reinterpreted as a ray.
                var captured=false
                try{
                    awaitPointerEventScope {
                        while(true){
                            val down=awaitPointerEvent().changes.firstOrNull{
                                it.pressed && !it.previousPressed && !it.isConsumed
                            } ?: continue
                            if(!deck.canStartNativeMap() || size.width<1 || size.height<1)continue
                            if(!walk.begin(down.position.x/size.width,down.position.y/size.height))continue
                            captured=true
                            down.consume()
                            while(walk.busy && !walk.gaze.dragging){
                                val event=awaitPointerEvent().changes.firstOrNull{it.id==down.id} ?: break
                                if(!event.pressed || !game.motion.headValid)break
                                walk.drag(event.position.x/size.width,event.position.y/size.height)
                                event.consume()
                            }
                            if(!walk.gaze.dragging)walk.end()
                            captured=false
                        }
                    }
                }finally{if(captured && !walk.gaze.dragging)walk.end()}
            }){
            drawTick.intValue
            drawSurvey(walk)
        }
        Column(Modifier.width(307.dp),horizontalAlignment=Alignment.CenterHorizontally,
            verticalArrangement=Arrangement.spacedBy(10.dp)){
            title("扫描房间",guide.status)
            val area=String.format(Locale.ROOT,"%.1f",walk.area)
            label("$area ㎡  ·  贴墙 ${game.arena.wallSegments} 段",23,aqua,FontWeight.Bold)
            val padEdit=walk.gaze.controllerSide!=0 || pads && !walk.gaze.dragging
            label(when{
                padEdit && walk.busy && !walk.gaze.dragging->"移动手柄调整小地图"
                else->guide.prompt
            },20,cloud)
            label(when{
                walk.gaze.controllerSide!=0->"转动手腕或前后推拉"
                walk.gaze.dragging->"前后推拉也可调整"
                padEdit->"射线对准围绳或角柱"
                !hands->"可用手柄射线，或开启手部追踪"
                else->"看向围绳或角柱，捏住拖动"
            },20,gold,FontWeight.Bold)
            label(if(padEdit && !walk.busy && walk.gaze.pick==null)"按住扳机拖动，松开确认"
                else "也可直接拖动小地图的边或角",18,sub)
            if(!hands || guide.requestPermission)Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                if(!hands)key("手部权限",false,146){game.permission()}
                if(guide.requestPermission)key("空间权限",false,146){game.requestSpace()}
            }
            else label("随时可点「完成扫描」",19,sub)
        }
    }
}

private fun DrawScope.drawSurvey(walk:WalkDraft){
    val map=walk.map
    val edges=walk.edges
    val unit=size.width/SurveyProjection.WIDTH
    fun at(p:Footprint)=Offset(map.x(p)*unit,map.y(p)*unit)
    val grid=map.scale*unit*when{
        map.scale<18f -> 2f
        map.scale<52f -> 1f
        else -> .5f
    }
    if(grid>0f){
        val color=sub.copy(alpha=.11f)
        var x=center.x%grid
        while(x<size.width){drawLine(color,Offset(x,0f),Offset(x,size.height),unit);x+=grid}
        var y=center.y%grid
        while(y<size.height){drawLine(color,Offset(0f,y),Offset(size.width,y),unit);y+=grid}
    }
    if(edges.isEmpty())return
    val loop=Path()
    for((i,e) in edges.withIndex()){
        val a=at(e.a)
        if(i==0)loop.moveTo(a.x,a.y) else loop.lineTo(a.x,a.y)
    }
    loop.close()
    drawPath(loop,aqua.copy(alpha=.075f))
    for(e in walk.walls)if(e.type==LineType.WALL)
        drawLine(sub.copy(alpha=.36f),at(e.a),at(e.b),2.5f*unit,StrokeCap.Round)
    val trace=walk.trail
    for(i in 1 until trace.size)
        drawLine(cloud.copy(alpha=.52f),at(trace[i-1]),at(trace[i]),2.6f*unit,StrokeCap.Round)
    for((i,e) in edges.withIndex()){
        val hot=i==walk.selected && !walk.corner
        val c=when{hot->cloud;e.type==LineType.WALL->aqua;else->gold}
        val a=at(e.a);val b=at(e.b)
        if(hot)drawLine(gold.copy(alpha=.35f),a,b,19f*unit,StrokeCap.Round)
        drawLine(c,a,b,(if(hot)7f else 4.2f)*unit,StrokeCap.Round)
        if(e.length*map.scale>54f){
            val mid=at(e.center)
            val arm=(b-a)*(8f*unit/(b-a).getDistance())
            drawLine(ink,mid-arm,mid+arm,12f*unit,StrokeCap.Round)
            drawLine(c,mid-arm,mid+arm,6f*unit,StrokeCap.Round)
        }
    }
    for((i,e) in edges.withIndex()){
        val a=at(e.a)
        val hot=i==walk.selected && walk.corner
        if(hot)drawCircle(gold.copy(alpha=.35f),19f*unit,a)
        drawCircle(ink,(if(hot)12f else 8.4f)*unit,a)
        drawCircle(if(hot)gold else cloud,(if(hot)9f else 5.4f)*unit,a)
    }
    // Direction arrow in the original scan frame, not the moving panel frame.
    val p=at(walk.player)
    val v=(at(walk.player+walk.heading)-p)*(unit/(map.scale*unit))
    val w=Offset(-v.y,v.x)
    val tip=p+v*18f;val base=p+v*5f
    val arrow=Path().apply{
        moveTo(tip.x,tip.y)
        lineTo(base.x+w.x*7f,base.y+w.y*7f)
        lineTo(base.x-w.x*7f,base.y-w.y*7f)
        close()
    }
    drawPath(arrow,cloud)
    drawCircle(ink,9f*unit,p)
    drawCircle(cloud,6f*unit,p)
}
