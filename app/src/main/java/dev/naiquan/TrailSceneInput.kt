package dev.naiquan

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3 as V
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** All positions are stationary world metres. Only a real release can buy or
 * throw an item. A missing pose, changed source or menu transition cancels. */
internal class TrailSceneInput {
    internal data class Hand(
        val palm: V, val fist: Boolean, val pinch: Pair<V,Boolean>? = null,
        val ray: ControllerRay? = null, val panel: Float = Float.POSITIVE_INFINITY,
        val roll: V? = null
    ) {
        val down get() = ray?.pressed ?: (pinch?.second == true)
        val aim get() = ray?.direction ?: pinch?.let { it.first - palm }
    }

    private class Side(val id: Int) {
        var hand: Hand? = null
        var armed = false
        var edge = false
        var continuous = false
        // A rolling window catches the fast end of a jab even after a slow
        // wind-up. Never infer a stroke across a lost pose or source switch.
        private val palms = Array(12){ V.ZERO }
        private val heads = Array(palms.size){ V.ZERO }
        private val times = FloatArray(palms.size)
        private var count = 0
        private var next = 0
        private var clock = 0f
        private var withdraw = 0f

        fun clearStroke(newRoom: Boolean = false) {
            count = 0
            clock = 0f
            if (newRoom) withdraw = 0f
        }

        fun sample(next: Hand?, dt: Float) {
            val old = hand
            continuous = next != null && old != null && (old.ray == null) == (next.ray == null) &&
                plausibleGloveStep(V.distance(next.palm, old.palm), dt)
            if (!continuous) {
                armed = false
                clearStroke()
            }
            hand = next
            edge = armed && next?.down == true && next.ray?.down != false
            // A fist opening over a stand can briefly look like a pinch.
            // Require a released hand before the next bare-hand pickup.
            if (next?.down == true || next?.fist == true && next.ray == null) armed = false
            else if (next?.pinch != null || next?.ray != null) armed = true
        }

        fun strike(master: V, head: V, scale: Float, dt: Float): Boolean {
            val h = hand
            if (h == null || !h.fist || h.ray?.pressed == true) {
                clearStroke()
                return false
            }
            val p = h.palm
            val radius = .206f * scale
            if (V.distance(master,p) < withdraw) return false
            withdraw = 0f
            clock += dt
            for (i in 1..count) {
                val idx = (next + palms.size - i) % palms.size
                val span = clock - times[idx]
                if (span > .135f) break
                val start = palms[idx]
                val length = V.distance(p,start)
                if (length < .066f * scale || length < .78f * span) continue
                // A step towards the counter with the hand at rest is not a punch.
                val travel = p - start
                if (V.dot(travel - (head - heads[idx]),travel) < .054f * scale * length) continue
                val u = (V.dot(master-start,travel)/(length*length)).coerceIn(0f,1f)
                val nearest = V.distance(start + travel*u,master)
                if (nearest > radius || V.distance(start,master)-nearest < .037f * scale) continue
                withdraw = minOf(radius + .022f*scale,nearest + .082f*scale)
                return true
            }
            palms[next] = p
            heads[next] = head
            times[next] = clock
            next = (next + 1) % palms.size
            count = minOf(count + 1,palms.size)
            return false
        }
    }

    private val left = Side(-1)
    private val right = Side(1)
    private val sides = arrayOf(left,right)
    private var key: Any? = null
    private var owner: Side? = null
    private var cooldown = 0f
    private var startHead = V.ZERO
    private var startItem = V.ZERO
    private var startDir = V.ZERO
    private var startRoll: V? = null
    private var previousHead = V.ZERO
    private var controller = false
    private var gripTime = 0f
    private var range = 0f
    private var raySide = 0
    private val toss = Toss()
    var heldIndex = -1; private set
    var heldPosition: V? = null; private set
    var heldRotation: Quat? = null; private set
    var hoverIndex = -1; private set
    var confirmHover = false; private set
    var controllerBeamStart: V? = null; private set
    var controllerBeamEnd: V? = null; private set
    var throwOrigin: V? = null; private set
    var throwVelocity: V? = null; private set
    var thrownIndex = -1; private set
    var strikeSide = 0; private set

    private fun release() {
        heldIndex = -1
        heldPosition = null
        heldRotation = null
        owner = null
        confirmHover = false
        for (side in sides) side.clearStroke()
        cooldown = .18f
    }

    private fun clearFrame() {
        controllerBeamStart = null
        controllerBeamEnd = null
        raySide = 0
        hoverIndex = -1
        strikeSide = 0
        thrownIndex = -1
        throwOrigin = null
        throwVelocity = null
    }

    fun reset() {
        key = null
        clearFrame()
        release()
        for (side in sides) {
            side.sample(null, 0f)
            side.clearStroke(newRoom=true)
        }
    }

    fun update(g: Club, dt: Float, stationKey: Any, targets: List<V>, confirmPoint: V,
               masterCenter: V?, scale: Float): Int {
        val m = g.motion
        val keys = g.arena.keys
        val held = owner != null
        if (!m.headValid || m.originChanged || keys.systemOverlay || g.loading ||
            g.error.isNotEmpty() || g.page != Page.TRAIL) {
            reset()
            if (held) keys.pointProp(0,null,true)
            return -1
        }
        fun read(side: Side): Hand? {
            val l = side === left
            if (!held && masterCenter != null) m.shopFist(l)?.let { return Hand(it,true) }
            val palm = m.trailPalm(l) ?: return null
            val pad = if (l) m.leftController else m.rightController
            if (pad) {
                val ray = m.controllerRay(l) ?: return null
                return Hand(palm,m.reliableGrip(l),ray=ray,panel=keys.panelDistance(ray),
                    roll=if (ray.pressed) m.trailRollAxis(l) else null)
            }
            if (if (l) m.leftOnKey else m.rightOnKey) return null
            val pinch = m.surveyPinch(l,side.hand?.down == true)
            return Hand(palm,m.reliableGrip(l),pinch,
                roll=if (pinch?.second == true) m.trailRollAxis(l) else null)
        }
        val result = step(dt,stationKey,targets,confirmPoint,masterCenter,m.head,
            read(left),read(right),keys.canGrabProp,scale)
        keys.pointProp(raySide,controllerBeamEnd,held || owner != null || result != -1)
        return result
    }

    /** Tokens: -1 idle, -2 punch, -3 carried away, -4 thrown, >=0 confirmed
     * slot. The shop controller, not this transient recogniser, saves warnings. */
    internal fun step(dt: Float, stationKey: Any, targets: List<V>, confirm: V, master: V?,
                      head: V, a: Hand?, b: Hand?, ready: Boolean = true, scale: Float = 1f): Int {
        clearFrame()
        if (dt !in .0001f.. .115f || !head.isFinite() || !confirm.isFinite()) {
            reset()
            return -1
        }
        if (key != stationKey || V.distance(head,previousHead) > .08f + 6f*dt) {
            reset()
            key = stationKey
        }
        previousHead = head
        cooldown -= dt
        left.sample(a,dt)
        right.sample(b,dt)
        val held = owner
        if (held != null) {
            val h = held.hand
            if (h == null || !held.continuous || (h.ray != null) != controller || h.aim == null ||
                heldIndex !in targets.indices || V.distance(startItem,targets[heldIndex]) > .04f) {
                release()
                return -1
            }
            gripTime += dt
            val ray = h.ray
            val p = if (ray == null) h.pinch!!.first else {
                val toward = V.dot(confirm-ray.origin,ray.direction)
                val onRay = ray.origin + ray.direction*toward
                val aimDish = toward > 0f && V.distance(onRay,confirm) < (if(confirmHover).116f else .092f)*scale &&
                    V.distance(ray.origin+ray.direction*range,startItem) > .074f*scale
                (if (aimDish) onRay else ray.origin + ray.direction*range).also { beam(held,ray,it) }
            }
            heldRotation = turn(startDir,h.aim!!,startRoll,h.roll)
            // A little hysteresis keeps a shaky trigger release on the tray.
            // Pulling a product horizontally toward the face is inspection.
            val near=V.distance(p,confirm)<(if(confirmHover).124f else .106f)*scale
            val lowered=ray!=null || p.y-confirm.y<(if(confirmHover).082f else .067f)*scale
            confirmHover = near && lowered && V.distance(p,startItem) > .074f*scale && gripTime>=.07f
            heldPosition = if(confirmHover)confirm else p
            val velocity = toss.sample(h.palm,dt)
            val away = head - startHead
            if (master != null && gripTime > .25f && hypot(away.x,away.z) > .70f &&
                hypot(p.x-startItem.x,p.z-startItem.z) > .60f) {
                throwOrigin = p
                release()
                return -3
            }
            if (h.down) return -1
            // A pose can return before the first digital/analog sample. Do
            // not turn a tracking interruption over the dish into a payment.
            if (ray != null && !ray.releaseConfirmed) {
                release()
                return -1
            }
            val result = when {
                confirmHover && gripTime >= .07f -> heldIndex
                master != null && velocity != null && gripTime >= .095f &&
                    V.distance(p,confirm) > .12f*scale && V.distance(p,startItem) > .13f*scale -> {
                    thrownIndex = heldIndex
                    throwOrigin = p
                    throwVelocity = velocity
                    -4
                }
                else -> -1
            }
            release()
            return result
        }
        if (!ready || cooldown > 0f) {
            for (s in sides) s.clearStroke()
            return -1
        }
        for (side in sides) {
            val h = side.hand ?: continue
            val ray = h.ray
            if (ray == null && (h.fist || h.pinch == null)) continue
            var pick = -1
            var best = .073f*scale
            for (i in targets.indices) {
                val t = targets[i]
                val cursor = if (ray == null) h.pinch!!.first else {
                    val d = V.dot(t-ray.origin,ray.direction)
                    if (d >= h.panel) continue
                    ray.origin + ray.direction*d.coerceAtLeast(0f)
                }
                val miss = V.distance(t,cursor)
                if (miss < best) { pick = i; best = miss }
            }
            if (pick < 0 || hoverIndex >= 0 && !side.edge) continue
            hoverIndex = pick
            val target = targets[pick]
            if (ray != null) beam(side,ray,target)
            if (!side.edge) continue
            owner = side
            controller = ray != null
            startDir = h.aim!!
            startRoll = h.roll
            startHead = head
            startItem = target
            gripTime = 0f
            if (ray != null) range = V.distance(ray.origin,target)
            heldIndex = pick
            heldPosition = target
            toss.start(h.palm)
            return -1
        }
        if (master != null) {
            for (side in sides) {
                if (!side.strike(master,head,scale,dt)) continue
                strikeSide = side.id
                release()
                return -2
            }
        }
        return -1
    }

    private fun beam(side: Side, ray: ControllerRay, end: V) {
        raySide = side.id
        controllerBeamStart = ray.origin
        controllerBeamEnd = end
    }

    private fun turn(from: V, to: V, initial: V?, current: V?): Quat? {
        if (from.length() < .01f || to.length() < .01f) return null
        val a = from.normalize()
        val b = to.normalize()
        val n = V.cross(a,b)
        val w = 1f + V.dot(a,b)
        val length = sqrt(V.dot(n,n)+w*w)
        if (length < .001f) return null
        val swing = Quat(n.x/length,n.y/length,n.z/length,w/length)
        if (initial == null || current == null) return swing
        fun project(p: V) = p - b*V.dot(p,b)
        val start = project(swing.rotateVector(initial))
        val end = project(current)
        if (start.length() < .01f || end.length() < .01f) return swing
        val half = .5f*atan2(V.dot(b,V.cross(start,end)), V.dot(start,end))
        val axis = b*sin(half)
        return Quat(axis.x,axis.y,axis.z,cos(half))*swing
    }

    /** Track the measured palm, never the end of a pointer. Three or more
     * observations with coherent travel are needed even for a fast toss. */
    private class Toss {
        private val points = Array(12) { V.ZERO }
        private val times = FloatArray(points.size)
        private var next = 0
        private var time = 0f
        private var recent: V? = null
        fun start(p: V) {
            points[0] = p
            times.fill(-1f)
            times[0] = 0f
            next = 1
            time = 0f
            recent = null
        }
        fun sample(p: V, dt: Float): V? {
            time += dt
            val prev = (next+points.size-1)%points.size
            val last = points[prev]
            // The trigger release can arrive one frame after the last pose.
            if (V.distance(p,last) < .001f) return recent?.takeIf { time-times[prev] <= .032f }
            if (!plausibleGloveStep(V.distance(p,last),time-times[prev])) {
                start(p)
                return null
            }
            var velocity: V? = null
            for (step in 2 until points.size) {
                val i = (next+points.size-step)%points.size
                val span = time - times[i]
                if (span > .105f) break
                val delta = p - points[i]
                if (delta.length() >= .10f && delta.length() >= 1.5f*span &&
                    V.dot(p-last,delta) > .0005f && V.dot(last-points[i],delta) > .002f) {
                    velocity = delta/span
                    break
                }
            }
            points[next] = p
            times[next] = time
            next = (next+1)%points.size
            recent = velocity
            return velocity
        }
    }
}
