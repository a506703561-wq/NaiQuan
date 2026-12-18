package dev.naiquan

import android.content.Context
import android.media.SoundPool
import kotlin.math.sqrt

/** Reuse the arena decoder. Load these short stems asynchronously on the first boss. */
internal class SurgeSounds(ctx: Context, private val pool: SoundPool, private val decoded: Set<Int>) : SurgeOutput {
    private val samples = SurgeTone.entries.associateWith { tone ->
        val id = when (tone) {
            SurgeTone.GONG -> R.raw.nq_surge_gong
            SurgeTone.DRAW -> R.raw.nq_surge_draw
            SurgeTone.SHEAR -> R.raw.nq_surge_shear
            SurgeTone.ORBIT -> R.raw.nq_surge_orbit
            SurgeTone.JOIN -> R.raw.nq_surge_join
            SurgeTone.WAVE -> R.raw.nq_surge_wave
            SurgeTone.DUET -> R.raw.nq_surge_duet
            SurgeTone.RAY -> R.raw.nq_surge_ray
            SurgeTone.GUARD -> R.raw.nq_surge_guard
            SurgeTone.REPLY -> R.raw.nq_surge_reply
            SurgeTone.MISS -> R.raw.nq_surge_miss
            SurgeTone.BREAK -> R.raw.nq_surge_break
            SurgeTone.RUPTURE -> R.raw.nq_surge_rupture
        }
        pool.load(ctx, id, 1)
    }
    private val score = SurgeScore(this)
    private val handles = IntArray(8)
    private var cursor = 0
    private var cutCursor = 0
    private var level = 1f
    private var owner: BossSurge? = null
    private var recovering = false

    fun mix(s: BossSurge?, audible: Boolean, duck: Boolean) {
        if (s == null) return stop()
        if (s !== owner || !audible || s.settling && !recovering) stop()
        owner = s
        recovering = s.settling
        val presence = when {
            s.kind != TrailBoss.ECHO -> 1f
            s.age < 2f -> .09f
            s.age < 3.7f -> .30f
            else -> .51f
        }
        level = presence * if (duck) .55f else 1f
        score.advance(s, audible)
    }

    override fun play(tone: SurgeTone, gain: Float, rate: Float, pan: Float) {
        val sample = samples.getValue(tone)
        if (sample !in decoded) return
        val volume = gain * level
        val handle = pool.play(sample, volume * sqrt(.5f - .5f * pan), volume * sqrt(.5f + .5f * pan),
            3, 0, rate)
        if (handle == 0) return
        // Reserve three voices for dodge warnings and answers. At 12 cuts/s
        // a shared round-robin can steal the low duck cue before its peak.
        val shrine = owner?.kind == TrailBoss.RIFT
        val slot = if (shrine && tone == SurgeTone.SHEAR) {
            val i = 3 + cutCursor
            cutCursor = (cutCursor + 1) % (handles.size - 3)
            i
        } else {
            val i = cursor
            cursor = (cursor + 1) % (if (shrine) 3 else handles.size)
            i
        }
        if (handles[slot] != 0) pool.stop(handles[slot])
        handles[slot] = handle
    }

    fun stop() {
        if (owner == null) return
        for (i in handles.indices) {
            if (handles[i] != 0) pool.stop(handles[i])
            handles[i] = 0
        }
        owner = null
        cursor = 0
        cutCursor = 0
    }
}
