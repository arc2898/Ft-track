package com.arc2898.selftrack

import android.app.Application
import com.arc2898.selftrack.monitor.SelfTrackEngine
import com.arc2898.selftrack.service.NotificationHelper

class SelfTrackApplication : Application() {
    lateinit var engine: SelfTrackEngine
        private set

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannels(this)
        engine = SelfTrackEngine(this)
    }
}
