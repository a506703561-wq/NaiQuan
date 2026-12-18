package dev.naiquan

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3 as Vec
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/** The second pair follows the announced RIFT beat, never a second attack clock. */
internal class TrailArms private constructor(private val left: Arm, private val right: Arm) {
    companion object {
        suspend fun load(body: Entity): TrailArms {
            val pair = Entity.loadSuspend("asset://frog/trail/rift-arms.glb")
            try {
                body.addChild(pair)
                return TrailArms(Arm(pair, -1f, "L"), Arm(pair, 1f, "R"))
            } catch (e: Throwable) {
                pair.destroy()
                throw e
            }
        }
    }

    fun pose(f: Fight, t: Float, dt: Float) {
        if (dt <= 0f || f.paused || f.resuming) return
        val boss = f.bossLogic ?: return
        val live = f.phase == Phase.FIGHT && f.qte > 0f && boss.signal != null
        val p = if (live) (1f - f.qte / f.window.coerceAtLeast(.001f)).coerceIn(0f, 1f) else 0f
        val pressure = boss.cracks / 3f
        left.move(f, t, dt, p, pressure, live && (f.guard == Guard.LEFT || f.guard == Guard.BOTH))
        right.move(f, t, dt, p, pressure, live && (f.guard == Guard.RIGHT || f.guard == Guard.BOTH))
    }

    private class Arm(pair: Entity, val side: Float, suffix: String) {
        private fun transform(pair: Entity, name: String): TransformComponent =
            requireNotNull(pair.findEntity(name)?.components?.get(TransformComponent::class.java)) { name }

        private val upper = transform(pair, "RiftUpper$suffix")
        private val lower = transform(pair, "RiftLower$suffix")
        private val shoulder = upper.position
        private val pole = Vec(side, -.86f, -.14f)
        private val rest = Vec(.664f * side, .629f - .038f * side, .381f)
        private var hand = rest

        private fun ramp(p: Float, start: Float, end: Float): Float {
            val x = ((p - start) / (end - start)).coerceIn(0f, 1f)
            return x * x * (3f - 2f * x)
        }

        fun move(f: Fight, t: Float, dt: Float, p: Float, pressure: Float, leading: Boolean) {
            val breath = sin(3.4f * t + side)
            val roll = sin(5.7f * t - side)
            var goal = rest + Vec(side * .014f * breath, .021f * roll + .025f * pressure, .016f * breath)
            when {
                f.flight > 0f || f.phase == Phase.IMPACT || f.phase == Phase.VICTORY ->
                    goal = Vec(side * .863f, .534f + .076f * roll, -.089f)
                f.enemyDazed -> goal = Vec(side * .541f, .285f + .023f * breath, .293f)
                leading -> {
                    val clasp = f.guard == Guard.BOTH
                    val sweep = !clasp && f.dodge == Dodge.DUCK
                    val open = f.readRing == ReadRing.HIT
                    // Keep the exposed centre free to punch during an interrupt.
                    val wind = ramp(p, 0f, .42f)
                    val drive = ramp(p, if (open) .79f else .57f, .981f)
                    val arc = 4f * drive * (1f - drive)
                    val wide = when {
                        clasp -> Vec(side * .889f, .647f, .187f)
                        sweep -> Vec(side * .847f, .752f, .204f)
                        else -> Vec(side * (.739f + .068f * pressure), .502f, .195f)
                    }
                    val tip = when {
                        clasp -> Vec(side * .142f, .707f, .655f)
                        sweep -> Vec(side * .154f, .898f, .641f)
                        open -> Vec(side * .363f, .765f, .675f)
                        else -> Vec(side * .219f, .825f, .657f)
                    }
                    goal += (wide - goal) * wind
                    goal += (tip - goal) * drive
                    goal += Vec(side * (if (sweep || clasp) .146f else .034f), -.034f, .087f) * arc
                }
                p > 0f -> {
                    // The free arm tucks in one beat behind the shoulder turn.
                    goal += (Vec(side * .474f, .566f, .446f) - goal) * ramp(p, .14f, .69f)
                }
                f.guarding -> goal = Vec(side * .368f, .562f + .013f * breath, .466f)
            }
            // Follow through briefly on a resolved or interrupted QTE.
            val surge = f.surge
            if (surge != null) {
                val weight = ramp(surge.age,0f,.31f)*(1f-ramp(surge.outro,.12f,.91f))
                goal += (SurgePose.lowerWrist(surge,side)-goal)*weight
            }
            val alpha = 1f - exp(-dt * when {
                surge?.retreating==true -> 13f
                leading || surge!=null -> 58f
                else -> 19f
            })
            hand += (goal - hand) * alpha
            bend()
        }

        // The original closed fist is part of its forearm. Two equal .34 m
        // links bend out and down, in body space. Only the elbow translates.
        private fun bend() {
            val reach = hand - shoulder
            val axis = reach / reach.length().coerceAtLeast(.0001f)
            val bend = pole - axis * Vec.dot(axis, pole)
            val r = sqrt((.34f * .34f - .25f * Vec.dot(reach, reach)).coerceAtLeast(0f))
            val elbow = shoulder + reach * .5f + bend * (r / bend.length().coerceAtLeast(.0001f))
            upper.setQuaternion(align(elbow - shoulder))
            lower.setPosition(elbow)
            lower.setQuaternion(align(hand - elbow))
        }

        private fun align(v: Vec): Quat {
            val u = v / v.length().coerceAtLeast(.0001f)
            val d = sqrt(2f * (1f + u.z).coerceAtLeast(0f))
            return if (d < .001f) Quat(1f, 0f, 0f, 0f)
                else Quat(-u.y / d, u.x / d, 0f, d * .5f)
        }
    }
}
