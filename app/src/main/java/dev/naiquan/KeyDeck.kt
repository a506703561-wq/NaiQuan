package dev.naiquan

import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3 as V
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max

internal const val ASSIST_SECONDS = 1.25f

/**
 * Attachment panels share the fixed world origin. Keep input on their stationary
 * base and move the cap independently, so pushing it cannot move its own target.
 * All coordinates in this class are metres except the measured Compose bounds.
 */
internal class KeyDeck(private val game: Club) {
    private companion object {
        const val BASE = .0035f
        const val TRAVEL = .014f
        const val TOP = BASE + TRAVEL
        const val RELEASE = TOP + .009f
        const val CONTACT = TOP - TRAVEL * .78f
    }

    class Key(val panel: String, val revision: Int, val strip: Float) {
        val tap = NativeTap()
        var pinchSide = 0
        var bounds = Rect.Zero
        var enabled = false
        var allowDwell = false
        var invoke: (() -> Unit)? = null
        var rayDown = false
        var rayOver = false
        var covered = false
        var pressure by mutableFloatStateOf(0f)
        var liftPx by mutableFloatStateOf(0f)
        var proximity by mutableFloatStateOf(0f)
        var heldUntil = 0L
        var suppressClickUntil = 0L
        var velocity = 0f
        var x = 0f
        var y = 0f
        var w = 0f
        var h = 0f
        fun hasPoint(px: Float, py: Float, pad: Float = 0f) =
            abs(px - x) <= w * .5f + pad && abs(py - y) <= h * .5f + pad
    }

    private class Finger {
        var previous: V? = null
        val stroke = PokeStroke()
        var target: Key? = null
        var engaged = false
        var force = 0f
        var hover = 0f
        fun clear() {
            previous = null
            stroke.clear()
            target = null
            engaged = false
            force = 0f
            hover = 0f
        }
    }

    // The menu follows the player when re-centred. A change of depth alone
    // says nothing about whether the fingertip itself moved towards a button.
    internal class PokeStroke {
        private var front: V? = null
        fun clear() { front = null }
        fun travel(tip: V, normal: V) = front?.let { V.dot(it - tip, normal) } ?: 0f
        fun sample(tip: V, center: V, normal: V): Boolean {
            val depth = V.dot(tip - center, normal)
            if (depth >= RELEASE) front = tip
            if (depth > CONTACT || travel(tip, normal) < .014f) return false
            clear()
            return true
        }
    }

    // A poke belongs to the hand, even when the action replaces the whole
    // menu. Wait for that finger to withdraw from the original stationary bed.
    internal class Press {
        private var origin = V.ZERO
        private var normal = V.ZERO
        private var captured = false
        private var withdrawing = false
        private var tipAtPress: V? = null
        private var palmAtPress: V? = null
        private var headAtPress = V.ZERO
        private var lobby = false
        val spent get() = tipAtPress != null
        private var clearSince: Long? = null
        private var lastSample = 0L
        var held = false
            private set
        fun capture(center: V, axis: V) {
            // An occlusion can make held false. A new panel must never turn a
            // committed press into an ordinary two-frame hover in that gap.
            if (spent) return
            origin = center
            normal = axis
            captured = true
            withdrawing = false
            held = true
        }
        // A successful action can remove the entire old plane. Keep its
        // contact until the same finger makes a sustained, measured retreat.
        // Rebase the captured plane once per tracking-origin jump.
        fun commit(center: V, axis: V, tip: V, head: V, palm: V? = null, fromLobby: Boolean = false) {
            if (spent) return
            capture(tip + axis * max(0f, V.dot(center - tip, axis)), axis)
            tipAtPress = tip
            palmAtPress = palm
            headAtPress = head
            lobby = fromLobby
            clearSince = null
        }
        fun update(tip: V?, recentered: Boolean = false, now: Long = 0L,
                   head: V = V.ZERO, fresh: Boolean = true, palm: V? = null,
                   clearOfKeys: Boolean = true) {
            if (spent) {
                held = tip != null
                if (recentered) {
                    val shift = head - headAtPress
                    origin += shift
                    palmAtPress = palmAtPress?.plus(shift)
                    headAtPress = head
                }
                if (tip == null || recentered || !clearOfKeys || now - lastSample > 85L) clearSince = null
                if (tip == null || !fresh || recentered || !clearOfKeys) return
                lastSample = now
                // Only rebase on a real tracking-origin change. Moving the
                // head towards a stationary hand is never a release signal.
                val travel = tip - origin
                val lift = V.dot(travel, normal)
                val start = palmAtPress
                val palmMotion = if (start != null && palm != null) palm - start else null
                // Curling and extending just the index can travel over 6 cm.
                // Require the palm to come back with it. Lowering the whole
                // arm away from the panel is also a deliberate withdrawal.
                val side = travel.length() >= .090f && !lobby
                val backed = when {
                    lobby -> lift >= .080f
                    side -> lift >= .032f
                    else -> lift >= .054f
                }
                val palmBack = when {
                    palmMotion != null -> V.dot(palmMotion, normal) >=
                        (if (lobby) .048f else if (side) .018f else .027f)
                    start != null || lobby -> lift >= .125f
                    else -> true
                }
                val lowered = travel.y <= -.16f && palmMotion != null && palmMotion.y <= -.13f
                if (!(backed && palmBack) && !lowered) {
                    clearSince = null
                    return
                }
                val since = clearSince ?: now.also { clearSince = it }
                if (now - since >= (if (lobby) 90L else 65L)) {
                    tipAtPress = null
                    palmAtPress = null
                    captured = false
                    held = false
                }
                return
            }
            // Losing a fingertip, even throughout a load, is not withdrawal.
            // Do not prevent the other hand from working while this one is absent.
            // A single noisy sample at the front edge is not a release.
            val outside = captured && tip != null && V.dot(tip - origin, normal) >= RELEASE
            if (recentered || outside && withdrawing) captured = false
            withdrawing = captured && outside
            held = captured && tip != null
        }
    }

    private class Panel {
        var bounds = Rect.Zero
        var visible = false
        var meter = 0f
        var center = V.ZERO
        var rightAxis = V.ZERO
        var upAxis = V.ZERO
        var normal = V.ZERO
        val keys = mutableListOf<Key>()
        val left = Finger()
        val right = Finger()
        fun reset() { left.clear(); right.clear() }

    }

    private val panels = listOf("left", "right", "center", "foot").associateWith { Panel() }
    private val leftPress = Press()
    private val rightPress = Press()
    private val pageClick = PageClickGate()
    private val lastContact = MenuContact()
    private val pinchRelease = PinchRelease()
    private val leftGrab = SurveyHand(-1)
    private val rightGrab = SurveyHand(1)
    private var surveyLive = false
    private var controllerHover:GazeFence.Pick?=null
    private var eyeSource = false
    internal var mapBounds = Rect.Zero
    private var mapPress: Press? = null
    private var pending: Key? = null
    private var revision = -1
    private var lockUntil = 0L
    private var frame = 0L
    private var seconds = 0f
    private var dwellTarget: Key? = null
    private var dwellTime = 0f
    private var dwellEyes = false
    private var dwellFired = false

    private fun ready() = !game.loading && !game.needsCenter && game.error.isEmpty() && revision == game.revision
    private fun Key.active() = enabled && invoke != null && revision == this@KeyDeck.revision &&
        w > 0f && h > 0f && w.isFinite() && h.isFinite()

    fun measure(id: String, rect: Rect) { panels.getValue(id).bounds = rect }
    // Check the latest measured fingertip against the displayed frame before
    // classifying the palm. A poke must not become a punch.
    fun overKey(tip: V): Boolean {
        if (!ready()) return false
        for (p in panels.values) {
            if (!p.visible) continue
            val delta = tip - p.center
            if (V.dot(delta, p.normal) !in -.11f.. .135f) continue
            val x = V.dot(delta, p.rightAxis)
            val y = V.dot(delta, p.upAxis)
            if (p.keys.any { it.active() && it.hasPoint(x, y, .008f) }) return true
        }
        return false
    }

    private data class Contact(val panel:Panel, val point:PanelPoint, val key:Key?)
    private class Pointer(val left:Boolean){
        val latch=TriggerLatch()
        var hover:Key?=null
        var dragging=false
    }
    private val pointers=arrayOf(Pointer(true),Pointer(false))
    var systemOverlay=false
    private var pointerPending:Key?=null

    private fun intersect(origin:V,direction:V):Contact? {
        if(!ready() || systemOverlay)return null
        var best:Contact?=null
        for(panel in panels.values){
            if(!panel.visible)continue
            val point=aimPanel(origin,direction,panel.center,panel.rightAxis,panel.upAxis,panel.normal,
                panel.meter*panel.bounds.width,panel.meter*panel.bounds.height) ?: continue
            if(point.distance >= (best?.point?.distance ?: Float.POSITIVE_INFINITY))continue
            // Check exact bounds first so the small targeting tolerance does
            // not steal a neighbouring button. Ignore disabled/retired caps.
            val key=panel.keys.firstOrNull{it.active() && it.hasPoint(point.x,point.y)}
                ?: panel.keys.firstOrNull{it.active() && it.hasPoint(point.x,point.y,.004f)}
            best=Contact(panel,point,key)
        }
        return best
    }

    fun rayOverKey(origin:V,direction:V)=intersect(origin,direction)?.key!=null

    private var propSide = 0
    private var propEnd: V? = null
    private var propCaptured = false
    internal val canGrabProp get() = ready() && !systemOverlay && !pageClick.blockDirect &&
        frame >= lockUntil && pending == null && !leftPress.held && !rightPress.held
    internal fun panelDistance(ray: ControllerRay) =
        intersect(ray.origin, ray.direction)?.point?.distance ?: Float.POSITIVE_INFINITY

    /** Called after panel positioning. A physical object owns the press until
     * release, even when the captured hand crosses another button en route. */
    internal fun pointProp(side: Int, end: V?, captured: Boolean) {
        propSide = side
        propEnd = end
        propCaptured = captured
        if (!captured) return
        pending = null
        pointerPending = null
        lockUntil = maxOf(lockUntil, frame + 180L)
        for (panel in panels.values) {
            panel.reset()
            for (key in panel.keys) key.tap.cancel()
        }
    }

    fun canStartNativeMap():Boolean{
        val motion=game.motion
        if(!ready() || game.page!=Page.SCAN || systemOverlay || pageClick.blockNative || touchOutstanding ||
            !motion.headValid ||
            motion.originChanged || game.arena.walk.busy || frame<lockUntil)return false
        fun obscured(origin:V,direction:V):Boolean{
            val panel=intersect(origin,direction)?:return false
            return game.arena.walk.gaze.aim(origin,direction,game.floor,panel.point.distance)!=null
        }
        for(p in pointers){
            val ray=motion.controllerRay(p.left)?:continue
            if(ray.pressed)return !obscured(ray.origin,ray.direction)
        }
        return !obscured(motion.gazeOrigin,motion.gaze)
    }

    private fun releaseMap(p:Pointer){
        if(!p.dragging)return
        p.dragging=false
        game.arena.walk.end()
        lockUntil=maxOf(lockUntil,frame+180L)
    }

    /** Use the same measured rectangles as touch, including the map. A map
     * drag never clicks a button it travels over, even on the release frame. */
    private fun controllers(draw:(Int,V,V,Boolean,Boolean)->Unit){
        val motion=game.motion
        val enabled=ready() && !systemOverlay && motion.headValid && !motion.originChanged
        val center=panels.getValue("center")
        val walk=game.arena.walk
        val fence=walk.gaze
        val captured=fence.controllerSide
        controllerHover=null
        for(p in pointers){
            p.hover=null
            val ray=motion.controllerRay(p.left)
            val press=p.latch.sample(frame,ray!=null,enabled && (!pageClick.blockDirect || ray?.pressed!=true),
                ray?.down==true,ray?.pressed==true,ray?.releaseConfirmed==true)
            val side=if(p.left)-1 else 1
            if (game.page == Page.TRAIL && (propCaptured || propSide == side)) {
                val end = propEnd
                if (enabled && side == propSide && ray != null && end != null)
                    draw(side, ray.origin, end, true, ray.pressed)
                continue
            }
            // A captured ray follows its original handle even when crossing
            // the map or a button. Consume the release frame on both sides.
            if(captured!=0){
                if(captured==side){
                    val active=ray?.takeIf{enabled && game.page==Page.SCAN}
                    val handle=fence.controller(side,active,false,game.floor,seconds)
                    if(handle!=null && active!=null)
                        draw(side,active.origin,handle.world(),true,true)
                    lockUntil=maxOf(lockUntil,frame+230L)
                }
                continue
            }
            if(!enabled || ray==null){
                releaseMap(p)
                continue
            }
            if(fence.dragging)continue
            val hit=intersect(ray.origin,ray.direction)
            if(game.page==Page.SCAN && !walk.busy && !p.dragging &&
                (press || if(p.left)motion.leftController else motion.rightController)){
                val start=press && frame>=lockUntil && mapPress==null && pending==null &&
                    pointerPending==null && !leftPress.held && !rightPress.held
                val handle=fence.controller(side,ray,start,game.floor,seconds,
                    hit?.point?.distance ?: Float.POSITIVE_INFINITY)
                if(handle!=null){
                    controllerHover=handle
                    draw(side,ray.origin,handle.world(),true,fence.dragging)
                    if(fence.dragging)lockUntil=maxOf(lockUntil,frame+230L)
                    continue
                }
            }
            // A carried trigger must not highlight or depress the replacement
            // key either. A new squeeze is available as soon as it lifts.
            val key=hit?.key?.takeUnless { it.covered || pageClick.blockDirect || p.latch.awaitingRelease }
            val map=game.page==Page.SCAN && !mapBounds.isEmpty && center.visible &&
                hit?.panel===center && center.meter>0f
            if(p.dragging && (!ray.pressed || !map || !walk.busy))releaseMap(p)
            if(map && (p.dragging || press && frame>=lockUntil && !walk.busy && hit.key==null)){
                val x=(center.bounds.center.x+hit.point.x/center.meter-mapBounds.left)/mapBounds.width
                val y=(center.bounds.center.y-hit.point.y/center.meter-mapBounds.top)/mapBounds.height
                if(p.dragging)walk.drag(x,y)
                else p.dragging=walk.begin(x,y)
            }
            if(!walk.busy && !p.dragging){
                p.hover=key
                if(press && key!=null && pointerPending==null)pointerPending=key
            }
            // Hover/click is still live, including pause. Never paint a beam
            // across a target even if the moving glove passes over a key.
            if(!game.page.drawControllerPointer(hit!=null))continue
            val distance=hit?.point?.distance ?: 1.05f
            val length=(distance-if(key!=null).028f else .007f).coerceAtLeast(.02f)
            draw(if(p.left)-1 else 1,ray.origin,ray.origin+ray.direction*length,
                key!=null || p.dragging,ray.pressed)
        }
    }

    private fun GazeFence.Pick.world()=V(point.x,height,point.z)

    fun attach(key: Key) { panels.getValue(key.panel).keys.add(key) }
    fun detach(key: Key) {
        val panel = panels.getValue(key.panel)
        key.tap.cancel()
        panel.keys.remove(key)
        if (panel.left.target === key) panel.left.clear()
        if (panel.right.target === key) panel.right.clear()
        if (pending === key) pending = null
        if (dwellTarget === key) clearDwell()
        key.invoke = null
    }

    private val touchOutstanding get() = leftPress.spent || rightPress.spent || leftPress.held || rightPress.held
    private fun allowNative(key: Key, now: Long) = ready() && key.active() && !key.covered &&
        panels.getValue(key.panel).visible && !systemOverlay && !pageClick.blockNative &&
        !touchOutstanding && now >= lockUntil && now >= key.suppressClickUntil &&
        pointers.none { p -> now < p.latch.nativeUntil ||
            game.motion.controllerRay(p.left)?.let { it.pressed || p.latch.awaitingRelease } == true }

    fun nativeDown(key: Key, id: Long, source: NativeTap.Source = NativeTap.Source.POINTER) {
        val now = SystemClock.uptimeMillis()
        if (!allowNative(key, now)) return
        // A plane sliding across a stationary finger can also produce a
        // complete synthetic tap. Only the measured stroke owns near touch.
        val panel = panels.getValue(key.panel)
        fun near(tip: V?): Boolean {
            val d = (tip ?: return false) - panel.center
            return V.dot(d, panel.normal) in -.095f..RELEASE &&
                key.hasPoint(V.dot(d, panel.rightAxis), V.dot(d, panel.upAxis), .003f)
        }
        if (source == NativeTap.Source.POINTER &&
            (near(game.motion.leftPointer) || near(game.motion.rightPointer))) return
        if (!key.tap.down(id, source)) return
        if (source == NativeTap.Source.CONFIRM) {
            key.pinchSide = 0
            return
        }
        val left = game.motion.surveyPinch(true, false)?.second == true
        val right = game.motion.surveyPinch(false, false)?.second == true
        key.pinchSide = if (left == right) 0 else if (left) -1 else 1
    }

    fun nativeUp(key: Key, id: Long, source: NativeTap.Source = NativeTap.Source.POINTER) =
        key.tap.up(id, SystemClock.uptimeMillis(), source)

    fun ray(key: Key, semantics: Boolean = false) {
        val now = SystemClock.uptimeMillis()
        if (!semantics && !key.tap.consume(now)) return
        if (!allowNative(key, now)) return
        if (!semantics && key.pinchSide != 0) {
            pinchRelease.capture(now, key.pinchSide)
        }
        fire(key, now, if (semantics) "accessibility" else "native")
    }

    private fun fire(key: Key, now: Long, source: String) {
        if (pageClick.blockDirect || systemOverlay || !ready() || !key.active() || key.covered ||
            !panels.getValue(key.panel).visible || now < lockUntil) return
        if (game.page == Page.SCAN && (mapPress != null || game.arena.walk.busy)) return
        val action = key.invoke ?: return
        val poke = source == "poke"
        lockUntil = now + 105L
        key.heldUntil = now + 64L
        if (poke) key.suppressClickUntil = now + 320L
        key.pressure = 1f
        key.velocity = 0f
        game.audio.play("short", .34f)
        // Some actions replace only the contents of the same panel, without
        // incrementing Club.revision. Retire every concurrent down immediately.
        pageClick.replace()
        val panel = panels.getValue(key.panel)
        var contact = panel.center + panel.rightAxis * key.x + panel.upAxis * key.y
        if (source == "controller") {
            val aim = pointers.firstOrNull { it.hover === key && game.motion.controllerRay(it.left)?.down == true }
                ?.let { game.motion.controllerRay(it.left) }
            val point = aim?.let { intersect(it.origin, it.direction) }?.point
            if (point != null) contact = panel.center + panel.rightAxis * point.x + panel.upAxis * point.y
        }
        var owner = 0
        fun captureNear(press: Press, tip: V?, finger: Finger, left: Boolean) {
            if (tip == null) return
            val d = tip - panel.center
            val z = V.dot(d, panel.normal)
            if (z in -.095f.. .085f &&
                key.hasPoint(V.dot(d, panel.rightAxis), V.dot(d, panel.upAxis), .009f)) {
                if (finger.target === key && finger.engaged) {
                    contact = tip - panel.normal * z
                    owner = if (left) -1 else 1
                }
                if (poke || source == "native" && game.page == Page.HOME)
                    press.commit(panel.center, panel.normal, tip, game.motion.head,
                    game.motion.trailPalm(left), game.page == Page.HOME)
                else press.capture(panel.center, panel.normal)
            }
        }
        val motion = game.motion
        captureNear(leftPress, if (source == "native") motion.releaseTip(true) else motion.leftPointer, panel.left, true)
        captureNear(rightPress, if (source == "native") motion.releaseTip(false) else motion.rightPointer, panel.right, false)
        lastContact.capture(game.motion.head, contact)
        pending = null
        pointerPending = null
        for (p in panels.values) {
            p.reset()
            for (k in p.keys) k.tap.cancel()
        }
        val from = game.page
        val slot = panel.keys.indexOf(key)
        action()
        game.uiEvent("UI source=$source page=$from panel=${key.panel} slot=$slot next=${game.page} hand=$owner rev=$revision->${game.revision}")
    }

    fun begin() {
        val now = SystemClock.uptimeMillis()
        propSide = 0
        propEnd = null
        propCaptured = false
        if (revision >= 0 && (revision != game.revision || now - frame > 140L && pageClick.blockNative))
            pageClick.replace()
        if (pageClick.waitingForLayout) lastContact.layout(now, false)
        if (revision != game.revision || now - frame > 140L || !game.motion.headValid) {
            endMap(now)
            pointers.forEach { releaseMap(it); it.hover=null }
            endSurveyGesture(now)
            for (panel in panels.values) panel.reset()
            clearDwell()
            revision = game.revision
        }
        val motion = game.motion
        // Check the last displayed planes before clearing their visibility.
        // A retreat into a nearer replacement button is still the same press.
        fun updatePress(press: Press, left: Boolean) {
            val tip = motion.releaseTip(left)
            val waiting = press.spent
            val clear = !waiting || (ready() && !systemOverlay && !pageClick.waitingForLayout &&
                tip != null && panels.values.none { p ->
                    if (!p.visible) return@none false
                    val d = tip - p.center
                    V.dot(d, p.normal) in -.12f.. .050f && p.keys.any { k ->
                        k.active() && k.hasPoint(V.dot(d, p.rightAxis), V.dot(d, p.upAxis), .010f)
                    }
                })
            press.update(tip, motion.originChanged, now, motion.head, motion.freshHand(left),
                motion.trailPalm(left), clear)
            if (waiting && !press.spent) game.uiEvent("UI rearmed hand=${if(left)-1 else 1} page=${game.page} rev=$revision")
        }
        updatePress(leftPress,true)
        updatePress(rightPress,false)
        for (panel in panels.values) panel.visible = false
        seconds = ((now - frame) * .001f).coerceIn(.001f, .05f)
        frame = now
        pending = null
        pointerPending = null
    }

    private fun endMap(now: Long) {
        if (mapPress == null) return // The native ray owns its own gesture.
        mapPress = null
        game.arena.walk.end()
        // A release over a button can also arrive as a native click.
        lockUntil = maxOf(lockUntil, now + 230L)
    }

    private fun endSurveyGesture(now: Long) {
        if (!surveyLive) return
        val pointer = game.arena.walk.gaze
        if (pointer.dragging) lockUntil = maxOf(lockUntil, now + 230L)
        pointer.reset()
        leftGrab.clear()
        rightGrab.clear()
        surveyLive = false
    }

    private fun updateSurveyGesture() {
        val motion = game.motion
        if (!ready() || systemOverlay || !motion.headValid || motion.originChanged) {
            endSurveyGesture(frame)
            return
        }
        val pointer = game.arena.walk.gaze
        val owner = pointer.activeSide
        val switched = surveyLive && eyeSource != motion.usingEyes
        eyeSource = motion.usingEyes
        surveyLive = true
        if (pointer.controllerSide!=0) {
            leftGrab.clear()
            rightGrab.clear()
            return
        }
        if (motion.leftController) leftGrab.clear()
        else leftGrab.read(motion.surveyPinch(true, leftGrab.down), owner, frame)
        if (motion.rightController) rightGrab.clear()
        else rightGrab.read(motion.surveyPinch(false, rightGrab.down), owner, frame)
        val hand = when {
            owner < 0 -> leftGrab
            owner > 0 -> rightGrab
            leftGrab.down && leftGrab.point != null -> leftGrab
            rightGrab.down && rightGrab.point != null -> rightGrab
            leftGrab.point != null -> leftGrab
            else -> rightGrab
        }
        if (!pointer.dragging && motion.controllers && hand.point==null) {
            // Both grips are occupied. Never light a different rope under
            // the user's gaze while they aim a controller at the room.
            pointer.controllerHover(controllerHover.takeUnless { game.arena.walk.busy })
            return
        }
        val eye = motion.gazeOrigin
        val ray = motion.gaze
        val blocked = !pointer.dragging && (frame < lockUntil || mapPress != null ||
            pending != null || pointerPending != null || leftPress.held || rightPress.held)
        val point = hand.point
        if (pointer.update(Footprint(eye.x, eye.z), eye.y, Footprint(ray.x, ray.z), ray.y,
                game.floor, point?.let { Footprint(it.x, it.z) }, hand.side, hand.down,
                seconds, blocked, handY = point?.y ?: 0f, sourceChanged = switched,
                panelDistance = intersect(eye,ray)?.point?.distance ?: Float.POSITIVE_INFINITY)) {
            pending = null
            lockUntil = maxOf(lockUntil, frame + 230L)
        } else if (!game.arena.walk.busy && controllerHover!=null) {
            pointer.controllerHover(controllerHover)
        }
    }

    // Sample before probe() updates the previous fingertip. Only a crossing
    // from the front can start a drag. Sliding behind the panel cannot.
    private fun probeMap(f: Finger, press: Press, panel: Panel, tip: V?, meter: Float) {
        if (mapPress != null && mapPress !== press) return
        val walk = game.arena.walk
        if (mapPress === press && (tip == null || !press.held || !walk.busy)) {
            endMap(frame)
            return
        }
        if (tip == null) return
        val delta = tip - panel.center
        val z = V.dot(delta, panel.normal)
        val rect = mapBounds
        val x = (panel.bounds.center.x + V.dot(delta, panel.rightAxis) / meter - rect.left) / rect.width
        val y = (panel.bounds.center.y - V.dot(delta, panel.upAxis) / meter - rect.top) / rect.height
        if (mapPress === press) {
            if (z !in -.095f..RELEASE || !x.isFinite() || !y.isFinite()) endMap(frame)
            else walk.drag(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))
            return
        }
        if (walk.busy || press.held || pageClick.blockDirect || frame < lockUntil || z !in -.095f..CONTACT ||
            x !in 0f..1f || y !in 0f..1f) return
        val before = (f.previous ?: return) - panel.center
        val prevZ = V.dot(before, panel.normal)
        if (prevZ <= CONTACT || prevZ - z > .15f) return
        if (!walk.begin(x, y)) return
        mapPress = press
        press.capture(panel.center, panel.normal)
        f.clear()
        pending = null
    }

    private fun probe(f: Finger, press: Press, panel: Panel, tip: V?, center: V, right: V, up: V, normal: V) {
        if (tip == null) { f.clear(); return }
        val delta = tip - center
        val x = V.dot(delta, right)
        val y = V.dot(delta, up)
        val z = V.dot(delta, normal)
        val prev = f.previous
        f.previous = tip
        f.force = 0f
        f.hover = 0f
        val old = f.target
        // Capture a single key until the finger leaves its rim. A lateral swipe
        // behind a panel cannot arm neighbouring keys.
        if (old != null && (!old.active() || !old.hasPoint(x, y, .003f) || z > .085f ||
                z < -.095f)) {
            f.target = null
            f.engaged = false
            f.stroke.clear()
        }
        if (z !in -.095f.. .085f) return
        val covered = panel.keys.any { it.covered && it.active() && it.hasPoint(x, y) }
        if ((pageClick.blockDirect || covered) && z < RELEASE && !press.held &&
            panel.keys.any { it.active() && it.hasPoint(x, y, .003f) }) {
            // The replacement panel can be closer than the retired one.
            // An index already in its travel must exit before a new poke.
            press.capture(panel.center, panel.normal)
        }
        if (covered || pageClick.blockDirect || press.spent || press.held && !f.engaged) {
            // A native release on a replacement key is still the same poke.
            // Keep a short release guard only on the key under that finger.
            for (k in panel.keys) if (press.held && k.active() && k.hasPoint(x, y, .003f)) {
                k.suppressClickUntil = maxOf(k.suppressClickUntil, frame + 230L)
            }
            f.clear()
            return
        }
        if (f.target == null) {
            val key = panel.keys.firstOrNull { it.active() && it.hasPoint(x, y) }
                ?: return
            if (z < RELEASE) {
                // A fast fingertip may cross the entire travel in one sample.
                val before = (prev ?: return) - center
                val prevZ = V.dot(before, normal)
                if (prevZ < RELEASE || prevZ - z > .15f ||
                    !key.hasPoint(V.dot(before, right), V.dot(before, up), .009f)) return
                f.stroke.sample(prev, center, normal)
            }
            f.target = key
        }
        val key = f.target ?: return
        f.hover = ((.077f - z) / .055f).coerceIn(0f, 1f)
        f.force = ((TOP - z) / TRAVEL).coerceIn(0f, 1f)
        if (z >= RELEASE) f.engaged = false
        if (f.engaged) key.suppressClickUntil = maxOf(key.suppressClickUntil, frame + 230L)
        if (f.stroke.sample(tip, center, normal) && !f.engaged && key.hasPoint(x, y)) {
            press.capture(panel.center, panel.normal)
            f.engaged = true
            key.suppressClickUntil = frame + 320L
            if (pending == null) pending = key
        } else if (!f.engaged && z < TOP && f.stroke.travel(tip, normal) < .008f) {
            f.force = 0f
            f.hover = 0f
        }
    }

    /** The render callback receives the centre of the bed's back and its XYZ size. */
    fun position(id: String, visible: Boolean, origin: V, rotation: Quat, width: Float,
                 bed: (String, Int, V, Quat, Float, Float, Float) -> Unit) {
        val p = panels.getValue(id)
        val bounds = p.bounds
        val map = id == "center" && game.page == Page.SCAN && !mapBounds.isEmpty
        p.visible = false
        if (!visible || !ready() || bounds.width <= 0f || bounds.height <= 0f || (!map && p.keys.isEmpty()) ||
            width <= 0f || !width.isFinite()) {
            p.reset()
            return
        }
        val meter = width / bounds.width
        p.meter = meter
        val right = rotation.rotateVector(V(1f, 0f, 0f))
        val up = rotation.rotateVector(V.UP)
        val normal = rotation.rotateVector(V(0f, 0f, 1f))
        val spent = lastContact.project(frame, origin, right, up, normal, width, bounds.height * meter)
        for (k in p.keys) {
            val b = k.bounds
            k.x = (b.center.x - bounds.center.x) * meter
            k.y = (bounds.center.y - b.center.y) * meter
            k.w = b.width * meter
            k.h = b.height * meter
            k.covered = spent != null && k.hasPoint(spent.x, spent.y, .012f)
        }
        p.visible = true
        p.center = origin
        p.rightAxis = right
        p.upAxis = up
        p.normal = normal
        val motion = game.motion
        if (motion.headValid && !(game.page == Page.SCAN && game.arena.walk.gaze.dragging)) {
            val left = if (pinchRelease.blocksPoke(true)) null else motion.leftPointer
            val rightTip = if (pinchRelease.blocksPoke(false)) null else motion.rightPointer
            if (map) {
                probeMap(p.left, leftPress, p, left, meter)
                probeMap(p.right, rightPress, p, rightTip, meter)
            }
            probe(p.left, leftPress, p, left, origin, right, up, normal)
            probe(p.right, rightPress, p, rightTip, origin, right, up, normal)
        } else p.reset()
        for ((index, k) in p.keys.withIndex()) {
            if (k.revision != revision || k.w <= 0f || k.h <= 0f) continue
            val l = p.left.target === k
            val r = p.right.target === k
            val depth = max(if (l) p.left.force else 0f, if (r) p.right.force else 0f)
            val near = max(if (l) p.left.hover else 0f, if (r) p.right.hover else 0f)
            val nativeLive = allowNative(k,frame)
            val target = when {
                !k.enabled -> 0f
                frame < k.heldUntil -> 1f
                depth > 0f -> depth
                k.rayDown && k.tap.pressed && nativeLive -> 1f
                else -> 0f
            }
            k.proximity = if (!k.enabled || k.covered) 0f else if (k.rayOver && nativeLive ||
                k === dwellTarget || pointers.any { it.hover === k }) 1f else near
            // Match an actual fingertip directly. Use a critically damped spring
            // for a ray press and for the return when contact is lost.
            if (depth > 0f || !k.enabled) {
                k.pressure = target
                k.velocity = 0f
            } else if (k.pressure != target || k.velocity != 0f) {
                val omega = if (target == 1f) 92f else 43f
                val offset = k.pressure - target
                val d = k.velocity + omega * offset
                val decay = exp(-omega * seconds)
                val next = (target + (offset + d * seconds) * decay).coerceIn(0f, 1f)
                k.velocity = (k.velocity - omega * d * seconds) * decay
                if (abs(next - target) < .002f && abs(k.velocity) < .15f) {
                    k.velocity = 0f
                    k.pressure = target
                } else k.pressure = next
            }
            val lift = if (k.enabled) BASE + TRAVEL * (1f - k.pressure) else BASE
            k.liftPx = lift / meter
            val h = k.h * k.strip
            // The recessed floor stays behind the platform's input plane even at
            // full extension. The bevel stops 1 mm below the illustrated keycap.
            val back = origin + right * k.x + up * (k.y - (k.h - h) * .5f) - normal * .009f
            bed(id, index, back, rotation, k.w * .974f, h * .94f, lift + .008f)
        }
    }

    // Dispatch after all panels have been positioned, never during iteration.
    fun finish(draw:(Int,V,V,Boolean,Boolean)->Unit) {
        val fence=game.arena.walk.gaze
        val wasDragging=fence.dragging
        controllers(draw)
        if (pageClick.blockNative) {
            val motion = game.motion
            val visible = ready() && !systemOverlay && motion.headValid && !motion.originChanged &&
                panels.values.any { p -> p.visible && p.keys.any { it.active() } }
            if (visible && pinchRelease.held)
                pinchRelease.sample(frame, motion.surveyPinch(pinchRelease.side < 0, true)?.second)
            val held = visible && (pointers.any { p ->
                motion.controllerRay(p.left)?.let { it.pressed || p.latch.awaitingRelease } == true } ||
                panels.values.any { p -> p.visible && p.keys.any { it.active() && it.rayDown } })
            lastContact.layout(frame, visible)
            pageClick.sample(frame, visible, held, pinchRelease.held)
        }
        if (mapPress != null && (!ready() || game.page != Page.SCAN || mapBounds.isEmpty ||
                !panels.getValue("center").visible)) endMap(frame)
        if (game.page == Page.SCAN) updateSurveyGesture()
        else endSurveyGesture(frame)
        if(wasDragging!=fence.dragging){
            if(fence.dragging){
                val source=if(fence.controllerSide!=0)"controller" else "pinch"
                Log.i("NaiQuan","Fence grab source=$source side=${fence.activeSide} corner=${game.arena.walk.corner}")
            }else Log.i("NaiQuan","Fence released adjusted=${game.arena.walk.adjusted}")
        }
        val key = pointerPending ?: pending ?: return
        val poke = pointerPending == null
        pending = null
        pointerPending = null
        fire(key, frame, if (poke) "poke" else "controller")
    }

    private fun clearDwell(): Float {
        dwellTarget = null
        dwellTime = 0f
        dwellFired = false
        return 0f
    }

    /** Called after layout and direct presses. Only a specifically marked key
     * can accept hands-free confirmation. The progress label and neighbouring
     * buttons are outside the key, even if the panel wraps to a second row. */
    fun dwell(dt: Float, enabled: Boolean): Float {
        val motion = game.motion
        val panel = panels.getValue("foot")
        if (!enabled || !ready() || touchOutstanding || !panel.visible || !motion.headValid || motion.controllers ||
            dt !in 0f.. .14f || panel.left.target != null || panel.right.target != null) return clearDwell()
        val direction = motion.gaze
        val facing = V.dot(direction, panel.normal)
        if (facing >= -.025f) return clearDwell()
        val origin = motion.head - panel.center
        val distance = (TOP - V.dot(origin, panel.normal)) / facing
        if (distance !in 0f..4f) return clearDwell()
        val hit = origin + direction * distance
        val x = V.dot(hit, panel.rightAxis)
        val y = V.dot(hit, panel.upAxis)
        var candidate: Key? = null
        for (key in panel.keys) {
            if (!key.active() || key.covered) continue
            if (key.rayDown || key.rayOver && !key.allowDwell) return clearDwell()
            if (key.hasPoint(x, y)) {
                if (!key.allowDwell) return clearDwell()
                candidate = key
            }
        }
        val key = candidate ?: return clearDwell()
        if (key === dwellTarget && dwellFired) return 0f
        if (frame < lockUntil) return clearDwell()
        if (key !== dwellTarget || dwellEyes != motion.usingEyes) {
            dwellTarget = key
            dwellEyes = motion.usingEyes
            dwellTime = 0f
            dwellFired = false
            return 0f
        }
        dwellTime += dt
        if (dwellTime < ASSIST_SECONDS) return dwellTime
        dwellFired = true
        dwellTime = 0f
        fire(key, frame, "dwell")
        return 0f
    }
}
