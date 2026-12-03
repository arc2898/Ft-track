package com.arc2898.selftrack.model

import android.os.BatteryManager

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

/**
 * The four distinct battery states Android reports via `BatteryManager.EXTRA_STATUS`,
 * plus [UNKNOWN] for drivers that do not report one.
 *
 * These are deliberately kept apart: "plugged in", "actively accepting charge" and
 * "full" are different things, and conflating them is what previously made charge
 * sessions split at 100% and made the UI claim "Charging" while the OS said
 * "Not Charging".
 */
enum class ChargeState(val label: String) {
    /** Current is flowing into the cell. */
    CHARGING("Charging"),

    /** The OS reports the cell is full. */
    FULL("Full"),

    /** Connected to a power source but not drawing charge (paused, throttled, or complete). */
    NOT_CHARGING("Not Charging"),

    /** Running on the cell. */
    DISCHARGING("Draining"),

    /** The driver did not report a usable status. */
    UNKNOWN("Unknown");

    companion object {
        /** Maps a raw `BatteryManager.BATTERY_STATUS_*` value onto a [ChargeState]. */
        fun fromBatteryManagerStatus(status: Int): ChargeState = when (status) {
            BatteryManager.BATTERY_STATUS_CHARGING -> CHARGING
            // NB: in AOSP these are 3 = DISCHARGING and 4 = NOT_CHARGING — the
            // order is easy to get backwards, so the framework constants are
            // matched rather than raw numbers.
            BatteryManager.BATTERY_STATUS_DISCHARGING -> DISCHARGING
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> NOT_CHARGING
            BatteryManager.BATTERY_STATUS_FULL -> FULL
            else -> UNKNOWN
        }
    }
}

enum class BatteryHealthGrade(val label: String) {
    EXCELLENT("Excellent"),
    GOOD("Good"),
    FAIR("Fair"),
    POOR("Attention Needed")
}

/**
 * One synchronised battery sample.
 *
 * [chargeState] carries the OS status verbatim; [isCharging], [isPlugged],
 * [onExternalPower] and [statusText] are all derived from it so the UI, the
 * charge-session state machine and the health report can each ask for the
 * precise question they actually have.
 */
data class BatteryPoint(
    val timestampMs: Long = System.currentTimeMillis(),
    val level: Int = 0,
    val chargeState: ChargeState = ChargeState.UNKNOWN,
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
) {
    /** The device is connected to a power source of some kind. */
    val isPlugged: Boolean get() = plugType != PlugType.NONE

    /** Current is actually flowing into the cell right now. */
    val isCharging: Boolean get() = chargeState == ChargeState.CHARGING

    /**
     * The cell is connected to external power — charging, full, or paused while
     * still plugged in. This is what a charge/drain *session* should key on, so a
     * session does not split just because the OS stops drawing current at 80%.
     */
    val onExternalPower: Boolean get() = isPlugged || chargeState == ChargeState.FULL

    val statusText: String get() = chargeState.label
}

/**
 * A contiguous run of time on one power source.
 *
 * [isCharging] records whether the device was on external power for the whole
 * session (see [BatteryPoint.onExternalPower]), not whether current was actively
 * flowing at every instant.
 */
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
    val score: Int = 92,
    val grade: BatteryHealthGrade = BatteryHealthGrade.EXCELLENT,
    val estimatedCapacityMah: Int = 0,
    val designCapacityMah: Int = 4500,
    val capacityRetentionPercent: Int = 100,
    val ratePercentPerHour: Float = 0f,
    val estimatedTimeRemainingMs: Long = -1L,
    val thermalStressMinutesToday: Int = 0,
    val fastChargeMinutesToday: Int = 0,
    val deepDischargeEventsToday: Int = 0,
    val diagnosticChecks: List<DiagnosticCheck> = emptyList(),
    val recommendations: List<OptimizationAction> = emptyList()
)

/**
 * Explicit network transport lifecycle state. Wi-Fi usage is only reported
 * while the Wi-Fi transport is [CONNECTED]; while it is disconnected the
 * counters belong to cellular / VPN / other transports and no Wi-Fi usage is
 * fabricated from them.
 */
enum class NetworkTransportState(val label: String) {
    CONNECTED("Connected"),
    DISCONNECTED("Disconnected"),
    UNAVAILABLE("Unavailable"),
    UNKNOWN("Unknown")
}

/** Kind of network laboratory measurement. */
enum class NetworkLabTestKind(val label: String) {
    DOWNLOAD("Download"),
    UPLOAD("Upload"),
    PING("Ping"),
    JITTER("Jitter"),
    PACKET_LOSS("Packet Loss"),
    SIGNAL("Signal");

    companion object {
        fun fromToken(token: String?): NetworkLabTestKind? =
            entries.firstOrNull { it.name.equals(token, ignoreCase = true) }
    }
}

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
    val vpnActive: Boolean = false,
    val wifiState: NetworkTransportState = NetworkTransportState.DISCONNECTED,
    val mobileState: NetworkTransportState = NetworkTransportState.DISCONNECTED,
    /** Ethernet transport currently connected. */
    val ethernetActive: Boolean = false,
    /** USB tethering transport currently active. */
    val usbTetheringActive: Boolean = false,
    /** Hotspot/tethering state; UNKNOWN when the platform can't report it. */
    val hotspotState: NetworkTransportState = NetworkTransportState.UNKNOWN
) {
    val wifiTotalBytesPerSec: Long get() = wifiRxBytesPerSec + wifiTxBytesPerSec
    val mobileTotalBytesPerSec: Long get() = mobileRxBytesPerSec + mobileTxBytesPerSec
    val combinedBytesPerSec: Long get() = wifiTotalBytesPerSec + mobileTotalBytesPerSec
}

/**
 * One recorded network laboratory test. Results are kept locally so users can
 * compare network conditions over time; nothing is uploaded.
 */
data class NetworkLabResult(
    val id: Long = 0L,
    val kind: NetworkLabTestKind = NetworkLabTestKind.DOWNLOAD,
    val server: String = "",
    val startedAtMs: Long = System.currentTimeMillis(),
    val durationMs: Long = 0L,
    val txMbps: Float = 0f,
    val rxMbps: Float = 0f,
    val pingMs: Float = 0f,
    val jitterMs: Float = 0f,
    val packetLossPct: Float = 0f,
    val signalStrengthDbm: Int = -127,
    val networkType: String = "Unknown",
    val estimatedDataBytes: Long = 0L,
    /** False when the measurement itself was unsupported/not possible (e.g. no `ping` on the device, no network). */
    val measured: Boolean = true
) {
    /** Estimated transfer size implied by the measured rate and the test window. */
    fun estimateDataBytes(rxMbps: Float, txMbps: Float, durationMs: Long): Long =
        (((rxMbps + txMbps) * 1_000_000f / 8f) * durationMs / 1000f).toLong()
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
    val mobileBytes: Long,
    /** Per-app foreground/background split where NetworkStatsManager exposes it. */
    val wifiForegroundBytes: Long = 0L,
    val wifiBackgroundBytes: Long = 0L,
    val mobileForegroundBytes: Long = 0L,
    val mobileBackgroundBytes: Long = 0L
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
    val totalWifiRxBytes: Long = 0L,
    val totalWifiTxBytes: Long = 0L,
    val totalMobileRxBytes: Long = 0L,
    val totalMobileTxBytes: Long = 0L,
    val appUsageList: List<AppUsageItem> = emptyList(),
    val deviceUsage: DeviceUsageSnapshot = DeviceUsageSnapshot(),
    val settings: SelfTrackSettings = SelfTrackSettings(),
    val permissions: PermissionStatus = PermissionStatus(),
    val selectedBatteryRange: TimeRange = TimeRange.LIVE_1S,
    val selectedNetworkTimeRange: TimeRange = TimeRange.LIVE_1S,
    val selectedNetworkBreakdownRange: NetworkRange = NetworkRange.TODAY,
    val optimizerSummaryMessage: String? = null,

    /** Most recent user-initiated network laboratory result. */
    val networkLabLastResult: NetworkLabResult? = null,

    /** Most recent network laboratory results, most recent first. */
    val networkLabResults: List<NetworkLabResult> = emptyList(),

    /** True while a user-initiated network laboratory test is currently running. */
    val networkLabRunning: Boolean = false,

    /**
     * Set when the foreground service could not be started. Monitoring must never be
     * presented as active in that case, so the engine records the failure here instead
     * of quietly running in the background without a foreground service.
     */
    val monitoringError: String? = null
)
