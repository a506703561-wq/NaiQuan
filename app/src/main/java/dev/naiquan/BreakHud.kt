package dev.naiquan

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.NonSkippableComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sin

private val fire=Color(0xFFFF9F46) // design-style: fixed-figma-color NaiQuan · pressure highlight
private val cream=Color(0xFFFFF5C9) // design-style: fixed-figma-color NaiQuan · contact highlight
private val shade=Color(0xFF17172F) // design-style: fixed-figma-color NaiQuan · split outline
private val slot=Color(0xFF454862) // design-style: fixed-figma-color NaiQuan · empty slot
private val mint=Color(0xFFA4F6AD) // design-style: fixed-figma-color NaiQuan · exposed guard

private const val GAIN_TIME=.82f
private const val STOP_TIME=.82f
private const val EXPIRED_TIME=.94f
private const val CELLS=10

// Balance keeps its reservation until the follow-up ends. Once the counter
// has been spent, neither the timer nor the request for another hit applies.
private val Fight.waitingForBreak get()=follow==Follow.NONE && counter>0f && breakGate!=Gate.NONE
private val Fight.showGain get()=breakGainAge<GAIN_TIME && breakGainAmount>0f
private val Fight.guardLesson get()=drill=="GUARD"
private val Fight.criticalBreak get()=!guardLesson && breakValue>=75f
private val Fight.meterOnly get()=resuming || stun>0f || stiff>0f || flight>0f || transforming || taunting
private val Fight.finalGuardBeat get()=guard!=Guard.NONE && qte<=perfectWindow

internal val Fight.moodTone:Color get()=mood.hudTone
internal val Mood.hudTone:Color get()=when(this){
    Mood.NORMAL -> aqua
    Mood.ANGRY -> fire
    Mood.WEAK -> mint
}

private val Fight.breakTone get()=when {
    follow!=Follow.NONE -> gold
    breakLocked -> red
    waitingForBreak -> aqua
    criticalBreak -> fire
    else -> gold
}

// Recovery can leave a fractional point before a capped hit. Never display
// a zero or a whole point for a gain of only a few tenths.
internal fun gainText(value:Float):String {
    val n=(value*10f).roundToInt()
    return when {
        n==0 -> "不足0.1"
        n%10==0 -> "+${n/10}"
        else -> "+${n/10}.${n%10}"
    }
}
private fun tenths(value:Float):String {
    val n=ceil(value*10f-.0001f).toInt().coerceAtLeast(if(value>0f)1 else 0)
    return "${n/10}.${n%10} 秒"
}

private val Fight.breakGap get()=ceil(100f-breakValue).toInt().coerceAtLeast(0)
private val Fight.gapText get()=if(breakGap>0)"还差 $breakGap 点" else "破韧条已满"

// The main prompt owns attack type, hand, pursuit and evasion. Offer an
// exposed location only when doing so cannot contradict a higher priority cue.
private val Fight.nextBreakAim:String get(){
    if(guardLesson)return "打肚皮"
    if(counter>0f)return opening?.let{ "打${it.label}金圈" } ?: "瞄准金圈"
    if(fakeRetreat)return "等反扑"
    if(feinting || weaving)return "看清再打"
    if(canDash)return "直拳追上"
    weakPhaseTarget?.let{return "打${it.label}"}
    if(moodVisible && mood==Mood.ANGRY && moodAge<2f && (comboStep==0 || nextPunch==null))return "先防守"
    val aim=comboAim?.takeUnless{blocks(it)} ?: weak
    if(aim!=null)return "打${aim.label}"
    return when(guardPart){
        Part.HEAD -> "换打肚皮"
        Part.BELLY -> "换打脸颊"
        else -> "打没挡住的地方"
    }
}

/** Ten notches at ten points each. The newly earned slice flashes exactly
 * once. Hairline cracks split at 50, 75 and 90 without resembling armour HP. */
@Composable internal fun BreakTrack(fraction:Float,gain:Float,age:Float,beat:Float,
                                   locked:Boolean,waiting:Boolean,color:Color,modifier:Modifier){
    Spacer(modifier.height(26.dp).drawBehind{
        val h=size.height
        val w=size.width
        val gap=(h*.115f).coerceAtMost(w*.014f)
        val cell=(w-gap*CELLS)/CELLS
        val fill=fraction*CELLS
        val old=(fraction-gain)*CELLS
        val intensity=(1f-age/.51f).coerceIn(0f,1f)
        val thin=h*.074f
        val pulse=if(fraction>=.75f && !locked && !waiting).045f*(1f+sin(beat*7f)) else 0f
        val top=if(waiting).06f*h else (.16f-pulse-.055f*intensity)*h
        val ht=if(waiting).62f*h else h-2f*top
        drawRect(shade)
        // Two groups of five. Put the gaps outside the point scale so a
        // small gain cannot disappear behind a divider at a notch boundary.
        for(i in 0 until CELLS){
            val x=(cell+gap)*i+if(i>=CELLS/2)gap else 0f
            val width=(fill-i).coerceIn(0f,1f)*cell
            drawRect(slot,Offset(x,top),Size(cell,ht))
            if(width<=0f)continue
            drawRect(color,Offset(x,top),Size(width,ht))
            drawRect(cream.copy(alpha=.72f),Offset(x,top),Size(width,thin))
            drawRect(shade.copy(alpha=.33f),Offset(x,top+ht-2f*thin),Size(width,2f*thin))
            if(intensity>0f && old<i+1){
                val start=(old-i).coerceIn(0f,1f)*cell
                if(start<width)drawRect(cream.copy(alpha=.92f*intensity),
                    Offset(x+start,top),Size(width-start,ht))
            }
        }
        fun crack(at:Float){
            val x=w*at
            val a=Offset(x+2f*thin,top-thin)
            val b=Offset(x-2.1f*thin,h*.47f)
            val c=Offset(x+1.1f*thin,h*.56f)
            val d=Offset(x-2.4f*thin,h-top+thin)
            drawLine(shade,a,b,thin*1.75f)
            drawLine(shade,b,c,thin*1.8f)
            drawLine(shade,c,d,thin*1.7f)
            drawLine(shade,b,Offset(x-4.2f*thin,h*.36f),thin)
        }
        if(!waiting){
            if(fraction>=.50f)crack(.35f)
            if(fraction>=.75f)crack(.65f)
            if(fraction>=.90f)crack(.85f)
        }
        if(locked || waiting){
            // A lock has hard stops, a counter has a travelling time edge.
            if(locked){
                // Mark the last cell without painting over the 99 points.
                drawLine(cream,Offset(w-cell,thin*.5f),Offset(w,thin*.5f),thin)
                drawLine(cream,Offset(w-cell,h-thin*.5f),Offset(w,h-thin*.5f),thin)
            }else{
                val x=w*beat.coerceIn(0f,1f)
                // The reservation is still at 100. Only this time rail drains.
                drawRect(slot,Offset(0f,h*.78f),Size(w,h*.22f))
                if(x>0f)drawRect(cream,Offset(0f,h*.78f),Size(x,h*.22f))
            }
        }
    })
}

@NonSkippableComposable
@Composable internal fun BreakStrip(f:Fight,secondary:String){
    val fb=f.breakFeedback
    val waiting=f.waitingForBreak

    val tone=f.breakTone
    val gain=if(f.showGain)gainText(f.breakGainAmount) else ""
    val prefix=if(gain.isEmpty())"" else "$gain · "
    val stopped=fb.stoppedAge<STOP_TIME
    val message=when{
        f.bracedReturn && f.breakValue>=99f -> "已蓄到 99 · 等它出招"
        f.bracedReturn && f.guardPart==Part.BELLY -> "回场护腹 · 打胸口"
        f.meterOnly -> gain
        f.breakLocked -> when{
            f.readRing==ReadRing.HIT -> "锁在 99 · 打红圈"
            f.readRing==ReadRing.EVADE -> "锁在 99 · 先闪避"
            f.finalGuardBeat -> "锁在 99 · 先防守"
            stopped || fb.cappedAge<STOP_TIME -> "+0 · 霸体锁定"
            else -> prefix+"霸体锁定"
        }
        waiting -> {
            val action=when{
                stopped -> if(f.breakGate==Gate.BLOCK)"被挡 · 换部位" else "被挡 · 打金圈"
                f.breakGate==Gate.BLOCK -> prefix+"再打中"
                f.ranked -> prefix+"打准金圈"
                fb.cappedAge<STOP_TIME -> "未暴击 · 打金圈"
                else -> prefix+"要暴击"
            }
            action+"  "+tenths(f.counter)
        }
        // Do not compete with a shield or invite an attack while stunned.
        f.qte>0f -> if(stopped)"被挡 +0" else f.flankInterruptNote ?: gain
        fb.expiredAge<EXPIRED_TIME -> if(fb.falling)"反击超时 · 回落中" else "反击超时"
        stopped -> "被挡 +0 · "+f.nextBreakAim.ifEmpty{"换部位"}
        f.guardLesson && f.breakValue>=99f -> prefix+"练习上限 · 打肚皮"
        f.showGain && fb.alsoBlocked -> "$gain · 被挡 +0"
        f.showGain && f.criticalBreak -> prefix+f.gapText
        f.showGain -> fb.source.label+" "+gain
        fb.falling -> if(f.criticalBreak)"回落中 · "+f.gapText else "破韧进度回落"
        f.criticalBreak -> {
            val aim=f.nextBreakAim
            if(aim.isEmpty())f.gapText else f.gapText+" · "+aim
        }
        else -> secondary
    }
    // The persistent ten-cell meter is on the rival panel. The centre is
    // reserved for the current action, including the reason a hit was blocked.
    Box(Modifier.fillMaxWidth().height(32.dp),contentAlignment=Alignment.Center){
        if(message.isNotEmpty())label(message,if(message.length>19)19 else 22,
            if(f.showGain || waiting || f.breakLocked || f.criticalBreak)tone else cream,FontWeight.Bold)
    }
}

