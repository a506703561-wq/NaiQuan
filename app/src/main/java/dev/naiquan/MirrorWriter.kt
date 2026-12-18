package dev.naiquan

import android.content.Context
import android.database.sqlite.SQLiteFullException
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.system.ErrnoException
import android.system.OsConstants
import java.io.FileDescriptor
import java.io.IOException

internal class MirrorRenderChanged : IllegalStateException()

/** One frame buffer shared across the entire export. Audio is pre-encoded, then interleaved. */
internal class MirrorWriter(app: Context, private val library: MirrorLibrary) {
    private val resolver = app.contentResolver

    /** A provider may wrap the original write error. Only report a full volume
     * when the cause confirms it. A generic failure keeps the editor's retry hint. */
    internal fun failureHint(error: Throwable): String? {
        var issue: Throwable? = error
        var denied = false
        var io = false
        for (depth in 0 until 12) {
            val cause = issue ?: break
            if (cause is OutOfMemoryError) return "运行内存不足，请留在这里，稍后再保存"
            val code = (cause as? ErrnoException)?.errno
            val detail = cause.message.orEmpty()
            if (cause is SQLiteFullException || code == OsConstants.ENOSPC || code == OsConstants.EDQUOT ||
                "ENOSPC" in detail || "EDQUOT" in detail ||
                detail.contains("no space left on device", ignoreCase = true)) {
                return "存储空间不足，未保存。切到后台会丢失草稿"
            }
            if (cause is SecurityException || code == OsConstants.EACCES || code == OsConstants.EPERM)
                denied = true
            if (cause is IOException || cause is ErrnoException) io = true
            issue = cause.cause
        }
        return when {
            denied -> "系统未允许保存到相册，编辑还在，可稍后重试"
            io -> "未能保存到相册，画面还在，可重试"
            else -> null
        }
    }

    fun save(art: MirrorArtwork, cut: MirrorCut, look: MirrorLook, effects: Boolean, expectedSticker: Boolean,
             progress: (Int) -> Unit): String {
        val kind = cut.kind
        val webm = kind == MIRROR_VIDEO && look.background == 0
        if (webm) check(MirrorWebm.available && cut.fps == MirrorWebm.FPS)
        val size = when (kind) {
            MIRROR_PHOTO -> 512
            MIRROR_LOOP -> 384
            else -> if (webm) MirrorWebm.SIZE else 1080
        }
        val clip = cut.clip
        val audio = if (kind == MIRROR_VIDEO && !webm) clip.audio?.encode(clip.frames, cut.fps, effects) else null
        val image = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        try {
            fun draw(index: Int) {
                art.render(image, clip.frames[cut.index(index)], look)
                if (art.fallback != expectedSticker) throw MirrorRenderChanged()
                progress((index + 1) * 99 / cut.count)
            }
            library.publish(kind, webm) { uri ->
                when (kind) {
                    MIRROR_PHOTO -> checkNotNull(resolver.openOutputStream(uri)).buffered().use { out ->
                        draw(0)
                        check(image.compress(Bitmap.CompressFormat.PNG, 100, out))
                    }
                    MIRROR_LOOP -> checkNotNull(resolver.openOutputStream(uri)).buffered(65536).use { out ->
                        val gif = MirrorStudio.Loop(out, size)
                        val pixels = IntArray(size * size)
                        val mask = if (look.background == 0) BooleanArray(pixels.size) else null
                        repeat(cut.count) { i ->
                            draw(i)
                            image.getPixels(pixels, 0, size, 0, 0, size, size)
                            if (mask != null) outline(pixels, mask, size)
                            gif.add(pixels, if (i % 3 == 2) 9 else 8)
                        }
                        gif.end()
                    }
                    MIRROR_VIDEO -> if (webm) {
                        checkNotNull(resolver.openOutputStream(uri)).buffered(65536).use { out ->
                            MirrorWebm.write(out, image, cut.count, ::draw)
                        }
                    } else {
                        checkNotNull(resolver.openFileDescriptor(uri, "rw")).use { fd ->
                            encode(fd.fileDescriptor, image, cut.fps, cut.count, audio, ::draw)
                        }
                    }
                }
            }
        } finally {
            image.recycle()
        }
        // Only a committed publication gets a success message. The actual sound
        // track matters here, since an enabled effect may never have fired.
        return when {
            kind == MIRROR_PHOTO -> "图片已保存到本机相册「奶拳」"
            kind == MIRROR_LOOP -> "动图已保存到本机相册「奶拳」"
            webm -> "透明视频已保存到「奶拳」相册，不含声音"
            audio == null -> "无声视频已保存到本机相册「奶拳」"
            clip.audio?.hasVoice == true -> "视频已保存到「奶拳」相册，含录音"
            else -> "视频已保存到「奶拳」相册，仅含动作音效"
        }
    }

    /** One immutable mask per frame prevents a freshly drawn outline from growing recursively. */
    private fun outline(pixels: IntArray, mask: BooleanArray, side: Int) {
        for (i in pixels.indices) mask[i] = pixels[i] ushr 24 >= 128
        for (y in 1 until side - 1) for (x in 1 until side - 1) {
            val i = y * side + x
            if (!mask[i] && (mask[i-1] || mask[i+1] || mask[i-side] || mask[i+side] ||
                    mask[i-side-1] || mask[i-side+1] || mask[i+side-1] || mask[i+side+1])) {
                pixels[i] = 0xFF382109.toInt()
            }
        }
    }

    /** MediaCodec's flexible YUV input planes can have device-specific row and pixel strides. */
    private fun encode(fd: FileDescriptor, image: Bitmap, fps: Int, total: Int, audio: MirrorTrack?, render: (Int) -> Unit) {
        val w = image.width
        val h = image.height
        val pixels = IntArray(w*h)
        val yuv = MirrorYuv(w, h)
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, 6_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val mux = MediaMuxer(fd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            try {
                val info = MediaCodec.BufferInfo()
                var track = -1
                var sound = -1
                var n = 0
                var idle = 0
                var frames = 0
                while (true) {
                    check(idle++ < 300)
                    if (n <= total) {
                        val idx = codec.dequeueInputBuffer(10_000)
                        if (idx >= 0) {
                            val pts = n * 1_000_000L / fps
                            if (n == total) {
                                codec.queueInputBuffer(idx, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            } else {
                                render(n)
                                image.getPixels(pixels, 0, w, 0, 0, w, h)
                                yuv.fill(checkNotNull(codec.getInputImage(idx)), pixels)
                                codec.queueInputBuffer(idx, 0, w*h*3/2, pts, 0)
                            }
                            n++
                            idle = 0
                        }
                    }
                    val out = codec.dequeueOutputBuffer(info, if (n > total) 10_000L else 0L)
                    if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        track = mux.addTrack(codec.outputFormat)
                        if (audio != null) sound = mux.addTrack(audio.format)
                        mux.start()
                    } else if (out >= 0) {
                        if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                            mux.writeSampleData(track, checkNotNull(codec.getOutputBuffer(out)), info)
                            if (sound >= 0) audio?.writeUntil(mux, sound, info.presentationTimeUs)
                            frames++
                        }
                        codec.releaseOutputBuffer(out, false)
                        idle = 0
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
                check(frames > 0)
                if (sound >= 0) audio?.write(mux, sound)
                mux.stop()
            } finally {
                mux.release()
            }
            codec.stop()
        } finally {
            codec.release()
        }
    }
}
