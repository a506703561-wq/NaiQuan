package dev.naiquan

import android.graphics.Bitmap
import android.graphics.Color
import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ParticleComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.particle.*
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Int3
import com.pico.spatial.core.math.Vector3 as V
import dev.naiquan.ParticleLane.*
import dev.naiquan.SprayPath.*
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin

/** A fixed set of short, world-space bursts. No per-particle Entities or frame bitmaps. */
internal class ImpactParticles(private val game: Club) {
    enum class Burst(vararg val layers: Spray) {
        QUICK(Spray(JET, 5, .100f, .069f, 1.42f, 23f, -1.8f)),
        LIGHT(Spray(JET, 6, .123f, .084f, 1.72f, 24f, -2.6f),
            Spray(EMBER, 5, .176f, .031f, .94f, 10f, -3.3f, RADIAL)),
        POWER(Spray(JET, 9, .153f, .119f, 2.24f, 29f, -3.4f),
            Spray(EMBER, 10, .246f, .039f, 1.36f, 9f, -4.3f, RADIAL),
            Spray(MIST, 4, .193f, .113f, .62f, 54f, .6f, REBOUND, .016f)),
        CRITICAL(Spray(JET, 10, .174f, .131f, 2.48f, 28f, -3.2f),
            Spray(EMBER, 12, .270f, .043f, 1.59f, 10f, -3.2f, RADIAL),
            Spray(CHIP, 7, .277f, .026f, 1.58f, 63f, -8.4f, RISE, .016f)),
        DEFLECT(Spray(JET, 6, .136f, .079f, 1.48f, 16f, -2.4f),
            Spray(JET, 4, .113f, .063f, 1.25f, 17f, -2.8f, REBOUND, .012f)),
        SHATTER(Spray(CHIP, 9, .329f, .036f, 1.78f, 72f, -8.8f),
            Spray(EMBER, 10, .210f, .034f, 1.34f, 14f, -4.7f, RADIAL)),
        ROPE(Spray(EMBER, 8, .210f, .033f, 1.26f, 60f, -4.8f)),
        STEEL(Spray(JET, 7, .184f, .087f, 2.10f, 13f, -4.2f)),
        CHARGE(Spray(EMBER, 4, .131f, .022f, .61f, 50f, -.8f)),
        LAUNCH(Spray(JET, 10, .225f, .146f, 2.87f, 18f, -2.8f, RISE),
            Spray(EMBER, 12, .338f, .036f, 1.75f, 38f, -3.4f, RISE, .022f),
            Spray(MIST, 6, .273f, .146f, .94f, 49f, .7f)),
        BREAK(Spray(JET, 8, .153f, .109f, 1.98f, 30f, -3.6f),
            Spray(CHIP, 9, .347f, .042f, 1.99f, 77f, -9.4f, RISE, .009f),
            Spray(EMBER, 11, .253f, .037f, 1.43f, 10f, -5.4f, RADIAL),
            Spray(MIST, 6, .232f, .161f, .68f, 92f, .65f, DRIVE, .025f)),
        // Three narrow jets, phased along a bent, left/right mirrored arc.
        SWEEP(Spray(JET, 4, .106f, .096f, 1.12f, 9f, -.9f, ARC_START),
            Spray(JET, 5, .120f, .131f, 1.46f, 10f, -1.2f, ARC_MIDDLE, .019f),
            Spray(JET, 4, .125f, .107f, 1.75f, 12f, -1.7f, ARC_END, .038f)),
        LAND(Spray(MIST, 8, .381f, .207f, .53f, 61f, .33f, GROUND),
            Spray(JET, 6, .168f, .133f, 2.06f, 12f, -2.9f, FLOOR_LEFT),
            Spray(JET, 6, .168f, .133f, 2.06f, 12f, -2.9f, FLOOR_RIGHT),
            Spray(CHIP, 7, .279f, .026f, 1.48f, 55f, -9.8f, GROUND, .012f)),
        FINISH(Spray(JET, 10, .208f, .154f, 2.88f, 31f, -3.1f),
            Spray(EMBER, 12, .382f, .048f, 1.74f, 12f, -3.5f, RADIAL),
            Spray(CHIP, 9, .366f, .038f, 2.08f, 65f, -8.8f, RISE, .023f),
            Spray(MIST, 7, .302f, .192f, .95f, 79f, .8f, DRIVE, .036f))
    }
    enum class Tint(r: Float, g: Float, b: Float) {
        RED(1f, .095f, .035f), AQUA(.05f, .79f, 1f), VIOLET(.60f, .18f, 1f),
        GOLD(1f, .46f, .025f), PEARL(.57f, .77f, 1f),
        DAWN(1f, .24f, .095f), COIN(1f, .66f, .035f), JADE(.025f, .94f, .50f);

        // Clock replays and frame export use the colour identifiers without
        // a headset runtime. Materialise SDK properties only when emitted.
        val color by lazy { ParticleColorVaryingProperty(
            ParticleVaryingPropertyType.RANDOM, Color4(r, g, b, 1f),
            Color4(.48f + r * .52f, .48f + g * .52f, .48f + b * .52f, .94f)) }
        val chip by lazy { ParticleColorVaryingProperty(ParticleVaryingPropertyType.RANDOM,
            Color4(r * .45f, g * .40f, b * .50f, .95f), Color4(r, g, b, 1f)) }
        val mist by lazy { ParticleColorVaryingProperty(ParticleVaryingPropertyType.RANDOM,
            Color4(.38f + .56f * r, .38f + .56f * g, .38f + .56f * b, .29f),
            Color4(1f, .96f, .84f, .51f)) }
    }

    private class Slot(val lane: ParticleLane, val pose: TransformComponent, val effect: ParticleComponent) {
        var point = V.ZERO
        var kind: Burst? = null
        var born = 0f
        var reusableAt = 0f
        var stopAt = 0f
        var emitting = false
        var visible = false
        var page: Page? = null

        fun stop() {
            if (emitting) effect.isEmitting = false
            emitting = false
        }

        fun hide() {
            stop()
            if (visible) effect.mainSimulation.isVisible = false
            visible = false
        }
    }

    private val slots = ArrayList<Slot>(CAPACITY)
    private var next = 0
    private val textures = ArrayList<TextureResource>(3)
    private var chipMesh: MeshResource? = null
    private var failed = false
    val available get() = !failed && slots.size == CAPACITY
    val gloveTint get() = game.wornSoulGlove.impactTint

    private fun range(low: Float, high: Float) =
        ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, low, high)

    // Three tiny alpha kernels are generated once. These define one spark or
    // one fleck of dust, never a hit silhouette or an animation sheet.
    private fun kernel(lane: ParticleLane): TextureResource {
        val n = 48
        val pixels = IntArray(n * n)
        for (i in pixels.indices) {
            val u = (i % n + .5f) / (n * .5f) - 1f
            val v = (i / n + .5f) / (n * .5f) - 1f
            val x = abs(u)
            val y = abs(v)
            val falloff = max(0f, 1f - x * x - y * y)
            val alpha = when (lane) {
                JET -> {
                    val core = max(0f, 1f - x - y * 8.5f)
                    val bloom = max(0f, 1f - x * x - y * y * 8f)
                    2.1f * core + .32f * bloom * bloom * bloom
                }
                EMBER -> .26f * falloff * falloff + 1.7f * max(0f, 1f - x * 2.4f - y) +
                    .82f * max(0f, 1f - x - y * 5f)
                MIST -> falloff * falloff *
                    (.72f + .18f * sin(11f * u + sin(11f * v)) + .10f * sin(16f * (u - v)))
                CHIP -> error("Solid debris has no alpha kernel")
            }
            pixels[i] = Color.argb((alpha.coerceIn(0f, 1f) * 255f).toInt(), 255, 255, 255)
        }
        return TextureResource.create(Bitmap.createBitmap(pixels, n, n, Bitmap.Config.ARGB_8888))
            .also { textures.add(it) }
    }

    private fun disable(t: Throwable) {
        if (failed) return
        failed = true
        Log.w("NaiQuan", "Particle effects unavailable, using geometry feedback", t)
        for (s in slots) runCatching {
            s.effect.isEmitting = false
            s.effect.mainSimulation.isVisible = false
        }
    }

    private inline fun safely(block: () -> Unit) {
        if (failed) return
        try { block() }
        catch (e: Exception) { disable(e) }
        catch (e: LinkageError) { disable(e) }
    }

    fun prepare(world: Entity) = safely {
        if (slots.isNotEmpty()) return
        chipMesh = MeshResource.createBox(V(.46f, 1f, .22f), 0f)
        for (lane in ParticleLane.entries) {
            val texture = if (lane == CHIP) null else kernel(lane)
            repeat(lane.slots) { addEmitter(world, lane, texture) }
        }
        Log.i("NaiQuan", "Impact emitters ready: ${slots.size} slots, ${ParticleLane.entries.sumOf { it.slots * it.limit }} particles")
    }

    private fun addEmitter(world: Entity, lane: ParticleLane, texture: TextureResource?) {
        val pose = TransformComponent()
        val fx = ParticleComponent().apply {
            isEmitting = false
            isLoop = false
            isMainSimulationEnabled = true
            isSubSimulationEnabled = false
            emissionDuration = ParticleFloatProperty(ParticlePropertyType.CONSTANT, CYCLE, CYCLE)
            birthRateFull = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.CONSTANT, 0f, 0f)
            mainBurstCycles = 1
            mainBurstInterval = .1f
            mainBurstTime = -1f
            mainBurstProbability = 1f
            mainSimulation.apply {
                maxParticleCount = lane.limit
                isVisible = false
                simulationSpace = ParticleSpace.WORLD
                descriptionSpace = ParticleSpace.WORLD
                if (lane == CHIP) {
                    particleType = ParticleType.MESH
                    mesh = requireNotNull(chipMesh)
                } else {
                    particleType = ParticleType.BILLBOARD
                    facingMode = ParticleFacingMode.CAMERA_POSITION
                }
                startRotation = range(0f, 360f)
                isMotionEnabled = true
                isCameraFadeEnabled = true
                cameraFadeNearDistance = .265f
                cameraFadeFarDistance = 6f
                val fog = lane == MIST
                val startScale = if (fog) .45f else 1f
                val endScale = if (fog) 1.45f else .11f
                isSizeCurveEnabled = true
                sizeCurveX.apply { curveType = ParticleCurveType.LINEAR; start = startScale; end = endScale }
                sizeCurveY.apply { curveType = ParticleCurveType.LINEAR; start = startScale; end = endScale }
                sizeCurveZ.apply { curveType = ParticleCurveType.LINEAR; start = startScale; end = endScale }
                isColorGradientEnabled = true
                colorGradient = ParticleColorGradient(startColor = Color4.WHITE,
                    endColor = Color4(1f, .83f, .67f, 0f), colorType = ParticleColorType.LINEAR)
                if (lane == CHIP) {
                    isRotationVelocityCurveEnabled = true
                    rotationVelocityCurveX.curveType = ParticleCurveType.RANDOM
                    rotationVelocityCurveZ.curveType = ParticleCurveType.RANDOM
                } else if (fog) {
                    isNoiseEnabled = true
                    noiseStrength = .012f
                    noiseScale = 1.3f
                    noiseAnimationSpeed = .83f
                    noiseOctaves = 1
                    noiseFrequency = 2
                }
                material.apply {
                    materialType = ParticleMaterialType.DEFAULT_UNLIT
                    blendingMode = if (fog || lane == CHIP) ParticleBlendingMode.ALPHA
                        else ParticleBlendingMode.ADDITIVE
                    colorMode = ParticleColorMode.MULTIPLY
                    baseColor = Color4.WHITE
                    if (texture != null) baseColorMap = texture
                }
            }
        }
        val entity = Entity()
        entity.components[TransformComponent::class.java] = pose
        entity.components[ParticleComponent::class.java] = fx
        world.addChild(entity)
        slots.add(Slot(lane, pose, fx))
    }

    private fun allowed() = game.motion.headValid && when (game.page) {
        Page.HOME -> true
        Page.ALBUM -> !game.gallery.state.value.source
        Page.READY -> game.motion.trialActive
        Page.PLAY -> game.fight?.paused == false
        else -> false
    }

    fun emit(at: V, direction: V, kind: Burst, tint: Tint) = safely {
        if (!available || !allowed()) return
        val head = game.motion.head
        val distance = (at - head).length()
        if (distance !in .305f..5.5f || direction.length() !in .0001f..Float.MAX_VALUE) return
        // The event clock is advanced once by Club, regardless of which
        // side or callback produced the hit. Never move a live emitter.
        val now = game.time
        var crowded = false
        val auxiliary = kind == Burst.CHARGE || kind == Burst.ROPE || kind == Burst.SWEEP ||
            kind == Burst.QUICK && tint == Tint.PEARL
        for (s in slots) {
            if (!s.visible || s.page != game.page || now - s.born > .105f) continue
            val x = at.x - s.point.x
            val y = at.y - s.point.y
            val z = at.z - s.point.z
            val gap2 = x * x + y * y + z * z
            if (now == s.born && kind == s.kind && gap2 < .05f * .05f &&
                (kind == Burst.SHATTER || kind == Burst.BREAK || kind == Burst.LAND)) return
            // The paired steel cable jets and two distinct gloves should
            // retain their energy even when the points of impact are close.
            if (kind != Burst.STEEL && gap2 < .075f * .075f) crowded = true
        }
        val slow = game.page == Page.ALBUM && game.gallery.state.value.slow
        val fan = ImpactFan(at, head, direction)
        val near = ((.64f - distance) / .335f).coerceIn(0f, 1f)
        for (layer in kind.layers) {
            if (layer.lane == MIST && (distance < .50f || crowded)) continue
            val slot = borrow(layer.lane, now, auxiliary || layer != kind.layers.first()) ?: continue
            val point = fan.point(layer.path)
            val axis = fan.direction(layer.path)
            val jet = layer.lane == JET
            val count = layer.quantity(near, crowded)
            val diameter = layer.diameter(distance, crowded)
            val timeScale = if (slow) 4f else 1f
            val speed = layer.speed * (1f - near * .34f) / timeScale
            val life = layer.life * timeScale
            val delay = layer.delay * timeScale
            val duration = CYCLE + delay
            slot.hide()
            slot.pose.setPosition(point)
            val fx = slot.effect
            fx.emissionDuration = ParticleFloatProperty(ParticlePropertyType.CONSTANT, duration, duration)
            fx.mainBurstStartTime = delay
            fx.emitterShape = when (layer.path) {
                RADIAL -> sphere
                GROUND -> ground
                else -> ParticleEmitterShape(type = ParticleEmitterShapeType.POINT, size = V.ZERO,
                    emissionLocation = ParticleEmissionLocation.SURFACE, vertexCount = Int3(1, 1, 1),
                    emissionSpace = ParticleEmissionSpace.WORLD, emissionDirection = axis,
                    radialSpan = 360f, torusInnerRadius = 0f)
            }
            fx.mainBurstCount = counts[count]
            fx.mainSimulation.apply {
                startColor = when (layer.lane) {
                    CHIP -> tint.chip
                    MIST -> tint.mist
                    else -> tint.color
                }
                startSize = range(diameter * .52f, diameter)
                startSpeed = range((if (jet) .54f else .36f) * speed, speed)
                lifetime = range(.61f * life, life)
                acceleration = V(0f, layer.gravity / (timeScale * timeScale), 0f)
                drag = range(.55f / timeScale, (if (jet) 2.1f else 1.35f) / timeScale)
                emitSpreadingAngle = layer.cone
                if (jet) {
                    val angle = fan.roll(axis)
                    val width = layer.cone * .66f
                    startRotation = range(angle - width, angle + width)
                } else if (layer.lane == CHIP) {
                    rotationVelocityCurveX.apply { start = -500f / timeScale; end = 500f / timeScale }
                    rotationVelocityCurveZ.apply { start = -720f / timeScale; end = 720f / timeScale }
                }
                isVisible = true
            }
            slot.point = at
            slot.kind = kind
            slot.born = now
            slot.stopAt = now + duration
            slot.reusableAt = slot.stopAt + life
            slot.page = game.page
            slot.visible = true
            slot.emitting = true
            fx.isEmitting = true
        }
    }

    private fun borrow(lane: ParticleLane, now: Float, optional: Boolean): Slot? {
        var first = -1
        var free = 0
        for (offset in slots.indices) {
            val i = (next + offset) % CAPACITY
            val s = slots[i]
            if (s.lane != lane || now < s.reusableAt) continue
            if (first < 0) first = i
            if (!optional || ++free > lane.reserve) {
                next = (first + 1) % CAPACITY
                return slots[first]
            }
        }
        return null
    }

    fun tick(dt: Float, hide: Boolean = false) = safely {
        val show = !hide && dt >= 0f && allowed()
        val now = game.time
        for (slot in slots) {
            if (!slot.visible) continue
            // Invisible simulations still contain live particles. Retain the
            // original reuse deadline across page changes and tracking loss.
            if (!show || slot.page != game.page || now >= slot.reusableAt) slot.hide()
            else if (slot.emitting && now >= slot.stopAt) slot.stop()
        }
    }

    fun close() {
        slots.clear()
        textures.forEach { runCatching { it.close() } }
        textures.clear()
        runCatching { chipMesh?.close() }
        chipMesh = null
    }

    private companion object {
        val CAPACITY = ParticleLane.entries.sumOf { it.slots }
        val counts = Array(ParticleLane.entries.maxOf { it.limit } + 1) {
            ParticleIntVaryingProperty(ParticleVaryingPropertyType.CONSTANT, it, it)
        }
        val sphere = ParticleEmitterShape(type = ParticleEmitterShapeType.SPHERE,
            size = V(.045f, .045f, .045f), emissionLocation = ParticleEmissionLocation.SURFACE,
            vertexCount = Int3(1, 1, 1), emissionSpace = ParticleEmissionSpace.NORMAL,
            emissionDirection = V.UP, radialSpan = 360f, torusInnerRadius = 0f)
        val ground = ParticleEmitterShape(type = ParticleEmitterShapeType.PLANE,
            size = V(.46f, 0f, .46f), emissionLocation = ParticleEmissionLocation.SURFACE,
            vertexCount = Int3(1, 1, 1), emissionSpace = ParticleEmissionSpace.WORLD,
            emissionDirection = V.UP, radialSpan = 360f, torusInnerRadius = 0f)
        const val CYCLE = .07f
    }
}
