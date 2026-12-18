package dev.naiquan

import com.pico.spatial.core.math.Vector3 as V
import org.junit.Assert.*
import org.junit.Test

class PageClickGateTest {
    @Test fun aSpentPokeNeedsARealRetreatEvenAfterLoadingOrMissingSamples() {
        val hand = KeyDeck.Press()
        val normal = V(.6f,0f,.8f)
        val eye = V(.2f,1.5f,.1f)
        val panel = eye - normal * .52f
        hand.commit(panel, normal, panel, eye)
        // Jitter outside the old 26.5 mm release edge must not rearm a press.
        repeat(30) { hand.update(panel + normal * .036f, now = 100L + it * 16, head = eye) }
        assertTrue(hand.held)
        val far = panel + normal * .080f
        hand.update(far, now = 600, head = eye)
        hand.update(far, now = 615, head = eye)
        hand.update(far, now = 675, head = eye, fresh = false)
        assertTrue(hand.held)
        hand.update(null, now = 695, head = eye)
        assertFalse(hand.held) // the other hand can still work
        hand.update(panel, now = 2000, head = eye)
        assertTrue(hand.held)
        hand.update(far, now = 2020, head = eye)
        hand.update(far, now = 2370, head = eye)
        assertTrue(hand.held) // loading did not supply any samples
        repeat(5) { hand.update(far, now = 2386L + it * 16, head = eye) }
        assertFalse(hand.held)
        val stroke = KeyDeck.PokeStroke()
        assertFalse(stroke.sample(far, panel, normal))
        assertTrue(stroke.sample(panel, panel, normal))
    }

    @Test fun aTrackingOriginJumpIsNotWithdrawalFromTheButton() {
        val hand = KeyDeck.Press()
        val normal = V(0f,0f,1f)
        val old = V(0f,0f,-.48f)
        hand.commit(old, normal, old, V.ZERO)
        val head = V(0f,0f,1.8f)
        hand.update(head + old, recentered = true, now = 100, head = head)
        repeat(40) { hand.update(head + old, now = 120L + it * 16, head = head) }
        assertTrue(hand.held)
        repeat(6) { hand.update(head + old + normal * .09f, now = 760L + it * 16, head = head) }
        assertFalse(hand.held)
    }

    @Test fun swipingBehindThePanelCannotRearmButLiftingAcrossTheRowCan() {
        val hand = KeyDeck.Press()
        val normal = V(0f,0f,1f)
        val center = V(0f,0f,-.6f)
        val contact = center + V(.15f,0f,0f)
        hand.commit(center,normal,contact,V.ZERO)
        repeat(6) { hand.update(contact + normal * .038f, now = 100L + it * 16) }
        assertTrue(hand.held)
        val other = center + V(-.15f,0f,0f)
        repeat(6) { hand.update(other - normal * .01f, now = 200L + it * 16) }
        assertTrue(hand.held)
        repeat(6) { hand.update(other + normal * .038f, now = 300L + it * 16) }
        assertFalse(hand.held)
    }

    @Test fun anOverlappingButtonOnANewTiltedPanelCannotSpendTheOldTap() {
        val old = MenuContact()
        val eye = V(.08f,1.58f,-.2f)
        val contact = eye + V(.14f,0f,-.42f)
        old.capture(eye, contact)
        val center = eye + V(.1f,0f,-.60f)
        fun hit(time: Long) = old.project(time,center,V(.8f,0f,.6f),V.UP,V(-.6f,0f,.8f),.6f,.4f)
        old.layout(200, false)
        old.layout(1900, true)
        val shifted = requireNotNull(hit(2200))
        val next = KeyDeck.Key("center",2,1f).apply { x=.1f; w=.12f; h=.08f }
        assertTrue(next.hasPoint(shifted.x,shifted.y,.012f))
        val neighbour = KeyDeck.Key("center",2,1f).apply { x=-.08f; w=.12f; h=.08f }
        assertFalse(neighbour.hasPoint(shifted.x,shifted.y,.012f))
        old.layout(2220, false)
        old.layout(3010, true)
        assertNotNull(hit(3300))
        assertNull(hit(3500))
    }

    @Test fun aTriggerPressedOnTheCoveredKeyCannotReplayWhenItsCoverExpires() {
        val latch = TriggerLatch()
        val contact = MenuContact()
        val panel = V(0f,0f,-.6f)
        contact.capture(V.ZERO,panel)
        contact.layout(100,true)
        fun click(now: Long, down: Boolean, held: Boolean): Boolean {
            val covered = contact.project(now,panel,V(1f,0f,0f),V.UP,V(0f,0f,1f),.5f,.3f) != null
            return latch.sample(now,true,true,down,held) && !covered
        }
        assertFalse(click(310,true,true))
        assertFalse(click(590,true,true))
        assertFalse(click(700,false,false))
        assertTrue(click(780,true,true))
    }

    @Test fun loadingTimeDoesNotConsumeTheNewPagesNativeEchoWindow() {
        val gate = PageClickGate()
        assertFalse(gate.blockNative)
        gate.replace()
        gate.sample(100, interactive = false, down = true)
        gate.sample(1650, interactive = false, down = false)
        assertTrue(gate.waitingForLayout)
        assertTrue(gate.blockNative)
        gate.sample(1700, interactive = true, down = false)
        assertFalse(gate.waitingForLayout)
        gate.sample(1840, interactive = true, down = false)
        assertTrue(gate.blockNative)
        gate.sample(1960, interactive = true, down = false)
        assertFalse(gate.blockNative)
    }

    @Test fun sustainedPinchAndTheReleaseCallbackCannotChooseTheReplacementKey() {
        val gate = PageClickGate()
        gate.replace()
        repeat(120) { gate.sample(100L + it * 15L, interactive = true, down = true) }
        assertTrue(gate.blockNative)
        gate.sample(1900, interactive = true, down = false)
        assertTrue(gate.blockNative)
        gate.sample(2100, interactive = true, down = false)
        assertFalse(gate.blockNative)
        gate.sample(2120, interactive = true, down = true)
        assertFalse(gate.blockNative)
    }

    @Test fun bothTriggersNeedNeutralSamplesBeforeANewSqueezeCanAct() {
        val gate = PageClickGate()
        val triggers = List(2) { TriggerLatch() }
        for (trigger in triggers) assertTrue(trigger.sample(100, true, true, true, true))
        gate.replace()
        for (trigger in triggers) {
            assertFalse(trigger.sample(150, false, false, false, false))
        }
        fun sample(now: Long, down: Boolean, expect: Boolean = false) {
            for (trigger in triggers) {
                val allowed = !gate.blockDirect || !down
                assertEquals(expect, trigger.sample(now, true, allowed, down, down))
            }
            gate.sample(now, true, down)
        }
        sample(1500, true)
        sample(1510, true)
        sample(1520, false)
        sample(1590, true) // An early second event cannot be replayed while held.
        sample(1630, true)
        sample(1640, false)
        sample(1690, false)
        assertFalse(gate.blockDirect)
        sample(1710, true, expect = true)
        assertTrue(gate.blockNative)
    }

    @Test fun quickControllerTapAndImmediateReleaseCannotArmAnotherHandOrLateCallback() {
        val gate = PageClickGate()
        val trigger = ControllerTrigger()
        val latch = TriggerLatch()
        trigger.update(true, 1f, 100)
        trigger.update(false, 0f, 103)
        val ray = trigger.ray(V.ZERO, V.BACK, 114)
        assertTrue(latch.sample(114, true, true, ray.down, ray.pressed))
        gate.replace()
        gate.sample(120, true, false)
        assertTrue(gate.blockDirect)
        gate.sample(165, true, true)
        gate.sample(175, true, false)
        gate.sample(200, true, false)
        assertTrue(gate.blockDirect)
        gate.sample(245, true, false)
        assertFalse(gate.blockDirect)
        assertTrue(gate.blockNative)
        gate.sample(380, true, false)
        assertFalse(gate.blockNative)
        val nextButton = NativeTap()
        nextButton.up(9, 400)
        assertFalse(nextButton.consume(400))
    }

    @Test fun nativeReleaseMustBelongToTheSamePressOnTheSameKey() {
        val home = NativeTap()
        val detail = NativeTap()
        home.down(8)
        home.cancel() // Same-page action or disposal invalidates an in-flight press.
        home.up(8, 900)
        assertFalse(home.consume(900))
        detail.up(8, 900)
        assertFalse(detail.consume(900))
        detail.down(11)
        detail.up(8, 1100)
        assertFalse(detail.consume(1100))
        detail.up(11, 1140)
        assertTrue(detail.consume(1140))
        assertFalse(detail.consume(1141))
        detail.down(12)
        detail.up(12, 1200)
        assertFalse(detail.consume(1520))
    }

    @Test fun confirmAndIndirectInputsCannotBorrowAnotherSourcesPress() {
        for (source in listOf(NativeTap.Source.CONFIRM, NativeTap.Source.INDIRECT)) {
            val button = NativeTap()
            assertTrue(button.down(9, source))
            assertFalse(button.down(9))
            button.up(9, 130)
            assertFalse(button.consume(130))
            button.up(9, 140, source)
            assertTrue(button.consume(140))
            assertFalse(button.consume(141))
            assertTrue(button.down(9, source))
            button.cancel(source)
            button.up(9, 145, source)
            assertFalse(button.consume(145))
            val next = NativeTap()
            next.up(9, 1000, source)
            assertFalse(next.consume(1000))
            assertTrue(next.down(9, source))
            next.up(9, 1030, source)
            assertTrue(next.consume(1030))
        }
    }

    @Test fun hiddenLayoutAndMissingFramesCannotExhaustTheReleaseGuard() {
        val gate = PageClickGate()
        gate.replace()
        gate.sample(10, true, false)
        gate.sample(80, true, true)
        gate.sample(801, true, false)
        assertTrue(gate.blockDirect)
        assertTrue(gate.blockNative)
        gate.sample(840, false, false)
        gate.sample(1450, true, false)
        assertTrue(gate.blockDirect)
        gate.sample(1580, true, false)
        assertFalse(gate.blockDirect)
        gate.sample(1710, true, false)
        assertFalse(gate.blockNative)
    }

    @Test fun briefPinchOcclusionDoesNotReleaseOrBlockTheOtherDirectHand() {
        val pinch = PinchRelease()
        val gate = PageClickGate()
        pinch.capture(100)
        gate.replace()
        fun tick(now: Long, measured: Boolean?) {
            pinch.sample(now, measured)
            gate.sample(now, true, false, pinch.held)
        }
        tick(120, null)
        tick(230, null)
        tick(335, false)
        tick(354, null)
        tick(379, true)
        assertTrue(gate.blockNative)
        assertFalse(gate.blockDirect)
        tick(395, false)
        tick(450, false)
        assertFalse(pinch.held)
        assertTrue(gate.blockNative)
        tick(640, false)
        assertFalse(gate.blockNative)
    }

    @Test fun movingPanelCannotPokeAStationaryFingerAndFreshFastStrokeCanAct() {
        val stroke = KeyDeck.PokeStroke()
        val center = V(.3f, 1.6f, -.6f)
        val normal = V(.6f, 0f, .8f)
        val finger = center + normal * .041f
        assertFalse(stroke.sample(finger, center, normal))
        assertFalse(stroke.sample(finger, center + normal * .039f, normal))
        stroke.clear()
        assertFalse(stroke.sample(center, center, normal))
        assertFalse(stroke.sample(finger, center, normal))
        assertTrue(stroke.sample(center - normal * .024f, center, normal))
        assertFalse(stroke.sample(center, center, normal))
    }

    @Test fun lostFingertipMustWithdrawFromTheOriginalBedBeforeAnotherPoke() {
        val press = KeyDeck.Press()
        val origin = V(.3f, 1.6f, -.6f)
        val normal = V(.6f, 0f, .8f)
        press.capture(origin, normal)
        press.update(null)
        assertFalse(press.held) // Do not block the other hand during a dropout.
        press.update(origin - normal * .013f)
        assertTrue(press.held)
        press.update(origin + normal * .020f)
        assertTrue(press.held)
        press.update(origin + normal * .043f)
        assertTrue(press.held)
        press.update(origin + normal * .045f)
        assertFalse(press.held)
        press.update(origin)
        assertFalse(press.held)
        press.capture(origin, normal)
        press.update(origin, recentered = true)
        assertFalse(press.held)
    }

    @Test fun oneFrameOfRetreatOrOcclusionCannotFreeANativeNearTouch() {
        val press = KeyDeck.Press()
        val normal = V(0f, 0f, 1f)
        val tip = normal * .060f
        val outside = normal * .070f
        press.capture(tip - normal * .0175f, normal)
        press.update(outside)
        assertTrue(press.held)
        press.update(tip)
        press.update(outside)
        assertTrue(press.held)
        press.update(null)
        press.update(outside)
        assertTrue(press.held)
        press.update(outside)
        assertFalse(press.held)
    }

    @Test fun aSecondPageReplacementRestartsTheBarrier() {
        val gate = PageClickGate()
        gate.replace()
        gate.sample(10, true, false)
        gate.replace()
        gate.sample(700, false, false)
        gate.sample(725, true, false)
        assertTrue(gate.blockNative)
        gate.sample(975, true, false)
        assertFalse(gate.blockNative)
    }
}
