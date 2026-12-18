package dev.naiquan

import android.content.res.AssetManager
import android.graphics.BitmapFactory
import android.opengl.GLES30 as GL
import android.opengl.GLUtils
import android.opengl.Matrix
import android.util.Log
import com.pico.spatial.core.math.Vector3
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Small reader for the specific binary layout written by tools/frog_make.py.
 * Form 01 has a neutral spine, eight child bones, one skinned torso, rigid
 * hands/face nodes and separate skin and eye textures. The original triangles, UVs,
 * normals, material factors, joint weights and inverse bind matrices are used
 * directly. No intermediate model, screenshots or frame files are needed.
 */
internal class MirrorAvatar(assets: AssetManager) {
    private val program = portraitProgram()
    private fun uniform(name: String) =
        GL.glGetUniformLocation(program, name).also { check(it >= 0) { "Missing uniform $name" } }

    private val rootLocation = uniform("uRoot")
    private val projectionLocation = uniform("uProjection")
    private val coatLocation = uniform("uCoat")
    private val portraitProjection = FloatArray(16).also {
        it[10] = -.42f
        it[15] = 1f
    }
    private val poseLocation = uniform("uPose")
    private val bonesLocation = uniform("uBones[0]")
    private val localLocation = uniform("uLocal")
    private val tintLocation = uniform("uTint")
    private val lightLocation = uniform("uLight")
    private val xrLocation = uniform("uXr")
    private val glassLocation = uniform("uGlass")
    private var xrGlass = 0f
    private val root = FloatArray(16)
    private val inverse = FloatArray(9 * 16)
    private val bones = FloatArray(inverse.size)
    private val face = MirrorFacePose()
    private val faceCenter: Vector3
    private val nodes = HashMap<String, Node>()
    private val meshes = ArrayList<Primitive>()
    private val id = IntArray(1)
    private val paw: PawMesh?
    private val leftPaw = PawPose()
    private val rightPaw = PawPose()
    private var extentX = 0f
    private var top = 0f

    private class Node(val home: Vector3, val rest: FloatArray) {
        val local = rest.copyOf()
        var visible = true
        var joint = -1
    }

    private class Material(val color: FloatArray, val texture: Int)
    private class PawMesh(val array: Int, val offset: Int, val count: Int, val material: FloatArray)
    private class PawPose {
        val matrices = FloatArray(16 * 16)
        var visible = false
    }
    private class Primitive(
        val node: Node, val array: Int, val indexOffset: Int, val count: Int,
        val skin: Boolean, val material: Material
    )

    init {
        GL.glUseProgram(program)
        GL.glUniform1i(coatLocation, 0)
        upload(assets.open("frog/1.glb").use { it.readBytes() })
        val eyes = (nodes.getValue("EyeL").home + nodes.getValue("EyeR").home) / 2f
        faceCenter = (eyes + nodes.getValue("Smile").home) / 2f
        paw = try {
            uploadPaw(assets.open("arena/pawrig.glb").use { it.readBytes() })
        } catch (e: Exception) {
            // Keep the original model's open and closed hands if this optional asset is missing.
            Log.w("NaiMirror", "Using the avatar's rigid hands", e)
            null
        }
    }

    private fun upload(bytes: ByteArray) {
        val raw = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(raw.getInt(0) == 0x46546c67 && raw.getInt(4) == 2)
        val length = raw.getInt(12)
        val json = JSONObject(String(bytes, 20, length, Charsets.UTF_8))
        val data = 20 + length + 8
        val size = raw.getInt(data - 8)
        require(raw.getInt(data - 4) == 0x004e4942 && size == bytes.size - data)
        val views = json.getJSONArray("bufferViews")
        val accessors = json.getJSONArray("accessors")
        val source = json.getJSONArray("nodes")
        fun view(acc: JSONObject) = views.getJSONObject(acc.getInt("bufferView"))
        fun offset(acc: JSONObject) = view(acc).optInt("byteOffset", 0) + acc.optInt("byteOffset", 0)

        // All input and index streams share the same immutable GLB binary chunk.
        val buffer = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder())
        buffer.put(bytes, data, size)
        buffer.flip()
        GL.glGenBuffers(1, id, 0)
        val vbo = id[0]
        GL.glBindBuffer(GL.GL_ARRAY_BUFFER, vbo)
        GL.glBufferData(GL.GL_ARRAY_BUFFER, size, buffer, GL.GL_STATIC_DRAW)
        val images = json.getJSONArray("images")
        val textures = json.getJSONArray("textures")
        val handles = IntArray(images.length())
        GL.glGenTextures(handles.size, handles, 0)
        GL.glActiveTexture(GL.GL_TEXTURE0)
        for (index in handles.indices) {
            val image = images.getJSONObject(index)
            val imageView = views.getJSONObject(image.getInt("bufferView"))
            val bitmap = checkNotNull(BitmapFactory.decodeByteArray(bytes,
                data + imageView.optInt("byteOffset", 0), imageView.getInt("byteLength")))
            try {
                GL.glBindTexture(GL.GL_TEXTURE_2D, handles[index])
                GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_MIN_FILTER, GL.GL_LINEAR)
                GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_MAG_FILTER, GL.GL_LINEAR)
                GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_WRAP_S, GL.GL_CLAMP_TO_EDGE)
                GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_WRAP_T, GL.GL_CLAMP_TO_EDGE)
                GLUtils.texImage2D(GL.GL_TEXTURE_2D, 0, bitmap, 0)
            } finally {
                bitmap.recycle()
            }
        }

        val materials = json.getJSONArray("materials")
        val palette = Array(materials.length()) { i ->
            val material = materials.getJSONObject(i)
            val pbr = material.getJSONObject("pbrMetallicRoughness")
            val color = pbr.getJSONArray("baseColorFactor")
            val emission = material.getJSONArray("emissiveFactor")
            // glTF uses material -> texture -> image. Coffey iris has its own JPEG, distinct
            // from the PNG used by the torso and hands.
            val texture = pbr.optJSONObject("baseColorTexture")?.let {
                handles[textures.getJSONObject(it.getInt("index")).getInt("source")]
            } ?: 0
            val tint = floatArrayOf(color.f(0), color.f(1), color.f(2), if (texture != 0) 1f else 0f,
                emission.f(0), emission.f(1), emission.f(2), pbr.getDouble("roughnessFactor").toFloat())
            Material(tint, texture)
        }
        for (i in 0 until source.length()) {
            val item = source.getJSONObject(i)
            if (!item.has("translation")) continue // Identity container.
            val name = item.getString("name")
            // The seated alternate legs in form 01 are never part of the standing mirror.
            if (name == "LotusL" || name == "LotusR") continue
            val p = item.getJSONArray("translation")
            val q = item.getJSONArray("rotation")
            val rest = FloatArray(16)
            quaternion(rest, q.f(0), q.f(1), q.f(2), q.f(3))
            val node = Node(Vector3(p.f(0), p.f(1), p.f(2)), rest)
            nodes[name] = node
            if (!item.has("mesh")) continue
            val mesh = json.getJSONArray("meshes").getJSONObject(item.getInt("mesh"))
            val primitives = mesh.getJSONArray("primitives")
            val skin = item.has("skin")
            for (j in 0 until primitives.length()) {
                val prim = primitives.getJSONObject(j)
                val attrs = prim.getJSONObject("attributes")
                GL.glGenVertexArrays(1, id, 0)
                val array = id[0]
                GL.glBindVertexArray(array)
                GL.glBindBuffer(GL.GL_ELEMENT_ARRAY_BUFFER, vbo)
                fun bind(slot: Int, key: String, width: Int, type: Int = GL.GL_FLOAT) {
                    val a = accessors.getJSONObject(attrs.getInt(key))
                    require(a.getInt("componentType") == type)
                    GL.glEnableVertexAttribArray(slot)
                    GL.glVertexAttribPointer(slot, width, type, false, view(a).optInt("byteStride", 0), offset(a))
                }
                bind(0, "POSITION", 3)
                bind(1, "NORMAL", 3)
                if (attrs.has("TEXCOORD_0")) bind(2, "TEXCOORD_0", 2)
                if (skin) {
                    bind(3, "JOINTS_0", 4, GL.GL_UNSIGNED_SHORT)
                    bind(4, "WEIGHTS_0", 4)
                }
                val index = accessors.getJSONObject(prim.getInt("indices"))
                require(index.getInt("componentType") == GL.GL_UNSIGNED_SHORT)
                meshes += Primitive(node, array, offset(index), index.getInt("count"),
                    skin, palette[prim.getInt("material")])
            }
        }
        GL.glBindVertexArray(0)
        val skin = json.getJSONArray("skins").getJSONObject(0)
        val joints = skin.getJSONArray("joints")
        val bind = accessors.getJSONObject(skin.getInt("inverseBindMatrices"))
        require(joints.length() == 9 && bind.getInt("count") == 9)
        val start = data + offset(bind)
        for (i in inverse.indices) inverse[i] = raw.getFloat(start + 4 * i)
        for (i in 0 until joints.length()) {
            val name = source.getJSONObject(joints.getInt(i)).getString("name")
            nodes.getValue(name).joint = 16 * i
            Matrix.setIdentityM(bones, 16 * i)
        }
    }

    /** Flatten the pad and fifteen segments once, sharing one static VAO between hands.
     * Each vertex carries its linear GLB colour and the index of its rigid transform.
     * Only the matrices change from frame to frame. */
    private fun uploadPaw(bytes: ByteArray): PawMesh {
        val raw = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val length = raw.getInt(12)
        val json = JSONObject(String(bytes, 20, length, Charsets.UTF_8))
        val data = 28 + length
        val source = json.getJSONArray("nodes")
        val models = json.getJSONArray("meshes")
        val views = json.getJSONArray("bufferViews")
        val accessors = json.getJSONArray("accessors")
        fun stream(index: Int, type: String): Int {
            val attr = accessors.getJSONObject(index)
            val view = views.getJSONObject(attr.getInt("bufferView"))
            require(attr.getString("type") == type && !view.has("byteStride"))
            require(attr.getInt("componentType") == if (type == "SCALAR") GL.GL_UNSIGNED_SHORT else GL.GL_FLOAT)
            return data + view.optInt("byteOffset", 0) + attr.optInt("byteOffset", 0)
        }
        class PawPart(val position: Int, val normal: Int, val color: Int, val index: Int,
                      val vertices: Int, val indices: Int)
        val parts = Array(16) { slot ->
            val node = source.getJSONObject(slot + 1)
            require(node.getString("name") == if (slot == 0) "Pad" else "Finger${slot - 1}")
            val mesh = models.getJSONObject(node.getInt("mesh"))
            val prim = mesh.getJSONArray("primitives").getJSONObject(0)
            val attrs = prim.getJSONObject("attributes")
            val pos = attrs.getInt("POSITION")
            val index = prim.getInt("indices")
            PawPart(stream(pos, "VEC3"), stream(attrs.getInt("NORMAL"), "VEC3"),
                stream(attrs.getInt("COLOR_0"), "VEC4"), stream(index, "SCALAR"),
                accessors.getJSONObject(pos).getInt("count"), accessors.getJSONObject(index).getInt("count"))
        }
        val stride = 40 // position, normal, RGB, matrix slot
        val indexOffset = stride * parts.sumOf { it.vertices }
        val count = parts.sumOf { it.indices }
        val buffer = ByteBuffer.allocateDirect(indexOffset + count * 2).order(ByteOrder.nativeOrder())
        var index = indexOffset
        var base = 0
        for ((slot, part) in parts.withIndex()) {
            for (i in 0 until part.vertices) {
                for (k in 0..2) buffer.putFloat(raw.getFloat(part.position + 12 * i + 4 * k))
                for (k in 0..2) buffer.putFloat(raw.getFloat(part.normal + 12 * i + 4 * k))
                for (k in 0..2) buffer.putFloat(raw.getFloat(part.color + 16 * i + 4 * k))
                buffer.putFloat(slot.toFloat())
            }
            for (i in 0 until part.indices) {
                val vertex = raw.getShort(part.index + 2 * i).toInt() and 0xffff
                require(vertex < part.vertices && base + vertex <= 0xffff)
                buffer.putShort(index, (base + vertex).toShort())
                index += 2
            }
            base += part.vertices
        }
        buffer.rewind()
        val pbr = json.getJSONArray("materials").getJSONObject(0).getJSONObject("pbrMetallicRoughness")
        val tint = floatArrayOf(1f, 1f, 1f, 0f, 0f, 0f, 0f, pbr.getDouble("roughnessFactor").toFloat())
        GL.glGenVertexArrays(1, id, 0)
        val array = id[0]
        GL.glBindVertexArray(array)
        GL.glGenBuffers(1, id, 0)
        GL.glBindBuffer(GL.GL_ARRAY_BUFFER, id[0])
        GL.glBindBuffer(GL.GL_ELEMENT_ARRAY_BUFFER, id[0])
        GL.glBufferData(GL.GL_ARRAY_BUFFER, buffer.capacity(), buffer, GL.GL_STATIC_DRAW)
        fun bind(slot: Int, width: Int, offset: Int) {
            GL.glEnableVertexAttribArray(slot)
            GL.glVertexAttribPointer(slot, width, GL.GL_FLOAT, false, stride, offset)
        }
        bind(0, 3, 0)
        bind(1, 3, 12)
        bind(5, 4, 24)
        GL.glBindVertexArray(0)
        return PawMesh(array, indexOffset, count, tint)
    }

    /**
     * The XR renderer owns its own avatar and EGL context. Both uniforms default to
     * zero in the separate export context, preserving the portrait transfer curve.
     * [glassZ] is the maximum local forward reach before the outer model placement.
     */
    fun configureXr(glassZ: Float) {
        xrGlass = glassZ
        GL.glUseProgram(program)
        GL.glUniform1i(xrLocation, if (glassZ > 0f) 1 else 0)
        GL.glUniform1f(glassLocation, glassZ)
    }

    /** Draw the ordinary RGBA8 portrait into the caller's viewfinder FBO.
     * The same avatar is used for both eyes immediately afterwards. */
    fun drawPortrait(frame: MirrorFrame, framing: Int) {
        val restore = xrGlass
        if (restore == 0f) return draw(frame, framing)
        try {
            configureXr(0f)
            draw(frame, framing)
        } finally {
            configureXr(restore)
        }
    }

    /** XR supplies a column-major model-to-clip transform per eye. The
     * square, vertically flipped portrait camera is only for image readback. */
    fun draw(frame: MirrorFrame, framing: Int, projection: FloatArray? = null) {
        GL.glUseProgram(program)
        GL.glActiveTexture(GL.GL_TEXTURE0)
        GL.glUniform1i(coatLocation, 0)
        face.update(frame.expression, frame.roll, frame.time)
        extentX = 0f
        top = 0f
        body(frame)
        feature("EyeL", face.left)
        feature("EyeR", face.right)
        nodes.getValue("Smile").visible = !face.open
        nodes.getValue("Laugh").visible = face.open
        feature(if (face.open) "Laugh" else "Smile", face.mouth)
        val clip = projection ?: view(framing, frame)
        require(clip.size >= 16)
        GL.glUniformMatrix4fv(projectionLocation, 1, false, clip, 0)
        GL.glUniformMatrix4fv(rootLocation, 1, false, root, 0)
        GL.glUniformMatrix4fv(bonesLocation, 9, false, bones, 0)
        var activeTexture = 0
        for (part in meshes) {
            if (!part.node.visible) continue
            val material = part.material
            if (material.texture != 0 && activeTexture != material.texture) {
                GL.glBindTexture(GL.GL_TEXTURE_2D, material.texture)
                activeTexture = material.texture
            }
            GL.glUniform1i(poseLocation, if (part.skin) 1 else 0)
            GL.glUniformMatrix4fv(localLocation, 1, false, part.node.local, 0)
            GL.glUniform4fv(tintLocation, 1, material.color, 0)
            GL.glUniform4fv(lightLocation, 1, material.color, 4)
            GL.glBindVertexArray(part.array)
            GL.glDrawElements(GL.GL_TRIANGLES, part.count, GL.GL_UNSIGNED_SHORT, part.indexOffset)
        }
        val mesh = paw ?: return
        if (!leftPaw.visible && !rightPaw.visible) return
        GL.glUniform1i(poseLocation, 2)
        GL.glUniform4fv(tintLocation, 1, mesh.material, 0)
        GL.glUniform4fv(lightLocation, 1, mesh.material, 4)
        GL.glBindVertexArray(mesh.array)
        drawPaw(mesh, leftPaw)
        drawPaw(mesh, rightPaw)
    }

    private fun drawPaw(mesh: PawMesh, pose: PawPose) {
        if (!pose.visible) return
        GL.glUniformMatrix4fv(bonesLocation, 16, false, pose.matrices, 0)
        GL.glDrawElements(GL.GL_TRIANGLES, mesh.count, GL.GL_UNSIGNED_SHORT, mesh.offset)
    }

    private fun body(frame: MirrorFrame) {
        val breath = sin(frame.time * 2.57f + .32f)
        val yaw = frame.yaw.coerceIn(-.86f, .86f)
        val pitch = frame.pitch.coerceIn(-.55f, .76f)
        val roll = frame.roll.coerceIn(-.60f, .60f)
        val height = MirrorKinematics.bodyHeight(frame.squat, pitch, roll, breath)
        val width = 1f / sqrt(height)
        val stance = frame.legs.grounded(frame.squat, pitch, roll, height)
        // Match FrogRig's squash and floor-aware rotation pivot.
        Matrix.setIdentityM(root, 0)
        Matrix.translateM(root, 0, frame.lean, .782f * height + frame.squat, frame.depth)
        Matrix.rotateM(root, 0, yaw * DEG, 0f, 1f, 0f)
        Matrix.rotateM(root, 0, pitch * DEG, 1f, 0f, 0f)
        Matrix.rotateM(root, 0, roll * DEG, 0f, 0f, 1f)
        Matrix.scaleM(root, 0, width, height, width)
        Matrix.translateM(root, 0, 0f, -.782f, 0f)
        // Targets are already expressed relative to the wearer's moving head. Undo the
        // avatar's own rotation and squash once so turning does not swing the wrists.
        val left = mirrorLocalHand(frame.left, yaw, pitch, roll, width, height)
        val right = mirrorLocalHand(frame.right, yaw, pitch, roll, width, height)
        arm("L", -1f, left, frame.leftClosed, stance.left, frame.leftDigits, leftPaw,
            yaw, pitch, roll, width, height)
        arm("R", 1f, right, frame.rightClosed, stance.right, frame.rightDigits, rightPaw,
            yaw, pitch, roll, width, height)
    }

    private fun arm(suffix: String, side: Float, input: Vector3?, closed: Boolean, leg: MirrorLeg,
                    digits: MirrorDigits?, pose: PawPose, yaw: Float, pitch: Float, roll: Float,
                    width: Float, height: Float) {
        val hand = face.target(input, side)
        val tracked = if (paw != null) digits else null
        val wrist = tracked?.wrist(hand, yaw, pitch, roll, width, height) ?: hand
        val elbow = face.elbow(wrist, side)
        val upper = nodes.getValue("Bicep$suffix")
        val u = elbow - upper.home
        val v = wrist - elbow
        val a = u.length().coerceAtLeast(.03f)
        val b = v.length().coerceAtLeast(.03f)
        limb(upper, upper.home, u, side, a / .31f)
        limb(nodes.getValue("Soft$suffix"), elbow, u / a + v / b, side, 1f)
        limb(nodes.getValue("Wrist$suffix"), elbow, v, side, b / .31f)

        val hip = nodes.getValue("Hip$suffix")
        Matrix.setIdentityM(hip.local, 0)
        hip.local.position(hip.home + leg.hipOffset)
        Matrix.rotateM(hip.local, 0, leg.pitch * DEG, 1f, 0f, 0f)
        Matrix.rotateM(hip.local, 0, leg.roll * DEG, 0f, 0f, 1f)
        Matrix.scaleM(hip.local, 0, 1f, leg.length, 1f)
        commit(hip)

        val fist = closed
        val folded = nodes.getValue("Fist$suffix")
        val open = nodes.getValue("Palm$suffix")
        val x = root[0] * hand.x + root[4] * hand.y + root[8] * hand.z + root[12]
        val y = root[1] * hand.x + root[5] * hand.y + root[9] * hand.z + root[13]
        pose.visible = tracked != null
        folded.visible = !pose.visible && fist
        open.visible = !pose.visible && !fist
        if (tracked != null) {
            val z = root[2] * hand.x + root[6] * hand.y + root[10] * hand.z + root[14]
            posePaw(pose.matrices, tracked.transforms, x, y, z)
            return
        }
        val local = (if (fist) folded else open).local
        Matrix.setIdentityM(local, 0)
        local.position(hand)
        Matrix.rotateM(local, 0, face.turn(side) * DEG, 0f, 0f, 1f)
        extentX = max(extentX, abs(x) + .16f)
        top = max(top, y + if (fist) .11f else .20f)
    }

    /** Segment offsets and rotations are already in mirror space. Transform only the
     * palm anchor through the body, never the same tracked fingers a second time. */
    private fun posePaw(m: FloatArray, t: FloatArray, x: Float, y: Float, z: Float) {
        for (slot in 0 until 16) {
            val i = slot * 10
            val j = slot * 16
            quaternion(m, t[i + 3], t[i + 4], t[i + 5], t[i + 6], j)
            Matrix.scaleM(m, j, t[i + 7], t[i + 8], t[i + 9])
            m[j + 12] = x + t[i]
            m[j + 13] = y + t[i + 1]
            m[j + 14] = z + t[i + 2]
            // Include the tips when fitting a full-body portrait, even for a wide wave.
            val w = abs(m[j]) + abs(m[j + 4]) + abs(m[j + 8])
            val h = abs(m[j + 1]) + abs(m[j + 5]) + abs(m[j + 9])
            extentX = max(extentX, abs(m[j + 12]) + w + .015f)
            top = max(top, m[j + 13] + h + .015f)
        }
    }

    // Same shortest-arc rotation as FrogArm. Bones extend along local ±X.
    private fun limb(node: Node, p: Vector3, vector: Vector3, side: Float, scale: Float) {
        val d = vector / vector.length().coerceAtLeast(.00001f)
        val m = sqrt(max(0f, 2f * (1f + side * d.x)))
        val matrix = node.local
        if (m < .001f) quaternion(matrix, 0f, 1f, 0f, 0f)
        else quaternion(matrix, 0f, -side * d.z / m, side * d.y / m, .5f * m)
        matrix.position(p)
        Matrix.scaleM(matrix, 0, scale, 1f, 1f)
        commit(node)
    }

    private fun commit(node: Node) {
        Matrix.multiplyMM(bones, node.joint, node.local, 0, inverse, node.joint)
    }

    private fun feature(name: String, feature: MirrorFacePose.Feature) {
        val node = nodes.getValue(name)
        val m = node.local
        node.rest.copyInto(m)
        m[12] = node.home.x + feature.x
        m[13] = node.home.y + feature.y
        m[14] = node.home.z + feature.z
        Matrix.rotateM(m, 0, feature.rz * DEG, 0f, 0f, 1f)
        if (feature.ry != 0f) Matrix.rotateM(m, 0, feature.ry * DEG, 0f, 1f, 0f)
        if (feature.rx != 0f) Matrix.rotateM(m, 0, feature.rx * DEG, 1f, 0f, 0f)
        Matrix.scaleM(m, 0, feature.sx, feature.sy, feature.sz)
    }

    private fun view(framing: Int, frame: MirrorFrame): FloatArray {
        // Follow the face in close-ups. Leave headroom for raised fingers in
        // full-body shots and space at the bottom for the caption layer.
        val faceX = root[0] * faceCenter.x + root[4] * faceCenter.y + root[8] * faceCenter.z + root[12]
        val faceY = root[1] * faceCenter.x + root[5] * faceCenter.y + root[9] * faceCenter.z + root[13]
        val zoom = frame.portraitZoom
        return when (framing) {
            0 -> flatView(faceX, faceY - .08f, 2f * zoom / .79f)
            1 -> flatView(faceX * .64f, faceY - .31f, 2f * zoom / 1.44f)
            else -> {
                val y = .766f + .72f * frame.squat
                val radius = max(1.06f / zoom, max(extentX, top - y))
                flatView(0f, y, 1f / radius)
            }
        }
    }

    private fun flatView(x: Float, y: Float, scale: Float): FloatArray {
        portraitProjection[0] = scale
        portraitProjection[5] = -scale
        portraitProjection[12] = -x * scale
        portraitProjection[13] = y * scale
        return portraitProjection
    }

    private fun FloatArray.position(p: Vector3) {
        this[12] = p.x
        this[13] = p.y
        this[14] = p.z
    }

    private fun quaternion(m: FloatArray, x: Float, y: Float, z: Float, w: Float, i: Int = 0) {
        Matrix.setIdentityM(m, i)
        m[i] = 1f - 2f * (y * y + z * z)
        m[i + 1] = 2f * (x * y + z * w)
        m[i + 2] = 2f * (x * z - y * w)
        m[i + 4] = 2f * (x * y - z * w)
        m[i + 5] = 1f - 2f * (x * x + z * z)
        m[i + 6] = 2f * (y * z + x * w)
        m[i + 8] = 2f * (x * z + y * w)
        m[i + 9] = 2f * (y * z - x * w)
        m[i + 10] = 1f - 2f * (x * x + y * y)
    }

    private fun JSONArray.f(index: Int) = getDouble(index).toFloat()
    private companion object { const val DEG = 57.29578f }
}

private fun portraitProgram(): Int {
    val status = IntArray(1)
    val program = GL.glCreateProgram()
    fun attach(kind: Int, source: String) {
        val shader = GL.glCreateShader(kind)
        GL.glShaderSource(shader, source)
        GL.glCompileShader(shader)
        GL.glGetShaderiv(shader, GL.GL_COMPILE_STATUS, status, 0)
        check(status[0] != 0) { GL.glGetShaderInfoLog(shader) }
        GL.glAttachShader(program, shader)
        GL.glDeleteShader(shader)
    }
    attach(GL.GL_VERTEX_SHADER, PORTRAIT_VERTEX)
    attach(GL.GL_FRAGMENT_SHADER, PORTRAIT_FRAGMENT)
    GL.glLinkProgram(program)
    GL.glGetProgramiv(program, GL.GL_LINK_STATUS, status, 0)
    check(status[0] != 0) { GL.glGetProgramInfoLog(program) }
    return program
}

private const val PORTRAIT_VERTEX = """#version 300 es
precision highp float;
layout (location=0) in vec3 aPosition;
layout (location=1) in vec3 aNormal;
layout (location=2) in vec2 aUV;
layout (location=3) in vec4 aJoints;
layout (location=4) in vec4 aWeights;
layout (location=5) in vec4 aPaw;
uniform mat4 uRoot, uLocal, uBones[16], uProjection;
uniform int uPose;
uniform float uGlass;
out vec3 vNormal;
out vec2 vUV;
out vec3 vColor;

void main() {
    mat4 model;
    if (uPose == 2) {
        model = uBones[int(aPaw.w)];
        vColor = aPaw.rgb;
    } else {
        mat4 local = uLocal;
        if (uPose == 1) {
            ivec4 j = ivec4(aJoints);
            local = uBones[j.x] * aWeights.x + uBones[j.y] * aWeights.y
                  + uBones[j.z] * aWeights.z + uBones[j.w] * aWeights.w;
        }
        model = uRoot * local;
        vColor = vec3(1.);
    }
    vec3 world = (model * vec4(aPosition, 1.0)).xyz;
    // Compress only the last 9 cm of forward reach. This is continuous in both
    // depth and slope, preserves the fingers' outline, and uses the same plane for
    // both eyes, including the separate tracked finger meshes.
    if (uGlass > 0.) {
        float reach = max(0., world.z - (uGlass - .09));
        world.z -= reach * reach / (.09 + reach);
    }
    gl_Position = uProjection * vec4(world, 1.);
    mat3 m = mat3(model);
    // Normal cofactors handle scaled bones and eyelids without matrix inversion.
    mat3 normalTransform = mat3(cross(m[1], m[2]), cross(m[2], m[0]), cross(m[0], m[1]));
    vNormal = normalTransform * aNormal;
    vUV = aUV;
}
"""

private const val PORTRAIT_FRAGMENT = """#version 300 es
precision highp float;
in vec3 vNormal;
in vec2 vUV;
in vec3 vColor;
uniform sampler2D uCoat;
uniform vec4 uTint, uLight;
uniform bool uXr;
out vec4 fragColor;

void main() {
    vec3 coat = vColor;
    if (uTint.w > .5) {
        vec3 texel = texture(uCoat, vUV).rgb;
        // XR reads sRGB artwork from an ordinary bitmap texture. The offline
        // portrait retains its original paired 2.2 decode and encode curves.
        coat = uXr ? mix(texel / 12.92, pow((texel + .055) / 1.055, vec3(2.4)),
                         step(.04045, texel)) : pow(texel, vec3(2.2));
    }
    vec3 n = vNormal * inversesqrt(max(dot(vNormal, vNormal), 1e-10));
    vec3 key = normalize(vec3(-.66, .93, .73));
    vec3 fill = normalize(vec3(.91, .40, .51));
    float sun = max(0., dot(n, key));
    float bounce = max(0., dot(n, fill));
    float edge = pow(max(0., dot(n, normalize(vec3(.68, .77, -.64)))), 3.);
    vec3 light = vec3(.17,.18,.21) + sun*vec3(.69,.65,.60) + bounce*vec3(.20,.23,.26);
    vec3 halfDir = normalize(key + vec3(0., 0., 1.));
    float spec = pow(max(0., dot(n, halfDir)), mix(65., 13., uLight.w));
    vec3 radiance = coat * (uTint.rgb * light + uLight.rgb);
    radiance += edge * vec3(.27,.22,.14) + spec * .059;
    vec3 color = clamp(radiance, 0., 1.);
    if (!uXr) color = pow(color, vec3(1./2.2));
    fragColor = vec4(color, 1.);
}
"""
