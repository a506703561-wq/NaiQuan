package dev.naiquan

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3 as V
import com.pico.spatial.tracking.hand.HandJoint.Index

/** A pooled model for either the player's hand or its reflection. */
internal class MirrorPaw(private val left: Boolean) {
    private val key = if (left) "pawrigLeft" else "pawrigRight"
    private val reflection = "reflection$key"
    val digits = MirrorDigits()
    private var bound: Entity? = null
    private var base: TransformComponent? = null
    private var nodes: Array<TransformComponent>? = null

    private fun bind(hand: Entity): Array<TransformComponent>? {
        if (bound === hand) return nodes
        bound = hand
        nodes = null
        base = hand.components[TransformComponent::class.java] ?: return null
        val transforms = ArrayList<TransformComponent>(16)
        for (i in 0..15) {
            val name = if (i == 0) "Pad" else "Finger${i-1}"
            val node = hand.findEntity(name) ?: return null
            val transform = node.components[TransformComponent::class.java] ?: return null
            transforms.add(transform)
        }
        nodes = transforms.toTypedArray()
        return nodes
    }

    enum class State { TRACKED, PARTIAL, LOST }

    fun draw(m: Motion, palm: V, prop: (String, String) -> Entity): State {
        if (!digits.sample(m, left, palm, null, 1f)) {
            return if (m.fingerJoint(left, Index.PALM) != null || m.fingerJoint(left, Index.WRIST) != null ||
                m.fingerJoint(left, Index.INDEX_TIP) != null) State.PARTIAL else State.LOST
        }
        if (!pose(prop("pawrig", key))) return State.PARTIAL
        base?.setPosition(palm)
        return State.TRACKED
    }

    /** Skip the prop entirely on tracking loss. The usual sculpted hand stays visible. */
    fun reflect(m: Motion, angle: Float, size: Float, prop: (String, String) -> Entity): MirrorPaw? {
        val palm = (if (left) m.left else m.right) ?: return null
        if (!digits.sample(m, left, palm, angle, size)) return null
        return if (pose(prop("pawrig", reflection))) this else null
    }

    fun anchor(origin: V, facing: Quat, scale: V) {
        base?.apply {
            setPosition(origin)
            setQuaternion(facing)
            setScaleVector(scale)
        }
    }

    private fun pose(model: Entity): Boolean {
        val bones = bind(model) ?: run {
            model.enabled = false
            return false
        }
        val d = digits.transforms
        for (i in bones.indices) {
            val k = 10 * i
            bones[i].apply {
                setPosition(V(d[k], d[k+1], d[k+2]))
                setQuaternion(Quat(d[k+3], d[k+4], d[k+5], d[k+6]))
                setScaleVector(V(d[k+7], d[k+8], d[k+9]))
            }
        }
        return true
    }
}
