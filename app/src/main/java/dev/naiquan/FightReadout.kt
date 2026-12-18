package dev.naiquan

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.NonSkippableComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

// The scoreboard is drawn less often than the fight advances. Read the net
// change between displays, after armour, shields and the remaining-HP cap.
private fun amount(value:Float):String {
    val tenths=(value.coerceAtLeast(0f)*10f).roundToInt()
    return when{
        tenths==0 && value>0f->"<0.1"
        tenths%10==0->(tenths/10).toString()
        else->"${tenths/10}.${tenths%10}"
    }
}

internal class FightReadout(f:Fight) {
    private class Loss(private var before:Float,private val cumulative:Boolean=false){
        private var until=0f
        var note="";private set
        fun sample(value:Float,now:Float){
            val change=if(cumulative)value-before else before-value
            if(change>0f){
                note="−"+amount(change)
                until=now+.86f
            }else if(change<0f || now>until)note=""
            before=value
        }
    }
    private val player=Loss(f.hp)
    private val enemy=Loss(f.enemyHp)
    // A counter can replenish a shield in the same frame that it absorbs a hit.
    private val ours=Loss(f.power?.absorbedTotal ?: 0f,cumulative=true)
    private val theirs=Loss(f.foeShield)
    private val plate=Loss(f.armor.toFloat())
    fun sample(f:Fight,now:Float){
        player.sample(f.hp,now)
        enemy.sample(f.enemyHp,now)
        ours.sample(f.power?.absorbedTotal ?: 0f,now)
        theirs.sample(f.foeShield,now)
        plate.sample(f.armor.toFloat(),now)
    }
    val hpLost get()=player.note
    val enemyLost get()=enemy.note
    val shieldLost get()=ours.note
    val foeShieldLost get()=theirs.note
    val plateLost get()=plate.note
}

/** Keep the whole illustrated bar visible. Only drop the denominator during
 * an actual hit, so damage and shield loss never shrink or obscure the bar. */
internal fun vitalHealth(hp:Float,maxHp:Float,lost:String,shield:Float,absorbed:String):Pair<String,String>{
    val cap=if(lost.isEmpty() && absorbed.isEmpty())"/"+amount(maxHp) else ""
    val protection=when{
        shield>0f -> "盾 "+amount(shield)+(if(absorbed.isEmpty())"" else " $absorbed")
        absorbed.isNotEmpty() -> "盾 $absorbed"
        else -> ""
    }
    return "生命 "+amount(hp)+cap to protection
}

@Composable internal fun healthStrip(hp:Float,maxHp:Float,lost:String,shield:Float,absorbed:String,player:Boolean){
    val (health,protection)=vitalHealth(hp,maxHp,lost,shield,absorbed)
    Row(Modifier.fillMaxWidth().height(34.dp),
        horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
        label(health,24,if(hp<=maxHp*.2f)gold else cloud,FontWeight.Black)
        if(lost.isNotEmpty())label(lost,21,if(player)red else gold,FontWeight.Black)
        if(protection.isNotEmpty())label(protection,18,aqua,FontWeight.Bold)
    }
    meter(hp/maxHp.coerceAtLeast(1f),if(player)aqua else red,24,player)
}

internal fun styleTip(form:Int,awakened:Boolean=false,boss:TrailBoss?=null,readRings:Boolean):String {
    if(boss!=null)return "首领破招 · "+boss.tip
    val card=FrogStyle.card(form,awakened,readRings)
    return "${card.title}  ·  破招  ${card.tactic}"
}

internal fun TrailMatch.routeTitle():String{
    val route=if(rank<0)difficulty.label else "难度 $rank"
    val target=if(master)"抢店挑战" else node.kind.label
    return "$route  ·  第 ${node.depth+1} 层  ·  $target"
}

private fun TrailBuild.kitText():String {
    val gear=listOfNotNull(glove,armor,charm).joinToString("  /  "){it.title}
    val boons=items.count{it.slot==TrailSlot.BOON}
    return "装备  "+gear.ifEmpty{"未装备"}+if(boons>0)"   ·   $boons 项祝福" else ""
}

@Composable private fun trailLoadout(build:TrailBuild,shield:Float,foeShield:Float,health:Float,enemy:Float,maxEnemy:Float,pierce:Int){
    val ours="生命 ${amount(health)}/${build.maxHp}"+if(shield>0f)"  盾 ${amount(shield)}" else ""
    val rival="对手 ${amount(enemy)}/${amount(maxEnemy)}"+if(foeShield>0f)"  盾 ${amount(foeShield)}" else ""
    Row(horizontalArrangement=Arrangement.spacedBy(26.dp)){
        label(ours,21,aqua,FontWeight.Bold)
        label(rival,21,red,FontWeight.Bold)
    }
    label(build.kitText()+if(pierce>0)"   ·   削甲 +$pierce" else "",19,cloud)
}

@Composable internal fun ControlsUi.trailBrief(ticket:TrailMatch){
    val bout=Campaign[ticket.node.level]
    val initial=remember(ticket){TrailPower(ticket.build)}
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(18.dp)){
        rivalPortrait(bout.form,ticket.boss,116)
        Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(5.dp)){
            label(if(ticket.master)"限时击倒蛙大师，超时即远征失败" else styleTip(bout.form,bout.id==22,ticket.boss,b.readRings),22,gold,FontWeight.Bold)
            ticket.boss?.let{label(it.surgeWarning+"  ·  绝招无法打断",20,cloud,FontWeight.Bold)}
            trailLoadout(ticket.build,if(ticket.rank>=0)ticket.stats.totalShield.toFloat() else initial.shield,ticket.foeShield,ticket.hp.toFloat(),
                ticket.maxEnemyHp,ticket.maxEnemyHp,initial.pierce)
            label(when{
                ticket.foeShield>0f && bout.armor>0->"护盾先吸收伤害  ·  ${bout.base.label} ${bout.armor} 层甲，重拳削得快"
                ticket.foeShield>0f->"先打掉对手的护盾，再扣生命。"
                bout.armor>0->"护甲在${bout.base.label}，用重拳破甲。"
                else->"本场剩余生命带到下一层。"
            },19,sub)
        }
    }
}

@NonSkippableComposable
@Composable internal fun trailPause(ticket:TrailMatch,f:Fight){
    Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(3.dp)){
        val power=f.power
        trailLoadout(ticket.build,power?.shield ?: 0f,f.foeShield,f.hp,f.enemyHp,f.maxEnemyHp,power?.pierce ?: 0)
        val absorption=power?.absorbedTotal ?: 0f
        val foeAbsorption=ticket.foeShield-f.foeShield
        if(absorption>0f || foeAbsorption>0f)
            label("本场护盾吸收    你 ${amount(absorption)}   /   对手 ${amount(foeAbsorption)}",18,aqua)
    }
}

// Boss advice can replace a passive weak-point label, never a live action.
internal fun Fight.neutralForAdvice()=phase==Phase.FIGHT && surge==null && !resuming && !rescue && !overtime &&
    guard==Guard.NONE && qte<=0f && readRing==null && follow==Follow.NONE && stun<=0f && stiff<=0f &&
    !transforming && !taunting && !willRebound && !bracedReturn && flight<=0f && !enemyDazed &&
    !domain && breach<=0f && !ultimateCharging && counter<=0f && weakPhaseTarget==null && !guarding &&
    !fakeRetreat && !feinting && !weaving && !retreating && !canDash && !realmReady && aura<=0f &&
    comboStep<=0 && nextPunch==null && readFeedback.isEmpty() && armor<=0 && anim<=0f

// The pause surface already has room for two short lines. Never move the
// pause key when a buff expires or when a new reaction window opens.
@NonSkippableComposable
@Composable internal fun fightNote(f:Fight,now:Float){
    val power=f.power
    val entrySerial=remember(f){power?.serial}
    val effectStart=remember(f,power?.serial){if(power?.serial==entrySerial)Float.NEGATIVE_INFINITY else now}
    val effect=when{
        power==null || now-effectStart>=1.15f->""
        power.pierce>0 && f.hitArmor && f.anim>0f->"破甲强化 +${power.pierce}"
        else->power.last
    }
    val boss=f.bossLogic
    val card=f.school.card
    val answering=f.qte>0f && f.guard!=Guard.NONE
    val quiet=f.stun>0f || f.stiff>0f || f.rescue || f.domain || f.overtime ||
        f.transforming || f.flight>0f || f.breach>0f || f.taunting || f.weakPhaseTarget!=null ||
        f.counter>0f || f.comboStep>0 || f.readFeedback.isNotEmpty() || f.rallyTip!=null || f.guarding
    val status=when{
        f.phase!=Phase.FIGHT || f.paused || f.resuming || f.surge!=null->""
        f.rikaAssist->when{
            f.readRing==ReadRing.EVADE->"侧闪"
            f.guard==Guard.LEFT->"左侧格挡"
            else->"右侧格挡"
        }
        effect.isNotEmpty()->effect
        !answering && f.follow==Follow.NONE && f.school.hint.startsWith("破解")->f.school.hint
        quiet || f.follow!=Follow.NONE->""
        boss!=null->when(boss.kind){
            TrailBoss.RIFT->"裂痕 ${boss.cracks}/3"
            TrailBoss.ECHO->if(boss.echoRead)"拳路已被识破" else "观察拳路中"
            TrailBoss.ORBIT->if(boss.split)"分体合抱" else "第 ${boss.phase} 阶段"
        }
        answering->f.school.hint
        f.armor>0 || f.fakeRetreat || f.weaving || f.feinting || f.bracedReturn->""
        else->f.school.hint
    }
    Box(Modifier.size(184.dp,66.dp),contentAlignment=Alignment.Center){
        if(status.isEmpty())return@Box
        val heading=when{
            f.rikaAssist->"里香追击"
            effect.isNotEmpty()->"装备效果"
            boss!=null->boss.kind.label
            else->card.title
        }
        Column(Modifier.fillMaxWidth().background(ink.copy(alpha=.88f),RoundedCornerShape(15.dp))
            .padding(horizontal=4.dp,vertical=5.dp),horizontalAlignment=Alignment.CenterHorizontally){
            if(status.length<=9 && !status.startsWith(heading))label(heading,16,sub,FontWeight.Bold)
            label(status,if(status.length>9)17 else 19,
                if(f.rikaAssist) { if(f.readRing==ReadRing.EVADE)gold else aqua } else if(effect.isNotEmpty())gold else aqua,
                FontWeight.Bold)
        }
    }
}
