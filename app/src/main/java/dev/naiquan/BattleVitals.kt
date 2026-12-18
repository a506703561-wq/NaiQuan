package dev.naiquan

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.NonSkippableComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.ceil

/** The two inset header cells face the opponent. Only one clock is shown,
 * and it follows the live phase instead of freezing at the time of the KO. */
internal fun Fight.vitalClock():String {
    val seconds=when(phase){
        Phase.INTRO -> return "准备 "+ceil(bout.intro-phaseTime).toInt().coerceAtLeast(1)
        Phase.BARRAGE -> barrageLeft
        Phase.FINISH -> finishLeft
        else -> when {
            training -> return "不限时"
            overtime -> return "加时"
            else -> time
        }
    }
    val left=ceil(seconds).toInt().coerceAtLeast(0)
    return "${left/60}:${number(left%60)}"
}

internal fun Fight.rivalState(mode:Mode,streak:Int):String = when {
    surge!=null -> "绝招"
    phase==Phase.BARRAGE || phase==Phase.FINISH -> "击倒"
    phase==Phase.INTRO && trail!=null -> "第${trail.node.depth+1}层"
    phase==Phase.INTRO && freeBoss!=null -> if(training)"陪练" else "首领"
    phase==Phase.INTRO && (mode==Mode.CHAOS || mode==Mode.ENDLESS) -> "连战 "+number(streak+1)
    phase==Phase.INTRO && level==22 -> "觉醒"
    phase==Phase.INTRO && level in Campaign.mainIds && !training -> "第${roundNumber(level)}关"
    level==0 || drill.isNotEmpty() || phase==Phase.INTRO && training -> "陪练"
    follow!=Follow.NONE -> "已破韧"
    moodVisible -> moodLabel
    transforming -> "变身"
    domain -> "领域"
    overtime -> "加时"
    else -> "对手"
}

/** The meter length never depends on its value, a damage callout or the
 * opponent's name. Fractional values must not announce 100 before a break. */
internal fun vitalPoints(points:Float):String = when {
    points<=0f -> "0"
    points<1f -> "<1"
    else -> points.toInt().coerceAtMost(100).toString()
}

@Composable private fun vitalGauge(name:String,value:Float,tone:Color,player:Boolean=false){
    Row(Modifier.fillMaxWidth().height(33.dp),verticalAlignment=Alignment.CenterVertically){
        label(name,21,tone,FontWeight.Bold)
        Box(Modifier.weight(1f).padding(start=10.dp)){meter(value/100f,tone,16,player)}
        Box(Modifier.width(54.dp),contentAlignment=Alignment.CenterEnd){
            label(vitalPoints(value),22,cloud,FontWeight.Bold)
        }
    }
}

@NonSkippableComposable
@Composable private fun pressureGauge(f:Fight){
    val waiting=f.follow==Follow.NONE && f.counter>0f && f.breakGate!=Gate.NONE
    val tone=when{ f.breakLocked->red; waiting->aqua; else->gold }
    Row(Modifier.fillMaxWidth().height(33.dp),verticalAlignment=Alignment.CenterVertically){
        label("破韧",21,tone,FontWeight.Black)
        Spacer(Modifier.width(10.dp))
        BreakTrack(f.breakValue/100f,f.breakGainAmount/100f,f.breakGainAge,
            if(waiting)f.openingFraction else f.phaseTime,f.breakLocked,waiting,tone,Modifier.weight(1f))
        Box(Modifier.width(54.dp),contentAlignment=Alignment.CenterEnd){
            label(vitalPoints(f.breakValue),24,tone,FontWeight.Black)
        }
    }
}

@NonSkippableComposable
@Composable private fun rivalDetails(f:Fight,plateLost:String){
    // The pressure meter is retired once the KO starts. Do not show an
    // empty pressure bar or an unbreakable plate on a defeated opponent.
    if(f.phase==Phase.BARRAGE || f.phase==Phase.FINISH){
        Box(Modifier.fillMaxWidth().height(66.dp),contentAlignment=Alignment.Center){
            label(if(f.phase==Phase.BARRAGE)"连打  ×${f.barrageHits}" else "终结一拳",25,gold,FontWeight.Black)
        }
        return
    }
    pressureGauge(f)
    Row(Modifier.fillMaxWidth().height(33.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(9.dp)){
        // Taunt buildup is independent of the mood cycle shown by the portrait.
        label("怒气",21,red,FontWeight.Bold)
        Box(Modifier.weight(1f)){meter(f.rage,red,16)}
        Box(Modifier.width(102.dp),contentAlignment=Alignment.CenterEnd){
            when{
                f.armor>0 || plateLost.isNotEmpty() -> Row(verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(5.dp)){
                    label(if(f.armor>0)"护甲 ${f.armor}" else "破甲",20,cloud,FontWeight.Bold)
                    if(plateLost.isNotEmpty())label(plateLost,18,gold,FontWeight.Bold)
                }
                f.breakGainAge<.82f && f.breakGainAmount>0f && f.follow==Follow.NONE ->
                    label("破韧 "+gainText(f.breakGainAmount),18,gold,FontWeight.Bold)
                f.rage>0f -> label(vitalPoints(f.rage*100f)+"%",20,red,FontWeight.Bold)
                else -> Unit
            }
        }
    }
}

internal fun Fight.rivalName():String = trail?.takeIf { it.master }?.title ?: bossLogic?.kind?.label ?:
    if(phase==Phase.INTRO)Campaign[bout.id].name else names[foe]

@NonSkippableComposable
@Composable private fun vitalHeader(g:Club,f:Fight,player:Boolean){
    val boss=f.bossLogic?.kind
    val name=if(player)"你" else f.rivalName()
    val score=if(player)f.score else f.enemyScore
    val clock=if(player)f.vitalClock() else f.rivalState(g.mode,g.streak)
    val timerColor=when{
        !player && f.surge==null && f.moodVisible -> f.moodTone
        player && clock.startsWith("0:0") -> red
        else -> gold
    }
    Row(Modifier.fillMaxWidth().height(54.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(8.dp)){
        if(player)soulGloveIcon(g.wornSoulGlove,Modifier.size(52.dp))
        if(!player){
            Column(Modifier.width(106.dp),horizontalAlignment=Alignment.CenterHorizontally){
                label(clock,24,timerColor,FontWeight.Black)
                if(f.surge==null && f.moodVisible)Box(Modifier.width(66.dp).height(4.dp).background(sub.copy(alpha=.32f))){
                    Spacer(Modifier.fillMaxHeight().fillMaxWidth(f.moodRemaining.coerceIn(0f,1f)).background(timerColor))
                }
            }
        }
        Column(Modifier.weight(1f),horizontalAlignment=if(player)Alignment.Start else Alignment.End){
            label(name,24,if(player)aqua else red,FontWeight.Black)
            if(f.trail?.master==true)
                label(if(player)"限时击倒" else "超时判负",18,gold,FontWeight.Bold)
            else label("$score 分",18,cloud,FontWeight.Bold)
        }
        if(player)label(clock,if(clock.startsWith("准备"))26 else 30,timerColor,FontWeight.Black)
        else rivalPortrait(if(f.phase==Phase.INTRO)f.bout.form else f.foe,boss,52)
    }
}

/** These are passive attachments. Keep their 320 × 204 dp footprint stable
 * through the entrance, armour loss, shield depletion and phase changes. */
@NonSkippableComposable
@Composable internal fun BattleVitals(g:Club,f:Fight,player:Boolean,body:Modifier){
    val readout=remember(f,f.overtime){FightReadout(f)}
    readout.sample(f,g.time)
    val accent=if(player)aqua else red
    Column(body.height(204.dp).background(ink.copy(alpha=.96f),RoundedCornerShape(15.dp))
        .drawBehind{
            val x=if(player)0f else size.width
            val direction=if(player)1f else -1f
            val inset=14.dp.toPx()
            val lineY=2.dp.toPx()
            // Two short cuts at the end of the team colour stripe.
            fun stroke(start:Float,end:Float)=drawLine(accent,
                Offset(x+direction*(inset+start.dp.toPx()),lineY),
                Offset(x+direction*(inset+end.dp.toPx()),lineY),4.dp.toPx())
            stroke(0f,130f);stroke(135f,145f);stroke(150f,155f)
        }.padding(horizontal=14.dp,vertical=10.dp)){
        vitalHeader(g,f,player)
        if(player)healthStrip(f.hp,f.maxHp.toFloat(),readout.hpLost,f.power?.shield ?: 0f,readout.shieldLost,true)
        else healthStrip(f.enemyHp,f.maxEnemyHp,readout.enemyLost,f.foeShield,readout.foeShieldLost,false)
        Spacer(Modifier.height(6.dp))
        if(player){
            vitalGauge("耐力",f.stamina,cloud,true)
            vitalGauge("能量",f.energy.toFloat(),gold,true)
        }else {
            val surge=f.surge
            if(surge!=null)SurgeGauge(surge) else rivalDetails(f,readout.plateLost)
        }
    }
}
