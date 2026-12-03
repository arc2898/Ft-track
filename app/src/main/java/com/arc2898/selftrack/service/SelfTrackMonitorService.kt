package com.arc2898.selftrack.service

import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.arc2898.selftrack.SelfTrackApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class SelfTrackMonitorService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var notificationJob: Job? = null
    private var lastNotifyMs: Long = 0L

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val engine = (application as? SelfTrackApplication)?.engine ?: return
            when (intent?.action) {
                Intent.ACTION_BATTERY_CHANGED -> engine.onBatteryBroadcast(intent)
                Intent.ACTION_SCREEN_ON -> engine.onScreenStateChanged(screenOn = true)
                Intent.ACTION_SCREEN_OFF -> engine.onScreenStateChanged(screenOn = false)
                Intent.ACTION_USER_PRESENT -> engine.onScreenStateChanged(screenOn = true, unlocked = true)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannels(this)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(this, systemReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as SelfTrackApplication
        val engine = app.engine

        if (intent?.action == NotificationHelper.ACTION_STOP_MONITORING) {
            engine.updateSettings { it.copy(monitoringEnabled = false) }
            engine.stopMonitoring()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val state = engine.uiState.value
        val notification = NotificationHelper.buildMonitorNotification(
            this,
            state.battery,
            state.network,
            state.settings.showSpeedInNotification
        )
        val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }

        // The foreground service is what guarantees the sampling loop keeps
        // running. If promoting to it fails, monitoring must NOT start: the
        // engine would otherwise run unguarded in the background and the UI
        // would claim monitoring is active. Record the failure and bail out.
        val foregroundResult = runCatching {
            ServiceCompat.startForeground(
                this,
                NotificationHelper.MONITOR_NOTIFICATION_ID,
                notification,
                fgType
            )
        }
        if (foregroundResult.isFailure) {
            val error = foregroundResult.exceptionOrNull()
            engine.reportMonitoringError(
                "Foreground service could not start (${error?.javaClass?.simpleName ?: "unknown error"}). Monitoring stays off."
            )
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        engine.startMonitoring()

        if (notificationJob == null) {
            val nm = getSystemService(NOTIFICATION_SERVICE) as? NotificationManager
            notificationJob = serviceScope.launch {
                engine.uiState.collectLatest { ui ->
                    val now = System.currentTimeMillis()
                    if (now - lastNotifyMs >= 2000L && ui.isMonitoring) {
                        lastNotifyMs = now
                        val updated = NotificationHelper.buildMonitorNotification(
                            this@SelfTrackMonitorService,
                            ui.battery,
                            ui.network,
                            ui.settings.showSpeedInNotification
                        )
                        nm?.notify(NotificationHelper.MONITOR_NOTIFICATION_ID, updated)
                    }
                }
            }
        }

        return START_STICKY
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(systemReceiver) }
        notificationJob?.cancel()
        serviceScope.cancel()
        (application as? SelfTrackApplication)?.engine?.stopMonitoring()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        fun start(context: Context) {
            val intent = Intent(context, SelfTrackMonitorService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, SelfTrackMonitorService::class.java)
            context.stopService(intent)
        }
    }
}
