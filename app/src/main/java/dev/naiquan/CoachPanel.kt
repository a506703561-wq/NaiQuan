package dev.naiquan

import kotlin.math.hypot

/** Applies to the first lesson, short pre-bout drills and sparring in the gym. */
internal val Fight.usesCoachPanel get()=level==0 || training

/** Metres in a horizontal frame at the viewer. Keep the ribbon steady during
 * impacts by using the calibrated reach, never the moving model's hit point. */
internal object CoachPanel {
    // The defender is checked at contact. Releasing a pose early must take
    // the cue back to MOVE, even if the hand or head was in place earlier.
    enum class Defense { WAIT, MOVE, HOLD, RECOVER }

    fun defense(f:Fight)=when{
        !f.canDefend -> Defense.RECOVER
        f.qte<=0f -> Defense.WAIT
        f.lessonPoseReady -> Defense.HOLD
        else -> Defense.MOVE
    }

    fun depth(reach:Float)=(reach*.92f).coerceIn(.445f,.68f)

    // A short reach brings the model closer. Add clearance for its crown and
    // for head dips, keeping the centre between 23 and 29 degrees above level.
    fun rise(depth:Float,reach:Float,duck:Float):Float {
        val clearance=(.48f-reach).coerceAtLeast(0f)*.4f
        return depth*.43f + (clearance+duck.coerceAtLeast(0f)).coerceAtMost(depth*.11f)
    }

    // Match the original 35-degree horizontal span as the panel moves closer.
    fun width(depth:Float,rise:Float)=.64f*hypot(depth,rise)
}
