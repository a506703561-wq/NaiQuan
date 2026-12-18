package dev.naiquan

import com.pico.spatial.core.math.Vector3 as V
import dev.naiquan.ImpactParticles.Burst
import dev.naiquan.ParticleLane.*
import dev.naiquan.SprayPath.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class ImpactParticlesTest {
    private val at = V(0f, 1.36f, -.86f)
    private val head = V(0f, 1.36f, 0f)

    @Test fun capacitiesArePerEmitterAndStayBelowTheOldParticleBudget() {
        assertEquals(14, ParticleLane.entries.sumOf { it.slots })
        assertTrue(ParticleLane.entries.sumOf { it.slots * it.limit } <= 144)
        for (kind in Burst.entries) {
            assertEquals(0f, kind.layers.first().delay, .0001f)
            for (lane in ParticleLane.entries) {
                assertTrue(kind.layers.count { it.lane == lane } <= lane.slots - lane.reserve)
            }
            for (s in kind.layers) {
                assertTrue(s.count in 2..s.lane.limit)
                assertTrue(s.cone in 0f..180f)
                assertTrue(s.life + s.delay <= .42f && s.life > 0f && s.delay >= 0f)
                assertTrue(s.speed > 0f && s.size > 0f)
                assertEquals(s.count, s.quantity(0f, false))
                assertTrue(s.quantity(1f, true) in 2 until s.count)
                assertTrue(s.diameter(.31f, true) < s.diameter(.85f, false))
            }
        }
        assertTrue(JET.reserve >= 2)
        assertEquals(1, Burst.QUICK.layers.size)
        assertTrue(Burst.QUICK.layers.single().life < .115f)
    }

    @Test fun hooksTurnInOppositeDirectionsAndSweepInTime() {
        val trail = Burst.SWEEP.layers
        assertEquals(listOf(ARC_START, ARC_MIDDLE, ARC_END), trail.map { it.path })
        assertTrue(trail.asList().zipWithNext().all { (a, b) -> a.delay < b.delay })
        for (sign in listOf(-1f, 1f)) {
            val fan = ImpactFan(at, head, V(sign, 0f, .24f))
            assertTrue(fan.point(ARC_START).x * sign < -.07f)
            assertEquals(at, fan.point(ARC_MIDDLE))
            assertTrue(fan.point(ARC_END).x * sign > .07f)
            assertTrue(fan.direction(ARC_START).y < -.4f)
            assertTrue(fan.direction(ARC_END).y > .4f)
            assertTrue(fan.direction(DRIVE).z > .1f)
            assertTrue(fan.direction(REBOUND).x * sign < -.5f)
            assertTrue(fan.direction(RISE).y > .9f)
        }
    }

    @Test fun aRotatedRingOrAnOverheadHitKeepsFiniteWorldDirections() {
        for (viewer in listOf(head, at + V.UP, at - V.UP, at + V(1f, .03f, .003f))) {
            val fan = ImpactFan(at, viewer, viewer - at)
            for (path in SprayPath.entries) {
                val direction = fan.direction(path)
                assertEquals(1f, direction.length(), .001f)
                assertTrue(fan.roll(direction).isFinite())
                assertTrue((fan.point(path) - at).length() <= .13f)
            }
            assertTrue(V.dot(fan.direction(FLOOR_LEFT), fan.direction(FLOOR_RIGHT)) < -.93f)
            assertTrue(abs(fan.direction(FLOOR_LEFT).y) < .15f)
            assertEquals(at.y, fan.point(FLOOR_RIGHT).y, .001f)
        }
    }

    @Test fun theFinisherHasFallingChipsTheGuardGlancesAndTheLandingStaysLow() {
        assertEquals(setOf(JET, CHIP, MIST, EMBER), Burst.FINISH.layers.map { it.lane }.toSet())
        assertTrue(Burst.BREAK.layers.any { it.lane == CHIP && it.gravity < -8f })
        assertTrue(Burst.POWER.layers.any { it.path == RADIAL })
        assertTrue(Burst.DEFLECT.layers.any { it.path == REBOUND })
        assertTrue(Burst.LAUNCH.layers.any { it.path == RISE && it.speed > 2f })
        assertTrue(Burst.LAND.layers.all { it.path == GROUND || it.path == FLOOR_LEFT || it.path == FLOOR_RIGHT })
    }
}
