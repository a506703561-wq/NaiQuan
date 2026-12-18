package dev.naiquan

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max
import kotlin.math.min

internal const val MIRROR_RATE = 44_100

/**
 * One explicitly armed video. Memory is bounded even if the video clock stops.
 * Stop and release the microphone when hand tracking pauses. Queue access on one thread so
 * permission/lifecycle changes can tear it down without waiting for an audio service on the UI.
 */
internal class MirrorMicrophone(private val context: Context) {
    private val thread = HandlerThread("NaiMirror-Voice").apply { start() }
    private val io = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())
    private val source = ShortArray(MIRROR_RATE * 15)
    private val scratch = ShortArray(MIRROR_RATE / 20)
    private val generation = AtomicInteger()
    private var recorder: AudioRecord? = null
    private var count = 0
    private var hasSignal = false
    private var paused = false
    private var startMs = 0L
    private var elapsed = 0L
    private var lastCheck = 0L
    private var lastSample = 0L
    @Volatile private var done = false
    @Volatile private var failed = false
    @Volatile var issue: String? = null
        private set
    private lateinit var error: (String) -> Unit
    private class InputFailure(val hint: String) : IllegalStateException()
    val active get() = !paused && !failed && !done

    fun start(onError: (String) -> Unit) {
        error = onError
        beginSegment()
    }

    private fun beginSegment() {
        val tag = generation.incrementAndGet()
        val offset = elapsed
        startMs = SystemClock.elapsedRealtime()
        val origin = startMs
        io.post {
            if (tag == generation.get() && !done) {
                try {
                    startHardware()
                    val now = SystemClock.elapsedRealtime()
                    lastCheck = now
                    lastSample = now
                    // Keep brief hardware startup latency as silence instead of shifting speech.
                    val start = ((offset + now - origin) * MIRROR_RATE / 1_000L).toInt()
                    synchronized(source) {
                        if (!done && tag == generation.get()) {
                            count = max(count, start.coerceIn(0, source.size))
                        }
                    }
                    read(tag)
                } catch (e: Exception) {
                    fail(tag, e, "麦克风未能开启")
                }
            }
        }
    }

    private fun permitted() = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private fun startHardware() {
        if (!permitted()) throw InputFailure("麦克风权限已关闭")
        val format = AudioFormat.Builder()
            .setSampleRate(MIRROR_RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .build()
        val minimum = AudioRecord.getMinBufferSize(
            MIRROR_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        check(minimum > 0)
        val input = AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.MIC)
            .setPrivacySensitive(true)
            .setAudioFormat(format)
            .setBufferSizeInBytes(max(minimum * 2, MIRROR_RATE / 5))
            .build()
        recorder = input
        check(input.state == AudioRecord.STATE_INITIALIZED && !done)
        input.startRecording()
        check(input.recordingState == AudioRecord.RECORDSTATE_RECORDING)
    }

    private fun read(tag: Int) {
        if (tag != generation.get() || done) return
        try {
            val input = checkNotNull(recorder)
            val now = SystemClock.elapsedRealtime()
            if (now - lastCheck >= 250L) {
                if (!permitted()) throw InputFailure("麦克风权限已关闭")
                if (input.activeRecordingConfiguration?.isClientSilenced == true)
                    throw InputFailure("系统已将麦克风静音")
                lastCheck = now
            }
            val n = input.read(scratch, 0, scratch.size, AudioRecord.READ_NON_BLOCKING)
            check(n >= 0)
            if (n > 0) {
                lastSample = now
                synchronized(source) {
                    if (done || tag != generation.get()) return
                    val size = min(n, source.size - count)
                    if (!hasSignal) for (i in 0 until size) {
                        if (scratch[i] != 0.toShort()) {
                            hasSignal = true
                            break
                        }
                    }
                    scratch.copyInto(source, count, 0, size)
                    count += size
                }
            }
            if (now - lastSample > 1_500L) throw InputFailure("麦克风没有响应")
            if (count >= source.size) {
                releaseHardware()
                return
            }
            if (!done && tag == generation.get()) io.postDelayed({ read(tag) }, 16L)
        } catch (e: Exception) {
            fail(tag, e, "麦克风收音中断")
        }
    }

    private fun fail(tag: Int, cause: Exception, fallback: String) {
        releaseHardware()
        if (tag != generation.get() || done) return
        val hint = when (cause) {
            is InputFailure -> cause.hint
            is SecurityException -> "系统未允许录音"
            else -> fallback
        }
        issue = hint
        failed = true
        main.post { if (!done) error(hint) }
    }

    fun pause(value: Boolean) {
        if (done || failed || value == paused) return
        paused = value
        if (paused) {
            elapsed += SystemClock.elapsedRealtime() - startMs
            generation.incrementAndGet()
            io.post { releaseHardware() }
        } else beginSegment()
    }

    fun finish(keep: Boolean): ShortArray? {
        if (done) return null
        done = true
        generation.incrementAndGet()
        io.removeCallbacksAndMessages(null)
        io.post {
            releaseHardware()
            scratch.fill(0)
        }
        thread.quitSafely()
        return synchronized(source) {
            val copy = if (keep && !failed && hasSignal) source.copyOf(count) else null
            source.fill(0)
            copy
        }
    }

    private fun releaseHardware() {
        val input = recorder ?: return
        recorder = null
        runCatching { input.stop() }
        runCatching { input.release() }
    }
}
