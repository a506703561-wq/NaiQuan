package dev.naiquan

import android.content.res.AssetManager
import android.opengl.GLES30 as GL
import android.opengl.Matrix
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * A world-locked portal. All meshes are in mirror metres (+Y up, +Z towards
 * the wearer). Only the hole is flat. The room, actor, lip and glass are
 * independently projected into each eye, with one common depth buffer.
 *
 * Construct, draw and release on the current, dedicated XR EGL context.
 * The caller owns the eye framebuffer and submits the overlay afterwards.
 */
internal class MirrorXrScene(assets: AssetManager) : AutoCloseable {
    private class Piece(
        val vao: Int, val count: Int, val type: Int, val offset: Int,
        val base: FloatArray, val light: FloatArray, val metal: Float
    )

    private val scratch = IntArray(1)
    private val arrays = ArrayList<Int>()
    private val buffers = ArrayList<Int>()
    private val clip = FloatArray(16)
    private val inverse = FloatArray(16)
    private val modelClip = FloatArray(16)
    private val program = mirrorSceneProgram()
    private fun uniform(name: String) = GL.glGetUniformLocation(program, name)
        .also { check(it >= 0) { "Missing mirror uniform $name" } }

    private val projection = uniform("uProjection")
    private val mode = uniform("uMode")
    private val base = uniform("uBase")
    private val light = uniform("uLight")
    private val metal = uniform("uMetal")
    private val eye = uniform("uEye")
    private val hall = load(assets, "mirrorhall")
    private val shadow = load(assets, "shadow")
    private val frameMesh = load(assets, "frogmirror")
    private val glass = load(assets, "frogglass")
    private val opening = aperture()
    val avatar = MirrorAvatar(assets).apply { configureXr(ACTOR_DISTANCE - .018f) }
    private var closed = false

    fun draw(
        viewProjection: FloatArray, width: Int, height: Int,
        mirrorToWorld: FloatArray, frame: MirrorFrame
    ) {
        check(!closed)
        require(viewProjection.size >= 16 && mirrorToWorld.size >= 16 && width > 0 && height > 0)
        GL.glViewport(0, 0, width, height)
        GL.glDisable(GL.GL_SCISSOR_TEST)
        GL.glDisable(GL.GL_CULL_FACE)
        GL.glDisable(GL.GL_BLEND)
        GL.glDisable(GL.GL_STENCIL_TEST)
        GL.glDisable(GL.GL_DEPTH_TEST)
        GL.glColorMask(true, true, true, true)
        GL.glDepthMask(true)
        GL.glDepthRangef(0f, 1f)
        GL.glDepthFunc(GL.GL_LEQUAL)
        GL.glStencilMask(0xff)
        GL.glClearColor(.012f, .024f, .046f, 1f)
        GL.glClearDepthf(1f)
        GL.glClearStencil(0)
        GL.glClear(GL.GL_COLOR_BUFFER_BIT or GL.GL_DEPTH_BUFFER_BIT or GL.GL_STENCIL_BUFFER_BIT)
        try {
            Matrix.multiplyMM(clip, 0, viewProjection, 0, mirrorToWorld, 0)
            if (!Matrix.invertM(inverse, 0, clip, 0)) return
            // A perspective camera centre maps to (0,0,B,0) in clip space.
            // The inverse's third column therefore locates the actual eye in
            // mirror coordinates even for an asymmetric OpenXR frustum.
            val w = inverse[11]
            if (!w.isFinite() || abs(w) < 1e-7f) return
            val eyeZ = inverse[10] / w
            GL.glUseProgram(program)
            GL.glUniform3f(eye, inverse[8] / w, inverse[9] / w, eyeZ)
            GL.glDepthMask(false)
            // The sky uses gl_VertexID only. Keep our own VAO bound so no
            // attributes from a preceding overlay are touched on the second eye.
            GL.glBindVertexArray(opening)
            pass(SKY, inverse)
            GL.glDrawArrays(GL.GL_TRIANGLES, 0, 3)

            if (eyeZ > .002f) {
                // Write a single bit through the real opening. The mask writes
                // neither colour nor depth, so the room can project behind it.
                GL.glEnable(GL.GL_STENCIL_TEST)
                GL.glStencilMask(1)
                GL.glStencilFunc(GL.GL_ALWAYS, 1, 1)
                GL.glStencilOp(GL.GL_KEEP, GL.GL_KEEP, GL.GL_REPLACE)
                GL.glColorMask(false, false, false, false)
                pass(UNLIT, clip)
                GL.glDrawArrays(GL.GL_TRIANGLE_FAN, 0, FAN_SIZE)
                GL.glColorMask(true, true, true, true)
                GL.glStencilMask(0)
                GL.glStencilOp(GL.GL_KEEP, GL.GL_KEEP, GL.GL_KEEP)
                GL.glStencilFunc(GL.GL_EQUAL, 1, 1)
                GL.glEnable(GL.GL_DEPTH_TEST)
                GL.glDepthMask(true)
                mesh(hall, UNLIT, clip)

                // Contact shadow follows the feet on the floor at y=-1.13.
                // Body offsets themselves are already applied inside MirrorAvatar.
                clip.copyInto(modelClip)
                Matrix.translateM(modelClip, 0, frame.lean, -1.119f, frame.depth - ACTOR_DISTANCE)
                Matrix.scaleM(modelClip, 0, 1.77f, 1f, 1.5f)
                blend()
                mesh(shadow, CONTACT, modelClip)
                GL.glDisable(GL.GL_BLEND)
                GL.glDepthMask(true)
                clip.copyInto(modelClip)
                Matrix.translateM(modelClip, 0, 0f, MirrorKinematics.DROP - MirrorKinematics.EYES,
                    -ACTOR_DISTANCE)
                avatar.draw(frame, 2, modelClip)
                GL.glUseProgram(program)
                GL.glDisable(GL.GL_STENCIL_TEST)
            }
            GL.glEnable(GL.GL_DEPTH_TEST)
            GL.glDepthMask(true)
            mesh(frameMesh, GLAZE, clip)
            // The glass GLB has an empty centre. Keep the crystal bevel and
            // corner highlights behind the opaque front lip and the sculpted paws.
            blend()
            mesh(glass, UNLIT, clip)
        } finally {
            // Fixed contract with the button renderer. No synchronous GL state
            // reads per eye, and no framebuffer or viewport switch.
            GL.glBindVertexArray(0)
            GL.glBindBuffer(GL.GL_ARRAY_BUFFER, 0)
            GL.glActiveTexture(GL.GL_TEXTURE0)
            GL.glBindTexture(GL.GL_TEXTURE_2D, 0)
            GL.glUseProgram(0)
            GL.glDisable(GL.GL_BLEND)
            GL.glDisable(GL.GL_STENCIL_TEST)
            GL.glStencilMask(0xff)
            GL.glStencilOp(GL.GL_KEEP, GL.GL_KEEP, GL.GL_KEEP)
            GL.glStencilFunc(GL.GL_ALWAYS, 0, 0xff)
            GL.glColorMask(true, true, true, true)
            GL.glDepthMask(true)
            GL.glEnable(GL.GL_DEPTH_TEST)
            GL.glDepthFunc(GL.GL_LEQUAL)
        }
    }

    private fun blend() {
        GL.glDepthMask(false)
        GL.glEnable(GL.GL_BLEND)
        GL.glBlendEquation(GL.GL_FUNC_ADD)
        GL.glBlendFuncSeparate(GL.GL_SRC_ALPHA, GL.GL_ONE_MINUS_SRC_ALPHA,
            GL.GL_ONE, GL.GL_ONE_MINUS_SRC_ALPHA)
    }

    private fun pass(kind: Int, transform: FloatArray) {
        GL.glUniform1i(mode, kind)
        GL.glUniformMatrix4fv(projection, 1, false, transform, 0)
    }

    private fun mesh(pieces: Array<Piece>, kind: Int, transform: FloatArray) {
        pass(kind, transform)
        for (piece in pieces) {
            GL.glUniform4fv(base, 1, piece.base, 0)
            if (kind == GLAZE) {
                GL.glUniform4fv(light, 1, piece.light, 0)
                GL.glUniform1f(metal, piece.metal)
            }
            GL.glBindVertexArray(piece.vao)
            GL.glDrawElements(GL.GL_TRIANGLES, piece.count, piece.type, piece.offset)
        }
    }

    private fun vao(): Int {
        GL.glGenVertexArrays(1, scratch, 0)
        val array = scratch[0]
        check(array != 0)
        arrays.add(array)
        GL.glBindVertexArray(array)
        return array
    }

    private fun upload(bytes: ByteBuffer): Int {
        GL.glGenBuffers(1, scratch, 0)
        val buffer = scratch[0]
        check(buffer != 0)
        buffers.add(buffer)
        GL.glBindBuffer(GL.GL_ARRAY_BUFFER, buffer)
        GL.glBufferData(GL.GL_ARRAY_BUFFER, bytes.remaining(), bytes, GL.GL_STATIC_DRAW)
        return buffer
    }

    /** Match tools/frog_mirror.py's 24 segments per quadrant and tangent points.
     * Only the redundant collinear samples on the four straight edges are omitted. */
    private fun aperture(): Int {
        val data = ByteBuffer.allocateDirect(FAN_SIZE * 12).order(ByteOrder.nativeOrder())
        fun point(x: Float, y: Float) {
            data.putFloat(x).putFloat(y).putFloat(.002f)
        }
        point(0f, 0f)
        for (quadrant in 0..3) {
            val cx = if (quadrant == 0 || quadrant == 3) .42f else -.42f
            val cy = if (quadrant < 2) .60f else -.60f
            for (i in 0..ARC_STEPS) {
                val angle = (quadrant + i.toDouble() / ARC_STEPS) * PI / 2
                point(cx + (cos(angle) * .2).toFloat(), cy + (sin(angle) * .2).toFloat())
            }
        }
        point(.62f, .60f)
        data.flip()
        val array = vao()
        upload(data)
        GL.glEnableVertexAttribArray(0)
        GL.glVertexAttribPointer(0, 3, GL.GL_FLOAT, false, 0, 0)
        GL.glBindVertexArray(0)
        return array
    }

    /** These four GLBs contain one identity-space mesh each. Reuse the original
     * chunk for the attribute streams and indices; no JVM-side per-vertex copies. */
    private fun load(assets: AssetManager, name: String): Array<Piece> {
        val bytes = assets.open("arena/$name.glb").use { it.readBytes() }
        val raw = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(raw.getInt(0) == 0x46546c67 && raw.getInt(4) == 2 && raw.getInt(8) == bytes.size)
        val jsonSize = raw.getInt(12)
        require(raw.getInt(16) == 0x4e4f534a)
        val doc = JSONObject(String(bytes, 20, jsonSize, Charsets.UTF_8))
        val binary = 20 + jsonSize + 8
        val length = raw.getInt(binary - 8)
        require(raw.getInt(binary - 4) == 0x004e4942 && length == bytes.size - binary)
        val data = ByteBuffer.allocateDirect(length).order(ByteOrder.nativeOrder())
        data.put(bytes, binary, length)
        data.flip()
        val buffer = upload(data)
        val views = doc.getJSONArray("bufferViews")
        val accessors = doc.getJSONArray("accessors")
        val materials = doc.getJSONArray("materials")
        val primitives = doc.getJSONArray("meshes").getJSONObject(0).getJSONArray("primitives")

        fun view(acc: JSONObject) = views.getJSONObject(acc.getInt("bufferView"))
        fun offset(acc: JSONObject) = view(acc).optInt("byteOffset", 0) + acc.optInt("byteOffset", 0)
        val all = Array(primitives.length()) { i ->
            val primitive = primitives.getJSONObject(i)
            require(primitive.optInt("mode", GL.GL_TRIANGLES) == GL.GL_TRIANGLES)
            val attrs = primitive.getJSONObject("attributes")
            val array = vao()
            GL.glBindBuffer(GL.GL_ELEMENT_ARRAY_BUFFER, buffer)
            fun bind(key: String, slot: Int) {
                val a = accessors.getJSONObject(attrs.getInt(key))
                val type = a.getString("type")
                require(type == "VEC3" || type == "VEC4")
                require(a.getInt("componentType") == GL.GL_FLOAT)
                GL.glEnableVertexAttribArray(slot)
                GL.glVertexAttribPointer(slot, if (type == "VEC4") 4 else 3, GL.GL_FLOAT, false,
                    view(a).optInt("byteStride", 0), offset(a))
            }
            bind("POSITION", 0)
            if (attrs.has("NORMAL")) bind("NORMAL", 1)
            if (attrs.has("COLOR_0")) bind("COLOR_0", 2)
            val index = accessors.getJSONObject(primitive.getInt("indices"))
            val type = index.getInt("componentType")
            require(type == GL.GL_UNSIGNED_SHORT || type == GL.GL_UNSIGNED_INT)
            val material = materials.getJSONObject(primitive.getInt("material"))
            val pbr = material.getJSONObject("pbrMetallicRoughness")
            val color = pbr.optJSONArray("baseColorFactor")
            val emission = material.optJSONArray("emissiveFactor")
            val tint = FloatArray(4) { color?.getDouble(it)?.toFloat() ?: 1f }
            val lighting = FloatArray(4) {
                if (it == 3) pbr.optDouble("roughnessFactor", 1.0).toFloat()
                else emission?.getDouble(it)?.toFloat() ?: 0f
            }
            Piece(array, index.getInt("count"), type, offset(index), tint, lighting,
                pbr.optDouble("metallicFactor", 1.0).toFloat())
        }
        GL.glBindVertexArray(0)
        GL.glBindBuffer(GL.GL_ARRAY_BUFFER, 0)
        return all
    }

    override fun close() {
        if (closed) return
        closed = true
        GL.glBindVertexArray(0)
        GL.glUseProgram(0)
        GL.glDeleteVertexArrays(arrays.size, arrays.toIntArray(), 0)
        GL.glDeleteBuffers(buffers.size, buffers.toIntArray(), 0)
        GL.glDeleteProgram(program)
        // MirrorAvatar's resources belong exclusively to this EGL context.
        // As with the export renderer, the owner destroys it immediately after close.
    }

    private companion object {
        const val ACTOR_DISTANCE = MirrorKinematics.PLANE
        const val ARC_STEPS = 24
        const val FAN_SIZE = 4 * (ARC_STEPS + 1) + 2
        const val SKY = 0
        const val UNLIT = 1
        const val GLAZE = 2
        const val CONTACT = 3
    }
}

private fun mirrorSceneProgram(): Int {
    val program = GL.glCreateProgram()
    check(program != 0)
    val status = IntArray(1)
    fun attach(kind: Int, source: String) {
        val shader = GL.glCreateShader(kind)
        check(shader != 0)
        try {
            GL.glShaderSource(shader, source)
            GL.glCompileShader(shader)
            GL.glGetShaderiv(shader, GL.GL_COMPILE_STATUS, status, 0)
            check(status[0] == GL.GL_TRUE) { GL.glGetShaderInfoLog(shader) }
            GL.glAttachShader(program, shader)
        } finally {
            GL.glDeleteShader(shader)
        }
    }
    try {
        attach(GL.GL_VERTEX_SHADER, MIRROR_SCENE_VERTEX)
        attach(GL.GL_FRAGMENT_SHADER, MIRROR_SCENE_FRAGMENT)
        GL.glLinkProgram(program)
        GL.glGetProgramiv(program, GL.GL_LINK_STATUS, status, 0)
        check(status[0] == GL.GL_TRUE) { GL.glGetProgramInfoLog(program) }
        return program
    } catch (error: Throwable) {
        GL.glDeleteProgram(program)
        throw error
    }
}

private const val MIRROR_SCENE_VERTEX = """#version 300 es
precision highp float;
precision highp int;
layout(location=0) in vec3 aPosition;
layout(location=1) in vec3 aNormal;
layout(location=2) in vec4 aColor;
uniform mat4 uProjection;
uniform vec3 uEye;
uniform int uMode;
out vec3 vPoint;
out vec3 vNormal;
out vec4 vColor;
void main() {
    vNormal = aNormal;
    vColor = aColor;
    if (uMode == 0) {
        // One oversized full-screen triangle. Interpolating a ray instead of
        // screen UV keeps the gradient fixed in space when the head tilts.
        vec2 p = gl_VertexID == 0 ? vec2(-1.,-1.) :
                 (gl_VertexID == 1 ? vec2(3.,-1.) : vec2(-1.,3.));
        gl_Position = vec4(p, 0., 1.);
        vec4 ray = uProjection * gl_Position;
        vPoint = ray.xyz - ray.w * uEye;
    } else {
        vPoint = aPosition;
        gl_Position = uProjection * vec4(aPosition, 1.);
    }
}
"""

private const val MIRROR_SCENE_FRAGMENT = """#version 300 es
precision highp float;
precision highp int;
in vec3 vPoint;
in vec3 vNormal;
in vec4 vColor;
uniform vec3 uEye;
uniform vec4 uBase;
uniform vec4 uLight;
uniform float uMetal;
uniform int uMode;
out vec4 fragColor;

vec3 glaze() {
    vec3 n = normalize(vNormal);
    vec3 v = normalize(uEye - vPoint);
    if (dot(n, v) < 0.) n = -n;
    vec3 key = normalize(vec3(-.62,.88,.79));
    vec3 fill = normalize(vec3(.92,.33,.54));
    float k = max(0., dot(key,n));
    float f = max(0., dot(fill,n));
    vec3 diffuse = vec3(.20,.21,.24) + k * vec3(.76,.72,.65) + f * vec3(.18,.21,.24);
    vec3 coat = mix(vec3(.045), uBase.rgb, uMetal);
    float power = mix(155., 14., uLight.a);
    float shine = pow(max(0., dot(n, normalize(key + v))), power);
    float strip = pow(max(0., dot(n, normalize(fill + v))), power * .63);
    float grazing = 1. - clamp(dot(n,v), 0., 1.);
    float edge = grazing * grazing * grazing * grazing * grazing;
    vec3 fresnel = mix(coat, vec3(1.), edge);
    vec3 reflection = vec3(.095,.114,.15) * (.7 + .45 * reflect(-v,n).y);
    reflection += vec3(1.,.94,.83)*shine*2.7 + vec3(.74,.86,.96)*strip*1.17;
    return uLight.rgb + diffuse * uBase.rgb * (1. - .43 * uMetal) + reflection * fresnel;
}

void main() {
    vec3 rgb;
    float alpha = 1.;
    if (uMode == 0) {
        vec3 ray = normalize(vPoint);
        float rise = smoothstep(-.72, .73, ray.y);
        float pool = max(0., -ray.z);
        rgb = mix(vec3(.00065,.0013,.0031), vec3(.0024,.0056,.0135), rise);
        rgb += vec3(.0007,.0014,.0021) * pool * pool * pool;
    } else if (uMode == 2) {
        rgb = glaze();
    } else {
        // Both the baked hall and the crystal carry linear glTF vertex colour.
        rgb = uBase.rgb * vColor.rgb;
        alpha = uBase.a * vColor.a;
        if (uMode == 3) {
            // Fade the authored flattened ellipsoid towards its perimeter. Only
            // the top half contributes, so a two-sided mesh won't darken twice.
            vec2 q = vPoint.xz / vec2(.36,.23);
            alpha *= step(0., vNormal.y) * (1. - smoothstep(.08, 1., dot(q,q)));
        }
    }
    // GLES encodes an sRGB attachment on write. A linear RGBA8 swapchain
    // passes these values to the OpenXR compositor unchanged.
    fragColor = vec4(clamp(rgb, 0., 1.), alpha);
}
"""
