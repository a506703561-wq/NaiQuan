package dev.naiquan

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test

class MotionExportTest {
    @Test fun loopingStickerUsesTransparentIndexAndSurvivesCodeResets() {
        val size = 384
        val out = ByteArrayOutputStream()
        val gif = MirrorStudio.Loop(out, size)
        val frame = IntArray(size * size) { index ->
            val red = index % 6 * 51
            val green = index / 6 % 7 * 255 / 6
            val blue = index / 42 % 6 * 51
            0xff000000.toInt() or (red shl 16) or (green shl 8) or blue
        }
        frame[0] = 0
        gif.add(frame, 8)
        frame.reverse()
        gif.add(frame, 9)
        gif.end()
        val bytes = out.toByteArray()
        assertTrue(bytes.toString(Charsets.ISO_8859_1).contains("NETSCAPE2.0"))
        // The Android compile bootclasspath excludes desktop APIs. Local JUnit runs on the
        // JDK, so resolve its independent GIF decoder there, keeping it out of the APK.
        val io = Class.forName("javax.imageio.ImageIO")
        val readerApi = Class.forName("javax.imageio.ImageReader")
        val bitmapApi = Class.forName("java.awt.image.BufferedImage")
        val readers = io.getMethod("getImageReadersByFormatName", String::class.java)
            .invoke(null, "GIF") as Iterator<*>
        val reader = checkNotNull(readers.next())
        val int = Int::class.javaPrimitiveType!!
        try {
            val input = io.getMethod("createImageInputStream", Any::class.java)
                .invoke(null, ByteArrayInputStream(bytes)) as java.io.Closeable
            input.use { stream ->
                readerApi.getMethod("setInput", Any::class.java).invoke(reader, stream)
                val count = readerApi.getMethod("getNumImages", Boolean::class.javaPrimitiveType!!)
                    .invoke(reader, true) as Int
                assertEquals(2, count)
                val b = readerApi.getMethod("read", int).invoke(reader, 1)
                assertEquals(size, bitmapApi.getMethod("getWidth").invoke(b) as Int)
                assertEquals(size, bitmapApi.getMethod("getHeight").invoke(b) as Int)
                val getRgb = bitmapApi.getMethod("getRGB", int, int)
                fun pixel(x: Int, y: Int) = getRgb.invoke(b, x, y) as Int
                assertEquals(0, pixel(size-1, size-1) ushr 24)
                for (i in frame.indices step 271) {
                    val decoded = pixel(i % size, i / size)
                    assertEquals(frame[i] and 0xffff00ff.toInt(), decoded and 0xffff00ff.toInt())
                    assertTrue(kotlin.math.abs((decoded shr 8 and 255) - (frame[i] shr 8 and 255)) <= 1)
                }
            }
        } finally {
            readerApi.getMethod("dispose").invoke(reader)
        }
    }
}
