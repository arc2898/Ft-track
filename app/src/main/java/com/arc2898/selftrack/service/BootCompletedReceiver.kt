package com.arc2898.selftrack.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.arc2898.selftrack.data.PreferencesStore

class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val prefs = PreferencesStore(context).settings.value
            if (prefs.monitoringEnabled && prefs.startOnBoot) {
                runCatching {
                    SelfTrackMonitorService.start(context)
                }
            }
        }
    }
}
