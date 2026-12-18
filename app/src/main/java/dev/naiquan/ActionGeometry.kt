package dev.naiquan

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

/** Values in metres. Lock the neutral origin in Motion while an attack is live.
 * Entry and release differ slightly to tolerate a small wobble at contact. */
internal class EvasionTravel {
    var duck = false; private set
    var lean = false; private set
    var progress = 0f; private set
    var remainingCm = 0; private set
    fun clear() {
        duck = false
        lean = false
        progress = 0f
        remainingCm = 0
    }
    fun update(move:Dodge, vertical:Float, horizontal:Float, duckThreshold:Float, leanThreshold:Float) {
        if (!vertical.isFinite() || !horizontal.isFinite()) { clear(); return }
        val down = duckThreshold.coerceIn(.085f,.145f)
        val across = leanThreshold.coerceIn(.075f,.14f)
        duck = vertical >= down * (if (duck && move == Dodge.DUCK) .84f else 1f)
        lean = abs(horizontal) >= across * (if (lean && move == Dodge.LEAN) .84f else 1f)
        if (move == Dodge.NONE) { progress = 0f; remainingCm = 0; return }
        val goal = if (move == Dodge.DUCK) down else across
        val measured = if (move == Dodge.DUCK) max(0f,vertical) else abs(horizontal)
        val done = if (move == Dodge.DUCK) duck else lean
        progress = if (done) 1f else (measured/goal).coerceIn(0f,1f)
        remainingCm = if (done) 0 else ceil((goal-measured)*100f-.0001f).toInt().coerceAtLeast(1)
    }
}

/** The eyes select the one visible airborne target. The glove still has to
 * complete a measured punch in the forward corridor at arm's length. */
internal object AirPunch {
    fun aimed(depth:Float,error:Float,eyes:Boolean):Boolean =
        depth>.1f && error.isFinite() && error>=0f && error <= depth * (if(eyes).146f else .192f)

    fun reaches(p:HandPoint,reach:Float):Boolean {
        val arm=reach.coerceIn(.36f,.82f)
        return p.z>=arm*.38f && abs(p.x)<=arm*.66f &&
            p.y in (-arm*.65f)..(arm*1.08f)
    }
}
