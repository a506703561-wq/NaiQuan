package dev.naiquan

import android.graphics.Bitmap
import com.pico.spatial.core.math.Vector3
import kotlin.math.min
import kotlin.math.roundToInt

/** Compact, local-space samples. No raw tracking records are exported. */
internal data class MirrorFrame(
    val left: Vector3, val right: Vector3, val leftClosed: Boolean, val rightClosed: Boolean,
    val yaw: Float, val pitch: Float, val roll: Float,
    val lean: Float, val squat: Float, val legs: MirrorLegs,
    val expression: MirrorExpression, val time: Float,
    val leftDigits: MirrorDigits? = null, val rightDigits: MirrorDigits? = null,
    val depth: Float = 0f
) {
    val portraitZoom get() = 1f + .38f * depth.coerceIn(-.32f, .32f)

    companion object {
        fun capture(m: Motion, time: Float, angle: Float, origin: Vector3): MirrorFrame {
            val pose = MirrorKinematics(m, angle, origin)
            return MirrorFrame(
                pose.hand(checkNotNull(m.left)), pose.hand(checkNotNull(m.right)), m.leftClosed, m.rightClosed,
                pose.yaw, pose.pitch, pose.roll, pose.lean, pose.squat,
                m.mirrorLegs, m.expression, time,
                MirrorDigits.capture(m, true, angle, pose.size),
                MirrorDigits.capture(m, false, angle, pose.size), pose.depth
            )
        }
    }
}

internal const val MIRROR_PHOTO = 0
internal const val MIRROR_LOOP = 1
internal const val MIRROR_VIDEO = 2

internal data class MirrorText(
    val text: String = "", val style: Int = 0, val scale: Float = 1f,
    val x: Float = .5f, val y: Float = .885f
)

internal data class MirrorLook(
    val framing: Int, val background: Int, val room: Bitmap?, val text: MirrorText
)

internal data class MirrorClip(
    val kind: Int, val fps: Int, val frames: List<MirrorFrame>, val audio: MirrorAudio?
)

/** Preview and export share exactly the same source-frame mapping. Both ends are inclusive. */
internal data class MirrorCut(
    val kind: Int, val clip: MirrorClip, val still: Int, val first: Int, val last: Int,
    val pingPong: Boolean
) {
    val fps = when (kind) {
        MIRROR_PHOTO -> 1
        MIRROR_LOOP -> 12
        else -> clip.fps
    }
    private val samples = when (kind) {
        MIRROR_PHOTO -> 1
        MIRROR_LOOP -> ((last - first + 1) * 12f / clip.fps).roundToInt().coerceIn(1, 36)
        else -> clip.frames.size
    }
    val count = if (kind == MIRROR_LOOP && pingPong && samples > 2) samples * 2 - 2 else samples
    fun index(out: Int): Int = when (kind) {
        MIRROR_PHOTO -> still
        MIRROR_VIDEO -> out
        else -> {
            val n = if (out >= samples) count - out else out
            first + (n * (last - first).toFloat() / (samples - 1).coerceAtLeast(1)).roundToInt()
        }
    }
    fun tickFor(source: Int): Int = when (kind) {
        MIRROR_PHOTO -> 0
        MIRROR_VIDEO -> source
        else -> min(samples - 1, ((source - first).coerceAtLeast(0) * (samples - 1).toFloat() /
            (last - first).coerceAtLeast(1)).roundToInt())
    }
}
