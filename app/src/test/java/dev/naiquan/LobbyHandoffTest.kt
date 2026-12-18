package dev.naiquan

import com.pico.spatial.core.math.Vector3 as V
import org.junit.Assert.*
import org.junit.Test

class LobbyHandoffTest {
    @Test fun longMenuSessionsWriteOnlyBoundedBatchesAndFlushAtPause() {
        val batches = mutableListOf<String>()
        val trace = MenuTrace { batches.add(it) }
        repeat(15) { trace.record(it.toLong(), "UI source=poke page=HOME") }
        assertTrue(batches.isEmpty())
        trace.record(15,"UI rearmed hand=1")
        trace.record(16,"UI source=controller page=GEAR")
        assertEquals(1,batches.size)
        trace.flush()
        trace.flush()
        assertEquals(2,batches.size)
        assertEquals("16 UI source=controller page=GEAR\n", batches.last())
        val root = java.nio.file.Files.createTempDirectory("nq-menu").toFile()
        try {
            val file = java.io.File(root,"menu.log")
            file.writeText("x".repeat(65530))
            MenuTrace.append(root,batches.first())
            assertEquals(batches.first(),file.readText())
            assertEquals(65530L,java.io.File(root,"menu.previous.log").length())
        } finally { root.deleteRecursively() }
    }
    private val n = V(.6f,0f,.8f)
    private val head = V(.1f,1.58f,.04f)
    private val bed = head - n*.54f
    private val palm = bed + n*.09f
    private fun touch() = KeyDeck.Press().apply { commit(bed,n,bed,head,palm,true) }

    @Test fun leaningInAndCurlingIndexCannotSpendASignInPressAgain() {
        val hand = touch()
        // The old head-to-finger test unlocked at 62 mm after 65 ms. The
        // second HOME/right/0 poke in the recording was 1131 ms later.
        repeat(100) { i ->
            val curl = if(i%20<14) .097f else 0f
            hand.update(bed+n*curl, now=16L*i, head=head-n*.088f, palm=palm)
            assertTrue(hand.spent)
        }
        repeat(8){hand.update(bed+n*.09f, now=1600L+16*it, head=head, palm=palm+n*.08f)}
        assertFalse(hand.spent)
        val stroke=KeyDeck.PokeStroke()
        assertFalse(stroke.sample(bed+n*.09f,bed,n))
        assertTrue(stroke.sample(bed,bed,n))
        assertFalse(stroke.sample(bed,bed,n))
    }

    @Test fun newTiltedPanelAndTrackingLossDoNotTurnACommittedPressIntoHover() {
        val hand=touch()
        hand.update(null,now=88,head=head)
        assertFalse(hand.held)
        assertTrue(hand.spent)
        val closer=bed+n*.095f
        hand.capture(closer,V(0f,0f,1f))
        repeat(100) {
            hand.update(closer,now=500L+16L*it,head=head,palm=palm+n*.09f,clearOfKeys=false)
            assertTrue(hand.spent)
        }
        // New attachment is closer. Only after leaving both beds can the
        // same hand drive it. A held pose during loading cannot pay the delay.
        hand.update(closer+n*.06f,now=3200L,head=head,palm=palm+n*.15f)
        assertTrue(hand.spent)
        repeat(8){hand.update(closer+n*.06f,now=3216L+16L*it,head=head,palm=palm+n*.15f)}
        assertFalse(hand.spent)
    }

    @Test fun oldPanelCanDisappearAndOtherHandCanStillAct() {
        val right=touch()
        right.update(null,now=1100L,head=head)
        assertTrue(right.spent)
        val left=KeyDeck.Press()
        assertFalse(left.spent)
        repeat(9) {
            right.update(bed-V.UP*.20f,now=1300L+16L*it,head=head,palm=palm-V.UP*.19f)
        }
        assertFalse(right.spent)
    }

    @Test fun nativeVisualPressRequiresAnAcceptedDown() {
        val tap=NativeTap()
        assertFalse(tap.pressed)
        assertTrue(tap.down(12))
        assertTrue(tap.pressed)
        tap.cancel()
        tap.up(12,100)
        assertFalse(tap.pressed)
        assertFalse(tap.consume(110))
    }

    @Test fun turningAPinchIntoAnIndexCannotClickTheNextDialog() {
        for (side in listOf(-1, 1)) {
            val pinch = PinchRelease()
            val gate = PageClickGate()
            pinch.capture(0L,side)
            gate.replace()
            repeat(85) { i ->
                val now = 16L * i
                pinch.sample(now, if (i in 21..26) null else true)
                gate.sample(now,true,false,pinch.held)
                assertTrue(pinch.blocksPoke(side < 0))
                assertFalse(pinch.blocksPoke(side > 0))
                assertTrue(gate.blockNative)
            }
            assertFalse(gate.blockDirect)
            pinch.sample(1360,false)
            assertTrue(pinch.blocksPoke(side < 0))
            pinch.sample(1408,false)
            assertFalse(pinch.blocksPoke(side < 0))
        }
    }

    @Test fun recenterOnlyShiftsTheContactOnceEvenIfTheHeadThenMovesForward() {
        val hand = touch()
        val jump = n * 1.6f
        hand.update(null,true,100,head+jump)
        repeat(80) {
            hand.update(bed+jump,now=120L+16L*it,head=head+jump-n*.11f,palm=palm+jump)
        }
        assertTrue(hand.spent)
        repeat(9) {
            hand.update(bed+jump+n*.12f,now=1400L+16L*it,head=head+jump,palm=palm+jump+n*.10f)
        }
        assertFalse(hand.spent)
    }
}
