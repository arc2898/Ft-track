package com.arc2898.selftrack.alerts

import com.arc2898.selftrack.model.SystemActionType

/** Alert severity/category. Blue / neutral / amber / red. */
enum class AlertCategory(val label: String, val colorHex: Long, val channelId: String) {
    INFORMATION("Information", 0xFF2196F3L, "self_track_alerts_info"),
    NOTICE("Notice", 0xFF9E9E9EL, "self_track_alerts_notice"),
    WARNING("Warning", 0xFFFFC107L, "self_track_alerts_warning"),
    CRITICAL("Critical", 0xFFF44336L, "self_track_alerts_critical")
}

/** What generated the alert. */
enum class AlertOrigin(val label: String) {
    /** A real, observed device condition (not a guess). */
    REAL_DEVICE_WARNING("Device warning"),
    /** A predicted/forecast condition (e.g. estimated time-to-full, projected drain). */
    PREDICTION("Prediction"),
    /** A recommendation/suggestion, not an urgent device problem. */
    RECOMMENDATION("Recommendation")
}

/** Concrete alert kinds and their category + deep-link target. */
enum class AlertKind(val category: AlertCategory, val label: String, val deepLink: SystemActionType?) {
    // Information (blue)
    NETWORK_SWITCHED(AlertCategory.INFORMATION, "Network switched", SystemActionType.WIFI_SETTINGS),
    SPEED_TEST_FINISHED(AlertCategory.INFORMATION, "Speed test finished", null),
    CHARGING_STARTED(AlertCategory.INFORMATION, "Charging started", SystemActionType.BATTERY_OPTIMIZATION_SETTINGS),
    CHARGE_TARGET_REACHED(AlertCategory.INFORMATION, "Charge target reached", SystemActionType.BATTERY_SAVER_SETTINGS),

    // Notice (neutral)
    STORAGE_LOW(AlertCategory.NOTICE, "Storage getting low", null),
    UNUSUALLY_HIGH_DATA_USAGE(AlertCategory.NOTICE, "Unusually high data usage", SystemActionType.MOBILE_DATA_SETTINGS),
    BATTERY_HEALTH_CHANGED(AlertCategory.NOTICE, "Battery health changed", SystemActionType.BATTERY_SAVER_SETTINGS),
    LOW_BATTERY(AlertCategory.NOTICE, "Battery low", SystemActionType.BATTERY_SAVER_SETTINGS),

    // Warning (amber)
    SUSTAINED_HIGH_CPU(AlertCategory.WARNING, "Sustained high CPU usage", null),
    HEATING(AlertCategory.WARNING, "Device heating", null),
    RAPID_BATTERY_DRAIN(AlertCategory.WARNING, "Rapid battery drain", SystemActionType.BATTERY_SAVER_SETTINGS),
    UNUSUAL_NETWORK_CONSUMPTION(AlertCategory.WARNING, "Unusual network consumption", SystemActionType.MOBILE_DATA_SETTINGS),

    // Critical (red)
    SEVERE_THERMAL(AlertCategory.CRITICAL, "Severe thermal status", null),
    CRITICAL_LOW_STORAGE(AlertCategory.CRITICAL, "Critically low storage", null),
    URGENT_DEVICE_CONDITION(AlertCategory.CRITICAL, "Urgent device condition", null)
}

/** A single alert. */
data class Alert(
    val id: Long = 0L,
    val tsMs: Long = System.currentTimeMillis(),
    val kind: AlertKind,
    val title: String,
    val body: String = "",
    val origin: AlertOrigin = AlertOrigin.REAL_DEVICE_WARNING,
    val acknowledged: Boolean = false,
    val deepLink: SystemActionType? = kind.deepLink,
    val dedupeKey: String = kind.name,
    val repeatCount: Int = 0,
    val familyDevice: String? = null
) {
    val category: AlertCategory get() = kind.category
}

/** User-configurable quiet hours (notifications suppressed; in-app still recorded). */
data class QuietHours(
    val enabled: Boolean = false,
    val startMinuteOfDay: Int = 22 * 60, // 22:00
    val endMinuteOfDay: Int = 7 * 60     // 07:00
) {
    fun isQuiet(minuteOfDay: Int): Boolean {
        if (!enabled) return false
        return if (startMinuteOfDay <= endMinuteOfDay) {
            minuteOfDay in startMinuteOfDay until endMinuteOfDay
        } else {
            // spans midnight
            minuteOfDay >= startMinuteOfDay || minuteOfDay < endMinuteOfDay
        }
    }
}

/** Custom thresholds + delivery options. */
data class AlertSettings(
    val enabled: Boolean = true,
    val notifyInformation: Boolean = true,
    val notifyNotice: Boolean = true,
    val notifyWarning: Boolean = true,
    val notifyCritical: Boolean = true,

    // custom thresholds
    val chargeTargetPercent: Int = 85,
    val overheatTempC: Float = 41f,
    val criticalTempC: Float = 50f,
    val lowBatteryPercent: Int = 15,
    val criticalLowBatteryPercent: Int = 5,
    val storageLowPercent: Int = 15,
    val storageCriticalPercent: Int = 5,
    val sustainedHighCpuPercent: Int = 85,
    val sustainedHighCpuSeconds: Int = 30,
    val rapidDrainPercentPerMinute: Float = 5f,
    val unusualNetworkMbps: Float = 100f,
    val unusuallyHighDataMbBytes: Long = 500L * 1024L * 1024L,

    // cooldown & repeat
    val cooldownMinutes: Int = 30,
    val repeatMinutes: Int = 0, // 0 = don't repeat while condition persists

    // quiet hours
    val quietHours: QuietHours = QuietHours(),

    // optional family-device notifications
    val familyNotificationsEnabled: Boolean = false
)

/** Sink for system notifications; separate from in-app alert history. */
interface AlertNotifier {
    fun post(alert: Alert)
    fun postFamily(alert: Alert, deviceId: String) {}
    fun cancel(id: Long) {}
}
