package dev.naiquan

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import com.pico.spatial.ui.platform.HandController
import com.pico.spatial.ui.platform.HandControllerHapticType
import com.pico.spatial.ui.platform.LocalHandControllerHaptic
import com.pico.spatial.ui.platform.SpatialHandControllerHaptic
import java.lang.ref.WeakReference

/** Share the same rising edge with the sound and HUD. A stored charge is
 * still usable after a defensive prompt, but it is not a cue to punch during it. */
internal val Fight.chargeCueAllowed: Boolean
    get() = surge == null && !paused && !resuming && (phase == Phase.FINISH ||
        phase == Phase.FIGHT && canDefend && !canSkip && !rescue && flight <= 0f &&
        (level != 0 || lesson == 1 || lesson == 6) &&
        (follow == Follow.NONE || follow == Follow.TARGET && followReady) &&
        readRing == null)

/** Acquire the SDK service from the owning Stage. Never address the headset
 * vibrator or drive a controller that the player has put down. */
@Composable
internal fun BindGloveHaptics(motion: Motion) {
    val service = LocalHandControllerHaptic.current
    DisposableEffect(motion, service) {
        motion.haptics.service = service
        onDispose {
            if (motion.haptics.service === service) motion.haptics.service = null
        }
    }
}

internal class GloveHaptics {
    var service: SpatialHandControllerHaptic? = null
        set(value) {
            if (field !== value) reset()
            field = value
        }

    // Ascending priority. A damage cue must survive the player's simultaneous punch.
    private enum class Pulse(level: Int, frequency: Int, duration: Int) {
        // A crisp strike cue, a low sided hold and a softer bilateral sweep.
        CALL_HIT(78, 195, 10), CALL_EVADE(52, 112, 32),
        RETARGET(59, 82, 11), WINDOW(72, 189, 9), FIRST_RING(82, 135, 15),
        READY(122, 181, 28), GRAZE(78, 166, 9),
        EVADE(94, 166, 15), HIT(108, 135, 14), PRESS(116, 107, 16), HEAVY(152, 84, 24),
        ON_TARGET(148, 134, 22), PRECISE(156, 178, 23), GUARD(122, 90, 18),
        PARRY(138, 197, 18), HURT(126, 54, 29), BREAK(173, 65, 34);

        val type = HandControllerHapticType.custom(level, frequency, duration)
        val warning get() = ordinal <= WINDOW.ordinal
    }

    // One slot per controller. Keep the strongest pulse during the 42 ms motor
    // cooldown so a light tap cannot swallow a parry or a break one frame later.
    // Flush on the game thread only. Nothing can fire while paused or disconnected.
    private class Channel(private val hand: HandController, private val mask: Int) {
        private companion object {
            const val GAP_MS = 42L
            const val MAX_AGE_MS = 65L
        }

        private var next: Pulse? = null
        private var queuedAt = 0L
        private var sentAt = 0L

        fun reset() {
            next = null
            sentAt = 0L
        }

        fun clearWarning() {
            if (next?.warning == true) next = null
        }

        fun note(sides: Int, kind: Pulse, now: Long) {
            if (sides and mask == 0) return
            if (now - queuedAt in 0L..MAX_AGE_MS && (next?.ordinal ?: -1) > kind.ordinal) return
            next = kind
            queuedAt = now
        }

        fun send(output: SpatialHandControllerHaptic, active: Int, full: Int, now: Long) {
            if (active and mask == 0) return reset()
            val pulse = next ?: return
            if (now - queuedAt !in 0L..MAX_AGE_MS || pulse == Pulse.READY && (full and mask) == 0) {
                next = null
                return
            }
            if (sentAt != 0L && now - sentAt in 0L until GAP_MS) return
            next = null
            sentAt = now
            runCatching { output.feedback(pulse.type, hand) }
        }
    }

    private val left = Channel(HandController.Left, 1)
    private val right = Channel(HandController.Right, 2)
    private var owner: Fight? = null
    private var sampling = false
    private var now = 0L
    private var hit = 0
    private var blockId = 0
    private var hurtId = 0
    private var breakId = 0
    private var charged = 0
    private var wasRising = false
    private var lastContact = 0
    private var surgeHits = 0
    private var readSuccessId = 0
    private var readOwner: WeakReference<Fight>? = null
    private var calledId = -1
    private var correctedId = -1
    private var windowId = -1

    fun reset() {
        owner = null
        sampling = false
        left.reset()
        right.reset()
    }

    fun begin(f: Fight, full: Int) {
        if (service == null) return reset()
        if (owner !== f || sampling) reset()
        // A transient loss resets the motors, not the per-attack deduplication.
        if (readOwner?.get() !== f) {
            readOwner = WeakReference(f)
            // A drill may create its first ring in the last demonstration
            // frame, before sampling starts. Ignore stale calls on reconnect.
            calledId = if (f.readRemaining < .90f) f.readId else -1
            correctedId = -1
            windowId = if (f.qte <= f.perfectWindow) f.readId else -1
        }
        owner = f
        sampling = true
        now = SystemClock.uptimeMillis()
        hit = f.hitId
        blockId = f.playerBlockId
        hurtId = f.playerHurtId
        breakId = f.breakStartId
        readSuccessId = f.readSuccessId
        surgeHits = f.surge?.successes ?: 0
        charged = if (f.chargeCueAllowed) full else 0
        wasRising = f.barrageRising
        lastContact = 0
    }

    private fun note(sides: Int, kind: Pulse) {
        left.note(sides, kind, now)
        right.note(sides, kind, now)
    }

    private fun ringCue(f: Fight) {
        val ring = if (f.phase == Phase.FIGHT && f.canDefend && !f.resuming &&
            !f.canSkip && !f.domainRescue && f.qte > 0f) f.readRing else null
        // A blocked motor can still be holding the previous cue for up to
        // 42 ms. Do not play it after an interrupt or over the next attack.
        if (ring == null || calledId != f.readId) {
            left.clearWarning()
            right.clearWarning()
        }
        if (ring == null) return
        // Neither ring asks for a specific glove, even on a flank.
        val sides = 3
        if (calledId != f.readId) {
            calledId = f.readId
            if (f.qte > f.perfectWindow) note(sides, when (ring) {
                ReadRing.HIT -> Pulse.CALL_HIT
                ReadRing.EVADE -> Pulse.CALL_EVADE
            })
        }
        if (ring == ReadRing.HIT && correctedId != f.readId && f.readCorrection.isNotEmpty()) {
            correctedId = f.readId
            if (f.qte > f.perfectWindow) note(sides, Pulse.RETARGET)
        }
        // Red means attack now. Only a dodge has a timing tap.
        if (ring == ReadRing.EVADE && f.qte <= f.perfectWindow && windowId != f.readId) {
            windowId = f.readId
            // Once the pose is correct the next tap must be the actual result.
            if (!f.slippingNow) note(sides, Pulse.WINDOW)
        }
    }

    fun impact(f: Fight, side: Int) {
        if (!sampling || owner !== f || hit == f.hitId) return
        hit = f.hitId
        val partner = f.hitPartner
        lastContact = when {
            f.hitType == Punch.DOUBLE && partner == null -> 3
            side < 0 -> 1
            side > 0 -> 2
            f.punchLeft -> 1
            else -> 2
        }
        if (partner?.part != null) {
            val secondHand = if (partner.left) 1 else 2
            note(secondHand, when {
                partner.guardAtContact == true -> if (partner.heavy) Pulse.PRESS else Pulse.GRAZE
                partner.heavy -> Pulse.HEAVY
                else -> Pulse.HIT
            })
        }
        val heavy = f.hitPower >= 2 || f.hitType == Punch.CHARGE
        note(lastContact, when {
            f.hitArmor && f.armor == 0 -> Pulse.HEAVY
            f.hitBlocked && heavy -> Pulse.PRESS
            f.hitBlocked || f.hitArmor -> Pulse.GRAZE
            heavy -> Pulse.HEAVY
            else -> Pulse.HIT
        })
    }

    fun finish(f: Fight, active: Int, full: Int) {
        val output = service
        if (!sampling || owner !== f || output == null || active == 0 || f.paused || f.resuming) return reset()
        // The automatic finale borrows the previous striking hand for animation.
        if (f.phase == Phase.IMPACT && f.autoFinisher) return reset()
        if (f.hitId != hit) impact(f, if (f.punchLeft) -1 else 1)
        ringCue(f)
        f.surge?.let { move ->
            if (move.successes > surgeHits) when (move.kind) {
                TrailBoss.RIFT -> note(3, Pulse.EVADE)
                TrailBoss.ECHO -> note(if (move.lastHand < 0) 1 else 2, if (move.passed) Pulse.BREAK else Pulse.HIT)
                TrailBoss.ORBIT -> Unit // playerBlockId already pulses both hands.
            }
        }
        // The KO itself has a contact pulse. Only tap for the first playable
        // airborne target, never while it is rising or for each frame above.
        if (wasRising && !f.barrageRising && f.phase == Phase.BARRAGE && f.ring != null && f.barrageLeft > 0f)
            note(3, Pulse.FIRST_RING)
        if (f.playerBlockId != blockId)
            note(f.playerBlockHands, if (f.playerBlockPerfect) Pulse.PARRY else Pulse.GUARD)
        // Merge the success into the genuine contact on the same controller.
        // Keep the heavy accent for precise hits. A perfect defense, damage
        // or a break retains its higher-priority pulse.
        if (f.readSuccessId != readSuccessId) when (f.readSuccess) {
            ReadRing.HIT -> when {
                f.readPerfect && f.drill != "READ" -> note(lastContact, Pulse.PRECISE)
                f.hitPower < 3 && !f.hitArmor && !f.hitNova -> note(lastContact, Pulse.ON_TARGET)
                else -> Unit
            }
            ReadRing.EVADE -> note(3, if (f.readPerfect) Pulse.PARRY else Pulse.EVADE)
            null -> Unit
        }
        if (f.playerHurtId != hurtId) note(f.playerHurtHands, Pulse.HURT)
        // Fight stops processing strikes as soon as pendingFollow is set. Only
        // the final contact broke the stance, even if both hands landed this frame.
        if (f.breakStartId != breakId) note(lastContact, Pulse.BREAK)
        val ready = if (f.chargeCueAllowed) full else 0
        note(ready and charged.inv(), Pulse.READY)
        sampling = false
        val dispatch = SystemClock.uptimeMillis()
        left.send(output, active, ready, dispatch)
        right.send(output, active, ready, dispatch)
    }
}
