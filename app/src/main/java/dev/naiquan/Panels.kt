package dev.naiquan

import android.content.pm.PackageManager
import dev.naiquan.ui.GalleryScreen
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.layout.zOffset
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import com.pico.spatial.ui.platform.LengthUnit
import kotlin.math.ceil

// Palette for the fight broadcast. Side panels leave the opponent unobstructed.
internal val ink=Color(0xFF111224) // design-style: fixed-figma-color NaiQuan docs/看模型.html · button foreground
internal val cloud=Color(0xFFF8F3DF) // design-style: fixed-figma-color NaiQuan docs/看模型.html · vitality and type
internal val sub=Color(0xFFCDD1E8) // design-style: fixed-figma-color NaiQuan docs/看模型.html · secondary label
internal val gold=Color(0xFFFFD04B) // design-style: fixed-figma-color NaiQuan docs/看模型.html · timer and break
internal val red=Color(0xFFFF5970) // design-style: fixed-figma-color NaiQuan docs/看模型.html · opponent
internal val aqua=Color(0xFF59EAEC) // design-style: fixed-figma-color NaiQuan docs/看模型.html · player
internal val names=listOf("","本体","蛋形","盘卷","四足","比心","反转·赫","奶龙模式","天使模式","温柔模式","顺转·苍","虚式·茈","慈爱模式")
internal fun number(i:Int)=i.toString().padStart(2,'0')
private fun onoff(b:Boolean)=if(b)"开" else "关"
private fun ReadRing.tone()=when(this){
    ReadRing.HIT->Color(0xFFFF687B)
    ReadRing.EVADE->Color(0xFFFFD52F)
}

internal fun Motion.selectGuide(handAccess:Boolean)=when{
    controllers -> "手柄射线对准按钮，按扳机选择"
    !handAccess -> "拿起手柄按扳机选择，或开启手部追踪"
    else -> "食指点按、捏合，或用手柄射线按扳机"
}
// Once a controller is in use, a first-run hand denial should not cover the
// active input instructions. Keep explicit permission feedback in Settings.
internal val Club.menuPermissionHint get()=permissionHint.takeUnless {
    page!=Page.SETTINGS && motion.controllers && "手部追踪" in it
}.orEmpty()
private fun Motion.palmButtons()=when{
    leftController && rightController -> "左手柄 X 和右手柄 A"
    leftController -> "左手柄 X"
    else -> "右手柄 A"
}
internal fun Motion.controllerGuide()=when{
    leftController && rightController -> "直接挥动手柄出拳，无需按扳机。按住左 X 或右 A 张掌"
    !both -> "手柄可直接挥拳，另一侧请举起手柄或露出裸手"
    leftController -> "左手柄直接挥拳，按住 X 张掌。右手照常出拳"
    else -> "右手柄直接挥拳，按住 A 张掌。左手照常出拳"
}
internal fun Motion.palmHint(text:String):String {
    if(!controllers || "张掌" !in text || "手柄" in text)return text
    val button=when{
        leftController && rightController->"X 或 A"
        leftController->"X"
        else->"A"
    }
    return text.replaceFirst("张掌","张掌（手柄按住 $button）")
}
private fun Motion.inputSource()=when{
    !headValid->"等待头显定位"
    left==null && right==null->"等待双手或手柄"
    left==null->"等待左手或左手柄"
    right==null->"等待右手或右手柄"
    leftController && rightController->"双手柄"
    leftController->"左手柄＋右裸手"
    rightController->"左裸手＋右手柄"
    else->"裸手追踪"
}
private fun Motion.inputStatus()=if(!both)inputSource() else
    "${inputSource()} · ${if(usingEyes)"眼动瞄准" else "头向瞄准"} · $bodyStatus"

@Composable internal fun label(s:String,sz:Int=23,c:Color=cloud,weight:FontWeight=FontWeight.Medium){
    Text(s,fontSize=sz.sp,color=c,fontWeight=weight,textAlign=TextAlign.Center,lineHeight=(sz+6).sp)
}
@Composable internal fun title(s:String,index:String="",icon:Int=-1){
    line{
        if(icon>=0)badge(icon,44)
        Text(s,fontSize=34.sp,fontWeight=FontWeight.Black,fontStyle=FontStyle.Italic,color=cloud)
        if(index.isNotEmpty())label(index,21,gold,FontWeight.Bold)
    }
}

// Both planes are illustrated strips. Only the visible fraction changes at runtime.
@Composable internal fun meter(fraction:Float,c:Color,h:Int=14,backwards:Boolean=false){
    val row=when(c){aqua->0;red->1;gold->2;cloud->3;else->4}
    val value=fraction.coerceIn(0f,1f)
    Box(Modifier.fillMaxWidth().height(h.dp),contentAlignment=if(backwards)Alignment.CenterEnd else Alignment.CenterStart){
        artSlice(R.drawable.ink_hud,.01f,.86f,.99f,.965f,Modifier.matchParentSize())
        if(value>0f)artSlice(R.drawable.ink_hud,.01f,(83f+row*160)/1024f,.99f,(187f+row*160)/1024f,
            Modifier.fillMaxHeight().fillMaxWidth(value))
    }
}
@Composable private fun hintTag(message:String,tone:Color=cloud){
    Box(Modifier.background(ink.copy(alpha=.92f),RoundedCornerShape(18.dp))
        .padding(horizontal=16.dp,vertical=7.dp),contentAlignment=Alignment.Center){
        label(message,20,tone,FontWeight.Bold)
    }
}
@Composable private fun line(content:@Composable RowScope.()->Unit){
    Row(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically,content=content)
}

// The round clock can run in slow motion. These deadlines use the remaining
// action window directly, including the opponent's delayed wind-up.
private fun actionTicks(seconds:Float)=ceil(seconds*10f).toInt().coerceAtLeast(0)
private fun Fight.incoming()=when(guard){
    Guard.LEFT->"左侧来拳"
    Guard.RIGHT->"右侧来拳"
    Guard.EITHER->"任一拳护同侧脸"
    Guard.FRONT->"正面来拳"
    Guard.BOTH->"两侧合抱"
    Guard.NONE->""
}
// Only the opponent's shrinking red ring calls for a single interrupt.
// Keep the beat number and the marked body part visible.
private fun Fight.interruptCue(text:String=readCue())=when{
    violetBeat>0 && readRing==null -> violetCue()
    readRing!=ReadRing.HIT || "一拳打断" in text -> text
    "红圈 · " in text -> text.replaceFirst("红圈 · ","一拳打断 · ")
    else -> "一拳打断 · $text"
}
private fun Fight.rushAdvice()=when{
    rushComplete -> "6 拳已打满，收拳准备下一招。"
    followLeft<=0f -> "收拳，等最后一拳判定。"
    !followReady -> "看胸腹金圈，变红后 ${followDuration.toInt()} 秒内打中 $followGoal 拳。"
    else -> "看${ring?.label.orEmpty()}红圈继续连打，还差 ${(followGoal-followHits).coerceAtLeast(0)} 拳。"
}
private fun Fight.resumeCue()=when{
    surge!=null -> requireNotNull(surge).surgeAction(preparing=true)
    guard!=Guard.NONE && (stiff>0f || stun>0f)->incoming()+" · 等待恢复"
    readRing!=null->interruptCue()
    rescue || guard==Guard.EITHER->"任选一拳护同侧脸"
    violetBeat>0 -> violetCue()
    sideShields->"双拳分开护左右脸"
    guard!=Guard.NONE && level==0 && lesson==3->"低头躲过横扫"
    guard!=Guard.NONE && level==0 && lesson==4->"侧身避开直拳"
    guard!=Guard.NONE->guard.label
    follow==Follow.SEQUENCE->(if(nextLeft==true)"左手" else "右手")+punchLabel(nextPunch)
    follow==Follow.RUSH && rushComplete -> "6 拳已打满 · 收拳"
    phase==Phase.BARRAGE && barrageLeft<=0f || follow==Follow.RUSH && followLeft<=0f -> "收拳等判定"
    phase==Phase.BARRAGE ->if(barrageRising)"抬头准备连打" else "看空中红圈连续打"
    follow==Follow.RUSH->if(!followReady)"准备连打" else "连打还差 ${(followGoal-followHits).coerceAtLeast(0)} 拳"
    follow==Follow.TARGET->"移动靶"
    phase==Phase.FINISH->"终结一拳"
    phase==Phase.IMPACT || phase==Phase.VICTORY->"返回结算"
    else->"收拳就位"
}

// Only this strip needs to be redrawn as a window drains. Its bounds never
// change, so the clock and the rest of the attachment stay in place.
@Composable private fun actionBar(fraction:Float,tone:Color,perfectZone:Float=0f){
    val left=fraction.coerceIn(0f,1f)
    val zone=perfectZone.coerceIn(0f,1f)
    Spacer(Modifier.fillMaxWidth().height(9.dp).drawBehind{
        val w=size.width
        val h=size.height
        drawRect(sub.copy(alpha=.24f))
        if(left>0f)drawRect(tone,size=Size(w*left,h))
        if(zone>0f && left>zone){
            drawRect(gold,size=Size(w*zone,h))
            drawLine(ink,Offset(w*zone,0f),Offset(w*zone,h),2.dp.toPx())
        }
    })
}

// Keep the countdown separate from the instruction so a ticking clock cannot
// wrap the text onto a new line or move the icon.
@Composable private fun actionLine(text:String,tone:Color,icon:Int=-1,ticks:Int=0,now:Boolean=false,
                                   ring:Float?=null,shield:Guard=Guard.NONE){
    // The icon and the perfect beat use the same slot. Both sides keep their
    // width as the timer changes, including the transition to the last beat.
    val timed=ticks>0
    Row(Modifier.fillMaxWidth().heightIn(min=33.dp),verticalAlignment=Alignment.CenterVertically){
        Box(Modifier.width(54.dp),contentAlignment=Alignment.Center){
            if(ring!=null)Spacer(Modifier.size(32.dp).drawBehind{
                val r=size.minDimension*.21f
                drawCircle(cloud,r,style=Stroke(1.5.dp.toPx()))
                drawCircle(tone,r+(size.minDimension*.45f-r)*ring,style=Stroke(3.dp.toPx()))
                if(now)drawCircle(cloud,r*.5f)
            })
            else if(now)label("现在",20,gold,FontWeight.Black)
            else if(icon>=0)badge(icon,29)
        }
        Box(Modifier.weight(1f),contentAlignment=Alignment.Center){
            val count=text.length
            val font=when{
                shield==Guard.BOTH && count>18 -> 18
                shield==Guard.BOTH && count>14 -> 20
                count>24 -> 18
                count>20 -> 20
                count>17 -> 22
                else -> 24
            }
            if(shield==Guard.LEFT || shield==Guard.RIGHT || shield==Guard.BOTH){
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
                    if(shield!=Guard.RIGHT)badge(14,29)
                    label(text,font,tone,FontWeight.Bold)
                    if(shield!=Guard.LEFT)badge(14,29)
                }
            }else label(text,font,tone,FontWeight.Bold)
        }
        Box(Modifier.width(if(timed)80.dp else 54.dp),contentAlignment=Alignment.Center){
            if(timed)label("${ticks/10}.${ticks%10} 秒",20,tone,FontWeight.Black)
        }
    }
}

@NonSkippableComposable
@Composable private fun defenseLine(f:Fight,text:String=f.defenseCue()){
    val left=f.qte
    val window=f.window
    val perfect=f.perfectWindow
    val now=left<=perfect && !f.guardingNow && !f.slippingNow
    val color=f.readRing
    val instruction=f.interruptCue(text)
    val call=when{
        color==null || !now || f.windmillBeat>=0->instruction
        color==ReadRing.HIT && f.drill!="READ"->"$instruction · 精准 +10"
        else->"$instruction · 现在"
    }
    val shields=if(color==null && (f.violetBeat>0 || f.sideShields && !f.slippingNow))f.guard else Guard.NONE
    defenseTiming(call,left,window,perfect,now,color,shields)
}

@Composable private fun defenseTiming(call:String,left:Float,window:Float,perfect:Float,
                                      now:Boolean,color:ReadRing?,shields:Guard){
    val tone=color?.tone()?:if(left<=perfect)gold else aqua
    val total=window.coerceAtLeast(.001f)
    actionLine(call,tone,if(shields!=Guard.NONE)-1 else 14,actionTicks(left),now,
        color?.let{(left/total).coerceIn(0f,1f)},shields)
    actionBar(left/total,tone,perfect/total)
}

@Composable private fun timingNote(message:String,tone:Color=sub){
    Box(Modifier.fillMaxWidth().heightIn(min=32.dp),contentAlignment=Alignment.Center){
        label(message,if(message.length>24)19 else 21,tone,FontWeight.Bold)
    }
}

/** Name the whole area. An arrow points toward the player's side of the
 * target and never specifies which hand the player should punch with. */
@Composable private fun weakOpeningNote(cover:String,target:Part,continuation:String){
    Row(Modifier.fillMaxWidth().heightIn(min=38.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(12.dp,Alignment.CenterHorizontally)){
        label("$cover ·",24,cloud,FontWeight.Bold)
        Row(Modifier.background(gold,RoundedCornerShape(10.dp)).padding(horizontal=14.dp,vertical=2.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){
            if(target==Part.LEFT)label("←",26,ink,FontWeight.Black)
            label("打${target.label}",27,ink,FontWeight.Black)
            if(target==Part.RIGHT)label("→",26,ink,FontWeight.Black)
        }
        if(continuation.isNotEmpty())label(continuation,19,aqua,FontWeight.Bold)
    }
}

/** A fixed-width counter shared by the example and live HUD. The airborne
 * cycle is purely visual, so never announce a six-hit limit in the air. */
@Composable internal fun rushSegments(lit:Int,loop:Boolean=false,clash:Boolean=false){
    val goal=FollowUp.RUSH_GOAL
    Spacer(Modifier.size(110.dp,18.dp).semantics{
        contentDescription=when{
            clash->"已亮 $lit 段，每 $goal 拳循环"
            loop->"已亮 $lit 段，亮满循环，拳数不限"
            else->"已打中 $lit 拳，目标 $goal 拳"
        }
    }.drawBehind{
        val step=size.width/goal
        val gap=3.dp.toPx()
        for(i in 0 until goal){
            val p=Offset(step*i+gap*.5f,1.dp.toPx())
            val cell=Size(step-gap,size.height-2.dp.toPx())
            if(i<lit)drawRect(gold,p,cell)
            else drawRect(if(i==lit)cloud else sub.copy(alpha=.65f),p,cell,style=Stroke(1.6.dp.toPx()))
        }
    })
}

/** Two lines and one fixed-height timing strip, shared by practice and combat.
 * The ground goal counts hits. The airborne counter is open-ended. */
@NonSkippableComposable
@Composable private fun rapidCue(f:Fight,m:Motion){
    val air=f.phase==Phase.BARRAGE
    val preview=if(air)f.barragePreview else f.rushPreview
    val complete=!air && f.rushComplete
    val preparing=if(air)f.barrageRising else !complete && !f.followReady && f.followLeft>0f
    val progress=if(air)f.barrageRise else f.rushProgress
    val seconds=if(air)f.barrageLeft else f.followLeft
    val duration=if(air)f.barrageDuration else f.followDuration
    val count=if(air)f.finisherRingCount.coerceAtLeast(1) else FollowUp.RUSH_TARGETS
    val beat=duration/count
    val hits=if(air)f.barrageHits else f.followHits
    val goal=FollowUp.RUSH_GOAL
    val settling=!preparing && !complete && seconds<=0f
    val part=(if(preparing)preview else f.ring)?.label.orEmpty()
    val number=(f.ringIndex+1).coerceIn(1,count)
    val fraction=f.ringTimeFraction.coerceIn(0f,1f)
    val changed=!preparing && !settling && !complete && number>1 && (1f-fraction)*beat<.32f
    val locked=!preparing && f.ringIndex>=0 && m.ringLock==f.ringIndex
    val noHands=!m.headValid || m.left==null && m.right==null
    val head=when{
        complete -> "6 拳打满！"
        settling -> "连打结束"
        preparing -> "准备连打"
        air -> "连打！已中 $hits 拳"
        else -> "连打！还差 ${(goal-hits).coerceAtLeast(0)} 拳"
    }
    val target=when{
        complete -> "连打完成"
        settling -> "已中 $hits 拳"
        preparing && air -> "$count 靶 · 每靶 ${Fight.AIR_BEAT} 秒"
        preparing -> "${duration.toInt()} 秒内打中 $goal 拳"
        else -> "第 $number/$count 靶 · $part"
    }
    val headline=when{
        settling -> sub
        complete || preparing -> gold
        else -> ReadRing.HIT.tone()
    }
    rapidHeader(head,target,headline,changed,f.rushLitSegments,air)
    val watch=if(m.usingEyes)"盯住" else "转头对准"
    val call=when{
        complete -> "先收拳 · 准备下一招"
        settling -> "收拳 · 等最后一拳判定"
        noHands && !air -> "抬起一只拳，让头显看见"
        !m.headValid -> "等待头显定位 · 计时继续"
        noHands -> "任一只手放回视野 · 计时继续"
        preparing && air -> "抬头看$part · 变红连打，拳数不限"
        preparing -> "看$part · 变红开打 · 每靶 2 秒"
        !air && f.followCorrection!=null -> f.followCorrection.orEmpty()
        air && f.barrageMiss && locked -> "瞄准圈心 · 稍收拳再打"
        !locked && number>1 -> "${watch}新红圈 · 接着打"
        !locked -> "${watch}胸腹红圈 · 同一圈可连打"
        air -> "不限拳数 · 每拳 +10 · 亮满循环"
        else -> "同手可连打 · 命中一拳亮一段"
    }
    val tone=when{
        settling || noHands -> sub
        complete || preparing || locked -> gold
        else -> aqua
    }
    val ticks=when{
        complete || settling->0
        preparing->actionTicks((1f-progress)*FollowUp.RUSH_PREPARE)
        else->actionTicks(fraction*beat)
    }
    rapidTiming(call,tone,ticks,when{complete->1f;preparing->progress;settling->0f;else->fraction},headline)
}

@Composable private fun rapidHeader(head:String,target:String,headline:Color,changed:Boolean,
                                    lit:Int,air:Boolean,clash:Boolean=false){
    Row(Modifier.fillMaxWidth().height(34.dp),verticalAlignment=Alignment.CenterVertically){
        Box(Modifier.width(202.dp).fillMaxHeight().background(headline,RoundedCornerShape(10.dp)),
            contentAlignment=Alignment.Center){
            label(head,24,ink,FontWeight.Black)
        }
        Box(Modifier.weight(1f),contentAlignment=Alignment.Center){
            label(target,22,if(changed)gold else cloud,FontWeight.Black)
        }
        Box(Modifier.width(118.dp),contentAlignment=Alignment.Center){
            rushSegments(lit,air,clash)
        }
    }
}

@Composable private fun rapidTiming(call:String,tone:Color,ticks:Int,fraction:Float,headline:Color){
    actionLine(call,tone,11,ticks)
    actionBar(fraction,headline)
}

/** Use the ordinary ribbon, countdown, hand badges and rapid counter. The
 * surge still owns its input rules and its deadline on every HUD pulse. */
@NonSkippableComposable
@Composable private fun surgeBattleCue(s:BossSurge,perfect:Float){
    val cue=s.activePrompt?:return
    val left=s.surgeDeadline
    if(cue==SurgePrompt.RAPID){
        val headline=ReadRing.HIT.tone()
        rapidHeader("连打！还差 ${s.beats-s.successes} 拳","有效 ${s.successes} / ${s.beats} 拳",
            headline,false,rushSegmentsLit(s.successes),air=false,clash=true)
        rapidTiming("原地连打 · 无需瞄准",if(s.ready)gold else aqua,actionTicks(left),1f-s.progress,headline)
        BeamShare(s.playerShare)
    }else{
        val ring=if(cue.guard==Guard.NONE)ReadRing.EVADE else null
        val now=left<=perfect && !s.ready
        timingNote("第 ${s.index+1} / ${s.beats} 拍   ·   ${s.surgeTally()}",ring?.tone()?:aqua)
        val call=s.surgeAction()+if(ring!=null && now)" · 现在" else ""
        defenseTiming(call,left,s.interval,perfect,now,ring,cue.guard)
    }
}

// Fight is a mutable simulation object. Read its values on every HUD pulse,
// then let the individual labels and sprites skip unchanged inputs.
@Composable private inline fun hudRow(content:@Composable RowScope.()->Unit){
    Row(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically,content=content)
}
// Recovery must also work if the illustrated button or panel atlases failed to load.
@Composable private fun recoveryAction(name:String,tint:Color,action:()->Unit){
    Button(onClick=action,modifier=Modifier.size(180.dp,66.dp),
        interactionSource=remember{MutableInteractionSource()},size=ButtonDefaults.Regular,
        colors=ButtonDefaults.buttonColors(containerColor=tint,contentColor=ink)){
        label(name,22,ink,FontWeight.Bold)
    }
}
@Composable private fun resultCard(outcome:Int,name:String,detail:String){
    line{
        if(outcome==1)artSlice(R.drawable.ink_loss,.158f,0f,.842f,1f,Modifier.size(304.dp,148.dp))
        else cell(R.drawable.ink_endcards,outcome,1,3,Modifier.size(304.dp,148.dp))
        Column(Modifier.width(342.dp),horizontalAlignment=Alignment.CenterHorizontally){
            if(name=="胜  利"||name=="惜  败")callout(outcome,151)
            else title(name,icon=when(outcome){0->0;1->4;else->10})
            label(detail,23,if(outcome==1)sub else gold,FontWeight.Bold)
        }
    }
}
private fun LayoutCoordinates.panelRect():Rect {
    val at=positionInRoot()
    return Rect(at.x,at.y,at.x+size.width,at.y+size.height)
}
internal class ControlsUi(val g:Club,val update:()->Unit,private val panelId:String){
    val b get()=g.book
    private fun granted(name:String)=g.context.checkSelfPermission(name)==PackageManager.PERMISSION_GRANTED
    @Composable private fun handAccess(needed:Boolean){
        if(needed)key("手部权限",false,168){g.permission()}
    }
    @Composable private fun setupBack(){
        val name=when(g.setupReturn){
            Page.PAUSE->"返回暂停"
            Page.SETTINGS->"返回设置"
            Page.GYM->"回训练场"
            Page.RESULT->"返回结算"
            Page.ALBUM->"回到图鉴"
            Page.INFO->if(g.freeBoss!=null)"首领详情" else "关卡详情"
            Page.SELECT->"重选陪练"
            Page.TRAIL->"返回路线"
            else->"返回大厅"
        }
        key(name,false,168){g.leaveSetup()}
    }
    // KeyDeck shares the measured key faces between direct pokes, controller
    // rays and native clicks, including when bare-hand tracking is disabled.
    @Composable internal fun tile(s:String,modifier:Modifier,enabled:Boolean,action:()->Unit,
                                 strip:Float=1f,allowDwell:Boolean=false,art:@Composable BoxScope.()->Unit){
        val rev=g.revision
        val deck=g.arena.keys
        val interactive=enabled && !(g.fadingMenu && (panelId=="left" || panelId=="right"))
        val cap=remember(deck,panelId,rev,strip,s){KeyDeck.Key(panelId,rev,strip)}
        val input=remember(cap){MutableInteractionSource()}
        val down=input.collectIsPressedAsState().value
        val over=input.collectIsHoveredAsState().value
        DisposableEffect(cap){
            deck.attach(cap)
            onDispose{deck.detach(cap)}
        }
        SideEffect{
            cap.enabled=interactive
            cap.allowDwell=interactive && allowDwell
            cap.invoke={action();update()}
            cap.rayDown=interactive && down
            cap.rayOver=interactive && over
        }
        Box(modifier.onGloballyPositioned{cap.bounds=it.panelRect()},contentAlignment=Alignment.Center){
            Box(Modifier.matchParentSize().zOffset{cap.liftPx}.graphicsLayer{
                val press=cap.pressure
                val emphasis=cap.proximity*(1f-press)
                scaleX=1f+.018f*emphasis-.025f*press
                scaleY=1f+.025f*emphasis-.045f*press
                translationY=(press*2.5f-emphasis).dp.toPx()
            },contentAlignment=Alignment.Center,content=art)
            if(interactive)androidx.compose.runtime.key(cap){
                Button(onClick={deck.ray(cap)},
                    modifier=Modifier.matchParentSize().semantics{
                        contentDescription=s
                        onClick { deck.ray(cap, semantics=true); true }
                    }.then(ConfirmInput(deck,cap)).pointerInput(cap){
                        // Observe without consuming. Button still handles gaze,
                        // cancellation, hit testing and normal click dispatch.
                        try {
                            awaitPointerEventScope {
                                while(true) {
                                    for(c in awaitPointerEvent(PointerEventPass.Initial).changes) {
                                        if(c.pressed && !c.previousPressed)deck.nativeDown(cap,c.id.value)
                                        if(!c.pressed && c.previousPressed)deck.nativeUp(cap,c.id.value)
                                    }
                                }
                            }
                        } finally { cap.tap.cancel(NativeTap.Source.POINTER) }
                    },
                    interactionSource=input,size=ButtonDefaults.Regular,
                    colors=ButtonDefaults.buttonColors(containerColor=Color.Transparent,contentColor=Color.Transparent)){}
            }
        }
    }
    @Composable fun key(s:String,main:Boolean=false,width:Int=0,enabled:Boolean=true,icon:Int=-1,skin:Int=if(main)0 else 1,
                        allowDwell:Boolean=false,action:()->Unit){
        val tone=if(enabled)skin else 3
        val size=(if(width==0)Modifier.fillMaxWidth()else Modifier.width(width.dp)).height(66.dp)
        tile(s,size,enabled,action,allowDwell=allowDwell){
            strap(tone,Modifier.matchParentSize())
            line{
                if(icon>=0)badge(icon,37)
                label(s,if(s.length>12)19 else 22,when(tone){0,4->ink;3->sub;else->cloud},FontWeight.Black)
            }
        }
    }
    @Composable private fun boutCard(n:Int,open:Boolean,chosen:Boolean){
        val bout=Campaign[n]
        val state=when{!open->"未开放";chosen->"已选";else->""}
        val no=roundNumber(n)
        val prefix=if(g.mode==Mode.TRAIN)"陪练 $no" else "第 $no 关"
        tile("$prefix ${bout.name} $state",Modifier.size(118.dp,116.dp),open,{g.selected=n},40f/116f){
            portrait(bout.form,94,Modifier.align(Alignment.TopCenter).alpha(if(open)1f else .32f))
            Box(Modifier.fillMaxWidth().height(40.dp).align(Alignment.BottomCenter),contentAlignment=Alignment.Center){
                strap(when{!open->3;chosen->0;n>=19->2;else->1},Modifier.matchParentSize())
                label(no+(if(open&&g.mode==Mode.TOUR)" "+starRow(b.medals[n]) else ""),
                    19,if(chosen&&open)ink else if(open)cloud else sub,FontWeight.Black)
            }
        }
    }
    @Composable private fun venue(i:Int){
        val name=ArenaChoice.labels[i]
        val active=g.vr && g.arenaStyle==i
        val width=181.dp
        tile(name,Modifier.size(width,146.dp),true,{g.chooseArena(true,i)},60f/146f){
            val art=when(i){
                1->R.drawable.ink_venue1
                2->R.drawable.ink_venue2
                3->R.drawable.ink_venue3
                else->R.drawable.ink_venue4
            }
            artwork(art,Modifier.align(Alignment.TopCenter).size(width,88.dp))
            Box(Modifier.size(width,60.dp).align(Alignment.BottomCenter),contentAlignment=Alignment.Center){
                strap(if(active)0 else 1,Modifier.matchParentSize())
                label(name,20,if(active)ink else cloud,FontWeight.Black)
            }
        }
    }
    @Composable fun home(){key("返回大厅",width=176){g.home()}}
    private fun openRoster(mode:Mode){
        g.mode=mode
        g.selected=if(mode==Mode.TRAIN)Campaign.mainIds.first() else b.last
        g.freeRosterBossTab=false
        g.go(Page.SELECT)
    }
    @Composable private fun rosterHeader(training:Boolean){
        val bosses=g.freeRosterBossTab
        val unlocked=TrailBoss.entries.count(g::canChooseBoss)
        // A tab switch also retires the previous deck's touch and ray targets.
        fun switch(toBosses:Boolean){
            if(toBosses==bosses)return
            g.freeRosterBossTab=toBosses
            g.go(Page.SELECT)
        }
        line{
            title(if(training)"自由陪练" else "自由对战",icon=if(training)2 else 1)
            key("常规对手",!bosses,189){switch(false)}
            key("远征首领  $unlocked / ${TrailBoss.entries.size}",bosses,246){switch(true)}
        }
    }
    @Composable fun focus(){
        val selected=b.focus.takeIf{it in focusNames.indices} ?: 0
        key("跟拳提示   ·   "+focusNames[selected]+"   ›",width=354){
            b.focus=(selected+1)%focusNames.size;b.save()
        }
    }
    @Composable private fun honoursPanel(){
        val stars=b.stars
        val total=Campaign.totalStars
        title("荣誉陈列室","奖杯  ${b.honoursCount} / 7     ★ $stars / $total",6)
        label("★ 已获得     ☆ 待完成     ·     教学和训练不计入对战奖杯",19,sub)
        @Composable fun award(name:String,hint:String,earned:Boolean){
            Row(Modifier.width(688.dp),verticalAlignment=Alignment.CenterVertically){
                Box(Modifier.width(182.dp)){
                    label((if(earned)"★  " else "☆  ")+name,22,if(earned)gold else sub,FontWeight.Bold)
                }
                label(hint,19,if(earned)cloud else sub)
            }
        }
        Column(verticalArrangement=Arrangement.spacedBy(9.dp)){
            award("开门红","赢得一场对战",b.won>0)
            award("毫厘之间","完美格挡或完美闪避一次",b.firstPerfect)
            award("满堂彩","终结连打命中全部红圈",b.firstFlurry)
            award("不倒翁","无尽连胜  ${b.record.coerceAtMost(3)} / 3 场",b.record>=3)
            award("全明星拳王","关卡挑战  $stars / $total 星",stars>=total)
            award("镜中人",if(b.awoken)"真结局已完成" else "战胜觉醒奶蛙并完成结局",b.awoken)
            award("心有灵犀",when{
                b.lobbyEgg->"已在大厅与奶蛙比心"
                !b.heartUnlocked->"还差 ${30-stars} 星，集齐 30 星后回大厅比心"
                else->"回大厅徒手比心，食指尖在上相碰，拇指尖在下相碰"
            },b.lobbyEgg)
        }
        val worn=when{
            b.adornment==1 && b.medalUnlocked->"星徽勋章"
            b.adornment==2 && b.crownUnlocked->"拳王冠"
            else->"未佩戴"
        }
        val cup=if(stars<total)"$total 星解锁金杯" else if(b.displayCup)"金杯已展示" else "金杯已隐藏"
        label("大厅奶蛙    ·    $worn     /     $cup",21,aqua,FontWeight.Bold)
        fun wear(item:Int){
            if(b.adornment!=item){b.adornment=item;b.save()}
        }
        line{
            key("不佩戴",b.adornment==0,136){wear(0)}
            key(if(!b.medalUnlocked)"12 星 · 勋章" else "星徽勋章",b.adornment==1,184,b.medalUnlocked){wear(1)}
            key(if(!b.crownUnlocked)"${Campaign.crownStars} 星 · 王冠" else "拳王冠",b.adornment==2,184,b.crownUnlocked){wear(2)}
            key(if(stars<total)"$total 星 · 金杯" else if(b.displayCup)"隐藏金杯" else "展示金杯",
                stars>=total&&b.displayCup,184,stars>=total){b.displayCup=!b.displayCup;b.save()}
        }
        line{
            key("个人战绩",false,174){g.honours(false)}
            key("拳套与道具",false,190){g.openSoul()}
            key("回大厅看装饰",true,219){g.home()}
        }
    }
    @Composable fun sides(left:Boolean){
        when(g.page){
            Page.ALBUM->GalleryScreen(left)
            Page.MIRROR->mirrorSide(left)
            else->if(left){
                Spacer(Modifier.height(138.dp))
                key("关卡挑战",true,icon=0){g.mode=Mode.TOUR;g.selected=b.last;g.go(Page.SELECT)}
                key("自由对战",icon=1){openRoster(Mode.FREE)}
                key("训练场",icon=2){g.gym()}
                key(if(b.awoken)"无尽模式" else "无尽 · 觉醒后开",enabled=b.awoken,icon=3){g.openTrail()}
                if(g.secretOpen)key("觉醒奶蛙",icon=10,skin=2){g.awaken()}
                if(!granted(Motion.HAND))key("开启手部追踪",skin=4){g.permission()}
            }else{
                Spacer(Modifier.height(138.dp))
                soulSignKey(0)
                key(if(g.immersive)"VR   ·   "+ArenaChoice.labels[g.activeStyle] else if(g.vr)"进入 VR 场馆" else "MR / VR  场馆",icon=8,skin=4){g.showArenas()}
                key("拳套与道具",icon=4){g.openSoul()}
                key("奶蛙图鉴",icon=5){g.go(Page.ALBUM)}
                key("个人战绩",icon=6){g.go(Page.STATS)}
                if(b.awoken)line{
                    key("设置",false,148,icon=7){g.go(Page.SETTINGS)}
                    key("奶镜",true,148,icon=9){g.go(Page.MIRROR)}
                }else key("设置",icon=7){g.go(Page.SETTINGS)}
            }
        }
    }
    @NonSkippableComposable
    @Composable fun hud(f:Fight){
        val drill=g.practice
        val m=g.motion
        val charge=maxOf(m.leftCharge,m.rightCharge)
        val ready=charge>=.999f
        val hand=if(m.leftCharge>m.rightCharge)"左拳" else "右拳"
        val chargeColor=if(ready)gold else aqua
        // Keep the attacking hand visible without changing the score line every sample.
        val chargeText=when{
            f.paused || f.rescue || f.readRing!=null || f.stun>0f || f.stiff>0f || charge<=0f->null
            ready->"${hand}已蓄满"
            else->"${hand}蓄力中"
        }
        val incoming=f.qte>0f && f.guard!=Guard.NONE
        val defending=incoming && f.canDefend
        val chasing=f.follow!=Follow.NONE

        if(f.resuming && !f.paused){
            if(f.masterEntering)actionLine("蛙大师迎战 · 限时击倒",gold,ticks=actionTicks(f.resumeLeft))
            else actionLine("准备继续 · "+f.resumeCue(),aqua,ticks=actionTicks(f.resumeLeft))
            return
        }

        if(drill!=null){
            val skill=drill.skill
            val lost=f.paused || (drill.showing && !m.headValid)
            if(drill.showing){
                demo(skill,drill.progress,f.readRings)
                timingNote("看示范   ·   "+skill.title,aqua)
                actionLine(if(lost)trackingHint(m) else m.palmHint(drill.demoHint),if(lost)sub else gold)
                if(skill==GymSkill.GUARD)BreakStrip(f,"轻拳找空当")
                return
            }
            if(!lost && !drill.canSkip && drill.wait<=0f && drill.feedback.isEmpty() &&
                (f.follow==Follow.RUSH || f.phase==Phase.BARRAGE)){
                rapidCue(f,m)
                return
            }
            val stage=when{
                drill.canSkip -> "右下角可重试或跳过"
                drill.wait>0f -> drill.stage
                skill==GymSkill.READ && f.readRing!=null -> "第 ${f.readCleared+1} / ${readLessonMoves.size} 拍"
                chasing && f.followReady -> "轮到你了  ·  ${f.followHits}/${f.followGoal}"
                else -> "轮到你了  ·  "+drill.stage
            }
            val beats=skill.focus>=0 && !lost && drill.feedback.isEmpty() && drill.wait<=0f
            if(beats)comboBeats(f,skill.focus) else timingNote(skill.title+"    /    "+stage,aqua)
            if(lost || drill.feedback.isNotEmpty()){
                val done=drill.passed && drill.feedback.isNotEmpty()
                val message=if(done || !lost)drill.feedback else trackingHint(m)
                actionLine(m.palmHint(message),when{done->gold;lost->sub;else->red})
                return
            }
            if(skill.optional){
                situationPrompt(f,skill,charge,chargeText)
                return
            }
            if(chasing){
                followPrompt(f,chargeText,ready)
                return
            }
            if(incoming && !defending){
                actionLine(f.incoming()+" · 耐力耗尽，先收拳",red,13,actionTicks(f.qte))
                return
            }
            if(defending){
                val guide=if(skill!=GymSkill.ARMOR)f.defenseCue() else when{
                    f.qte<=f.perfectWindow && (f.guardingNow || f.slippingNow)->"保持姿势，等来拳过去"
                    f.qte<=f.perfectWindow->"抬左拳或侧闪"
                    else->"重拳打肚皮，或等金段再防"
                }
                defenseLine(f,guide)
                return
            }
            val heavyDrill=skill==GymSkill.HEAVY && chargeText!=null
            val prompt=when{
                f.stiff>0f || f.stun>0f -> f.hint
                heavyDrill -> if(ready)"${hand}已蓄满 · 现在出拳" else "${hand}蓄力中 · 保持握拳"
                skill==GymSkill.HEAVY && m.punchHint.startsWith("普通拳") -> m.punchHint
                m.punchHint.startsWith("挥空") -> m.punchHint
                else->drill.liveHint(f) ?: when{
                    f.nextPunch!=null->f.hint
                    m.punchHint.isNotBlank()->m.punchHint
                    else->skill.call
                }
            }
            actionLine(m.palmHint(prompt),if(heavyDrill)chargeColor else cloud)
            if(heavyDrill)actionBar(charge,chargeColor)
            else if(beats && f.comboStep>0)actionBar(f.comboRemaining,if(f.comboRemaining<.24f)gold else aqua)
            if(skill==GymSkill.GUARD)BreakStrip(f,"轻拳找空当")
            if(!skill.selfPaced)actionBar(1f-drill.time/skill.duration,aqua)
            return
        }

        if(f.phase==Phase.INTRO)return
        if(f.phase==Phase.IMPACT || f.phase==Phase.VICTORY){
            hudRow{
                callout(when{f.phase==Phase.IMPACT->2;f.won->0;else->1},132)
                Column(horizontalAlignment=Alignment.CenterHorizontally){
                    label(if(f.phase==Phase.IMPACT && f.autoFinisher)"自动终结" else f.hint,23,gold,FontWeight.Bold)
                    if(f.level!=0)label("${f.score}   /   ${f.enemyScore}",24,cloud,FontWeight.Black)
                }
            }
            return
        }
        if(f.phase==Phase.BARRAGE){
            rapidCue(f,m)
            return
        }
        if(f.phase==Phase.FINISH){
            hudRow{
                label("终结一拳",23,gold,FontWeight.Black)
                label("技巧分   ${f.score}",21,cloud,FontWeight.Bold)
                if(!f.paused)label("倒计时结束自动出拳",18,sub)
            }
            if(f.paused){
                actionLine(if(f.allowAuto)f.hint else trackingHint(m),sub)
                if(!f.allowAuto)timingNote("计时暂停 · 断追满 5 秒可选自动终结")
            }else{
                val prompt=when{
                    ready -> "$chargeText · 挥出终结拳"
                    chargeText!=null -> "$chargeText · 亮金出拳"
                    else -> "$CHARGE_POSTURE 0.3 秒，亮金出拳"
                }
                actionLine(prompt,chargeColor,15,actionTicks(f.finishLeft))
                actionBar(charge,chargeColor)
            }
            return
        }

        if(f.level==0 && f.phase==Phase.FIGHT){
            val lost=f.paused
            val recovering=f.stiff>0f || f.flight>0f
            val progress="第 ${f.lesson+1} / ${f.lessonCount} 项"
            val note=f.lessonFeedback
            val correction=when{
                lost -> "先恢复追踪"
                f.canSkip -> "已试 3 次 · "+note.orEmpty()
                f.lessonPoseReady -> "动作到位"
                defending -> if(f.lesson==2)"左侧来拳" else f.move
                note!=null -> if(f.failures>0)"第 ${f.failures} 次 · $note" else note
                m.punchHint.startsWith("挥空") && f.lesson !in 2..4 -> m.punchHint
                f.lesson in 2..4 -> "先看奶蛙"
                f.lesson==1 -> "蓄力重拳"
                f.lesson==5 -> "弱点暴击"
                f.lesson==6 -> "最后一项 · 击飞"
                else -> "第一拳"
            }
            val warning=!lost && !f.lessonPoseReady && !defending && f.failures>0 && note!=null
            timingNote("$progress   ·   $correction",if(warning)gold else aqua)
            basicArt(f,if(recovering || lost)0f else charge,m.leftCharge>m.rightCharge,m.evadeProgress,m.evadeCmLeft)
            val charging=(f.lesson==1 || f.lesson==6) && !lost && !f.canSkip && !recovering
            val prompt=when{
                lost -> trackingHint(m)
                f.canSkip -> "看右下角 · 再试或跳过本项"
                else -> f.lessonAction(chargeText,ready)
            }
            val tint=when{
                lost -> sub
                f.canSkip || f.lessonPoseReady -> gold
                recovering -> sub
                charging -> chargeColor
                defending -> aqua
                else -> cloud
            }
            val deadline=when{
                f.canSkip || lost || recovering -> 0
                defending -> actionTicks(f.qte)
                f.lesson !in 2..4 && f.lessonRemaining in .001f..2f -> actionTicks(f.lessonRemaining)
                else -> 0
            }
            if(defending && !lost && !recovering && !f.canSkip && f.readRing!=null){
                defenseLine(f,prompt)
                return
            }
            actionLine(prompt,tint,if(defending)14 else -1,deadline)
            when{
                defending && !lost -> actionBar(f.qte/f.window.coerceAtLeast(.001f),tint)
                charging -> actionBar(charge,chargeColor)
                else -> Spacer(Modifier.height(9.dp))
            }
            return
        }
        // Reserve the same area for state, instruction and timer. A changing
        // opportunity should not move the scores or the player's aiming point.
        Column(Modifier.fillMaxWidth().heightIn(min=84.dp),
            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(5.dp)){
            when{
                f.paused -> {
                    timingNote(if(chasing)"追打已暂停" else "比赛已暂停")
                    actionLine(trackingHint(m),aqua)
                }
                chasing -> followPrompt(f,chargeText,ready)
                f.stun>0f -> escapePrompt(f)
                incoming && !defending -> {
                    timingNote(f.incoming()+" · 耐力耗尽",red)
                    val prompt=if(f.qte>f.stiff)"恢复后"+(if(f.readRing!=null || f.violetBeat>0)f.interruptCue(f.readCommand) else f.guard.label) else "这拳来不及了 · 先收拳"
                    actionLine(prompt,cloud,13,actionTicks(f.qte),shield=if(f.readRing==null && f.violetBeat>0 && f.qte>f.stiff)f.guard else Guard.NONE)
                    actionBar(f.qte/f.window.coerceAtLeast(.001f),red)
                }
                defending -> {
                    when{
                        f.rescue -> timingNote(if(f.domainRescue)"绝境破域 · 挡一次再接重拳" else "绝境反击 · 挡一次就能回血",red)
                        f.readRing==ReadRing.EVADE -> evadeNote(f,m)
                        f.domain -> domainNote(f)
                        f.showBreak -> BreakStrip(f,"")
                        f.readRing==ReadRing.HIT -> timingNote(f.flankInterruptNote ?: "任一手直接出拳 · 无需蓄力",ReadRing.HIT.tone())
                        else -> timingNote(f.incoming(),aqua)
                    }
                    defenseLine(f)
                }
                f.stiff>0f -> {
                    timingNote(if(f.ultimateCharging)"终极攻击正在蓄力" else "耐力耗尽 · 暂时无法攻防",red)
                    actionLine(when{
                        !f.ultimateCharging -> "放下双拳，等耐力恢复"
                        f.readRings -> "恢复后看圈 · 红打黄闪"
                        else -> "恢复后看盾牌 · 连挡三拍"
                    },cloud,13,actionTicks(f.stiff))
                }
                f.breach>0f -> {
                    breachPrompt(f,charge,chargeText)
                }
                f.flight>0f || f.transforming -> {
                    if(f.showBreak)BreakStrip(f,"")
                    else if(f.domain)domainNote(f)
                    actionLine(f.readFeedback.ifEmpty{f.hint},cloud)
                }
                else->openPlay(f)
            }
        }
    }

    // The same Fight and Motion objects are updated in place each frame.
    @NonSkippableComposable
    @Composable private fun evadeNote(f:Fight,m:Motion){
        val action=when{
            f.slippingNow -> "已到位 · 保持到合圈"
            f.dodge==Dodge.DUCK -> "屈膝 · 头再降 ${m.evadeCmLeft} 厘米"
            else -> "头肩一起往左或右移 ${m.evadeCmLeft} 厘米"
        }
        timingNote(if(m.evadeCmLeft>0 || f.slippingNow)action else
            if(f.dodge==Dodge.DUCK)"弯膝下沉，头也要降低" else "头和肩一起移向一侧",ReadRing.EVADE.tone())
    }

    @NonSkippableComposable
    @Composable private fun situationPrompt(f:Fight,skill:GymSkill,charge:Float,chargeText:String?){
        when(skill){
            GymSkill.READ->if(f.readRing!=null){
                if(f.readRing==ReadRing.EVADE)evadeNote(f,g.motion)
                defenseLine(f)
            }
                else actionLine(f.readFeedback.ifEmpty{"收拳站稳 · 等下一圈"},gold)
            GymSkill.ESCAPE->escapePrompt(f)
            GymSkill.BREACH->when{
                f.breach>0f->breachPrompt(f,charge,chargeText)
                f.stiff>0f->actionLine("耐力耗尽 · 收拳等恢复",red,13,actionTicks(f.stiff))
                f.qte>0f->{
                    domainNote(f)
                    defenseLine(f)
                }
                else->{
                    domainNote(f)
                    val action=when{
                        f.domainDodgePoint->"打${f.opening?.label}金圈，再攒 1 点"
                        f.readRings->"一拳打中胸口红圈"
                        f.domainEnergy==5->"再挡住一拳"
                        else->"看护盾方向，抬同侧拳格挡"
                    }
                    actionLine(action,aqua,if(f.readRings)-1 else 14)
                }
            }
            GymSkill.FINISH->{
                val ready=charge>=.999f && chargeText!=null
                actionLine(when{
                    ready->"$chargeText · 现在向前打"
                    chargeText!=null->"$chargeText · 亮金再打"
                    else->"$CHARGE_POSTURE 0.3 秒"
                },if(ready)gold else aqua,15,actionTicks(f.finishLeft))
                actionBar(charge,if(ready)gold else aqua)
            }
            else->Unit
        }
    }

    @NonSkippableComposable
    @Composable private fun escapePrompt(f:Fight){
        timingNote("眩晕   ·   胸前握拳，上下交替   ${f.shakes} / 6",gold)
        actionLine(f.shakeCue,cloud,13,actionTicks(f.stun))
        actionBar(f.shakes/6f,gold)
    }

    @NonSkippableComposable
    @Composable private fun breachPrompt(f:Fight,charge:Float,chargeText:String?){
        val guidance=when{
            charge>=.999f && chargeText!=null -> "$chargeText · 打任意部位"
            f.anim>0f && f.cue==Cue.MISS && f.flash.startsWith("普通拳") -> f.flash
            chargeText!=null -> "$chargeText · 亮金再打"
            else -> f.hint
        }
        timingNote("破域   6 / 6   ·   自然重拳或蓄力拳",gold)
        actionLine(guidance,gold,15,actionTicks(f.breach))
        actionBar(f.openingFraction,gold)
    }

    @NonSkippableComposable
    @Composable private fun domainNote(f:Fight){
        val tip=when{
            f.ultimateIncoming && f.readRing==ReadRing.HIT -> "打中红圈直接蓄满"
            f.readRing==ReadRing.EVADE -> "完美闪避 +1"
            f.readRing==ReadRing.HIT -> f.flankInterruptNote?.let{"$it · +2"} ?: "打中红圈 +2"
            f.ultimateIncoming -> "末拍完美格挡直接蓄满"
            f.domainDodgePoint -> "再打暴击可加 1 点"
            f.domainEnergy==5 -> "还差 1 点"
            f.qte>0f -> "格挡 +1 · 完美格挡 +2"
            else -> "满 6 点可用重拳破域"
        }
        timingNote("无量蛙处   ${f.domainEnergy}/6   ·   $tip",gold)
    }

    @NonSkippableComposable
    @Composable private fun openPlay(f:Fight){
        val m=g.motion
        val counter=f.counter>0f && f.opening!=null
        val target=f.weakPhaseTarget
        val rally=if(counter || target!=null)null else f.rallyTip
        val moodCue=f.moodVisible && f.mood!=Mood.WEAK && !f.domain && !f.overtime && !f.rescue && !f.breakLocked &&
            f.qte<=0f && f.guard==Guard.NONE && f.readRing==null && f.aura<=0f &&
            !f.fakeRetreat && !f.feinting && !f.weaving && !f.retreating && !f.canDash &&
            f.moodAge<2f && rally==null
        if(f.domain)domainNote(f)
        else if(f.overtime)timingNote("加时 · 抢先打中空当",gold)
        else if(f.showBreak){
            val extra=when{
                counter || f.taunting || rally!=null->""
                target!=null->"金靶所在部位都能打"
                f.hitBlocked && f.anim>0f->"重拳压架，轻拳换位"
                m.punchHint.isNotBlank()->m.punchHint
                moodCue->f.moodStyle
                f.focus>=0->focusNames.getOrElse(f.focus+1){focusNames.first()}
                f.level==22->"觉醒奶蛙 · "+if(f.foe==1)"本体" else "模仿中"
                f.foeShield>0f->"护盾先吸收伤害"
                f.armor>0 && (f.power?.pierce ?: 0)>0->"破甲强化 +${f.power?.pierce}"
                f.bossLogic!=null->"${f.bossLogic.kind.label} · 第 ${f.bossLogic.phase} 阶段"
                else->"每格 10 点 · 满条追打"
            }
            BreakStrip(f,extra)
        }
        if(counter){
            val gated=f.breakGate!=Gate.NONE && f.showBreak
            val verdict=when{
                f.anim<=0f->""
                f.cue==Cue.PERFECT->"完美格挡 · "
                f.cue==Cue.DODGE->"完美闪避 · "
                else->""
            }
            val prompt=when{
                f.domainDodgePoint->"打${f.opening?.label}金圈，再攒 1 点"
                f.domain || f.overtime->"反击 · 打${f.opening?.label}金圈"
                else->f.hint
            }
            actionLine(verdict+prompt,gold,11,if(gated)0 else actionTicks(f.counter))
            if(!gated)actionBar(f.openingFraction,gold)
            return
        }
        if(f.taunting){
            actionLine(f.hint,gold,11,actionTicks(f.openingTime))
            actionBar(f.openingFraction,gold)
            return
        }
        // The main target stays visible between guard changes. A combination
        // that has already started can add a move, never a rival body target.
        if(target!=null){
            val continuation=when{
                f.comboTime>.48f && f.combo.isNotEmpty()->"完成 · ${f.combo}"
                f.comboStep>0 && f.nextPunch!=null && f.comboTrack>=0->
                    (if(f.comboTrack==2)"换手接" else "可接")+punchLabel(f.nextPunch)
                else->""
            }
            weakOpeningNote(f.weakCoverText,target,continuation)
            return
        }
        if(f.readFeedback.isNotEmpty()){
            actionLine(f.readFeedback,if(f.readMistake.isEmpty())gold else red)
            return
        }
        if(f.comboTime>.48f && f.combo.isNotEmpty() && f.flight<=0f){
            actionLine("连招完成  ·  "+f.combo,gold)
            return
        }
        if(f.comboStep>0 && f.nextPunch!=null && f.comboTrack>=0){
            comboBeats(f,f.comboTrack)
            actionBar(f.comboRemaining,if(f.comboRemaining<.24f)gold else aqua)
            return
        }
        if(moodCue && f.anim<=0f){
            actionLine("${f.moodLabel} · ${f.moodAdvice}",f.moodTone)
            return
        }
        val hint=when{
            rally!=null && f.nextPunch==null && f.aura<=0f->rally
            f.canUnleash && b.awoken && f.nextPunch==null && f.anim<=0f->"拳域已就绪 · 右下角可展开"
            f.bossLogic!=null && f.neutralForAdvice()->if(f.training && f.bossLogic.hint==f.bossLogic.kind.tip)
                f.bossLogic.kind.sparringTip else f.bossLogic.hint
            else->f.hint
        }
        actionLine(m.palmHint(hint),cloud,if(f.hp<f.maxHp*.25f)13 else -1)
    }

    @NonSkippableComposable
    @Composable private fun followPrompt(f:Fight,chargeText:String?,ready:Boolean){
        if(f.follow==Follow.RUSH){
            rapidCue(f,g.motion)
            return
        }
        val live=f.followReady
        val error=f.followCorrection!=null
        val tone=when{
            error -> red
            f.follow==Follow.TARGET && !ready -> aqua
            else -> gold
        }
        if(g.practice==null){
            val name=when(f.follow){
                Follow.SEQUENCE -> "随机跟拳"
                Follow.TARGET -> "蓄力追靶"
                else -> ""
            }
            val prefix=if(!live && f.followLeft>0f && f.breakStartAge.isFinite())"已破韧 · " else ""
            timingNote("$prefix$name   ${f.followHits} / ${f.followGoal}",gold)
        }
        actionLine(f.pursuitCue(g.motion,chargeText,ready),tone,if(live)11 else -1,
            if(live)actionTicks(f.followLeft) else 0)
        if(live)actionBar(f.followLeft/f.followDuration.coerceAtLeast(.001f),if(error)gold else tone)
    }
    private fun trackingHint(m:Motion)=m.trackingGuide
    @NonSkippableComposable
    @Composable fun foot(){
        val f=g.fight
        val m=g.motion
        if(g.endingAssist || g.page==Page.PLAY && f?.allowAuto==true){
            val target=if(g.endingAssist)"继续" else "自动终结"
            val aim=if(m.usingEyes)"注视" else "转头对准"
            hintTag("$aim「$target」${ASSIST_SECONDS} 秒",gold)
            meter(g.arena.dwell/ASSIST_SECONDS,gold,7)
        }
        when(g.page){
            Page.PLAY->if(f!=null)hudRow{
                val drill=g.practice
                val unleash=drill==null && b.awoken && f.surge==null && f.canUnleash
                val notes=drill==null && !f.training && f.level>0 && f.chaos==null && !f.allowAuto && !f.canSkip
                if(notes)fightNote(f,g.time)
                if(drill!=null && f.trail==null){
                    if(drill.canSkip){
                        key("重试",true,130){g.repeatSkill()}
                        key("跳过",false,130){g.finishSkill(true)}
                    }
                    if(drill.manual && !drill.canSkip)key("训练场",false,144){g.gym()}
                }
                if(f.allowAuto)key("自动终结",true,178,allowDwell=true){f.finishNow()}
                if(f.canSkip && f.trail==null){
                    key("再试",true,130){g.retryLesson()}
                    key("跳过",false,130){g.skipLesson()}
                }
                if(!notes && unleash)key("展开拳域",true,176){f.unleash()}
                key("暂停",false,142){g.go(Page.PAUSE)}
                if(notes){
                    if(unleash)key("展开拳域",true,184){f.unleash()}
                    else Spacer(Modifier.width(184.dp))
                }
            }
            Page.ENDING->{
                when{
                    g.endingAssist->{
                        key("继续",true,174,allowDwell=true){g.endStep()}
                    }
                    !m.both && !granted(Motion.HAND) && g.stage<3->handAccess(true)
                    g.stage==1 && g.mirrorRoute.mayRetry -> line{
                        key(if(g.facePermission)"重试面捕" else "开启面捕",true,152){g.mirrorRoute.retry()}
                        label(if(g.facePermission)"仍可用动作互动" else "需面部和麦克风权限",17,sub)
                    }
                    g.missing>.25f->label("已暂停 · ${ceil(5f-g.missing).toInt()} 秒后可选「继续」",20,gold)
                    g.stage==2->label("可以继续照镜子，想结束时再碰拳",19,sub)
                    g.stage<2->label("让双手或手柄都留在视野里",20,sub)
                    else->label("奶拳   /   终章",20,gold)
                }
            }
            Page.WAKE->{
                if(!m.both && !m.controllers && !granted(Motion.HAND))handAccess(true)
                else if(g.age>=8f && m.trackedHands && !g.secretAccepted)
                    hintTag(if(m.controllers)"按住扳机，用虚拟指尖轻触" else "双手留在视野里，用一只手轻触")
                key("稍后挑战",width=190){g.home()}
            }
            else->Unit
        }
    }
    @Composable fun centerPanel(){
        val topic=g.guide
        if(topic!=null){
            playGuide(topic)
            return
        }
        val f=g.fight
        val m=g.motion
        val arms=m.both
        val total=Campaign.totalStars
        val match=if(g.mode==Mode.CHAOS)g.chaos?.bout ?: Campaign[g.level] else Campaign[g.level]
        val needsHands=!arms && (g.page==Page.CALIBRATE || g.page==Page.READY) && !granted(Motion.HAND)
        val setupWarning=if(!m.headValid || needsHands)m.trackingGuide else null
        when(g.page){
            Page.HOME->{
                line{
                    artwork(R.drawable.ink_marquee,Modifier.size(224.dp,112.dp))
                    Box(Modifier.size(172.dp,56.dp),contentAlignment=Alignment.Center){
                        strap(1,Modifier.matchParentSize())
                        line{badge(12,28);label("${b.stars} / $total",22,gold,FontWeight.Black)}
                    }
                }
                line{
                    key("扫描房间",false,188,icon=11){g.calibrate()}
                    val cleared=b.medals[Campaign.mainIds.last()] and 1!=0
                    key(when{g.secretOpen->"觉醒挑战";cleared->"继续补星";else->"继续  ·  "+roundNumber(b.last)},true,206){
                        when{g.secretOpen->g.awaken();cleared->g.findStars();else->g.choose(Mode.TOUR,b.last)}
                    }
                }
                Spacer(Modifier.height(7.dp))
                val notice=g.menuPermissionHint
                hintTag(notice.ifEmpty{m.selectGuide(granted(Motion.HAND))},if(notice.isEmpty())cloud else gold)
            }
            Page.SELECT->{
                val lastOpen=b.last
                val training=g.mode==Mode.TRAIN
                val free=g.mode==Mode.FREE || training
                val s=g.selected.takeIf{it in Campaign.mainIds && (free || it<=lastOpen)} ?: lastOpen
                val progress=when{
                    g.mode!=Mode.TOUR -> ""
                    b.awoken -> "  ·  奶镜已开放"
                    g.secretOpen -> "  ·  挑战觉醒奶蛙，开启奶镜"
                    else -> "  ·  还差 ${total-b.stars} 星开启隐藏战"
                }
                if(free)rosterHeader(training)
                else title("关卡挑战","★  ${b.stars} / $total$progress",0)
                if(free && g.freeRosterBossTab){
                    freeBossRoster(training)
                    line{
                        if(training)key("回训练场",width=176){g.gym()} else home()
                        if(b.awoken)key("无尽远征",width=192,icon=3){g.openTrail()}
                    }
                    return
                }
                val rows=remember{Campaign.mainIds.chunked(6)}
                for(row in rows)line{
                    for(id in row)boutCard(id,free || id<=lastOpen,id==s)
                }
                levelSelection(s)
                line{
                    if(training)key("回训练场",width=176){g.gym()} else home()
                    if(g.mode==Mode.TOUR)key("关卡记录",false,172){g.openRecords(s)}
                    if(g.secretOpen && g.mode==Mode.TOUR)key("隐藏挑战",false,167){g.awaken()}
                    if(training)key("准备陪练",true,192){g.chooseSparring(Campaign[s].form)}
                    else key("查看第 ${roundNumber(s)} 关",true,192){g.choose(g.mode,s)}
                }
            }
            Page.INFO->{
                val boss=g.freeBoss
                if(boss!=null){
                    freeBossDetails(boss)
                    focus()
                    line{key("重选对手",false,182){g.go(Page.SELECT)};key("准备上场",true,213){g.begin()}}
                    return
                }
                line{
                    portrait(match.form,154)
                    Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)){
                        title(match.name,"第 ${roundNumber(g.level)} 关")
                        label("${match.scene}   ·   ${match.duration.toInt()} 秒   ·   "+if(match.armor>0)"有护甲" else "无护甲",23,sub)
                        val weak=if(g.level==21)"阶段弱点   /   赫·左侧腹  →  苍·右侧腹  →  茈·肚皮"
                            else "固定弱点   /   "+match.base.label
                        label(weak,21,aqua,FontWeight.Bold)
                        if(g.mode!=Mode.CHAOS)label(styleTip(match.form,g.level==22,readRings=b.readRings),20,gold,FontWeight.Bold)
                    }
                }
                if(g.mode==Mode.TOUR){
                    campaignTargets(match)
                    levelBests(g.level)
                }
                levelGuide(match)
                focus()
                line{key("重新选关",false,182){g.go(Page.SELECT)};key("准备上场",true,213){g.begin()}}
            }
            Page.SCAN->{
                surveyMap(g)
                line{
                    setupBack()
                    key("重新定位",false,162){g.rescan()}
                    key("撤销调整",false,164,g.arena.walk.canUndo){g.arena.walk.undo()}
                    key("完成扫描",true,186,m.headValid){g.acceptRoom()}
                }
            }
            Page.CALIBRATE->{
                line{calibrationArt(if(setupWarning==null)m.calibrationStage else 1);title("身高、臂展与拳套",m.calibrationStep)}
                label(setupWarning ?: m.calibrationHint,25,gold,FontWeight.Bold)
                label(g.menuPermissionHint.ifEmpty{if(arms)m.inputStatus() else "举起双手柄或双手，校准后可试 8 拳"},20,aqua)
                meter(m.calibrationProgress,aqua,18)
                line{setupBack();handAccess(needsHands);key("重新校准",false,186){m.beginCalibration()}}
            }
            Page.READY->{
                if(m.trialActive){
                    line{stanceArt(if(setupWarning==null)2 else 1,m.trialLeft,m.trialReturning);title("试拳校准","第 "+(m.trialStep+1).coerceAtMost(8)+" / 8 拳")}
                    label(setupWarning ?: m.trialHint,27,gold,FontWeight.Bold)
                    meter(m.trialProgress,aqua,14)
                    label(when{
                        !m.headValid->"恢复定位后再试拳"
                        g.menuPermissionHint.isNotEmpty()->g.menuPermissionHint
                        needsHands->"裸手试拳请点「手部权限」，也可用双手柄"
                        else->m.trialAction
                    },21,sub)
                    if(arms)label(m.inputStatus(),20,aqua)
                    line{setupBack();handAccess(needsHands);key("跳过试拳",false,190){g.skipTrial()}}
                    return
                }
                if(g.reviewingTrial){
                    title("试拳校准",m.inputSource())
                    if(m.trialComplete){
                        label(m.trialHint,26,gold,FontWeight.Bold)
                        label(m.trialAction,22,cloud)
                    }else{
                        label("输入方式已切换，可用当前设备重新试拳",23,gold)
                    }
                    line{key("再试一次",false,188){g.tryPunches()}
                        key(if(g.setupReturn==Page.GYM)"回训练场" else "返回设置",true,188){g.leaveSetup()}}
                    return
                }
                val skill=g.nextSkill
                val returning=if(g.continueFight)f else null
                val ticket=g.trailMatch
                val boss=g.freeBoss
                val canStart=m.headValid
                val basics=g.mode==Mode.LESSON
                title(when{returning!=null->"返回擂台";basics->"新手教学";skill!=null->"拳法课   ·   "+skill.title
                    ticket!=null->ticket.title;g.mode==Mode.TRAIN->"自由陪练";boss!=null->"自由对战";else->match.name},
                    when{ticket!=null->ticket.routeTitle();boss!=null->boss.label;basics && returning==null->"7 项基础动作"
                        g.mode==Mode.TRAIN && skill==null && returning==null->match.name;else->""})
                if(g.mode==Mode.CHAOS && skill==null && !basics)g.chaos?.let{label(it.brief(b.readRings),22,gold)}
                val tracking=if(arms)m.inputStatus() else m.trackingGuide
                val status=when{
                    !m.headValid->tracking
                    !g.scanned->"定位已变化，请先重新扫描房间"
                    !arms && m.controllers->m.inputSource()
                    !arms && !needsHands->if(returning!=null)"头显已定位，可先继续" else "擂台已就绪，举起双手柄或双手即可出拳"
                    else->setupWarning ?: tracking
                }
                label(status,22,aqua)
                if(g.menuPermissionHint.isNotEmpty())label(g.menuPermissionHint,20,gold)
                else if(m.controllers && setupWarning==null && arms)label(m.controllerGuide(),20,sub)
                if(m.trialComplete && basics && returning==null){
                    label(m.trialHint,20,aqua)
                    label(m.trialAction,19,sub)
                }
                if(returning!=null){
                    val next=when(returning.phase){
                        Phase.BARRAGE->"抬头约 45° 看空中红圈，单手也能连续打。"
                        Phase.FINISH->"$CHARGE_POSTURE 0.3 秒，亮金后出拳。"
                        else->returning.resumeCue()
                    }
                    label(next,22,gold)
                }else if(skill!=null){
                    lessonArt(skill,1f,b.readRings)
                    label(m.palmHint(skill.example),25,gold)
                    when(skill){
                        GymSkill.READ->label("红圈合拢前直接打，左右手都行。黄圈闪避，合圈后回正。",21,aqua)
                        GymSkill.RUSH->label("胸腹红圈 4 秒内打中 6 拳。同手也行，换靶保留进度。",21,aqua)
                        GymSkill.ESCAPE->label("先一拳高、一拳低，4 秒内交换 6 次。两只手都要动。",21,aqua)
                        GymSkill.BREACH->label(if(b.readRings)"从 4 点练起。直接打胸口红圈加 2 点，再重拳破域。"
                            else "从 4 点练起。挡两拳，或在金段挡一拳。脸颊金圈有加成。",21,aqua)
                        GymSkill.FINISH->label("10 秒内自己挥拳。实战超时会自动出拳，练习只记自己打的。",21,aqua)
                        GymSkill.HEAVY->label("听到蓄满提示，用亮金拳套打出。直接发力也算。",21,aqua)
                        GymSkill.GUARD->label("轻拳打空当，重拳压护架。实战中进攻打满就能追打。",21,aqua)
                        GymSkill.CHAIN->label("完美防守攒满后，格挡要再命中，闪避要再暴击。",21,aqua)
                        GymSkill.TARGET->label("$CHARGE_POSTURE，不用停稳，格挡时也能蓄力",21,aqua)
                        else->Unit
                    }
                    label(if(skill.selfPaced)"不计总时长。按实战节奏做对一次，可随时暂停回训练场。"
                        else if(skill==GymSkill.READ)"先看示范，再连续做对 ${readLessonMoves.size} 拍。练习不计分。"
                        else "先看示范，做对一次即通过。连续 3 次没做到，可选重试或跳过。",20,sub)
                }else if(ticket!=null){
                    trailBrief(ticket)
                }else if(boss!=null){
                    freeBossBrief(boss,g.mode==Mode.TRAIN)
                }else line{
                    stanceArt(3)
                    Column(horizontalAlignment=Alignment.CenterHorizontally){
                        if(!basics && g.mode!=Mode.TRAIN && g.mode!=Mode.CHAOS)
                            label(styleTip(match.form,g.level==22,readRings=b.readRings),21,aqua,FontWeight.Bold)
                        if(b.readRings){
                            label("红圈直接打，左右手都行，无需蓄力",21,ReadRing.HIT.tone(),FontWeight.Bold)
                            label("黄圈低头或侧闪，合圈后回正",21,ReadRing.EVADE.tone(),FontWeight.Bold)
                        }else{
                            label("$CHARGE_POSTURE，0.6 秒不出拳就蓄满",21)
                            label(m.palmHint("格挡也能蓄力。亮金再打，张掌取消。"),19,sub)
                        }
                        label(when{
                            basics->"先学出拳和防守，最后用重拳打肚皮"
                            g.mode==Mode.TRAIN->"不限时，不计关卡纪录。右下角可暂停。"
                            g.level==21->"领域内攒满 6 点，3 秒内用重拳打中任意部位"
                            b.readRings && g.level==22->"摇摆乱拳共四拍，每拍看新圈换动作"
                            b.readRings->"合圈前打断。看到「准备连打」，等金圈变红再打"
                            g.level==22->"摇摆乱拳有 4 拍，每拍都能防守"
                            else->"防守条进入金段时格挡或闪避，保持到来拳落下"
                        },19,gold)
                    }
                }
                line{setupBack();handAccess(needsHands)
                    key(when{!g.scanned->"重新定位";returning!=null->"继续比赛";skill!=null->"看示范"
                        basics->"开始教学";g.mode==Mode.TRAIN->"开始陪练";else->"开始对战"},true,194,canStart){g.start()}}
            }
            Page.PLAY->if(f!=null)hud(f)
            Page.PAUSE->if(f!=null){
                val practice=g.practice
                val ticket=f.trail
                val boss=f.bossLogic?.kind
                val surge=f.surge
                val lesson=f.level==0
                val closing=f.phase==Phase.IMPACT || f.phase==Phase.VICTORY
                val settling=f.phase==Phase.BARRAGE && f.barrageLeft<=0f
                val subject=when{
                    ticket!=null->ticket.routeTitle()+" · "+ticket.title
                    practice!=null->"拳法课 · "+practice.skill.title
                    lesson->"新手教学"
                    boss!=null->(if(f.training)"自由陪练 · " else "自由对战 · ")+boss.label
                    f.training->"自由陪练"
                    g.mode==Mode.TOUR->"第 ${roundNumber(f.level)} 关 · ${f.bout.name}"
                    else->f.bout.name
                }
                line{
                    rivalPortrait(f.foe,boss,86)
                    Column(horizontalAlignment=Alignment.CenterHorizontally){
                        title("暂停",subject)
                        if(surge!=null)label(surge.title+"  ·  "+surge.surgeTally(),22,aqua,FontWeight.Bold)
                        else if(boss!=null && f.training)label(boss.sparringTip,20,aqua,FontWeight.Bold)
                        else if(practice==null && !lesson && !f.training && f.chaos==null)
                            label(styleTip(f.foe,f.level==22,boss,readRings=f.readRings),20,aqua,FontWeight.Bold)
                    }
                }
                if(ticket!=null)trailPause(ticket,f)
                if(m.controllers && !closing)label(m.controllerGuide(),20,aqua)
                if(g.mode==Mode.CHAOS && !f.training && !f.resolved)g.chaos?.let{label(it.brief(f.readRings),21,sub)}
                if(g.mode==Mode.TOUR && !f.training)campaignProgress(f)
                if(!f.training && (g.mode==Mode.TOUR || g.mode==Mode.SECRET)){
                    label("擂台用时  "+recordTime(f.clearCentis)+"     技巧分  "+f.score,23,aqua,FontWeight.Bold)
                    levelBests(f.level,compact=true)
                }
                val advice=when{
                    surge!=null -> surge.surgeAction(preparing=true)
                    practice!=null->when{
                        practice.canSkip->"继续后看右下角，点「重试」或「跳过」"
                        practice.feedback.isNotBlank()->practice.feedback
                        practice.showing->"先看示范，出现「轮到你了」再做动作"
                        f.readRing!=null->f.interruptCue()
                        f.follow==Follow.RUSH->f.rushAdvice()
                        practice.skill==GymSkill.BREACH && f.breach>0f->"重拳打中任意部位，脸颊金圈伤害更高"
                        practice.skill==GymSkill.ESCAPE->"两拳同时换高度，还差 ${6-f.shakes} 次"
                        f.followReady->f.pursuitCue(m,null,false)
                        else->practice.skill.call
                    }
                    closing->f.resultReason
                    settling->"连打时间已到，正在判定最后一拳。"
                    f.phase==Phase.BARRAGE->"抬头看胸腹红圈，共 ${f.finisherRingCount} 靶。每靶 1.5 秒，每拳命中加 10 分。"
                    f.phase==Phase.FINISH->"$CHARGE_POSTURE 0.3 秒，亮金后出拳。"
                    f.follow==Follow.RUSH->f.rushAdvice()
                    f.readRing!=null->f.interruptCue()
                    f.rescue || f.guard==Guard.EITHER->f.opponentGuide()
                    f.bossLogic!=null && f.neutralForAdvice() && f.bossLogic.hint!=f.bossLogic.kind.tip->f.bossLogic.hint
                    f.bossLogic!=null && f.neutralForAdvice()->if(f.readRings)
                        "红圈直接打，黄圈闪开后找空当反击" else "盯住来拳提示，挡住或闪开后找空当反击"
                    f.level>0 && f.drill.isEmpty() && (f.phase==Phase.INTRO || f.phase==Phase.FIGHT)->f.opponentGuide()
                    lesson && f.canSkip->"继续后看右下角，点「再试」或「跳过」"
                    lesson && f.phase==Phase.FIGHT && !f.paused && !f.resuming->f.hint
                    else->"双拳收回胸前，准备好再继续"
                }
                if(advice.isNotBlank())label(m.palmHint(advice),22,gold,FontWeight.Bold)
                val recovery=when{
                    surge!=null -> when {
                        surge.depleted || surge.splitting || surge.failed -> surge.surgeHint()
                        surge.settling -> "绝招结束，准备回到对战"
                        else -> surge.kind.surgeGuide
                    }
                    closing->"本局已结算，继续观看收尾演出。"
                    f.readRing==ReadRing.HIT->f.flankInterruptNote?.let{"左右按你看到的方向，$it。"} ?: "红圈合拢前，任一手直接打中标记即可。"
                    f.readRing==ReadRing.EVADE->"保持闪避姿势，等黄圈合拢再回正。"
                    f.rescue || f.guard==Guard.EITHER->"左拳护左脸，或右拳护右脸，保持到来拳落下。"
                    f.sideShields->"左拳护左脸，右拳护右脸。双拳同时抬起，保持分开。"
                    f.weakPhaseTarget!=null->"金靶标出可打的部位。左右按你看到的方向，整片都能打。"
                    settling->"收回双拳，准备打出终结一拳。"
                    f.phase==Phase.BARRAGE->"单手也能连打，六段亮满后循环，拳数不限。追踪中断时仍计时。"
                    f.follow==Follow.RUSH && practice?.showing!=true && f.rushComplete->"六段已亮满，等下一招。"
                    f.follow==Follow.RUSH && practice?.showing!=true->"两处各 2 秒，换靶保留进度。同手可连打，第一靶也能打满。"
                    f.violetBeat>0 && f.ultimateIncoming->"终极共三拍。看盾牌逐拍抬拳，末拍完美格挡可直接攒满 6 点。"
                    f.violetBeat>0->"左右随机，逐拍抬同侧拳，保持到来拳落下。"
                    practice?.skill==GymSkill.FINISH->"练习只记自己打出的拳，超时可以重试。"
                    f.phase==Phase.FINISH->"倒计时结束自动出拳。追踪中断 5 秒后，右下角可选自动终结。"
                    !arms->trackingHint(m)
                    practice!=null->if(practice.manual)"练习结束后返回训练场。" else "这是赛前练习，正式对战还没开始。"
                    lesson->"可在训练场重看教学，跳过的动作也能重新练习。"
                    f.training->"自由陪练不限时，不计关卡星和纪录。"
                    ticket!=null->""
                    else->"继续后先看准备提示。返回大厅将放弃本局。"
                }
                if(recovery.isNotBlank())label(recovery,20,sub)
                val atRisk=ticket?.master==true && !f.resolved
                var surrender by remember(f){mutableStateOf(false)}
                if(atRisk)label(if(surrender)"确认认输？本局远征将立即失败，已购商品和金币会清空。"
                    else "抢店挑战 · 必须限时击倒蛙大师，认输将结束本局远征。",19,red,FontWeight.Bold)
                else if(ticket!=null && !f.resolved)label("保存退出保留路线。下次沿用入场生命和装备，从本场开头再战。",19,sub)
                val resume=when{
                    closing->"继续观看"
                    settling->"继续"
                    f.follow==Follow.RUSH && f.rushComplete->"继续"
                    f.phase==Phase.BARRAGE || f.follow==Follow.RUSH && practice?.showing!=true->"继续连打"
                    practice!=null->"继续练习"
                    f.phase==Phase.FINISH->"继续终结"
                    lesson->"继续教学"
                    f.training->"继续练习"
                    else->"继续比赛"
                }
                if(atRisk && surrender)line{
                    key("继续挑战",true,210){surrender=false;g.resumeFight()}
                    key("确认认输",false,194,skin=2){g.home()}
                }else line{
                    if(atRisk)key("认输退场",false,176){surrender=true}
                    else if(ticket!=null)key("保存退出",false,176){g.home()}
                    else if(b.pending)key("进入终章",false,176){g.home()} else home()
                    if(f.training && practice==null)key("更换陪练",false,169){g.go(Page.SELECT)}
                    key("玩法图解",false,176,icon=2){g.showGuide(g.suggestGuide())}
                    key(if(!g.scanned)"重新定位" else resume,true,203){g.resumeFight()}
                }
            }
            Page.RESULT->if(f!=null && f.trail!=null){
                val ticket=f.trail
                val run=g.trail
                resultCard(if(f.won)0 else 1,if(f.won)"胜  利" else "惜  败",
                    (if(ticket.rank<0)ticket.difficulty.label else "难度 ${ticket.rank}")+" · 第 ${ticket.node.depth+1} 层 · ${ticket.title}")
                label(run.message,26,if(f.won)gold else sub,FontWeight.Bold)
                if(f.won)ticket.boss?.let{boss->
                    if(run.unlocked(boss))label("${boss.label}已开放自由对战和自由陪练",22,aqua,FontWeight.Bold)
                }
                label("生命 ${run.hp} / ${run.build.maxHp}     金币 ${run.gold}     护盾吸收 ${f.power?.absorbedTotal?.toInt() ?: 0}",21,aqua)
                label("本场 ${f.score} 分   ·   累计 ${run.wins} 胜   ·   ${run.score} 分",20,sub)
                val next=when(run.stage){
                    TrailStage.REWARD->"挑战利品"
                    TrailStage.CLEAR->"远征通关"
                    TrailStage.LOST->"远征总结"
                    else->if(ticket.master && run.robbed)"领取免费商品" else "继续远征"
                }
                line{home();key(next,true,200){g.openTrail()}}
            }else if(f==null && b.awoken && g.mode==Mode.SECRET){
                resultCard(2,"觉醒奶蛙   ·   胜","真结局")
                if(b.closingScore.isNotBlank())label(b.closingScore,32,gold,FontWeight.Black)
                levelBests(22)
                label("已解锁奶镜、无尽模式、破晓拳套和拳域",22,aqua)
                line{home();key("打开奶镜",true,189){g.go(Page.MIRROR)}}
            }else if(f!=null){
                val lesson=g.mode==Mode.LESSON
                val endless=g.mode==Mode.ENDLESS || g.mode==Mode.CHAOS
                val title=when{
                    lesson->"教学完成"
                    f.won && g.mode==Mode.SECRET->"觉醒奶蛙   ·   胜"
                    f.won->"胜  利"
                    else->"惜  败"
                }
                val detail=when{
                    lesson->"已学完基础动作，可回训练场自由选练"
                    g.mode==Mode.TOUR->"第 ${roundNumber(f.level)} 关  ·  ${f.resultReason}"
                    f.freeBoss!=null->"${f.freeBoss.label}  ·  ${f.resultReason}"
                    else->f.resultReason
                }
                resultCard(if(f.won)0 else 1,title,detail)
                if(g.mode==Mode.TOUR){
                    campaignStars(f)
                    campaignProgress(f)
                    val earned=b.medals[f.level]
                    val missed=3-earned.countOneBits()
                    val next=when{
                        g.secretOpen && !b.awoken->"$total 星集齐，隐藏挑战已开放。"
                        f.level==Campaign.mainIds.last() && f.won && !g.secretOpen->
                            "还差 ${total-b.stars} 星开放隐藏挑战。去第 ${roundNumber(FinalRoute.firstMissing(b.medals))} 关补星。"
                        earned and 1==0->when{
                            earned!=0->"已获挑战星会保留。再战获胜即可通关。"
                            f.level!=Campaign.mainIds.last()->"获胜后开启第 ${roundNumber(Campaign.next(f.level))} 关，两颗挑战星可以分局拿。"
                            else->"先击败茈，再补齐 $total 星开启隐藏挑战。"
                        }
                        missed>0->"本关已通关。还差 $missed 颗挑战星，可以分局补齐。"
                        else->"本关已满星。最快通关和最高技巧分可以分局刷新。"
                    }
                    label(next,20,aqua)
                }
                if(g.mode==Mode.SECRET&&f.won)label("已解锁奶镜、无尽模式、破晓拳套和拳域",21,gold)
                if(endless)label((if(f.won)"当前 ${g.streak} 连胜" else "本轮结束")+"    /    无尽最佳 ${b.record} 连胜",23,aqua)
                if(lesson)label("训练场可以重看教学，单独练习每种拳法。",21,aqua)
                else{
                    label("技巧分    你  ${f.score}     VS     ${f.enemyScore}  对手",27,cloud,FontWeight.Black)
                    if(g.mode==Mode.TOUR || g.mode==Mode.SECRET)roundBests(f)
                    if(g.mode==Mode.FREE)label("自由对战不计关卡星和关卡纪录。",20,aqua)
                    val response=if(f.readRings)"打断 ${f.interrupts}" else "完美格挡 ${f.parries}"
                    label("命中 ${f.hits}    暴击 ${f.crits}    $response    击飞 ${f.launches}    连打 ${f.barrageHits}",21,sub)
                }
                line{
                    home()
                    val replay=when{
                        lesson->"重看教学"
                        endless->"重新开始"
                        g.mode==Mode.TOUR && !f.won->"重试本关"
                        g.mode==Mode.TOUR && b.medals[f.level]!=7->"再战补星"
                        else->"再来一场"
                    }
                    key(replay,!f.won || g.mode==Mode.FREE,179){g.streak=0;g.begin()}
                    when{
                        g.mode==Mode.SECRET && f.won && b.awoken->key("打开奶镜",true,173){g.go(Page.MIRROR)}
                        g.mode==Mode.TOUR && g.secretOpen->key("隐藏挑战",f.won,175){g.awaken()}
                        g.mode==Mode.TOUR && f.level==Campaign.mainIds.last() && f.won->key("去补星",true,166){g.findStars()}
                        g.mode==Mode.TOUR && f.won->key("挑战第 ${roundNumber(Campaign.next(f.level))} 关",true,199){g.next()}
                        g.mode==Mode.FREE->key("更换对手",false,179){g.go(Page.SELECT)}
                        endless && f.won->key("延续连胜",true,179){g.next()}
                        lesson->key("回训练场",true,165){g.gym()}
                        else->Unit
                    }
                }
            }
            Page.GYM->{
                val list=GymSkill.entries;val skill=list[g.gymIndex]
                val done=when{b.learned and skill.mask!=0->"已掌握";b.skipped and skill.mask!=0->"已跳过";else->"待练习"}
                title("训练场",(if(skill.optional)"选练   " else "技巧   ")+number(g.gymIndex+1)+" / "+list.size+"      "+done,2)
                lessonArt(skill,if(skill==GymSkill.READ)(g.age%READ_DEMO_SECONDS)/READ_DEMO_SECONDS
                    else (g.age%3.6f/2.9f).coerceAtMost(1f),b.readRings)
                line{
                    key("上一项",false,152){g.selectGym(g.gymIndex-1)}
                    Box(Modifier.width(266.dp),contentAlignment=Alignment.Center){label(skill.title,28,cloud,FontWeight.Black)}
                    key("下一项",false,152){g.selectGym(g.gymIndex+1)}
                }
                label(m.palmHint(skill.example),23,gold)
                label(m.palmHint(skill.call),21,sub)
                line{
                    key("玩法图解",false,182,icon=2){g.showGuide(g.suggestGuide())}
                    if(skill.optional)key("基础拳法",false,177){g.selectGym(0)}
                    else key("进阶选练",false,177){g.selectGym(GymSkill.ESCAPE.ordinal)}
                    if(skill!=GymSkill.READ)key(GymSkill.READ.title,false,164){g.selectGym(GymSkill.READ.ordinal)}
                    else key("闪避图解",false,164){g.showGuide(GuideTopic.DODGE)}
                    key("开始练习",true,186){g.practiceSkill(g.gymIndex)}
                }
                if(!skill.optional)focus()
                else label("四项选练都能单独重练，不影响闯关。",20,aqua)
                line{home();key("试拳校准",false,174){g.tryPunches()};key("新手教学",false,168){g.choose(Mode.LESSON,0)};key("自由陪练",false,168){openRoster(Mode.TRAIN)}}
            }
            Page.ALBUM->{
                hudRow{
                    badge(5,44)
                    Column(horizontalAlignment=Alignment.CenterHorizontally){
                        label("奶蛙图鉴   ${number(g.album)} / 12",22,gold,FontWeight.Black)
                        label(styleTip(g.album,readRings=b.readRings),18,aqua,FontWeight.Bold)
                    }
                }
            }
            Page.RECORDS->levelRecords()
            Page.STATS->{
                if(g.showHonours){honoursPanel();return}
                val stars=b.stars
                val rounds=Campaign.mainIds.size
                val cleared=Campaign.mainIds.count{b.medals[it] and 1!=0}
                val complete=Campaign.mainIds.count{b.medals[it]==7}
                line{headline(2,300,92);title("个人战绩","本机共享档案",6)}
                if(b.played>0){
                    val rate=(100L*b.won+b.played/2)/b.played
                    label("${b.played} 场    ${b.won} 胜    胜率 $rate%       连战最佳 ${b.record} 连胜",24,aqua,FontWeight.Bold)
                    label("单场最高技巧分   ${b.high}       累计命中   ${b.totalHits} 次",22)
                }else{
                    label("还没有对战记录",25,aqua,FontWeight.Bold)
                    label("完成第一场对战，就能看到胜率、技巧分和命中数",21)
                }
                if(b.awoken){
                    val bosses=TrailBoss.entries
                    val soul=g.trail.soul
                    val high=if(soul.highest<0)"未通关" else "最高 ${soul.highest} 级"
                    label("远征  $high     已解锁首领 ${bosses.count(g::canChooseBoss)}/${bosses.size}     蛙魂 ${soul.souls}",
                        21,aqua,FontWeight.Bold)
                }else label("对战结算后更新，教学和训练不计入战绩",19,sub)
                label("关卡挑战     通关 $cleared / $rounds     三星 $complete / $rounds     ★ $stars / $total",22,gold,FontWeight.Bold)
                Box(Modifier.width(664.dp)){meter(stars/total.toFloat(),gold,13)}
                label(when{
                    b.awoken->"已完成真结局。高难度远征可获得更多蛙魂。"
                    g.secretOpen->"已集齐 $total 星，战胜觉醒奶蛙并完成结局可解锁奶镜。"
                    else->"再得 ${total-stars} 星开启觉醒挑战。关卡记录里可查看待完成的目标。"
                },20,cloud)
                line{
                    home()
                    key("关卡记录",false,172){
                        val last=if(b.lastLevel==22 && g.secretOpen)22
                            else Campaign.mainId(b.lastLevel).coerceIn(Campaign.mainIds.first(),b.last)
                        g.openRecords(last)
                    }
                    key("奖杯   ${b.honoursCount} / 7",false,180){g.honours(true)}
                    when{
                        b.awoken->key("混搭连战",true,177){g.streak=0;g.choose(Mode.CHAOS,12)}
                        g.secretOpen->key("觉醒挑战",true,177){g.awaken()}
                        else->key(if(stars==0)"关卡挑战" else "去补星",true,177){g.findStars()}
                    }
                }
            }
            Page.GEAR->soulPanel(g.soulTab,g.soulFromTrail)
            Page.SETTINGS->{
                if(g.trackingPanel){
                    val hands=granted(Motion.HAND)
                    val canAlign=hands && !m.controllers
                    title("手腕与身体追踪",m.inputSource(),7)
                    label(m.bodyStatus,22,if(m.legsValid)aqua else gold,FontWeight.Bold)
                    label(when{
                        m.legsValid->"侧闪时移动重心，下蹲时双脚着地、屈膝下沉"
                        m.bodyValid->"腿部数据不全。检查两只腿追，再点「配件校准」"
                        else->"系统配对两只腿追，可加腰追。开启身体追踪后点「配件校准」"
                    },20,sub)
                    if(hands || m.controllers)line{label(m.wristLabel(true),21,aqua);label(m.wristLabel(false),21,aqua)}
                    if(canAlign){
                        label("腕部增强由系统管理。这里仅显示手腕关节和拳套位置。",19,sub)
                        label(when{
                            m.aligningWrists || m.wristProgress>=1f->m.wristHint
                            !m.trackedHands->m.trackingGuide
                            else->"拳套偏移时点「对齐左右拳套」，双拳分开保持 1 秒"
                        },21,gold,FontWeight.Bold)
                        if(m.aligningWrists || m.wristProgress>=1f)meter(m.wristProgress,aqua,16)
                    }else{
                        label(when{
                            !hands->"双手柄可直接用。裸手或混用请点「重试手部权限」"
                            !m.trackedHands->m.trackingGuide
                            else->"手柄直接定位。要对齐裸手拳套，请放下手柄，露出双腕"
                        },21,gold)
                    }
                    line{
                        key("返回设置",false,175){g.showTracking(false)}
                        if(m.aligningWrists)key("取消对齐",false,197){m.cancelWristFit()}
                        else if(!hands)key("重试手部权限",true,213){g.permission()}
                        else if(canAlign)key("对齐左右拳套",true,213){m.beginWristFit()}
                        key("配件校准",false,208,!m.aligningWrists){m.requestBodyCalibration()}
                    }
                    return
                }
                if(g.scenePicker){
                    title("场馆选择",when{
                        !g.vr->"MR · 现实房间"
                        !g.scanned->"VR · 待确认空间"
                        else->"VR · "+ArenaChoice.labels[g.arenaStyle]
                    },8)
                    line{
                        key("MR   ·   房间围栏",!g.vr,281){g.chooseArena(false)}
                        key("VR   ·   随关卡变化",g.vr && g.arenaStyle==0,296){g.chooseArena(true,0)}
                    }
                    label("也可以固定使用下方任一 VR 场馆",20,aqua)
                    line{for(i in 1..ArenaChoice.labels.lastIndex)venue(i)}
                    label(when{
                        !g.vr->"MR 在现实房间摆放围绳。请留在系统边界内。"
                        !g.scanned->"扫描房间时，看向围绳捏住拖动，或拖小地图。"
                        else->"已沿用当前擂台。换场地时可回大厅重新扫描。"
                    },20,sub)
                    line{
                        home()
                        if(g.vr && !g.scanned)key("扫描房间",true,180){g.calibrate()}
                    }
                    return
                }
                line{
                    headline(3,252,82)
                    title("设置","奶拳  v"+g.version,7)
                    key(GymSkill.READ.title+" "+onoff(b.readRings),b.readRings,192){b.readRings=!b.readRings;b.save()}
                }
                val hands=granted(Motion.HAND)
                val eyes=granted(Motion.EYE)
                val face=g.facePermission
                label(m.inputStatus(),20,if(m.trackedHands)aqua else gold)
                label(when{
                    g.permissionHint.isNotEmpty()->g.permissionHint
                    !m.trackedHands->m.trackingGuide
                    m.controllers->m.controllerGuide()
                    m.glovesCalibrated->"拳套已对齐。换人后请重测「身高与臂展」"
                    else->"拳套偏移可在「手腕与身体追踪」里对齐"
                },19,sub)
                if(m.controllers){
                    val back=when{
                        m.leftController && m.rightController->"左 Y 或右 B"
                        m.leftController->"左 Y"
                        else->"右 B"
                    }
                    label("射线对准按钮，按扳机选择 · ${back} 返回，比赛中暂停或继续",18,sub)
                }
                line{
                    key("音乐 "+onoff(b.music),b.music,130){b.music=!b.music;b.save()}
                    key("音效 "+onoff(b.sounds),b.sounds,130){b.sounds=!b.sounds;b.save()}
                    key("语音 "+onoff(b.voice),b.voice,130){b.voice=!b.voice;b.save()}
                    key("手柄振动 "+onoff(b.haptics),b.haptics,156){b.haptics=!b.haptics;b.save()}
                    key("VR 演出 "+onoff(b.immersive),b.immersive,156){b.immersive=!b.immersive;b.save()}
                }
                line{
                    key("试拳校准",false,161){g.tryPunches()}
                    key("身高与臂展",false,172){g.measureReach()}
                    key("手腕与身体追踪",false,218){g.showTracking(true)}
                    key("扫描房间",true,161){g.calibrate()}
                }
                line{
                    home()
                    key(if(hands)"手部已授权" else "重试手部权限",false,176,!hands){g.permission()}
                    key(if(eyes)"眼动已授权" else "重试眼动权限",false,176,!eyes){g.requestEye()}
                    key(if(face)"面捕已授权" else "重试面捕权限",false,176,!face){g.requestFace()}
                }
                if(!face){
                    val missing=when{
                        granted(android.Manifest.permission.RECORD_AUDIO)->"面部追踪"
                        granted("com.picovr.permission.FACE_TRACKING")->"麦克风"
                        else->"面部追踪和麦克风"
                    }
                    label("奶镜面捕还需${missing}权限。授权不会自动录音。",19,sub)
                }else label(if(!eyes)"未开启眼动时，用头向瞄准。眼动和面捕均可选。"
                    else "奶镜收到表情后自动同步。授权不会自动录音。",19,sub)
            }
            Page.WAKE->when{
                g.secretAccepted -> {
                    title("挑战已接受",if(arms && g.age<15f)"${ceil(15f-g.age).toInt()} 秒后开战" else "双拳就位后开战")
                    label(when{
                        !arms->m.inputSource()
                        m.controllers->"松开扳机和${m.palmButtons()}，双拳收回胸前"
                        else->"握紧双拳，收回胸前"
                    },22,aqua)
                }
                g.age>=8f -> {
                    title("觉醒奶蛙","轻触肚皮金环，接受挑战")
                    label(when{
                        !arms->m.inputSource()
                        !m.trackedHands->m.trackingGuide
                        m.leftController && m.rightController->"按住一侧扳机，移动手柄，让虚拟指尖碰到金环"
                        m.controllers->"裸手伸出食指，或按住扳机把虚拟指尖移到金环"
                        else->"伸出一根食指，轻轻碰一下金环"
                    },22,aqua)
                }
                g.age>=5.6f -> title("觉醒奶蛙","等肚皮上的金环亮起")
                else -> title("最后一位对手","★  $total / $total")
            }
            Page.ENDING->{
                val tracking=when{
                    !m.trackedHands->m.trackingGuide
                    else->null
                }
                when(g.stage){
                    0->{
                        title("它一直在这里",if(g.age>=3f)"指尖相碰" else "")
                        if(tracking!=null || g.age>=1.3f)label(tracking ?: when{
                            g.age<3f->"看看你的双手"
                            m.leftController && m.rightController->"按住一侧扳机，移动手柄，用虚拟指尖轻碰金环里的指尖"
                            m.controllers->"伸食指或按住扳机，让两根指尖在金环里轻碰"
                            else->"伸出食指，在金环里轻碰奶蛙的指尖"
                        },22,gold)
                    }
                    1->{
                        title("你就是奶蛙",if(tracking!=null)"计时暂停" else "再过 ${ceil(15f-g.age).toInt()} 秒出现拳印")
                        label(tracking ?: when{
                            g.age<5f->"收回手，试着歪歪头"
                            g.age<10f->"双手捧腹，和它一起笑"
                            m.controllers->"按住${m.palmButtons()}，双手张掌举高"
                            else->"张开双手，高高举起"
                        },22,gold)
                    }
                    2->{
                        title("碰拳谢幕","用同一只拳头轻贴金印 0.3 秒")
                        label(tracking ?: when{
                            g.linger>0f->"贴住，别换手"
                            m.leftController && m.rightController->"松开左手柄 X 和右手柄 A，任选一边碰拳"
                            m.leftController->"松开左手柄 X，或用右手握拳"
                            m.rightController->"松开右手柄 A，或用左手握拳"
                            !m.canMeasureFist->"让头显看见握拳的手指"
                            else->"握拳贴上去，移开后重新计时"
                        },22,gold)
                        meter(g.linger/.3f,gold)
                    }
                    else->title("谢幕")
                }
            }
            Page.MIRROR->mirrorCenter()
            Page.TRAIL->trailPanel()
        }
    }
}
@NonSkippableComposable
@Composable private fun BattleSide(g:Club,f:Fight,player:Boolean,body:Modifier){
    val m=g.motion
    val intro=f.phase==Phase.INTRO
    val surge=f.surge
    if(!player && surge?.kind==TrailBoss.ORBIT && !surge.retreating && surge.releaseAge<0f){
        OrbitChant(f,surge,body)
        return
    }
    val message=when{
        surge!=null && player && f.paused && surge.kind==TrailBoss.RIFT -> "回正身体，等待头显定位"
        surge!=null && player && f.paused -> m.trackingGuide
        surge!=null && player -> surge.surgeHint()
        surge!=null -> ""
        intro && player && !m.both -> m.trackingGuide
        intro && player && f.level==0 -> "双拳收至胸前，准备试拳"
        intro && player && f.training -> "自由陪练 · 不限时"
        intro && player && f.bossLogic!=null -> f.bossLogic.kind.surgeWarning
        intro && player && f.readRings -> "红圈直接打 · 黄圈闪避"
        intro && player -> "收拳准备 · 看盾防守"
        intro && f.bossLogic!=null -> if(f.training)f.bossLogic.kind.sparringTip else f.bossLogic.kind.tip
        intro && f.level>0 && !f.training -> FrogStyle.card(f.foe,f.level==22,f.readRings).tactic
        intro -> "瞄准${f.bout.base.label}出拳"
        player && f.phase==Phase.FIGHT && !f.paused && f.follow==Follow.NONE &&
            f.stun<=0f && f.stiff<=0f && f.breach<=0f && f.readRing==null &&
            maxOf(m.leftCharge,m.rightCharge)>=.1f -> {
                val fraction=maxOf(m.leftCharge,m.rightCharge)
                val side=if(m.leftCharge>m.rightCharge)"左拳" else "右拳"
                if(fraction>=.999f)"${side}已蓄满" else "${side}蓄力 ${(fraction*100).toInt()}%"
            }
        else -> ""
    }
    // Reserve room below the health bar so a transient tip never moves it.
    Column(body.height(270.dp),horizontalAlignment=Alignment.CenterHorizontally){
        BattleVitals(g,f,player,Modifier.width(320.dp))
        if(message.isNotEmpty()){
            Spacer(Modifier.height(5.dp))
            Box(Modifier.width(320.dp).height(60.dp).background(ink.copy(alpha=.92f),RoundedCornerShape(12.dp))
                .padding(horizontal=8.dp),contentAlignment=Alignment.Center){
                val missed=surge!=null && !f.paused && !surge.lastSuccess && surge.answerAge<.32f
                label(message,if(message.length>14)19 else 21,when{missed->red;player->aqua;else->gold},FontWeight.Bold)
            }
        }
    }
}

@Composable fun Panel(g:Club,id:String,epoch:Int,update:()->Unit){
    val converter=LocalPhysicalLengthConverter.current
    val density=LocalDensity.current
    val side=id=="left"||id=="right"
    val foot=id=="foot"
    val pair=g.page==Page.HOME||g.page==Page.ALBUM||g.page==Page.MIRROR || side&&g.fadingMenu
    val fighting=g.page==Page.PLAY
    val finale=g.page==Page.WAKE||g.page==Page.ENDING
    val failed=g.error.isNotBlank()
    val width=when{side->342;foot->558;pair||failed->536;fighting->720;else->884}
    val ui=remember(g,id,epoch){ControlsUi(g,update,id)}
    val hidden=(side&&!pair)||(foot&&!fighting&&!finale)||((foot||side)&&(g.loading||g.error.isNotEmpty()))
    val lobby=(g.page==Page.HOME || side&&g.fadingMenu)&&g.error.isEmpty()&&!g.loading
    val floating=!side&&(fighting||finale||pair&& !lobby)&&!g.loading
    val opacity=if(side&&g.fadingMenu)(1f-g.age/1.15f).coerceIn(0f,1f)else 1f
    val body=Modifier.width(width.dp).alpha(opacity).onGloballyPositioned{g.arena.keys.measure(id,it.panelRect())}.onSizeChanged{size->
        with(density){g.arena.widths[id]=converter.dpToLength(size.width.toDp(),LengthUnit.Meters)}
    }
    if(side && fighting && !failed && !g.loading){
        val fight=g.fight
        if(fight!=null && fight.phase.hasSideVitals){
            BattleSide(g,fight,id=="left",body)
        }else Spacer(body.height(2.dp))
        return
    }
    if(id=="center" && fighting && !failed && !g.loading && g.fight?.phase==Phase.INTRO){
        Spacer(body.height(2.dp))
        return
    }
    if(id=="center" && fighting && !failed && !g.loading){
        val f=g.fight
        val surge=f?.surge
        if(f!=null && surge!=null && (f.paused || f.resuming || surge.activePrompt==null)){
            SurgeRibbon(surge,f.paused,f.resumeLeft,body)
            return
        }
    }
    if(id=="left" && g.showTrailGear){
        ui.trailGearSide(body)
        return
    }
    if(id=="right" && g.page==Page.TRAIL && !failed && !g.loading){
        MerchandiseTag(g.arena.trailScene.tag,body)
        return
    }
    if(hidden){Spacer(body.height(2.dp));return}
    if(failed){
        Column(body.background(ink).padding(24.dp),horizontalAlignment=Alignment.CenterHorizontally,
            verticalArrangement=Arrangement.spacedBy(18.dp)){
            label(g.error,24,cloud,FontWeight.Bold)
            line{
                recoveryAction("重新载入",gold){g.retryStage()}
                recoveryAction("退出",sub){g.closeStage()}
            }
        }
        return
    }
    if(g.loading){
        Column(body.background(ink,RoundedCornerShape(26.dp)).padding(28.dp),
            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)){
            label("奶拳",36,gold,FontWeight.Black)
            label(g.loadingHint,23,cloud)
        }
        return
    }
    if(id=="center" && g.page==Page.TRAIL && g.guide==null){
        val pane=g.trailWindows.current(g.revision,g.trail.soul.highest).pane
        if(g.trail.counterVisible(pane,g.masterAngry)){
            // No full sheet or invisible card grid behind the physical goods.
            Box(body.background(ink.copy(alpha=.96f),RoundedCornerShape(16.dp))
                .padding(horizontal=14.dp,vertical=8.dp),contentAlignment=Alignment.Center){
                ui.trailPanel()
            }
            return
        }
    }
    Box(body,contentAlignment=Alignment.Center){
        val f=g.fight
        val cast=if(fighting)f?.surge else null
        when{
            lobby&&side->cell(R.drawable.ink_wings,if(id=="left")0 else 1,2,1,Modifier.matchParentSize(),0f)
            lobby->Unit
            foot&&g.page!=Page.ENDING->Unit
            floating->{
                val skin=when{
                    cast!=null->if(cast.kind==TrailBoss.ECHO)1 else 0
                    finale||fighting&&f?.domain==true||g.page==Page.MIRROR->2
                    fighting&&(f?.phase==Phase.FINISH||f?.phase==Phase.BARRAGE||f?.follow?.let{it!=Follow.NONE}==true)->1
                    else->0
                }
                ribbon(skin,Modifier.matchParentSize())
            }
            else->artwork(R.drawable.ink_sheet,Modifier.matchParentSize())
        }
        val insetX=when{side->16;foot->8;floating->if(pair)38 else 64;lobby->0;else->46}
        val insetY=when{lobby&&!side->0;foot->14;fighting&&f?.usesCoachPanel==true->18;floating->23;else->25}
        val gap=when{side||fighting->5;g.page==Page.SELECT || g.page==Page.RECORDS || g.page==Page.RESULT->7;lobby->0;else->12}
        Column(Modifier.fillMaxWidth().padding(horizontal=insetX.dp,vertical=insetY.dp),
            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(gap.dp)){
            when(id){
                "left","right"->ui.sides(id=="left")
                "foot"->ui.foot()
                else->if(cast!=null && f!=null)surgeBattleCue(cast,f.perfectWindow) else ui.centerPanel()
            }
        }
    }
}
