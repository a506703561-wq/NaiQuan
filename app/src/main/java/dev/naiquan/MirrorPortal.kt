package dev.naiquan

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.PortalComponent
import com.pico.spatial.core.ecs.PortalWorldComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PortalMaterial
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3 as V

/**
 * Portal surface and world are siblings. The pose rig, paw models and shadow
 * share the identity transform of contents, never the scale of the opening.
 * Only form 01 is instantiated here. Fight models never enter this subtree.
 */
internal class MirrorPortal(private val world: Entity) {
    private val group = Entity().apply { enabled = false }
    val contents = Entity()
    val avatar = FrogRig()
    private val opening = Entity()
    private lateinit var frame: Entity
    private lateinit var glass: Entity
    private lateinit var hall: Entity
    private var ready = false
    private var at: V? = null
    private var rotation: Quat? = null
    private var scale = 0f
    private var aperture = 0f

    suspend fun prepare() {
        if (ready) return
        contents.components.set(PortalWorldComponent())
        group.addChild(contents)
        group.addChild(opening)
        opening.components.set(ModelComponent(MeshResource.createPlane(1.24f, 1.60f, .20f), PortalMaterial()))
        opening.components.set(PortalComponent(contents, true, false, true, false))
        frame = Entity.loadSuspend("asset://arena/frogmirror.glb")
        glass = Entity.loadSuspend("asset://arena/frogglass.glb")
        hall = Entity.loadSuspend("asset://arena/mirrorhall.glb")
        group.addChild(frame)
        group.addChild(glass)
        contents.addChild(hall)
        contents.addChild(avatar.root)
        avatar.prepare(1..1)
        world.addChild(group)
        ready = true
    }

    fun hide() { if (ready && group.selfEnabled) group.enabled = false }

    fun show(eye: V, facing: Quat, size: Float, reveal: Float) {
        if (!ready) return
        if (!group.selfEnabled) group.enabled = true
        if (at == eye && rotation == facing && scale == size && aperture == reveal) return
        val center = eye + facing.rotateVector(V(0f, -MirrorKinematics.DROP, -MirrorKinematics.PLANE)) * size
        fun Entity.mount(k: Float) {
            requireNotNull(components[TransformComponent::class.java]).apply {
                setPosition(center)
                setQuaternion(facing)
                setScaleVector(V(k, k, k))
            }
        }
        if (at != eye || rotation != facing || scale != size) hall.mount(size)
        val k = size * reveal.coerceIn(.001f, 1f)
        opening.mount(k)
        frame.mount(k)
        glass.mount(k)
        at = eye
        rotation = facing
        scale = size
        aperture = reveal
    }
}
