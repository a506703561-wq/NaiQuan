package dev.naiquan

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.round
import kotlin.random.Random

/** A pre-KO break opportunity. Owns its real-time clock and target, but never
 * touches the round clock, damage, score or stats. Fight commits each hit once. */
internal class FollowUp {
    companion object {
        const val RUSH_PREPARE=1.5f
        private const val PREPARE=.35f
        private const val FLIGHT=.55f
        const val RUSH_TARGETS=2
        const val RUSH_SECONDS=4
        const val RUSH_GOAL=6
        const val RUSH_BEAT=RUSH_SECONDS*1f/RUSH_TARGETS
        private const val NEXT_CUE_MIN=2f
        private const val NEXT_ARC_MIN=2.3f
        private const val TRACK_SECONDS=3

        // The first two slots are also used on the ground. Revisit the
        // torso on the fifth beat so a boss keeps all five scoring windows.
        private val body=listOf(Part.BELLY,Part.CHEST,Part.LEFT,Part.RIGHT)
        private val unarmored=body+Part.BELLY
        fun rushOrder(protected:Part?=null):List<Part>{
            if(protected==null || protected==Part.HEAD)return unarmored
            val available=body.filterNot{it==protected}
            return List(unarmored.size){available[it%available.size]}
        }
    }
    var mode=Follow.NONE; private set
    var hits=0; private set
    var goal=0; private set
    var elapsed=0f; private set
    // The detector locks the cue displayed at the start of this input frame.
    // The next rendered cue can already be on another part when we score it.
    private var atSample=0f
    private var clock=0.0
    private var sequenceEnd=TRACK_SECONDS.toFloat()
    var won=false; private set
    var mask=0; private set
    private var route=emptyList<Part>()
    private var order=emptyList<Punch>()
    private var leftFirst=true
    private var firstRushRing=Part.BELLY
    private var rushPlate:Part?=null
    // A preview is visual only. The motion detector still sees index -1 until
    // the first scoring frame, even if the glove is already over this part.
    val previewPart:Part? get()=if(mode==Follow.RUSH && elapsed<0f)firstRushRing else null
    val previewProgress:Float get()=if(mode==Follow.RUSH)
        (1f+elapsed/RUSH_PREPARE).coerceIn(0f,1f) else 0f
    val duration get()=when(mode){
        Follow.NONE -> 0f
        Follow.RUSH -> RUSH_SECONDS.toFloat()
        Follow.SEQUENCE -> sequenceEnd
        else -> TRACK_SECONDS.toFloat()
    }
    /** Read after tick(). Only an already locked glove can resolve past the
     * bell. A sequence cue has no pending-target grace period. */
    val settling get()=mode!=Follow.NONE && atSample>=0f && elapsed<=duration+FLIGHT &&
        (mode!=Follow.SEQUENCE || atSample<duration)
    val ready get()=mode!=Follow.NONE && elapsed>=0f && elapsed<duration
    val left get()=if(mode==Follow.NONE)0f else (duration-elapsed.coerceAtLeast(0f)).coerceAtLeast(0f)
    val punch get()=when(mode) {
        Follow.SEQUENCE -> order.getOrNull(hits)
        Follow.TARGET -> Punch.CHARGE
        Follow.RUSH -> Punch.RAPID
        else -> null
    }
    val hand:Boolean? get()=if(mode==Follow.SEQUENCE)leftFirst==(hits%2==0) else null
    val index get()=if(mode==Follow.RUSH && ready)(elapsed/RUSH_BEAT).toInt() else -1
    // Each segment eases to a stop before the next. Both endpoints are on the rig.
    private val segment get()=elapsed.toInt().coerceIn(0,TRACK_SECONDS-1)
    val from get()=route.getOrElse(segment){Part.LEFT}
    val to get()=route.getOrElse(segment+1){Part.RIGHT}
    val fraction get()=((1.0-cos(PI*(elapsed-segment).coerceIn(0f,1f)))*.5).toFloat()
    val spot get()=if(fraction<.5f)from else to
    private val sideLabel get()=when(hand){true->"左键";false->"右键";null->""}
    private val nextMove get()=sideLabel+punchLabel(punch,hand)

    /** Called only on an unaccepted strike. The detector reports a red-ring
     * lock only when both aim and contact agree, so a miss alone cannot tell
     * us whether it was the gaze or the glove that missed the mark. */
    fun correction(s:Strike):String {
        if(mode==Follow.NONE || hits>=goal)return ""
        if(elapsed<0f)return if(mode==Follow.RUSH)hint else "先收拳 · 等提示"
        if(!ready)return "时间到 · 等待判定"
        return when(mode){
            Follow.RUSH -> when {
                s.part==null -> "挥空了 · 点击红圈"
                s.ring>=0 && s.ring<index -> "红圈换位 · 看新圈再打"
                else -> "未计数 · 瞄准红圈点击"
            }
            Follow.SEQUENCE -> when {
                s.left!=hand -> "换$sideLabel · "+punchLabel(punch,hand)
                s.part==null -> "挥空了 · $nextMove"
                punch==Punch.CROSS && s.motionType==Punch.UPPER -> "判成上勾 · 点按$sideLabel"
                punch==Punch.CROSS && s.motionType==Punch.HOOK -> "判成勾拳 · 点按$sideLabel"
                else -> "方向不对 · $nextMove"
            }
            Follow.TARGET -> when {
                s.type!=Punch.CHARGE && left>.6f -> "未蓄满 · 长按鼠标 0.3 秒"
                s.type!=Punch.CHARGE -> "这拳没亮金 · 需蓄力拳"
                else -> "打偏了 · 松开时瞄准靶心"
            }
            Follow.NONE -> ""
        }
    }

    val hint:String get(){
        if(elapsed<0f)return when(mode){
            Follow.RUSH -> {
                val ticks=ceil(-elapsed*10f).toInt().coerceAtLeast(1)
                val part=firstRushRing.label
                if(elapsed<-.5f)"看${part}金圈 · ${ticks/10}.${ticks%10} 秒后变红"
                else "准备瞄准$part · 变红后 $RUSH_SECONDS 秒 $goal 拳"
            }
            Follow.SEQUENCE -> "先收拳 · 准备$nextMove"
            Follow.TARGET -> "先收拳 · 靶心亮起再蓄力"
            else -> ""
        }
        if(mode==Follow.NONE)return ""
        if(!ready)return "判定最后一拳"
        val ticks=ceil(left*10f).toInt()
        val remain="  ${ticks/10}.${ticks%10} 秒"
        return when(mode){
            Follow.RUSH -> "瞄准红圈连点  $hits/$goal$remain"
            Follow.SEQUENCE -> "$nextMove  $hits/$goal$remain"
            Follow.TARGET -> if(left>.6f)"长按 0.3 秒 · 亮金打靶$remain" else "用亮金拳打靶$remain"
            else -> ""
        }
    }
    fun begin(kind:Follow,level:Int,training:Boolean,protected:Part?,taught:Set<Punch>,rng:Random,
              firstRing:Part=Part.BELLY){
        mode=kind;elapsed=if(kind==Follow.RUSH)-RUSH_PREPARE else -PREPARE
        rushPlate=protected
        firstRushRing=if(firstRing==Part.HEAD || firstRing==protected)rushOrder(protected).first() else firstRing
        hits=0;won=false;mask=0;sequenceEnd=TRACK_SECONDS.toFloat()
        clock=elapsed.toDouble();atSample=elapsed
        order=emptyList();route=emptyList()
        goal=when(kind){
            Follow.RUSH -> RUSH_GOAL
            Follow.SEQUENCE -> if(training)2 else 3
            Follow.TARGET -> 1
            else -> 0
        }
        if(kind==Follow.SEQUENCE){
            val candidates=listOf(Punch.CROSS,Punch.HOOK,Punch.UPPER)
                .filter{ it in taught || it==Punch.CROSS && Punch.JAB in taught }
                .ifEmpty{listOf(Punch.CROSS)}
            order=candidates.shuffled(rng).let { deck -> List(goal){deck[it%deck.size]} }
            leftFirst=rng.nextBoolean()
        }
        if(kind==Follow.TARGET){
            // Filtering out the belly alone draws a straight line between the
            // flanks, straight through the plate. Route over the chest instead.
            val points=if(protected==Part.BELLY)listOf(Part.LEFT,Part.CHEST,Part.HEAD,Part.RIGHT)
                else listOf(Part.LEFT,Part.BELLY,Part.RIGHT,Part.CHEST,Part.HEAD).filter{it!=protected}
            route=(if(rng.nextBoolean())points else points.reversed()).take(TRACK_SECONDS+1)
        }
    }
    fun stop(success:Boolean=false){ mode=Follow.NONE;won=success }
    fun tick(dt:Float){
        if(mode==Follow.NONE || !dt.isFinite() || dt<=0f)return
        atSample=elapsed
        clock+=dt.toDouble()
        // Keep the lead-in and cue changes on their actual
        // frame even when repeated float deltas sum to e.g. 0.99999997.
        val edge=round(clock)
        elapsed=(if(kotlin.math.abs(edge-clock)<.000001)edge else clock).toFloat()
    }
    fun expired(pending:Boolean)=mode!=Follow.NONE && elapsed>=duration &&
        (!pending || mode==Follow.SEQUENCE || elapsed>=duration+FLIGHT)
    fun accept(s:Strike,rings:List<Part>):Boolean{
        if(!settling || hits>=goal)return false
        val part=s.part ?: return false
        val valid=when(mode) {
            // A previous ring can still score a stroke already in flight.
            // Repeated valid hits on a live ring count independently.
            Follow.RUSH -> part!=Part.HEAD && part!=rushPlate &&
                s.ring in 0 until RUSH_TARGETS && s.ring<=(atSample/RUSH_BEAT).toInt() &&
                elapsed<=(s.ring+1)*RUSH_BEAT+FLIGHT && rings.getOrNull(s.ring)==part
            Follow.SEQUENCE -> s.left==hand && s.matchesArrow(punch)
            // The spot is locked at release, not the spot under the next frame.
            Follow.TARGET -> s.type==Punch.CHARGE && s.targetHit && part in route
            Follow.NONE -> false
        }
        if(valid){
            hits++
            // A newly revealed hand needs its own reaction time. Extend
            // only on a successful step, never for a miss or a repeated cue.
            if(mode==Follow.SEQUENCE && hits<goal){
                val window=if(punch==Punch.HOOK || punch==Punch.UPPER)NEXT_ARC_MIN else NEXT_CUE_MIN
                sequenceEnd=maxOf(sequenceEnd,elapsed+window)
            }
            if(mode==Follow.RUSH)mask=mask or (1 shl s.ring)
        }
        return valid
    }
}

internal fun punchLabel(p:Punch?,left:Boolean?=null):String=when(p) {
    Punch.JAB,Punch.CROSS -> "点按直拳"
    Punch.HOOK -> when(left){true->"按住右拖 →"; false->"按住左拖 ←"; null->"左键右拖或右键左拖"}
    Punch.UPPER -> "按住上拖 ↑"
    Punch.RAPID -> "快速直拳"
    Punch.CHARGE -> "亮金蓄力拳"
    else -> p?.label.orEmpty()
}
