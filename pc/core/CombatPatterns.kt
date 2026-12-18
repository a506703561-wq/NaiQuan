package dev.naiquan

import kotlin.random.Random

internal object ComboTiming {
    const val ARC=2f
}

/** A single contact can be the prefix of more than one move. Keep those
 * possibilities until the hands disambiguate them, independently of UI focus. */
internal class Chain {
    private enum class Move(val title:String,val target:Part,vararg val steps:Punch) {
        SPRING("肚皮弹簧",Part.BELLY,Punch.CROSS,Punch.UPPER),
        PRESS("奶蛙回旋",Part.HEAD,Punch.UPPER,Punch.HOOK),
        SHAKE("摇头晃脑",Part.HEAD,Punch.HOOK,Punch.HOOK,Punch.HOOK)
    }

    private enum class Result { OPEN, FINISHED, SECOND_MISS }

    /** Fixed storage for each legal prefix. A late power classification can
     * resolve an existing prefix, but never resurrect it after a real reset. */
    private class Path(val move:Move) {
        var step=0
        var opener:Part?=null
        var missed=false
        var retry=false
        var alternate=false
        val next get()=move.steps[step]
        val last get()=step==move.steps.lastIndex
        val window get()=ComboTiming.ARC
        fun live(age:Float)=step>0 && age<=window+.00001f
        fun clear(){ step=0;opener=null;missed=false;retry=false;alternate=false }
        fun hand(previous:Boolean):Boolean?=when {
            step>0 && move==Move.SHAKE -> !previous
            else -> null
        }
        fun enhanced(part:Part?)=last && part!=null &&
            (if(move==Move.SPRING)opener else part)==move.target

        private fun accepts(s:Strike,previous:Boolean,soft:Boolean):Boolean {
            val required=hand(previous)
            if(required!=null && required!=s.left)return false
            if(next==Punch.CROSS && (s.motionType.isStraight || s.motionType==Punch.HOOK))return true
            if(s.motionType==next)return true
            // Only one measured, borderline arc may stand in for an exact
            // direction. An arbitrary straight or a wrong hand cannot do so.
            return soft && !alternate && s.follows(next)
        }

        fun advance(s:Strike,age:Float,previous:Boolean,soft:Boolean):Result {
            if(!live(age))clear()
            if(!accepts(s,previous,soft)){
                clear()
                if(!accepts(s,previous,soft))return Result.OPEN
            }
            if(s.part==null && missed)return Result.SECOND_MISS
            if(step==0)opener=s.part
            if(s.alternate==next && s.motionType!=next)alternate=true
            if(s.part==null)missed=true
            if(last){
                if(s.part!=null)return Result.FINISHED
                retry=true
            }else step++
            return Result.OPEN
        }
    }

    private val spring=Path(Move.SPRING)
    private val press=Path(Move.PRESS)
    private val shake=Path(Move.SHAKE)
    private val paths=arrayOf(shake,press,spring)
    private var age=0f
    private var previousLeft=false
    internal var lastMotion:Punch?=null
        private set
    private var previousArc:Punch?=null
    var bonus=false;private set

    private fun preferred(focus:Int=-1):Path? {
        // A selected drill keeps its own first beat after an off-route punch.
        // Keep all paths alive for scoring, but never borrow their arrows.
        if(focus in Move.entries.indices)return paths.firstOrNull{it.move.ordinal==focus && it.live(age)}
        var best:Path?=null
        for(path in paths){
            if(!path.live(age))continue
            if(path.retry)return path
            if(best==null || best.alternate && !path.alternate)best=path
        }
        return best
    }
    val running get()=preferred()!=null
    val next get()=preferred()?.next
    val left get()=preferred()?.hand(previousLeft)
    /** Report this lesson's prefix even when another move shares the opener. */
    internal fun progress(focus:Int):Int {
        val path=paths.firstOrNull{it.move.ordinal==focus} ?: return 0
        return if(path.live(age))path.step else 0
    }
    internal fun remaining(focus:Int):Float {
        val path=paths.firstOrNull{it.move.ordinal==focus} ?: return 0f
        return if(path.live(age))(1f-age/path.window).coerceIn(0f,1f) else 0f
    }
    internal val lastLeft get()=previousLeft
    internal fun track(focus:Int)=when{
        focus in Move.entries.indices -> focus
        else -> preferred()?.move?.ordinal ?: -1
    }
    fun tick(seconds:Float) {
        if(!seconds.isFinite() || seconds<=0f)return
        age+=seconds
        for(path in paths)if(path.step>0 && age>path.window+.06001f)path.clear()
    }
    fun reset(){
        for(path in paths)path.clear()
        age=0f
        lastMotion=null
        previousArc=null
        bonus=false
    }
    fun bonusAt(part:Part?)=preferred()?.enhanced(part)==true
    fun bonusAim(focus:Int):Part? {
        val path=preferred(focus) ?: return if(focus==Move.SPRING.ordinal)Part.BELLY else null
        return if(path.move!=Move.SPRING && path.last)path.move.target else null
    }
    fun chosen(focus:Int,move:Punch)=Move.entries.getOrNull(focus)?.steps?.contains(move)==true
    fun suggest(focus:Int):Punch? {
        val path=preferred(focus) ?: return Move.entries.getOrNull(focus)?.steps?.first()
        // An ordinary jab should not bring up a new lesson during every rapid shot.
        if(path===spring && !path.retry && focus<0 && lastMotion?.isStraight==true && age<.36f)return null
        return path.next
    }
    fun suggestLeft(focus:Int):Boolean? {
        val path=preferred(focus) ?: return when(focus){
            Move.SPRING.ordinal,Move.PRESS.ordinal,Move.SHAKE.ordinal->true
            else->null
        }
        // A recommendation only. Same-hand uppercuts and hooks remain valid.
        return when(suggest(focus)){
            Punch.UPPER,Punch.HOOK->!previousLeft
            else->path.hand(previousLeft)
        }
    }
    fun strike(hit:Strike):String? {
        bonus=false
        val delay=hit.contactDelay.coerceIn(0f,.060f)
        val gap=(age-delay).coerceAtLeast(0f)
        // Do not let a repeated diagonal bias turn quick straights into automatic skills.
        val repeated=hit.motionType.isStraight && lastMotion?.isStraight==true && gap<.36f
        val soft=hit.part!=null && hit.alternate!=null && !(repeated && previousArc==hit.alternate)
        var winner:Path?=null
        for(path in paths){
            when(path.advance(hit,gap,previousLeft,soft)){
                Result.SECOND_MISS -> {reset();return null}
                Result.FINISHED -> if(winner==null || winner.alternate && !path.alternate)winner=path
                Result.OPEN -> Unit
            }
        }
        previousLeft=hit.left
        lastMotion=hit.motionType
        previousArc=hit.alternate
        age=delay
        val done=winner ?: return null
        bonus=done.enhanced(hit.part)
        // The uppercut closing a spring is also the opener for a following
        // hook. Each new skill still requires a distinct finishing contact.
        for(path in paths)if(!(done===spring && path===press))path.clear()
        return done.move.title
    }
}

internal data class Threat(
    val label:String, val guard:Guard, val dodge:Dodge, val cost:Int, val open:Part,
    val rope:Boolean=false, val rage:Boolean=false, val ultimate:Boolean=false,
    val windmillBeat:Int = -1,
    // Zero for scripted attacks and reprisals. ChaosRound may change the
    // displayed label, but the borrowed school's rotation still advances.
    val school:Int=0,
    // A volley is one move with three separately announced contacts.
    val violetBeat:Int=0, val violetFirst:Guard=Guard.NONE
) {
    val special get() = cost>=20
    val hug get() = guard==Guard.BOTH
    // Form 12 owns the original hug, including both of its stage challenges.
    val randomHug get() = hug && school in 1..11
    val charged get() = cost>=20 && !rope
}

/** The awakened fighter's own combination. Directions are in the player's view. */
internal val windmillCombo = listOf(
    Threat("摇摆乱拳 · 左抡", Guard.LEFT, Dodge.DUCK,  5, Part.RIGHT, windmillBeat=0),
    Threat("摇摆乱拳 · 右抡", Guard.RIGHT,Dodge.DUCK,  5, Part.LEFT,  windmillBeat=1),
    Threat("摇摆乱拳 · 上勾", Guard.LEFT, Dodge.LEAN, 10, Part.CHEST, windmillBeat=2),
    Threat("摇摆乱拳 · 重砸", Guard.FRONT,Dodge.LEAN, 20, Part.BELLY, windmillBeat=3)
)

/** Attack patterns are selected when telegraphed, not in response to a guard already in motion. */
internal class Opponent(val rng:Random, val level:Int,
                        private val allowHugs:Boolean=level>0, hugSeed:Int?=null) {
    // Each school keeps its own ordinary progression. A rope return, a rage
    // attack or an intervening borrowed technique must not advance that pair.
    private class Rotation {
        val positions=IntArray(13)
        var lastSide=Guard.NONE
        var sideRun=0
        var lastFlank:Part?=null
        var flankRun=0
        var sinceHug=0
        fun add(t:Threat) {
            if(t.school!=0 && !t.randomHug)positions[t.school]++
            if(t.hug)sinceHug=0 else if(t.school!=0)sinceHug++
            val side=when(t.guard){Guard.LEFT,Guard.RIGHT->t.guard;else->Guard.NONE}
            sideRun=when(side){Guard.NONE->0;lastSide->sideRun+1;else->1}
            lastSide=side
            if(t.hug && (t.open==Part.LEFT || t.open==Part.RIGHT)){
                flankRun=if(lastFlank==t.open)flankRun+1 else 1
                lastFlank=t.open
            }
        }
        fun copyTo(other:Rotation) {
            positions.copyInto(other.positions)
            other.lastSide=lastSide
            other.sideRun=sideRun
            other.lastFlank=lastFlank
            other.flankRun=flankRun
            other.sinceHug=sinceHug
        }
    }
    private val seen=Rotation()
    private val planned=Rotation()
    private val reads=OpponentReads(rng)
    private val hugRandom=hugSeed?.let{Random(it xor 0x46bfa2d1)} ?: rng
    private var imitationStart=false
    private var landingRetreats=0

    /** A parry can cancel the rest of a queued group. The next group must
     * continue from the last telegraph the player actually saw. */
    fun announced(t:Threat) {
        seen.add(t)
        seen.copyTo(planned)
        landingRetreats=0
    }
    private fun flank():Part {
        val left=if(planned.flankRun>=2)planned.lastFlank!=Part.LEFT else rng.nextBoolean()
        return if(left)Part.LEFT else Part.RIGHT
    }

    private fun direction(learned:Boolean,reverse:Boolean):Guard {
        val lastSide=planned.lastSide
        if(lastSide!=Guard.NONE && (reverse || planned.sideRun>=2))
            return if(lastSide==Guard.LEFT)Guard.RIGHT else Guard.LEFT
        if(learned)return reads.side()
        return if(rng.nextBoolean())Guard.LEFT else Guard.RIGHT
    }

    /** Count complete ordinary moves, not the three contacts in a violet volley.
     * Leave the first opponent's four introductory calls and the first move of
     * each borrowed or learned form intact. A cancelled queue spends no spacing. */
    private fun offerHug(form:Int):Boolean {
        if(!allowHugs || form !in 1..11 || imitationStart || planned.positions[form]==0)return false
        val gap=planned.sinceHug
        if(gap<2 || level==1 && planned.positions[form]<4)return false
        val chance=if(gap>=6).36f else .18f
        return gap>=9 || hugRandom.nextFloat()<chance
    }

    /** Early bouts guarantee a free return. Later opponents can use the rope, with
     * springy or aggressive forms doing so sooner. There is no launch-count limit. */
    fun rebounds(form:Int,tier:Int,chain:Int):Boolean {
        if(level<=4 || tier<=0 || chain<=0)return false
        val bias=when(form){
            2,3 -> .079f
            6,7,11 -> .055f
            4,10 -> .026f
            8,9,12 -> -.046f
            else -> 0f
        }
        val step=when(form){6,7,11->.17f;5,8,9,12->.103f;else->.14f}
        // A long run still raises the odds, without making every opponent
        // converge on a near-certain reprisal after just a few launches.
        val ceiling=.48f+.08f*tier.coerceAtMost(4)+bias
        return rng.nextFloat()<(.095f*tier+bias+step*(chain-1)).coerceIn(.025f,ceiling)
    }

    /** A repeated launch that didn't produce a counter can lead to a guard or a
     * retreat. The defender never moves the player's viewpoint or breaks a QTE. */
    fun landing(form:Int,chain:Int):Response {
        if(chain<=2)landingRetreats=0
        val evade=when(form){2,4,5,9,10->.70f;3,8,12->.19f;else->.37f}
        val odds=(evade-.06f*(chain-2).coerceIn(0,4)).coerceAtLeast(.08f)
        // After two retreats in the same rally, plant and guard one target.
        // Other targets stay in reach without spending another dash.
        if(landingRetreats<2 && rng.nextFloat()<odds){
            landingRetreats++
            return Response.WEAVE
        }
        landingRetreats=0
        return Response.HOLD
    }

    private fun rebound(form:Int,dir:Guard,other:Part)=when(form){
        2 -> Threat("弹跳反扑",dir,Dodge.LEAN,20,Part.CHEST,rope=true)
        3 -> Threat("弹簧反扑",dir,Dodge.LEAN,20,Part.HEAD,rope=true)
        4 -> Threat("飞扑回击",dir,Dodge.LEAN,20,Part.BELLY,rope=true)
        5 -> Threat("假晃反扑",dir,Dodge.DUCK,20,other,rope=true)
        6 -> Threat("赫 · 反弹推掌",dir,Dodge.LEAN,20,other,rope=true)
        7 -> Threat("围绳反扑",dir,Dodge.LEAN,20,Part.CHEST,rope=true)
        8 -> Threat("回旋翼扫",dir,Dodge.DUCK,20,Part.BELLY,rope=true)
        9 -> Threat("借力拍击",dir,Dodge.DUCK,20,Part.HEAD,rope=true)
        10 -> Threat("苍 · 牵引反扑",dir,Dodge.LEAN,20,Part.CHEST,rope=true)
        11 -> Threat("茈 · 反弹冲击",dir,Dodge.NONE,20,Part.HEAD,rope=true)
        12 -> Threat("借力合抱",Guard.BOTH,Dodge.DUCK,20,if(level==17)flank() else Part.BELLY,rope=true)
        else -> Threat("围绳反扑",dir,Dodge.LEAN,20,other,rope=true)
    }

    private fun enraged(form:Int,dir:Guard,other:Part)=when(form){
        2 -> Threat("暴怒冲撞",dir,Dodge.LEAN,30,Part.CHEST,rage=true)
        3 -> Threat("暴怒弹射",dir,Dodge.LEAN,30,Part.HEAD,rage=true)
        4 -> Threat("暴怒飞扑",dir,Dodge.LEAN,30,Part.BELLY,rage=true)
        5 -> Threat("暴怒佯攻",dir,Dodge.DUCK,30,other,rage=true)
        6 -> Threat("赫 · 暴怒推掌",dir,Dodge.LEAN,30,other,rage=true)
        7 -> Threat("暴怒反扑",Guard.FRONT,Dodge.NONE,30,Part.CHEST,rage=true)
        8 -> Threat("暴怒翼扫",dir,Dodge.DUCK,30,Part.BELLY,rage=true)
        9 -> Threat("暴怒拍击",dir,Dodge.DUCK,30,Part.CHEST,rage=true)
        10 -> Threat("苍 · 暴怒牵引",Guard.FRONT,Dodge.LEAN,30,Part.CHEST,rage=true)
        11 -> Threat("茈 · 暴怒双星",dir,Dodge.NONE,30,Part.BELLY,rage=true)
        12 -> Threat("暴怒合抱",Guard.BOTH,Dodge.DUCK,30,if(level==17)flank() else Part.BELLY,rage=true)
        else -> Threat("暴怒反扑",Guard.FRONT,Dodge.NONE,30,Part.HEAD,rage=true)
    }

    fun attack(form:Int, domain:Boolean=false, rope:Boolean=false, rage:Boolean=false):Threat{
        val ordinary=!domain && !rope && !rage
        val school=if(!ordinary)0 else if(form in 1..12)form else 1
        // A two-sided attack is a separate cue. Never convert a violet beat,
        // a scripted attack or a reprisal into a hug, nor skip the next variant.
        if(ordinary && offerHug(form)){
            val hug=Threat("双侧合抱",Guard.BOTH,Dodge.DUCK,20,Part.BELLY,school=school)
            planned.add(hug)
            return hug
        }
        if(ordinary)imitationStart=false
        val i=planned.positions[school]
        val dir=direction(ordinary && level==22 && form!=1,
            reverse=ordinary && form==4 && i%2==1)
        val other=if(dir==Guard.LEFT) Part.RIGHT else Part.LEFT
        val first=!ordinary || reads.firstVariant(form,i)
        val move=when {
            rope -> rebound(form,dir,other)
            rage -> enraged(form,dir,other)
            level==21 && domain && form==11 -> Threat("茈 · 双星碰撞",dir,Dodge.NONE,40,Part.BELLY)
            else -> when(form){
                2 -> Threat("弹跳冲撞",dir,Dodge.LEAN,10,Part.CHEST)
                3 -> if(first || level<=4) Threat("弹簧突袭",dir,Dodge.LEAN,20,Part.HEAD)
                     else Threat("侧卷弹射",dir,Dodge.LEAN,10,other)
                4 -> if(first) Threat("贴地飞扑",dir,Dodge.LEAN,10,Part.BELLY)
                     else Threat("折返飞扑",dir,Dodge.LEAN,10,other)
                5 -> Threat("比心佯攻",dir,Dodge.DUCK,10,other)
                6 -> Threat("赫 · 斥力推掌",dir,Dodge.LEAN,20,other)
                7 -> if(first) Threat("日蚀冲击",Guard.FRONT,Dodge.NONE,20,Part.CHEST)
                     else Threat("金光摆拳",dir,Dodge.DUCK,10,Part.HEAD)
                8 -> if(first) Threat("羽翼横扫",dir,Dodge.DUCK,10,Part.BELLY)
                     else Threat("光环俯冲",Guard.FRONT,Dodge.LEAN,20,Part.CHEST)
                9 -> Threat("温柔拍击",dir,Dodge.DUCK,10,Part.CHEST)
                10 -> Threat("苍 · 引力突袭",dir,Dodge.LEAN,20,other)
                11 -> Threat("茈 · 紫色冲击",dir,Dodge.NONE,40,Part.BELLY)
                12 -> Threat("爱的抱抱",Guard.BOTH,Dodge.DUCK,20,if(level==17)flank() else Part.BELLY)
                else -> when(i%3) {
                    0 -> Threat("试探刺拳",Guard.LEFT,Dodge.LEAN,5,Part.HEAD)
                    1 -> Threat("右摆拳",Guard.RIGHT,Dodge.DUCK,10,Part.CHEST)
                    else -> Threat("后手直拳",dir,Dodge.LEAN,10,other)
                }
            }
        }
        // Track the announced guard, not a randomly chosen side discarded
        // by a frontal, hug or fixed-hand technique.
        val queued=when{
            form==11 -> move.copy(school=school,violetBeat=1,violetFirst=dir)
            ordinary -> move.copy(school=school)
            else -> move
        }
        planned.add(queued)
        return queued
    }

    fun ultimate():Threat{
        val side=direction(false,false)
        return Threat("无量蛙处 · 终极",side,Dodge.NONE,40,Part.HEAD,
            ultimate=true,violetBeat=1,violetFirst=side)
    }

    /** A repeat can be held. Both hands are called at least once, and only
     * the opening beat advances the school's rotation. */
    fun nextViolet(t:Threat):Threat{
        require(t.violetBeat in 1..2)
        val switch=t.violetBeat==2 && t.violetFirst==t.guard || rng.nextBoolean()
        val side=if(!switch)t.guard else if(t.guard==Guard.LEFT)Guard.RIGHT else Guard.LEFT
        return t.copy(guard=side,violetBeat=t.violetBeat+1,school=0)
    }

    // Histogram: 0..7 punch types, 8..10 left/right/both guard, 11..12 duck/lean, 13 early guard.
    fun learn(h:IntArray):Int=reads.choose(h).also{imitationStart=true}
}
