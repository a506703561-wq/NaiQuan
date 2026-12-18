package dev.naiquan

import com.pico.spatial.core.math.Vector3
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/** Head-relative metres, X towards player's right, Y up, Z forward towards opponent. */
internal data class HandPoint(
    val x: Float, val y: Float, val z: Float,
    val closed: Boolean = true, val openPalm: Boolean = !closed,
    val held: Boolean = false,
    val worldPosition: Vector3? = null, val worldForward: Vector3? = null,
    // A fresh sample from the other provider reuses this pose without updating it.
    val repeated: Boolean = false, val overKey: Boolean = false,
    // An upstream discontinuity starts a new trajectory for this glove alone.
    val reacquired: Boolean = false
) {
    val headDistance2 get() = x * x + y * y + z * z
    val measured get() = !held && !repeated

    fun distanceTo(p: HandPoint): Float {
        val dx = x - p.x
        val dy = y - p.y
        val dz = z - p.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    /** Require part of the apparent stroke in the same direction in stationary
     * space. A duck, lean or rotation of the aiming axis alone moves no glove.
     * Older recorded samples only provide head-relative coordinates. */
    fun movedFrom(start: HandPoint, fraction: Float = .44f, alongDepth: Boolean = false): Boolean {
        val a = start.worldPosition ?: return true
        val b = worldPosition ?: return true
        val wx = b.x - a.x
        val wy = b.y - a.y
        val wz = b.z - a.z
        val dx = if (alongDepth) 0f else x - start.x
        val dy = if (alongDepth) 0f else y - start.y
        val dz = z - start.z
        val length2 = dx * dx + dy * dy + dz * dz
        val forward = start.worldForward ?: worldForward
            ?: return wx * wx + wy * wy + wz * wz >= length2 * fraction * fraction
        val lateral = wz * forward.x - wx * forward.z
        val depth = wx * forward.x + wz * forward.z
        return lateral * dx + wy * dy + depth * dz >= length2 * fraction
    }

    /** A yaw change may move the target axis without a lateral glove stroke. */
    fun movedAcross(start: HandPoint): Boolean {
        val a = start.worldPosition ?: return true
        val b = worldPosition ?: return true
        val axis = start.worldForward ?: worldForward ?: return movedFrom(start, .55f)
        val lateral = (b.z - a.z) * axis.x - (b.x - a.x) * axis.z
        val dx = x - start.x
        return lateral * dx >= .55f * dx * dx
    }

    /** A duck can make a stationary glove appear to rise in head space. */
    fun liftedFrom(start: HandPoint): Boolean {
        val a = start.worldPosition ?: return true
        val b = worldPosition ?: return true
        return b.y - a.y >= .5f * (y - start.y)
    }
}

/** Live targets contain the five animated skin points in head space at the time of sampling.
 * The fallback markers are shared with the renderer and with deterministic input replays. */
internal data class PunchTarget(
    val chestY: Float, val distance: Float, val size: Float,
    val ring: Part? = null, val index: Int = -1, val lookingAtRing: Boolean = false,
    val form: Int = 1,
    val skin: Array<HandPoint>? = null,
    val movingSpot: HandPoint? = null,
    val blockedMask: Int? = null,
    val airborne: Boolean = false,
    /** Extra distance of the active retreat in game space, zero outside a dash opportunity. */
    val dashGap: Float = 0f,
    /** Only the active red interruption may use an adjacent body contact. */
    val readSide: Part? = null,
    val plate: Part? = null,
    /** ECHO's return travels from the player's fist, independent of the rig. */
    val beamClash: Boolean = false
) {
    private fun x(part: Part) = skin?.get(part.ordinal)?.x ?: (part.xFor(form) * size)
    private fun y(part: Part) = skin?.get(part.ordinal)?.y ?: (chestY + part.yFor(form) * size)
    private fun z(part: Part) = skin?.get(part.ordinal)?.z ?: (distance - part.zFor(form) * size)
    private fun dashZ(part: Part, reach: Float): Float {
        val measured = z(part)
        // The barrier may compress a retreat into jab range, or a player may
        // start farther from the ring. Restore only the retreat's logical
        // depth. The same moving X/Y marker and measured stroke must connect.
        if (dashGap > 0f && measured.isFinite() && (measured <= reach + .17f || measured > reach + .62f))
            return reach + dashGap
        return measured
    }

    fun inDashRange(reach: Float): Boolean {
        val extra = minOf(dashZ(Part.CHEST, reach), dashZ(Part.BELLY, reach)) - reach
        return extra > .17f && extra <= .62f
    }

    fun guarded(part: Part?) = part?.let { zone ->
        blockedMask?.let { mask -> (mask and (1 shl zone.ordinal)) != 0 }
    }

    private fun exposed(part: Part) = part != plate && guarded(part) != true

    // Use the animated torso's midline, not the player's or the striking
    // hand's side. Leaning and circling can put both markers on one side of it.
    private fun adjacent(side: Part, body: Part, p: HandPoint): Boolean {
        if (!side.isFlank || body != Part.CHEST && body != Part.BELLY ||
            !exposed(side) || !exposed(body)) return false
        val spread = x(side) - x(body)
        val inward = (p.x - x(body)) * (if (spread < 0f) -1f else 1f)
        if (abs(spread) < .05f * size || inward < minOf(.04f * size, abs(spread) * .20f)) return false
        val dx = p.x - x(side)
        val dy = p.y - y(side)
        // Wider forms have a larger space between the chest and underarm.
        val radius = .25f * size + (abs(spread) - .21f * size).coerceIn(0f, .09f * size) * .55f
        return dx * dx + dy * dy <= radius * radius
    }

    internal fun sideEvidence(part: Part, p: HandPoint, reach: Float): Part? =
        readSide?.takeIf { side -> adjacent(side, part, p) && z(side) in .001f..(reach + .17f) }

    private fun airReach(part: Part, p: HandPoint, reach: Float): Boolean {
        if (AirPunch.reaches(p, reach)) return true
        if (!part.isFlank) return false
        val arm = reach.coerceIn(.36f, .82f)
        val toward = if (part == Part.LEFT) -p.x else p.x
        return toward in 0f..(arm * .85f) && p.z >= arm * .38f &&
            p.y in (-arm * .80f)..(arm * 1.18f)
    }

    // A punch owns the ring and geometry seen at launch. The player may
    // finish looking at that same ring before contact, never a newer one.
    fun trackGaze(now: PunchTarget): PunchTarget =
        if (!lookingAtRing && now.lookingAtRing && index >= 0 && now.index == index &&
            ring != null && now.ring == ring && now.airborne == airborne)
            copy(lookingAtRing = true) else this

    fun zone(p: HandPoint, reach: Float, assist: Boolean, dash: Boolean = false): Part? {
        if (airborne) return ring?.takeIf { assist && lookingAtRing && airReach(it, p, reach) }
        var closest: Part? = null
        var best = Float.MAX_VALUE
        for (part in Part.entries) {
            val dx = p.x - x(part)
            val dy = p.y - y(part)
            val d2 = dx * dx + dy * dy
            if (d2 < best) {
                best = d2
                closest = part
            }
        }
        if (assist && ring != null && (lookingAtRing || movingSpot != null)) {
            val dx = p.x - (movingSpot?.x ?: x(ring))
            val dy = p.y - (movingSpot?.y ?: y(ring))
            val error = dx * dx + dy * dy
            if (movingSpot != null) return ring.takeIf { error < .16f * .16f * size * size }
            if (ring.isFlank) {
                if (!exposed(ring)) return null
                if (closest == ring && error <= .255f * .255f * size * size ||
                    closest != null && adjacent(ring, closest, p)) return ring
            } else if (error < .215f * .215f * size * size && (closest == ring || best > .01f * size * size))
                return ring
        }
        val part = closest ?: return null
        val maxDepth = reach + .17f + (if (dash) .45f else 0f)
        // The retreat correction applies only to a straight driven during a
        // real retreat. All other punches use the observed physical distance.
        if (!assist) {
            val depth = if (dash) dashZ(part, reach) else z(part)
            if (!depth.isFinite() || depth > maxDepth) return null
        }
        return if (best <= .185f * .185f * size * size) part else null
    }

    /** A quick hook can cross an entire small marker between camera samples. Keep the
     * endpoint's normal part selection, and only search the in-range segment on a miss. */
    inline fun contact(from: HandPoint, to: HandPoint, depth: Float, reach: Float,
                       assist: Boolean, dash: Boolean, onSide: (Part) -> Unit = {}): Part? {
        if (beamClash) {
            // The stroke already passed velocity, direction, world travel and
            // retraction checks. Accept compact off-centre punches in front of
            // the player; reject arm swings down at the hip or far to the side.
            val scale = (reach / .58f).coerceIn(.8f, 1.15f)
            return Part.CHEST.takeIf {
                to.z >= depth && abs(to.x) <= .59f * scale &&
                    to.y in (-.63f * scale)..(.29f * scale)
            }
        }
        zone(to, reach, assist, dash)?.let { direct ->
            if (readSide != null && !assist && !dash && to.z >= depth)
                sideEvidence(direct, to, reach)?.let(onSide)
            return direct
        }
        if (airborne) return null
        val dx = to.x - from.x
        val dy = to.y - from.y
        val dz = to.z - from.z
        val length2 = dx * dx + dy * dy
        if (length2 < .0016f) return null
        val entry = if (from.z >= depth || dz <= 0f) 0f else ((depth - from.z) / dz).coerceIn(0f, 1f)
        var first = 1f
        var part: Part? = null
        var contactPoint: HandPoint? = null
        for (mark in Part.entries) {
            val spot = movingSpot?.takeIf { mark == ring && assist }
            val mx = (spot?.x ?: x(mark)) - from.x
            val my = (spot?.y ?: y(mark)) - from.y
            val t = ((mx * dx + my * dy) / length2).coerceIn(entry, 1f)
            if (t >= first) continue
            val sample = HandPoint(from.x + t * dx, from.y + t * dy, from.z + t * dz)
            val crossed = zone(sample, reach, assist, dash) ?: continue
            part = crossed
            contactPoint = sample
            first = t
        }
        if (readSide != null && !assist && !dash && part != null && contactPoint != null &&
            contactPoint.z >= depth) sideEvidence(part, contactPoint, reach)?.let(onSide)
        return part
    }
}

// Use the same displacement envelope for world-space palm samples and detector
// input. A callback timestamp can be quantised by a few ms. A 25 Hz sample,
// on the other hand, can span almost an entire fast swing.
internal fun plausibleGloveStep(distance: Float, seconds: Float): Boolean =
    seconds.isFinite() && seconds >= 0f &&
        distance in 0f..minOf(.42f, .020f + 12f * max(.008f, seconds))

private fun arcDistance(reach: Float) = (reach * .10f).coerceIn(.052f, .075f)

// Only the visible end of a swing may be measured after a tracking gap.
// Accept a short, fast tangential segment; never add unobserved travel.
private fun visibleArc(reach: Float, distance: Float, seconds: Float): Boolean =
    distance >= arcDistance(reach) ||
        distance >= (reach * .07f).coerceIn(.038f, .048f) && distance >= 1.35f * seconds

/** A diagonal can land just before its rising or inward arc becomes dominant.
 * Require substantial travel on that axis as well as a narrow angular margin.
 * Across is signed: returning the hand outwards is never a hook. */
internal fun alternateArc(primary: Punch, across: Float, dy: Float, dz: Float, reach: Float): Punch? {
    val minimum = arcDistance(reach)
    val lift = dy >= max(minimum, dz * .37f) && dy >= .68f * abs(across)
    val inward = across >= max(minimum, dz * .42f) && across >= .68f * abs(dy)
    return when {
        primary != Punch.UPPER && lift && (!inward || dy >= across) -> Punch.UPPER
        primary != Punch.HOOK && inward -> Punch.HOOK
        primary == Punch.HOOK && lift -> Punch.UPPER
        else -> null
    }
}

internal val Part.markerX: Float get() = when (this) {
    Part.LEFT -> -.21f
    Part.RIGHT -> .21f
    else -> 0f
}
internal val Part.markerY: Float get() = when (this) {
    Part.HEAD -> .27f
    Part.CHEST -> 0f
    Part.BELLY -> -.23f
    Part.LEFT, Part.RIGHT -> -.15f
}
internal val Part.markerZ: Float get() = when (this) {
    Part.HEAD -> .29f
    Part.CHEST -> .40f
    Part.BELLY -> .438f
    Part.LEFT, Part.RIGHT -> .374f
}

/** Relative to the rig's chest in its local orientation, before avatar scaling. */
internal fun Part.xFor(form: Int): Float = if (form != 4) markerX else when (this) {
    Part.LEFT -> -.32f
    Part.RIGHT -> .32f
    else -> markerX
}
internal fun Part.yFor(form: Int): Float = if (form != 4) markerY else when (this) {
    Part.HEAD -> .24f
    Part.BELLY -> -.19f
    else -> markerY
}
internal fun Part.zFor(form: Int): Float = if (form != 4) markerZ else when (this) {
    Part.HEAD -> .46f
    Part.CHEST -> .488f
    Part.BELLY -> .512f
    Part.LEFT, Part.RIGHT -> .398f
}

/**
 * Metres in a gravity-aligned frame facing the opponent. Nodding or looking down
 * cannot rotate the chest away from the hands. The torso has rounded ends and is
 * wider at the shoulders. An optional hip joint adjusts the estimate gradually.
 */
private class UpperBody {
    private var size = 1f
    private var waist = .62f
    private var front = .35f
    private var hipX = 0f
    private var hipZ = 0f
    private var hipDrop = 0f

    fun reset() {
        hipX = 0f
        hipZ = 0f
        hipDrop = 0f
    }

    fun update(eyeHeight: Float, reach: Float, pelvis: HandPoint?, dt: Float) {
        val eye = eyeHeight.takeIf { it in .6f..2.5f } ?: 1.55f
        size = (.65f * eye / 1.55f + .35f * reach / .58f).coerceIn(.76f, 1.22f)
        val hip = pelvis?.takeIf {
            !it.held && -it.y in .30f..1.10f && it.x * it.x + it.z * it.z < .50f * .50f
        }
        val weight = dt / (dt + if (hip == null) .22f else .085f)
        val dx = hip?.x?.coerceIn(-.22f, .22f) ?: 0f
        val dz = if (hip == null) 0f else (hip.z + .06f * size).coerceIn(-.16f, .14f)
        val drop = if (hip == null) 0f else (-hip.y - .69f * size).coerceIn(-.20f, .16f)
        hipX += (dx - hipX) * weight
        hipZ += (dz - hipZ) * weight
        hipDrop += (drop - hipDrop) * weight
        waist = (.62f * size + .8f * hipDrop).coerceIn(.39f, .79f)
        // Keep an extended arm outside the torso, including on short-reach profiles.
        front = minOf(.365f * size, reach * .62f)
    }

    fun atHead(p: HandPoint, margin: Float = 0f) =
        p.headDistance2 <= (.30f + margin) * (.30f + margin)

    fun contains(p: HandPoint, owner: Boolean): Boolean {
        val margin = if (owner) .03f else 0f
        if (atHead(p, margin)) return true
        // A glove sits beside a cheek, not at the centre of the headset. Extend
        // the pocket laterally without allowing an outstretched fist in front.
        val cheekX = max(0f, abs(p.x) - .105f)
        val cheekY = p.y + .025f
        if (cheekX * cheekX + cheekY * cheekY + p.z * p.z <= (.29f + margin) * (.29f + margin)) return true
        val down = -p.y
        if (down < 0f || down > waist + .105f * size + margin) return false
        val along = (down / waist).coerceIn(0f, 1f)
        val tilt = along * .86f
        val end = down.coerceIn(.165f * size, waist)
        val cap = if (down < end) .15f else .105f
        val halfWidth = (.37f - .063f * along) * size
        val back = -.17f * size + hipZ * tilt
        val forward = minOf(front, front + hipZ * tilt)
        // Sweep the rounded torso across the shoulders and taper at the waist.
        // A hand resting beside the ribs can be farther out than the chest.
        val flank = (.085f - .044f * along) * size
        val dx = max(0f, abs(p.x - hipX * tilt) - flank) / (halfWidth + margin)
        val dy = (down - end) / (cap * size + margin)
        val dz = (p.z - (forward + back) * .5f) / ((forward - back) * .5f + margin)
        return dx * dx + dy * dy + dz * dz <= 1f
    }
}

/** Signed translation in the frame where the wave started. Turning the head
 * or following an animated opponent must never rotate that frame mid-dodge. */
internal class RiftInput {
    private var start: Vector3? = null
    private var axis = Vector3.ZERO
    private var gazeX = 0f
    private var gazeY = 0f
    private val crouch = EvasionTravel()
    private var side = 0
    private var last = 0L

    fun clear() {
        start = null
        crouch.clear()
        side = 0
        last = 0L
    }

    fun sample(head: Vector3?, look: Vector3, right: Vector3, stamp: Long, now: Long,
               duckThreshold: Float = .128f): Controls {
        if (head == null || stamp <= 0L || now - stamp !in 0L..79L ||
            !head.isFinite() || !look.isFinite() || !right.isFinite()) {
            clear()
            return Controls(tracked = false)
        }
        if (start == null || stamp - last !in 0L..79L) {
            start = head
            axis = right // Motion supplies a flat, unit-length arena axis.
            gazeX = Vector3.dot(look, axis)
            gazeY = look.y
            crouch.clear()
            side = 0
        } else if (stamp != last) {
            val delta = head - checkNotNull(start)
            val raw = Vector3.dot(delta, axis)
            // The headset is in front of the neck. Subtract only travel in
            // the direction of the turn and never generate opposite travel.
            val pivot = .095f * (Vector3.dot(look, axis) - gazeX)
            val shift = raw - pivot.coerceIn(minOf(0f, raw), maxOf(0f, raw))
            // Compensate for the headset's pitch arc around the neck. Looking
            // up at the shrine must not by itself create or cancel a crouch.
            val drop = max(0f, -delta.y)
            val nod = .095f * (gazeY - look.y)
            val vertical = drop - nod.coerceIn(-drop * .75f, drop)
            crouch.update(Dodge.DUCK, vertical, 0f, duckThreshold, .078f)
            side = when {
                shift >= .078f -> 1
                shift <= -.078f -> -1
                side * shift >= .052f -> side
                else -> 0
            }
        }
        last = stamp
        return Controls(lean = side != 0, leanSide = side, duck = crouch.duck)
    }
}

/** A single covered glove can briefly disappear behind the other. The two
 * clocks are independent, and a repeated provider sample renews neither. */
internal class OrbitInput {
    private class Glove(private val sign: Int) {
        private var seen = -1L
        private var raised = false
        var x = 0f
            private set

        fun clear() { seen = -1L; raised = false }
        fun tracked(now: Long) = seen >= 0L && now - seen in 0L..79L
        fun defending(now: Long) = raised && now - seen in 0L..110L

        fun read(p: HandPoint?, stamp: Long, reach: Float, fresh: Boolean) {
            if (p == null) return
            if (p.openPalm || p.overKey || p.reacquired) raised = false
            if (!fresh || !p.measured) return
            seen = stamp
            val scale = (reach / .58f).coerceIn(.74f, 1.28f)
            x = p.x
            // Covers both a tight central guard and fists on either cheek.
            // A palm, a button gesture or extended gloves are never a block.
            raised = p.closed && !p.overKey && !p.reacquired &&
                p.x * sign in (-.11f * scale)..(.40f * scale) &&
                p.y in (-.21f * scale)..(.15f * scale) && p.z in .035f..(reach * .76f)
        }
    }

    private val l = Glove(-1)
    private val r = Glove(1)
    fun clear() { l.clear(); r.clear() }

    fun sample(left: HandPoint?, right: HandPoint?, reach: Float, stamp: Long, now: Long,
               fresh: Boolean): Controls {
        l.read(left, stamp, reach, fresh)
        r.read(right, stamp, reach, fresh)
        if (!l.tracked(now) && !r.tracked(now)) return Controls(tracked = false)
        val lg = l.defending(now)
        val rg = r.defending(now)
        return Controls(leftGuard = lg, rightGuard = rg,
            cover = lg && rg && abs(l.x - r.x) < .24f)
    }
}

/** Pure signal processing. All durations use real seconds, velocities use unique provider samples. */
internal class MotionDetector {
    private val body = UpperBody()
    val fit = PunchFit()
    private val l = Arm(true)
    private val r = Arm(false)
    private val leftShield = SideShield(-1)
    private val rightShield = SideShield(1)
    private var usingSideShields = false
    private var chaseCooldown = 0f
    private var charging: Arm? = null
    private var gripGap = 0f
    private var singleGap = 0f
    private var tauntTime = 0f
    private val shake = AlternatingShake()
    private var lastPhase: Phase? = null
    private var lastPractice = Follow.NONE
    private var wasStunned = false
    private var lastPunch = 1f
    private var lastLeft = false
    private var series = 0
    private var sampleNumber = 0L
    private var age = 0f
    private var pairMask = 0
    private var pairAge = 0f
    var validPairs = 0L
        private set
    private var previous = Controls(tracked = false)

    val leftCharge get() = l.charge
    val rightCharge get() = r.charge
    val chargeOwner get() = when (charging) { l -> -1; r -> 1; else -> 0 }
    var chargeZoneMask = 0
        private set
    var leftChargeState = "missing"
        private set
    var rightChargeState = "missing"
        private set
    /** The renderer can point back at the same gloves that still need a return. */
    val returnMask get() = (if (l.returning) 1 else 0) or (if (r.returning) 2 else 0)
    val releaseMask get() = (if (l.releasing) 1 else 0) or (if (r.releasing) 2 else 0)
    // Callers that still display a preparation gauge now receive a neutral pose.
    val dashHand get() = 0
    val dashProgress get() = 0f
    val touchPart get() = l.contact?.part ?: r.contact?.part
    val touchLeft get() = l.contact?.part != null
    val touching get() = touchPart != null
    var feedback = ""
        private set
    private var lastHint = ""
    private var hintAge = 0f
    private var hintPriority = 0

    // The HUD displays one line for 750 ms. A correction can replace a punch
    // label immediately, but a flurry must not keep renewing the same line.
    private fun hint(message: String, priority: Int = 0) {
        if (lastHint.isNotEmpty() && (hintAge < .75f && priority <= hintPriority ||
                hintAge < 1.6f && lastHint == message)) return
        feedback = message
        lastHint = message
        hintPriority = priority
        hintAge = 0f
    }

    fun clear() {
        body.reset()
        l.clear()
        r.clear()
        leftShield.clear()
        rightShield.clear()
        usingSideShields = false
        chaseCooldown = 0f
        charging = null
        gripGap = 0f
        singleGap = 0f
        chargeZoneMask = 0
        leftChargeState = "missing"
        rightChargeState = "missing"
        tauntTime = 0f
        shake.reset()
        lastPunch = 1f
        series = 0
        age = 0f
        pairMask = 0
        pairAge = 0f
        previous = Controls(tracked = false)
        feedback = ""
        lastHint = ""
    }

    private fun trackingGap() {
        val cooldown = chaseCooldown
        clear()
        chaseCooldown = cooldown
    }

    private val beam = PunchTarget(0f, 0f, 1f, beamClash = true)

    /** Keep the ordinary per-arm stroke clocks and retraction lock, but never
     * ask the player to reach the departing caster's skin, gaze or charge. */
    fun echo(dt: Float, left: HandPoint?, right: HandPoint?, reach: Float,
             fresh: Boolean, interval: Float): Controls {
        val measured = step(dt, left, right, beam, reach = reach, fresh = fresh,
            sampleInterval = interval, allowSingle = true, allowCharge = false,
            reactNow = true, adapt = false)
        val hits = measured.strikes
        return Controls(strikes = if (hits.any { it.part == null }) hits.filter { it.part != null } else hits,
            tracked = measured.tracked)
    }

    fun step(
        dt: Float, left: HandPoint?, right: HandPoint?, target: PunchTarget,
        phase: Phase = Phase.FIGHT, reach: Float = .58f,
        fresh: Boolean = true, stun: Boolean = false, stiff: Boolean = false,
        duck: Boolean = false, lean: Boolean = false,
        practice: Follow = Follow.NONE, allowDash: Boolean = false,
        reactNow: Boolean = false, adapt: Boolean = true, finishOnly: Boolean = false,
        sampleInterval: Float = 0f, eyeHeight: Float = 1.55f,
        pelvis: HandPoint? = null, allowCharge: Boolean = true, allowStrike: Boolean = true,
        allowSingle: Boolean = false, eitherGuard: Boolean = false, bothGuard: Boolean = false,
        arcCue: Punch? = null, arcCueLeft: Boolean? = null
    ): Controls {
        feedback = ""
        val trial = fit.trialActive
        val barrage = phase == Phase.BARRAGE || practice == Follow.RUSH
        val finishing = phase == Phase.FINISH
        val ordinary = phase == Phase.FIGHT && practice == Follow.NONE && !trial
        val rescueGuard = ordinary && eitherGuard
        val sideShields = ordinary && bothGuard && !rescueGuard
        if (sideShields && !stun && !stiff) {
            // A second input provider may tick between real samples. Spend
            // the measured time once, including frames with no provider tick.
            val elapsed = if (fresh) max(dt, sampleInterval - age) else dt
            leftShield.advance(left, elapsed)
            rightShield.advance(right, elapsed)
        } else {
            leftShield.clear()
            rightShield.clear()
        }
        val single = !sideShields && (allowSingle || rescueGuard) && phase != Phase.BARRAGE &&
            (left == null || right == null)
        val lone = if (single) left ?: right else null
        val visibleArm = if (left != null) l else r
        // With two input providers the other clock may tick while its own
        // hand is out of view. Keep the measured glove's history on that tick.
        // A cached pose alone cannot establish tracking or earn charge.
        val heldGuard = rescueGuard && previous.tracked &&
            (if (left != null) previous.leftGuard else previous.rightGuard)
        val cached = lone != null && !lone.measured && !lone.reacquired && !lone.overKey &&
            (if (lone.held) lone.closed && (heldGuard || charging === visibleArm && visibleArm.charge > 0f ||
                visibleArm.canBridge() || visibleArm.contact != null || visibleArm.returning)
             else visibleArm.hasPose || rescueGuard && previous.tracked)
        if (fresh) singleGap = if (cached) singleGap + (if (sampleInterval > 0f) sampleInterval else age + dt) else 0f
        val tracked = when {
            phase == Phase.BARRAGE -> left != null || right != null
            sideShields -> (left != null || right != null) &&
                (left != null || leftShield.ready) && (right != null || rightShield.ready)
            single -> lone != null && (lone.measured || cached && singleGap < .080f || !fresh && previous.tracked)
            else -> left != null && right != null
        }
        // A KO during a red-ring rush retains both aim locks and retractions.
        val continuesRush = lastPhase == Phase.FIGHT && lastPractice == Follow.RUSH &&
            phase == Phase.BARRAGE && practice == Follow.NONE
        if (dt.isFinite() && dt > 0f) chaseCooldown = max(0f, chaseCooldown - dt)
        if (!continuesRush && (phase != lastPhase || practice != lastPractice)) clear()
        else if (!tracked || dt > .125f || !dt.isFinite()) trackingGap()
        lastPhase = phase
        lastPractice = practice
        if (usingSideShields != sideShields) {
            // The previous cue may have accepted a tight frontal cover.
            previous = previous.copy(leftGuard = false, rightGuard = false, cover = false, taunt = false)
            tauntTime = 0f
            usingSideShields = sideShields
        }
        if (wasStunned != stun) {
            shake.reset()
            pairAge = 0f
            pairMask = 0
        }
        wasStunned = stun
        if (!tracked || !dt.isFinite() || dt <= 0f ||
            !(phase == Phase.FIGHT || barrage || finishing || practice != Follow.NONE)) {
            chargeZoneMask = 0
            leftChargeState = if (left == null) "missing" else "untracked"
            rightChargeState = if (right == null) "missing" else "untracked"
            return Controls(tracked = tracked)
        }
        if (single) {
            // Never reconnect an absent glove to its old trajectory. The other
            // hand keeps its own sample clock, retraction lock and charge.
            val absent = if (left == null) l else r
            absent.clear()
            if (charging === absent) charging = null
            tauntTime = 0f
            pairMask = 0
            pairAge = 0f
        }
        val unavailable = stun || stiff
        val baseline = practice == Follow.SEQUENCE && !finishOnly && !unavailable
        if (!allowStrike || unavailable) {
            // No pending contact, power calibration or dash can cross an
            // untouchable interval. A closed fist retains its previous charge.
            // The last real pose during a sequence countdown or tracking
            // recovery is a baseline only. Never carry a wind-up into play.
            l.rest(left, baseline, fresh)
            r.rest(right, baseline, fresh)
            if (charging?.charge == 0f) charging = null
            series = 0
            if (unavailable) tauntTime = 0f
        }
        age += dt
        lastPunch += dt
        hintAge += dt
        fun waitingForStroke() = (barrage || practice == Follow.TARGET) &&
            (l.pending(barrage, age) || r.pending(barrage, age))
        fun finishingHand() = when {
            !finishing -> 0
            l.releasedFinish(age) -> -1
            r.releasedFinish(age) -> 1
            else -> 0
        }
        if (!fresh) {
            // A repeated SDK sample is a held pose, never another punch or shake event.
            if (age >= .12f) trackingGap()
            if (left == null) chargeZoneMask = chargeZoneMask and 2
            if (right == null) chargeZoneMask = chargeZoneMask and 1
            leftChargeState = if (left == null) "missing" else "repeated"
            rightChargeState = if (right == null) "missing" else "repeated"
            if (unavailable) return Controls(tracked = tracked).also { previous = it }
            return previous.copy(strikes = emptyList(), shake = 0, duck = duck, lean = lean,
                leftGuard = if (sideShields) leftShield.ready else left != null && previous.leftGuard,
                rightGuard = if (sideShields) rightShield.ready else right != null && previous.rightGuard,
                cover = !sideShields && !single && previous.cover, taunt = !single && previous.taunt,
                pending = waitingForStroke(),
                finishingHand = finishingHand())
        }
        // Independent hand/controller clocks can interleave within a millisecond.
        // The five-millisecond velocity floor belongs to each measured arm.
        val interval = (if (sampleInterval > 0f) sampleInterval else age).coerceIn(.001f, .12f)
        age = 0f
        val handScale = (reach / .58f).coerceIn(.74f, 1.28f)
        val keepOrigin = allowStrike && !unavailable || baseline
        val leftDt = l.intervalFor(left, interval, keepOrigin)
        val rightDt = r.intervalFor(right, interval, keepOrigin)
        val leftReset = leftDt == 0f && left?.measured == true
        val rightReset = rightDt == 0f && right?.measured == true
        if (leftReset && charging === l || rightReset && charging === r) charging = null
        val pairSeen = left?.held == false && right?.held == false && !left.overKey && !right.overKey &&
            !leftReset && !rightReset
        if (pairSeen) {
            pairAge += interval
            if (!left.repeated) pairMask = pairMask or 1
            if (!right.repeated) pairMask = pairMask or 2
        } else {
            pairMask = 0
            pairAge = 0f
        }
        val paired = pairMask == 3
        val pairInterval = if (paired) pairAge.coerceAtMost(.12f) else 0f
        if (paired) {
            validPairs++
            pairMask = 0
            pairAge = 0f
        }
        body.update(eyeHeight, reach, pelvis, interval)
        val leftZone = left != null && body.contains(left, charging === l || l.releasing)
        val rightZone = right != null && body.contains(right, charging === r || r.releasing)
        chargeZoneMask = (if (leftZone) 1 else 0) or (if (rightZone) 2 else 0)
        if (unavailable) {
            leftChargeState = if (left == null) "missing" else "busy"
            rightChargeState = if (right == null) "missing" else "busy"
            val pulse = when {
                !stun || !pairSeen -> { shake.reset(); 0 }
                paired -> shake.advance(left, right, pairInterval, handScale)
                else -> 0
            }
            return Controls(shake = pulse).also { previous = it }
        }
        val canCharge = allowCharge && !barrage && !trial && practice != Follow.SEQUENCE && !finishOnly
        // A hand tracker can briefly report neither an open palm nor a fist
        // beside the headset. Only the confirmed owner can pause here. A real
        // open palm or a button gesture still cancels immediately.
        fun uncertain(arm: Arm, p: HandPoint?, inside: Boolean) =
            canCharge && charging === arm && arm.charge > 0f && inside && p != null &&
                !p.closed && !p.openPalm && !p.overKey && !p.reacquired
        val uncertainLeft = uncertain(l, left, leftZone)
        val uncertainRight = uncertain(r, right, rightZone)
        gripGap = if (uncertainLeft || uncertainRight) gripGap + interval else 0f
        val pauseLeft = uncertainLeft && gripGap <= .12f + .0001f
        val pauseRight = uncertainRight && gripGap <= .12f + .0001f
        fun inRange(arm: Arm, p: HandPoint?, inside: Boolean) = p != null && p.closed && !p.overKey &&
            (if (p.measured) inside else charging === arm)
        val nearLeft = pauseLeft || inRange(l, left, leftZone)
        val nearRight = pauseRight || inRange(r, right, rightZone)
        val guardTop = .115f * handScale
        val raising = ordinary && !rescueGuard && pairSeen && !body.atHead(left) && !body.atHead(right) &&
            (!sideShields || minOf(left.y, right.y) > .165f * handScale) &&
            left.closed && right.closed && left.y > guardTop && right.y > guardTop &&
            left.x < -.16f * handScale && right.x > .16f * handScale
        if (raising) {
            leftShield.clear()
            rightShield.clear()
            tauntTime += pairInterval
            charging = null
            leftChargeState = "busy"
            rightChargeState = "busy"
            l.clear()
            r.clear()
            return Controls(taunt = tauntTime >= .24f).also { previous = it }
        }
        tauntTime = 0f

        fun guarding(p: HandPoint?): Boolean = p != null && p.closed && !p.overKey &&
            p.y in (-.155f * handScale)..guardTop &&
            p.z in .055f..(reach * .68f) && abs(p.x) < .36f * handScale
        val covering = ordinary && guarding(left) && guarding(right) && left != null && right != null &&
            abs(left.x) < .158f * handScale && abs(right.x) < .158f * handScale &&
            abs(left.x - right.x) < .215f * handScale
        // Include the vertical approach to a shield. A glove already committed
        // to a forward thrust, an inward hook or an uppercut beyond it can attack.
        fun liftingToGuard(p: HandPoint?, side: Int) = ordinary && p != null &&
            p.z in .055f..(reach * .68f) && p.y <= guardTop &&
            p.x * side in (.055f * handScale)..(.36f * handScale)
        val chaseWindow = ordinary && allowStrike && allowDash && target.dashGap > 0f &&
            chaseCooldown <= .0001f && target.inDashRange(reach)
        val canChase = chaseWindow && l.contact?.dash != true && r.contact?.dash != true
        val leftPocket = canCharge && nearLeft
        val rightPocket = canCharge && nearRight
        val rapid = ordinary && (target.beamClash || lastPunch < .36f && series > 0)
        sampleNumber++
        if (pauseLeft) l.pauseGrip()
        if (pauseRight) r.pauseGrip()
        var a = if (allowStrike && !pauseLeft) l.move(left, leftDt, reach, target, barrage, finishing, practice, trial,
            fit.gate(true), canChase, reactNow, finishOnly, covering, leftPocket, rapid,
            liftingToGuard(left, -1), ordinary && !allowCharge,
            sideShields && leftShield.lane(left, reach, handScale),
            if (arcCueLeft == true) arcCue else null) else null
        var b = if (allowStrike && !pauseRight) r.move(right, rightDt, reach, target, barrage, finishing, practice, trial,
            fit.gate(false), canChase, reactNow, finishOnly, covering, rightPocket, rapid,
            liftingToGuard(right, 1), ordinary && !allowCharge,
            sideShields && rightShield.lane(right, reach, handScale),
            if (arcCueLeft == false) arcCue else null) else null
        // If both hands reach the retreat on the same sample, keep one real
        // straight and its original direction, power and defence snapshot.
        val together = ordinary && !single && l.contactSample == r.contactSample && (a != null || b != null)
        if (together && (a?.dash == true || b?.dash == true || l.contact?.dash == true || r.contact?.dash == true)) {
            if (a == null) a = l.takeContact(reach, false)
            if (b == null) b = r.takeContact(reach, false)
            fun rank(hit: Strike?) = when {
                hit == null || !hit.dash -> 0
                else -> 1 + (if (hit.guardAtContact == true) 0 else 4) +
                    (if (hit.type == Punch.CHARGE) 2 else if (hit.heavy) 1 else 0)
            }
            if (rank(a) >= rank(b)) b = null else a = null
        }
        if (a?.dash == true || b?.dash == true) {
            if (chaseWindow) chaseCooldown = .25f
            else {
                if (a?.dash == true) a = null
                if (b?.dash == true) b = null
            }
        }
        // The two power windows can finish a sample apart. Once either glove
        // resolves, consume its simultaneous partner before it becomes a second hit.
        val simultaneous = together && (a != null || b != null) &&
            a?.dash != true && b?.dash != true && a?.type != Punch.CHARGE && b?.type != Punch.CHARGE
        if (simultaneous) {
            if (a == null && l.contact?.part != null) a = l.takeContact(reach, false)
            if (b == null && r.contact?.part != null) b = r.takeContact(reach, false)
        }

        val lg = ordinary && l.idle && guarding(left)
        val rg = ordinary && r.idle && guarding(right)
        // Brief palm occlusion can maintain a measured guard but never initiate one.
        val cover = !sideShields && lg && rg && covering && (paired || previous.cover)
        // The rescue asks for one fist over the face. A fist on the nose
        // line is above the shield even though it names neither lateral lane.
        val leftGuard = if (sideShields) leftShield.read(left, reach, handScale, l.idle && !leftReset)
            else if (left?.repeated == true && !left.overKey) previous.leftGuard
            else lg && left != null && (!left.held || previous.leftGuard) &&
                (if (rescueGuard) !left.reacquired && left.x < .158f * handScale else left.x < -.055f * handScale)
        val rightGuard = if (sideShields) rightShield.read(right, reach, handScale, r.idle && !rightReset)
            else if (right?.repeated == true && !right.overKey) previous.rightGuard
            else rg && right != null && (!right.held || previous.rightGuard) &&
                (if (rescueGuard) !right.reacquired && right.x > -.158f * handScale else right.x > .055f * handScale)

        // A glove starting a charged arc still owns the release. A brief turn
        // between the drive and the lift must not hand power to the other fist.
        val lp = leftPocket && l.idle && !r.hasRelease || !allowStrike && charging === l
        val rp = rightPocket && r.idle && !l.hasRelease || !allowStrike && charging === r
        if ((charging === l && !lp) || (charging === r && !rp)) charging = null
        if (charging == null) {
            charging = when {
                lp && rp -> if (checkNotNull(left).headDistance2 <= checkNotNull(right).headDistance2) l else r
                lp -> l
                rp -> r
                else -> null
            }
        }
        val chargeTime = if (finishing) .3f else .6f
        l.accumulate(charging === l, pauseLeft || !leftPocket || left?.measured != true, leftDt / chargeTime)
        r.accumulate(charging === r, pauseRight || !rightPocket || right?.measured != true, rightDt / chargeTime)
        fun state(arm: Arm, p: HandPoint?, inside: Boolean) = when {
            p == null -> "missing"
            !canCharge -> "disabled"
            p.overKey -> "blocked"
            p.held -> "held"
            p.repeated -> "repeated"
            !p.closed -> if (p.openPalm) "open" else "uncertain"
            arm.releasing -> "releasing"
            !allowStrike || p.reacquired || !arm.idle -> "busy"
            !inside -> "outside"
            charging !== arm -> if (charging != null) "other" else "ready"
            arm.charge >= .999f -> "full"
            arm.charge > 0f -> "charging"
            else -> "ready"
        }
        leftChargeState = state(l, left, leftZone)
        rightChargeState = state(r, right, rightZone)

        fun record(hit: Strike): Strike {
            val straight = ordinary && !hit.dash && hit.motionType.isStraight
            series = if (!straight) 0 else if (lastLeft != hit.left && lastPunch < .36f) series + 1 else 1
            lastPunch = 0f
            lastLeft = hit.left
            return if (series >= 3 && hit.type != Punch.CHARGE) hit.copy(type = Punch.RAPID) else hit
        }
        // Power sampling can finish two staggered jabs on the same frame. Merge only
        // when both first touched on the same real hand sample.
        val punches = when {
            a != null && b != null && simultaneous -> {
                series = 0
                listOf(a.pairedWith(b))
            }
            a != null && b != null -> if (l.contactSample <= r.contactSample)
                listOf(record(a), record(b)) else listOf(record(b), record(a))
            a != null -> listOf(record(a))
            b != null -> listOf(record(b))
            else -> emptyList()
        }
        val strike = punches.firstOrNull()
        if (trial && strike != null) {
            feedback = fit.sample(punches.firstOrNull { it.left == fit.trialLeft } ?: strike, reach).orEmpty()
        } else if (ordinary && strike != null) {
            // Distinct punches may finish together. Do not call a successful
            // contact a miss just because the other hand was processed first.
            val shown = punches.firstOrNull { it.part != null && it.guardAtContact != true }
                ?: punches.firstOrNull { it.part != null } ?: strike
            val hand = if (shown.left) left else right
            if (hand != null && hand.measured && !hand.overKey && !hand.reacquired) {
                val arm = if (shown.left) l else r
                arm.describe(shown, reach, !allowCharge)
            }
            if (adapt && strike.part != null && !strike.dash && punches.size == 1 &&
                strike.type != Punch.CHARGE && strike.type != Punch.DOUBLE && strike.type != Punch.RAPID &&
                series < 2 && (if (strike.left) left else right)?.measured == true &&
                (if (strike.left) leftDt else rightDt) < .065f)
                fit.observe(strike.left, strike.speed, strike.travel / reach)
        } else if (ordinary && allowStrike && !reactNow && !cover) {
            when (sampleNumber) {
                l.shortReturnSample -> hint("快拳 · 左手再收一点", 3)
                r.shortReturnSample -> hint("快拳 · 右手再收一点", 3)
            }
        }
        return Controls(
            strikes = punches, leftGuard = leftGuard, rightGuard = rightGuard,
            tracked = lone?.held != true || visibleArm.bridging || punches.isNotEmpty() ||
                heldGuard && (leftGuard || rightGuard),
            cover = cover, duck = duck, lean = lean,
            pending = waitingForStroke(),
            finishingHand = finishingHand()
        ).also { previous = it }
    }

    /** Each visible side shield has its own short occlusion allowance. A
     * release is immediate. Cached poses never light a shield or renew it. */
    private class SideShield(private val sign: Int) {
        private var remaining = 0f
        val ready get() = remaining > 0f

        fun clear() { remaining = 0f }

        fun advance(p: HandPoint?, dt: Float) {
            if (!dt.isFinite() || dt <= 0f || p != null &&
                (p.overKey || p.openPalm || p.reacquired || !p.closed && !p.held)) clear()
            else remaining = max(0f, remaining - dt)
        }

        // The two shield centres are at +/-20 cm and 51% of arm's reach.
        // Include the approach from below to distinguish a lift from a hit.
        fun lane(p: HandPoint?, reach: Float, scale: Float) = p != null &&
            p.x * sign in (.10f * scale)..(.38f * scale) &&
            p.y <= .15f * scale && p.z in .045f..(reach * .71f)

        fun read(p: HandPoint?, reach: Float, scale: Float, idle: Boolean): Boolean {
            if (p == null || !p.measured) return ready
            val inner = if (ready) .11f else .12f
            val low = if (ready) -.195f else -.18f
            if (idle && p.closed && !p.overKey && !p.reacquired && lane(p, reach, scale) &&
                p.x * sign >= inner * scale && p.y >= low * scale) remaining = .075f
            else clear()
            return ready
        }
    }

    /** Each beat must move both fists in opposite directions over the same short interval. */
    private class AlternatingShake {
        // At the 5 ms minimum sample interval these buffers cover one 300 ms half-cycle.
        private val ysLeft = FloatArray(60)
        private val ysRight = FloatArray(60)
        private val time = FloatArray(60)
        private var cursor = 0
        private var count = 0
        private var clock = 0f
        private var last = 0

        fun reset() {
            count = 0
            clock = 0f
            last = 0
        }

        fun advance(l: HandPoint?, r: HandPoint?, dt: Float, scale: Float): Int {
            fun visible(p: HandPoint) = !p.held && p.closed && p.y in -.64f..0f &&
                p.z in .025f..(.64f * scale) && abs(p.x) <= .55f * scale
            if (l == null || r == null || !visible(l) || !visible(r)) {
                count = 0
                return 0
            }
            clock += dt
            val high = when {
                l.y - r.y > .082f * scale -> -1
                r.y - l.y > .082f * scale -> 1
                else -> 0
            }
            var pulse = 0
            if (high != 0 && high != last) {
                for (i in 1..count) {
                    val j = (cursor + time.size - i) % time.size
                    val age = clock - time[j]
                    if (age > .30f) break
                    val travel = max(.032f, .16f * age) * scale
                    if ((ysLeft[j] - l.y) * high >= travel && (r.y - ysRight[j]) * high >= travel) {
                        pulse = high
                        last = high
                        count = 0
                        break
                    }
                }
            }
            ysLeft[cursor] = l.y
            ysRight[cursor] = r.y
            time[cursor] = clock
            cursor = (cursor + 1) % time.size
            count = minOf(count + 1, time.size)
            return pulse
        }
    }

    private inner class Arm(val isLeft: Boolean) {
        var charge = 0f
            private set
        private var prev: HandPoint? = null
        // Keep a short, continuous lead-in without committing a glove to an attack.
        private var onset: HandPoint? = null
        private var onsetAge = 0f
        private var onsetPause = 0f
        private var onsetPeak = 0f
        private var onsetTarget: PunchTarget? = null
        private var onsetCharged = false
        private var atStart: HandPoint? = null
        private var atImpact: HandPoint? = null
        private var furthest: HandPoint? = null
        private var occluded = 0f
        private var repeatedTime = 0f
        private var aim: PunchTarget? = null
        private var peak = 0f
        private var priorSpeed = 0f
        private var quietTime = 0f
        private var tangentWeight = 0f
        private var depthWeight = 1f
        private var impactMotion: Punch? = null
        private val upperImpact get() = impactMotion == Punch.UPPER
        private var turnStart: HandPoint? = null
        private var turnSteps = 0
        private var liftStart: HandPoint? = null
        private var elapsed = 0f
        private var charged = false
        private var gate = PowerGate()
        private var contactAge = 0f
        private var approachDepth = 0f
        var contactSample = 0L
            private set
        var contact: Strike? = null
            private set
        private var recovery = 0f
        private var returnPoint: HandPoint? = null
        private var returnTime = 0f
        var shortReturnSample = -1L
            private set
        private var missDistance = Float.POSITIVE_INFINITY
        private var missHint = ""
        val returning get() = atImpact != null
        val active get() = atStart != null
        val idle get() = !active && atImpact == null
        val hasPose get() = prev != null || charge > 0f || returning
        val hasRelease get() = active && charged || onset != null && onsetCharged
        val releasing get() = active && charged || onset != null && onsetCharged && charge < .999f
        val bridging get() = occluded > 0f

        fun canBridge(): Boolean {
            val start = atStart ?: onset ?: return false
            val last = prev ?: return false
            val speed = if (active) priorSpeed else onsetPeak
            if (contact != null || speed < .7f) return false
            val inward = if (isLeft) last.x - start.x else start.x - last.x
            val arcLead = if (speed >= 1.2f) .025f else .065f
            return (last.z - start.z >= .032f || max(inward, last.y - start.y) >= arcLead) &&
                last.movedFrom(start)
        }

        private fun continuesStroke(p: HandPoint, dt: Float): Boolean {
            val start = atStart ?: onset ?: return false
            val last = prev ?: return false
            val speed = if (active) priorSpeed else onsetPeak
            val travel = p.distanceTo(last)
            if (!p.closed || !p.measured || p.overKey || p.reacquired || travel < .002f ||
                !p.movedFrom(last)) return false
            val along = (p.x - last.x) * (last.x - start.x) + (p.y - last.y) * (last.y - start.y) +
                (p.z - last.z) * (last.z - start.z)
            val scale = travel * last.distanceTo(start)
            if (p.z >= last.z - .008f && travel <= minOf(.15f, dt * speed * 1.7f) &&
                along >= .25f * scale) return true
            // A short occlusion near the edge of view can hide the middle
            // of an arc. Require the same measured direction on both sides.
            if (along < .60f * scale || p.z < last.z - .030f ||
                travel > minOf(.24f, dt * speed * 2.3f)) return false
            return tangent(last, start, Punch.HOOK) >= .025f &&
                tangent(p, last, Punch.HOOK) >= .6f * travel && p.movedAcross(last) ||
                last.y - start.y >= .025f && p.y - last.y >= .6f * travel && p.liftedFrom(last)
        }

        fun describe(hit: Strike, reach: Float, heavyLesson: Boolean) {
            when {
                hit.part == null -> hint(missHint.ifEmpty { "挥空 · 对准奶蛙再打" }, 3)
                hit.guardAtContact == true -> hint(if (hit.heavy) "重拳压架 · 换个部位" else "被挡 · 换个部位", 1)
                hit.dash -> hint(if (hit.heavy) "追击重拳命中" else "直拳追击命中")
                hit.type == Punch.CHARGE -> hint("蓄力重拳", 2)
                !heavyLesson && (hit.type == Punch.HOOK || hit.type == Punch.UPPER) -> {
                    val side = if (isLeft) "左" else "右"
                    val result = if (hit.heavy) "重击" else "命中"
                    hint("$side${hit.type.label}$result", 2)
                }
                hit.heavy -> hint(if (hit.type == Punch.DOUBLE) "双拳重击" else "自然重拳", 2)
                !heavyLesson && hit.type == Punch.DOUBLE -> hint("双拳同出")
                !heavyLesson && (hit.type == Punch.RAPID || series >= 2) -> hint("快拳 · 打完就收", 2)
                else -> {
                    // Compare the two measurements to this hand's locked gate,
                    // before the next adaptation. Show only the larger shortfall.
                    val distance = hit.travel / (gate.stroke * reach)
                    val speed = hit.speed / gate.speed
                    when {
                        distance < 1f && distance <= speed -> hint("普通拳 · 先把拳收近", 1)
                        speed < 1f -> hint("普通拳 · 出拳再快些", 1)
                        else -> hint("普通拳")
                    }
                }
            }
        }

        // Keep the closest observed point of an off-target sweep. Only a
        // confirmed miss uses this advice. Later contact supersedes it.
        private fun noteMiss(target: PunchTarget, p: HandPoint) {
            if (missDistance == 0f) return
            // Contact already failed. Removing only the depth limit isolates a
            // retreat from a lateral miss without telling the player to step in.
            if (target.zone(p, Float.MAX_VALUE, false) != null) {
                missDistance = 0f
                missHint = "挥空 · 等它靠近"
                return
            }
            for (part in Part.entries) {
                val mark = target.skin?.get(part.ordinal)
                val dx = p.x - (mark?.x ?: part.xFor(target.form) * target.size)
                val dy = p.y - (mark?.y ?: target.chestY + part.yFor(target.form) * target.size)
                val distance = dx * dx + dy * dy
                if (distance >= missDistance) continue
                missDistance = distance
                missHint = when {
                    abs(dx) > abs(dy) -> if (dx > 0f) "挥空 · 拳往左一点" else "挥空 · 拳往右一点"
                    dy > 0f -> "挥空 · 拳头压低一点"
                    else -> "挥空 · 拳头抬高一点"
                }
            }
        }

        // A short return needs a measured pull followed by a distinct drive
        // while still locked. Holding at extension and ordinary jitter stay silent.
        private fun watchReturn(impact: HandPoint, p: HandPoint) {
            if (recovery > .36f || !p.measured || !p.closed || p.overKey || p.reacquired) {
                returnPoint = null
                return
            }
            val low = returnPoint
            val back = impact.z - p.z
            if (back >= .018f && back >= .8f * p.distanceTo(impact) &&
                (low == null || p.z < low.z) && p.movedFrom(impact, .55f, alongDepth = true)) {
                returnPoint = p
                returnTime = recovery
            } else if (low != null && p.z > impact.z + .005f) {
                val drive = p.z - low.z
                if (drive >= .028f && drive >= .82f * p.distanceTo(low) &&
                    drive >= recovery - returnTime && p.movedFrom(low, .55f, alongDepth = true))
                    shortReturnSample = sampleNumber
                returnPoint = null
            }
        }

        // Repeated is a timeline marker. Only the next actual sample consumes
        // its elapsed time, so a slow provider cannot accelerate the other arm.
        fun intervalFor(p: HandPoint?, dt: Float, trackStroke: Boolean): Float {
            if (p?.repeated == true && !p.held && !p.overKey) {
                repeatedTime += dt
                return 0f
            }
            val elapsed = dt + repeatedTime
            repeatedTime = 0f
            // Motion expires palms after 80 ms. With mixed input the other
            // provider can keep the shared timeline alive past this deadline.
            if (p?.reacquired == true || elapsed + occluded >= .080f) {
                clear()
                if (trackStroke && p != null && p.measured && p.closed && !p.overKey) prev = p
                return 0f
            }
            return elapsed
        }

        /** Permit only a stroke already aimed before the bell. A measured first step
         * may straddle the bell without having reached the 18 mm commitment distance. */
        fun pending(barrage: Boolean, sampleAge: Float): Boolean {
            val locked = (if (active) aim else onsetTarget) ?: return false
            if (barrage) {
                if (locked.ring == null || locked.index < 0) return false
            } else if (locked.movingSpot == null || !(if (active) charged else onsetCharged)) return false
            val unseen = occluded + repeatedTime + sampleAge
            val start = atStart ?: onset ?: return false
            val point = prev ?: return false
            if (!point.movedFrom(start)) return false
            val forward = point.z - start.z
            if (active) return elapsed + unseen <= (if (barrage) .225f else .33f) &&
                (!barrage || forward >= .004f)
            if (!barrage) return onsetAge + unseen < .20f && forward >= .045f
            return onsetAge + unseen < .075f && forward >= .004f &&
                forward >= .5f * point.distanceTo(start)
        }

        // Only an already committed release may own the timeout.
        // A stationary charged guard or a stale cached glove is still automatic.
        fun releasedFinish(age: Float): Boolean {
            val start = atStart ?: return false
            val hand = prev ?: return false
            return charged && elapsed + age + repeatedTime <= .33f && occluded == 0f &&
                age + repeatedTime <= .035f && priorSpeed >= .45f && hand.movedFrom(start) &&
                (hand.z - start.z >= .032f || hand.distanceTo(start) >= .065f)
        }

        fun accumulate(owner: Boolean, held: Boolean, increment: Float) {
            if (!owner) charge = 0f
            else if (!held) charge = (charge + increment).coerceAtMost(1f)
        }

        fun pauseGrip() {
            // Keep only the earned time. A newly confirmed fist establishes
            // its own trajectory instead of striking across an uncertain pose.
            val saved = charge
            clear()
            charge = saved
        }

        fun rest(p: HandPoint?, baseline: Boolean = false, fresh: Boolean = true) {
            val saved = if (p != null && p.closed && !p.overKey) charge else 0f
            // A fresh, reacquired fist is the first point of a *new* path.
            // Nothing before the gap can supply speed, direction, or travel.
            val origin = when {
                !baseline || p == null || !p.closed || p.held || p.overKey -> null
                fresh && p.measured -> p
                p.reacquired -> null
                else -> prev
            }
            val clock = repeatedTime
            clear()
            repeatedTime = clock
            charge = saved
            prev = origin
        }

        fun clear() {
            prev = null
            onset = null
            onsetTarget = null
            atStart = null
            atImpact = null
            furthest = null
            occluded = 0f
            quietTime = 0f
            impactMotion = null
            turnStart = null
            turnSteps = 0
            liftStart = null
            repeatedTime = 0f
            aim = null
            contact = null
            charge = 0f
            recovery = 0f
            returnPoint = null
            shortReturnSample = -1L
        }

        fun takeContact(reach: Float, barrage: Boolean): Strike? {
            val hit = contact ?: return null
            contact = null
            atStart = null
            impactMotion = hit.motionType
            quietTime = 0f
            // The first retraction may already be in the power window.
            val point = prev
            atImpact = furthest?.takeUnless { point != null && withdrew(it, point, reach, barrage) }
            recovery = 0f
            returnPoint = null
            if (point != null) atImpact?.let { watchReturn(it, point) }
            return if (hit.part != null && contactAge > 0f)
                hit.copy(contactDelay = contactAge.coerceAtMost(.060f)) else hit
        }

        private fun recover(p: HandPoint, dt: Float, speed: Float, reach: Float, barrage: Boolean) {
            val impact = atImpact ?: return
            recovery += dt
            quietTime = if (speed < .38f) quietTime + dt else 0f
            // Resting partway through an extension is not a new jab. A small
            // return is enough only after the glove has settled close to the body.
            val relaxed = recovery > .17f && speed < .38f && p.z < reach * .62f &&
                impact.z - p.z >= .018f && p.movedFrom(impact, .32f, alongDepth = true)
            val arcReturn = tangent(p, impact, impactMotion)
            val hook = impactMotion == Punch.HOOK
            val settled = (upperImpact && arcReturn < -.17f * reach || hook && arcReturn <= -.12f * reach) &&
                quietTime >= .035f && p.movedFrom(impact)
            if (withdrew(impact, p, reach, barrage) || relaxed || settled) atImpact = null
            else {
                watchReturn(impact, p)
                if (p.z > impact.z && arcReturn >= -.018f && p.movedFrom(impact, .25f, alongDepth = true) ||
                    p.z >= impact.z - (if (hook) .025f else .008f) && arcReturn > .005f &&
                    p.movedFrom(impact, .4f)) atImpact = p
            }
        }

        private fun tangent(p: HandPoint, origin: HandPoint, motion: Punch?) = when (motion) {
            Punch.UPPER -> p.y - origin.y
            Punch.HOOK -> if (isLeft) p.x - origin.x else origin.x - p.x
            else -> 0f
        }

        // Bent elbows travel mostly sideways. Only accept a compact hook when
        // the glove starts outside, drives inward and stays roughly level.
        private fun sideSweep(start: HandPoint, p: HandPoint, reach: Float, seconds: Float): Boolean {
            val across = tangent(p, start, Punch.HOOK)
            val outside = if (isLeft) -start.x else start.x
            val forward = p.z - start.z
            val height = p.y - start.y
            // Re-entry can be near the midline. A clipped swing there still
            // has to move inward at speed, well out in front of the player.
            if (outside < .055f && (outside < .012f || p.z < reach * .56f ||
                    across < 1.35f * seconds)) return false
            // Keep downward body hooks on the deeper contact plane. Scoring
            // them this early would grab the near flank on the way to the belly.
            if (!visibleArc(reach, across, seconds) ||
                across < .78f * seconds || forward < -.50f * across || forward > 1.40f * across ||
                height < -.45f * across || height > .95f * across) return false
            return p.z >= reach * .425f && p.movedAcross(start)
        }

        // A compact uppercut can travel almost vertically, without first pushing
        // forward. A lift beside the face with no inward/forward drive is still a guard.
        private fun upperSweep(start: HandPoint, p: HandPoint, reach: Float, seconds: Float): Boolean {
            val rise = p.y - start.y
            val forward = p.z - start.z
            if (!visibleArc(reach, rise, seconds) || rise < .78f * seconds || p.z < reach * .445f ||
                forward < -.45f * rise || forward > .85f * rise || abs(p.x - start.x) >= rise ||
                !p.liftedFrom(start)) return false
            val scale = (reach / .58f).coerceIn(.74f, 1.28f)
            if (p.z >= reach * .68f) return true
            return start.y <= -.24f * scale && (abs(p.x) <= .14f * scale ||
                forward >= .014f || tangent(p, start, Punch.HOOK) >= .026f) ||
                start.y <= -.18f * scale && abs(p.x) <= .10f * scale &&
                p.z >= reach * .55f && rise >= seconds * 1.35f
        }

        // An outward wind-up offsets inward travel and a dip offsets lift.
        // Keep only the continuous, tangential part of the measured turn.
        // Constant small drift on a straight has no such segment.
        private fun observeTurn(old: HandPoint, p: HandPoint, dt: Float, distance: Float) {
            if (!active && onset == null) {
                turnStart = null
                liftStart = null
            }
            val step = tangent(p, old, Punch.HOOK)
            val rise = p.y - old.y
            val depth = abs(p.z - old.z)
            val minimum = max(.003f, .55f * dt)
            if (step >= minimum && step >= .82f * max(depth, abs(rise))) {
                if (turnStart == null) {
                    turnStart = old
                    turnSteps = 0
                }
                turnSteps++
            } else if (distance > .004f || dt > .018f) turnStart = null
            if (rise >= minimum && rise >= .82f * max(depth, abs(step))) {
                if (liftStart == null) liftStart = old
            } else if (distance > .004f || dt > .018f) liftStart = null
        }

        private fun curvesIn(start: HandPoint, p: HandPoint, across: Float, dz: Float): Boolean {
            val turn = turnStart ?: return false
            if (turn.z - start.z < .04f || p.z < turn.z - .018f) return false
            val end = tangent(p, turn, Punch.HOOK)
            val outside = if (isLeft) -turn.x else turn.x
            val clear = outside >= .085f && end >= .055f
            val gradual = abs(start.x) >= .11f && across >= dz * .34f &&
                end >= (if (turnSteps >= 2) .042f else .055f)
            return (clear || gradual) && p.movedAcross(turn)
        }

        private fun curvesUp(start: HandPoint, p: HandPoint): Boolean {
            val turn = liftStart ?: return false
            return turn.z - start.z >= .04f && p.z >= turn.z - .018f &&
                turn.y <= -.18f && p.y - turn.y >= .055f && p.liftedFrom(turn)
        }

        // A short pull by itself cannot unlock the glove. Require the next
        // measured drive to pass the old peak and start it at the actual low
        // point, preserving the first centimetres of a compact follow-up.
        private fun resumedDrive(p: HandPoint, old: HandPoint, dt: Float, reach: Float, target: PunchTarget): Boolean {
            val impact = atImpact ?: return false
            // The descent after an uppercut is recovery. A second lift or an
            // independent inward drive can start at the actual turning point.
            if (upperImpact || impactMotion == Punch.HOOK) {
                val resetDistance = (reach * .064f).coerceIn(.036f, .045f)
                val lowered = upperImpact && impact.y - old.y >= resetDistance && impact.liftedFrom(old)
                val resetSide = tangent(impact, old, Punch.HOOK) >= resetDistance && impact.movedAcross(old)
                val inward = tangent(p, old, Punch.HOOK)
                val rise = p.y - old.y
                val threshold = max(.008f, .78f * dt)
                val newHook = (lowered || resetSide || upperImpact && quietTime >= .035f && recovery >= .06f) &&
                    inward >= threshold && inward >= .75f * abs(rise) && p.z >= reach * .455f &&
                    p.movedAcross(old)
                if ((newHook || lowered && rise >= threshold) && p.movedFrom(old)) {
                    atImpact = null
                    returnPoint = null
                    return true
                }
            }
            val low = returnPoint ?: return false
            val drive = p.z - low.z
            val duration = recovery + dt - returnTime
            if (duration !in .005f.. .095f || impact.z - low.z < (reach * .046f).coerceIn(.026f, .035f) ||
                p.z - impact.z < .008f || p.z <= old.z || drive < duration * 1.30f ||
                drive < .87f * p.distanceTo(low) || !p.movedFrom(low, .65f, alongDepth = true)) return false
            atImpact = null
            returnPoint = null
            onset = low
            onsetAge = max(0f, duration - dt)
            onsetPeak = drive / duration
            onsetPause = 0f
            onsetCharged = false
            onsetTarget = target
            return true
        }

        fun move(
            p: HandPoint?, interval: Float, reach: Float, target: PunchTarget,
            barrage: Boolean, finishing: Boolean, practice: Follow, trial: Boolean,
            profile: PowerGate, canChase: Boolean, reactNow: Boolean, finishOnly: Boolean,
            covering: Boolean, inPocket: Boolean, rapid: Boolean, guardLane: Boolean,
            heavyLesson: Boolean, sideLane: Boolean, arcCue: Punch?
        ): Strike? {
            if (interval == 0f) return null
            if (p == null || finishOnly && practice == Follow.SEQUENCE) {
                clear()
                return null
            }
            if (p.held && !p.overKey) {
                // Settle a measured contact at its known power. A cached pose
                // cannot start a punch or add a single centimetre to its travel.
                val hit = takeContact(reach, barrage)
                if (p.closed && !trial && occluded + interval <= .048f && canBridge()) {
                    occluded += interval
                    return null
                }
                val lock = atImpact
                val motion = impactMotion
                rest(p)
                atImpact = lock
                impactMotion = motion
                return hit
            }
            val dt = interval + occluded
            if (occluded > 0f) {
                // Only a previously committed, forward-moving stroke can bridge
                // a short gap. A jump or reversal establishes a new baseline.
                occluded = 0f
                if (!continuesStroke(p, dt)) {
                    clear()
                    if (p.closed && !p.overKey) prev = p
                    return null
                }
            }
            val velocityDt = max(dt, .005f)
            if (p.overKey || !p.closed) {
                // Opening a fist cancels charge, but cannot re-arm a glove in
                // mid-extension. Credit a real withdrawal even while it is open.
                val hit = contact
                val lock = atImpact ?: if (hit != null) furthest else null
                val motion = hit?.motionType ?: impactMotion
                val recovered = recovery
                val old = prev
                clear()
                if (lock != null) {
                    atImpact = lock
                    impactMotion = motion
                    recovery = if (hit == null) recovered else 0f
                    if (p.measured) {
                        recover(p, dt, p.distanceTo(old ?: lock) / velocityDt, reach, barrage)
                        if (atImpact != null) prev = p
                    }
                }
                return if (p.overKey) null else hit
            }
            val closedWindow = finishOnly || barrage && (target.ring == null || target.index < 0)
            val timedTarget = barrage || practice == Follow.TARGET
            // Each glove qualifies separately. A late blow cannot borrow the other
            // glove's remaining flight time to start a fresh attack.
            if (closedWindow && timedTarget && !pending(barrage, dt)) {
                clear()
                return null
            }
            if (barrage && !closedWindow) {
                if (active) aim = aim?.trackGaze(target)
                else if (onset != null) onsetTarget = onsetTarget?.trackGaze(target)
            }
            val old = prev
            prev = p
            if (old == null) {
                // The first measured pose can confirm a return, never a hit.
                if (atImpact != null) recover(p, dt, Float.POSITIVE_INFINITY, reach, barrage)
                return null
            }
            val distance = p.distanceTo(old)
            val freeStroke = !trial && !finishing && !barrage &&
                (practice == Follow.NONE || practice == Follow.SEQUENCE)
            val sampledSpeed = distance / velocityDt
            // The extra allowance is only for fast arcs, not a straight
            // or a glove resetting from one rapid-fire marker to the next.
            val fastArc = freeStroke && max(p.y - old.y, tangent(p, old, Punch.HOOK)) >= .38f * distance
            if (!plausibleGloveStep(distance, dt) || dt >= .12f ||
                !fastArc && (sampledSpeed > 12f || distance > .34f)) {
                val retained = if (inPocket && dt < .12f) charge else 0f
                val lock = if (dt < .12f) atImpact else null
                clear()
                atImpact = lock
                prev = p
                charge = retained
                return null
            }
            val speed = minOf(12f, sampledSpeed)
            if (atImpact != null && (!freeStroke || !resumedDrive(p, old, dt, reach, target))) {
                recover(p, dt, speed, reach, barrage)
                return null
            }
            // Lifting and spreading to the two shield positions often adds
            // a few centimetres of depth. Keep the actual arrival as the
            // starting point for a subsequent forward counter.
            if (sideLane && contact == null) {
                val start = atStart ?: onset ?: old
                val outward = if (isLeft) start.x - p.x else p.x - start.x
                val lift = max(p.y - start.y, outward)
                if (lift >= .008f && lift >= p.z - start.z && outward >= -.045f &&
                    p.y >= old.y - .008f) {
                    if (hasRelease) charge = 1f
                    atStart = null
                    onset = null
                    turnStart = null
                    liftStart = null
                    return null
                }
            }
            val vz = (p.z - old.z) / velocityDt
            // The padded body boundary must not require a longer push than
            // the next quick jab actually needs for a measured hit.
            val quickTravel = if (rapid || barrage) (reach * .09f).coerceIn(.050f, .068f)
                else (reach * .11f).coerceIn(.058f, .080f)
            // Head motion between two valid glove samples cannot supply the
            // peak speed needed to promote an ordinary punch to a heavy one.
            val handSpeed = if (p.movedFrom(old, .30f)) speed else 0f
            // A hook or uppercut may turn in place between its forward and
            // tangential sections. A flat or duplicated depth is not a return.
            val hardPull = old.z - p.z >= .012f && old.z - p.z >= .70f * distance
            if (active && contact == null && inPocket && hardPull) {
                if (charged) charge = 1f
                atStart = null
            }
            observeTurn(old, p, velocityDt, distance)
            if (!active) {
                val across = (if (isLeft) p.x - old.x else old.x - p.x) / velocityDt
                val tangentSpeed = max(across, (p.y - old.y) / velocityDt)
                val hookOrLift = p.z >= reach * (if (across > .70f) .425f else .445f) &&
                    tangentSpeed >= .75f && vz >= -max(.20f, .50f * tangentSpeed)
                if (onsetAge >= .20f) onset = null
                val lead = onset
                val full = charge >= .999f || lead != null && onsetCharged
                if (closedWindow && !timedTarget || finishing && !full) {
                    onset = null
                    return null
                }
                val advancing = speed >= (if (barrage) .55f else .67f) && (vz >= .42f || hookOrLift)
                if (!advancing) {
                    // A slow sample at the edge of cover can precede acceleration.
                    // Keep only a measured outward lead, never fire on this sample.
                    val crossing = charge >= .999f && !inPocket &&
                        p.z - old.z >= .001f && p.movedFrom(old, alongDepth = true)
                    val continuing = lead != null && (full || covering || rapid) &&
                        p.z >= old.z - .003f && p.z - lead.z >= .004f &&
                        p.movedFrom(lead, alongDepth = true)
                    // A full glove can ease out of a tight guard over several
                    // measured samples before accelerating. Do not carry it
                    // through a stop or a reversal beyond the pocket.
                    val easingOut = full && p.z - old.z >= .001f &&
                        p.movedFrom(old, alongDepth = true)
                    val betweenSamples = lead != null && onsetPeak >= .67f && distance <= .004f &&
                        onsetPause + dt <= .018f
                    val turning = full && lead != null && p.z >= lead.z - .015f && !hardPull
                    val pauseLimit = if (easingOut || turning) .12f else .033f
                    if ((!crossing && !continuing && !betweenSamples && !turning) ||
                        (if (lead == null) dt else onsetPause + dt) > pauseLimit) {
                        onset = null
                        return null
                    }
                }
                // Follow the first few centimetres even while both fists still cover the
                // face. A lift into cover and a shake inside the pocket remain defensive.
                if (lead == null) {
                    onset = old
                    onsetAge = 0f
                    onsetPause = 0f
                    onsetPeak = 0f
                    onsetTarget = target
                    onsetCharged = false
                }
                if (charge >= .999f) onsetCharged = true
                val start = checkNotNull(onset)
                onsetAge += dt
                if (!advancing) {
                    onsetPause += dt
                    return null
                }
                onsetPause = 0f
                onsetPeak = max(onsetPeak, handSpeed)
                val forward = p.z - start.z
                val sideways = if (isLeft) p.x - start.x else start.x - p.x
                val lift = p.y - start.y
                // Let a real punch angle down toward the belly. Lowering a
                // glove with a small forward drift never commits a stroke.
                if (max(forward, sideways) < -.65f * lift && lift < -.035f) return null
                val driving = forward >= (if (barrage) .018f else .032f)
                val swinging = hookOrLift && max(sideways, lift) >= .04f
                val lateralDrive = freeStroke &&
                    sideSweep(start, p, reach, onsetAge) && (!covering || forward >= .025f)
                val upwardDrive = freeStroke && !covering && upperSweep(start, p, reach, onsetAge)
                val risingFromLow = start.y <= -.34f * (reach / .58f).coerceIn(.74f, 1.28f) && lift >= .085f &&
                    (forward >= .014f || sideways >= .026f) && p.z >= reach * .54f
                if (guardLane && p.y > start.y && !driving && sideways < .045f &&
                    !risingFromLow && !upwardDrive && !lateralDrive) {
                    // Keep the hand available for a guard right up to the QTE.
                    // A subsequent straight should start at the lifted fist.
                    if (p.y >= -.155f * (reach / .58f).coerceIn(.74f, 1.28f)) onset = null
                    return null
                }
                if (covering && !lateralDrive && (forward < .045f || forward < max(abs(sideways), abs(lift)) * .7f)) {
                    if (lift > .04f && lift > forward * 1.5f) onset = null
                    return null
                }
                if (!driving && !swinging && !lateralDrive && !upwardDrive) return null
                if (!p.movedFrom(start)) {
                    onset = null
                    return null
                }
                // Keep the lead-in while moving between guard, chest and ribs. A clear
                // outward stroke may reach hit depth before leaving the padded boundary.
                if (inPocket) {
                    val downDrive = -lift >= (reach * .16f).coerceIn(.085f, .115f) &&
                        forward >= -.65f * lift && p.z >= reach * .54f &&
                        p.movedFrom(start, .55f, alongDepth = true)
                    val push = driving && forward >= minOf(quickTravel, (reach * .115f).coerceIn(.055f, .075f)) &&
                        p.z >= reach * .62f && forward >= .7f * max(abs(sideways), abs(lift))
                    val arc = swinging && !covering && p.z >= reach * .54f &&
                        max(sideways, lift) >= (reach * .16f).coerceIn(.085f, .115f) &&
                        (forward >= .014f || forward >= -.018f && (sideways >= lift ||
                            p.y > start.y && !guardLane))
                    if (!push && !arc && !downDrive && !lateralDrive && !upwardDrive) return null
                }
                atStart = start
                missHint = ""
                missDistance = Float.POSITIVE_INFINITY
                onset = null
                furthest = null
                aim = onsetTarget ?: target
                onsetTarget = null
                elapsed = onsetAge - dt
                peak = onsetPeak
                priorSpeed = 0f
                quietTime = 0f
                charged = onsetCharged
                gate = profile
            }
            elapsed += dt
            val approaching = !trial && contact != null && contact?.part == null
            if (contact == null || approaching) peak = max(peak, handSpeed)
            val increasing = handSpeed >= priorSpeed * .96f && handSpeed > .75f
            quietTime = if (handSpeed < .30f) quietTime + dt else 0f
            if (quietTime <= 0f || quietTime > .018f) priorSpeed = handSpeed
            val origin = checkNotNull(atStart)
            val dx = p.x - origin.x
            val dy = p.y - origin.y
            val dz = p.z - origin.z
            val travel = p.distanceTo(origin)
            val netAcross = if (p.movedAcross(origin)) (if (isLeft) dx else -dx) else 0f
            val netLift = if (dy > 0f && !p.liftedFrom(origin)) 0f else dy
            val turnedIn = freeStroke && curvesIn(origin, p, netAcross, dz)
            val turnedUp = freeStroke && curvesUp(origin, p)
            val across = if (turnedIn) max(netAcross, tangent(p, checkNotNull(turnStart), Punch.HOOK))
                else netAcross
            val lift = if (turnedUp) max(netLift, p.y - checkNotNull(liftStart).y) else netLift
            val arcTravel = (reach * .16f).coerceIn(.085f, .115f)
            val tangentTravel = max(across, dy)
            val arc = tangentTravel >= arcTravel
            val validDirection = (dy >= -.035f || max(across, dz) >= -.65f * dy) &&
                (across >= -.06f || max(dz, dy) >= -.80f * across)
            val sweep = freeStroke &&
                sideSweep(origin, p, reach, elapsed) && (!covering || dz >= .025f)
            val upper = freeStroke && !covering && upperSweep(origin, p, reach, elapsed)
            val drivingDown = -dy >= arcTravel && dz >= -.65f * dy &&
                p.movedFrom(origin, .55f, alongDepth = true)
            val lowStraight = freeStroke && drivingDown && dz >= elapsed * .72f
            val measuredArc = freeStroke && arc && dz >= -.018f && tangentTravel >= .60f * travel &&
                tangentTravel >= elapsed * .78f
            // A short jab needs measured forward travel and a clear direction. Neither
            // a stationary extended glove nor the turn of a wrist can re-trigger it.
            val jabSpeed = if (target.beamClash) .91f else 1.35f
            val shortJab = dz >= quickTravel && dz >= .84f * travel && dz >= jabSpeed * elapsed &&
                p.movedFrom(origin, .60f, alongDepth = true)
            val quick = freeStroke &&
                (shortJab || dz >= (reach * .125f).coerceIn(.06f, .085f)) &&
                dz >= .82f * travel && dz >= minOf(1.2f, jabSpeed) * elapsed
            val enough = validDirection && when {
                barrage -> shortJab || travel > (reach * .11f).coerceIn(.05f, .078f) && dz > reach * .055f
                quick || measuredArc || lowStraight || sweep || upper || turnedIn || turnedUp -> true
                charged -> travel > (reach * .14f).coerceIn(.065f, .10f) &&
                    (dz > reach * .09f || arc && dz >= -.035f)
                else -> travel > reach * .19f && (dz > reach * .115f || arc && dz >= -.035f)
            }
            val depth = if (approaching) approachDepth else reach * when {
                target.beamClash -> .35f
                barrage -> .39f
                sweep -> .425f
                upper -> .445f
                measuredArc || lowStraight || turnedIn || turnedUp -> .54f
                arc && !trial -> .565f
                quick -> if (rapid || practice == Follow.SEQUENCE) .65f else .68f
                else -> .70f
            }
            // Passing hit depth outside every zone is still a live sweep. Search
            // subsequent measured segments until first contact or retraction.
            // A stationary glove cannot wait for the opponent to move into it.
            if (approaching) {
                val far = checkNotNull(furthest)
                if (elapsed >= .33f || far.z - p.z >= .018f && p.movedFrom(far, .32f, alongDepth = true))
                    return takeContact(reach, barrage)
                if (!validDirection || handSpeed < .25f || p.z < depth || !p.movedFrom(origin)) return null
            }
            val oldContact = if (approaching) null else contact
            if (oldContact != null || approaching || enough && p.z >= depth && p.movedFrom(origin)) {
                // A falling uppercut or outward hook return can be a few mm farther
                // forward. Retain the actual arc peak during the power sample so
                // that this return still counts toward rearming the next stroke.
                val far = furthest
                if (far == null || oldContact == null || oldContact.motionType.isStraight) {
                    if (far == null || p.z > far.z) furthest = p
                } else if (tangent(p, far, oldContact.motionType) > 0f && p.movedFrom(far)) furthest = p
                val moving = practice == Follow.TARGET
                val hit = if (barrage || moving) checkNotNull(aim) else target
                val minArc = if (freeStroke) arcDistance(reach) else (reach * .12f).coerceIn(.060f, .085f)
                val outside = (if (isLeft) -origin.x else origin.x) >= .11f
                val hook = sweep || turnedIn || across >= minArc && p.movedAcross(origin) &&
                    (across > dz * .50f || outside && across >= dz * .45f && across >= elapsed * .80f)
                val pathType = when {
                    turnedUp && (!turnedIn || lift > across) -> Punch.UPPER
                    turnedIn -> Punch.HOOK
                    upper || lift >= minArc && lift > max(abs(dx), dz * .52f) -> Punch.UPPER
                    hook -> Punch.HOOK
                    isLeft -> Punch.JAB
                    else -> Punch.CROSS
                }
                val type = oldContact?.type ?: if (charged) Punch.CHARGE else pathType
                val thrust = oldContact?.dash ?: (canChase && pathType.isStraight &&
                    dz >= quickTravel && p.movedFrom(origin, .55f, alongDepth = true))
                // A diagonal belly strike or hook uses both its forward and
                // tangential travel. Lock that axis on contact so pulling back
                // or flicking the wrist afterwards cannot turn it into a heavy.
                val axis = oldContact?.motionType ?: pathType
                val lateral = when {
                    axis.isStraight && (drivingDown || oldContact != null && tangentWeight > 0f) -> -dy
                    axis == Punch.HOOK -> across
                    axis == Punch.UPPER -> lift
                    else -> 0f
                }
                if (oldContact == null) {
                    val forward = max(0f, dz)
                    val length = sqrt(forward * forward + lateral * lateral)
                    tangentWeight = if (length > .001f) lateral / length else 0f
                    depthWeight = if (length > .001f) forward / length else 1f
                }
                // Only continued forward travel can add power to a low straight.
                val directed = if (oldContact != null && axis.isStraight && tangentWeight > 0f && p.z <= old.z)
                    oldContact.travel else dz * depthWeight + lateral * tangentWeight
                val retreat = hardPull || oldContact != null && p.z < old.z - .008f
                val path = if (oldContact != null && (handSpeed == 0f || retreat)) oldContact.travel
                    else max(oldContact?.travel ?: 0f, directed)
                // A fast withdrawal (or wrist flick to the side) is not a heavy impact.
                if (oldContact != null && handSpeed > 0f && !retreat && directed > oldContact.travel)
                    peak = max(peak, (directed - oldContact.travel) / velocityDt)
                val first = oldContact ?: run {
                    var sideContact: Part? = null
                    val part = hit.contact(old, p, depth, reach, barrage || moving, thrust) { sideContact = it }
                    if (part == null && !trial && !barrage && !finishing && practice == Follow.NONE)
                        noteMiss(hit, p)
                    if (approaching && part == null) return null
                    contactSample = sampleNumber
                    val ring = if (barrage && hit.lookingAtRing && part != null &&
                        part == hit.ring) hit.index else -1
                    // A low guard can give a forward straight almost as much
                    // lift as extension. In a sequence keep both interpretations
                    // only if the hand drives forward through contact.
                    val alternate = if (!freeStroke || thrust) null else
                        alternateArc(pathType, across, lift, dz, reach)
                            ?: Punch.CROSS.takeIf {
                                practice == Follow.SEQUENCE && !pathType.isStraight && !sweep &&
                                    dz >= (reach * .15f).coerceIn(.076f, .11f) &&
                                    dz >= (if (pathType == Punch.UPPER) .67f else .80f) * travel &&
                                    dz >= .85f * elapsed &&
                                    p.y - old.y <= max(.025f, 1.25f * (p.z - old.z)) &&
                                    !turnedIn && !turnedUp &&
                                    p.movedFrom(origin, .65f, alongDepth = true)
                            }
                    Strike(type, part, isLeft, ring = ring, dash = thrust && part != null,
                        trajectory = if (charged) pathType else null,
                        alternate = alternate, dx = dx, dy = dy, dz = dz,
                        measuredLift = lift, measuredInward = across,
                        sideContact = sideContact,
                        guardAtContact = hit.guarded(part),
                        targetHit = moving && charged && hit.movingSpot != null && part != null,
                        mark = if (moving && part != null) hit.movingSpot?.worldPosition?.let {
                            Strike.Mark(it.x, it.y, it.z)
                        } else null)
                }
                val heavy = charged || !barrage && gate.matches(peak, path, reach)
                val alternate = if (oldContact != null && first.alternate == null && !retreat &&
                    !trial && !thrust && !barrage && !moving && !finishing && handSpeed > 0f &&
                    practice == Follow.NONE && directed >= oldContact.travel)
                    alternateArc(axis, across, lift, dz, reach) else first.alternate
                // Keep the first actual contact (including its guard and part).
                // A few milliseconds of continued travel may reveal the turn
                // that was just starting as the glove crossed the target.
                val guided = practice == Follow.SEQUENCE && (arcCue == Punch.UPPER || arcCue == Punch.HOOK)
                val extendingArc = oldContact != null && freeStroke && !retreat && !thrust &&
                    handSpeed >= .45f && p.movedFrom(old) &&
                    (practice != Follow.SEQUENCE || guided && contactAge + dt <= .0251f)
                val strike = first.copy(speed = peak, travel = path, heavy = heavy, alternate = alternate,
                    measuredLift = if (extendingArc && p.liftedFrom(old)) max(first.measuredLift, lift)
                        else first.measuredLift,
                    measuredInward = if (extendingArc && p.movedAcross(old)) max(first.measuredInward, across)
                        else first.measuredInward)
                contact = strike
                if (strike.part == null && !trial && !barrage && !finishing) {
                    approachDepth = depth
                    return null
                }
                // Preserve the first contact while a short, accelerating stroke is still extending.
                // No delayed samples cross a QTE, an assisted pursuit or a finishing punch.
                contactAge = if (oldContact == null) 0f else contactAge + dt
                // Only the named glove on a live arc prompt may wait. A
                // recognised stroke, a straight cue and the final ticks are
                // always immediate. A retreat closes the observation window.
                if (guided && !reactNow && !retreat && handSpeed >= 1.25f &&
                    contactAge + dt <= .0251f && strike.dz >= .07f &&
                    !strike.matchesArrow(arcCue)) return null
                val powerWindow = when {
                    rapid && quick -> .010f
                    rapid -> .016f
                    heavyLesson -> .060f
                    // Calibration and ordinary power sampling must see the same
                    // travel. A longer calibration window raises the gate unfairly.
                    else -> .028f
                }
                // In the natural-heavy lesson first contact can precede the
                // end of the stroke. Measure actual continued extension even
                // when the glove has already started to decelerate.
                val extending = heavyLesson && !rapid && handSpeed >= .45f &&
                    (oldContact == null || directed > oldContact.travel + .001f)
                val betweenSamples = oldContact != null && quietTime in 0f.. .017f && distance <= .004f &&
                    directed >= oldContact.travel - .003f
                if (!charged && !reactNow && !barrage && !moving && !retreat &&
                    practice == Follow.NONE && (!heavy || trial) && contactAge + .0001f < powerWindow &&
                    (betweenSamples || (increasing || extending) && directed >= path)) return null
                return takeContact(reach, barrage)
            }
            if (elapsed > (if (barrage) .225f else .33f) || dz < -.045f ||
                vz < -.7f && old.z - p.z >= .018f && !arc ||
                quietTime > (if (charged) .095f else .018f) && elapsed > .08f) {
                if (charged && inPocket) charge = 1f
                atStart = null
            }
            return null
        }

        private fun withdrew(peak: HandPoint, p: HandPoint, reach: Float, barrage: Boolean) =
            peak.z - p.z >= (reach * (if (barrage) .06f else .065f)).coerceIn(.035f, .06f) &&
                (impactMotion != Punch.HOOK || tangent(p, peak, impactMotion) <= .012f) &&
                p.movedFrom(peak, .32f, alongDepth = true) ||
                (barrage || !upperImpact) && p.z <= peak.z && peak.distanceTo(p) > .22f * reach &&
                    tangent(p, peak, impactMotion) <= 0f && p.movedFrom(peak, .32f)
    }
}
