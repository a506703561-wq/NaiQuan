package dev.naiquan

import android.app.Application
import android.content.Context
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Keep only coarse connection milestones. Each process has its own file.
 * No pose, weights, image, spoken words or per-frame output belongs here. */
internal object MirrorTrace {
    private val writer by lazy {
        ScheduledThreadPoolExecutor(1) { r -> Thread(r,"NaiQuan-MirrorLog") }.apply {
            setKeepAliveTime(6L, TimeUnit.SECONDS)
            allowCoreThreadTimeOut(true)
        }
    }
    private val lines = StringBuilder()
    @Synchronized fun record(context: Context, event: String) {
        val app=context.applicationContext
        Log.i("NaiMirrorXR", event)
        val schedule=lines.isEmpty()
        if(lines.length<4096)lines.append(SystemClock.elapsedRealtime()).append(' ').appendLine(event)
        if(schedule)writer.schedule({
            val data=synchronized(this){lines.toString().also{lines.setLength(0)}}
            try {
                val root=app.getExternalFilesDir(null) ?: return@schedule
                val side=if(Application.getProcessName().endsWith(":mirrorkit"))"xr" else "stage"
                val file=File(root,"mirror-$side.log")
                if(file.length()+data.length>16384L)file.writeText(data) else file.appendText(data)
            }catch(_:Exception){Log.w("NaiMirrorXR","Connection log unavailable")}
        },400L,TimeUnit.MILLISECONDS)
    }
}
