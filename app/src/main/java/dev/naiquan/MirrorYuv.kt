package dev.naiquan

import android.media.Image

/** Reuse rows and honor each encoder's YUV layout. For WebM alpha, Y contains raw 0..255
 * opacity, never limited-range grayscale, and both unused chroma planes are neutral. */
internal class MirrorYuv(private val w: Int, private val h: Int, private val alpha: Boolean = false) {
    private val yLine = ByteArray(w)
    private val uLine = ByteArray(w / 2) { 128.toByte() }
    private val vLine = ByteArray(w / 2) { 128.toByte() }

    fun fill(image: Image, pixels: IntArray) {
        val planes = image.planes
        val y = planes[0].buffer.slice()
        val u = planes[1].buffer.slice()
        val v = planes[2].buffer.slice()
        val ys = planes[0].rowStride
        val us = planes[1].rowStride
        val vs = planes[2].rowStride
        val yPixel = planes[0].pixelStride
        val uPixel = planes[1].pixelStride
        val vPixel = planes[2].pixelStride
        for (row in 0 until h) {
            val at = row * w
            if (alpha) {
                for (col in 0 until w) yLine[col] = (pixels[at + col] ushr 24).toByte()
            } else for (col in 0 until w) {
                val pixel = pixels[at + col]
                val r = pixel shr 16 and 255
                val g = pixel shr 8 and 255
                val b = pixel and 255
                yLine[col] = (((66*r+129*g+25*b+128) shr 8)+16).toByte()
                if ((row or col) and 1 == 0) {
                    uLine[col/2] = (((-38*r-74*g+112*b+128) shr 8)+128).toByte()
                    vLine[col/2] = (((112*r-94*g-18*b+128) shr 8)+128).toByte()
                }
            }
            if (yPixel == 1) {
                y.position(row * ys)
                y.put(yLine)
            } else for (col in yLine.indices) y.put(row*ys+col*yPixel, yLine[col])
            if (row and 1 == 0) {
                val uRow = row/2*us
                val vRow = row/2*vs
                if (uPixel == 1 && vPixel == 1) {
                    u.position(uRow)
                    u.put(uLine)
                    v.position(vRow)
                    v.put(vLine)
                } else for (col in uLine.indices) {
                    // An interleaved codec may return overlapping U and V buffers.
                    u.put(uRow+col*uPixel, uLine[col])
                    v.put(vRow+col*vPixel, vLine[col])
                }
            }
        }
    }
}
