package com.arc2898.selftrack.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.arc2898.selftrack.MainActivity
import com.arc2898.selftrack.R
import com.arc2898.selftrack.model.BatteryPoint
import com.arc2898.selftrack.model.NetworkPoint
import com.arc2898.selftrack.util.Formatters

object NotificationHelper {
    const val CHANNEL_MONITOR = "self_track_monitor"
    const val CHANNEL_ALERTS = "self_track_alerts"

    // Notification channels by alert category.
    const val CHANNEL_ALERTS_INFO = "self_track_alerts_info"
    const val CHANNEL_ALERTS_NOTICE = "self_track_alerts_notice"
    const val CHANNEL_ALERTS_WARNING = "self_track_alerts_warning"
    const val CHANNEL_ALERTS_CRITICAL = "self_track_alerts_critical"
    const val MONITOR_NOTIFICATION_ID = 1001
    private const val ALERT_CHARGE_ID = 2001
    private const val ALERT_TEMP_ID = 2002
    private const val ALERT_LOW_ID = 2003

    const val ACTION_STOP_MONITORING = "com.arc2898.selftrack.ACTION_STOP_MONITORING"

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        val monitorChannel = NotificationChannel(
            CHANNEL_MONITOR,
            context.getString(R.string.channel_monitor_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.channel_monitor_desc)
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
        }

        val alertChannel = NotificationChannel(
            CHANNEL_ALERTS,
            context.getString(R.string.channel_alerts_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.channel_alerts_desc)
        }

        nm.createNotificationChannel(monitorChannel)
        nm.createNotificationChannel(alertChannel)

        // One notification channel per alert category.
        val categoryChannels = listOf(
            CHANNEL_ALERTS_INFO to "Information",
            CHANNEL_ALERTS_NOTICE to "Notice",
            CHANNEL_ALERTS_WARNING to "Warnings",
            CHANNEL_ALERTS_CRITICAL to "Critical"
        )
        categoryChannels.forEach { (id, name) ->
            val importance = if (id == CHANNEL_ALERTS_CRITICAL) NotificationManager.IMPORTANCE_HIGH
                else NotificationManager.IMPORTANCE_DEFAULT
            nm.createNotificationChannel(NotificationChannel(id, name, importance))
        }
    }

    fun buildMonitorNotification(
        context: Context,
        battery: BatteryPoint,
        network: NetworkPoint,
        showSpeedDetails: Boolean = true
    ): Notification {
        val openIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            context,
            1,
            Intent(context, SelfTrackMonitorService::class.java).apply {
                action = ACTION_STOP_MONITORING
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val batTitle = "${battery.level}% ${battery.statusText} • ${Formatters.formatCurrentMa(battery.currentMa)} • ${Formatters.formatTempC(battery.tempC)}"
        val netLine = if (showSpeedDetails) {
            buildString {
                if (network.wifiActive) {
                    append("Wi-Fi (${network.wifiSsid}): ↓${Formatters.formatSpeed(network.wifiRxBytesPerSec)} ↑${Formatters.formatSpeed(network.wifiTxBytesPerSec)}")
                } else {
                    append("Wi-Fi: Off")
                }
                append("  |  ")
                if (network.mobileActive) {
                    append("${network.mobileSimLabel}: ↓${Formatters.formatSpeed(network.mobileRxBytesPerSec)}")
                } else {
                    append("Mobile: Standby")
                }
            }
        } else {
            "1s device, battery & network telemetry active"
        }

        return NotificationCompat.Builder(context, CHANNEL_MONITOR)
            .setSmallIcon(R.drawable.ic_stat_selftrack)
            .setContentTitle(batTitle)
            .setContentText(netLine)
            .setStyle(NotificationCompat.BigTextStyle().bigText(netLine))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openIntent)
            .addAction(0, "Pause Monitor", stopIntent)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }


}
