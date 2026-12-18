package dev.naiquan

import android.content.res.Resources
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A committed video may combine only its opted-in voice and local character effects.
 * No speaker mix, arena music, OS recording or uncommitted file is used.
 */
internal class MirrorAudio(private val resources: Resources, private val voice: ShortArray?) {
    val hasVoice get() = voice != null && voice.isNotEmpty()

    /** Called from the existing export worker. Reusable if a user retries a failed save. */
    fun encode(frames: List<MirrorFrame>, fps: Int, effects: Boolean): MirrorTrack? {
        if (frames.isEmpty() || fps <= 0 || (!hasVoice && !effects)) return null
        val size = (frames.size.toLong() * MIRROR_RATE / fps).coerceIn(1L, 15L * MIRROR_RATE).toInt()
        val pcm = voice?.copyOf(size) ?: ShortArray(size)
        try {
            val audible = effects && mix(pcm, frames, fps)
            if (!hasVoice && !audible) return null
            // A manual stop or a loud gesture at the cut must not end on a hard sample edge.
            val fade = min(MIRROR_RATE / 125, size / 2)
            for (i in 0 until fade) {
                pcm[i] = (pcm[i] * i / fade).toShort()
                val j = pcm.lastIndex - i
                pcm[j] = (pcm[j] * i / fade).toShort()
            }
            return compress(pcm)
        } finally {
            pcm.fill(0)
        }
    }

    private fun mix(pcm: ShortArray, frames: List<MirrorFrame>, fps: Int): Boolean {
        val sounds = mutableMapOf<Int, ShortArray>()
        var played = false
        var freeAt = 0f
        var laughAt = 0f
        fun play(id: Int, at: Int, level: Float) {
            val source = sounds.getOrPut(id) { sound(id) }
            val volume = level * if (hasVoice) .48f else 1f
            val n = min(source.size, pcm.size - at)
            if (n <= 0) return
            for (j in 0 until n) {
                val value = pcm[at + j].toInt() + (source[j] * volume).roundToInt()
                pcm[at + j] = value.coerceIn(-32768, 32767).toShort()
            }
            played = true
        }
        for ((i, now) in frames.withIndex()) {
            val previous = frames.getOrNull(i - 1)
            val t = i.toFloat() / fps
            val offset = (i.toLong() * MIRROR_RATE / fps).toInt()
            val face = now.expression
            val last = previous?.expression
            if (face.laugh >= .52f && (last?.laugh ?: 0f) < .52f && t >= laughAt) {
                play(R.raw.box_laugh, offset, .7f)
                laughAt = t + 3.8f
                freeAt = t + 1.25f
                continue
            }
            if (t < freeAt) continue
            when {
                face.surprise >= .65f && (last?.surprise ?: 0f) < .65f -> {
                    play(R.raw.boing, offset, .72f)
                    freeAt = t + .64f
                }
                face.confusion >= .54f && (last?.confusion ?: 0f) < .54f -> {
                    play(R.raw.chime, offset, .48f)
                    freeAt = t + .74f
                }
                (now.leftClosed && previous?.leftClosed != true && now.left.y > 1f) ||
                    (now.rightClosed && previous?.rightClosed != true && now.right.y > 1f) -> {
                    play(R.raw.air, offset, .78f)
                    freeAt = t + .35f
                }
                previous != null && (
                    abs(now.left.x - previous.left.x) * fps > 1.1f ||
                        abs(now.right.x - previous.right.x) * fps > 1.1f
                ) -> {
                    play(R.raw.air, offset, .36f)
                    freeAt = t + .46f
                }
            }
        }
        return played
    }

    /** Resample the shipped mono PCM WAVs. Walk chunks rather than presuming a 44-byte header. */
    private fun sound(id: Int): ShortArray {
        val data = resources.openRawResource(id).use { it.readBytes() }
        val input = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        fun tag(pos: Int) = String(data, pos, 4, Charsets.US_ASCII)
        if (data.size < 44 || tag(0) != "RIFF" || tag(8) != "WAVE") return ShortArray(0)
        var rate = 0
        var pos = 12
        while (pos + 8 <= data.size) {
            val n = input.getInt(pos + 4)
            val body = pos + 8
            if (n < 0 || n > data.size - body) break
            when (tag(pos)) {
                "fmt " -> {
                    if (n < 16 || input.getShort(body).toInt() != 1 ||
                        input.getShort(body + 2).toInt() != 1 ||
                        input.getShort(body + 14).toInt() != 16) return ShortArray(0)
                    rate = input.getInt(body + 4)
                }
                "data" -> if (rate in 8_000..96_000 && n >= 2) {
                    val samples = n / 2
                    val count = (samples.toLong() * MIRROR_RATE / rate).toInt()
                    return ShortArray(count) { i ->
                        val at = i.toLong() * rate
                        val index = (at / MIRROR_RATE).toInt()
                        val fraction = (at % MIRROR_RATE).toFloat() / MIRROR_RATE
                        val a = input.getShort(body + index * 2).toInt()
                        val b = input.getShort(body + min(samples - 1, index + 1) * 2).toInt()
                        (a + (b - a) * fraction).roundToInt().toShort()
                    }
                }
            }
            pos = body + n + (n and 1)
        }
        return ShortArray(0)
    }

    private fun compress(pcm: ShortArray): MirrorTrack {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, MIRROR_RATE, 1)
        format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        format.setInteger(MediaFormat.KEY_BIT_RATE, 96_000)
        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        try {
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()
            val info = MediaCodec.BufferInfo()
            val packets = ArrayList<Pair<Long, ByteArray>>()
            var metadata: MediaFormat? = null
            val length = pcm.size.toLong() * 1_000_000 / MIRROR_RATE
            var sample = 0
            var ended = false
            var idle = 0
            while (true) {
                check(++idle < 350) { "AAC encoder stalled" }
                if (!ended) {
                    val index = encoder.dequeueInputBuffer(4_000)
                    if (index >= 0) {
                        val time = sample.toLong() * 1_000_000 / MIRROR_RATE
                        if (sample == pcm.size) {
                            encoder.queueInputBuffer(index, 0, 0, time, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            ended = true
                        } else {
                            val buffer = checkNotNull(encoder.getInputBuffer(index))
                            buffer.clear()
                            buffer.order(ByteOrder.nativeOrder())
                            val count = minOf(1024, pcm.size - sample, buffer.remaining() / 2)
                            check(count > 0)
                            buffer.asShortBuffer().put(pcm, sample, count)
                            encoder.queueInputBuffer(index, 0, count * 2, time, 0)
                            sample += count
                        }
                        idle = 0
                    }
                }
                val index = encoder.dequeueOutputBuffer(info, if (ended) 8_000L else 0L)
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    metadata = encoder.outputFormat
                } else if (index >= 0) {
                    val pts = info.presentationTimeUs
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 &&
                        pts in 0L until length && pts > (packets.lastOrNull()?.first ?: -1L)) {
                        val buffer = checkNotNull(encoder.getOutputBuffer(index))
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        val data = ByteArray(info.size)
                        buffer.get(data)
                        packets += pts to data
                    }
                    encoder.releaseOutputBuffer(index, false)
                    idle = 0
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            check(packets.isNotEmpty()) { "Missing AAC samples" }
            return MirrorTrack(checkNotNull(metadata), packets)
        } finally {
            runCatching { encoder.stop() }
            encoder.release()
        }
    }
}

/** AAC is encoded before the muxer starts; packets are interleaved with the corresponding video. */
internal class MirrorTrack(
    val format: MediaFormat, private val packets: List<Pair<Long, ByteArray>>
) {
    private val info = MediaCodec.BufferInfo()
    private var cursor = 0

    fun writeUntil(mux: MediaMuxer, index: Int, ptsUs: Long) {
        while (cursor < packets.size && packets[cursor].first <= ptsUs) {
            val (time, data) = packets[cursor++]
            info.set(0, data.size, time, MediaCodec.BUFFER_FLAG_KEY_FRAME)
            mux.writeSampleData(index, ByteBuffer.wrap(data), info)
        }
    }

    fun write(mux: MediaMuxer, index: Int) = writeUntil(mux, index, Long.MAX_VALUE)
}
