package dev.naiquan

import kotlin.random.Random

/**
 * One instance per fight. A volley commits hand order, timing and colours together.
 * Only a shown move changes the boss state: a parry can discard an entire queue,
 * and a rope return can occupy a beat without inheriting a discarded cue.
 */
internal class TrailBossLogic(val kind: TrailBoss, seed: Int) {
    // Pull/push and cross/slice keep their own visuals. Both preparations
    // can be dodged. A red interrupt ends the volley, so reserve it for the
    // final contact or the later beats would never be shown.
    private enum class Cast(val mesh: Int, val ring: ReadRing) {
        FIRST(0, ReadRing.EVADE), SECOND(1, ReadRing.EVADE), FINISH(2, ReadRing.HIT)
    }
    private data class Beat(
        val attack: Threat, val cast: Cast, val window: Float, val split: Boolean,
        val assist: Boolean
    )

    private val random = Random(seed xor 0x4E51424F)
    private val plan = ArrayList<Beat>(6)
    private var active: Beat? = null
    private var turn = 0
    private var splitSeen = false
    private var anchor: Part? = null
    var cracks = 0
        private set
    private var riposte = 1f

    // Keep just the three most recent confirmed contacts, never raw tracking data.
    private data class Echo(val hand: Guard, val shape: Punch, val windup: Float)
    private val memory = ArrayDeque<Echo>(3)
    private var lastTime: Float? = null
    private var repeated = 0
    val echoRead get() = repeated >= 2
    private var soloBeats = 0
    private var assistHand = if ((seed and 1) == 0) Guard.LEFT else Guard.RIGHT
    val rikaAssist get() = active?.assist == true

    var phase = 1
        private set
    val signal get() = active?.cast?.ring
    val castIndex get() = active?.cast?.mesh
    val seconds get() = active?.window ?: 0f
    val split get() = active?.split == true
    var hint = kind.tip
        private set

    private val Guard.other get() = if (this == Guard.LEFT) Guard.RIGHT else Guard.LEFT

    private fun beat(name: String, hand: Guard, dodge: Dodge, cast: Cast, part: Part,
                     time: Float, cost: Int = 10, divide: Boolean = false, assist: Boolean = false) {
        val school = when (kind) {
            TrailBoss.ORBIT -> 10
            TrailBoss.RIFT -> 6
            TrailBoss.ECHO -> 8
        }
        val attack = Threat(name, hand, dodge, cost, part, school = school)
        plan.add(Beat(attack, cast, time, divide, assist))
    }

    private fun clasp(name: String, divide: Boolean = false) =
        beat(name, Guard.BOTH, Dodge.DUCK, Cast.FIRST, Part.BELLY,
            if (divide) 2.10f else 1.16f, 20, divide)

    /** Phase changes occur between volleys, never in the middle of a shown QTE. */
    fun volley(hpRatio: Float, angry: Boolean): List<Threat> {
        if (hpRatio.isFinite()) {
            val next = when (kind) {
                TrailBoss.ORBIT -> if (hpRatio <= .24f) 3 else if (hpRatio <= .50f) 2 else 1
                TrailBoss.RIFT -> if (hpRatio <= .33f) 3 else if (hpRatio <= .66f) 2 else 1
                TrailBoss.ECHO -> if (hpRatio <= .30f) 3 else if (hpRatio <= .60f) 2 else 1
            }
            phase = maxOf(phase, next)
        }
        plan.clear()
        active = null
        val first = if (random.nextBoolean()) Guard.LEFT else Guard.RIGHT
        when (kind) {
            TrailBoss.ORBIT -> orbit(first, angry)
            TrailBoss.RIFT -> rift(first, angry)
            TrailBoss.ECHO -> echo(first, angry, hpRatio <= .5f)
        }
        turn++
        return plan.map { it.attack }
    }

    /** The two heights separate, cross and close. The first split has its own
     * long two-sided cue, never an attack marker on a detached body part. */
    private fun orbit(first: Guard, angry: Boolean) {
        val high = if (anchor == Part.CHEST) Part.BELLY else Part.CHEST
        val low = if (high == Part.CHEST) Part.BELLY else Part.CHEST
        when {
            phase >= 2 && !splitSeen -> clasp("苍 · 分体合抱", divide = true)
            random.nextInt(4) == 0 -> clasp("苍 · 牵引合抱")
            turn % 2 == 0 -> beat("苍 · 牵引", first, Dodge.LEAN, Cast.FIRST, high, 1.04f)
            else -> beat("赫 · 反冲", first, Dodge.LEAN, Cast.SECOND, high, 1.04f)
        }
        val cross = first.other
        val pull = plan.first().cast == Cast.SECOND
        val secondDodge = if (plan.first().attack.hug) Dodge.LEAN else Dodge.DUCK
        beat(if (pull) "苍 · 回拉" else "赫 · 震荡", cross, secondDodge,
            if (pull) Cast.FIRST else Cast.SECOND, low, .96f)
        if (phase >= 2 || angry) {
            beat("苍 · 折返", if (phase == 3) cross else first, Dodge.LEAN, Cast.FIRST, high, .90f)
        }
        if (phase == 3 || angry)
            beat("赫 · 横扫", first, Dodge.DUCK, Cast.SECOND, low, .93f)
        beat("双星 · 回旋", cross, Dodge.LEAN, Cast.FINISH, high, 1.40f, 20)
    }

    /** A missed beat leaves a crack. Subsequent volleys give the player a
     * chance to shed cracks before the heavy closing beat. */
    private fun rift(first: Guard, angry: Boolean) {
        val cross = first.other
        val sweep = if (random.nextBoolean()) Dodge.DUCK else Dodge.LEAN
        val alternate = if (sweep == Dodge.DUCK) Dodge.LEAN else Dodge.DUCK
        when {
            cracks >= 2 -> beat("解 · 回扫", first, sweep, Cast.SECOND, Part.CHEST, 1.05f)
            random.nextInt(4) == 0 -> clasp("捌 · 合抱")
            else -> beat("捌 · 起手", first, Dodge.LEAN, Cast.FIRST, Part.BELLY, .96f, 5)
        }
        if (phase >= 2)
            beat("捌 · 连击", if (turn % 2 == 0) first else cross, alternate,
                Cast.FIRST, Part.CHEST, .86f, 5)
        val sidestep = if (phase == 1 && cracks >= 2) alternate else sweep
        beat("解 · 错步", cross, sidestep, Cast.SECOND, Part.BELLY, .98f)
        if (phase == 3 || angry)
            beat("捌 · 折返", first, alternate, Cast.FIRST, Part.CHEST, .88f, 10)
        if (angry && phase == 3)
            beat("解 · 回卷", cross, sweep, Cast.SECOND, Part.CHEST, .94f)
        beat("交错 · 裂阵", first, Dodge.LEAN, Cast.FINISH,
            if (turn % 2 == 0) Part.BELLY else Part.CHEST, 1.34f, 20)
    }

    /** Rika gets one normal queue slot between volleys. Only a telegraphed
     * beat advances the interval, so cancelling a queue cannot accelerate it.
     * The copied hands and their timing remain a contiguous sequence. */
    private fun echo(first: Guard, angry: Boolean, half: Boolean) {
        if (soloBeats >= (if (half) 3 else 5)) {
            beat("里香 · 追击", assistHand, Dodge.LEAN, Cast.FIRST, Part.BELLY, 1.36f, assist = true)
        }
        val n = minOf(memory.size, if (phase == 1) 2 else 3)
        if (n == 0) {
            beat("模仿 · 试探", first, Dodge.LEAN, Cast.FIRST, Part.BELLY, 1.05f, 5)
            beat("模仿 · 横扫", first.other, Dodge.DUCK, Cast.SECOND, Part.BELLY, 1.00f)
        } else for (index in 0 until n) {
            val sample = memory[memory.size - n + index]
            if (sample.hand == Guard.BOTH) {
                clasp("复制 · 双拳合抱")
                continue
            }
            val sweep = sample.shape == Punch.HOOK
            val heavy = sample.shape == Punch.CHARGE
            val name = when (sample.shape) {
                Punch.HOOK -> "勾拳"
                Punch.UPPER -> "上勾"
                Punch.CHARGE -> "重拍"
                else -> "直拳"
            }
            beat("复制 · $name", sample.hand, if (sweep) Dodge.DUCK else Dodge.LEAN,
                if (sweep) Cast.SECOND else Cast.FIRST, Part.BELLY,
                sample.windup, if (heavy) 20 else 10)
        }
        if (phase == 3 || angry) {
            val last = memory.lastOrNull()?.hand ?: first
            beat("模仿 · 逆转", if (last == Guard.BOTH) first else last.other, Dodge.DUCK,
                Cast.SECOND, Part.BELLY, .94f)
        }
        if (memory.lastOrNull()?.hand != Guard.BOTH && random.nextInt(4) == 0 && plan.size < 5)
            clasp("模仿 · 合抱")
        beat("术式间隙", first.other, Dodge.LEAN, Cast.FINISH, Part.BELLY, 1.38f, 20)
    }

    fun beginSurge() {
        plan.clear()
        active = null
        soloBeats = 0
        hint = kind.tip
    }

    fun endSurge(perfect: Boolean) {
        if (perfect) {
            cracks = 0
            riposte = maxOf(riposte, 1.35f)
            hint = "全数化解 · 下拳增伤"
        }
    }

    fun announce(t: Threat) {
        // Compare identity because two different echoes can have identical values.
        if (active?.attack === t) return
        active = plan.firstOrNull { it.attack === t }
        if (active == null) return
        if (kind == TrailBoss.ECHO) {
            if (rikaAssist) {
                soloBeats = 0
                assistHand = assistHand.other
            } else soloBeats++
        }
        if (split) {
            splitSeen = true
            hint = "苍 · 分体合抱时按 S 下闪"
        }
    }

    /** Applied once per actual incoming contact, before ordinary block reduction. */
    fun defend(t: Threat, block: Boolean, dodged: Boolean, perfect: Boolean): Float {
        val beat = active?.takeIf { it.attack === t } ?: return 1f
        active = null
        if (beat.split) {
            if (block || dodged) riposte = 1.55f
            hint = if (riposte > 1f) "破苍反击 · 下拳增伤" else "胸腹交替破无下限"
        }
        if (kind != TrailBoss.RIFT) return 1f
        val before = cracks
        when {
            dodged || block && perfect -> {
                riposte = maxOf(riposte, 1.20f + .10f * cracks)
                cracks = 0
                hint = "裂痕清除 · 下拳增伤"
            }
            block -> hint = if (cracks == 0) "格挡成功 · 未添裂痕" else "裂痕 $cracks/3 · 闪避清除"
            else -> {
                cracks = (cracks + 1).coerceAtMost(3)
                hint = "裂痕 $cracks/3 · 闪避清除"
            }
        }
        // Existing cracks only amplify a subsequent unguarded hit.
        return if (block || dodged) 1f else 1f + .12f * before
    }

    /** Call only after validating the real contact. A miss cannot spend a
     * reward, teach a fake hand to the echo, or advance an orbit. */
    fun hit(s: Strike, interrupt: Boolean, atSeconds: Float = Float.NaN): Float {
        val part = s.part ?: return 1f
        if (s.guardAtContact == true) return 1f
        if (interrupt) {
            if (split) riposte = 1.55f
            active = null
        }
        val multiplier = when (kind) {
            TrailBoss.ORBIT -> {
                val torso = part == Part.CHEST || part == Part.BELLY
                val swapped = torso && anchor != null && anchor != part
                if (torso) anchor = part
                hint = when (anchor) {
                    Part.CHEST -> "换打肚皮 · 破解无下限"
                    Part.BELLY -> "换打胸口 · 破解无下限"
                    else -> "胸腹交替破无下限"
                }
                if (swapped) 1.36f else 1f
            }
            TrailBoss.RIFT -> {
                if (interrupt && cracks > 0) cracks--
                hint = if (cracks > 0) "裂痕 $cracks/3 · 闪避清除" else "闪避后回击增伤"
                1f
            }
            TrailBoss.ECHO -> record(s, atSeconds)
        }
        // Only a banked counter can override a hit. A neutral counter must not
        // erase the echo's resistance to repeating the same punch.
        val result = if (riposte > 1f) maxOf(multiplier, riposte) else multiplier
        riposte = 1f
        return result
    }

    private fun record(s: Strike, at: Float): Float {
        val shape = when {
            s.type == Punch.DOUBLE -> Punch.DOUBLE
            s.type == Punch.CHARGE -> Punch.CHARGE
            s.motionType.isStraight -> Punch.CROSS
            else -> s.motionType
        }
        val hand = if (shape == Punch.DOUBLE) Guard.BOTH else if (s.left) Guard.LEFT else Guard.RIGHT
        // Compress a fast combination or a long idle into readable guard windows.
        val gap = lastTime?.let { at - it }
        val windup = if (gap != null && gap.isFinite() && gap > 0f)
            (.74f + .42f * gap).coerceIn(.86f, 1.32f)
        else if (shape == Punch.CHARGE) 1.26f else 1.02f
        lastTime = at.takeIf { it.isFinite() }
        val previous = memory.lastOrNull()
        if (memory.size == 3) memory.removeFirst()
        memory.addLast(Echo(hand, shape, windup))
        val changed = previous != null && previous.shape != shape
        repeated = if (previous?.shape == shape) (repeated + 1).coerceAtMost(2) else 0
        hint = when {
            repeated >= 2 -> "拳路已被复制 · 换拳型"
            changed -> "破解模仿 · 换拳增伤"
            else -> "乙骨在模仿 · 换拳型增伤"
        }
        return when {
            changed -> 1.32f
            repeated >= 2 -> .84f
            else -> 1f
        }
    }
}
