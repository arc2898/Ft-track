package com.arc2898.selftrack.alerts

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.arc2898.selftrack.MainActivity
import com.arc2898.selftrack.R
import com.arc2898.selftrack.service.NotificationHelper

/**
 * Android notification delivery for alerts. Notification concerns live here,
 * NOT scattered through monitoring collectors. Android 13+ requires
 * POST_NOTIFICATIONS before ordinary app notifications; without it, in-app
 * alert history is still recorded but no system notification is posted.
 */
class AndroidAlertNotifier(private val context: Context) : AlertNotifier {

    private fun canPostNotifications(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        }
        return true
    }

    override fun post(alert: Alert) {
        if (!canPostNotifications()) return // Android 13+; in-app history still recorded
        NotificationHelper.ensureChannels(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager ?: return

        val channelId = alert.category.channelId
        val priority = when (alert.category) {
            AlertCategory.CRITICAL -> NotificationCompat.PRIORITY_HIGH
            AlertCategory.WARNING -> NotificationCompat.PRIORITY_HIGH
            AlertCategory.NOTICE -> NotificationCompat.PRIORITY_DEFAULT
            AlertCategory.INFORMATION -> NotificationCompat.PRIORITY_DEFAULT
        }

        val openIntent = PendingIntent.getActivity(
            context, 10 + alert.kind.ordinal,
            Intent(context, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val originTag = if (alert.origin != AlertOrigin.REAL_DEVICE_WARNING) "[" + alert.origin.label + "] " else ""

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_selftrack)
            .setContentTitle(originTag + alert.title)
            .setContentText(alert.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(alert.body))
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .setPriority(priority)
            .setCategory(if (alert.category == AlertCategory.CRITICAL) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_STATUS)
            .setColor(alert.category.colorHex.toInt())

        // Deep link to relevant device settings, if any.
        alert.deepLink?.let { link ->
            val settingsIntent = com.arc2898.selftrack.util.SystemActionsHelper.intentFor(context, link)
            if (settingsIntent != null) {
                settingsIntent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                val pi = PendingIntent.getActivity(context, 100 + alert.kind.ordinal, settingsIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                builder.addAction(0, "Settings", pi)
            }
        }

        nm.notify((alert.kind.name + (alert.familyDevice ?: "")).hashCode(), builder.build())
    }

    override fun postFamily(alert: Alert, deviceId: String) {
        // Optional family-device notification. Requires a working family sync;
        // honest no-op here when no family transport is configured.
        if (!canPostNotifications()) return
        post(alert.copy(familyDevice = deviceId))
    }
}
