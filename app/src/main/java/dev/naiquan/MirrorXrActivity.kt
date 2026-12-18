package dev.naiquan

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ResultReceiver
import android.os.SystemClock
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher

/**
 * Private session owner. The OS may deny exclusive XR to a Spatial application.
 * All such outcomes return to the already-open Studio without a second launcher.
 */
class MirrorXrActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private var host: MirrorXrHost? = null
    private var worker: Thread? = null
    private var ended = false
    private var interrupted = false
    private val back = OnBackInvokedCallback {
        if (!ended) host?.requestBack()
    }
    private val checkProgress = object : Runnable {
        override fun run() {
            val session = host ?: return
            if (ended) return
            // Covers a vendor that never returns from a blocking xrWaitFrame.
            if (session.timedOut(SystemClock.elapsedRealtime())) {
                session.shutdown()
                complete(session, 12)
                val run = worker
                // xrWaitFrame has no cancellation API. If normal teardown is
                // still blocked, reclaim only the isolated hung renderer.
                main.postDelayed({
                    if (run?.isAlive == true &&
                        android.app.Application.getProcessName() == "$packageName:mirrorkit")
                        android.os.Process.killProcess(android.os.Process.myPid())
                }, 1800L)
            } else main.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        MirrorTrace.record(this,"activity created restored=${state!=null}")
        if (state != null || !hasMirrorPermission(this)) {
            if (state != null) setResult(RESULT_CANCELED)
            else setResult(RESULT_OK, Intent().putExtra(MirrorHandoff.REASON, 4))
            finish()
            return
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(TextView(this).apply {
            gravity = Gravity.CENTER
            setBackgroundColor(Color.rgb(8, 26, 31))
            setTextColor(Color.rgb(255, 224, 134))
            textSize = 23f
            text = "奶镜  ·  正在同步"
        })
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, back)
        host = MirrorXrHost(this)
    }

    override fun onResume() {
        super.onResume()
        val session = host ?: return
        if (worker != null || ended) return
        worker = Thread({
            val reason = session.run()
            main.post { complete(session, reason) }
        }, "NaiQuan-MirrorXR").also { it.start() }
        main.postDelayed(checkProgress, 1000L)
    }

    private fun complete(session: MirrorXrHost, code: Int) {
        if (ended || isDestroyed || isFinishing) return
        ended = true
        main.removeCallbacks(checkProgress)
        var reason = when {
            code == 12 -> code
            interrupted -> 9
            else -> code
        }
        var action = session.action
        if (reason == 0 && action == MirrorHandoff.DRAFT) {
            val sent = runCatching {
                val receiver = checkNotNull(intent.getParcelableExtra(MirrorHandoff.RECEIVER, ResultReceiver::class.java))
                MirrorFrameTransfer.encode(checkNotNull(session.clip)).use { memory ->
                    receiver.send(RESULT_OK, Bundle().apply { putParcelable(MirrorHandoff.MEMORY, memory) })
                }
            }.isSuccess
            if (!sent) { reason = 11; action = MirrorHandoff.BACK }
        }
        MirrorTrace.record(this,"exit reason=$reason action=$action tracked=${session.trackedFace}")
        setResult(RESULT_OK, Intent().apply {
            putExtra(MirrorHandoff.RESULT, action)
            putExtra(MirrorHandoff.REASON, reason)
            putExtra(MirrorHandoff.TIME, session.reflectedSeconds)
            putExtra("trackedFace", session.trackedFace)
        })
        finish()
    }

    override fun onPause() {
        if (!ended) {
            interrupted = true
            host?.shutdown()
        }
        super.onPause()
    }

    override fun onDestroy() {
        main.removeCallbacks(checkProgress)
        if (host != null) onBackInvokedDispatcher.unregisterOnBackInvokedCallback(back)
        host?.shutdown()
        host = null
        super.onDestroy()
    }
}
