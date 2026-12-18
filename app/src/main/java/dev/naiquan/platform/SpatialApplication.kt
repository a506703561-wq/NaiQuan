package dev.naiquan.platform

import android.app.Application
import com.pico.spatial.ui.foundation.dsl.launch
import dev.naiquan.mainApp

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        if (Application.getProcessName() == "$packageName:mirrorkit") return
        launch(::mainApp)
    }
}
