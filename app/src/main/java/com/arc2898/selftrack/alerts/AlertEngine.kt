package com.arc2898.selftrack.alerts

import android.content.Context
import android.content.SharedPreferences
import com.arc2898.selftrack.data.SelfTrackDatabaseHelper
import com.arc2898.selftrack.model.BatteryPoint
import com.arc2898.selftrack.model.DeviceUsageSnapshot
import com.arc2898.selftrack.model.NetworkPoint
import com.arc2898.selftrack.model.NetworkTransportState
import com.arc2898.selftrack.model.SelfTrackSettings
import com.arc2898.selftrack.model.SystemActionType
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap

/**
 * SEPARATE alerts & warnings engine. Notification code is NOT scattered
 * through monitoring collectors; collectors only feed normalized telemetry to
 * this engine, which evaluates rules, applies custom thresholds, duplicate
 * suppression, cooldown & repeat, quiet hours, persists in-app alert history,
 * posts category-channel notifications, and (optionally) family notifications.
 *
 * It distinguishes a REAL device warning from a PREDICTION or a RECOMMENDATION
 * via [AlertOrigin].
 */
class AlertEngine(
    context: Context,
    private val db: SelfTrackDatabaseHelper,
    private val notifier: AlertNotifier = AndroidAlertNotifier(context),
    private val familyDeviceIds: () -> List<String> = { emptyList() }
) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("self_track_alerts", Context.MODE_PRIVATE)

    private val lastEmittedMs = ConcurrentHashMap<String, Long>()
    private val repeatCounts = ConcurrentHashMap<String, Int>()
    private val highCpuSinceMs = ConcurrentHashMap<String, Long>()

    @Volatile private var lastCharging = false
    @Volatile private var lastBatteryLevel: Int = -1
    @Volatile private var lastBatteryHealthKey: String = ""

    // ---- settings ---------------------------------------------------------

    @Volatile var settings: AlertSettings = loadSettings(); private set

    fun updateSettings(transform: (AlertSettings) -> AlertSettings) {
        settings = transform(settings); persistSettings(settings)
    }

    // ---- in-app history ---------------------------------------------------

    fun history(limit: Int = 100): List<Map<String, String>> = runCatching { db.queryAlerts(limit) }.getOrDefault(emptyList())
    fun acknowledge(id: Long): Boolean = runCatching { db.acknowledgeAlert(id) }.getOrDefault(false)
    fun acknowledgeAll(): Int = runCatching { db.acknowledgeAllAlerts() }.getOrDefault(0)
    fun clearHistory(): Int = runCatching { db.clearAlerts() }.getOrDefault(0)
    fun resetCooldowns() { lastEmittedMs.clear(); repeatCounts.clear(); highCpuSinceMs.clear() }

    // ---- rule evaluation --------------------------------------------------

    /**
     * Evaluates battery conditions. `sessionStartMs` is the current battery
     * session start for once-per-session rules.
     */
    fun evaluateBattery(
        bat: BatteryPoint,
        sessionStartMs: Long,
        nowMs: Long,
        cfg: SelfTrackSettings,
        device: DeviceUsageSnapshot? = null
    ) {
        if (!settings.enabled) return
        val s = settings

        // CHARGING_STARTED (information) + once-per-session rules
        // (Read app-level settings too: charge target / overheat / low battery
        // thresholds come from SelfTrackSettings; alert rules use our AlertSettings.)
        val _cfg = cfg
        val chargingNow = bat.isCharging || bat.onExternalPower
        if (chargingNow && !lastCharging) {
            emit(AlertKind.CHARGING_STARTED, nowMs, title = "Charging started",
                body = "Battery is on external power.", origin = AlertOrigin.REAL_DEVICE_WARNING, dedupeKey = "charging_started_$sessionStartMs")
        }
        lastCharging = chargingNow

        if (cfg.chargeTargetAlertEnabled && bat.onExternalPower && bat.level >= s.chargeTargetPercent) {
            emit(AlertKind.CHARGE_TARGET_REACHED, nowMs, title = "Charge target reached (${bat.level}%)",
                body = "Battery reached ${s.chargeTargetPercent}%. Unplugging now helps preserve long-term Li-ion health.",
                origin = AlertOrigin.REAL_DEVICE_WARNING, dedupeKey = "charge_target_$sessionStartMs", cooldownOverrideMs = Long.MAX_VALUE)
        }

        // HEATING / SEVERE_THERMAL (real device warning)
        if (cfg.overheatAlertEnabled && bat.tempC >= s.overheatTempC) {
            emit(AlertKind.HEATING, nowMs, title = "Battery temperature high (${fmt1(bat.tempC)}°C)",
                body = "High temperature accelerates wear. Pause heavy apps or briefly unplug a fast charger.",
                origin = AlertOrigin.REAL_DEVICE_WARNING, deepLink = SystemActionType.BATTERY_SAVER_SETTINGS, dedupeKey = "heating")
        }
        if (bat.tempC >= s.criticalTempC) {
            emit(AlertKind.SEVERE_THERMAL, nowMs, title = "Severe thermal status (${fmt1(bat.tempC)}°C)",
                body = "Critical temperature; reduce load / stop charging immediately.", origin = AlertOrigin.REAL_DEVICE_WARNING, dedupeKey = "severe_thermal")
        }

        // LOW_BATTERY / critical
        if (cfg.lowBatteryAlertEnabled && !bat.onExternalPower && bat.level <= s.lowBatteryPercent) {
            emit(AlertKind.LOW_BATTERY, nowMs, title = "Battery low (${bat.level}%)",
                body = "Avoid deep discharge. Consider Battery Saver.", origin = AlertOrigin.REAL_DEVICE_WARNING, deepLink = SystemActionType.BATTERY_SAVER_SETTINGS, dedupeKey = "low_battery")
        }
        if (!bat.onExternalPower && bat.level <= s.criticalLowBatteryPercent) {
            emit(AlertKind.URGENT_DEVICE_CONDITION, nowMs, title = "Critical battery (${bat.level}%)",
                body = "Charge immediately.", origin = AlertOrigin.REAL_DEVICE_WARNING, deepLink = SystemActionType.BATTERY_SAVER_SETTINGS, dedupeKey = "critical_battery")
        }

        // RAPID_BATTERY_DRAIN (real observed delta; threshold custom)
        val prev = lastBatteryLevel
        if (prev >= 0 && !bat.onExternalPower && prev - bat.level >= 1) {
            // per-tick drain; sustained check would need history; mark PREDICTION when projecting.
            val drainPerMinute = (prev - bat.level).toFloat()
            if (drainPerMinute >= s.rapidDrainPercentPerMinute) {
                emit(AlertKind.RAPID_BATTERY_DRAIN, nowMs, title = "Rapid battery drain",
                    body = "Battery dropped ${prev - bat.level}% this interval.", origin = AlertOrigin.REAL_DEVICE_WARNING, dedupeKey = "rapid_drain")
            }
        }
        lastBatteryLevel = bat.level

        // BATTERY_HEALTH_CHANGED (notice)
        val healthKey = bat.healthLabel + "|" + bat.healthCode
        if (lastBatteryHealthKey.isNotEmpty() && healthKey != lastBatteryHealthKey) {
            emit(AlertKind.BATTERY_HEALTH_CHANGED, nowMs, title = "Battery health changed",
                body = "Battery health is now ${bat.healthLabel}.", origin = AlertOrigin.REAL_DEVICE_WARNING, dedupeKey = "battery_health")
        }
        lastBatteryHealthKey = healthKey
    }

    /** Network transport switches + unusual consumption. */
    fun evaluateNetwork(net: NetworkPoint, nowMs: Long, todayBytes: Long = 0L) {
        if (!settings.enabled) return
        val s = settings
        val key = when {
            net.wifiActive -> "wifi"; net.mobileActive -> "mobile"; net.ethernetActive -> "ethernet"; net.usbTetheringActive -> "usb"; net.vpnActive -> "vpn"; else -> "offline"
        }

        // NETWORK_SWITCHED (information): transport key changes
        val prevKey = lastNetworkKey
        if (prevKey != null && prevKey != key) {
            emit(AlertKind.NETWORK_SWITCHED, nowMs, title = "Network switched",
                body = "Now on $key.", origin = AlertOrigin.REAL_DEVICE_WARNING, deepLink = SystemActionType.WIFI_SETTINGS, dedupeKey = "network_switched")
        }
        lastNetworkKey = key

        // UNUSUAL_NETWORK_CONSUMPTION (warning)
        val speedMbps = (net.combinedBytesPerSec * 8f) / 1_000_000f
        if (speedMbps >= s.unusualNetworkMbps) {
            emit(AlertKind.UNUSUAL_NETWORK_CONSUMPTION, nowMs, title = "Unusual network consumption",
                body = "Sustained ~${fmt1(speedMbps)} Mbps.", origin = AlertOrigin.REAL_DEVICE_WARNING, deepLink = SystemActionType.MOBILE_DATA_SETTINGS, dedupeKey = "unusual_network")
        }
        // UNUSUALLY_HIGH_DATA_USAGE (notice)
        if (todayBytes >= s.unusuallyHighDataMbBytes) {
            emit(AlertKind.UNUSUALLY_HIGH_DATA_USAGE, nowMs, title = "Unusually high data usage today",
                body = formatBytes(todayBytes) + " used today.", origin = AlertOrigin.REAL_DEVICE_WARNING, deepLink = SystemActionType.MOBILE_DATA_SETTINGS, dedupeKey = "high_data_today")
        }
    }

    @Volatile private var lastNetworkKey: String? = null

    /** Storage conditions. */
    fun evaluateStorage(freeBytes: Long, totalBytes: Long, nowMs: Long) {
        if (!settings.enabled || totalBytes <= 0L) return
        val s = settings
        val freePct = (freeBytes.toDouble() / totalBytes.toDouble() * 100.0)
        val usedPct = 100.0 - freePct
        if (usedPct >= (100 - s.storageCriticalPercent)) {
            emit(AlertKind.CRITICAL_LOW_STORAGE, nowMs, title = "Critically low storage",
                body = freePct.toInt().toString() + "% free.", origin = AlertOrigin.REAL_DEVICE_WARNING, dedupeKey = "storage_critical")
        } else if (usedPct >= (100 - s.storageLowPercent)) {
            emit(AlertKind.STORAGE_LOW, nowMs, title = "Storage getting low",
                body = freePct.toInt().toString() + "% free.", origin = AlertOrigin.REAL_DEVICE_WARNING, dedupeKey = "storage_low")
        }
    }

    /** Sustained high CPU (warning). Honest no-op if CPU can't be read. */
    fun evaluateCpu(cpuUsedPercent: Float?, nowMs: Long) {
        if (!settings.enabled) return
        val s = settings
        if (cpuUsedPercent == null || cpuUsedPercent < 0f) { highCpuSinceMs.remove("cpu"); return }
        if (cpuUsedPercent >= s.sustainedHighCpuPercent) {
            val since = highCpuSinceMs.putIfAbsent("cpu", nowMs) ?: nowMs
            if ((nowMs - since) / 1000 >= s.sustainedHighCpuSeconds) {
                emit(AlertKind.SUSTAINED_HIGH_CPU, nowMs, title = "Sustained high CPU usage",
                    body = "CPU ~${cpuUsedPercent.toInt()}% for ${s.sustainedHighCpuSeconds}s+.", origin = AlertOrigin.REAL_DEVICE_WARNING, dedupeKey = "high_cpu")
            }
        } else {
            highCpuSinceMs.remove("cpu")
        }
    }

    fun speedTestFinished(description: String, nowMs: Long) =
        emit(AlertKind.SPEED_TEST_FINISHED, nowMs, title = "Speed test finished", body = description, origin = AlertOrigin.REAL_DEVICE_WARNING, dedupeKey = "speed_test")

    // ---- emission: dedup + cooldown + repeat + quiet hours ----------------

    fun emit(
        kind: AlertKind,
        nowMs: Long,
        title: String,
        body: String,
        origin: AlertOrigin,
        deepLink: SystemActionType? = kind.deepLink,
        dedupeKey: String = kind.name,
        cooldownOverrideMs: Long? = null
    ) {
        val s = settings
        if (!s.enabled) return
        val catEnabled = when (kind.category) {
            AlertCategory.INFORMATION -> s.notifyInformation
            AlertCategory.NOTICE -> s.notifyNotice
            AlertCategory.WARNING -> s.notifyWarning
            AlertCategory.CRITICAL -> s.notifyCritical
        }
        if (!catEnabled) return

        // duplicate suppression + cooldown + repeat
        val cooldownMs = cooldownOverrideMs ?: (s.cooldownMinutes.toLong() * 60_000L)
        val last = lastEmittedMs[dedupeKey]
        val repeatMs = s.repeatMinutes.toLong() * 60_000L
        if (last != null) {
            val since = nowMs - last
            if (since < cooldownMs) return
            if (repeatMs > 0 && since < repeatMs) return
        }
        val repeat = repeatCounts.merge(dedupeKey, 1, Int::plus) ?: 1

        lastEmittedMs[dedupeKey] = nowMs

        val alert = Alert(
            tsMs = nowMs, kind = kind, title = title, body = body, origin = origin,
            deepLink = deepLink, dedupeKey = dedupeKey, repeatCount = repeat - 1
        )

        // always record in-app history
        runCatching {
            db.insertAlert(
                tsMs = nowMs, severity = kind.category.name, title = title, body = body,
                category = kind.label, kind = kind.name, origin = origin.name,
                deepLink = deepLink?.name, dedupeKey = dedupeKey
            )
        }

        // system notification unless quiet hours
        if (!isQuiet(nowMs, s)) {
            runCatching { notifier.post(alert) }
            if (s.familyNotificationsEnabled) {
                familyDeviceIds().forEach { id -> runCatching { notifier.postFamily(alert, id) } }
            }
        }
    }

    fun isQuiet(nowMs: Long, s: AlertSettings = settings): Boolean {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return s.quietHours.isQuiet(minuteOfDay)
    }

    // ---- persistence ------------------------------------------------------

    private fun loadSettings(): AlertSettings {
        val p = prefs
        return AlertSettings(
            enabled = p.getBoolean(K_ENABLED, true),
            notifyInformation = p.getBoolean(K_INFO, true),
            notifyNotice = p.getBoolean(K_NOTICE, true),
            notifyWarning = p.getBoolean(K_WARNING, true),
            notifyCritical = p.getBoolean(K_CRITICAL, true),
            chargeTargetPercent = p.getInt(K_CHARGE_TARGET, 85),
            overheatTempC = p.getFloat(K_OVERHEAT, 41f),
            criticalTempC = p.getFloat(K_CRITICAL_TEMP, 50f),
            lowBatteryPercent = p.getInt(K_LOW_BAT, 15),
            criticalLowBatteryPercent = p.getInt(K_CRIT_BAT, 5),
            storageLowPercent = p.getInt(K_STORAGE_LOW, 15),
            storageCriticalPercent = p.getInt(K_STORAGE_CRIT, 5),
            sustainedHighCpuPercent = p.getInt(K_CPU_PCT, 85),
            sustainedHighCpuSeconds = p.getInt(K_CPU_SEC, 30),
            rapidDrainPercentPerMinute = p.getFloat(K_DRAIN, 5f),
            unusualNetworkMbps = p.getFloat(K_NET_MBPS, 100f),
            unusuallyHighDataMbBytes = p.getLong(K_DATA_BYTES, 500L * 1024L * 1024L),
            cooldownMinutes = p.getInt(K_COOLDOWN, 30),
            repeatMinutes = p.getInt(K_REPEAT, 0),
            quietHours = QuietHours(p.getBoolean(K_QH_ENABLED, false), p.getInt(K_QH_START, 22 * 60), p.getInt(K_QH_END, 7 * 60)),
            familyNotificationsEnabled = p.getBoolean(K_FAMILY, false)
        )
    }

    private fun persistSettings(s: AlertSettings) {
        prefs.edit()
            .putBoolean(K_ENABLED, s.enabled).putBoolean(K_INFO, s.notifyInformation).putBoolean(K_NOTICE, s.notifyNotice)
            .putBoolean(K_WARNING, s.notifyWarning).putBoolean(K_CRITICAL, s.notifyCritical)
            .putInt(K_CHARGE_TARGET, s.chargeTargetPercent).putFloat(K_OVERHEAT, s.overheatTempC).putFloat(K_CRITICAL_TEMP, s.criticalTempC)
            .putInt(K_LOW_BAT, s.lowBatteryPercent).putInt(K_CRIT_BAT, s.criticalLowBatteryPercent)
            .putInt(K_STORAGE_LOW, s.storageLowPercent).putInt(K_STORAGE_CRIT, s.storageCriticalPercent)
            .putInt(K_CPU_PCT, s.sustainedHighCpuPercent).putInt(K_CPU_SEC, s.sustainedHighCpuSeconds)
            .putFloat(K_DRAIN, s.rapidDrainPercentPerMinute).putFloat(K_NET_MBPS, s.unusualNetworkMbps).putLong(K_DATA_BYTES, s.unusuallyHighDataMbBytes)
            .putInt(K_COOLDOWN, s.cooldownMinutes).putInt(K_REPEAT, s.repeatMinutes)
            .putBoolean(K_QH_ENABLED, s.quietHours.enabled).putInt(K_QH_START, s.quietHours.startMinuteOfDay).putInt(K_QH_END, s.quietHours.endMinuteOfDay)
            .putBoolean(K_FAMILY, s.familyNotificationsEnabled).apply()
    }

    private fun fmt1(v: Float) = String.format(java.util.Locale.US, "%.1f", v)
    private fun formatBytes(b: Long): String {
        val x = b.coerceAtLeast(0)
        return when {
            x < 1024 -> "$x B"; x < 1024 * 1024 -> "%.1f KB".format(x / 1024.0)
            x < 1024L * 1024 * 1024 -> "%.1f MB".format(x / (1024.0 * 1024.0))
            else -> "%.2f GB".format(x / (1024.0 * 1024.0 * 1024.0))
        }
    }

    companion object {
        private const val K_ENABLED = "a_enabled"; private const val K_INFO = "a_info"; private const val K_NOTICE = "a_notice"
        private const val K_WARNING = "a_warning"; private const val K_CRITICAL = "a_critical"
        private const val K_CHARGE_TARGET = "a_charge_target"; private const val K_OVERHEAT = "a_overheat"; private const val K_CRITICAL_TEMP = "a_crit_temp"
        private const val K_LOW_BAT = "a_low_bat"; private const val K_CRIT_BAT = "a_crit_bat"
        private const val K_STORAGE_LOW = "a_storage_low"; private const val K_STORAGE_CRIT = "a_storage_crit"
        private const val K_CPU_PCT = "a_cpu_pct"; private const val K_CPU_SEC = "a_cpu_sec"; private const val K_DRAIN = "a_drain"
        private const val K_NET_MBPS = "a_net_mbps"; private const val K_DATA_BYTES = "a_data_bytes"
        private const val K_COOLDOWN = "a_cooldown"; private const val K_REPEAT = "a_repeat"
        private const val K_QH_ENABLED = "a_qh_enabled"; private const val K_QH_START = "a_qh_start"; private const val K_QH_END = "a_qh_end"
        private const val K_FAMILY = "a_family"
    }
}
