package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class MirrorCapturePathTest {
    private val route = MirrorCapturePath()
    private val shots = listOf(MIRROR_PHOTO, MIRROR_LOOP, MIRROR_VIDEO)

    @Test fun eachShutterCanStartFaceTrackingWithNoPriorSuccess() {
        for (kind in shots) {
            route.complete(12)
            assertNull(route.pending)
            assertTrue(route.requestShot(kind, granted = true, liveMedia = false, inlineFace = false))
            assertEquals(kind, route.pending)
            assertEquals(0, route.reason)
            route.clearPending()
        }
    }

    @Test fun interruptOnlyCancelsCapturesAndNeverReplaysThem() {
        for (view in listOf(MirrorHandoff.LIVE, MirrorHandoff.FINALE)) {
            route.reset(view)
            route.cancelShot(9)
            route.cancelShot(10)
            assertEquals(view, route.pending)
        }
        for (kind in shots) {
            assertTrue(route.requestShot(kind, true, false, false))
            route.cancelShot(9)
            route.cancelShot(10)
            assertNull(route.pending)
            assertEquals(9, route.reason)
        }
    }

    @Test fun explicitMotionOnlyWorksAfterFailureAndStaysLocalToThisVisit() {
        route.complete(3)
        route.chooseMotionOnly()
        for (kind in shots) {
            assertFalse(route.requestShot(kind, true, false, false))
            assertNull(route.pending)
        }
        route.reset(MirrorHandoff.LIVE)
        assertTrue(route.requestShot(MIRROR_VIDEO, true, false, false))
        assertEquals(MIRROR_VIDEO, route.pending)
        assertTrue(route.requestShot(MIRROR_PHOTO, true, false, false))
        assertEquals(MIRROR_VIDEO, route.pending)
    }

    @Test fun stageCapturesDoNotLeaveADeferredViewOrAskForAnExtraSession() {
        for ((granted, media, inline) in listOf(
            Triple(false, false, false), Triple(true, true, false), Triple(true, false, true)
        )) {
            route.reset(MirrorHandoff.LIVE)
            assertFalse(route.requestShot(MIRROR_PHOTO, granted, media, inline))
            assertNull(route.pending)
        }
    }

    @Test fun hostGracePeriodResetsForAnExplicitRetry() {
        route.reset(MirrorHandoff.LIVE)
        assertFalse(route.hostTimedOut(5f))
        assertTrue(route.hostTimedOut(8f))
        route.complete(5)
        assertNull(route.pending)
        route.reset(MirrorHandoff.LIVE)
        assertFalse(route.hostTimedOut(10f))
    }

    @Test fun specificLaunchErrorsSurvivePauseAndRecenter() {
        for ((reason, text) in mapOf(12 to "面捕启动超时", 14 to "面捕未取得前台焦点", 15 to "面捕首帧未显示")) {
            route.complete(reason)
            route.cancelShot(9)
            route.cancelShot(10)
            assertEquals(text, mirrorFailure(route.reason))
            assertNull(route.pending)
        }
    }
}
