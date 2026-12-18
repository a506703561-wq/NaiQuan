package dev.naiquan

import com.pico.spatial.core.math.Vector3 as V
import kotlin.math.abs
import kotlin.math.min

/** Extra evidence for physical dodges. A knee lift on its own is neither a
 * duck nor a sidestep. Learn the neutral pose only between enemy attacks. */
internal class TrackerStance {
    private var time = 0L
    private var since = 0L
    private var samples = 0
    private var settled = false
    private var lastHip: V? = null
    private var hips: V? = null
    private var lateral: V? = null
    private var feet: Footing? = null
    private var lastShift = 0f
    private var lastDrop = 0f
    var offset = 0f
        private set
    var drop = 0f
        private set

    fun reset() {
        time = 0L
        since = 0L
        samples = 0
        settled = false
        lastHip = null
        hips = null
        lateral = null
        feet = null
        lastShift = 0f
        lastDrop = 0f
        offset = 0f
        drop = 0f
    }

    fun observe(stamp: Long, pelvis: V?, leftKnee: V?, rightKnee: V?,
                leftAnkle: V?, rightAnkle: V?, axis: V, neutral: Boolean) {
        if (pelvis == null || !pelvis.isFinite() || !axis.isFinite() || stamp <= 0L) return reset()
        if (stamp == time) return
        val gap = stamp - time
        val prior = lastHip
        // Reacquisition and large frame-of-reference jumps require a fresh
        // neutral stance. They cannot become an instant successful dodge.
        if (prior != null && (gap !in 1L..110L ||
            V.distance(prior, pelvis) > min(.27f, .042f + .0055f * gap))) reset()
        // Time spent under attack cannot turn a single reacquired sample into
        // a calibrated reference. Head-only dodging remains live throughout.
        if (!settled && !neutral) return reset()
        time = stamp
        lastHip = pelvis
        drop = 0f
        offset = 0f
        val previous = hips
        if (previous == null || !settled && V.distance(previous, pelvis) > .04f) {
            hips = pelvis
            since = stamp
            samples = 0
            feet = null
        }
        val base = checkNotNull(hips)
        val drift = (.0026f * gap).coerceIn(0f, .25f)
        if (neutral) {
            if (!settled) samples++
            val alpha = if (settled) drift else 1f / samples
            hips = base + (pelvis - base) * alpha
            if (samples >= 3 && stamp - since >= 90L) settled = true
            // Freeze the last neutral axis during a strike. A moving target
            // must not reproject a forward step into a sideways dodge.
            lateral = axis
        }
        val side = lateral ?: return
        val shift = V.dot(pelvis - base, side)
        var signed = .90f * shift
        var descent = 0f
        if (leftKnee == null || rightKnee == null || leftAnkle == null || rightAnkle == null ||
            !leftKnee.isFinite() || !rightKnee.isFinite() ||
            !leftAnkle.isFinite() || !rightAnkle.isFinite()) {
            feet = null
        } else {
            // Measure the extra path around each bent knee relative to straight.
            fun flex(knee: V, ankle: V) =
                V.distance(pelvis, knee) + V.distance(knee, ankle) - V.distance(pelvis, ankle)
            val fold = .5f * (flex(leftKnee, leftAnkle) + flex(rightKnee, rightAnkle))
            val planted = feet
            if (planted?.settled == true) {
                val l = leftAnkle - planted.left
                val r = rightAnkle - planted.right
                // Opposing foot movements are usually a pivot. A step may
                // still leave the trailing foot planted within sensor noise.
                val direction = if (shift < 0f) -1f else 1f
                val ls = V.dot(l, side) * direction
                val rs = V.dot(r, side) * direction
                if (min(ls, rs) >= -.014f && ls + rs > 0f &&
                    abs(l.y) < .085f && abs(r.y) < .085f) {
                    signed += direction * min(.5f * (ls + rs), abs(shift)) * .22f
                }
                val lower = base.y - pelvis.y
                if (lower > .04f && abs(l.y) < .048f && abs(r.y) < .048f &&
                    abs(leftAnkle.y - rightAnkle.y) < .085f && fold - planted.bend > .018f) {
                    descent = (lower + min(0f, .5f * (l.y + r.y))) * 1.08f
                }
            }
            if (neutral) {
                if (planted == null || !planted.settled &&
                    (V.distance(leftAnkle, planted.left) > .045f ||
                     V.distance(rightAnkle, planted.right) > .045f)) {
                    feet = Footing(stamp, leftAnkle, rightAnkle, fold)
                } else planted.learn(stamp, leftAnkle, rightAnkle, fold, drift)
            } else if (planted?.settled != true) feet = null
        }
        if (!settled) return
        // Confirm on a second distinct body sample. A repeated render frame
        // cannot confirm a spike, and returning to rest clears it immediately.
        if (signed * lastShift > 0f) offset = min(abs(signed), abs(lastShift))
        drop = min(descent, lastDrop).coerceAtLeast(0f)
        lastShift = signed
        lastDrop = descent
    }

    /** The leg pair can reappear while the waist stayed continuously valid. */
    private class Footing(val since: Long, var left: V, var right: V, var bend: Float) {
        private var count = 1
        var settled = false
            private set

        fun learn(stamp: Long, l: V, r: V, fold: Float, drift: Float) {
            if (!settled) count++
            val alpha = if (settled) drift else 1f / count
            left = left + (l - left) * alpha
            right = right + (r - right) * alpha
            bend += (fold - bend) * alpha
            if (count >= 3 && stamp - since >= 90L) settled = true
        }
    }
}
