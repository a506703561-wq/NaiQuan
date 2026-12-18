package dev.naiquan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DiscretePathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.util.Log
import com.pico.spatial.core.math.Vector3
import java.io.Closeable
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Owned by the studio worker. Preview and final output use the same compositor. */
internal class MirrorArtwork(private val app: Context) : Closeable {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var ring: Bitmap? = null
    private var renderer: MirrorRenderer? = null
    private val stickerPose = MirrorFacePose()
    private val stickerEllipses = FloatArray(16 * 5)
    private val stickerOrder = IntArray(16)
    private val stickerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePath = Path()
    private val stickerBody = Path().apply {
        moveTo(256f, 53f)
        cubicTo(166f, 53f, 196f, 131f, 149f, 221f)
        cubicTo(95f, 337f, 162f, 393f, 256f, 393f)
        cubicTo(350f, 393f, 417f, 337f, 363f, 221f)
        cubicTo(316f, 131f, 346f, 53f, 256f, 53f)
    }
    private val stickerCoat = RadialGradient(201f, 121f, 310f, 0xFFFFF27A.toInt(),
        0xFFDF8910.toInt(), Shader.TileMode.CLAMP)
    var fallback = false
        private set

    private fun background(c: Canvas, look: MirrorLook) {
        val image = when (look.background) {
            0 -> return
            1 -> { c.drawColor(0xFFFFF4DF.toInt()); return }
            2 -> ring ?: checkNotNull(BitmapFactory.decodeResource(app.resources, R.drawable.ink_venue1))
                .also { ring = it }
            else -> checkNotNull(look.room)
        }
        val size = min(image.width, image.height)
        val x = (image.width - size) / 2
        val y = (image.height - size) / 2
        c.drawBitmap(image, Rect(x, y, x + size, y + size), Rect(0, 0, c.width, c.height), paint)
    }

    fun render(bitmap: Bitmap, frame: MirrorFrame, look: MirrorLook) {
        bitmap.eraseColor(Color.TRANSPARENT)
        val c = Canvas(bitmap)
        background(c, look)
        if (!fallback) {
            val saved = c.save()
            try {
                val model = renderer ?: MirrorRenderer(app).also { renderer = it }
                fallback = !model.draw(c, frame, look.framing)
            } catch (e: Exception) {
                Log.w("NaiMirror", "Model unavailable, using frog sticker", e)
                fallback = true
            } finally {
                c.restoreToCount(saved)
            }
            if (fallback) {
                runCatching { renderer?.close() }
                renderer = null
                bitmap.eraseColor(Color.TRANSPARENT)
                background(c, look)
            }
        }
        c.scale(bitmap.width / 512f, bitmap.height / 512f)
        if (fallback) sticker(c, frame, look.framing)
        if (look.text.text.isNotBlank()) caption(c, look.text)
    }

    private fun caption(c: Canvas, label: MirrorText) {
        val brush = label.style == 1
        val strip = label.style == 2
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = if (brush) Typeface.create("serif", Typeface.BOLD_ITALIC) else Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
            textSize = 50f * label.scale
            textSize *= min(1f, 459f / max(1f, measureText(label.text)))
            strokeJoin = Paint.Join.ROUND
        }
        val w = min(254f, p.measureText(label.text) / 2 + 18f)
        val h = min(250f, (p.descent() - p.ascent()) * .5f + 8f)
        val x = (label.x * 512f).coerceIn(w, 512f - w)
        val y = (label.y * 512f).coerceIn(h, 512f - h)
        val base = y - (p.ascent() + p.descent()) * .5f
        if (strip) {
            p.shader = LinearGradient(x - w, y, x + w, y,
                intArrayOf(0xFFAD2759.toInt(), 0xFF572C8B.toInt(), 0xFF125F91.toInt()), null, Shader.TileMode.CLAMP)
            c.drawRoundRect(x - w, y - h, x + w, y + h, 14f, 14f, p)
            p.shader = null
        } else {
            p.style = Paint.Style.STROKE
            p.strokeWidth = (p.textSize * .14f).coerceIn(2f, 11f)
            p.color = 0xFF21130C.toInt()
            if (brush) p.pathEffect = DiscretePathEffect(4f, 1.2f)
            c.drawText(label.text, x, base, p)
            p.pathEffect = null
        }
        p.style = Paint.Style.FILL
        p.color = Color.WHITE
        if (brush) p.shader = LinearGradient(x, y - h, x, y + h, 0xFFFFF8BF.toInt(),
            0xFFF9A60F.toInt(), Shader.TileMode.CLAMP)
        c.drawText(label.text, x, base, p)
    }

    /** Last-resort portrait of the original frog, including the jade irises and dark pupils. */
    private fun sticker(c: Canvas, f: MirrorFrame, framing: Int) {
        val pitch = f.pitch.coerceIn(-.55f, .76f)
        val roll = f.roll.coerceIn(-.60f, .60f)
        val breath = sin(f.time * 2.57f + .32f)
        val height = MirrorKinematics.bodyHeight(f.squat, pitch, roll, breath)
        val width = 1f / sqrt(height)
        val fold = (-f.squat / MirrorKinematics.MAX_DROP).coerceIn(0f, 1f)
        val floor = 446f
        val units = 240f
        val drop = -f.squat * units
        fun bodyY(y: Float) = floor + drop + (y - floor) * height
        stickerPose.update(f.expression, roll, f.time)
        val saved = c.save()
        var zoom = when (framing) { 0 -> 2.5f; 1 -> 1.39f; else -> .94f } * f.portraitZoom
        val neutral = when (framing) { 0 -> 125f; 1 -> 183f; else -> 256f }
        val follow = when (framing) { 0 -> 0f; 1 -> .36f; else -> 1f }
        val center = neutral + (bodyY(neutral) - neutral) * (1f - follow)
        val lean = f.lean * 152f * follow
        // The hands already subtract the torso's motion. Add only the root
        // displacement back so squeezing the body cannot pull on the wrists.
        fun palmY(hand: Vector3) = 95f + drop - (hand.y - MirrorKinematics.EYES) * units
        if (framing == 2) {
            fun reach(hand: Vector3) = max(abs(hand.x * units + lean), abs(palmY(hand) - center)) + 53f
            val frameRadius = max(max(reach(f.left), reach(f.right)), abs(lean) + 153f + 40f * fold)
            zoom = min(zoom, 246f / frameRadius)
        }
        c.translate(256f, 256f)
        c.scale(zoom, zoom)
        c.translate(-256f + lean, -center)
        val p = stickerPaint
        val ink = 0xFF382109.toInt()
        val gold = 0xFFF7D448.toInt()
        fun fill(color: Int) { p.shader = null; p.style = Paint.Style.FILL; p.color = color }
        fun stroke(w: Float, color: Int = ink) {
            fill(color)
            p.style = Paint.Style.STROKE
            p.strokeCap = Paint.Cap.ROUND
            p.strokeJoin = Paint.Join.ROUND
            p.strokeWidth = w
        }
        fun oval(x: Float, y: Float, w: Float, h: Float, color: Int) {
            fill(color); c.drawOval(x-w, y-h, x+w, y+h, p)
            stroke(4f); c.drawOval(x-w, y-h, x+w, y+h, p)
        }
        // Retain the same measured rise as the 3D contact solver. The leg
        // folds outward as the hip descends, leaving the sole on its baseline.
        val hipY = bodyY(350f)
        for (s in -1..1 step 2) {
            val leg = f.legs.forSide(s.toFloat())
            val bend = (fold + (1f - leg.length) * 1.3f).coerceIn(0f, 1f)
            val forward = -sin(leg.pitch)
            val hip = 256f + s * 56f * width
            val foot = 256f + s * (84f + 39f * fold) + 82f * sin(leg.roll)
            val toeHeight = 14f + 2f * abs(forward)
            val y = floor - leg.footRise * units - toeHeight - 2f
            strokePath.rewind()
            strokePath.moveTo(hip, hipY)
            strokePath.quadTo(hip + s * (29f + 57f * bend),
                (hipY + y) * .5f - 15f * forward, foot - s * 9f, y - 8f)
            stroke(42f); c.drawPath(strokePath, p)
            stroke(34f, gold); c.drawPath(strokePath, p)
            oval(foot, y, 34f + 4f * abs(forward), toeHeight, 0xFF804716.toInt())
        }
        val outline = c.save()
        c.translate(256f, floor + drop)
        c.scale(width, height)
        c.translate(-256f, -floor)
        fill(gold)
        p.shader = stickerCoat
        c.drawPath(stickerBody, p)
        stroke(6f); c.drawPath(stickerBody, p)
        oval(256f, 290f, 94f, 89f, 0xFFFFF0C2.toInt())
        c.restoreToCount(outline)
        val e = f.expression
        val face = c.save()
        c.translate(256f + f.yaw.coerceIn(-.86f, .86f) * 35f * width, bodyY(105f + pitch * 28f))
        c.rotate(-roll * 57.296f)
        for (s in -1..1 step 2) {
            val eye = if (s < 0) stickerPose.left else stickerPose.right
            val x = s * 27f + eye.x * 256f
            val y = -10f - eye.y * 256f
            val lid = c.save()
            c.translate(x, y)
            c.rotate(-eye.rz * 57.296f)
            c.scale(eye.sx, eye.sy)
            oval(0f, 0f, 17f, 16.5f, 0xFFA7C96F.toInt())
            val pupil = -s * 1.45f + sin(eye.ry) * 12.5f
            val gazeY = sin(eye.rx) * 12.5f
            fill(0xFF070910.toInt())
            c.drawOval(pupil - 10.5f, gazeY - 10f, pupil + 10.5f, gazeY + 12f, p)
            fill(0xFFFFFDEE.toInt())
            c.drawCircle(pupil - 3.5f, gazeY - 4f, 2.15f, p)
            c.restoreToCount(lid)
            if (e.anger > .12f || e.confusion > .2f) {
                stroke(3f)
                c.drawLine(x + s * 13f, y - 24f - 6f * e.anger, x - s * 11f, y - 24f + 5f * e.anger, p)
            }
        }
        val mouth = stickerPose.mouth
        c.translate(mouth.x * units, 22f - mouth.y * units)
        c.rotate(-mouth.rz * 57.296f)
        // The sticker already bends its drawn curve with e.smile. Avoid
        // also stretching that curve by the GLB's shallow-arc correction.
        c.scale(mouth.sx, if (stickerPose.open) mouth.sy else minOf(1.35f, mouth.sy))
        if (stickerPose.open) {
            oval(0f, 3f, 21f, 20f, ink)
            fill(0xFFDA5146.toInt())
            c.drawOval(-13f, 8f, 13f, 20f, p)
        } else {
            stroke(4.5f)
            val smile = 3f + 16f * e.smile - 14f * e.anger
            strokePath.rewind()
            strokePath.moveTo(-23f, 0f)
            strokePath.quadTo(0f, smile, 23f, 0f)
            c.drawPath(strokePath, p)
        }
        c.restoreToCount(face)
        fun arm(side: Int, hand: Vector3, closed: Boolean, digits: MirrorDigits?) {
            val x = 256f + hand.x * units
            val y = palmY(hand)
            val wristX = x + (digits?.wristX ?: 0f) * units
            val wristY = y - (digits?.wristY ?: 0f) * units
            strokePath.rewind()
            strokePath.moveTo(256f + side * 78f * width, bodyY(198f))
            strokePath.quadTo(256f + side * 162f * width, max(bodyY(214f), wristY + 26f), wristX, wristY)
            stroke(30f); c.drawPath(strokePath, p)
            stroke(23f, gold); c.drawPath(strokePath, p)
            if (digits != null) {
                stickerPaw(c, p, digits.transforms, x, y, units)
                return
            }
            val brown = 0xFF9D622B.toInt()
            oval(x, y, 20f, 20f, brown)
            if (closed) {
                stroke(2.5f)
                for (i in -1..1) c.drawLine(x + i * 8f, y - 16f, x + i * 8f, y - 9f, p)
            } else {
                for (i in 0..3) {
                    val d = i - 1.5f
                    val end = y - 35f + 5f * abs(d)
                    stroke(12f); c.drawLine(x + d * 8f, y - 12f, x + d * 11f, end, p)
                    stroke(8f, brown); c.drawLine(x + d * 8f, y, x + d * 11f, end, p)
                }
                stroke(14f); c.drawLine(x - side * 15f, y, x - side * 26f, y - 10f, p)
                stroke(10f, brown); c.drawLine(x - side * 12f, y, x - side * 26f, y - 10f, p)
            }
        }
        arm(-1, f.left, f.leftClosed, f.leftDigits)
        arm(1, f.right, f.rightClosed, f.rightDigits)
        c.restoreToCount(saved)
    }

    /** Project each rounded segment onto the sticker plane. Drawing a common
     * outline before the depth-sorted fills keeps the knuckles joined. */
    private fun stickerPaw(canvas: Canvas, paint: Paint, t: FloatArray, x: Float, y: Float, units: Float) {
        val e = stickerEllipses
        val order = stickerOrder
        for (i in 0..15) {
            val k = 10 * i
            val j = 5 * i
            val a = t[k+3]
            val b = t[k+4]
            val c = t[k+5]
            val w = t[k+6]
            val ux = (1f - 2f*(b*b + c*c)) * t[k+7]
            val uy = 2f*(a*b + w*c) * t[k+7]
            val vx = 2f*(a*b - w*c) * t[k+8]
            val vy = (1f - 2f*(a*a + c*c)) * t[k+8]
            val wx = 2f*(a*c + b*w) * t[k+9]
            val wy = 2f*(b*c - a*w) * t[k+9]
            val xx = ux*ux + vx*vx + wx*wx
            val yy = uy*uy + vy*vy + wy*wy
            val xy = ux*uy + vx*vy + wx*wy
            val spread = sqrt((xx-yy)*(xx-yy) + 4f*xy*xy)
            e[j] = x + units * t[k]
            e[j+1] = y - units * t[k+1]
            e[j+2] = -.5f * atan2(2f*xy, xx-yy) * 57.296f
            e[j+3] = units * sqrt(.5f * (xx+yy+spread))
            e[j+4] = units * sqrt(max(0f, .5f * (xx+yy-spread)))
            var slot = i
            while (slot > 0 && t[10 * order[slot-1] + 2] > t[k+2]) {
                order[slot] = order[slot-1]
                slot--
            }
            order[slot] = i
        }
        paint.style = Paint.Style.FILL
        for (pass in 0..1) for (i in order) {
            val j = 5 * i
            val pad = if (pass == 0) 1.5f else 0f
            val rx = e[j+3] + pad
            val ry = e[j+4] + pad
            paint.color = when {
                pass == 0 -> 0xFF382109.toInt()
                i == 0 -> 0xFF925821.toInt()
                i % 3 == 0 -> 0xFFB67B3A.toInt()
                else -> 0xFFA2682E.toInt()
            }
            val saved = canvas.save()
            canvas.translate(e[j], e[j+1])
            canvas.rotate(e[j+2])
            canvas.drawOval(-rx, -ry, rx, ry, paint)
            canvas.restoreToCount(saved)
        }
    }

    override fun close() {
        runCatching { renderer?.close() }
        renderer = null
        ring?.recycle()
        ring = null
    }
}
