package dev.naiquan

import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.NonSkippableComposable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Reference cards share the lesson art and the real practice entry points.
 * This is a view over the existing pause screen, never a second live match. */
internal enum class GuideTopic(
    val tab:String,val headline:String,val action:String,val result:String,
    vararg val exercises:GymSkill
){
    INPUT("操作","按按钮与出拳","",""),
    POWER("重拳","收拳后直接加速，或握拳等亮金",
        "$CHARGE_POSTURE，0.6 秒不出拳就蓄满。一次只蓄一手。",
        "护脸时也能蓄力。张掌取消蓄力。快拳打完要收回。",GymSkill.HEAVY),
    DEFENSE("防守","经典防守 · 看护盾方向，等来拳落下",
        "左盾抬左拳，右盾抬右拳。两侧合抱时双拳分开，正面来拳时收拢。",
        "金段再做动作可完美防守。选「闪避」看怎么低头和侧移。",GymSkill.READ,GymSkill.ARMOR),
    DODGE("闪避","看黄圈箭头，移动头和身体",
        "先平视前方。向下箭头就屈膝下沉，横箭头就向任一侧移。",
        "保持到两圈重合，来拳过去后回正。",GymSkill.READ),
    BREAK("破韧","打空当削韧，满 100 点可追打",
        "轻拳被挡不加点。换打露出的部位，或用重拳压住护架。",
        "完美格挡攒满还要再命中。完美闪避攒满还要再暴击。",GymSkill.GUARD),
    FOLLOW("追打","看清追打类型，按提示出拳",
        "胸腹红圈 4 秒打中 6 拳。两靶各 2 秒，换靶保留进度，首靶也能打满。",
        "红圈直接打，跟拳看左右手和方向。金色移动靶要蓄满再打。",GymSkill.RUSH,GymSkill.CHAIN,GymSkill.TARGET),
    DASH("进退","真撤打直拳，假撤等反扑",
        "它向后拉开距离时，原地打普通直拳就能自动追上，不耗能量。",
        "前脚蹬地是假撤。先别追，等它反扑时按提示防守。"),
    MOOD("阶段","看奶蛙头像下的状态和剩余时间",
        "常态基础时长 10 至 14 秒。发怒时连攻更密，按提示逐拍应对。",
        "虚弱约 8 至 11 秒，适合连招。金靶标出的整个部位都能打。"),
    STUN("眩晕","两拳一高一低，交换高度 6 次",
        "握紧双拳，放在胸前。一拳上提时，另一拳同时下移。",
        "两只手都要动。恢复后打亮起的部位，打断奶蛙的嘲讽。",GymSkill.ESCAPE),
    TAUNT("挑衅","两拳分开举过头，激怒奶蛙",
        "没有来拳时保持姿势可得技巧分。奶蛙的红条会随怒气上涨。",
        "挑衅时无法格挡，受击更重。看到来拳，马上收回双拳。"),
    DOMAIN("破域","领域内攒满 6 点，3 秒内打中重拳",
        "格挡加 1 点，完美格挡加 2 点。打断或完美闪避也能攒点。",
        "重拳打任意部位都能破域。打脸颊金圈伤害更高。",GymSkill.BREACH),
    ENERGY("能量","白条是耐力，金条是能量",
        "一直格挡会消耗耐力，放下双拳能恢复。完美防守和连招能攒能量。",
        "直拳追击不耗能量。完成真结局后可用满能量展开拳域。"),
    FINISH("终结","抬头看空中红圈 · 六段亮满后循环",
        "红圈只在胸腹，共 3 或 5 靶，每靶 1.5 秒。每拳命中加 10 分，拳数不限。",
        "终结一拳收拳握紧 0.3 秒，亮金挥出。实战超时自动出拳，练习需主动打。",GymSkill.FINISH),
    SCORE("计分","击倒对手，或在时间结束时比分领先",
        "打弱点、接连招、完美防守都能多得分。平分时加时，一击决胜。",
        "胜利才通关。两颗挑战星可分局拿，最快通关和最高技巧分分别记录。")
}

internal fun Club.suggestGuide():GuideTopic {
    val f=fight
    if(page==Page.PAUSE && f!=null){
        when{
            f.readRing==ReadRing.EVADE || f.dodgeLesson -> return GuideTopic.DODGE
            f.readRing!=null || practice?.skill==GymSkill.READ->return GuideTopic.DEFENSE
            f.violetBeat>0 || f.sideShields -> return GuideTopic.DEFENSE
            f.rescue->return GuideTopic.DEFENSE
            f.phase==Phase.FINISH || f.phase==Phase.BARRAGE->return GuideTopic.FINISH
            f.follow==Follow.RUSH && (motion.left!=null || motion.right!=null)->return GuideTopic.FOLLOW
            !motion.both && !f.resolved->return GuideTopic.INPUT
            f.stun>0f || f.taunting->return GuideTopic.STUN
            f.breach>0f || f.domain->return GuideTopic.DOMAIN
            f.follow!=Follow.NONE->return GuideTopic.FOLLOW
            f.weakPhaseTarget!=null->return GuideTopic.MOOD
            f.stiff>0f || f.aura>0f->return GuideTopic.ENERGY
            f.breakGate!=Gate.NONE || f.breakLocked->return GuideTopic.BREAK
            f.qte>0f || f.level==0 && f.lesson in 2..4->return GuideTopic.DEFENSE
            f.canDash || f.fakeRetreat->return GuideTopic.DASH
            f.mood!=Mood.NORMAL && f.phase==Phase.FIGHT && !f.domain && !f.overtime->return GuideTopic.MOOD
            f.level==0->return GuideTopic.POWER
            f.resolved || f.overtime->return GuideTopic.SCORE
            practice==null->return if(f.breakValue>0f)GuideTopic.BREAK else GuideTopic.DEFENSE
        }
    }
    val skill=practice?.skill ?: GymSkill.entries.getOrNull(gymIndex)
    return GuideTopic.entries.firstOrNull{skill!=null && skill in it.exercises} ?: GuideTopic.POWER
}

private val hitTone=Color(0xFFFF4058) // design-style: fixed-figma-color NaiQuan · hit ring
private val evadeTone=Color(0xFFFFD52F) // design-style: fixed-figma-color NaiQuan · evade ring

@Composable private fun ringLegend(){
    Row(horizontalArrangement=Arrangement.spacedBy(26.dp)){
        label("红 · 直接打标记",23,hitTone,FontWeight.Black)
        label("黄 · 低头或侧闪",23,evadeTone,FontWeight.Black)
    }
}

/** Two alternative poses for a single defense. Mirroring the existing
 * rear-view illustration keeps the raised hand on the player's side. */
@Composable private fun eitherGuardArt(){
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(30.dp)){
        repeat(2){index->
            val left=index==0
            if(!left)label("或",27,gold,FontWeight.Black)
            Column(horizontalAlignment=Alignment.CenterHorizontally){
                cell(R.drawable.coach_stance,4,3,3,Modifier.size(177.dp,118.dp)
                    .graphicsLayer{scaleX=if(left)1f else -1f},trim=.012f)
                label(if(left)"左拳护左脸" else "右拳护右脸",22,aqua,FontWeight.Bold)
            }
        }
    }
}

/** Contextual details may change with input source and the paused state.
 * The action row and tab geometry stay fixed during these changes. */
@NonSkippableComposable
@Composable internal fun ControlsUi.playGuide(topic:GuideTopic){
    val m=g.motion
    val paused=g.page==Page.PAUSE
    val f=if(paused)g.fight else null
    val current=topic==g.suggestGuide()
    val hands=g.context.checkSelfPermission(Motion.HAND)==PackageManager.PERMISSION_GRANTED
    val defense=topic==GuideTopic.DEFENSE
    val dodge=topic==GuideTopic.DODGE
    val rings=f?.readRings ?: b.readRings
    val exercise=if(paused)g.practice?.skill else GymSkill.entries.getOrNull(g.gymIndex)
    val actual=when{
        f?.readRing!=null || exercise==GymSkill.READ->true
        exercise==GymSkill.ARMOR || f?.rescue==true || f?.level==0 && f.lesson==2 -> false
        else->rings
    }
    // Previewing the other defense lesson must never switch a live bout or
    // persist a preference. Its animation restarts on the first example.
    val preview=remember(g,topic,g.guideSince){mutableStateOf(actual to g.guideSince)}
    val incomingDodge=when{
        f==null || f.rescue || f.readRing!=null && f.readRing!=ReadRing.EVADE->Dodge.NONE
        f.dodgeLesson->if(f.lesson==3)Dodge.DUCK else Dodge.LEAN
        else->f.dodge
    }
    val dodgeExample=remember(g,topic,g.guideSince){
        mutableStateOf((incomingDodge!=Dodge.LEAN) to g.guideSince)
    }
    val duck=dodgeExample.value.first
    val yellow=actual || !paused
    fun showDodge(low:Boolean){
        g.menuVoice.dodge(low)
        dodgeExample.value=low to g.time
        g.revision++
    }
    val showRings=defense && preview.value.first
    val previewOnly=defense && preview.value.first!=actual
    val activeRing=if(showRings)f?.readRing else null
    val save=f?.takeIf{it.readRing==null && (it.rescue || it.guard==Guard.EITHER) &&
        (defense && !previewOnly || topic==GuideTopic.DOMAIN && it.domainRescue)}
    val target=if(topic==GuideTopic.MOOD)f?.weakPhaseTarget else null
    val violet=f?.takeIf{it.violetBeat>0 && it.readRing==null &&
        (defense && !previewOnly || topic==GuideTopic.DOMAIN && it.domain)}
    val lastPunch=topic==GuideTopic.FINISH && (f?.phase==Phase.FINISH || paused && exercise==GymSkill.FINISH)
    val elapsed=(g.time-preview.value.second).coerceAtLeast(0f)
    val sideGuard=f?.sideShields==true && (defense && !previewOnly || topic==GuideTopic.DOMAIN && f.domain)
    val single=if(defense && !previewOnly && f?.foe==3 &&
        f.readRing==null && (f.guard==Guard.LEFT || f.guard==Guard.RIGHT))f.guard else null
    // Only the classic reference card cycles through a two-shield example.
    val exampleTime=if(!paused && defense && !showRings)elapsed%14.4f else elapsed
    val sideSample=!paused && defense && !showRings && exampleTime>=10.8f
    // Only the reference card cycles through a sample. A paused fight always
    // shows the requested hand, never a guessed future direction.
    val sample=if(!paused && !rings && topic==GuideTopic.DOMAIN && elapsed%7.2f>=3.6f)
        ((elapsed%7.2f-3.6f)/1.2f).toInt().coerceIn(0,2)+1 else 0
    fun showDefense(read:Boolean){
        if(read==preview.value.first)return
        g.menuVoice.defense(read)
        preview.value=read to g.time
        g.revision++ // the exercise at the same button location has changed
    }
    val heading=when{
        dodge && duck -> "低头闪 · 屈膝让头显降低"
        dodge -> "侧闪 · 头和肩膀一起横移"
        save!=null->if(save.domainRescue)"绝境破域 · 任选一只手挡一次" else "绝境反击 · 任选一只手挡一次"
        sideGuard || sideSample->"两侧合抱 · 双拳分开护左右脸"
        single!=null->"单侧来拳 · "+single.label
        target!=null && f!=null->f.weakPhaseCue(target)
        violet!=null->violet.violetCue()
        sample>0->"示例 · 领域内的茈和终极都连挡三拍"
        lastPunch->"终结一拳 · 亮金后向前挥出"
        activeRing!=null && f!=null->f.readCue()
        showRings->""
        f?.breakLocked==true && topic==GuideTopic.BREAK && rings -> "霸体锁在 99 点 · 先按缩圈提示应对"
        f?.breakLocked==true && topic==GuideTopic.BREAK -> "霸体锁在 99 点 · 按提示破解或先防守"
        f?.domainDodgePoint==true && topic==GuideTopic.DOMAIN -> "现在打金圈再攒 1 点"
        f?.stiff?.let{it>0f}==true && topic==GuideTopic.ENERGY -> "耐力耗尽 · 先收拳，恢复后再防守"
        else->topic.headline
    }
    title("玩法图解",when{
        dodge && incomingDodge!=Dodge.NONE -> "比赛已暂停   ·   本拍可用"+incomingDodge.label
        dodge && f!=null && f.qte>0f -> "闪避示例   ·   当前来拳不能闪避"
        dodge && paused->"比赛已暂停   ·   仅演示闪避动作"
        dodge->"动作示范   ·   选低头或侧闪，可反复看"
        paused && previewOnly->if(actual)"预览经典   ·   本拍仍按红黄圈行动" else "预览红黄圈   ·   本拍仍按护盾行动"
        save!=null || violet!=null || sideGuard || single!=null->"本拍动作   ·   比赛已暂停"
        activeRing!=null->"三拍示例   ·   本局动作见下方"
        paused && current->"对应当前动作   ·   比赛已暂停"
        paused->"比赛已暂停"
        defense->"这里只看图解   ·   实战规则在设置中切换"
        else->"选一个主题，查看动作"
    },2)
    for(row in 0..1){
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            val indices=if(row==0)0..6 else 7..GuideTopic.entries.lastIndex
            for(i in indices){
                val item=GuideTopic.entries[i]
                key(item.tab,item==topic,101){if(item!=topic)g.showGuide(item)}
            }
        }
    }
    val beat=(elapsed%3.6f/2.9f).coerceAtMost(1f)
    Box(Modifier.size(750.dp,154.dp),contentAlignment=Alignment.Center){
        when(topic){
            GuideTopic.INPUT->{
                Row(horizontalArrangement=Arrangement.spacedBy(30.dp),verticalAlignment=Alignment.CenterVertically){
                    stanceArt(1)
                    Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(7.dp)){
                        label(m.selectGuide(hands),22,gold,FontWeight.Bold)
                        label(if(m.controllers || !hands)"扳机选择，挥动手柄出拳" else "捏合选按钮，握拳挥动出拳",20,cloud)
                    }
                }
            }
            GuideTopic.POWER->basicGuideArt(1,beat)
            GuideTopic.DODGE->dodgeDemo(duck,((g.time-dodgeExample.value.second).coerceAtLeast(0f)%4f)/4f,yellow)
            GuideTopic.DEFENSE->if(save!=null)eitherGuardArt()
                else if(sideGuard || sideSample)sideGuardArt()
                else if(single!=null)singleGuardArt(single)
                else if(violet!=null)singleGuardArt(violet.guard,violet.violetBeat)
                else if(showRings)readDemo((exampleTime%READ_DEMO_SECONDS)/READ_DEMO_SECONDS)
                else basicGuideArt(2+(exampleTime/3.6f).toInt()%3,(exampleTime%3.6f/2.9f).coerceAtMost(1f))
            GuideTopic.BREAK->lessonArt(GymSkill.GUARD,beat)
            GuideTopic.FOLLOW->{
                val at=elapsed%(RUSH_DEMO_SECONDS+7.2f)
                if(f?.follow==Follow.RUSH)lessonArt(GymSkill.RUSH,(elapsed%RUSH_DEMO_SECONDS)/RUSH_DEMO_SECONDS)
                else if(at<RUSH_DEMO_SECONDS)lessonArt(GymSkill.RUSH,at/RUSH_DEMO_SECONDS)
                else{
                    val next=at-RUSH_DEMO_SECONDS
                    lessonArt(if(next<3.6f)GymSkill.CHAIN else GymSkill.TARGET,(next%3.6f/2.9f).coerceAtMost(1f))
                }
            }
            GuideTopic.DASH->retreatArt(beat)
            GuideTopic.MOOD->{
                val live=f!=null && f.phase==Phase.FIGHT && f.level>0 && f.drill.isEmpty() &&
                    !f.domain && !f.overtime && f.follow==Follow.NONE && !f.transforming
                val selected=if(live)f!!.mood else Mood.entries[(elapsed/2.1f).toInt()%3]
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)){
                    for(stage in Mood.entries){
                        if(stage!=Mood.NORMAL)label("›",30,sub,FontWeight.Black)
                        val tone=stage.hudTone
                        val active=selected==stage
                        Column(Modifier.width(196.dp),horizontalAlignment=Alignment.CenterHorizontally,
                            verticalArrangement=Arrangement.spacedBy(9.dp)){
                            label(stage.label,if(active)30 else 24,tone,FontWeight.Black)
                            val portion=if(live)f!!.moodRemaining else 1f-elapsed%2.1f/2.1f
                            meter(if(active)portion else 0f,tone,8)
                            label(when(stage){
                                Mood.NORMAL->"攻守均衡"
                                Mood.ANGRY->"先防连击"
                                Mood.WEAK->if(target==null)"看金靶接连招" else "打${target.label}"
                            },21,if(active)cloud else sub,FontWeight.Bold)
                        }
                    }
                }
            }
            GuideTopic.STUN->exchangeArt(beat)
            GuideTopic.TAUNT->tauntArt(beat)
            GuideTopic.DOMAIN->when{
                save!=null->eitherGuardArt()
                sideGuard->sideGuardArt()
                violet!=null->singleGuardArt(violet.guard,violet.violetBeat)
                sample>0->singleGuardArt(if(sample==1)Guard.LEFT else Guard.RIGHT,sample)
                else->lessonArt(GymSkill.BREACH,beat,rings)
            }
            GuideTopic.ENERGY->{
                Column(Modifier.fillMaxWidth(.76f),horizontalAlignment=Alignment.CenterHorizontally,
                    verticalArrangement=Arrangement.spacedBy(7.dp)){
                    label((if(f==null)"示例 · " else "")+"耐力   ${f?.stamina?.toInt() ?: 60} / 100",21,cloud,FontWeight.Bold)
                    meter((f?.stamina ?: 60f)/100f,cloud,14)
                    label((if(f==null)"示例 · " else "")+"能量   ${f?.energy ?: 75} / 100",21,gold,FontWeight.Bold)
                    meter((f?.energy ?: 75)/100f,gold,14)
                }
            }
            GuideTopic.FINISH->{
                val count=f?.finisherRingCount ?: 3
                val duration=count*Fight.AIR_BEAT
                val at=elapsed%(duration+3.6f)
                if(lastPunch)lessonArt(GymSkill.FINISH,beat)
                else if(at<duration)airRushArt(at,count)
                else lessonArt(GymSkill.FINISH,((at-duration)/2.9f).coerceAtMost(1f))
            }
            GuideTopic.SCORE->basicGuideArt(5,beat)
        }
    }
    val instruction=when(topic){
        GuideTopic.INPUT->if(m.controllers)m.controllerGuide() else if(!hands)"可用双手柄，或在设置里开启手部追踪。"
            else "手指按下按钮后收回。双拳放回胸前再出拳。"
        GuideTopic.DODGE->if(duck)"先站直，眼看前方。屈膝让身体下沉，只点头不够。"
            else "先站正，向左或向右移开头和肩膀。只转头不够。"
        GuideTopic.DEFENSE->when{
            save!=null->"任选一只手护同侧脸，保持到来拳落下。"
            sideGuard || sideSample->"所有形态都可能合抱。双拳同时抬到左右脸侧，保持分开。"
            single!=null->"盾在哪边就抬哪只拳。左拳护左脸，右拳护右脸。"
            violet!=null->"看盾牌逐拍抬同侧拳。每拍左右随机，连续三拍都要挡住。"
            activeRing==ReadRing.HIT->"合圈前直接打中${f?.readPart?.label ?: "标记部位"}。左右手都行，不用蓄力。"
            activeRing==ReadRing.EVADE->"按提示低头或侧闪，保持到两圈合拢。这一拳挡不住。"
            showRings->"红圈合拢前任一手直接打。黄圈向下就屈膝，横向就侧移。"
            f?.foe==3->"左盾抬左拳，右盾抬右拳。两侧合抱时，双拳分开护左右脸。"
            else->topic.action
        }
        GuideTopic.MOOD->if(target!=null)"按你看到的左右方向打金靶所在部位，整片都算。任一只手都能打。" else topic.action
        GuideTopic.FINISH->if(lastPunch)"收拳握紧 0.3 秒，等拳套亮金再向前挥出。" else topic.action
        GuideTopic.DOMAIN->when{
            save!=null->"任选一只手护同侧脸，保持到来拳落下。"
            sideGuard->"双拳同时抬到左右脸侧，保持分开。普通格挡加 1 点，完美格挡加 2 点。"
            sample>0->"看盾牌逐拍抬同侧拳。方向可能重复，下一拍仍是同侧就保持。"
            violet!=null->"看盾牌逐拍抬同侧拳。普通格挡加 1 点，完美格挡加 2 点。"
            rings->"红圈直接打断加 2 点。黄圈完美闪避后打反击金圈也能攒点。"
            else->topic.action
        }
        else->topic.action
    }
    val advice=when{
        save?.domainRescue==true->"挡住可攒满 6 点，接下来 3 秒内用重拳打中任意部位。"
        save!=null->"普通格挡恢复 20 点生命，完美格挡恢复 35 点。"
        sideGuard || sideSample->"保持到来拳落下。经典防守也可以屈膝低头躲过合抱。"
        target!=null->"虚弱约 8 至 11 秒。即使它放下护架，也能继续连招削韧。"
        lastPunch->"实战倒计时结束会自动出拳，练习需主动挥出。"
        violet?.ultimateIncoming==true || sample>0->"终极第三拍在最后 0.3 秒抬拳，完美格挡可直接攒满 6 点。"
        violet!=null->"保持到来拳落下，再看下一拍。来不及换手也可双拳护脸。"
        dodge && yellow->"黄圈合拢时要保持动作，拳过再回正。新手教学会提示还差几厘米。"
        dodge->"保持到来拳落下，再回正。动作到位后，保持提示会亮起。"
        topic==GuideTopic.INPUT && !m.both->m.trackingGuide
        topic==GuideTopic.INPUT && m.controllers->"左手柄 Y 或右手柄 B 可返回上页，比赛中可暂停或继续。"
        topic==GuideTopic.INPUT->"拳套位置偏了，可在设置里选「手腕与身体追踪」。"
        showRings && f!=null && exercise==GymSkill.READ->
            "本次练习已完成 ${f.readCleared} / ${readLessonMoves.size} 拍。"+f.readMistake.ifBlank{"跟着提示完成动作即可。"}
        activeRing==ReadRing.HIT && f?.flankInterruptNote!=null->"左右按你看到的方向，${f.flankInterruptNote}。最后 0.3 秒精准打断加 10 分。"
        activeRing==ReadRing.HIT->"实战最后 0.3 秒精准打断，额外加 10 技巧分。格挡和闪避无效。"
        defense && !previewOnly && f?.level==21 && f.drill.isEmpty() && f.guard!=Guard.NONE &&
            !rings->"本关格挡多 0.1 秒准备，最后 0.3 秒抬拳算完美格挡。"
        activeRing!=null && f?.level==0->"新手教学按提示完成动作即可，不要求完美时机。"
        activeRing!=null->"最后 0.3 秒开始动作算完美防守，随后瞄准反击金圈。"
        showRings && f?.foe==11 && !f.domain->"茈的第一拍出现红圈时，打中就能打断整套连招。"
        showRings->"黄圈保持闪避到合圈。实战最后 0.3 秒打断红圈可加 10 分。"
        topic==GuideTopic.BREAK && rings->"黄圈完美闪避攒满破韧条后，再打中反击金圈，就能跟拳。"
        topic==GuideTopic.TAUNT && rings->"挑衅时无法格挡，受击更重。看到缩圈，马上收拳按颜色行动。"
        topic==GuideTopic.ENERGY && b.awoken->"满 100 点可在右下角展开拳域。5 秒内每一拳都是重拳。"
        topic==GuideTopic.FOLLOW && !m.usingEyes->"没有眼动也能打。转头对准红圈，显示已瞄准就出拳。"
        topic==GuideTopic.DOMAIN && rings && f?.readRing!=null->f.readCue()
        topic==GuideTopic.DOMAIN && !rings && f?.ultimateIncoming==true->"终极来拳看盾连挡三拍，末拍完美格挡可直接攒满 6 点。"
        else->topic.result
    }
    Column(Modifier.fillMaxWidth().heightIn(min=128.dp),horizontalAlignment=Alignment.CenterHorizontally,
        verticalArrangement=Arrangement.spacedBy(6.dp)){
        if(showRings && heading.isBlank())ringLegend()
        else label(heading,if(heading.length>23)21 else 25,when{
            activeRing==ReadRing.HIT->hitTone
            activeRing==ReadRing.EVADE->evadeTone
            else->gold
        },FontWeight.Black)
        label(instruction,if(instruction.length>34)20 else 22,cloud)
        label(advice,20,sub)
    }
    Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
        key(if(paused)"返回暂停" else "回训练场",paused || topic.exercises.isEmpty(),174){g.showGuide(null)}
        if(dodge){
            key("看低头",duck,150){showDodge(true)}
            key("看侧闪",!duck,150){showDodge(false)}
        }
        if(defense){
            key("红黄圈图解",showRings,150){showDefense(true)}
            key("经典图解",!showRings,150){showDefense(false)}
        }
        if(!paused){
            for(skill in topic.exercises){
                if(defense && showRings!=(skill==GymSkill.READ))continue
                key("练"+skill.title,true,182){g.practiceSkill(skill.ordinal)}
            }
        }
    }
}

