package dev.naiquan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.opengl.GLES30 as GL
import android.opengl.GLUtils
import android.opengl.Matrix
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

/** Shared portrait texture, viewed stereoscopically above the left control deck. */
internal class MirrorXrFinder(
    context: Context, private val avatar: MirrorAvatar, private val framing: Int, background: Int
) : AutoCloseable {
    private val target = IntArray(1)
    private val depth = IntArray(1)
    private val textures = IntArray(2)
    private val previous = IntArray(2)
    private val clear = FloatArray(4)
    private val transient = intArrayOf(GL.GL_DEPTH_ATTACHMENT)
    private val program = GL.glCreateProgram()
    private val transform: Int
    private val mirrorClip = FloatArray(16)
    private val clip = FloatArray(16)
    private var lastTime = Float.NEGATIVE_INFINITY
    private var closed = false

    // Same width, centre line and inward yaw as MirrorXrControls.Deck(-1).
    // The lower edge clears the top of the backing plate by 24 mm.
    private val card = FloatArray(16).apply {
        val r = sqrt(.47f * .47f + .42f * .42f)
        this[0] = .218f * .42f / r
        this[2] = -.218f * .47f / r
        this[5] = .218f
        this[8] = .47f / r
        this[10] = .42f / r
        this[12] = -.47f
        this[13] = .22f + .382f / 2f + .024f + .218f / 2f
        this[14] = .82f
        this[15] = 1f
    }

    init {
        GL.glGetIntegerv(GL.GL_DRAW_FRAMEBUFFER_BINDING, previous, 0)
        GL.glGetIntegerv(GL.GL_RENDERBUFFER_BINDING, previous, 1)
        try {
            val status = IntArray(1)
            fun attach(type: Int, source: String) {
                val shader = GL.glCreateShader(type)
                try {
                    GL.glShaderSource(shader, source)
                    GL.glCompileShader(shader)
                    GL.glGetShaderiv(shader, GL.GL_COMPILE_STATUS, status, 0)
                    check(status[0] != 0) { GL.glGetShaderInfoLog(shader) }
                    GL.glAttachShader(program, shader)
                } finally {
                    GL.glDeleteShader(shader)
                }
            }
            attach(GL.GL_VERTEX_SHADER, FINDER_VERTEX)
            attach(GL.GL_FRAGMENT_SHADER, FINDER_FRAGMENT)
            GL.glLinkProgram(program)
            GL.glGetProgramiv(program, GL.GL_LINK_STATUS, status, 0)
            check(status[0] != 0) { GL.glGetProgramInfoLog(program) }
            transform = GL.glGetUniformLocation(program, "clip")
            GL.glUseProgram(program)
            GL.glUniform1i(GL.glGetUniformLocation(program, "portrait"), 0)
            GL.glUniform1i(GL.glGetUniformLocation(program, "backdrop"), 1)
            GL.glActiveTexture(GL.GL_TEXTURE0)
            GL.glGenTextures(2, textures, 0)
            fun allocate(index: Int, format: Int) {
                GL.glBindTexture(GL.GL_TEXTURE_2D, textures[index])
                GL.glTexStorage2D(GL.GL_TEXTURE_2D, 1, format, SIZE, SIZE)
                GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_WRAP_S, GL.GL_CLAMP_TO_EDGE)
                GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_WRAP_T, GL.GL_CLAMP_TO_EDGE)
                GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_MIN_FILTER, GL.GL_LINEAR)
                GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_MAG_FILTER, GL.GL_LINEAR)
            }
            // Hardware decodes the sRGB background before filtering. The avatar
            // has its own 2.2 transfer curve, so its target remains ordinary RGBA8.
            allocate(1, GL.GL_SRGB8_ALPHA8)
            uploadBackground(context, background)
            allocate(0, GL.GL_RGBA8)
            GL.glGenRenderbuffers(1, depth, 0)
            GL.glBindRenderbuffer(GL.GL_RENDERBUFFER, depth[0])
            GL.glRenderbufferStorage(GL.GL_RENDERBUFFER, GL.GL_DEPTH_COMPONENT24, SIZE, SIZE)
            GL.glGenFramebuffers(1, target, 0)
            GL.glBindFramebuffer(GL.GL_DRAW_FRAMEBUFFER, target[0])
            GL.glFramebufferTexture2D(GL.GL_DRAW_FRAMEBUFFER, GL.GL_COLOR_ATTACHMENT0,
                GL.GL_TEXTURE_2D, textures[0], 0)
            GL.glFramebufferRenderbuffer(GL.GL_DRAW_FRAMEBUFFER, GL.GL_DEPTH_ATTACHMENT,
                GL.GL_RENDERBUFFER, depth[0])
            check(GL.glCheckFramebufferStatus(GL.GL_DRAW_FRAMEBUFFER) == GL.GL_FRAMEBUFFER_COMPLETE)
        } catch (failure: Throwable) {
            close()
            throw failure
        } finally {
            GL.glBindFramebuffer(GL.GL_DRAW_FRAMEBUFFER, previous[0])
            GL.glBindRenderbuffer(GL.GL_RENDERBUFFER, previous[1])
            GL.glBindTexture(GL.GL_TEXTURE_2D, 0)
            GL.glUseProgram(0)
        }
    }

    private fun uploadBackground(context: Context, background: Int) {
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG)
            when (background) {
                1 -> canvas.drawColor(0xfffff4df.toInt())
                2 -> {
                    val options = BitmapFactory.Options().apply { inScaled = false; inSampleSize = 2 }
                    val ring = checkNotNull(BitmapFactory.decodeResource(context.resources,
                        R.drawable.ink_venue1, options))
                    try {
                        val side = min(ring.width, ring.height)
                        val x = (ring.width - side) / 2
                        val y = (ring.height - side) / 2
                        canvas.drawBitmap(ring, Rect(x, y, x + side, y + side), Rect(0, 0, SIZE, SIZE), paint)
                    } finally {
                        ring.recycle()
                    }
                }
                else -> {
                    canvas.drawColor(0xffd3dfdb.toInt())
                    paint.color = 0xffb8c9c7.toInt()
                    for (row in 0..15) for (col in (row % 2)..15 step 2) {
                        val x = col * (SIZE / 16f)
                        val y = row * (SIZE / 16f)
                        canvas.drawRect(x, y, x + SIZE / 16f, y + SIZE / 16f, paint)
                    }
                }
            }
            GLUtils.texSubImage2D(GL.GL_TEXTURE_2D, 0, 0, 0, bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    // For each clip plane, the support of the projected unit square is exact.
    private fun visible(): Boolean {
        for (i in 0..2) {
            val w = clip[15]
            if (w + clip[12 + i] + .5f * (abs(clip[3] + clip[i]) + abs(clip[7] + clip[4 + i])) < 0f ||
                w - clip[12 + i] + .5f * (abs(clip[3] - clip[i]) + abs(clip[7] - clip[4 + i])) < 0f)
                return false
        }
        return true
    }

    private fun refresh(frame: MirrorFrame, width: Int, height: Int) {
        GL.glGetIntegerv(GL.GL_DRAW_FRAMEBUFFER_BINDING, previous, 0)
        GL.glBindFramebuffer(GL.GL_DRAW_FRAMEBUFFER, target[0])
        try {
            GL.glViewport(0, 0, SIZE, SIZE)
            GL.glClearBufferfv(GL.GL_COLOR, 0, clear, 0)
            GL.glClear(GL.GL_DEPTH_BUFFER_BIT)
            GL.glDepthFunc(GL.GL_LESS)
            avatar.drawPortrait(frame, framing)
            GL.glInvalidateFramebuffer(GL.GL_DRAW_FRAMEBUFFER, 1, transient, 0)
            lastTime = frame.time
        } finally {
            GL.glBindVertexArray(0)
            GL.glDepthFunc(GL.GL_LEQUAL)
            GL.glBindFramebuffer(GL.GL_DRAW_FRAMEBUFFER, previous[0])
            GL.glViewport(0, 0, width, height)
        }
    }

    fun draw(viewProjection: FloatArray, width: Int, height: Int, mirrorToWorld: FloatArray, frame: MirrorFrame) {
        Matrix.multiplyMM(mirrorClip, 0, viewProjection, 0, mirrorToWorld, 0)
        Matrix.multiplyMM(clip, 0, mirrorClip, 0, card, 0)
        if (closed || !visible()) return
        // MirrorXrScene leaves VAO 0, LEQUAL depth testing and straight-alpha blend factors.
        try {
            // Both eyes receive the same predicted time, even if rendering is interrupted.
            if (frame.time < lastTime || frame.time - lastTime >= 1f / 15f) refresh(frame, width, height)
            GL.glUseProgram(program)
            GL.glUniformMatrix4fv(transform, 1, false, clip, 0)
            GL.glActiveTexture(GL.GL_TEXTURE1)
            GL.glBindTexture(GL.GL_TEXTURE_2D, textures[1])
            GL.glActiveTexture(GL.GL_TEXTURE0)
            GL.glBindTexture(GL.GL_TEXTURE_2D, textures[0])
            GL.glEnable(GL.GL_BLEND)
            GL.glDrawArrays(GL.GL_TRIANGLE_STRIP, 0, 4)
        } finally {
            GL.glDisable(GL.GL_BLEND)
            GL.glActiveTexture(GL.GL_TEXTURE1)
            GL.glBindTexture(GL.GL_TEXTURE_2D, 0)
            GL.glActiveTexture(GL.GL_TEXTURE0)
            GL.glBindTexture(GL.GL_TEXTURE_2D, 0)
            GL.glUseProgram(0)
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        GL.glDeleteFramebuffers(1, target, 0)
        GL.glDeleteRenderbuffers(1, depth, 0)
        GL.glDeleteTextures(2, textures, 0)
        GL.glDeleteProgram(program)
    }

    private companion object { const val SIZE = 256 }
}

private const val FINDER_VERTEX = """#version 300 es
uniform mat4 clip;
out vec2 point;
void main() {
    point = vec2(gl_VertexID & 1, gl_VertexID >> 1) - .5;
    gl_Position = clip * vec4(point, 0., 1.);
}
"""

private const val FINDER_FRAGMENT = """#version 300 es
precision highp float;
uniform sampler2D portrait, backdrop;
in vec2 point;
out vec4 color;
void main() {
    vec2 d = abs(point) - .42;
    float edge = length(max(d, 0.)) + min(max(d.x,d.y), 0.) - .08;
    float aa = max(.0001, fwidth(edge) * .55);
    // The portrait projection and Android bitmap both store the top row at v=0.
    vec2 uv = .5 + point * vec2(1., -1.) / .972;
    vec4 layer = texture(portrait, uv);
    vec3 bg = texture(backdrop, uv).rgb;
    if (edge >= aa) discard;
    vec3 frog = pow(layer.rgb / max(layer.a, .0001), vec3(2.2));
    vec3 rgb = mix(bg, frog, layer.a);
    rgb = mix(rgb, vec3(1., .75, .34), smoothstep(-.014-aa, -.014+aa, edge));
    color = vec4(rgb, 1. - smoothstep(-aa, aa, edge));
}
"""
