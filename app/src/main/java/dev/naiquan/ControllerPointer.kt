package dev.naiquan

import com.pico.spatial.core.math.Vector3 as V
import kotlin.math.abs

/** Panel coordinates are in metres, with +Y up. Do not assume a front-facing
 * panel: the two side decks and the in-match controls are tilted. */
internal data class PanelPoint(val x:Float, val y:Float, val distance:Float)

internal fun aimPanel(origin:V, direction:V, center:V, right:V, up:V, normal:V,
                      width:Float, height:Float):PanelPoint? {
    val facing=V.dot(direction,normal)
    if(!facing.isFinite() || facing>=-.025f || width<=0f || height<=0f)return null
    val distance=V.dot(center-origin,normal)/facing
    if(distance !in 0f..4f)return null
    val delta=origin+direction*distance-center
    val x=V.dot(delta,right)
    val y=V.dot(delta,up)
    if(!(abs(x)<=width*.5f+.005f && abs(y)<=height*.5f+.005f))return null
    return PanelPoint(x,y,distance)
}

/** A different attachment can materialise directly under the old contact.
 * Project the spent press into the replacement layout, including tilted panels.
 * Only that region is muted. Other buttons retain normal repeat speed. */
internal class MenuContact {
    private var eye = V.ZERO
    private var direction: V? = null
    private var shownAt: Long? = null

    fun capture(head: V, contact: V) {
        eye = head
        val delta = contact - head
        direction = if (delta.length() > .001f) delta.normalize() else null
        shownAt = null
    }

    fun layout(now: Long, ready: Boolean) {
        if (direction == null) return
        if (!ready) shownAt = null
        else if (shownAt == null) shownAt = now
    }

    fun project(now: Long, center: V, right: V, up: V, normal: V, width: Float, height: Float): PanelPoint? {
        val ray = direction ?: return null
        if (shownAt?.let { now - it >= 480L } == true) {
            direction = null
            return null
        }
        return aimPanel(eye, ray, center, right, up, normal, width + .04f, height + .04f)
    }
}

/** Only a fresh trigger squeeze can start an action. In particular a held
 * trigger may cross a button, change pages or come back from a system prompt. */
internal class TriggerLatch {
    private var held=false
    private var blocked=false
    val awaitingRelease get() = blocked
    var nativeUntil=0L
        private set

    fun sample(now:Long, tracked:Boolean, allowed:Boolean, down:Boolean, pressed:Boolean,
               releaseConfirmed:Boolean = !pressed && !down):Boolean {
        // A reset or a stale pose can synthesize pressed=false. Only a real
        // neutral action may rearm a trigger captured on the previous page.
        if(!tracked || !allowed || !pressed && !releaseConfirmed){
            if(held || pressed)nativeUntil=now+180L
            blocked=held || pressed || blocked
            held=false
            return false
        }
        // A press that spanned a page load may have gone out of view. The
        // first actual release can still be echoed by the platform afterwards.
        if(!pressed && blocked){
            nativeUntil=now+180L
            blocked=false
        }
        val fire=down && !held && !blocked
        if(pressed || held || down)nativeUntil=now+180L
        held=pressed
        return fire
    }
}

/** Only the button which received this pointer's down can accept its up.
 * Initial-pass release precedes Button's click in the same dispatch. */
internal class NativeTap {
    enum class Source { POINTER, CONFIRM, INDIRECT }
    private var source = Source.POINTER
    private var owner: Long? = null
    val pressed get() = owner != null
    private var releasedAt: Long? = null

    fun down(pointer: Long, source: Source = Source.POINTER): Boolean {
        if (owner != null) return false
        this.source = source
        releasedAt = null
        owner = pointer
        return true
    }

    fun up(pointer: Long, now: Long, source: Source = Source.POINTER) {
        if (this.source != source || owner != pointer) return
        owner = null
        releasedAt = now
    }

    fun consume(now: Long): Boolean {
        val release = releasedAt ?: return false
        releasedAt = null
        return now - release in 0..100L
    }

    fun cancel(source: Source? = null) {
        if (source != null && this.source != source) return
        owner = null
        releasedAt = null
    }
}

/** Keep a pinch which actually participated in a click across short gaps
 * in hand tracking. A resting second hand is not a reason to block input. */
internal class PinchRelease {
    var held = false
        private set
    var side = 0
        private set
    private var seenAt = 0L
    private var openAt: Long? = null

    fun capture(now: Long, hand: Int = side) {
        side = hand
        held = true
        seenAt = now
        openAt = null
    }

    // A near index may become visible during a far pinch. Never allow the
    // same physical gesture to supply the next page's first poke.
    fun blocksPoke(left: Boolean) = held && side == (if (left) -1 else 1)

    fun sample(now: Long, down: Boolean?) {
        if (!held) return
        when (down) {
            true -> capture(now)
            false -> {
                seenAt = now
                if (openAt == null) openAt = now
                if (now - requireNotNull(openAt) >= 45L) held = false
            }
            null -> {
                openAt = null
                if (now - seenAt > 500L) held = false
            }
        }
    }
}

/** Begin both guards when the new layout is usable. Direct input has a
 * shorter guard because it also requires an independently measured edge.
 * A stalled or hidden frame must not count as neutral samples. */
internal class PageClickGate {
    var waitingForLayout = false
        private set
    var blockNative = false
        private set
    var blockDirect = false
        private set
    private var visibleAt = 0L
    private var neutralAt: Long? = null
    private var nativeNeutralAt: Long? = null
    private var lastFrame = 0L

    fun replace() {
        waitingForLayout = true
        blockNative = true
        blockDirect = true
        neutralAt = null
        nativeNeutralAt = null
    }

    fun sample(now: Long, interactive: Boolean, down: Boolean, pinchHeld: Boolean = false) {
        if (!blockNative) return
        if (!interactive) {
            replace()
            return
        }
        if (!waitingForLayout && now - lastFrame > 260L) replace()
        lastFrame = now
        if (waitingForLayout) {
            waitingForLayout = false
            visibleAt = now
        }
        if (down) {
            neutralAt = null
            nativeNeutralAt = null
            return
        }
        val neutral = neutralAt ?: now.also { neutralAt = it }
        if (now - visibleAt >= 110L && now - neutral >= 45L) blockDirect = false
        if (pinchHeld) {
            nativeNeutralAt = null
            return
        }
        val nativeNeutral = nativeNeutralAt ?: now.also { nativeNeutralAt = it }
        if (now - visibleAt >= 240L && now - nativeNeutral >= 180L) blockNative = false
    }
}
