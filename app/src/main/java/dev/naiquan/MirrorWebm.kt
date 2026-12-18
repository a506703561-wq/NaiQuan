package dev.naiquan

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.SystemClock
import java.io.Closeable
import java.io.OutputStream

/** Optional, silent WebM export. Both VP8 encoders consume the same composited source frame.
 * There is no opaque fallback here: an unavailable second encoder or any missing alpha packet
 * aborts the pending item, leaving the source and the user's edits intact. */
internal object MirrorWebm {
    const val SIZE = 1080
    const val FPS = 30
    private const val MIME = MediaFormat.MIMETYPE_VIDEO_VP8
    private const val YUV = MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
    private val encoder by lazy {
        runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.firstOrNull { info ->
                info.isEncoder && !info.isAlias && info.supportedTypes.any { it.equals(MIME, true) } &&
                    runCatching {
                        val caps = info.getCapabilitiesForType(MIME)
                        val video = caps.videoCapabilities
                        caps.maxSupportedInstances >= 2 && YUV in caps.colorFormats && video != null &&
                            video.areSizeAndRateSupported(SIZE, SIZE, FPS.toDouble()) &&
                            video.bitrateRange.contains(5_000_000) && video.bitrateRange.contains(2_000_000)
                    }.getOrDefault(false)
            }?.name
        }.getOrNull()
    }
    val available get() = encoder != null

    private class Channel(name: String, alpha: Boolean) : Closeable {
        private val plane = MirrorYuv(SIZE, SIZE, alpha)
        private val info = MediaCodec.BufferInfo()
        private val codec = MediaCodec.createByCodecName(name)
        private var count = 0
        var done = false
            private set
        val packets = ArrayDeque<ByteArray>()

        init {
            var started = false
            try {
                val format = MediaFormat.createVideoFormat(MIME, SIZE, SIZE).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, YUV)
                    setInteger(MediaFormat.KEY_BIT_RATE, if (alpha) 2_000_000 else 5_000_000)
                    setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                }
                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                codec.start()
                started = true
            } finally {
                if (!started) codec.release()
            }
        }

        fun input() = codec.dequeueInputBuffer(4_000L)
        fun submit(slot: Int, index: Int, pixels: IntArray?) {
            val time = index * 1_000_000L / FPS
            if (pixels != null) {
                plane.fill(checkNotNull(codec.getInputImage(slot)), pixels)
                codec.queueInputBuffer(slot, 0, SIZE * SIZE * 3 / 2, time, 0)
            } else codec.queueInputBuffer(slot, 0, 0, time, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        }

        fun receive(waitUs: Long): Boolean {
            if (done) return false
            val index = codec.dequeueOutputBuffer(info, waitUs)
            if (index < 0) return index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED
            try {
                if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                    check(info.size >= 3 && info.size <= 4 * 1024 * 1024)
                    check((info.presentationTimeUs * FPS + 500_000L) / 1_000_000L == count.toLong())
                    val packet = ByteArray(info.size)
                    val buffer = checkNotNull(codec.getOutputBuffer(index))
                    buffer.position(info.offset)
                    buffer.limit(info.offset + info.size)
                    buffer.get(packet)
                    // Require exactly one visible VP8 packet per submitted image, with raw
                    // VP8 keyframe headers rather than a proprietary bitstream wrapper.
                    check(packet[0].toInt() and 0x10 != 0)
                    if (packet[0].toInt() and 1 == 0) {
                        check(packet.size >= 10 && packet[3] == 0x9D.toByte() &&
                            packet[4] == 0x01.toByte() && packet[5] == 0x2A.toByte())
                    }
                    packets.addLast(packet)
                    count++
                }
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) done = true
            } finally {
                codec.releaseOutputBuffer(index, false)
            }
            return true
        }

        override fun close() {
            try { codec.stop() } finally { codec.release() }
        }
    }

    fun write(output: OutputStream, image: Bitmap, total: Int, render: (Int) -> Unit) {
        check(image.width == SIZE && image.height == SIZE && total in 1..FPS * 15)
        val name = checkNotNull(encoder)
        val pixels = IntArray(SIZE * SIZE)
        val file = MirrorWebmContainer(output, SIZE, SIZE, FPS, total)
        var transparent = false
        Channel(name, false).use { colour ->
            Channel(name, true).use { alpha ->
                fun drain(waitUs: Long): Boolean {
                    val gotColour = colour.receive(waitUs)
                    val gotAlpha = alpha.receive(waitUs)
                    while (colour.packets.isNotEmpty() && alpha.packets.isNotEmpty()) {
                        file.frame(colour.packets.removeFirst(), alpha.packets.removeFirst())
                    }
                    // A stalled codec cannot accumulate an unbounded number of unmatched packets.
                    check(colour.packets.size <= 24 && alpha.packets.size <= 24)
                    return gotColour || gotAlpha
                }
                for (i in 0..total) {
                    var c = -1
                    var a = -1
                    val deadline = SystemClock.elapsedRealtime() + 6_000L
                    while (c < 0 || a < 0) {
                        if (c < 0) c = colour.input()
                        if (a < 0) a = alpha.input()
                        if (c < 0 || a < 0) {
                            drain(0)
                            check(SystemClock.elapsedRealtime() <= deadline)
                        }
                    }
                    if (i < total) {
                        render(i)
                        image.getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
                        if (!transparent) transparent = pixels.any { it ushr 24 < 248 }
                    }
                    colour.submit(c, i, if (i < total) pixels else null)
                    alpha.submit(a, i, if (i < total) pixels else null)
                    while (drain(0)) Unit
                }
                var last = SystemClock.elapsedRealtime()
                while (!colour.done || !alpha.done) {
                    if (drain(4_000L)) last = SystemClock.elapsedRealtime()
                    check(SystemClock.elapsedRealtime() - last <= 6_000L)
                }
                check(transparent && colour.packets.isEmpty() && alpha.packets.isEmpty())
            }
        }
        file.finish()
    }
}
