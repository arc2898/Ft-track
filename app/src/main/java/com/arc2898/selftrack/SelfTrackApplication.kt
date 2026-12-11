package com.arc2898.selftrack

import android.app.Application
import com.arc2898.selftrack.monitor.SelfTrackEngine
import com.arc2898.selftrack.security.EncryptedStorageManager
import com.arc2898.selftrack.service.NotificationHelper
import com.arc2898.selftrack.sync.CrossPlatformSyncManager

class SelfTrackApplication : Application() {
    lateinit var engine: SelfTrackEngine
        private set

    lateinit var encryptedStorage: EncryptedStorageManager
        private set

    lateinit var syncManager: CrossPlatformSyncManager
        private set

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannels(this)
        encryptedStorage = EncryptedStorageManager(this)
        syncManager = CrossPlatformSyncManager(this, encryptedStorage)
        engine = SelfTrackEngine(this)

        if (engine.prefs.settings.value.monitoringEnabled) {
            syncManager.startSyncServer()
        }
    }
}
