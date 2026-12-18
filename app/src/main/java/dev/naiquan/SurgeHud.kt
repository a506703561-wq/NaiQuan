package dev.naiquan

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.NonSkippableComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.roundToInt

// Match the two beams. Give each end a name and percentage as well as a colour.
private val playerBeam=Color(0xFF63C9FF)
private val rivalBeam=Color(0xFFE899FF)
private val echoRate=(1f/EchoTiming.DRIVE).roundToInt()

internal val TrailBoss.surgeWarning get()=when(this){
    TrailBoss.RIFT -> "首领剩 30% 血时，侧闪或下蹲 $surgeBeats 次"
    TrailBoss.ORBIT -> "首领剩 30% 血时，按提示格挡 $surgeBeats 次"
    TrailBoss.ECHO -> "首领剩 30% 血时，限时连打 $surgeBeats 拳"
}

internal val TrailBoss.surgeGuide get()=when(this){
    TrailBoss.RIFT -> "跟箭头闪避 $surgeBeats 次。左右箭头侧闪，向下箭头下蹲，不用数刀光。"
    TrailBoss.ORBIT -> "连爆 $surgeBeats 次，按提示用左手、右手或双手格挡。单手挡时放低另一手。"
    TrailBoss.ECHO -> "紫光发射后，${EchoTiming.WINDOW} 秒内原地快速出拳 $surgeBeats 次，约每秒 $echoRate 拳。"
}

private val BossSurge.goal get()=when(kind){
    TrailBoss.RIFT -> "闪过"
    TrailBoss.ORBIT -> "挡住"
    TrailBoss.ECHO -> "有效连打"
}
internal fun BossSurge.surgeTally()="$goal  $successes / $beats"

private val BossSurge.showingShrine get()=kind==TrailBoss.RIFT && age<RiftTiming.SEAL_READY
private val BossSurge.guardLabel get()=when(guardSide){
    -1 -> "左手"
    1 -> "右手"
    else -> "双手"
}

/** Keep the actual side visible even when the pose is already correct. A
 * previous success or miss must never overwrite the next directional cue. */
internal fun BossSurge.surgeAction(preparing:Boolean=false):String {
    if(retreating)return "后撤蓄势"
    if(failed && kind==TrailBoss.RIFT && finaleAge>=RiftTiming.STRIKE)return "空间割裂"
    if(splitting)return if(finaleAge<RiftTiming.CHARGE)"空间斩蓄力" else "空间斩 · 解"
    if(settling)return when{
        kind==TrailBoss.ECHO && !passed -> "对波失败"
        !passed -> "茈 · 爆裂"
        kind==TrailBoss.ECHO -> "光束已推回"
        else -> "全数化解"
    }
    if(depleted)return "体力耗尽"
    val prepare=preparing || releaseAge<0f
    return when(kind){
        TrailBoss.RIFT -> when{
            age<RiftTiming.INVOKE -> "宿傩结印"
            age<RiftTiming.NAME -> "领域展开"
            age<RiftTiming.RISE -> "伏魔御厨子"
            showingShrine -> if(age<RiftTiming.ALTAR_READY)"抬头看神坛" else "宿傩结印"
            side==0 -> when{prepare->"准备下蹲";ready->"保持下蹲";else->"下蹲"}
            prepare -> if(side<0)"准备左闪" else "准备右闪"
            ready -> if(side<0)"保持左倾" else "保持右倾"
            else -> if(side<0)"向左闪" else "向右闪"
        }
        TrailBoss.ORBIT -> when{
            age<OrbitTiming.FIRE -> "准备格挡"
            prepare -> "准备${guardLabel}挡"
            ready -> "${guardLabel}保持"
            else -> "${guardLabel}格挡"
        }
        TrailBoss.ECHO -> when{
            prepare -> "准备连打"
            successes==0 -> "连打 $beats 拳"
            else -> "还差 ${beats-successes} 拳"
        }
    }
}

internal fun BossSurge.surgeHint():String = when{
    retreating -> "首领后撤 · 原地收拳"
    depleted -> "体力耗尽 · 无需动作"
    splitting -> "闪避已结束 · 无需再闪"
    settling && kind==TrailBoss.ECHO -> if(passed)"压倒乙骨蛙 · 准备反击" else "时间到 · 还差 $misses 拳"
    settling -> if(passed)"收拳准备反击" else "化解 $successes 段 · 漏掉 $misses 段"
    showingShrine -> "跟箭头侧闪或下蹲 $beats 次"
    kind==TrailBoss.RIFT && releaseAge<0f -> "看箭头闪避，不用数刀光"
    kind==TrailBoss.ORBIT && releaseAge<0f -> "看提示换手，格挡 $beats 次"
    answerAge<.32f && !lastSuccess -> if(kind==TrailBoss.RIFT)"漏闪 · 现在${surgeAction()}" else "漏防 · 现在${guardLabel}挡"
    kind==TrailBoss.RIFT -> when{
        side==0 -> if(ready)"保持下蹲 · 等下一拍" else "屈膝下蹲，避开横斩"
        ready -> "侧身到位 · 等下一拍"
        else -> "上身跟箭头侧移"
    }
    kind==TrailBoss.ORBIT -> when{
        ready -> "${guardLabel}到位 · 等下一波"
        guardSide<0 -> "左拳护脸，放低右手"
        guardSide>0 -> "右拳护脸，放低左手"
        else -> "双拳同时护脸"
    }
    releaseAge<0f -> "紫光发射后，原地连打 $beats 拳"
    successes==0 -> "原地连打推进蓝光，无需瞄准"
    echoImpactAge+.02f<answerAge && echoImpactAge<.175f -> "放稳节奏 · 每秒 $echoRate 拳"
    ready -> "连打有效 · 蓝光推进"
    else -> "收拳再打，继续推进"
}

/** The opponent's meter mirrors the purple end of the contest. Time runs
 * independently, including while the player rests. */
internal val BossSurge.surgeGaugeAmount get()=when{
    splitting -> (finaleAge/RiftTiming.CHARGE).coerceIn(0f,1f)
    kind==TrailBoss.ECHO && releaseAge>=0f -> 1f-playerShare
    settling -> 0f
    releaseAge<0f -> charge
    else -> 1f-progress
}

/** The deadline is the next arrow change or guard pulse. The beam is a
 * single free-paced race against the full window, even after a fast combo. */
internal val BossSurge.surgeDeadline get()=when{
    settling -> 0f
    retreating -> retreatDuration-retreatAge+windup
    releaseAge<0f -> -releaseAge
    kind==TrailBoss.ECHO -> (span-releaseAge).coerceAtLeast(0f)
    else -> (1f-beatProgress)*interval
}

// Atlas cells are typeset once, including kana and the uncommon 綱, 裏 and 茈.
// Using the same glyphs across headsets avoids system font fallback on PICO.
internal const val ORBIT_LETTERS = "九綱偏光烏と声明表裏の間虚式茈20%"

@Composable private fun chantGlyph(c:Char,side:Int){
    val index=ORBIT_LETTERS.indexOf(c)
    if(index>=0)cell(R.drawable.orbit_letters,index,5,4,Modifier.size(side.dp),0f)
    else label(c.toString(),side-6,ink,FontWeight.Black)
}

/** Use the inward edge of the opponent's panel for the vertical dialogue.
 * The reserved width keeps health and the charge gauge still between words. */
@NonSkippableComposable
@Composable internal fun OrbitChant(f:Fight,s:BossSurge,body:Modifier){
    val phrase=OrbitTiming.chant(s.age)
    Row(body.height(270.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.Center){
        Box(Modifier.width(104.dp).height(262.dp),contentAlignment=Alignment.Center){
            if(phrase.isNotBlank()){
                val accent=when(phrase){
                    "九綱" -> playerBeam
                    "偏光" -> red
                    else -> rivalBeam
                }
                Column(Modifier.fillMaxSize().clearAndSetSemantics{contentDescription=phrase}
                    .drawBehind{
                        val u=1.dp.toPx()
                        drawRect(ink)
                        drawRect(cloud,Offset(4*u,4*u),Size(size.width-8*u,size.height-8*u))
                        drawRect(accent,Offset(4*u,4*u),Size(size.width-8*u,5*u))
                        val middle=size.width*.5f
                        drawLine(ink,Offset(13*u,17*u),Offset(size.width-13*u,17*u),1.5f*u)
                        drawLine(ink,Offset(13*u,size.height-17*u),Offset(size.width-13*u,size.height-17*u),1.5f*u)
                        drawCircle(accent,5*u,Offset(middle,size.height-17*u))
                    },horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
                    if(phrase=="200%の"){
                        Row{for(c in "200")chantGlyph(c,31)}
                        chantGlyph('%',54)
                        chantGlyph('の',60)
                    }else{
                        val side=minOf(88,216/phrase.length)
                        for(c in phrase)chantGlyph(c,side)
                    }
                }
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.width(210.dp).height(204.dp)
            .background(ink.copy(alpha=.96f),RoundedCornerShape(15.dp))
            .padding(horizontal=14.dp,vertical=10.dp),
            verticalArrangement=Arrangement.SpaceEvenly){
            val hp=(f.enemyHp/f.maxEnemyHp.coerceAtLeast(1f)).coerceIn(0f,1f)
            label(f.rivalName(),24,red,FontWeight.Black)
            label("生命  ${(100f*hp).roundToInt()}%",21,cloud,FontWeight.Bold)
            meter(hp,red,20)
            label(s.title,25,rivalBeam,FontWeight.Black)
            label(if(s.age<OrbitTiming.FIRE)"咏唱中" else "发射",20,sub,FontWeight.Bold)
            meter(s.charge,rivalBeam,14)
        }
    }
}

/** Single fixed-size rail. Read the settled bit mask from simulation so
 * missed frames, tracking loss and resuming cannot erase a failed beat. */
@NonSkippableComposable
@Composable private fun SurgeTrack(s:BossSurge,tone:Color){
    val total=s.beats
    val settled=s.resolved
    val marks=s.hitMask
    val charging=s.releaseAge<0f
    val filling=if(charging)s.charge else s.beatProgress
    Spacer(Modifier.fillMaxWidth().height(18.dp).drawBehind{
        val h=if(charging)size.height*.74f else size.height
        val gap=h*.32f
        val cell=(size.width-(total-1)*gap)/total
        val corner=CornerRadius(h*.2f)
        for(i in 0 until total){
            val x=i*(cell+gap)
            val at=Offset(x,0f)
            val w=Size(cell,h)
            if(i<settled){
                val ok=(marks and (1L shl i))!=0L
                val color=if(ok)aqua else red
                drawRoundRect(color,at,w,corner)
                val center=x+cell*.5f
                val stroke=h*.16f
                if(ok){
                    drawLine(ink,Offset(center-h*.38f,h*.46f),Offset(center-h*.08f,h*.75f),stroke)
                    drawLine(ink,Offset(center-h*.13f,h*.75f),Offset(center+h*.38f,h*.24f),stroke)
                }else{
                    for(sign in -1..1 step 2)drawLine(ink,Offset(center-h*.29f*sign,h*.22f),
                        Offset(center+h*.29f*sign,h*.78f),stroke)
                }
            }else{
                drawRoundRect(sub.copy(alpha=.24f),at,w,corner)
                if(!charging && i==settled){
                    drawRoundRect(tone,at,Size(cell*filling,h),corner)
                    drawLine(cloud,Offset(x+cell,0f),Offset(x+cell,h),h*.13f)
                }
            }
        }
        if(charging && settled<total){
            val y=size.height*.93f
            drawLine(tone,Offset(0f,y),Offset(size.width*filling,y),size.height*.14f)
        }
    })
}

/** Round up while the player still has time. Avoid a phantom tenth on
 * exact decimal deadlines accumulated in the game clock. */
internal fun surgeSeconds(seconds:Float):String {
    val ticks=if(seconds<=0f)0 else ceil(seconds*10f-.0001f).toInt().coerceAtLeast(1)
    return "${ticks/10}.${ticks%10} 秒"
}

@Composable private fun BeamBar(share:Float){
    Spacer(Modifier.fillMaxWidth().height(27.dp).drawBehind{
        val h=size.height
        val x=size.width*share
        val y=h*.5f
        drawRect(playerBeam,Offset.Zero,Size(x,h))
        drawRect(rivalBeam,Offset(x,0f),Size(size.width-x,h))
        for(i in 1..3){
            val mark=size.width*i/4f
            drawLine(ink.copy(alpha=.6f),Offset(mark,h*.67f),Offset(mark,h),h*.06f)
        }
        if(share>0f && share<1f){
            drawLine(ink,Offset(x,0f),Offset(x,h),h*.33f)
            drawLine(cloud,Offset(x,0f),Offset(x,h),h*.14f)
            for(sign in -1..1 step 2){
                val tip=x+sign*h*.52f
                val tail=tip+sign*h*.34f
                if(tail<h*.1f || tail>size.width-h*.1f)continue
                drawLine(ink,Offset(tail,h*.18f),Offset(tip,y),h*.13f)
                drawLine(ink,Offset(tail,h*.82f),Offset(tip,y),h*.13f)
            }
        }
    })
}

@Composable internal fun BeamShare(share:Float){
    val pct=(share*100f).roundToInt()
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(10.dp)){
        label("我方 $pct%",19,playerBeam,FontWeight.Black)
        Box(Modifier.weight(1f)){BeamBar(share)}
        label("乙骨 ${100-pct}%",19,rivalBeam,FontWeight.Black)
    }
}

/** ECHO is one contest. The divider and both percentages come from the
 * shared beam position, while the clock and valid-punch total stay separate. */
@NonSkippableComposable
@Composable private fun EchoClash(s:BossSurge,paused:Boolean,resume:Float,body:Modifier){
    val share=s.playerShare.coerceIn(0f,1f)
    val pct=(share*100f).roundToInt()
    val seconds=if(resume>0f)resume else s.surgeDeadline
    val title=when{
        paused -> "已暂停"
        resume>0f -> "继续"
        s.settling -> "结果"
        else -> "剩余时间"
    }
    val action=when{
        paused -> "等待追踪"
        resume>0f -> "准备连打"
        s.settling -> if(s.passed)"压倒乙骨蛙" else "对波失败"
        else -> s.surgeAction()
    }
    val clockTone=when{
        paused || resume>0f -> sub
        s.settling -> if(s.passed)playerBeam else rivalBeam
        seconds<=2f -> red
        else -> gold
    }
    Box(body.height(90.dp),contentAlignment=Alignment.Center){
        Row(Modifier.width(692.dp).height(90.dp)
            .background(ink.copy(alpha=.97f),RoundedCornerShape(18.dp))
            .padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.width(126.dp),horizontalAlignment=Alignment.CenterHorizontally){
                label(title,19,sub,FontWeight.Bold)
                label(if(s.settling)if(s.passed)"胜" else "负" else surgeSeconds(seconds),
                    32,clockTone,FontWeight.Black)
            }
            Column(Modifier.weight(1f).padding(horizontal=8.dp)){
                Row(Modifier.fillMaxWidth().height(42.dp),horizontalArrangement=Arrangement.SpaceBetween,
                    verticalAlignment=Alignment.CenterVertically){
                    label("我方 $pct%",21,playerBeam,FontWeight.Black)
                    label(action,25,cloud,FontWeight.Black)
                    label("乙骨 ${100-pct}%",21,rivalBeam,FontWeight.Black)
                }
                BeamBar(share)
                Spacer(Modifier.height(6.dp))
            }
            Column(Modifier.width(126.dp),horizontalAlignment=Alignment.CenterHorizontally){
                label(s.goal,19,sub,FontWeight.Bold)
                label("${s.successes} / ${s.beats}",30,if(s.ready)aqua else playerBeam,FontWeight.Black)
            }
        }
    }
}

/** Mounted above the ring in the existing coach slot. No extra panel,
 * hit target or image sequence, and no controls over the point of impact. */
@NonSkippableComposable
@Composable internal fun SurgeRibbon(s:BossSurge,paused:Boolean,resume:Float,body:Modifier){
    val stopped=paused || resume>0f
    val charging=s.releaseAge<0f
    val beam=s.kind==TrailBoss.ECHO
    // Leave the wind-up close-up clear. Both side panels still show the
    // cast and the response; tracking and resume prompts take precedence.
    val orbit=s.kind==TrailBoss.ORBIT
    if(!stopped && (s.retreating || beam && charging || orbit && s.age<OrbitTiming.FIRE)){
        Spacer(body.height(90.dp))
        return
    }
    if(beam){
        EchoClash(s,paused,resume,body)
        return
    }
    val tone=when{
        stopped -> sub
        s.settling -> if(s.passed)aqua else cloud
        charging -> gold
        s.ready -> aqua
        orbit -> gold
        else -> cloud
    }
    val seconds=if(resume>0f)resume else s.surgeDeadline
    val stage=when{
        paused -> "已暂停"
        resume>0f -> "继续"
        s.depleted -> "收招"
        s.splitting -> "无需再闪"
        s.settling -> "本轮"
        charging -> "准备"
        orbit -> "第 ${s.index+1} 波"
        else -> "第 ${s.index+1} 闪"
    }
    Box(body.height(90.dp),contentAlignment=Alignment.Center){
        Row(Modifier.width(670.dp).height(90.dp)
            .background(ink.copy(alpha=.96f),RoundedCornerShape(18.dp))
            .padding(horizontal=14.dp),verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.width(106.dp),horizontalAlignment=Alignment.CenterHorizontally){
                label(stage,20,sub,FontWeight.Bold)
                if(!paused && !s.settling && !s.depleted)label(surgeSeconds(seconds),25,gold,FontWeight.Black)
            }
            Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally){
                Box(Modifier.fillMaxWidth().height(51.dp),contentAlignment=Alignment.Center){
                    label(if(paused)"等待追踪" else s.surgeAction(resume>0f),35,tone,FontWeight.Black)
                }
                SurgeTrack(s,tone)
            }
            Column(Modifier.width(106.dp),horizontalAlignment=Alignment.CenterHorizontally){
                label(s.goal,20,sub,FontWeight.Bold)
                val missed=!stopped && !s.lastSuccess && s.answerAge<.32f
                label("${s.successes} / ${s.beats}",26,if(missed)red else aqua,FontWeight.Black)
            }
        }
    }
}

/** The health line stays in place. The boss cannot be staggered during a
 * surge, so show the charge and remaining attack instead of break and rage. */
@NonSkippableComposable
@Composable internal fun SurgeGauge(s:BossSurge){
    val beam=s.kind==TrailBoss.ECHO
    val stage=when{
        s.retreating->"后撤"
        s.splitting->"空间斩"
        s.settling->"收招"
        s.kind==TrailBoss.RIFT && s.age<RiftTiming.RISE->"展域"
        s.showingShrine->if(s.age<RiftTiming.ALTAR_READY)"升坛" else "结印"
        s.kind==TrailBoss.RIFT->if(s.releaseAge<0f)"准备" else "闪避"
        s.kind==TrailBoss.ORBIT->if(s.releaseAge<0f)"咏唱" else "连爆"
        s.releaseAge<0f->"蓄势"
        beam->"对波"
        else->"释放"
    }
    val color=when{beam->rivalBeam;s.releaseAge<0f->gold;else->red}
    Row(Modifier.fillMaxWidth().height(36.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.SpaceBetween){
        label(s.title,25,if(beam)rivalBeam else gold,FontWeight.Black)
        if(!s.settling)label("不可打断",20,sub,FontWeight.Bold)
    }
    Row(Modifier.fillMaxWidth().height(30.dp),verticalAlignment=Alignment.CenterVertically){
        label(stage,20,cloud,FontWeight.Bold)
        Box(Modifier.weight(1f).padding(start=10.dp)){
            if(!beam && s.activePrompt!=null)SurgeTrack(s,aqua)
            else meter(s.surgeGaugeAmount,color,16)
        }
    }
}
