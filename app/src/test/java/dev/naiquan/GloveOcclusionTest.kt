package dev.naiquan

import com.pico.spatial.core.math.Vector3 as V
import org.junit.Assert.*
import org.junit.Test

class GloveOcclusionTest {
    private val wrist = V(0f, 0f, -.045f)
    private val palm = V(0f, 0f, 0f)
    private val base = V(0f, 0f, .045f)
    private val bent = V(0f, -.032f, .025f)
    private val straight = V(0f, 0f, .122f)

    @Test fun wristlessPalmRequiresVisibleFoldOrExtension() {
        val fold = gloveCurl(null, palm, base, bent, null, null)
        val reach = gloveCurl(null, palm, base, straight, null, null)
        assertTrue(requireNotNull(fold) < 1.46f)
        assertTrue(requireNotNull(reach) >= 1.68f)
        assertNull(gloveCurl(null, null, base, bent, null, null))
        assertNull(gloveCurl(null, palm, null, bent, null, null))
        assertNull(gloveCurl(null, palm, base, V(0f, -.052f, .071f), null, null))
        val grip = GloveGrip()
        grip.read(fold, fold, fold, 100L)
        assertTrue(grip.closed && !grip.uncertain)
        grip.read(reach, reach, reach, 110L, fast = true)
        assertTrue(grip.open && !grip.closed)
    }

    @Test fun hiddenTipNeedsAnActualFoldNotJustAShorterFinger() {
        val joint = V(0f, -.033f, .045f)
        val back = V(0f, -.040f, .025f)
        assertNotNull(gloveCurl(null, palm, base, null, joint, back))
        assertNull(gloveCurl(wrist, null, base, null, joint, back))
        assertNull(gloveCurl(wrist, palm, base, null, joint, null))
        assertNull(gloveCurl(wrist, palm, base, null, joint, V(0f, -.056f, .045f)))
        assertNull(gloveCurl(wrist, palm, base, base, null, null))
        assertNull(gloveCurl(wrist, palm, base, wrist, null, null))
        assertNull(gloveCurl(null, palm, base, palm, null, null))
    }

    @Test fun ambiguousSamplesFreezeGripAndCannotCreateOne() {
        val grip = GloveGrip()
        grip.read(null, null, null, 100L)
        assertFalse(grip.closed || grip.open || grip.uncertain)
        grip.read(1.24f, 1.22f, 1.22f, 110L)
        grip.read(null, 1.78f, null, 125L)
        assertTrue(grip.closed && grip.uncertain)
        grip.read(null, null, null, 180L)
        assertTrue(grip.closed && grip.uncertain)
        grip.read(null, null, null, 190L)
        assertFalse(grip.closed || grip.open || grip.uncertain)
        grip.read(null, 1.18f, 1.74f, 200L)
        assertFalse(grip.closed || grip.open)
    }

    @Test fun visibleReleaseCancelsEvenDuringFastMotionButDoesNotInventADash() {
        val grip = GloveGrip()
        grip.read(1.15f, 1.24f, 1.23f, 100L)
        grip.read(1.79f, null, 1.83f, 115L, fast = true)
        assertFalse(grip.closed || grip.uncertain || grip.open)
        grip.read(1.81f, 1.84f, 1.78f, 120L)
        assertTrue(grip.open)
    }

    @Test fun pointingStaysBlockedUntilAnActualCurlOrRelease() {
        val grip = GloveGrip()
        grip.read(1.8f, 1.22f, 1.31f, 100L, indexSpan = .11f)
        assertTrue(grip.pointing)
        grip.read(null, 1.22f, 1.31f, 150L)
        grip.read(null, 1.22f, 1.31f, 200L)
        assertTrue(grip.pointing)
        grip.read(1.25f, 1.21f, 1.34f, 210L, indexSpan = .042f)
        assertTrue(grip.closed && !grip.pointing && !grip.uncertain)
        grip.read(null, 1.24f, 1.31f, 220L, indexSpan = .11f)
        assertTrue(grip.pointing)
        grip.read(null, 1.24f, 1.31f, 225L, indexSpan = .044f)
        assertTrue(grip.closed && !grip.pointing)
        grip.read(1.77f, 1.24f, 1.31f, 228L, indexSpan = .11f)
        assertTrue(grip.pointing)
        grip.read(1.78f, 1.79f, 1.81f, 230L, indexSpan = .11f)
        assertTrue(grip.open && !grip.pointing)
        grip.reset()
        assertFalse(grip.closed || grip.open || grip.uncertain || grip.pointing)
    }
}
