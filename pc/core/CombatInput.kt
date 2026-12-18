package dev.naiquan

/** Directions are always relative to the player. A null impact means the punch missed. */
enum class Part(val label: String) { HEAD("脸颊"), CHEST("胸口"), BELLY("肚皮"), LEFT("左侧腹"), RIGHT("右侧腹") }
enum class Punch(val label: String) {
    JAB("刺拳"), CROSS("直拳"), HOOK("勾拳"), UPPER("上勾拳"),
    DOUBLE("双拳齐出"), RAPID("连续快拳"), CHARGE("蓄力重拳")
}

data class Strike(
    val type: Punch, val part: Part?, val left: Boolean, val heavy: Boolean = false,
    /** Index locked when the punch started, only set if the aim assist actually connected. */
    val ring: Int = -1,
    /** A measured straight which reaches a genuinely retreating target. */
    val dash: Boolean = false, val speed: Float = 0f, val travel: Float = 0f,
    /** First contact snapshot when a short speed sample extends beyond contact. */
    val guardAtContact: Boolean? = null,
    /** Motion validated the path against the moving target locked at release. */
    val targetHit: Boolean = false,
    /** A second measured contact never grants a second damage or score event. */
    val partner: Strike? = null,
    /** World-space position of the mobile target at release, for hit feedback. */
    val mark: Mark? = null,
    /** Keep the selected glove's path when charge or simultaneous contact changes the damage type. */
    val trajectory: Punch? = null,
    /** One adjacent direction supported by measured travel, never inferred from a prompt. */
    val alternate: Punch? = null,
    /** Seconds spent waiting for the natural-power sample after the first contact. */
    val contactDelay: Float = 0f,
    /** Displacement at first contact in metres, positive right, up and forward. */
    val dx: Float = 0f, val dy: Float = 0f, val dz: Float = 0f,
    /** Adjacent exposed flank proven by the physical chest / belly contact.
     * The original part stays available for ordinary combat and defence. */
    val sideContact: Part? = null,
    /** Verified glove motion in metres. Head movement alone cannot supply
     * either component. A right hook travels to the player's left. */
    val measuredLift: Float = dy,
    val measuredInward: Float = if (left) dx else -dx
) {
    data class Mark(val x: Float, val y: Float, val z: Float)
    internal val motionType get() = when (type) {
        Punch.CHARGE, Punch.DOUBLE -> trajectory ?: type
        else -> type
    }
    internal fun follows(move: Punch?): Boolean = move != null && (
        type == move || motionType == move || move == Punch.CROSS && motionType.isStraight ||
            move == alternate && (move == Punch.HOOK || move == Punch.UPPER || move == Punch.CROSS))

    /** Only a named arrow can disambiguate a fast diagonal. An ordinary
     * forward reach still needs actual rise or inward travel to qualify. */
    internal fun matchesArrow(move: Punch?): Boolean {
        if (part == null) return false
        if (follows(move)) return true
        if (move != Punch.HOOK && move != Punch.UPPER || dash ||
            !speed.isFinite() || speed < 1.25f || !travel.isFinite() || travel < .085f) return false
        val component = if (move == Punch.HOOK) measuredInward else measuredLift
        val cross = if (move == Punch.HOOK) measuredLift else measuredInward
        val fast = speed >= 2.6f
        // The controller can contact the front of the frog well before
        // the bent part of the swing peaks. Reject drift and pure straights.
        return component >= maxOf(if (fast) .055f else .065f,
            dz * (if (fast) .14f else .22f), kotlin.math.abs(cross) * (if (fast) .30f else .48f))
    }
}

// Slot 4 was retired. Keep the remaining slots aligned with existing saves.
internal val Punch.habitSlot get() = if (ordinal < 4) ordinal else ordinal + 1

internal val Punch.isStraight get() = this == Punch.JAB || this == Punch.CROSS || this == Punch.RAPID

private val Strike.contactRank: Int
    get() = when {
        part == null -> 0
        guardAtContact == true -> 1
        else -> 2
    }

/** MotionDetector has already matched opposite hands at the same first contact.
 * Keep one complete contact snapshot. A blocked or missed heavy punch cannot
 * lend power to a light hit on a different part of the body. */
internal fun Strike.pairedWith(other: Strike): Strike {
    val lead = when {
        contactRank > other.contactRank -> this
        contactRank < other.contactRank -> other
        heavy != other.heavy -> if (heavy) this else other
        // Resolve a tie consistently even if the right hand finished sampling first.
        left -> this
        else -> other
    }
    // Fight may select the other hand to satisfy a visible target. Either way
    // this stays one contact and can only advance one step of a combination.
    val second = if (lead === this) other else this
    return lead.copy(type = Punch.DOUBLE, trajectory = lead.motionType,
        partner = second.copy(trajectory = second.motionType))
}

data class Controls(
    val strikes: List<Strike> = emptyList(),
    val leftGuard: Boolean = false, val rightGuard: Boolean = false, val cover: Boolean = false,
    val duck: Boolean = false, val lean: Boolean = false, val taunt: Boolean = false,
    val shake: Int = 0, // A single shake edge, -1 for left or +1 for right
    val tracked: Boolean = true, val pending: Boolean = false, val autoFinish: Boolean = false,
    val feint: Boolean = false, val dashHand: Int = 0,
    /** Unmerged hand poses in this render interval, only for dense incoming attacks. */
    val guards: List<GuardSample> = emptyList(),
    /** A measured, charged release already in progress at the 10-second bell. */
    val finishingHand: Int = 0,
    /** A complete measured arc occurred after a fresh baseline in the same render tick. */
    val freshArcContact: Boolean = false,
    /** Body translation on the lateral axis fixed at the start of a Rift wave. */
    val leanSide: Int = 0 // -1 left, 0 neutral, +1 right
) {
    class GuardSample(val offset: Float, val pose: Controls)
}

enum class Phase { INTRO, FIGHT, BARRAGE, FINISH, IMPACT, VICTORY, RESULT }
/** In-bout opportunity, separate from the score-only knockout barrage. */
enum class Follow { NONE, RUSH, SEQUENCE, TARGET }
enum class Guard(val label: String) {
    NONE(""), LEFT("Q 左防"), RIGHT("E 右防"), FRONT("Q+E 双防"), BOTH("Q+E 双防"), EITHER("Q 或 E 防守")
}
enum class Dodge(val label: String) { NONE("不可闪避"), LEAN("A/D 侧闪"), DUCK("S 下闪") }
enum class Cue { NONE, BELL, WARNING, PERFECT_TIME, BLOCK, PERFECT, DODGE, HURT, STUN, BREAK,
    MISS, HIT, HEAVY, CRIT, LAUNCH, ROPE, ARMOR, COMBO, TAUNT, SHIFT, DOMAIN, RESCUE, BURST,
    KO, RING, FINISH, CLASH, WIN, LOSS, LESSON }
