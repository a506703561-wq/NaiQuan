package dev.naiquan

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.opengl.EGL14 as EGL
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.GLES30 as GL
import android.util.Log
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

/**
 * A private, unshared GL context for the mirror worker. The activity's spatial
 * renderer and its swapchain are never read or made current here. Portraits,
 * preview and video use exactly the same path. Reuse the framebuffer until
 * the output resolution changes and release everything on leaving the studio.
 */
internal class MirrorRenderer(context: Context) : Closeable {
    private val assets = context.applicationContext.assets
    private var session: PortraitSession? = null
    private var closed = false

    /** Draw just the model over the caller's existing background. On failure
     * the canvas remains available for the studio's inexpensive fallback. */
    fun draw(canvas: Canvas, frame: MirrorFrame, framing: Int): Boolean {
        val side = min(canvas.width, canvas.height)
        if (closed || side <= 0) return false
        return try {
            val renderer = session ?: PortraitSession().also {
                session = it
                it.open(assets)
            }
            val layer = renderer.render(side, frame, framing)
            val x = (canvas.width - side) / 2
            val y = (canvas.height - side) / 2
            canvas.drawBitmap(layer, null, Rect(x, y, x + side, y + side), null)
            true
        } catch (failure: Exception) {
            unavailable(failure)
        } catch (failure: OutOfMemoryError) {
            unavailable(failure)
        }
    }

    private fun unavailable(failure: Throwable): Boolean {
        close()
        Log.w("NaiQuanMirror", "Model portrait unavailable for this session", failure)
        return false
    }

    override fun close() {
        closed = true
        session?.close()
        session = null
    }
}

private class PortraitSession : Closeable {
    private var display = EGL.EGL_NO_DISPLAY
    private var surface = EGL.EGL_NO_SURFACE
    private var context = EGL.EGL_NO_CONTEXT
    private var initialized = false
    private lateinit var avatar: MirrorAvatar
    private var target: PortraitTarget? = null

    fun open(assets: AssetManager) {
        // The studio owns a serial executor. Do not replace another renderer's context.
        check(EGL.eglGetCurrentContext() == EGL.EGL_NO_CONTEXT)
        display = EGL.eglGetDisplay(EGL.EGL_DEFAULT_DISPLAY)
        check(display != EGL.EGL_NO_DISPLAY)
        val version = IntArray(2)
        check(EGL.eglInitialize(display, version, 0, version, 1))
        initialized = true
        val config = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        val attributes = intArrayOf(
            EGL.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL.EGL_SURFACE_TYPE, EGL.EGL_PBUFFER_BIT,
            EGL.EGL_RED_SIZE, 8, EGL.EGL_GREEN_SIZE, 8,
            EGL.EGL_BLUE_SIZE, 8, EGL.EGL_ALPHA_SIZE, 8, EGL.EGL_NONE
        )
        check(EGL.eglChooseConfig(display, attributes, 0, config, 0, 1, count, 0) && count[0] > 0)
        val cfg = checkNotNull(config[0])
        context = EGL.eglCreateContext(display, cfg, EGL.EGL_NO_CONTEXT,
            intArrayOf(EGL.EGL_CONTEXT_CLIENT_VERSION, 3, EGL.EGL_NONE), 0)
        check(context != EGL.EGL_NO_CONTEXT)
        surface = EGL.eglCreatePbufferSurface(display, cfg,
            intArrayOf(EGL.EGL_WIDTH, 1, EGL.EGL_HEIGHT, 1, EGL.EGL_NONE), 0)
        check(surface != EGL.EGL_NO_SURFACE)
        check(EGL.eglMakeCurrent(display, surface, surface, context))
        GL.glEnable(GL.GL_DEPTH_TEST)
        GL.glClearColor(0f, 0f, 0f, 0f)
        GL.glDisable(GL.GL_DITHER)
        avatar = MirrorAvatar(assets)
        requireGl("model upload")
    }

    fun render(side: Int, frame: MirrorFrame, framing: Int): Bitmap {
        check(EGL.eglGetCurrentContext() == context)
        val current = target
        val dst = if (current != null && current.size == side) current else {
            current?.close()
            target = null
            PortraitTarget(side).also { target = it }
        }
        dst.start()
        avatar.draw(frame, framing)
        return dst.read()
    }

    override fun close() {
        if (!initialized) return
        // All GPU objects, including any partially loaded meshes, are owned
        // only by this context. Destroying it also frees those objects.
        if (context != EGL.EGL_NO_CONTEXT && EGL.eglGetCurrentContext() == context) {
            target?.close()
            EGL.eglMakeCurrent(display, EGL.EGL_NO_SURFACE, EGL.EGL_NO_SURFACE, EGL.EGL_NO_CONTEXT)
        }
        target = null
        if (surface != EGL.EGL_NO_SURFACE) EGL.eglDestroySurface(display, surface)
        if (context != EGL.EGL_NO_CONTEXT) EGL.eglDestroyContext(display, context)
        EGL.eglTerminate(display)
        initialized = false
    }
}

/** Render against transparent black, then resolve multisample coverage. RGBA
 * in the resolved buffer is already premultiplied, as expected by Canvas. */
private class PortraitTarget(val size: Int) : Closeable {
    private val fb = IntArray(2)
    private val rb = IntArray(3)
    private val pixels = ByteBuffer.allocateDirect(size * size * 4).order(ByteOrder.nativeOrder())
    private val layer = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    private val sampled: Boolean

    init {
        GL.glGenFramebuffers(fb.size, fb, 0)
        GL.glGenRenderbuffers(rb.size, rb, 0)
        val supported = IntArray(1)
        GL.glGetIntegerv(GL.GL_MAX_SAMPLES, supported, 0)
        val samples = if (supported[0] >= 4 && size <= 720) 4 else if (supported[0] >= 2) 2 else 0
        // GL_MAX_SAMPLES is a device maximum. A specific color/depth pair
        // may support fewer samples. Keep the 3D export in that case.
        sampled = samples > 0 && allocate(samples)
        if (!sampled) check(allocate(0)) { "No RGBA portrait target" }
    }

    private fun allocate(samples: Int): Boolean {
        GL.glBindFramebuffer(GL.GL_FRAMEBUFFER, fb[0])
        attach(0, GL.GL_COLOR_ATTACHMENT0, GL.GL_RGBA8, samples)
        attach(1, GL.GL_DEPTH_ATTACHMENT, GL.GL_DEPTH_COMPONENT24, samples)
        val complete = GL.glCheckFramebufferStatus(GL.GL_FRAMEBUFFER) == GL.GL_FRAMEBUFFER_COMPLETE
        if (GL.glGetError() != GL.GL_NO_ERROR || !complete) return false
        if (samples > 0) {
            GL.glBindFramebuffer(GL.GL_FRAMEBUFFER, fb[1])
            attach(2, GL.GL_COLOR_ATTACHMENT0, GL.GL_RGBA8, 0)
            val resolved = GL.glCheckFramebufferStatus(GL.GL_FRAMEBUFFER) == GL.GL_FRAMEBUFFER_COMPLETE
            if (GL.glGetError() != GL.GL_NO_ERROR || !resolved) return false
        }
        return true
    }

    private fun attach(index: Int, attachment: Int, format: Int, samples: Int) {
        GL.glBindRenderbuffer(GL.GL_RENDERBUFFER, rb[index])
        if (samples == 0) GL.glRenderbufferStorage(GL.GL_RENDERBUFFER, format, size, size)
        else GL.glRenderbufferStorageMultisample(GL.GL_RENDERBUFFER, samples, format, size, size)
        GL.glFramebufferRenderbuffer(GL.GL_FRAMEBUFFER, attachment, GL.GL_RENDERBUFFER, rb[index])
    }

    fun start() {
        GL.glBindFramebuffer(GL.GL_FRAMEBUFFER, fb[0])
        GL.glViewport(0, 0, size, size)
        GL.glClear(GL.GL_COLOR_BUFFER_BIT or GL.GL_DEPTH_BUFFER_BIT)
    }

    fun read(): Bitmap {
        if (sampled) {
            GL.glBindFramebuffer(GL.GL_DRAW_FRAMEBUFFER, fb[1])
            GL.glBlitFramebuffer(0, 0, size, size, 0, 0, size, size, GL.GL_COLOR_BUFFER_BIT, GL.GL_NEAREST)
            GL.glBindFramebuffer(GL.GL_READ_FRAMEBUFFER, fb[1])
        }
        // The vertex shader puts the portrait's top at GL row zero. Native
        // Android RGBA_8888 bytes can be copied without a CPU flip or swizzle.
        pixels.clear()
        GL.glReadPixels(0, 0, size, size, GL.GL_RGBA, GL.GL_UNSIGNED_BYTE, pixels)
        requireGl("portrait read")
        // Check the transparent model layer before the room, ring or caption can mask a
        // failed draw. A sparse grid avoids a second readback or a scan of every pixel.
        var visible = 0
        scan@ for (row in 0 until 16) {
            val y = (row * 2 + 1) * size / 32
            for (column in 0 until 16) {
                val x = (column * 2 + 1) * size / 32
                val offset = (y * size + x) * 4
                if ((pixels.get(offset + 3).toInt() and 255) < 32) continue
                val color = pixels.get(offset).toInt() or pixels.get(offset + 1).toInt() or
                    pixels.get(offset + 2).toInt()
                if ((color and 255) > 8 && ++visible >= 5) break@scan
            }
        }
        check(visible >= 5) { "Empty portrait layer" }
        pixels.rewind()
        layer.copyPixelsFromBuffer(pixels)
        return layer
    }

    override fun close() {
        GL.glDeleteFramebuffers(fb.size, fb, 0)
        GL.glDeleteRenderbuffers(rb.size, rb, 0)
        layer.recycle()
    }
}

private fun requireGl(operation: String) {
    val error = GL.glGetError()
    check(error == GL.GL_NO_ERROR) { "$operation failed with GL error $error" }
}
