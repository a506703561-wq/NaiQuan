package dev.naiquan

import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import com.pico.spatial.core.math.Vector3
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin

/** Undo the puppet's body transform for a hand already measured in mirror space.
 * Root placement and player height have been accounted for by the caller. Both
 * renderers rotate about the same scaled pivot, then add the animation offset. */
internal fun mirrorLocalHand(
    hand: Vector3?, yaw: Float, pitch: Float, roll: Float,
    width: Float, height: Float, displacement: Vector3 = Vector3.ZERO
): Vector3? {
    if (hand == null) return null
    val x = hand.x - displacement.x
    val y = hand.y - displacement.y - .782f * height
    val z = hand.z - displacement.z
    // The forward transform uses Ry * Rx * Rz * scale. Apply each inverse
    // in turn, then leave elbow placement and belly clearance in model space.
    val cy = cos(yaw)
    val sy = sin(yaw)
    val x1 = cy * x - sy * z
    val z1 = sy * x + cy * z
    val cp = cos(pitch)
    val sp = sin(pitch)
    val y2 = cp * y + sp * z1
    val z2 = cp * z1 - sp * y
    val cr = cos(roll)
    val sr = sin(roll)
    return Vector3(
        (cr * x1 + sr * y2) / width,
        .782f + (cr * y2 - sr * x1) / height,
        z2 / width
    )
}

/** The live puppet and all exported frames consume this exact normalized snapshot.
 * Left/right are the wearer's left/right, already correct for a mirrored picture. */
internal data class MirrorExpression(
    val valid: Boolean = false,
    val blinkLeft: Float = 0f,
    val blinkRight: Float = 0f,
    val smile: Float = 0f,
    val jawOpen: Float = 0f,
    val surprise: Float = 0f,
    val anger: Float = 0f,
    val laugh: Float = 0f,
    val confusion: Float = 0f,
    // Normalized eye rotations in the wearer's head frame, never raw eye rays.
    val gazeX: Float = 0f, val gazeY: Float = 0f,
    val gazeRightX: Float = gazeX, val gazeRightY: Float = gazeY,
    val lidLeft: Float = 0f, val lidRight: Float = 0f,
    val browTilt: Float = 0f, val lipTilt: Float = 0f
)

/**
 * Adapter for an authorized PICO face provider. No permission prompt or
 * secondary XR session is opened by this animation layer.
 *
 * An application providing PXR or BD face samples can implement this interface or
 * inject it into MirrorFace. The adapter owns user consent, the camera-backed
 * tracking session and buffer lifetime. Audio-only and simulated inputs must
 * never be offered. latest() must be nonblocking and return null on data loss.
 */
internal interface PicoFaceSource {
    val optedIn: Boolean
    fun startFace(): Boolean
    fun latest(): PicoFaceSample?
    fun stopFace()
}

internal enum class FaceLayout { PXR, BD }

internal class PicoFaceSample(
    /** Capture time in the same monotonic domain as expression(now). */
    val capturedMs: Long,
    val upperValid: Boolean,
    val lowerValid: Boolean,
    /** 52 facial weights, optionally followed by 20 visemes. */
    val weights: FloatArray,
    val format: FaceLayout = FaceLayout.PXR
)

private fun amount(value: Float, low: Float, high: Float): Float {
    val u = ((value - low) / (high - low)).coerceIn(0f, 1f)
    return u * u * (3f - 2f * u)
}

/** PXR BlendShapeIndex and XrFaceExpressionBD use different channel orders.
 * https://developer.picoxr.com/document/pico-unity-pico-xr-guide/face-tracking/
 * https://github.com/Pico-Developer/PICO-Unity-SDK/blob/a4010e79840d27b66e1dc564784217f7a1ea6654/XR/Runtime/Scripts/Utils/PXR_FacialSimulationPlugin.cs#L137-L191
 */
private class FaceChannels(
    val blinkL: Int, val blinkR: Int, val wideL: Int, val wideR: Int,
    val squintL: Int, val squintR: Int, val smileL: Int, val smileR: Int,
    val close: Int, val jaw: Int, val cheekL: Int, val cheekR: Int,
    val browL: Int, val browR: Int, val inner: Int, val outerL: Int, val outerR: Int,
    val frownL: Int, val frownR: Int,
    val inL: Int, val outL: Int, val inR: Int, val outR: Int,
    val upL: Int, val downL: Int, val upR: Int, val downR: Int,
    val lowerL: Int = jaw, val lowerR: Int = jaw
) {
    val drivers = intArrayOf(blinkL,blinkR,wideL,wideR,squintL,squintR,smileL,smileR,
        close,jaw,cheekL,cheekR,browL,browR,inner,outerL,outerR,frownL,frownR,
        inL,outL,inR,outR,upL,downL,upR,downR,lowerL,lowerR)
}

private val pxrChannels = FaceChannels(
    blinkL=28, blinkR=38, wideL=47, wideR=46, squintL=26, squintR=41,
    smileL=19, smileR=21, close=5, jaw=7, cheekL=29, cheekR=37,
    browL=16, browR=4, inner=3, outerL=30, outerR=36, frownL=27, frownR=40,
    inL=2, outL=44, inR=11, outR=45, upL=31, downL=0, upR=35, downR=12
)
private val bdChannels = FaceChannels(
    blinkL=5, blinkR=12, wideL=11, wideR=18, squintL=10, squintR=17,
    smileL=29, smileR=30, close=24, jaw=50, cheekL=22, cheekR=23,
    browL=0, browR=1, inner=2, outerL=3, outerR=4, frownL=31, frownR=32,
    inL=7, outL=8, inR=14, outR=15, upL=9, downL=6, upR=16, downR=13,
    lowerL=43, lowerR=44
)

// PXR interleaves the two face regions. BD puts brows and eyes in slots 0..18.
private val pxrUpper = BooleanArray(52).also { mask ->
    with(pxrChannels) {
        for (index in intArrayOf(blinkL,blinkR,wideL,wideR,squintL,squintR,
            browL,browR,inner,outerL,outerR,inL,outL,inR,outR,upL,downL,upR,downR))
            mask[index] = true
    }
}

// A runtime can report a valid region before it starts writing any weights.
// A neutral face is legitimate once we have seen data in that region. Keep
// only presence bits, never previous weights or expressions, on dropouts.
internal class MirrorFaceStream {
    var regions = 0
        private set
    private var lastUpper = -1L
    private var lastLower = -1L
    private var testedEyes = false
    private var testedMouth = false

    val label get() = when (regions) {
        1 -> "眼眉同步 · 未收到口型"
        2 -> "口型同步 · 未收到眼眉"
        3 -> when {
            testedEyes && testedMouth -> "眼眉和口型同步"
            testedEyes -> "已识别眨眼 · 试试张嘴"
            testedMouth -> "已识别嘴部动作 · 试试眨眼"
            else -> "面捕已连接 · 试试眨眼和张嘴"
        }
        else -> "等待面捕 · 试试眨眼和张嘴"
    }

    fun reset() {
        regions = 0
        lastUpper = -1L
        lastLower = -1L
        testedEyes = false
        testedMouth = false
    }

    fun read(sample: PicoFaceSample?, now: Long): MirrorExpression? {
        regions = 0
        if (lastUpper < 0L || now - lastUpper !in 0L..150L) {
            lastUpper = -1L
            testedEyes = false
        }
        if (lastLower < 0L || now - lastLower !in 0L..150L) {
            lastLower = -1L
            testedMouth = false
        }
        val face = sample?.expression(now) ?: return null
        val c = if (sample.format == FaceLayout.BD) bdChannels else pxrChannels
        val w = sample.weights
        // Exclude tongue, visemes, and other channels that cannot drive the rig.
        for (i in c.drivers) {
            val upper = if (sample.format == FaceLayout.BD) i < 19 else pxrUpper[i]
            val live = if (upper) sample.upperValid else sample.lowerValid
            if (!live || w[i] !in 0f..1f) continue
            if (upper && (lastUpper >= 0L || w[i] > 0f)) regions = regions or 1
            if (!upper && (lastLower >= 0L || w[i] > 0f)) regions = regions or 2
        }
        if (regions == 0) return null
        if (regions and 1 != 0) lastUpper = now
        if (regions and 2 != 0) lastLower = now
        // Only measured controls count here. The gesture layer runs afterwards.
        if (max(face.blinkLeft, face.blinkRight) > .3f) testedEyes = true
        if (max(face.jawOpen, face.smile) > .15f) testedMouth = true
        return face
    }
}

/** Only normalized animation controls survive this call. */
internal fun PicoFaceSample.expression(now: Long): MirrorExpression? {
    if ((!upperValid && !lowerValid) || capturedMs <= 0L || now - capturedMs !in 0L..150L) return null
    var w = weights
    if (w.size != 52 && w.size != 72) return null
    // Loss of one camera can leave stale values or NaNs in the inactive
    // region. Ignore those channels without discarding the live side.
    var measured = false
    for (i in 0 until 52) {
        val upper = if (format == FaceLayout.BD) i < 19 else pxrUpper[i]
        val live = if (upper) upperValid else lowerValid
        if (live && w[i] in 0f..1f) measured = true
        else {
            if (w === weights) w = weights.copyOf(52)
            w[i] = 0f
        }
    }
    if (!measured) return null
    val c = if (format == FaceLayout.BD) bdChannels else pxrChannels
    val smile = (w[c.smileL] + w[c.smileR]) * .5f
    // A partial BD lower-face stream can provide lower-lip motion without
    // the jaw channel. Never infer it from audio or from smiling alone.
    val opening = if (format == FaceLayout.BD && lowerValid && weights[c.jaw] !in 0f..1f)
        (w[c.lowerL] + w[c.lowerR]) * .5f else w[c.jaw]
    val jaw = opening * (1f - w[c.close])
    val cheeks = (w[c.cheekL] + w[c.cheekR]) * .5f
    val brows = max(w[c.inner], (w[c.outerL] + w[c.outerR]) * .5f)
    val wide = (w[c.wideL] + w[c.wideR]) * .5f
    val frown = (w[c.frownL] + w[c.frownR]) * .5f
    val furrow = (w[c.browL] + w[c.browR]) * .5f
    val browTilt = w[c.outerR] - w[c.outerL]
    val lipTilt = (w[c.smileR] - w[c.smileL] + w[c.frownL] - w[c.frownR]).coerceIn(-1f, 1f)
    val laugh = amount(smile, .29f, .76f) * amount(.8f * jaw + .2f * cheeks, .13f, .5f)
    val surprise = amount(.54f * wide + .28f * brows + .18f * jaw, .19f, .67f) * (1f - laugh)
    val anger = amount(.77f * furrow + .23f * frown, .17f, .64f) * (1f - laugh)
    return MirrorExpression(
        valid = true,
        blinkLeft = w[c.blinkL], blinkRight = w[c.blinkR],
        smile = smile, jawOpen = jaw,
        surprise = surprise, anger = anger, laugh = laugh,
        confusion = amount(abs(browTilt), .2f, .65f) * (1f - surprise) * (1f - anger),
        gazeX = w[c.inL] - w[c.outL], gazeY = w[c.upL] - w[c.downL],
        gazeRightX = w[c.outR] - w[c.inR], gazeRightY = w[c.upR] - w[c.downR],
        lidLeft = w[c.wideL] - w[c.squintL], lidRight = w[c.wideR] - w[c.squintR],
        browTilt = browTilt, lipTilt = lipTilt
    )
}

internal class MirrorFace(
    context: Context,
    private val source: PicoFaceSource? = context.applicationContext as? PicoFaceSource
) {
    private val app = context.applicationContext ?: context
    private val rest = MirrorExpression()
    var expression = rest
        private set
    private var activeLast = false
    private var started = false
    private var retryAfter = 0L
    private var readingGaze = false
    private val actions = MirrorGestures()
    private var eyesFromFace = false
    private val stream = MirrorFaceStream()

    // A blink/pose animated by the finale is never evidence of a face sample.
    // Report an eye ray only after its direction has passed the checks in gaze().
    internal val signal: String get() = when {
        expression.valid -> stream.label
        readingGaze -> "眼动同步 · 未收到表情"
        else -> "头部同步 · 未收到表情"
    }

    fun update(m: Motion, dt: Float, active: Boolean, gestures: Boolean = false) {
        if (!active || !m.headValid || m.originChanged) {
            if (activeLast) stop()
            return
        }
        activeLast = true
        val step = if (dt.isFinite()) dt.coerceIn(0f, .08f) else 0f
        val captured = if (source != null) readFace(source) else null
        val face = if (gestures) {
            val hands = m.trackedHands && !m.leftOnKey && !m.rightOnKey
            actions.update(captured ?: rest, dt, m.trackedStep,
                .65f * m.height / 1.55f + .35f * m.reach / .58f,
                m.head, m.look, m.roll, m.pelvis,
                if (hands) m.left else null, if (hands) m.right else null,
                m.leftClosed, m.rightClosed)
        } else {
            actions.reset()
            captured ?: rest
        }
        expression = gaze(face, m, step)
    }

    /** The combined eye ray supplies direction only. Resolve it in the actual
     * tilted head frame so looking down or rolling the head doesn't turn the eyes. */
    private fun gaze(face: MirrorExpression, m: Motion, dt: Float): MirrorExpression {
        // A full face sample already carries left and right eye directions.
        // A combined gaze ray must not replace these with two identical values.
        if (face.valid && eyesFromFace || !m.usingEyes) {
            readingGaze = false
            return face
        }
        val forward = Vector3.dot(m.gaze, m.look)
        val x = Vector3.dot(m.gaze, m.headRight)
        val y = Vector3.dot(m.gaze, m.headUp)
        if (forward !in .15f..1.01f || !x.isFinite() || !y.isFinite()) {
            readingGaze = false
            return face
        }
        val gain = if (readingGaze && dt > 0f) 1f - exp(-dt * 58f) else 1f
        readingGaze = true
        val targetX = (atan2(x, forward) / .46f).coerceIn(-1f, 1f)
        val targetY = (atan2(y, forward) / .38f).coerceIn(-1f, 1f)
        val horizontal = expression.gazeX + (targetX - expression.gazeX) * gain
        val vertical = expression.gazeY + (targetY - expression.gazeY) * gain
        return face.copy(gazeX = horizontal, gazeY = vertical,
            gazeRightX = horizontal, gazeRightY = vertical)
    }

    private fun readFace(input: PicoFaceSource): MirrorExpression? {
        val now = SystemClock.elapsedRealtime()
        if (now < retryAfter) return null
        return try {
            if (!input.optedIn || app.checkSelfPermission("com.picovr.permission.FACE_TRACKING") !=
                PackageManager.PERMISSION_GRANTED) {
                release()
                retryAfter = now + 800L
                return null
            }
            if (!started) {
                started = true
                if (!input.startFace()) {
                    release()
                    retryAfter = now + 2500L
                    return null
                }
            }
            val sample = input.latest()
            val result = stream.read(sample, SystemClock.elapsedRealtime())
            eyesFromFace = stream.regions and 1 != 0
            result
        } catch (_: LinkageError) {
            // A host may have a Java adapter but lack the optional native library.
            // Leave it dormant until the next mirror session.
            release()
            retryAfter = Long.MAX_VALUE
            null
        } catch (_: Exception) {
            release()
            retryAfter = now + 2500L
            null
        }
    }

    private fun release() {
        stream.reset()
        if (started) runCatching { source?.stopFace() }
        started = false
    }

    fun stop() {
        release()
        activeLast = false
        expression = rest
        retryAfter = 0L
        readingGaze = false
        eyesFromFace = false
        actions.reset()
    }
}
