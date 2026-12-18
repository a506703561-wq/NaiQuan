package dev.naiquan

import java.io.ByteArrayOutputStream
import java.io.OutputStream

/** WebM VP8 alpha method 1, https://wiki.webmproject.org/alpha-channel .
 * A single video track has AlphaMode=1 and one BlockAdditional with ID 1 on every frame.
 * The segment streams directly into a pending MediaStore item. Only the current cluster
 * is retained, and seek points are emitted for joint colour and alpha keyframes. */
internal class MirrorWebmContainer(
    output: OutputStream, width: Int, height: Int, private val fps: Int, private val frames: Int
) {
    private class Ebml(val stream: OutputStream) {
        var bytes = 0L
            private set
        fun put(number: Long, count: Int) {
            for (byte in count - 1 downTo 0) stream.write((number ushr (byte * 8)).toInt() and 255)
            bytes += count
        }
        private fun byteCount(value: Long) = ((71 - java.lang.Long.numberOfLeadingZeros(value)) / 8).coerceAtLeast(1)
        fun header(id: Int, length: Int) {
            put(id.toLong(), byteCount(id.toLong()))
            var size = 1
            while (length.toLong() >= (1L shl (7 * size)) - 1) size++
            put(length.toLong() or (1L shl (7 * size)), size)
        }
        fun payload(data: ByteArray) {
            stream.write(data)
            bytes += data.size
        }
        fun data(id: Int, data: ByteArray) {
            header(id, data.size)
            payload(data)
        }
        fun text(id: Int, value: String) = data(id, value.toByteArray())
        fun number(id: Int, value: Long) {
            val count = byteCount(value)
            header(id, count)
            put(value, count)
        }
        fun element(id: Int, contents: ByteArrayOutputStream) {
            header(id, contents.size())
            contents.writeTo(stream)
            bytes += contents.size()
        }
        fun group(id: Int, body: Ebml.() -> Unit) {
            val data = ByteArrayOutputStream()
            Ebml(data).body()
            element(id, data)
        }
    }

    private val root = Ebml(output)
    private val start: Long
    private var count = 0
    private var base = 0L
    private var previous = 0L
    private val cluster = ByteArrayOutputStream(128 * 1024)
    private val body = Ebml(cluster)
    private val cues = ByteArrayOutputStream()

    init {
        root.group(0x1A45DFA3) {
            number(0x4286, 1)
            number(0x42F7, 1)
            number(0x42F2, 4)
            number(0x42F3, 8)
            text(0x4282, "webm")
            number(0x4287, 4)
            number(0x4285, 2)
        }
        root.put(0x18538067, 4)
        root.put(0x01FFFFFFFFFFFFFFL, 8) // Unknown segment size for a non-seekable output stream.
        start = root.bytes
        root.group(0x1549A966) {
            number(0x2AD7B1, 1_000_000)
            header(0x4489, 8)
            put((frames * 1000.0 / fps).toBits(), 8)
            text(0x4D80, "NaiQuan")
            text(0x5741, "NaiQuan")
        }
        root.group(0x1654AE6B) {
            group(0xAE) {
                number(0xD7, 1)
                number(0x73C5, 1)
                number(0x83, 1)
                number(0x9C, 0)
                number(0x55EE, 1)
                number(0x23E383, 1_000_000_000L / fps)
                text(0x86, "V_VP8")
                group(0xE0) {
                    number(0xB0, width.toLong())
                    number(0xBA, height.toLong())
                    number(0x53C0, 1)
                }
            }
        }
    }

    private fun flushCluster() {
        if (cluster.size() == 0) return
        root.element(0x1F43B675, cluster)
        cluster.reset()
    }

    fun frame(colour: ByteArray, alpha: ByteArray) {
        check(count < frames && colour.isNotEmpty() && alpha.isNotEmpty())
        // Bit 0 is VP8 frame_type. Seeking is safe only if both decoders can start here.
        val key = (colour[0].toInt() or alpha[0].toInt()) and 1 == 0
        check(count != 0 || key)
        val time = (count * 1000L + fps / 2) / fps
        if (key || cluster.size() >= 2 * 1024 * 1024) {
            flushCluster()
            base = time
            if (key) Ebml(cues).group(0xBB) {
                number(0xB3, time)
                group(0xB7) {
                    number(0xF7, 1)
                    number(0xF1, root.bytes - start)
                }
            }
            body.number(0xE7, base)
        }
        body.group(0xA0) {
            header(0xA1, colour.size + 4)
            put(0x81, 1)
            put(time - base, 2)
            put(0, 1)
            payload(colour)
            // DefaultDuration is in nanoseconds, BlockDuration is in whole track ticks.
            number(0x9B, ((count + 1) * 1000L + fps / 2) / fps - time)
            if (!key) {
                header(0xFB, 2)
                put(previous - time, 2)
            }
            group(0x75A1) {
                group(0xA6) {
                    number(0xEE, 1)
                    data(0xA5, alpha)
                }
            }
        }
        count++
        previous = time
    }

    fun finish() {
        check(count == frames && cues.size() > 0)
        flushCluster()
        root.element(0x1C53BB6B, cues)
    }
}
