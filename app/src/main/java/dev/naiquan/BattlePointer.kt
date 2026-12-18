package dev.naiquan

import android.util.Log
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.simulation.CollisionResponseMode

/** Give the platform pointer a near hit inside each glove during a bout.
 * Menu input still uses the original unshortened pose in KeyDeck. No render
 * model, physics response, hover effect or gesture recognizer is added. */
internal class BattlePointer {
    private class Glove(val node: Entity, val transform: TransformComponent) {
        var active = false
        fun sample(ray: ControllerRay?) {
            if (ray != null) transform.setPosition(ray.origin + ray.direction * .125f)
            if (active == (ray != null)) return
            // Hiding an Entity alone does not remove it from interaction.
            if (ray == null) node.components.remove(InteractableComponent::class.java)
            else node.components.set(InteractableComponent())
            active = ray != null
            node.enabled = active
        }
    }

    private var shape: ShapeResource? = null
    private var material: PhysicsMaterialResource? = null
    private var left: Glove? = null
    private var right: Glove? = null
    private var disabled = false

    fun prepare(world: Entity) {
        if (left != null || disabled) return
        try {
            // Keep the grip origin outside the sphere so a forward ray can enter it.
            val ball = ShapeResource.createSphere(.065f).also { shape = it }
            val surface = PhysicsMaterialResource().also { material = it }
            fun create(): Glove {
                val node = Entity()
                val pose = TransformComponent()
                node.components.set(pose)
                node.components.set(CollisionComponent(listOf(ball), surface, CollisionResponseMode.TRIGGER_LITE))
                node.enabled = false
                world.addChild(node)
                return Glove(node, pose)
            }
            left = create()
            right = create()
        } catch (e: Exception) { disable(e) }
    }

    fun update(game: Club, overlay: Boolean) {
        if (disabled) return
        val m = game.motion
        val play = game.page == Page.PLAY && !game.loading && game.error.isEmpty() &&
            !overlay && m.headValid && !m.originChanged
        try {
            left?.sample(if (play && m.leftController) m.controllerRay(true) else null)
            right?.sample(if (play && m.rightController) m.controllerRay(false) else null)
        } catch (e: Exception) { disable(e) }
    }

    private fun disable(error: Exception) {
        disabled = true
        runCatching { left?.node?.destroy() }
        runCatching { right?.node?.destroy() }
        Log.w("NaiQuan", "Near glove pointer unavailable", error)
    }

    fun close() {
        runCatching { shape?.close() }
        runCatching { material?.close() }
    }
}
