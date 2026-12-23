package com.arc2898.selftrack.model

enum class TimeRange(val label: String) {
    LIVE_1S("Live 1s"),
    ONE_HOUR("1H"),
    TWENTY_FOUR_HOURS("24H"),
    SEVEN_DAYS("7D")
}

enum class NetworkRange(val label: String) {
    TODAY("Today"),
    SEVEN_DAYS("7 Days"),
    ALL_TIME("All Time")
}

enum class PlugType(val label: String) {
    NONE("On Battery"),
    AC("AC Fast"),
    USB("USB"),
    WIRELESS("Wireless"),
    DOCK("Dock"),
    OTHER("Plugged")
}

enum class BatteryHealthGrade(val label: String) {
    UNKNOWN("Collecting"),
    EXCELLENT("Excellent"),
    GOOD("Good"),
    FAIR("Fair"),
    POOR("Attention Needed")
}

data class BatteryPoint(
    val timestampMs: Long = System.currentTimeMillis(),
    val level: Int = 0,
    val isCharging: Boolean = false,
    val statusText: String = "Discharging",
    val plugType: PlugType = PlugType.NONE,
    val currentMa: Float = 0f,
    val voltageMv: Int = 0,
    val powerWatts: Float = 0f,
    val tempC: Float = 0f,
    val healthLabel: String = "Good",
    val healthCode: Int = 2,
    val chargeCounterMah: Float = 0f,
    val technology: String = "Li-ion",
    val osChargeTimeRemainingMs: Long = -1L
)

data class BatterySession(
    val id: Long = 0L,
    val isCharging: Boolean,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val startLevel: Int,
    val endLevel: Int,
    val avgPowerWatts: Float,
    val peakTempC: Float,
    val minTempC: Float,
    val plugType: PlugType,
    val screenOnDuringSessionMs: Long,
    val sampleCount: Int = 1
) {
    val deltaPercent: Int get() = endLevel - startLevel
    val durationMs: Long get() = (endTimeMs - startTimeMs).coerceAtLeast(0L)
}

data class OptimizationAction(
    val id: String,
    val title: String,
    val subtitle: String,
    val severity: ActionSeverity,
    val actionType: SystemActionType
)

enum class ActionSeverity { INFO, SUGGESTION, WARNING }

enum class SystemActionType {
    BATTERY_SAVER_SETTINGS,
    BATTERY_OPTIMIZATION_SETTINGS,
    DISPLAY_SETTINGS,
    WIFI_SETTINGS,
    MOBILE_DATA_SETTINGS,
    LOCATION_SETTINGS,
    USAGE_ACCESS_SETTINGS,
    IGNORE_BATTERY_OPT,
    ENABLE_CHARGE_LIMIT
}

data class DiagnosticCheck(
    val title: String,
    val detail: String,
    val isOptimal: Boolean
)

data class BatteryHealthReport(
    val score: Int = 0,
    val grade: BatteryHealthGrade = BatteryHealthGrade.UNKNOWN,
    val estimatedCapacityMah: Int = 0,
    val designCapacityMah: Int = 4500,
    val capacityRetentionPercent: Int = -1,
    val ratePercentPerHour: Float = 0f,
    val estimatedTimeRemainingMs: Long = -1L,
    val thermalStressMinutesToday: Int = 0,
    val fastChargeMinutesToday: Int = 0,
    val deepDischargeEventsToday: Int = 0,
    val diagnosticChecks: List<DiagnosticCheck> = emptyList(),
    val recommendations: List<OptimizationAction> = emptyList()
)

data class NetworkPoint(
    val timestampMs: Long = System.currentTimeMillis(),
    val wifiRxBytesPerSec: Long = 0L,
    val wifiTxBytesPerSec: Long = 0L,
    val mobileRxBytesPerSec: Long = 0L,
    val mobileTxBytesPerSec: Long = 0L,
    val wifiActive: Boolean = false,
    val mobileActive: Boolean = false,
    val wifiSsid: String = "Disconnected",
    val wifiLinkSpeedMbps: Int = 0,
    val wifiRssiDbm: Int = -127,
    val mobileSimLabel: String = "No SIM",
    val mobileNetworkType: String = "Offline",
    val vpnActive: Boolean = false
) {
    val wifiTotalBytesPerSec: Long get() = wifiRxBytesPerSec + wifiTxBytesPerSec
    val mobileTotalBytesPerSec: Long get() = mobileRxBytesPerSec + mobileTxBytesPerSec
    val combinedBytesPerSec: Long get() = wifiTotalBytesPerSec + mobileTotalBytesPerSec
}

data class WifiNetworkUsage(
    val ssidKey: String,
    val displayName: String,
    val bssid: String,
    val rxBytes: Long,
    val txBytes: Long,
    val activeSeconds: Long,
    val peakRxBytesPerSec: Long,
    val peakTxBytesPerSec: Long,
    val lastSeenMs: Long,
    val isCurrentlyActive: Boolean = false
) {
    val totalBytes: Long get() = rxBytes + txBytes
}

data class SimNetworkUsage(
    val simKey: String,
    val subscriptionId: Int,
    val slotIndex: Int,
    val displayName: String,
    val carrierName: String,
    val networkTypeLabel: String,
    val rxBytes: Long,
    val txBytes: Long,
    val activeSeconds: Long,
    val peakRxBytesPerSec: Long,
    val peakTxBytesPerSec: Long,
    val lastSeenMs: Long,
    val isCurrentlyActive: Boolean = false
) {
    val totalBytes: Long get() = rxBytes + txBytes
}

data class AppUsageItem(
    val packageName: String,
    val appName: String,
    val foregroundTimeMs: Long,
    val wifiBytes: Long,
    val mobileBytes: Long
) {
    val totalNetworkBytes: Long get() = wifiBytes + mobileBytes
}

data class DeviceUsageSnapshot(
    val timestampMs: Long = System.currentTimeMillis(),
    val screenOn: Boolean = true,
    val screenOnTodayMs: Long = 0L,
    val screenOffTodayMs: Long = 0L,
    val unlocksToday: Int = 0,
    val currentScreenSessionMs: Long = 0L,
    val ramUsedMb: Long = 0L,
    val ramTotalMb: Long = 1L,
    val storageUsedGb: Float = 0f,
    val storageTotalGb: Float = 1f,
    val uptimeMs: Long = 0L,
    val elapsedRealtimeMs: Long = 0L,
    val deepSleepPercent: Int = 0,
    val isPowerSaveMode: Boolean = false
)

data class StorageStats(
    val totalBytes: Long = 0L,
    val freeBytes: Long = 0L,
    val usedBytes: Long = 0L,
    val systemBytes: Long = 0L,
    val appDataBytes: Long = 0L,
    val usedPercent: Int = 0
)

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark")
}

enum class AccentPreset(val label: String, val hex: Long) {
    CYAN("Cyan", 0xFF06B6D4),
    OCEAN("Ocean", 0xFF0284C7),
    EMERALD("Emerald", 0xFF10B981),
    VIOLET("Violet", 0xFF8B5CF6),
    AMBER("Amber", 0xFFF59E0B),
    ROSE("Rose", 0xFFF43F5E)
}

data class SelfTrackSettings(
    val monitoringEnabled: Boolean = true,
    val startOnBoot: Boolean = true,
    val showSpeedInNotification: Boolean = true,
    val notifyShowTemp: Boolean = true,
    val notifyShowStorage: Boolean = true,
    val notifyShowDataToday: Boolean = true,
    val notifyShowRadioType: Boolean = true,
    val chargeTargetAlertEnabled: Boolean = true,
    val chargeTargetPercent: Int = 85,
    val overheatAlertEnabled: Boolean = true,
    val overheatTempC: Float = 41f,
    val lowBatteryAlertEnabled: Boolean = true,
    val lowBatteryPercent: Int = 15,
    val designBatteryMah: Int = 4500,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val accentPreset: AccentPreset = AccentPreset.OCEAN
)

data class PermissionStatus(
    val notificationsGranted: Boolean = false,
    val fineLocationGranted: Boolean = false,
    val phoneStateGranted: Boolean = false,
    val usageAccessGranted: Boolean = false,
    val ignoringBatteryOptimizations: Boolean = false,
    val locationServicesEnabled: Boolean = false
)

data class TelemetryUiState(
    val isMonitoring: Boolean = false,
    val tickCount: Long = 0L,
    val lastUpdateMs: Long = System.currentTimeMillis(),
    val battery: BatteryPoint = BatteryPoint(),
    val batteryHealth: BatteryHealthReport = BatteryHealthReport(),
    val liveBatterySeries: List<BatteryPoint> = emptyList(),
    val historyBatterySeries: List<BatteryPoint> = emptyList(),
    val batterySessions: List<BatterySession> = emptyList(),
    val network: NetworkPoint = NetworkPoint(),
    val liveNetworkSeries: List<NetworkPoint> = emptyList(),
    val historyNetworkSeries: List<NetworkPoint> = emptyList(),
    val wifiUsageList: List<WifiNetworkUsage> = emptyList(),
    val simUsageList: List<SimNetworkUsage> = emptyList(),
    val tetheringUsageBytes: Long = 0L,
    val tetheringUsageAvailable: Boolean = false,
    val tetheringNetworkIdentifier: String = "Android UID_TETHERING (aggregate)",
    val totalWifiRxBytes: Long = 0L,
    val totalWifiTxBytes: Long = 0L,
    val totalMobileRxBytes: Long = 0L,
    val totalMobileTxBytes: Long = 0L,
    val appUsageList: List<AppUsageItem> = emptyList(),
    val deviceUsage: DeviceUsageSnapshot = DeviceUsageSnapshot(),
    val storage: StorageStats = StorageStats(),
    val settings: SelfTrackSettings = SelfTrackSettings(),
    val permissions: PermissionStatus = PermissionStatus(),
    val selectedBatteryRange: TimeRange = TimeRange.LIVE_1S,
    val selectedNetworkTimeRange: TimeRange = TimeRange.LIVE_1S,
    val selectedNetworkBreakdownRange: NetworkRange = NetworkRange.TODAY,
    val optimizerSummaryMessage: String? = null
)
