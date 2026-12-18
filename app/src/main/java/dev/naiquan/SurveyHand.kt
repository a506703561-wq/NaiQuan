package dev.naiquan

import com.pico.spatial.core.math.Vector3 as V

/** A real thumb/index contact or an SDK pinch may independently survive
 * occlusion. The latter must still be a current pose from this hand. */
internal fun surveyGrip(head: V, palm: V?, index: V?, thumb: V?, pose: V?,
                        strength: Float?, down: Boolean): Pair<V, Boolean>? {
    val native = strength?.takeIf { it in 0f..1f }
    val strong = native != null && native >= if (down) .38f else .72f
    if (palm != null && index != null && thumb != null) {
        val span = V.distance(index, thumb)
        if (span in 0f.. .21f) {
            val middle = (index + thumb) * .5f
            val close = span <= if (down) .044f else .029f
            val pressed = close || strong && span < .062f
            // Closing a fist into the palm is not a pinch.
            if (pressed && !strong && V.distance(middle, palm) < .03f) return null
            return middle to pressed
        }
    }
    if (native == null || pose == null || !pose.isFinite() ||
        V.distance(pose, head) !in .08f..1.45f ||
        palm != null && V.distance(pose, palm) !in .012f.. .21f) return null
    return pose to strong
}

/** Only a fresh open-to-closed transition may take a rope. A few frames of
 * hidden fingers at contact must not forget the open hand, nor replay a pose. */
internal class SurveyHand(val side: Int) {
    var point: V? = null
        private set
    var down = false
        private set
    private var armed = false
    private var seenAt = 0L

    fun clear() {
        point = null
        down = false
        armed = false
        seenAt = 0L
    }

    fun read(sample: Pair<V, Boolean>?, owner: Int, now: Long) {
        if (owner != side && now - seenAt > 120L) clear()
        point = null
        if (sample == null) return
        seenAt = now
        val held = down
        down = sample.second
        if (!down) armed = true
        // A hand already pinched over a map/button should not compete
        // with a fresh pinch by the other hand after leaving the panel.
        if (armed && (!down || !held || owner == side)) point = sample.first
    }
}
