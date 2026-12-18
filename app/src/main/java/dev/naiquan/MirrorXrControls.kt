package dev.naiquan

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.opengl.GLES30 as GL
import android.opengl.GLUtils
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A pair of physical control decks, fixed in mirror space. Input is evaluated exactly
 * once per predicted frame. Both eyes then see the same key travel and pointer state.
 */
internal class MirrorXrControls(
    private val allowVideo: Boolean, delay: Int, gif: Int, video: Int
) {
    private val timing = if (delay == 0) "立即拍摄" else "倒计时 ${delay} 秒"
    private val photoHint = "拍照 · $timing"
    private val loopHint = "动图 ${gif} 秒 · $timing"
    private val movieHint = if (allowVideo) "录像 ${video} 秒 · $timing" else "换暖白或拳馆可录像"

    private class Deck(side: Float) {
        val x = side * .47f
        val y = .22f
        val z = .82f
        val c = .42f / sqrt(.47f * .47f + .42f * .42f)
        val s = -side * .47f / sqrt(.47f * .47f + .42f * .42f)
        // Match the main studio: the finder and tools stay on the left and
        // the shutter stays on the right. Cancel always stays left of Finish.
        val first = if (side < 0f) 4 else 1
        val duringShot = if (side < 0f) 7 else 8

        fun horizontal(p: Point) = (p.x - x) * c - (p.z - z) * s
        fun depth(p: Point) = (p.x - x) * s + (p.z - z) * c
        fun key(u: Float, v: Float, recording: Boolean, canStop: Boolean): Int {
            val row = when {
                abs(v) <= KEY_H * .5f -> 1
                !recording && v > 0f -> 0
                !recording -> 2
                else -> return 0
            }
            val dx = max(0f, abs(u) - KEY_W * .5f + CORNER)
            val dy = max(0f, abs(v - (1 - row) * STEP) - KEY_H * .5f + CORNER)
            if (dx * dx + dy * dy > CORNER * CORNER) return 0
            if (!recording) return first + row
            return if (duringShot == 7 || canStop) duringShot else 0
        }
    }

    private class Point {
        var x = 0f
        var y = 0f
        var z = 0f

        fun set(a: Float, b: Float, c: Float) {
            x = a
            y = b
            z = c
        }

        fun read(data: FloatArray, i: Int, m: FloatArray): Boolean {
            val a = data[i]
            val b = data[i + 1]
            val c = data[i + 2]
            set(m[0] * a + m[4] * b + m[8] * c + m[12],
                m[1] * a + m[5] * b + m[9] * c + m[13],
                m[2] * a + m[6] * b + m[10] * c + m[14])
            return x.isFinite() && y.isFinite() && z.isFinite()
        }

        /** Rotate local -Z by the OpenXR xyzw orientation, then into mirror space. */
        fun aim(data: FloatArray, i: Int, m: FloatArray): Boolean {
            val qx = data[i + 3]
            val qy = data[i + 4]
            val qz = data[i + 5]
            val qw = data[i + 6]
            val a = -2f * (qx * qz + qy * qw)
            val b = 2f * (qx * qw - qy * qz)
            val c = 2f * (qx * qx + qy * qy) - 1f
            set(m[0] * a + m[4] * b + m[8] * c,
                m[1] * a + m[5] * b + m[9] * c,
                m[2] * a + m[6] * b + m[10] * c)
            return qx * qx + qy * qy + qz * qz + qw * qw in .85f..1.15f &&
                x.isFinite() && y.isFinite() && z.isFinite()
        }
    }

    private class Pointer {
        val previous = Point()
        val tip = Point()
        val source = Point()
        val direction = Point()
        var haveTip = false
        var device = 0
        var armed = false
        var backArmed = false
        var touching = 0
        var latched = false
        var onDeck: Deck? = null
        var x = 0f
        var y = 0f
        var hit = 0
        var pressure = 0f

        fun clearHit() {
            onDeck = null
            hit = 0
            pressure = 0f
        }

        fun reset(sourceId: Int) {
            clearHit()
            device = sourceId
            haveTip = false
            touching = 0
            armed = false
            backArmed = false
            latched = false
        }

        fun mark(deck: Deck, u: Float, v: Float, key: Int) {
            onDeck = deck
            hit = key
            x = u
            y = v
        }

        // A controller waking up with its trigger already held cannot select a key.
        fun edge(down: Boolean, released: Boolean): Boolean {
            if (released) armed = true
            if (!down || !armed) return false
            armed = false
            return true
        }
    }

    /** The ending has no studio controls, including gesture targets. */
    var finale: Boolean = false
    private val decks = arrayOf(Deck(-1f), Deck(1f))
    private val pointers = arrayOf(Pointer(), Pointer(), Pointer())
    private val gaze get() = pointers[2]
    private val inverse = FloatArray(16)
    private val pressure = FloatArray(9)
    private var last = 0L
    private var recording = false
    private var canStop = false
    private var lastKey = 0
    private var lastClick = 0L
    private var progress = 0f
    private var dwellKey = 0
    private var dwellStart = 0L
    private var blockDwell = true
    private var blockedKey = 0
    private var awayStart = 0L
    private val graphics = KeyGeometry()

    /** A new LOCAL origin invalidates every contact, including held triggers.
     * Require a fresh release and a glance off the keys before rearming. */
    fun resetInput() {
        for (p in pointers) p.reset(0)
        pressure.fill(0f)
        last = 0L
        lastKey = 0
        lastClick = 0L
        progress = 0f
        dwellKey = 0
        dwellStart = 0L
        blockDwell = true
        blockedKey = 0
        awayStart = 0L
        graphics.clear()
    }

    /** Positive z is towards the watcher, measured from the immovable key bed.
     * Sliding sideways behind the keys or recovering tracking mid-press cannot fire. */
    private fun touch(p: Pointer): Boolean {
        val tip = p.tip
        for (deck in decks) {
            val z = deck.depth(tip)
            if (z !in -.088f.. .084f) continue
            val x = deck.horizontal(tip)
            val y = tip.y - deck.y
            val key = deck.key(x, y, recording, canStop)
            if (key == 0) continue
            if (key != p.touching) {
                p.touching = 0
                p.latched = false
                if (z < TOP) {
                    val before = p.previous
                    if (!p.haveTip || deck.depth(before) !in TOP..(z + .148f) ||
                        deck.key(deck.horizontal(before), before.y - deck.y, recording, canStop) != key
                    ) return false
                }
                p.touching = key
            }
            p.mark(deck, x, y, key)
            p.pressure = ((TOP - z) / TRAVEL).coerceIn(0f, 1f)
            if (z >= TOP + .009f) p.latched = false
            if (!p.latched && p.pressure >= .8f) {
                p.latched = true
                return true
            }
            return false
        }
        p.touching = 0
        p.latched = false
        return false
    }

    private fun ray(p: Pointer) {
        val origin = p.source
        val dir = p.direction
        for (deck in decks) {
            if (recording && deck.duringShot == 8 && !canStop) continue
            val dz = dir.x * deck.s + dir.z * deck.c
            if (dz >= -.025f) continue
            val t = (TOP - deck.depth(origin)) / dz
            if (t <= 0f) continue
            val u = deck.horizontal(origin) + t * (dir.x * deck.c - dir.z * deck.s)
            val v = origin.y - deck.y + t * dir.y
            if (abs(u) > WIDTH * .5f || abs(v) > (if (recording) .057f else HEIGHT * .5f)) continue
            p.mark(deck, u, v, deck.key(u, v, recording, canStop))
            return
        }
    }

    private fun hand(index: Int, data: FloatArray, flags: Int): Int {
        val p = pointers[index]
        val device = when {
            flags and (128 shl index) != 0 -> 2
            flags and (4 shl index) != 0 -> 1
            else -> 0
        }
        if (device != p.device) p.reset(device) else p.clearHit()
        if (device == 0) return 0
        if (device == 2) {
            val grip = 287 + index * 12
            val aim = 311 + index * 7
            val hasAim = data.size >= aim + 7 && p.source.read(data, aim, inverse) && p.direction.aim(data, aim, inverse)
            if (hasAim || p.source.read(data, grip, inverse) && p.direction.aim(data, grip, inverse)) ray(p)
            val trigger = data[grip + 8]
            val clicked = p.edge(trigger > .58f, trigger < .3f)
            // Y / B shares the system Back action. A held key never closes
            // the mirror when a controller reconnects or replaces a palm.
            val back = data[grip + 10]
            val pressed = p.backArmed && back >= .5f
            p.backArmed = back < .5f
            return if (pressed) 9 else if (clicked) p.hit else 0
        }
        val base = 59 + 78 * index
        val tip = base + INDEX_TIP * 3
        val thumb = base + THUMB_TIP * 3
        val dx = data[tip] - data[thumb]
        val dy = data[tip + 1] - data[thumb + 1]
        val dz = data[tip + 2] - data[thumb + 2]
        val span = dx * dx + dy * dy + dz * dz
        val pinch = if (span.isFinite()) p.edge(span < .024f * .024f, span > .036f * .036f)
        else {
            p.armed = false
            false
        }
        if (p.tip.read(data, tip, inverse)) {
            val pressed = touch(p)
            p.previous.set(p.tip.x, p.tip.y, p.tip.z)
            p.haveTip = true
            if (p.touching != 0) return if (pressed || pinch) p.hit else 0
        } else {
            p.haveTip = false
            p.touching = 0
            p.latched = false
        }
        // Use the proximal knuckle, which stays steady when the fingertips meet.
        val eye = gaze.source
        p.source.set(eye.x + if (index == 0) -.135f else .135f, eye.y - .18f, eye.z + .03f)
        val d = p.direction
        if (d.read(data, base + 7 * 3, inverse)) {
            d.set(d.x - p.source.x, d.y - p.source.y, d.z - p.source.z)
            if (d.x * d.x + d.y * d.y + d.z * d.z > .025f) ray(p)
        }
        return if (pinch) p.hit else 0
    }

    private fun dwell(now: Long): Int {
        progress = 0f
        val target = gaze.hit
        if (target == 0) {
            if (awayStart == 0L) awayStart = now
            if (now - awayStart > 220_000_000L) blockDwell = false
        } else awayStart = 0L
        val manual = pointers[0].onDeck != null || pointers[1].onDeck != null
        blockedKey = if (!manual && blockDwell) target else 0
        if (blockDwell || manual) {
            gaze.clearHit()
            dwellKey = 0
            return 0
        }
        if (target == 0 || dwellKey != target) {
            dwellKey = target
            dwellStart = now
            return 0
        }
        val seconds = if (target == 6 || target == 7) 1.8f else 1.32f
        progress = ((now - dwellStart) * 1e-9f / seconds).coerceIn(0f, 1f)
        return if (progress >= 1f) target else 0
    }

    /** 1 photo, 2 GIF, 3 video, 4 settings, 5 recenter, 6 lobby, 7 cancel, 8 finish, 9 back. */
    fun update(timeNanos: Long, data: FloatArray, flags: Int, mirrorToWorld: FloatArray,
               status: String, recording: Boolean, canStop: Boolean, counting: Boolean,
               showHints: Boolean): Int {
        val gap = if (last == 0L) 0L else timeNanos - last
        // The Stop button appears after a second. Do not interrupt a deliberate
        // finger press or an in-progress head dwell on the other side.
        val changed = this.recording != recording
        val valid = !finale && flags and 64 != 0 && Matrix.invertM(inverse, 0, mirrorToWorld, 0) &&
            gaze.source.read(data, 0, inverse) && gaze.direction.aim(data, 0, inverse)
        if (gap !in 1L..180_000_000L || !valid) {
            resetInput()
        } else if (changed) {
            for (p in pointers) p.reset(0)
            dwellKey = 0
            dwellStart = 0L
            progress = 0f
            awayStart = 0L
            blockDwell = true
        }
        this.recording = recording
        this.canStop = canStop
        last = timeNanos
        var clicked = 0
        if (valid) {
            gaze.clearHit()
            ray(gaze)
            val left = hand(0, data, flags)
            val right = hand(1, data, flags)
            val look = dwell(timeNanos)
            val key = when {
                left == 9 || right == 9 -> 9
                left != 0 -> left
                right != 0 -> right
                else -> look
            }
            if (key == 9 || (key != 0 && (lastKey == 0 || timeNanos - lastClick > 330_000_000L))) {
                lastClick = timeNanos
                lastKey = key
                clicked = key
                blockDwell = true
                awayStart = 0L
                if (key == 5) for (p in pointers) p.reset(0)
            }
        }
        val spring = exp(-gap.coerceIn(0L, 75_000_000L) * 32e-9f)
        for (id in 1..8) {
            var force = if (id == lastKey && timeNanos - lastClick < 85_000_000L) 1f else 0f
            for (p in pointers) if (p.hit == id) force = max(force, p.pressure)
            pressure[id] = if (force > 0f) force else pressure[id] * spring
        }
        val focused = when {
            !showHints || recording || finale -> 0
            pointers[0].hit != 0 -> pointers[0].hit
            pointers[1].hit != 0 -> pointers[1].hit
            else -> gaze.hit
        }
        val hint = when (focused) {
            1 -> photoHint
            2 -> loopHint
            3 -> movieHint
            4 -> "调整构图、背景和倒计时"
            5 -> "镜子移到面前"
            6 -> "离开奶镜，返回大厅"
            else -> status
        }
        arrange(hint, counting)
        return clicked
    }

    private fun button(deck: Deck, id: Int, y: Float) {
        val hot = pointers[0].hit == id || pointers[1].hit == id || gaze.hit == id
        val unavailable = id == 3 && !allowVideo
        val base = when {
            unavailable -> 0x455963
            hot -> MINT
            id == 1 || id == 8 -> HONEY
            id == 7 -> 0x9c483e
            else -> 0x25555d
        }
        val depth = TOP - TRAVEL * pressure[id]
        graphics.box(deck, 0f, y, 0f, KEY_W + .007f, KEY_H + .007f, .002f,
            CORNER + .003f, if (hot) 0x63cdb2 else 0x061e26)
        graphics.box(deck, 0f, y, .002f, KEY_W, KEY_H, depth - .002f, CORNER,
            base, id, if (unavailable) 0xc6d2d7 else if (hot || id == 1 || id == 8) INK else CREAM)
        if (gaze.hit == id && progress > 0f) {
            val span = (KEY_W - .048f) * progress
            graphics.box(deck, (span - KEY_W + .048f) * .5f, y - KEY_H * .5f + .0075f,
                depth, max(.003f, span), .0036f, .0008f, .0015f, INK)
        }
    }

    private fun arrange(status: String, counting: Boolean) {
        val controller = pointers[0].device == 2 || pointers[1].device == 2
        val hands = pointers[0].device == 1 || pointers[1].device == 1
        val leftTip = when {
            blockedKey in 4..7 -> "先看镜面，再选按键"
            progress > 0f && gaze.hit in 4..7 -> "停留选中，转头取消"
            recording && counting && controller -> "Y / B 取消倒计时"
            recording && counting -> "取消后回到取景"
            recording -> "放弃本次拍摄"
            controller && hands -> "指尖按或指向捏合"
            controller -> "Y / B 返回设置"
            else -> "头部对准，停留选中"
        }
        val rightTip = when {
            blockedKey in 1..3 || blockedKey == 8 -> "先看镜面，再选按键"
            progress > 0f && (gaze.hit in 1..3 || gaze.hit == 8) -> "停留选中，转头取消"
            recording -> if (controller) "Y / B 结束并预览" else "进入预览"
            controller -> "瞄准按键，扣扳机"
            hands -> "指尖按或指向捏合"
            else -> "进度满前转头取消"
        }
        graphics.begin(status, leftTip, rightTip, counting)
        if (!finale) for (side in 0..1) {
            val deck = decks[side]
            if (recording && deck.duringShot == 8 && !canStop) continue
            val height = if (recording) .156f else HEIGHT
            val center = if (recording) -.021f else 0f
            graphics.box(deck, 0f, center, -.018f, WIDTH, height, .015f, .032f, 0x497171)
            graphics.box(deck, 0f, center, -.005f, WIDTH - .004f, height - .003f, .005f, .030f, INK)
            if (recording) {
                button(deck, deck.duringShot, 0f)
            } else {
                graphics.box(deck, 0f, .156f, 0f, KEY_W, .034f, .001f, .015f, INK, 9 + side, HONEY)
                for (row in 0..2) button(deck, deck.first + row, (1 - row) * STEP)
            }
            graphics.box(deck, 0f, if (recording) -.063f else -.156f, 0f, KEY_W, .034f,
                .001f, .015f, INK, 11 + side, MINT)
        }
        // Top of the aperture, clear of the avatar and the sculpted eyes on the bezel.
        if (status.isNotBlank()) {
            graphics.box(null, 0f, .685f, .015f, .42f, .062f, .009f, .031f,
                INK, 13, if (recording) HONEY else CREAM)
        }
        for (p in pointers) {
            val deck = p.onDeck ?: continue
            val z = if (p.hit == 0) .002f else TOP - TRAVEL * pressure[p.hit] + .001f
            if (p !== gaze && p.touching == 0) graphics.beam(p, deck, z)
            graphics.box(deck, p.x, p.y, z, .013f, .013f, .0014f, .0065f, INK)
            graphics.box(deck, p.x, p.y, z + .0014f, .008f, .008f, .0009f, .004f,
                if (p === gaze) HONEY else CREAM)
        }
        graphics.commit()
    }

    fun draw(viewProjection: FloatArray, width: Int, height: Int, mirrorToWorld: FloatArray) {
        graphics.draw(viewProjection, width, height, mirrorToWorld)
    }

    fun close() = graphics.close()

    private companion object {
        // mirror_inputs.cpp copies XrHandJointEXT in its native order.
        const val THUMB_TIP = 5
        const val INDEX_TIP = 10
        const val WIDTH = .218f
        const val HEIGHT = .382f
        const val STEP = .091f
        const val KEY_W = .184f
        const val KEY_H = .071f
        const val CORNER = .018f
        const val TOP = .018f
        const val TRAVEL = .014f
        const val INK = 0x0d2d37
        const val CREAM = 0xfff6dc
        const val MINT = 0x94f0d6
        const val HONEY = 0xffd368
        // Decode each sRGB byte once. Bevel shading and text coverage then
        // operate in linear light for either OpenXR swapchain format.
        val linearByte = FloatArray(256) {
            val c = it / 255f
            if (c <= .04045f) c / 12.92f else ((c + .055f) / 1.055f).pow(2.4f)
        }
    }

    /**
     * The atlas contains opaque white strokes on transparent pixels. Only coverage
     * is sampled, so Android's premultiplied colors never leak into the outlines.
     * Refresh just the changed rows when the input method or capture state changes.
     */
    private class Lettering {
        val texture: Int
        private val strip = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        private val canvas = Canvas(strip)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val names = arrayOf("", "拍照", "动图", "录像", "拍摄设置", "镜子归位", "返回大厅",
            "取消拍摄", "结束录制", "取 景", "拍 摄", "", "", "")

        init {
            val slot = IntArray(1)
            GL.glGenTextures(1, slot, 0)
            texture = slot[0]
            GL.glActiveTexture(GL.GL_TEXTURE0)
            GL.glBindTexture(GL.GL_TEXTURE_2D, texture)
            GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_WRAP_S, GL.GL_CLAMP_TO_EDGE)
            GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_WRAP_T, GL.GL_CLAMP_TO_EDGE)
            GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_MIN_FILTER, GL.GL_LINEAR)
            GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_MAG_FILTER, GL.GL_LINEAR)
            GL.glTexImage2D(GL.GL_TEXTURE_2D, 0, GL.GL_RGBA8, W, H * 14, 0, GL.GL_RGBA, GL.GL_UNSIGNED_BYTE, null)
            for (i in 1..10) row(i, names[i])
            GL.glBindTexture(GL.GL_TEXTURE_2D, 0)
        }

        private fun row(i: Int, name: String) {
            strip.eraseColor(Color.TRANSPARENT)
            val ratio = when {
                i <= 8 -> KEY_H / KEY_W
                i <= 12 -> .034f / KEY_W
                else -> .062f / .42f
            }
            canvas.save()
            canvas.translate(W * .5f, H * .5f)
            canvas.scale(1f, H / (ratio * W))
            paint.style = Paint.Style.FILL
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = when {
                i <= 8 -> 48f
                i <= 10 -> 39f
                i <= 12 -> 32f
                else -> 25f
            }
            val withIcon = i in 1..8
            val available = if (withIcon) 245f else 340f
            val label = paint.measureText(name)
            if (label > available) paint.textSize *= available / label
            canvas.drawText(name, if (withIcon) 36f else 0f, -(paint.ascent() + paint.descent()) * .5f, paint)
            if (withIcon) {
                canvas.translate(-paint.measureText(name) * .5f - 12f, 0f)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 4.4f
                icon(i)
            }
            canvas.restore()
            GLUtils.texSubImage2D(GL.GL_TEXTURE_2D, 0, 0, i * H, strip)
        }

        private fun icon(i: Int) {
            fun line(x: Int, y: Int, a: Int, b: Int) =
                canvas.drawLine(x.toFloat(), y.toFloat(), a.toFloat(), b.toFloat(), paint)
            when (i) {
                1 -> {
                    canvas.drawRoundRect(-23f, -14f, 23f, 18f, 6f, 6f, paint)
                    canvas.drawCircle(0f, 2f, 9f, paint)
                    line(-8, -20, 8, -20)
                }
                2 -> {
                    canvas.drawArc(-20f, -20f, 20f, 20f, -70f, 137f, false, paint)
                    canvas.drawArc(-20f, -20f, 20f, 20f, 110f, 137f, false, paint)
                    line(8, 18, 21, 18)
                    line(8, 18, 10, 6)
                    line(-8, -18, -21, -18)
                    line(-8, -18, -10, -6)
                }
                3 -> {
                    canvas.drawRoundRect(-22f, -16f, 7f, 16f, 6f, 6f, paint)
                    line(8, -6, 22, -14)
                    line(22, -14, 22, 14)
                    line(22, 14, 8, 6)
                }
                4 -> {
                    line(-21, -11, -14, -11)
                    line(0, -11, 21, -11)
                    canvas.drawCircle(-7f, -11f, 6f, paint)
                    line(-21, 11, 0, 11)
                    line(14, 11, 21, 11)
                    canvas.drawCircle(7f, 11f, 6f, paint)
                }
                5 -> {
                    canvas.drawCircle(0f, 0f, 18f, paint)
                    line(-23, 0, -13, 0)
                    line(23, 0, 13, 0)
                    line(0, -23, 0, -13)
                    line(0, 23, 0, 13)
                    canvas.drawCircle(0f, 0f, 2f, paint)
                }
                6 -> {
                    line(-23, -2, 0, -21)
                    line(0, -21, 23, -2)
                    line(-17, -6, -17, 18)
                    line(-17, 18, 17, 18)
                    line(17, 18, 17, -6)
                    line(0, 8, 0, 18)
                }
                7 -> { line(-15, -15, 15, 15); line(15, -15, -15, 15) }
                8 -> {
                    paint.style = Paint.Style.FILL
                    canvas.drawRoundRect(-17f, -17f, 17f, 17f, 5f, 5f, paint)
                }
            }
        }

        fun update(status: String, left: String, right: String, counting: Boolean) {
            val cancel = if (counting) "取消倒计时" else "取消拍摄"
            if (cancel == names[7] && left == names[11] && right == names[12] && status == names[13]) return
            GL.glActiveTexture(GL.GL_TEXTURE0)
            GL.glBindTexture(GL.GL_TEXTURE_2D, texture)
            fun replace(index: Int, label: String) {
                if (names[index] == label) return
                names[index] = label
                if (label.isNotBlank()) row(index, label)
            }
            replace(7, cancel)
            replace(11, left)
            replace(12, right)
            replace(13, status)
            GL.glBindTexture(GL.GL_TEXTURE_2D, 0)
        }

        fun close() {
            GL.glDeleteTextures(1, intArrayOf(texture), 0)
            strip.recycle()
        }

        companion object { const val W = 384; const val H = 144 }
    }

    /** Shared rounded, beveled solid. Every deck, key, pointer and progress bar
     * is an instance, so moving the keys costs a single short upload per frame. */
    private class KeyGeometry {
        private val labels = Lettering()
        private val program = link()
        private val clipLocation = GL.glGetUniformLocation(program, "clip")
        private val clip = FloatArray(16)
        private val vao = IntArray(1)
        private val buffers = IntArray(2)
        private val instances = floats(36 * 16)
        private var count = 0
        private var vertices = 0

        init {
            GL.glUseProgram(program)
            GL.glUniform1i(GL.glGetUniformLocation(program, "atlas"), 0)
            GL.glGenVertexArrays(1, vao, 0)
            GL.glBindVertexArray(vao[0])
            GL.glGenBuffers(2, buffers, 0)
            val mesh = roundedBox()
            vertices = mesh.remaining() / 8
            GL.glBindBuffer(GL.GL_ARRAY_BUFFER, buffers[0])
            GL.glBufferData(GL.GL_ARRAY_BUFFER, mesh.remaining() * 4, mesh, GL.GL_STATIC_DRAW)
            for (i in 0..1) {
                GL.glEnableVertexAttribArray(i)
                GL.glVertexAttribPointer(i, 4, GL.GL_FLOAT, false, 32, i * 16)
            }
            GL.glBindBuffer(GL.GL_ARRAY_BUFFER, buffers[1])
            GL.glBufferData(GL.GL_ARRAY_BUFFER, instances.capacity() * 4, null, GL.GL_DYNAMIC_DRAW)
            for (i in 2..5) {
                GL.glEnableVertexAttribArray(i)
                GL.glVertexAttribPointer(i, 4, GL.GL_FLOAT, false, 64, (i - 2) * 16)
                GL.glVertexAttribDivisor(i, 1)
            }
            GL.glBindVertexArray(0)
            GL.glBindBuffer(GL.GL_ARRAY_BUFFER, 0)
            GL.glUseProgram(0)
        }

        private fun roundedBox(): FloatBuffer {
            val steps = 6
            val end = steps * 4
            val data = floats(end * 15 * 8)
            fun point(i: Int, layer: Int) {
                val side = i % end / steps
                val angle = (side + (i % steps).toDouble() / (steps - 1)) * PI * .5
                val x = cos(angle).toFloat()
                val y = sin(angle).toFloat()
                if (i < 0) data.put(0f).put(0f).put(0f).put(0f)
                else data.put(if (side == 0 || side == 3) 1f else -1f)
                    .put(if (side < 2) 1f else -1f).put(x).put(y)
                when (layer) {
                    0 -> data.put(0f).put(0f).put(.44f).put(0f)
                    1 -> data.put(.73f).put(0f).put(.67f + .13f * y).put(0f)
                    2 -> data.put(1f).put(1f).put(1f + .15f * y - .05f * x).put(0f)
                    else -> data.put(1f).put(1f).put(1f).put(1f)
                }
            }
            for (i in 0 until end) {
                for (layer in 0..1) {
                    point(i, layer); point(i + 1, layer); point(i, layer + 1)
                    point(i + 1, layer); point(i + 1, layer + 1); point(i, layer + 1)
                }
                point(-1, 3); point(i, 3); point(i + 1, 3)
            }
            data.flip()
            return data
        }

        fun begin(status: String, left: String, right: String, counting: Boolean) {
            labels.update(status, left, right, counting)
            instances.clear()
        }

        private fun rgb(value: Int) {
            instances.put(linearByte[value shr 16 and 255]).put(linearByte[value shr 8 and 255])
                .put(linearByte[value and 255])
        }

        // Use the same perimeter as the cap, swept between the pointing joint
        // and the cursor. A hand ray must begin at the knuckle, not the shoulder.
        fun beam(p: Pointer, deck: Deck, z: Float) {
            val k = if (p.device == 1) 1f else 0f
            val ax = p.source.x + p.direction.x * k
            val ay = p.source.y + p.direction.y * k
            val az = p.source.z + p.direction.z * k
            val bx = deck.x + deck.c * p.x + deck.s * z
            val by = deck.y + p.y
            val bz = deck.z - deck.s * p.x + deck.c * z
            val forward = (ax - bx) * deck.s + (az - bz) * deck.c
            if (forward !in .035f..1.2f) return
            instances.put(ax).put(ay).put(az).put(0f)
                .put(bx).put(by).put(bz).put(.00135f)
            rgb(0x386d74)
            instances.put(0f)
            rgb(MINT)
            instances.put(-1f)
        }

        fun box(deck: Deck?, x: Float, y: Float, z: Float, width: Float, height: Float,
                depth: Float, radius: Float, color: Int, row: Int = 0, ink: Int = 0) {
            val c = deck?.c ?: 1f
            val s = deck?.s ?: 0f
            instances.put((deck?.x ?: 0f) + c * x + s * z)
                .put((deck?.y ?: 0f) + y)
                .put((deck?.z ?: 0f) - s * x + c * z).put(c)
                .put(width * .5f).put(height * .5f).put(depth).put(radius)
            rgb(color)
            instances.put(s)
            rgb(ink)
            instances.put(row.toFloat())
        }

        fun clear() { count = 0 }

        fun commit() {
            count = instances.position() / 16
            if (count == 0) return
            instances.flip()
            GL.glBindBuffer(GL.GL_ARRAY_BUFFER, buffers[1])
            GL.glBufferSubData(GL.GL_ARRAY_BUFFER, 0, instances.remaining() * 4, instances)
            GL.glBindBuffer(GL.GL_ARRAY_BUFFER, 0)
        }

        fun draw(vp: FloatArray, width: Int, height: Int, mirror: FloatArray) {
            if (count == 0) return
            // MirrorXrScene hands over a full-viewport, opaque, depth-tested target.
            // No framebuffer, stencil, culling, mask or blend state changes here.
            Matrix.multiplyMM(clip, 0, vp, 0, mirror, 0)
            GL.glViewport(0, 0, width, height)
            GL.glUseProgram(program)
            GL.glUniformMatrix4fv(clipLocation, 1, false, clip, 0)
            GL.glActiveTexture(GL.GL_TEXTURE0)
            GL.glBindTexture(GL.GL_TEXTURE_2D, labels.texture)
            GL.glBindVertexArray(vao[0])
            GL.glDrawArraysInstanced(GL.GL_TRIANGLES, 0, vertices, count)
            GL.glBindVertexArray(0)
            GL.glBindTexture(GL.GL_TEXTURE_2D, 0)
            GL.glUseProgram(0)
        }

        fun close() {
            count = 0
            GL.glDeleteVertexArrays(1, vao, 0)
            GL.glDeleteBuffers(2, buffers, 0)
            GL.glDeleteProgram(program)
            labels.close()
        }

        private fun floats(count: Int) =
            ByteBuffer.allocateDirect(count * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

        private fun link(): Int {
            val id = GL.glCreateProgram()
            val result = IntArray(1)
            fun shader(kind: Int, text: String) {
                val part = GL.glCreateShader(kind)
                GL.glShaderSource(part, text)
                GL.glCompileShader(part)
                GL.glGetShaderiv(part, GL.GL_COMPILE_STATUS, result, 0)
                check(result[0] != 0) { GL.glGetShaderInfoLog(part) }
                GL.glAttachShader(id, part)
                GL.glDeleteShader(part)
            }
            shader(GL.GL_VERTEX_SHADER, KEY_VERTEX)
            shader(GL.GL_FRAGMENT_SHADER, KEY_FRAGMENT)
            GL.glLinkProgram(id)
            GL.glGetProgramiv(id, GL.GL_LINK_STATUS, result, 0)
            check(result[0] != 0) { GL.glGetProgramInfoLog(id) }
            return id
        }
    }
}

private const val KEY_VERTEX = """#version 300 es
precision highp float;
layout(location=0) in vec4 corner;
layout(location=1) in vec4 section;
layout(location=2) in vec4 base;
layout(location=3) in vec4 shape;
layout(location=4) in vec4 paint;
layout(location=5) in vec4 label;
uniform mat4 clip;
out vec4 coat;
out vec3 textColor;
out vec2 uv;
void main() {
    if (label.w < 0.0) {
        vec3 axis = normalize(shape.xyz - base.xyz);
        vec3 r = normalize(cross(axis, abs(axis.y) < .98 ? vec3(0.,1.,0.) : vec3(1.,0.,0.)));
        vec3 up = cross(r, axis);
        vec3 beamPos = mix(base.xyz, shape.xyz, section.x) +
                       (r * corner.z + up * corner.w) * shape.w;
        gl_Position = clip * vec4(beamPos, 1.);
        coat = vec4(mix(paint.rgb, label.rgb, section.x), 0.);
        textColor = vec3(0.);
        uv = vec2(0.);
        return;
    }
    float bevel = section.y * min(shape.w * 0.20, shape.z * 0.4);
    vec2 xy = corner.xy * (shape.xy - shape.w) + corner.zw * (shape.w - bevel);
    float rise = section.x * shape.z;
    vec3 p = base.xyz + vec3(base.w * xy.x + paint.w * rise, xy.y,
                              base.w * rise - paint.w * xy.x);
    gl_Position = clip * vec4(p, 1.0);
    coat = vec4(paint.rgb * section.z, label.w > 0.0 ? section.w : 0.0);
    textColor = label.rgb;
    uv = vec2(.5 + .5 * xy.x / shape.x, (label.w + .5 - .5 * xy.y / shape.y) / 14.0);
}
"""

private const val KEY_FRAGMENT = """#version 300 es
precision highp float;
in vec4 coat;
in vec3 textColor;
in vec2 uv;
uniform sampler2D atlas;
out vec4 result;
void main() {
    float coverage = coat.a > 0.0 ? texture(atlas, uv).a : 0.0;
    vec3 rgb = clamp(mix(coat.rgb, textColor, coverage), 0.0, 1.0);
    result = vec4(rgb, 1.);
}
"""
