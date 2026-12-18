package dev.naiquan

import com.pico.spatial.core.math.Vector3 as V
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** World-space shop reaction. No bout clock, hit or sale can run during it. */
internal class MasterRage {
    private var elapsed = DURATION
    val active get() = elapsed < DURATION
    val progress get() = (elapsed / DURATION).toFloat()

    fun start() { if (!active) elapsed = 0.0 }
    fun reset() { elapsed = DURATION }
    fun step(dt: Float, visible: Boolean, onFirstFrame: () -> Unit = {}): Boolean {
        if (!active || !visible || !dt.isFinite() || dt <= 0f) return false
        // A cold load or headset removal can take longer than the audio queue.
        if (elapsed == 0.0) onFirstFrame()
        elapsed = (elapsed + dt.coerceAtMost(.08f)).coerceAtMost(DURATION)
        return !active
    }

    private companion object { const val DURATION = 2.6 }
}

/** Normalized shop clock. The hands land at 51%, catch the rim, then lift
 * the left end. Both the prop animation and its sound use the same cue. */
internal object MasterFlip {
    const val LIFT=.56f
    const val LANDING=.55f
    fun toss(rage:Float)=((rage-LIFT)/.385f).coerceIn(0f,1f)
    // tt_counter.glb is authored around the eye origin. Rotate around the
    // cabinet's centre of mass, never around that origin or the player's head.
    val pivot=V(0f,-.604f,-.40f)
    fun counter(t:Float)=pivot+V(1.56f*t,1.90f*t-4.32f*t*t,-.63f*t)
    // Solve for the upside-down cabinet striking the measured floor. The
    // top surface is 29 cm above its pivot before it turns over.
    fun impact(floor:Float):Float {
        val drop=(pivot.y-.29f-floor).coerceAtLeast(0f)
        return (1.9f+sqrt(1.9f*1.9f+4f*4.32f*drop))/(2f*4.32f)
    }
    fun debris(t:Float,slot:Float,seed:Int):V {
        val speed=1.96f+.18f*(seed%4)
        return V((1.16f+slot*2.7f)*t,speed*t-4.32f*t*t,-(.28f+.16f*(seed%3))*t)
    }

    // A player may have turned around with unpaid goods. Cross on an arc
    // around the observer instead of passing through their headset.
    fun leap(from:V,to:V,head:V,t:Float):V {
        val a=from-head
        val b=to-head
        val first=atan2(a.x,a.z)
        val turn=atan2(b.x,b.z)-first
        val angle=first+atan2(sin(turn),cos(turn))*t
        val r0=hypot(a.x,a.z).coerceAtLeast(.52f)
        val r1=hypot(b.x,b.z)
        val radius=r0+(r1-r0)*t
        return V(head.x+sin(angle)*radius,from.y+(to.y-from.y)*t+.66f*t*(1f-t),
            head.z+cos(angle)*radius)
    }
}
