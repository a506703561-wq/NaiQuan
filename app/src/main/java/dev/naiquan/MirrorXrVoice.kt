package dev.naiquan

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/** The private XR Activity owns only solved poses. Microphone capture stays
 * in the Stage studio, whose audio controller is paused during this session. */
internal class MirrorXrVoice(context: Context, finale: Boolean, delay: Int, private val laughs: Boolean = false) {
    private val main = Handler(Looper.getMainLooper())
    private val samples = HashMap<String, Int>()
    private val loaded = HashSet<Int>()
    private var pool: SoundPool? = null
    private var stream = 0
    private var waiting = 0
    private var deadline = 0L
    private var waitingFor = 0
    private var speechUntil = 0L
    private var duration = 0
    private var laughSound = 0
    private val laugh = MirrorLaughCue()
    @Volatile private var closed = false
    @Volatile private var revision = 0
    private var selected: String? = null
    val numbers = Array(delay + 1) { "menu_mirror_$it" }

    init {
        // Audio setup, loading callbacks and playback all stay off the XR frame thread.
        main.post {
            if (closed) return@post
            runCatching {
                val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
                val output = SoundPool.Builder().setMaxStreams(1).setAudioAttributes(attrs).build()
                pool = output
                output.setOnLoadCompleteListener { _, id, status ->
                    if (!closed && status == 0) {
                        loaded.add(id)
                        if (id == waiting) playReady()
                    }
                }
                fun load(key: String) {
                    val clip = promptClips[key] ?: return
                    val id = runCatching { output.load(context, clip.raw, 1) }.getOrDefault(0)
                    if (id != 0) samples[key] = id
                }
                if (finale) load("menu_mirror_wave") else {
                    for (i in delay downTo 1) load(numbers[i])
                    load("menu_mirror_finder")
                    load("menu_mirror_record")
                    load("menu_mirror_hold")
                    load("menu_mirror_cancel")
                    load("menu_mirror_ready")
                    load("menu_mirror_lost")
                }
                load("menu_hands")
                if (laughs) laughSound = runCatching { output.load(context, R.raw.box_laugh, 1) }.getOrDefault(0)
            }.onFailure { close() }
        }
    }

    /** Called from the pose thread. Keep only the latest cue. Late loading
     * must never replay a countdown number after its visible second has ended. */
    fun cue(key: String?, windowMs: Int = 0) {
        if (closed || selected == key) return
        selected = key
        val ticket = ++revision
        val stamp = SystemClock.elapsedRealtime()
        main.post {
            if (closed || ticket != revision) return@post
            if (stream != 0) runCatching { pool?.stop(stream) }
            stream = 0
            waiting = 0
            speechUntil = 0L
            if (key == null) return@post
            val id = samples[key] ?: return@post
            val clip = promptClips[key] ?: return@post
            duration = clip.ms
            deadline = stamp + if (windowMs > 0) minOf(350, windowMs - clip.ms) else 800
            waiting = id
            waitingFor = ticket
            if (id in loaded) playReady()
        }
    }

    private fun playReady() {
        val id = waiting
        waiting = 0
        if (closed || waitingFor != revision || SystemClock.elapsedRealtime() > deadline) return
        stream = runCatching { pool?.play(id, .81f, .81f, 1, 0, 1f) }.getOrNull() ?: 0
        if (stream != 0) speechUntil = SystemClock.elapsedRealtime() + duration
    }

    /** One stream gives spoken countdowns priority and lets a fresh gesture
     * restart the laugh after the player has lowered and raised their hands. */
    fun expression(strength: Float, active: Boolean) {
        if (closed || !laughs) return
        if (!active) {
            laugh.reset()
            return
        }
        if (!laugh.rising(strength)) return
        val ticket = revision
        main.post {
            if (closed || ticket != revision || waiting != 0 || laughSound !in loaded ||
                SystemClock.elapsedRealtime() < speechUntil) return@post
            runCatching { pool?.play(laughSound, .70f, .70f, 1, 0, 1f) }
        }
    }

    fun close() {
        if (closed) return
        closed = true
        fun release() {
            main.removeCallbacksAndMessages(null)
            runCatching { pool?.release() }
            pool = null
        }
        if (Looper.myLooper() == main.looper) release() else main.post { release() }
    }
}
