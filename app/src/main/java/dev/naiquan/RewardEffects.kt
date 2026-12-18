package dev.naiquan

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3 as V
import dev.naiquan.ImpactParticles.Burst
import dev.naiquan.ImpactParticles.Tint
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Effects awarded by the true ending. All markers reuse RingWorld's hidden-on-
 * next-draw prop pool. Only short, one-shot bursts use native particle emitters.
 * None of the following moves a tracked glove, changes a hit, or drives the view.
 */
internal class RewardEffects(
    private val prop: (String, String) -> Entity,
    private val particles: ImpactParticles,
    private val game: Club
) {
    private class Stamp(val side: Int) {
        val crest = "legend-crest-$side"
        val sun = "nova-sun-$side"
        val edge = "nova-edge-$side"
        var point = V.ZERO
        var axes = IDENTITY
        var time = 1f
        var life = 0f
        var radius = 0f
        var nova = false
        var plume = false
    }

    private class Wake(index: Int) {
        val name = "legend-wake-$index"
        var point = V.ZERO
        var axes = IDENTITY
        var time = 1f
    }

    private val hits = arrayOf(Stamp(-1), Stamp(1))
    private val wakes = Array(3) { Wake(it) }
    private val stars = Array(3) { "legend-comet-$it" }
    private val spokes = Array(7) { "legend-crown-$it" }
    private var lastPoint = V.ZERO
    private var lastFlight = -1f
    private var lastImpact = -1f
    private var next = 0

    fun reset() {
        for (h in hits) h.time = 1f
        for (w in wakes) w.time = 1f
        lastPoint = V.ZERO
        lastFlight = -1f
        lastImpact = -1f
        next = 0
    }

    private fun visible() = game.page == Page.PLAY && game.motion.headValid

    private fun shape(asset: String, key: String, point: V, rot: Quat, x: Float,
                      y: Float = x, z: Float = x) {
        if (x < .001f || y < .001f || z < .001f) return
        val tr = prop(asset, key).components[TransformComponent::class.java] ?: return
        tr.setPosition(point)
        tr.setQuaternion(rot)
        tr.setScaleVector(V(x, y, z))
    }

    /** Golden glove. Three small stars spiral inward to a tilted orbit at full charge. */
    fun charge(point: V, axes: Quat, side: Int, charge: Float, clock: Float) {
        if (!visible() || game.fight?.paused == true || charge < .12f) return
        val distance = (point - game.motion.head).length()
        if (distance !in .194f..1.35f) return
        val full = charge >= .999f
        val spin = side * (clock * 2.1f + charge * 4.2f)
        val path = axes * roll(side * .55f)
        val center = point + axes.rotateVector(V(.023f * side, .012f, -.025f))
        val r = (.117f + .046f * (1f - charge)).coerceAtMost(distance * .53f)
        val pulse = if (full) 1f + .08f * sin(8f * clock) else charge
        for (i in stars.indices) {
            val angle = spin + i * 2.094395f
            val location = center + path.rotateVector(V(r * cos(angle), r * .76f * sin(angle),
                .045f * sin(angle)))
            shape("gempearl", stars[i], location, path * roll(angle),
                .20f * pulse, .31f * pulse, .20f * pulse)
        }
        if (full) shape("arc", "legend-corona", center, path * roll(-spin),
            1.13f * r, .82f * r, r)
    }

    /** Snapshot the actual contact before the opponent moves. Even if another
     * hand lands on the same update, the first hand retains its own burst. */
    fun hit(f: Fight, gold: Boolean, at: V, facing: Quat, side: Int, size: Float) {
        if (!visible() || (!gold && !f.hitNova) || f.hitBlocked) return
        val h = hits[if (side < 0) 0 else 1]
        val hard = f.hitPower >= 2
        h.time = 0f
        h.point = at
        h.axes = facing
        h.nova = f.hitNova
        h.plume = f.hitNova || hard && f.phase != Phase.IMPACT && !f.hitArmor
        h.radius = size * when {
            h.nova -> .29f
            f.phase == Phase.IMPACT -> .25f
            hard -> .173f
            else -> .096f
        }
        h.life = when {
            h.nova -> .51f
            hard -> .282f
            else -> .142f
        }
    }

    fun draw(f: Fight, gold: Boolean, chest: V, facing: Quat, size: Float, dt: Float) {
        if (!visible() || f.paused || f.phase == Phase.INTRO || f.phase == Phase.VICTORY) {
            if (lastFlight >= 0f || hits.any { it.time < it.life } || wakes.any { it.time < .26f }) reset()
            return
        }
        if (f.chaos?.borrowed(f.move) == true && f.qte > 0f && f.window > 0f) {
            // A violet ring calls out an adopted technique. Keep the normal
            // cyan shields and final 0.3s perfect-defence colour unobstructed.
            val windup = (1f - f.qte / f.window).coerceIn(0f, 1f)
            if (f.qte > .3f) {
                val at = chest + facing.rotateVector(V(0f, .067f, -.51f) * size)
                val radius = (.74f - .15f * windup) * size
                shape("violet", "chaos-trace", at, facing * roll(1.4f * windup),
                    radius, radius * .84f, .2f * radius)
            }
        }
        if (f.realmReady) {
            // The dawn disc closes when the single bonus is spent even though
            // the remainder of the five-second heavy-punch buff stays active.
            val at = chest + facing.rotateVector(V(0f, .146f, -.56f) * size)
            val span = (.62f + .154f * (f.aura / 5f)) * size
            shape("arc", "realm-disc", at, facing * roll(.83f * f.aura), span)
        }
        for (h in hits) {
            if (h.time >= h.life) continue
            stamp(h)
            h.time += dt
        }
        if (!gold) return
        val impact = f.phase == Phase.IMPACT
        if (impact || f.phase == Phase.FINISH) finish(f, chest, facing, size)
        else lastImpact = -1f
        val flight = if (impact) ((f.phaseTime - .30f) / 1.8f).coerceIn(0f, 1f) else f.flight
        trace(flight, chest, size, dt)
    }

    private fun stamp(h: Stamp) {
        val distance = (h.point - game.motion.head).length()
        if (distance !in .22f..6f) return
        val t = (h.time / h.life).coerceIn(0f, 1f)
        if (h.plume) {
            h.plume = false
            particles.emit(h.point, h.axes.rotateVector(V(-.28f * h.side, .67f, -.42f)),
                if (h.nova) Burst.FINISH else Burst.QUICK, if (h.nova) Tint.AQUA else Tint.PEARL)
        }
        val spread = (.28f + sqrt(t)) * (1f - t * t * t)
        val radius = (h.radius * spread).coerceAtMost(distance * .37f)
        val wheel = h.axes * roll(h.side * (1.24f - 2.63f * t))
        shape("flare", h.crest, h.point, wheel, radius)
        if (h.nova) {
            val rise = h.point + h.axes.rotateVector(V(0f, .095f * t, -.058f * t))
            shape("arc", h.sun, rise, wheel * roll(5f * t), radius * 1.28f)
            shape("aqua", h.edge, rise, h.axes, radius * 1.52f, radius * .41f, radius * .21f)
        }
    }

    /** The three rings are left on the sampled path, including the actual bounce,
     * rather than advected with whichever direction the headset turns next. */
    private fun trace(progress: Float, center: V, size: Float, dt: Float) {
        if (progress > 0f && progress < 1f) {
            if (lastFlight < 0f || progress < lastFlight) {
                lastFlight = progress
                lastPoint = center
            } else if (progress - lastFlight >= .087f) {
                val motion = center - lastPoint
                if (motion.length() > .038f) {
                    val w = wakes[next]
                    w.point = lastPoint
                    w.axes = aligned(motion.normalize())
                    w.time = 0f
                    next = (next + 1) % wakes.size
                }
                lastFlight = progress
                lastPoint = center
            }
        } else lastFlight = -1f
        for (w in wakes) {
            if (w.time >= .26f) continue
            val t = w.time / .26f
            w.time += dt
            val distance = (w.point - game.motion.head).length()
            if (distance !in .51f..6f) continue
            val span = ((.37f + .29f * t) * size).coerceAtMost(distance * .55f)
            shape("arc", w.name, w.point, w.axes * roll(t * 2f),
                span * (1f - t * t), span * (1f - t * t), span)
        }
    }

    /** Legend finisher. A seven-ray half sun stands behind the opponent as the
     * glove is pulled back. Its rays fan outward at launch and fall away before
     * the room transition, leaving the direction of travel visible. */
    private fun finish(f: Fight, chest: V, axes: Quat, size: Float) {
        val holding = f.phase == Phase.FINISH
        val time = if (holding) 0f else f.phaseTime
        val release = ((time - .28f) / .77f).coerceIn(0f, 1f)
        if (release >= 1f) return
        val heat = if (holding) max(game.motion.leftCharge, game.motion.rightCharge) else 1f
        val center = chest + axes.rotateVector(V(0f, -.028f, -.55f) * size)
        val rise = sqrt(release)
        val scale = size * (.74f + .17f * heat + .55f * rise)
        val fade = 1f - release * release
        val rays = if (holding) .041f + .114f * heat else .16f + .33f * rise
        shape("arc", "legend-dawn", center, axes * roll(.46f * heat + rise), scale * .72f * fade)
        for (i in spokes.indices) {
            val angle = .24f + i * .4436f
            val length = rays * (if (i % 2 == 1) 1f else .68f) * size * fade
            val r = scale * .79f + length * .52f
            val at = center + axes.rotateVector(V(r * cos(angle), r * sin(angle), -.024f))
            shape("raygold", spokes[i], at, axes * roll(angle) * SIDEWAYS,
                .17f * size * fade, .26f * size * fade, length)
        }
        if (time >= .28f && lastImpact < .28f) {
            particles.emit(center, V.UP, Burst.FINISH, Tint.GOLD)
        }
        lastImpact = time
    }

    private companion object {
        val IDENTITY = Quat(0f, 0f, 0f, 1f)
        val SIDEWAYS = Quat(0f, .70710677f, 0f, .70710677f)
        fun roll(a: Float) = Quat(0f, 0f, sin(a * .5f), cos(a * .5f))
        fun aligned(n: V): Quat {
            val k = sqrt((2f + 2f * n.z).coerceAtLeast(0f))
            return if (k < .001f) Quat(0f, 1f, 0f, 0f) else Quat(-n.y / k, n.x / k, 0f, .5f * k)
        }
    }
}
