package dev.naiquan.content

import dev.naiquan.*
import dev.naiquan.ui.GalleryEvent

/** Shared by controller Back and the system's own navigation gesture. */
internal fun Club.stageBack() {
    if (error.isNotEmpty()) return closeStage()
    if (guide != null) return showGuide(null)
    when (page) {
        Page.HOME -> closeStage()
        Page.PLAY -> go(Page.PAUSE)
        Page.PAUSE -> resumeFight()
        Page.SCAN, Page.READY, Page.CALIBRATE -> leaveSetup()
        Page.INFO -> go(Page.SELECT)
        Page.RECORDS -> closeRecords()
        Page.STATS -> if (showHonours) honours(false) else home()
        Page.ALBUM -> if (gallery.state.value.source) gallery.send(GalleryEvent.Compare) else home()
        Page.SETTINGS -> when {
            trackingPanel && motion.aligningWrists -> motion.cancelWristFit()
            trackingPanel -> showTracking(false)
            scenePicker -> { scenePicker = false; revision++ }
            else -> home()
        }
        Page.MIRROR -> mirrorBack()
        // The same assistance gate as the on-screen Continue button.
        Page.ENDING -> if (endingAssist) endStep()
        Page.RESULT -> if(fight?.trail!=null)openTrail() else home()
        Page.SELECT -> if(mode==Mode.TRAIN)gym() else home()
        Page.GEAR -> if(soulFromTrail)openTrail() else home()
        Page.WAKE, Page.GYM, Page.TRAIL -> home()
    }
}

private fun Club.mirrorBack() {
    val s = studio
    val ui = s.panels
    when {
        mirrorRoute.awaitingShutter || s.exporting || s.media.permissionPending || s.choosingPhoto -> return
        // Stop into the editor once a clip exists. Keep short in-progress
        // recordings intact until they can be stopped or explicitly cancelled.
        s.isRecording -> when {
            s.countdown > 0 -> s.cancel()
            s.canStop -> s.stopRecording()
            else -> return
        }
        ui.prompt != null -> ui.prompt = null
        ui.tool == MirrorTool.PHRASES -> ui.tool = MirrorTool.TEXT
        ui.tool != MirrorTool.MAIN -> ui.clear()
        s.hasDraft && s.dirty -> ui.prompt = MirrorPrompt.EXIT
        else -> home()
    }
}
