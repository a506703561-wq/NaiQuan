package dev.naiquan

import kotlin.math.abs

// Hand and path come from the gesture. Use the same live strike target for
// the glove animation and combat. The fight still judges timing, guard,
// range, charge, hand and trajectory independently.
internal val Fight.swipeTarget: Part?
    get() {
        if (canDash) return null // Only a dash straight can catch a retreat.
        if (surge?.kind == TrailBoss.ECHO) return Part.CHEST
        readPart?.let { return it }
        ring?.let { return it }
        opening?.let { return it }
        if (level == 0 && drill.isEmpty()) {
            if (lesson == 5) return Part.HEAD
            if (lesson == 6) return Part.BELLY
        }
        if (drill == "GUARD") return Part.BELLY
        return comboAim ?: weakPhaseTarget ?: armorPart ?: weak ?:
            if (blocks(Part.HEAD)) Part.BELLY else Part.HEAD
    }

/**
 * One instance per active bout. Keys describe the current pose. Each input event
 * describes a single stroke, including a click between two display frames.
 * No auto-repeat or selection of a "correct" glove based on the current cue.
 */
internal class PcControls {
    private var previous = ""
    private var lastLeft = false
    private var sincePunch = 1f
    private var straights = 0

    /** L:heldMs:rise:part[:dx]. Both deltas are in pixels at a 1080-high viewport.
     * Positive rise is up, positive dx is right. An empty part misses on straight punches. */
    private fun strike(f: Fight, event: String, aim: String): Strike? {
        val fields = event.split(':', limit = 5)
        val left = when (fields[0]) {
            "L" -> true
            "R" -> false
            else -> return null
        }
        val held = fields.getOrNull(1)?.toFloatOrNull()?.takeIf { it.isFinite() && it >= 0f }
            ?: return null
        val rise = fields.getOrNull(2)?.toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
        val dx = fields.getOrElse(4) { "0" }.toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
        val inward = if (left) dx else -dx
        // Match ui/gesture.js. An upward diagonal wins a tie. Outward drags
        // and stationary presses cannot stand in for a hook.
        val move = when {
            rise >= 24f && rise >= abs(dx) -> Punch.UPPER
            inward >= 24f && inward > abs(rise) -> Punch.HOOK
            left -> Punch.JAB
            else -> Punch.CROSS
        }
        val part = if (move.isStraight) {
            val target = fields.getOrElse(3) { aim }
            Part.entries.firstOrNull { it.name == target }
        } else f.swipeTarget
        val ringHit = part != null && part == f.ring
        // An optional pre-charge adds power without changing swipe recognition.
        val charged = held >= 300f
        return Strike(
            type = if (charged) Punch.CHARGE else move,
            part = part,
            left = left,
            heavy = charged || !move.isStraight,
            ring = if (ringHit) f.ringIndex else -1,
            targetHit = ringHit && f.follow == Follow.TARGET && f.followReady,
            dash = f.canDash && part != null && move.isStraight,
            guardAtContact = part?.let(f::blocks),
            trajectory = if (charged) move else null
        )
    }

    private fun strikes(f: Fight, keys: String, aim: String, events: List<String>): List<Strike> {
        if (events.isEmpty() || f.resuming || f.canSkip || f.stiff > 0f || f.stun > 0f ||
            f.rescue || f.flight > 0f || f.barrageRising || f.rushComplete ||
            f.transforming && f.level == 21 || f.follow != Follow.NONE && !f.followReady ||
            f.phase !in livePhases || 'T' in keys) return emptyList()
        f.surge?.let {
            if (it.kind != TrailBoss.ECHO || it.settling || it.depleted || it.releaseAge < 0f)
                return emptyList()
        }
        val releases = events.mapNotNull { strike(f, it, aim) }
        if (releases.isEmpty()) return emptyList()
        // Two gloves landing on the same frame count as one contact. Keep the
        // actual part and trajectory for each glove when judging aimed combos.
        val first = releases.first()
        val other = releases.firstOrNull { it.left != first.left }
        if (other != null) {
            straights = 0
            return listOf(when {
                first.dash -> first
                other.dash -> other
                first.type == Punch.CHARGE && first.part != null -> first
                other.type == Punch.CHARGE && other.part != null -> other
                else -> first.pairedWith(other)
            })
        }
        // Same alternation window as the original hand detector.
        straights = when {
            !first.type.isStraight || first.dash || first.part == null -> 0
            sincePunch < .36f && lastLeft != first.left -> straights + 1
            else -> 1
        }
        sincePunch = 0f
        lastLeft = first.left
        return listOf(if (straights >= 3) first.copy(type = Punch.RAPID) else first)
    }

    fun step(f: Fight, dt: Float, keys: String, aim: String, events: List<String>): Controls {
        if (!dt.isFinite() || dt <= 0f) return Controls()
        sincePunch += dt
        val punches = strikes(f, keys, aim, events)
        val stroke = punches.firstOrNull()
        val taunting = 'T' in keys && !f.resuming && f.stun <= 0f && f.stiff <= 0f
        val bothBusy = taunting || stroke?.type == Punch.DOUBLE
        val left = !bothBusy && 'Q' in keys && 'L' !in keys && stroke?.left != true
        val right = !bothBusy && 'E' in keys && 'R' !in keys && stroke?.left != false
        val duck = !taunting && 'S' in keys
        val side = when {
            duck || taunting -> 0
            'A' in keys && 'D' !in keys -> -1
            'D' in keys && 'A' !in keys -> 1
            else -> 0
        }
        // A held key must not shake the fighter free without alternating taps.
        val shake = when {
            f.stun <= 0f || f.resuming -> 0
            'A' in keys && 'A' !in previous && 'D' in keys && 'D' !in previous -> 0
            'A' in keys && 'A' !in previous -> -1
            'D' in keys && 'D' !in previous -> 1
            events.firstOrNull()?.startsWith("L:") == true -> -1
            events.firstOrNull()?.startsWith("R:") == true -> 1
            else -> 0
        }
        if (' ' in keys && ' ' !in previous && !taunting && !f.canSkip) f.unleash()
        previous = keys
        val input = Controls(
            strikes = punches,
            leftGuard = left, rightGuard = right, cover = left && right,
            duck = duck, lean = side != 0, leanSide = side,
            taunt = taunting, shake = shake,
            dashHand = if (stroke?.dash == true) (if (stroke.left) -1 else 1) else 0
        )
        f.step(dt, input)
        return input
    }

    private companion object {
        val livePhases = setOf(Phase.FIGHT, Phase.BARRAGE, Phase.FINISH)
    }
}
