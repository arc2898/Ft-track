package com.arc2898.selftrack.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.arc2898.selftrack.SelfTrackApplication
import com.arc2898.selftrack.data.PreferencesStore

class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            // Reuse the application's shared PreferencesStore instead of opening
            // a second instance of the same SharedPreferences file.
            val engine = (context.applicationContext as? SelfTrackApplication)?.engine
            val settings = engine?.prefs?.settings?.value
                ?: PreferencesStore(context).settings.value
            if (settings.monitoringEnabled && settings.startOnBoot) {
                runCatching {
                    SelfTrackMonitorService.start(context)
                }
            }
        }
    }
}
