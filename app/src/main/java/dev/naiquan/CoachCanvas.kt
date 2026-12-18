package dev.naiquan

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.NonSkippableComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.cos
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Each cut is a finished illustration. Coordinates refer to the original, unscaled artwork. */
private enum class Cut(val sheet:Int, val position:Int) {
    GUARD(R.drawable.coach_technique,0),
    JAB(R.drawable.coach_technique,1),
    CROSS(R.drawable.coach_technique,2),
    HOOK_L(R.drawable.coach_technique,3),
    HOOK_R(R.drawable.coach_technique,4),
    UPPER_R(R.drawable.coach_technique,5),
    UPPER_L(R.drawable.coach_technique,6),
    IMPACT(R.drawable.coach_technique,8),

    CLOSE(R.drawable.coach_timing,1),
    PULL(R.drawable.coach_timing,2),
    CHARGE(R.drawable.coach_timing,3),
    DASH(R.drawable.coach_timing,4),
    FLURRY(R.drawable.coach_timing,5),
    LOOK(R.drawable.coach_timing,6),
    PREVIEW(R.drawable.coach_timing,6),
    SHIFT(R.drawable.coach_timing,7),
    STRIKE(R.drawable.coach_timing,8),

    ROOM(R.drawable.coach_stance,0),
    HEIGHT(R.drawable.coach_stance,1),
    EXTEND(R.drawable.coach_stance,2),
    READY(R.drawable.coach_stance,3),
    PARRY(R.drawable.coach_stance,4),
    DUCK(R.drawable.coach_stance,5),
    SLIP(R.drawable.coach_stance,6),
    GAP(R.drawable.coach_stance,7),
    LAUNCH(R.drawable.coach_stance,8),

    CHEEK(R.drawable.coach_focus,0),
    HIT_CHEEK(R.drawable.coach_focus,1),
    HIT_BODY(R.drawable.coach_focus,2),
    PULL_R(R.drawable.coach_focus,3),
    TRACK(R.drawable.coach_focus,4),
    FAKE_STEP(R.drawable.coach_focus,6),
    BRACE(R.drawable.coach_focus,7)
}

// The large preview labels each illustrated action. The compact one gives
// the active action its own two-line caption, outside the artwork.
private open class Tip(val title:String,val detail:String)
private class Card(val cut:Cut,title:String,detail:String):Tip(title,detail)
private class Strip(val first:Card,val middle:Card,val last:Card){
    fun at(index:Int)=when(index){0->first;1->middle;else->last}
}
private val ready=Card(Cut.GUARD,"双拳就位","收回胸前")
private val charge=Card(Cut.CHARGE,"握拳蓄力","等拳套亮金")
private val belly=Card(Cut.HIT_BODY,"打中肚皮","瞄准空当")
private val pull=Card(Cut.PULL,"收回胸前","准备下一拳")
private val guard=Card(Cut.GAP,"看它护脸","下方有空当")
private val guardOpening=Strip(guard,Card(Cut.LOOK,"找空当","看肚皮"),belly)
private val ringBreach=Strip(Card(Cut.STRIKE,"打胸口红圈","普通拳加 2 点"),
    Card(Cut.PULL,"满 6 点","收拳准备"),Card(Cut.HIT_CHEEK,"重拳破域","金圈伤害高"))
// The live demo explains the two ways to unlock this drill. The gym page
// shows an example once unlocked. Neither fixes the actual starting hand.
private val chainExample=Strip(
    Card(Cut.GUARD,"起手随机","看手别"),
    Card(Cut.JAB,"示例 · 左直拳","按箭头打"),
    Card(Cut.CROSS,"示例 · 右直拳","换手再打"))
private val exercises=mapOf(
    GymSkill.GUARD to Strip(guard,belly,Card(Cut.IMPACT,"重拳压架","也能削韧")),
    GymSkill.RUSH to Strip(Card(Cut.PREVIEW,"预告 1.5 秒","等变红再打"),
        Card(Cut.STRIKE,"首靶 2 秒","同手可连打"),Card(Cut.SHIFT,"换靶 2 秒","接着打满 6 拳")),
    GymSkill.CHAIN to Strip(Card(Cut.PARRY,"完美格挡","攒满再命中"),
        Card(Cut.SLIP,"完美闪避","攒满再暴击"),Card(Cut.FLURRY,"起手随机","换手打第二拳")),
    GymSkill.ARMOR to Strip(Card(Cut.BRACE,"辨认霸体","看破绽"),
        Card(Cut.IMPACT,"重拳打肚皮","可以打断"),Card(Cut.PARRY,"或等金段","抬左拳或侧闪")),
    GymSkill.TARGET to Strip(charge,Card(Cut.TRACK,"跟住金色靶","保持握拳"),
        Card(Cut.IMPACT,"打中靶心","亮金再出拳")),
    GymSkill.BREACH to Strip(Card(Cut.PARRY,"格挡攒点","普通加 1 点"),
        Card(Cut.CHARGE,"满 6 点","重拳就位"),Card(Cut.HIT_CHEEK,"重拳破域","金圈伤害高")),
    GymSkill.FINISH to Strip(ready,Card(Cut.CHARGE,"握拳 0.3 秒","等拳套亮金"),
        Card(Cut.IMPACT,"亮金出拳","打出终结拳"))
)
private val stand=Card(Cut.READY,"平视前方","等它出拳")
private val resetPose=Card(Cut.READY,"回到原位","等拳过去")
private val launch=Card(Cut.LAUNCH,"击飞","命中肚皮")
private val straightLeft=Card(Cut.JAB,"向前直击","打完收拳")
private val leftFist=Card(Cut.CLOSE,"左拳握紧","等拳套亮金")
private val basics=listOf(
    Strip(ready,straightLeft,pull),
    Strip(ready,charge,Card(Cut.IMPACT,"右拳打出","击中奶蛙")),
    Strip(stand,Card(Cut.PARRY,"左拳护脸","抬到眼睛旁"),resetPose),
    Strip(stand,Card(Cut.DUCK,"屈膝下沉","让头部降低"),resetPose),
    Strip(stand,Card(Cut.SLIP,"头向侧移","左右都可以"),resetPose),
    Strip(ready,Card(Cut.CHEEK,"瞄准金圈","看脸颊"),Card(Cut.HIT_CHEEK,"打中脸颊","任一拳都行")),
    Strip(charge,Card(Cut.IMPACT,"打中肚皮","瞄准空当"),launch)
)
private val chargeLeft=Strip(ready,leftFist,Card(Cut.JAB,"左拳打出","击中奶蛙"))
private val launchLeft=Strip(leftFist,Card(Cut.JAB,"打中肚皮","向前打出"),launch)

@Composable private fun cut(frame:Cut,modifier:Modifier){
    // The launch is the result, not another right punch. Show the airborne
    // target in the upper left of this cell, clear of the foreground glove.
    if(frame==Cut.LAUNCH)artSlice(frame.sheet,.671f,.671f,.835f,.835f,modifier)
    else {
        // The atlas uses red for every target. Only direct-hit prompts
        // should keep it. The charged moving target stays gold in play.
        val art=when(frame){
            Cut.PREVIEW -> modifier.drawWithContent{
                drawContent()
                drawCircle(gold,size.height*.157f,Offset(size.width*.505f,size.height*.592f),
                    style=Stroke(size.height*.09f))
            }
            Cut.TRACK -> modifier.drawWithContent{
                drawContent()
                val end=Offset(size.width*.615f,size.height*.455f)
                val start=Offset(size.width*.29f,size.height*.55f)
                repeat(7){i->
                    val dot=start+(end-start)*(i*.13f)
                    val radius=size.height*(.016f+i*.0026f)
                    drawCircle(ink,radius,dot)
                    drawCircle(gold,radius*.72f,dot)
                }
                drawCircle(ink,size.height*.087f,end)
                drawCircle(gold,size.height*.074f,end)
                drawCircle(cloud,size.height*.038f,end)
            }
            else -> modifier
        }
        cell(frame.sheet,frame.position,3,3,art,trim=if(frame.sheet==R.drawable.coach_focus).021f else .012f)
    }
}

private const val ALL=3

// Each illustrated hand is the player's hand. Keep both the previous hit and
// its successor visible during the transfer, without inserting a reset beat.
private class StrokeCue(val cut:Cut,val title:String,val tone:Color,val end:Float,
                        val cue:String="",val next:String="",val alternative:Boolean=false)
private class Rhythm(val summary:String,vararg val beats:StrokeCue)
private val rhythms=mapOf(
    GymSkill.HEAVY to Rhythm("直接加速打，或蓄满再打，命中任意部位都算",
        StrokeCue(Cut.STRIKE,"自然发力",aqua,.40f,"加速打重拳","打中就算"),
        StrokeCue(Cut.CHARGE,"握拳 0.6 秒",gold,.72f,"也能蓄力","握拳等亮金",alternative=true),
        StrokeCue(Cut.IMPACT,"亮金打出",gold,1f,"用亮金的手","打中任意部位")),
    GymSkill.SPRING to Rhythm("直拳、刺拳或横摆起手，任一手接上勾",
        StrokeCue(Cut.JAB,"左刺拳",aqua,.34f,"左刺打肚皮","接右上勾"),
        StrokeCue(Cut.UPPER_R,"右上勾",red,1f,"左刺接右上勾","同手也能接")),
    GymSkill.PRESS to Rhythm("上勾后 2 秒内接摆拳，左右可换，同手也能接，打头有加成",
        StrokeCue(Cut.UPPER_L,"左上勾 ↑",aqua,.34f,"左手向上勾","接右摆拳"),
        StrokeCue(Cut.HOOK_R,"右摆拳 ←",red,1f,"右手向左摆","打头有加成")),
    GymSkill.SHAKE to Rhythm("向内横摆，左、右、左或右、左、右",
        StrokeCue(Cut.HOOK_L,"左摆拳",aqua,.34f,"示例从左起","右起也行"),
        StrokeCue(Cut.HOOK_R,"右摆拳",red,.67f,"左摆接右摆","再换左手"),
        StrokeCue(Cut.HOOK_L,"左摆拳",aqua,1f,"右摆接左摆","横着向内摆"))
)

/** The marker travels toward the next glove while the current one is active.
 * The gym loops the same samples more slowly. Progress 1 shows the full route. */
@Composable private fun rhythmArt(rhythm:Rhythm,progress:Float,large:Boolean){
    val beats=rhythm.beats
    val t=progress.coerceIn(0f,1f)
    val focus=beats.indexOfFirst{t<it.end}
    val previous=if(focus>0)beats[focus-1].end else 0f
    val current=beats.getOrNull(focus)
    // The two previews differ in length, but the glove fills in 0.6 s in both.
    val part=when{
        current==null -> 1f
        current.cut==Cut.CHARGE -> ((t-previous)*(if(large)2.9f else 2.35f)/.6f).coerceIn(0f,1f)
        else -> (t-previous)/(current.end-previous)
    }
    val artwork=if(large)Modifier.size(145.dp,96.dp) else Modifier.size(98.dp,58.dp)
    val width=if(large)580.dp else 568.dp
    Column(Modifier.size(width,if(large)152.dp else 84.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
        Row(Modifier.size(width,if(large)124.dp else 84.dp),
            horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically){
            beats.forEachIndexed{i,b->
                if(i>0){
                    if(b.alternative)label("或",21,cloud,FontWeight.Bold)
                    else {
                        val span=if(beats.size==2)66 else 30
                        Canvas(Modifier.size(span.dp,20.dp).offset(y=(-11).dp)){
                            val x=size.width
                            val y=size.height*.5f
                            val color=if(focus==i-1)b.tone else cloud.copy(alpha=.65f)
                            val tip=Offset(x-2f,y)
                            drawLine(color,Offset(1f,y),tip,2.dp.toPx(),StrokeCap.Round)
                            val head=minOf(x*.35f,y*.55f)
                            drawLine(color,tip,tip-Offset(head,head),2.dp.toPx(),StrokeCap.Round)
                            drawLine(color,tip,tip-Offset(head,-head),2.dp.toPx(),StrokeCap.Round)
                            if(focus==i-1)drawCircle(gold,4.dp.toPx(),Offset(x*part,y))
                        }
                    }
                }
                val active=i==focus
                val visual=when{
                    active && b.cut==Cut.CHARGE -> artwork.drawWithContent{
                        drawContent()
                        val stroke=4.dp.toPx()
                        val start=Offset(0f,size.height-stroke*.5f)
                        drawLine(gold,start,Offset(size.width*part,start.y),stroke)
                    }.border(3.dp,if(part>=1f)gold else cloud)
                    active -> artwork.border(3.dp,b.tone)
                    focus<0 -> artwork
                    else -> artwork.alpha(if(i<focus).76f else .55f)
                }
                Column(horizontalAlignment=Alignment.CenterHorizontally){
                    cut(b.cut,visual)
                    label(b.title,if(large)20 else 18,b.tone,if(active)FontWeight.Black else FontWeight.Bold)
                }
            }
            if(!large && current!=null){
                Column(Modifier.size(154.dp,82.dp),horizontalAlignment=Alignment.CenterHorizontally,
                    verticalArrangement=Arrangement.Center){
                    label(current.cue,21,current.tone,FontWeight.Bold)
                    label(current.next,19,cloud)
                }
            }
        }
        if(large)label(rhythm.summary,19,cloud)
    }
}

/** Guard contacts happen on exact thirds. The other timed hints change at 34% and 67%. */
private fun beat(skill:GymSkill,progress:Float)=when{
    progress>=1f -> ALL
    skill==GymSkill.RUSH -> rushDemoBeat(progress)
    skill==GymSkill.GUARD -> (progress*3f).toInt()
    progress<.34f -> 0
    progress<.67f -> 1
    else -> 2
}

// This is an example rhythm. Both targets share a single hit count and the
// player can finish on the very first target.
private fun demoLit(progress:Float):Int {
    val elapsed=progress*RUSH_DEMO_SECONDS-FollowUp.RUSH_PREPARE
    return ((elapsed+.22f)*FollowUp.RUSH_GOAL/FollowUp.RUSH_SECONDS).toInt()
        .coerceIn(0,FollowUp.RUSH_GOAL)
}

/** SkillPractice owns time, including pauses. Only the emphasis changes on each beat. */
@Composable private fun frames(strip:Strip,beat:Int,large:Boolean,
                               caption:Tip?=if(beat==ALL)null else strip.at(beat),confirmed:Boolean=false,
                               lit:Int?=null){
    val size=if(large)Modifier.size(180.dp,120.dp) else Modifier.size(130.dp,84.dp)
    val width=if(large)580 else if(caption==null)400 else 568
    val accent=if(confirmed)gold else aqua
    Row(Modifier.size(width.dp,if(large)152.dp else 84.dp),
        horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
        repeat(3){i->
            val card=strip.at(i)
            val active=beat==i
            val visual=when{
                active -> size.border(2.dp,accent)
                beat==ALL -> size
                else -> size.alpha(if(i<beat).74f else .55f)
            }
            if(large)Column(Modifier.size(180.dp,146.dp),horizontalAlignment=Alignment.CenterHorizontally){
                if(active && lit!=null){
                    // Share the HUD rail without covering the illustrated glove or ring.
                    cut(card.cut,Modifier.size(153.dp,102.dp).border(2.dp,accent))
                    rushSegments(lit)
                }else cut(card.cut,visual)
                label(card.title,20,if(active)accent else cloud,FontWeight.Bold)
            }else cut(card.cut,visual)
        }
        if(!large && caption!=null){
            Column(Modifier.size(154.dp,84.dp),verticalArrangement=Arrangement.Center,
                horizontalAlignment=Alignment.CenterHorizontally){
                label(caption.title,22,accent,FontWeight.Bold)
                label(caption.detail,19,cloud)
                if(lit!=null)rushSegments(lit)
            }
        }
    }
}

/** A reference card only. A retreat changes the reach of a normal straight. */
@Composable internal fun retreatArt(progress:Float){
    val frame=Modifier.size(132.dp,88.dp)
    Row(Modifier.size(580.dp,152.dp),horizontalArrangement=Arrangement.SpaceEvenly,
        verticalAlignment=Alignment.CenterVertically){
        Column(Modifier.alpha(if(progress>=.5f && progress<1f).55f else 1f),horizontalAlignment=Alignment.CenterHorizontally){
            cut(Cut.DASH,frame)
            label("真撤 · 重心后移",21,aqua,FontWeight.Bold)
            label("原地打直拳，自动追上",19)
        }
        Column(Modifier.alpha(if(progress<.5f).55f else 1f),horizontalAlignment=Alignment.CenterHorizontally){
            Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){
                cut(Cut.FAKE_STEP,frame)
                cut(Cut.GUARD,frame)
            }
            label("假撤 · 前脚蹬地",21,gold,FontWeight.Bold)
            label("等它反扑，按提示防守",19)
        }
    }
}

// A mirrored pair makes the opposite vertical strokes legible from the
// player's point of view. The short demo shows all six exchanges.
@Composable internal fun exchangeArt(progress:Float){
    val t=((progress-.22f)/.78f).coerceIn(0f,1f)*6f
    val height=cos(t*kotlin.math.PI).toFloat()*25f
    Row(Modifier.size(472.dp,108.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.SpaceEvenly){
        label("左手",20,aqua,FontWeight.Bold)
        cell(R.drawable.ink_gear,1,2,2,Modifier.offset(y=(-height).dp).size(62.dp).graphicsLayer{scaleX=-1f})
        Column(horizontalAlignment=Alignment.CenterHorizontally){
            label(if(t==0f)"握紧双拳" else "交换高度",21,cloud,FontWeight.Bold)
            label("${t.toInt()} / 6",23,gold,FontWeight.Black)
        }
        cell(R.drawable.ink_gear,0,2,2,Modifier.offset(y=height.dp).size(62.dp))
        label("右手",20,red,FontWeight.Bold)
    }
}

private val readRed=Color(0xFFFF4058) // design-style: fixed-figma-color NaiQuan · attack ring
private val readYellow=Color(0xFFFFD52F) // design-style: fixed-figma-color NaiQuan · dodge ring

/** The reticle is fixed. Only the outer ring moves. The two yellow prompts
 * have different silhouettes, and the sideways arrow accepts either side. */
@Composable private fun readDial(dodge:Dodge,remaining:Float,compact:Boolean){
    val tone=if(dodge==Dodge.NONE)readRed else readYellow
    val face=Modifier.size(if(compact)78.dp else 116.dp).drawWithCache{
        val unit=size.minDimension
        val c=Offset(size.width*.5f,size.height*.5f)
        fun point(x:Float,y:Float)=Offset(c.x+x*unit,c.y+y*unit)
        onDrawBehind{
            drawCircle(ink,unit*.49f)
            drawCircle(tone.copy(alpha=.12f),unit*.247f)
            drawCircle(tone,unit*.247f,style=Stroke(unit*.020f))
            fun line(x:Float,y:Float,endX:Float,endY:Float){
                drawLine(tone,point(x,y),point(endX,endY),unit*.038f,StrokeCap.Round)
            }
            when(dodge){
                Dodge.NONE -> {
                    drawCircle(tone,unit*.042f)
                    line(-.16f,0f,-.09f,0f);line(.09f,0f,.16f,0f)
                    line(0f,-.16f,0f,-.09f);line(0f,.09f,0f,.16f)
                }
                Dodge.DUCK -> {
                    line(0f,-.145f,0f,.14f)
                    line(-.112f,.025f,0f,.14f);line(.112f,.025f,0f,.14f)
                }
                Dodge.LEAN -> {
                    line(-.164f,0f,.164f,0f)
                    line(-.08f,-.092f,-.164f,0f);line(-.08f,.092f,-.164f,0f)
                    line(.08f,-.092f,.164f,0f);line(.08f,.092f,.164f,0f)
                }
            }
        }
    }
    Canvas(face){
        val unit=size.minDimension
        val radius=unit*(.247f+.204f*remaining)
        drawCircle(tone.copy(alpha=.18f),radius,style=Stroke(unit*.088f))
        drawCircle(tone,radius,style=Stroke(unit*.046f))
    }
}

/** The feet stay planted. The faded head marks the neutral position. The
 * outline marks a destination, never a request to tilt the headset.
 * A side dodge is shown to the right as an example. Both sides count. */
@Composable private fun headPath(duck:Boolean,amount:Float,arrived:Boolean,compact:Boolean){
    Canvas(if(compact)Modifier.size(160.dp,84.dp) else Modifier.size(204.dp,146.dp)){
        val unit=size.height/100f
        val cx=size.width*.5f
        fun at(x:Float,y:Float)=Offset(cx+x*unit,y*unit)
        fun line(a:Offset,b:Offset,c:Color,w:Float)=drawLine(c,a,b,w*unit,StrokeCap.Round)
        val move=amount.coerceIn(0f,1f)
        val color=if(arrived)aqua else readYellow
        val dx=if(duck)0f else 34f
        val dy=if(duck)23f else 3f
        val end=at(dx,14f+dy)
        line(at(-48f,96f),at(48f,96f),sub.copy(alpha=.42f),2f)
        fun body(p:Float,tone:Color,ghost:Boolean){
            val x=dx*p
            val y=dy*p
            val head=at(x,14f+y)
            val shoulder=at(x*.88f,32f+y)
            val hip=at(x*.30f,57f+y*.84f)
            line(hip,shoulder,tone,16f)
            line(head,shoulder,tone,7f)
            for(sign in -1..1 step 2){
                val knee=at(14f*sign+x*.24f+y*.45f*sign,75f+y*.43f)
                val foot=at(17f*sign,92f)
                line(hip,knee,tone,8f)
                line(knee,foot,tone,6f)
                line(foot,at(22f*sign,92f),tone,6f)
                val arm=at(x*.88f+14f*sign,33f+y)
                val elbow=at(x*.74f+20f*sign,49f+y)
                val fist=at(x*.90f+19f*sign,29f+y)
                line(shoulder,arm,tone,8f)
                line(arm,elbow,tone,6f)
                line(elbow,fist,tone,5f)
                drawCircle(if(ghost)tone else if(sign<0)aqua else red,5.5f*unit,fist)
            }
            drawCircle(tone,10f*unit,head)
            if(!ghost){
                line(at(x-7f,14f+y),at(x+7f,14f+y),ink,8f)
                line(at(x-5f,13f+y),at(x+5f,13f+y),color,3f)
            }
        }
        body(0f,sub.copy(alpha=.24f),true)
        if(duck){
            line(at(36f,10f),at(36f,38f),color,4f)
            line(at(29f,31f),at(36f,38f),color,4f)
            line(at(43f,31f),at(36f,38f),color,4f)
        }else{
            drawCircle(color.copy(alpha=.65f),13f*unit,at(-dx,14f+dy),style=Stroke(2f*unit))
            for(sign in -1..1 step 2){
                line(at(12f*sign,14f),at(28f*sign,14f),color,3f)
                line(at(23f*sign,9f),at(28f*sign,14f),color,3f)
                line(at(23f*sign,19f),at(28f*sign,14f),color,3f)
            }
        }
        body(move,cloud,false)
        drawCircle(color,13f*unit,end,style=Stroke(2.3f*unit))
    }
}

@Composable private fun dodgeStrip(duck:Boolean,compact:Boolean,rings:Boolean,remaining:Float,
                                   amount:Float,arrived:Boolean,title:String,detail:String){
    val holder=if(compact)Modifier.size(568.dp,84.dp) else Modifier.size(580.dp,152.dp)
    Row(holder,horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically){
        if(rings)readDial(if(duck)Dodge.DUCK else Dodge.LEAN,remaining,compact)
        else cut(if(duck)Cut.DUCK else Cut.SLIP,
            if(compact)Modifier.size(124.dp,82.dp) else Modifier.size(156.dp,104.dp))
        headPath(duck,amount,arrived,compact)
        Column(Modifier.size(200.dp,84.dp),horizontalAlignment=Alignment.CenterHorizontally,
            verticalArrangement=Arrangement.Center){
            label(title,if(compact)22 else 24,if(arrived)aqua else readYellow,FontWeight.Black)
            label(detail,20,cloud)
        }
    }
}

/** The outer ring reaches its target before the demonstrator returns to
 * neutral. This timeline belongs only to the reference page and preview. */
@Composable internal fun dodgeDemo(duck:Boolean,progress:Float,rings:Boolean,compact:Boolean=false){
    val t=progress.coerceIn(0f,1f)
    val travel=minOf((t-.13f)/.28f,(.98f-t)/.18f).coerceIn(0f,1f)
    val amount=travel*travel*(3f-2f*travel)
    val title=when{
        t<.13f -> "先站直"
        t<.41f -> if(duck)"屈膝下沉" else "头肩侧移"
        t<.80f -> if(rings)"保持到合圈" else "保持到拳过"
        else -> if(duck)"再站直" else "再回正"
    }
    val detail=when{
        t<.13f -> "平视前方"
        t>=.80f -> "准备下一拳"
        duck -> "头显跟着降低"
        else -> "左或右都行"
    }
    dodgeStrip(duck,compact,rings,((.72f-t)/.59f).coerceIn(0f,1f),amount,
        t>=.41f && t<.80f,title,detail)
}

/** Live feedback uses the detector's current threshold, never the elapsed
 * fraction of an example. Fight still owns the actual contact verdict. */
@NonSkippableComposable
@Composable internal fun dodgeCoach(f:Fight,progress:Float,cmLeft:Int){
    val duck=if(f.dodge==Dodge.NONE)f.lesson==3 else f.dodge==Dodge.DUCK
    val wait=f.qte<=0f
    val arrived=!wait && f.slippingNow
    val rings=f.readRing==ReadRing.EVADE || wait && f.readRings
    val title=when{
        wait -> if(duck)"先站直" else "头肩回正"
        arrived -> "动作到位"
        duck -> "屈膝下沉"
        else -> "头肩侧移"
    }
    val detail=when{
        wait -> if(rings)"等黄圈出现" else "等来拳"
        arrived -> if(rings)"保持到合圈" else "保持到拳过"
        cmLeft>0 -> if(duck)"再降 $cmLeft 厘米" else "再移 $cmLeft 厘米"
        duck -> "头显跟着降低"
        else -> "左右任选一侧"
    }
    dodgeStrip(duck,true,rings,if(wait)1f else f.readRemaining,
        when{wait->0f;arrived->1f;else->progress},arrived,title,detail)
}

/** Shared by the guide and the gym. Progress 1 is the static ready page. */
@Composable internal fun readDemo(progress:Float)=readStrip(progress,compact=false)

@Composable private fun readStrip(progress:Float,compact:Boolean){
    val position=progress.coerceIn(0f,1f)*readLessonMoves.size
    val beat=position.toInt()
    val overview=beat==readLessonMoves.size
    val dodge=readDemoDodge(progress)
    val holder=if(compact)Modifier.size(568.dp,108.dp) else Modifier.size(580.dp,152.dp)
    if(!overview && dodge!=Dodge.NONE){
        Box(holder,contentAlignment=Alignment.Center){
            dodgeDemo(dodge==Dodge.DUCK,position-beat,rings=true,compact=compact)
        }
        return
    }
    Row(holder,horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically){
        readLessonMoves.forEachIndexed{i,move->
            val tone=if(move.dodge==Dodge.NONE)readRed else readYellow
            val title=when(move.dodge){
                Dodge.NONE -> "红 · 直接打${move.open.label}"
                Dodge.DUCK -> "黄 · 屈膝下沉"
                Dodge.LEAN -> "黄 · 头肩侧移"
            }
            val active=overview || beat==i
            val remaining=if(overview)1f else (i+1f-position).coerceIn(0f,1f)
            Column(Modifier.alpha(if(active)1f else .61f),horizontalAlignment=Alignment.CenterHorizontally){
                readDial(move.dodge,remaining,compact)
                label(title,if(compact)19 else 21,if(active)tone else cloud,FontWeight.Black)
            }
        }
    }
}

@Composable internal fun demo(skill:GymSkill,progress:Float,rings:Boolean=false){
    val rhythm=rhythms[skill]
    if(rhythm!=null){
        rhythmArt(rhythm,progress,false)
        return
    }
    if(skill==GymSkill.READ){
        readStrip(progress,compact=true)
        return
    }
    if(skill==GymSkill.ESCAPE){
        exchangeArt(progress)
        return
    }
    val strip=when{
        rings && skill==GymSkill.BREACH -> ringBreach
        rings && skill==GymSkill.CHAIN -> chainExample
        else -> exercises.getValue(skill)
    }
    frames(strip,beat(skill,progress),false,
        lit=if(skill==GymSkill.RUSH)demoLit(progress) else null)
}

@Composable internal fun lessonArt(skill:GymSkill,progress:Float,rings:Boolean=false){
    val rhythm=rhythms[skill]
    if(rhythm!=null)rhythmArt(rhythm,progress,true)
    else if(skill==GymSkill.READ)readDemo(progress)
    else if(skill==GymSkill.ESCAPE)Box(Modifier.size(580.dp,152.dp),contentAlignment=Alignment.Center){
        exchangeArt(progress)
    }
    else {
        // Only the live demo replays a blocked punch and heavy guard pressure.
        val strip=when(skill){
            GymSkill.GUARD -> guardOpening
            GymSkill.CHAIN -> chainExample
            GymSkill.BREACH -> if(rings)ringBreach else exercises.getValue(skill)
            else -> exercises.getValue(skill)
        }
        frames(strip,beat(skill,progress),true,
            lit=if(skill==GymSkill.RUSH)demoLit(progress) else null)
    }
}

/** Reflect the raised side of the rear-view pose at the centre of the
 * helmet. Both fists and both shields belong to one simultaneous action. */
@Composable internal fun sideGuardArt(){
    Row(Modifier.size(640.dp,152.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.SpaceEvenly){
        repeat(2){index->
            if(index==1)Row{
                repeat(2){half->
                    artSlice(R.drawable.coach_stance,.338f,.339f,.537f,.662f,
                        Modifier.size(132.dp,143.dp).graphicsLayer{scaleX=if(half==0)1f else -1f})
                }
            }
            Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)){
                badge(14,43)
                label(if(index==0)"左拳护左脸" else "右拳护右脸",22,aqua,FontWeight.Black)
            }
        }
    }
}

/** Mirror only the illustrated pose. No later hand is revealed or implied. */
@Composable internal fun singleGuardArt(side:Guard,step:Int=0){
    val left=side==Guard.LEFT
    Row(Modifier.size(580.dp,152.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.SpaceEvenly){
        cut(Cut.PARRY,Modifier.size(210.dp,140.dp).graphicsLayer{scaleX=if(left)1f else -1f})
        Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)){
            label(if(step>0)"第 $step / 3 拍" else "单侧格挡",22,sub,FontWeight.Bold)
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
                if(left)badge(14,36)
                label(if(left)"左拳护左脸" else "右拳护右脸",26,aqua,FontWeight.Black)
                if(!left)badge(14,36)
            }
            label(if(step>0)"每拍左右随机" else "抬到同侧脸旁",20,cloud)
        }
    }
}

/** An example only. The live counter loops after each six accepted punches. */
@Composable internal fun airRushArt(seconds:Float,count:Int){
    val current=(seconds/Fight.AIR_BEAT).toInt().coerceIn(0,count-1)
    val hits=(seconds*2.5f).toInt()
    val lit=if(hits>0)(hits-1)%FollowUp.RUSH_GOAL+1 else 0
    Row(Modifier.size(580.dp,152.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.SpaceEvenly){
        // The example uses chest and abdomen only. A fifth target can revisit
        // an earlier area, just like the live flurry.
        cut(Cut.LAUNCH,Modifier.size(204.dp,136.dp).drawWithContent{
            drawContent()
            val at=when(current){
                1 -> Offset(.48f,.44f)
                2 -> Offset(.54f,.35f)
                3 -> Offset(.65f,.41f)
                else -> Offset(.61f,.50f)
            }
            val centre=Offset(size.width*at.x,size.height*at.y)
            val radius=size.height*.088f
            drawCircle(ink,radius,centre,style=Stroke(6.dp.toPx()))
            drawCircle(readRed,radius,centre,style=Stroke(3.5.dp.toPx()))
            drawCircle(cloud,2.5.dp.toPx(),centre)
        })
        Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(7.dp)){
            label("示例 · 空中第 ${current+1}/$count 靶",21,cloud,FontWeight.Bold)
            rushSegments(lit,loop=true)
            label("$hits 拳 · +${hits*10} 分",23,gold,FontWeight.Black)
            label("亮满循环 · 拳数不限",19,sub)
        }
    }
}

@Composable internal fun basicGuideArt(index:Int,progress:Float){
    if(index in 3..4){
        dodgeDemo(index==3,progress,rings=false)
        return
    }
    val strip=basics.getOrElse(index){basics.first()}
    frames(strip,(progress*3f).toInt().coerceIn(0,ALL),true)
}

@Composable internal fun tauntArt(beat:Float){
    val high=(beat*3f).coerceIn(0f,1f).coerceAtMost(((1f-beat)*4f).coerceIn(0f,1f))
    Row(Modifier.size(482.dp,152.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.SpaceEvenly){
        cell(R.drawable.ink_gear,1,2,2,Modifier.offset(x=(-38*high).dp,y=(35-70*high).dp)
            .size(76.dp).graphicsLayer{scaleX=-1f})
        Column(horizontalAlignment=Alignment.CenterHorizontally){
            badge(if(beat<.8f)8 else 14,55)
            label(when{beat<.24f->"分开双拳";beat<.8f->"举过头顶";else->"收拳防守"},21,gold,FontWeight.Bold)
        }
        cell(R.drawable.ink_gear,0,2,2,Modifier.offset(x=(38*high).dp,y=(35-70*high).dp).size(76.dp))
    }
}

private val holdGuard=Tip("左拳到位","保持到拳落下")
private val recover=Tip("先收拳","等待恢复")
private val firstPunch=Tip("任一拳直击","再收回胸前")
private val startCharge=Tip("任一手握拳","亮金后打出")
private val startLaunch=Tip("重拳打肚皮","也可直接加速")
private val rightFist=Tip("右拳握紧","等拳套亮金")
private val leftBody=Tip("打出左拳","瞄准肚皮")
private val rightBody=Tip("打出右拳","瞄准肚皮")

// Fight advances in place, including warnings where charge stays at zero.
@NonSkippableComposable
@Composable internal fun basicArt(f:Fight,charge:Float,leftCharging:Boolean,
                                  evadeProgress:Float=0f,evadeCmLeft:Int=0){
    val strip=when{
        leftCharging && f.lesson==1 -> chargeLeft
        leftCharging && f.lesson==6 -> launchLeft
        else -> basics.getOrElse(f.lesson){basics.first()}
    }
    if(f.paused || f.canSkip){
        frames(strip,ALL,false)
        return
    }
    // Normal defense counts throughout these lessons. Never ask the player
    // to stand up or recenter while the attack can still land.
    when(f.lesson){
        3,4 -> if(f.canDefend)dodgeCoach(f,evadeProgress,evadeCmLeft)
            else frames(strip,ALL,false,recover)
        2 -> when(CoachPanel.defense(f)){
            CoachPanel.Defense.WAIT -> frames(strip,0,false)
            CoachPanel.Defense.MOVE -> frames(strip,1,false)
            CoachPanel.Defense.HOLD -> frames(strip,1,false,holdGuard,confirmed=true)
            CoachPanel.Defense.RECOVER -> frames(strip,ALL,false,recover)
        }
        1,6 -> {
            val launchLesson=f.lesson==6
            val hold=if(launchLesson)0 else 1
            when{
                charge>=.999f -> frames(strip,hold+1,false,when{
                    !launchLesson -> strip.last
                    leftCharging -> leftBody
                    else -> rightBody
                },confirmed=true)
                charge>0f -> frames(strip,hold,false,if(leftCharging)leftFist else rightFist)
                launchLesson -> frames(strip,ALL,false,startLaunch)
                else -> frames(strip,0,false,startCharge)
            }
        }
        5 -> frames(strip,1,false)
        else -> frames(strip,ALL,false,firstPunch)
    }
}

private val setupSize=Modifier.size(150.dp,102.dp)

@Composable internal fun calibrationArt(stage:Int){
    cut(when(stage){
        2 -> Cut.GUARD
        3 -> Cut.EXTEND
        else -> Cut.HEIGHT
    },setupSize)
}

@Composable internal fun stanceArt(index:Int,trialLeft:Boolean=true,returning:Boolean=false){
    // A completed sample advances the hand index before both arms are back.
    // Keep both retraction arrows up until the next sample can actually start.
    if(index==2 && returning){
        Column(setupSize,verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally){
            Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                cut(Cut.PULL,Modifier.size(72.dp,48.dp))
                cut(Cut.PULL_R,Modifier.size(72.dp,48.dp))
            }
            label("双拳收回胸前",20,aqua,FontWeight.Bold)
        }
        return
    }
    cut(when(index){
        0 -> Cut.ROOM
        1 -> Cut.HEIGHT
        2 -> if(trialLeft)Cut.JAB else Cut.CROSS
        else -> Cut.READY
    },setupSize)
}
