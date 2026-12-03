package com.arc2898.selftrack.monitor

import android.Manifest
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.TrafficStats
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.Process
import android.os.StatFs
import android.os.SystemClock
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.arc2898.selftrack.model.AppUsageItem
import com.arc2898.selftrack.model.BatteryPoint
import com.arc2898.selftrack.model.ChargeState
import com.arc2898.selftrack.model.NetworkTransportState
import com.arc2898.selftrack.model.PermissionStatus
import com.arc2898.selftrack.model.PlugType
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

object PermissionChecker {
    fun check(context: Context): PermissionStatus {
        val notificationsGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        val fineLocationGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val phoneStateGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED

        val usageAccessGranted = hasUsageStatsPermission(context)

        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val ignoringBatteryOptimizations =
            powerManager?.isIgnoringBatteryOptimizations(context.packageName) ?: false

        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val locationEnabled = locationManager?.let { LocationManagerCompat.isLocationEnabled(it) } ?: false

        return PermissionStatus(
            notificationsGranted = notificationsGranted,
            fineLocationGranted = fineLocationGranted,
            phoneStateGranted = phoneStateGranted,
            usageAccessGranted = usageAccessGranted,
            ignoringBatteryOptimizations = ignoringBatteryOptimizations,
            locationServicesEnabled = locationEnabled
        )
    }

    private fun hasUsageStatsPermission(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }
}

class BatteryCollector(private val context: Context) {
    private val batteryManager =
        context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager

    fun readSnapshot(intentOverride: Intent? = null, nowMs: Long = System.currentTimeMillis()): BatteryPoint {
        val intent = intentOverride ?: context.registerReceiver(
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        )

        val rawLevel = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val rawScale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val level = if (rawLevel >= 0 && rawScale > 0) {
            ((rawLevel * 100f) / rawScale).toInt().coerceIn(0, 100)
        } else {
            batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                ?.coerceIn(0, 100) ?: 0
        }

        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
            ?: BatteryManager.BATTERY_STATUS_UNKNOWN
        val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0

        // Kept as four distinct states instead of collapsing everything into one boolean:
        // "full", "not charging but plugged in", "charging" and "on battery" behave
        // differently for session boundaries, alerts and current sign.
        val chargeState = ChargeState.fromBatteryManagerStatus(status)

        val plugType = when (plugged) {
            BatteryManager.BATTERY_PLUGGED_AC -> PlugType.AC
            BatteryManager.BATTERY_PLUGGED_USB -> PlugType.USB
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> PlugType.WIRELESS
            BatteryManager.BATTERY_PLUGGED_DOCK -> PlugType.DOCK
            0 -> PlugType.NONE
            else -> PlugType.OTHER
        }

        val voltageMv = (intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0).let {
            if (it in 1..20) it * 1000 else it // Handle rare OEMs reporting Volts instead of mV
        }
        val tempTenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val tempC = tempTenths / 10f

        val healthCode = intent?.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_GOOD)
            ?: BatteryManager.BATTERY_HEALTH_GOOD
        val healthLabel = when (healthCode) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheat"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over Voltage"
            BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
            BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "Failure"
            else -> "Unknown"
        }

        val technology = intent?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY) ?: "Li-ion"

        val rawCurrent = batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: 0
        val currentMa = normalizeCurrentMa(rawCurrent, chargeState, plugType)
        val powerWatts = if (voltageMv > 0) (voltageMv / 1000f) * (currentMa / 1000f) else 0f

        val rawChargeCounter =
            batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER) ?: 0
        val chargeCounterMah = if (rawChargeCounter > 0 && rawChargeCounter != Int.MIN_VALUE) {
            if (rawChargeCounter > 20_000) rawChargeCounter / 1000f else rawChargeCounter.toFloat()
        } else {
            0f
        }

        // The OS only estimates a time-to-full while the cell is actually connected
        // to a power source, including the "full"/"paused but plugged in" states.
        val onExternalPower = plugType != PlugType.NONE || chargeState == ChargeState.FULL
        val osChargeRemainingMs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && onExternalPower) {
            batteryManager?.computeChargeTimeRemaining() ?: -1L
        } else {
            -1L
        }

        return BatteryPoint(
            timestampMs = nowMs,
            level = level,
            chargeState = chargeState,
            plugType = plugType,
            currentMa = currentMa,
            voltageMv = voltageMv,
            powerWatts = powerWatts,
            tempC = tempC,
            healthLabel = healthLabel,
            healthCode = healthCode,
            chargeCounterMah = chargeCounterMah,
            technology = technology,
            osChargeTimeRemainingMs = osChargeRemainingMs
        )
    }

    /**
     * Normalises the raw `BATTERY_PROPERTY_CURRENT_NOW` reading to milliamps with the
     * sign the caller expects: positive into the cell, negative out of it.
     *
     * The magnitude heuristic mirrors the OEM convention (values above 25000 are
     * microamps, at or below it are already milliamps); the *sign* is taken from the
     * charge state rather than from a single "isCharging" boolean so a device sitting
     * full on a charger is not reported as discharging.
     */
    internal fun normalizeCurrentMa(raw: Int, chargeState: ChargeState, plugType: PlugType): Float {
        if (raw == 0 || raw == Int.MIN_VALUE) return 0f
        val magnitudeMa = if (abs(raw) > 25_000) abs(raw) / 1000f else abs(raw).toFloat()
        val plugged = plugType != PlugType.NONE
        val intoCell = when (chargeState) {
            ChargeState.CHARGING -> true
            // Trickle / maintenance current while still connected.
            ChargeState.FULL, ChargeState.NOT_CHARGING -> plugged
            ChargeState.DISCHARGING -> false
            ChargeState.UNKNOWN -> plugged
        }
        return if (intoCell) magnitudeMa else -magnitudeMa
    }

    @SuppressLint("PrivateApi")
    fun readDesignCapacityHintMah(): Int {
        return runCatching {
            val profileClass = Class.forName("com.android.internal.os.PowerProfile")
            val ctor = profileClass.getConstructor(Context::class.java)
            val instance = ctor.newInstance(context)
            val method = profileClass.getMethod("getBatteryCapacity")
            val cap = (method.invoke(instance) as? Double)?.toInt() ?: 0
            if (cap in 1800..15000) cap else 0
        }.getOrDefault(0)
    }
}

data class ActiveWifiIdentity(
    val active: Boolean,
    val state: NetworkTransportState = NetworkTransportState.DISCONNECTED,
    val ssidKey: String,
    val displayName: String,
    val bssid: String,
    val linkSpeedMbps: Int,
    val rssiDbm: Int
)

data class ActiveSimIdentity(
    val active: Boolean,
    val state: NetworkTransportState = NetworkTransportState.DISCONNECTED,
    val simKey: String,
    val subscriptionId: Int,
    val slotIndex: Int,
    val displayName: String,
    val carrierName: String,
    val networkTypeLabel: String
)

data class NetworkTickResult(
    val wifiIdentity: ActiveWifiIdentity,
    val simIdentity: ActiveSimIdentity,
    val wifiRxDelta: Long,
    val wifiTxDelta: Long,
    val mobileRxDelta: Long,
    val mobileTxDelta: Long,
    val vpnActive: Boolean,
    val ethernetActive: Boolean = false,
    val usbTetheringActive: Boolean = false,
    /**
     * Hotspot/tethering can't be reliably detected or measured from an
     * unprivileged app on supported Android versions; reported as UNKNOWN
     * rather than invented. No per-device totals are claimed.
     */
    val hotspotState: NetworkTransportState = NetworkTransportState.UNKNOWN,
    /** SIM inventory where permitted; `active=true` marks the active-data SIM. */
    val simInventory: List<ActiveSimIdentity> = emptyList()
)

class NetworkCollector(private val context: Context) {
    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private val wifiManager =
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val telephonyManager =
        context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
    private val subscriptionManager =
        context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager

    private val wifiNetworks = ConcurrentHashMap<Network, Boolean>()
    private val cellularNetworks = ConcurrentHashMap<Network, Boolean>()
    private val vpnNetworks = ConcurrentHashMap<Network, Boolean>()
    private val ethernetNetworks = ConcurrentHashMap<Network, Boolean>()
    private val usbTetheringNetworks = ConcurrentHashMap<Network, Boolean>()

    /** App-level network statistics (per-app / per-SIM). May be null on builds without the service. */
    private val networkStatsManager =
        context.getSystemService(Context.NETWORK_STATS_SERVICE) as? NetworkStatsManager

    @Volatile
    private var latestCallbackWifiInfo: WifiInfo? = null

    /**
     * Per-callback registration flags. Each callback is registered and
     * unregistered independently: [start] records exactly which registrations
     * succeeded (a mid-way failure no longer leaks the earlier ones), and
     * [stop] unregisters precisely what was registered, so it is safe even
     * after a partial [start].
     */
    @Volatile
    private var wifiCallbackRegistered = false

    @Volatile
    private var cellularCallbackRegistered = false

    @Volatile
    private var vpnCallbackRegistered = false

    @Volatile
    private var ethernetCallbackRegistered = false

    @Volatile
    private var usbCallbackRegistered = false

    // Per-interface baselines for ACTUAL transport counters (not total-minus-mobile).
    @Volatile private var prevWifiRx = -1L
    @Volatile private var prevWifiTx = -1L
    @Volatile private var prevMobileRx = -1L
    @Volatile private var prevMobileTx = -1L
    @Volatile private var prevWifiIface: String? = null
    @Volatile private var prevMobileIface: String? = null

    private val ethernetCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { ethernetNetworks[network] = true }
        override fun onLost(network: Network) { ethernetNetworks.remove(network) }
        override fun onUnavailable() {}
    }

    private val usbCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { usbTetheringNetworks[network] = true }
        override fun onLost(network: Network) { usbTetheringNetworks.remove(network) }
        override fun onUnavailable() {}
    }

    private val wifiCallback: ConnectivityManager.NetworkCallback =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
                override fun onAvailable(network: Network) {
                    wifiNetworks[network] = true
                }

                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    wifiNetworks[network] = true
                    val info = caps.transportInfo as? WifiInfo
                    if (info != null) {
                        latestCallbackWifiInfo = info
                    }
                }

                override fun onLost(network: Network) {
                    wifiNetworks.remove(network)
                    if (wifiNetworks.isEmpty()) latestCallbackWifiInfo = null
                }
            }
        } else {
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    wifiNetworks[network] = true
                }

                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    wifiNetworks[network] = true
                }

                override fun onLost(network: Network) {
                    wifiNetworks.remove(network)
                }
            }
        }

    private val cellularCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            cellularNetworks[network] = true
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            cellularNetworks[network] = true
        }

        override fun onLost(network: Network) {
            cellularNetworks.remove(network)
        }
    }

    private val vpnCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            vpnNetworks[network] = true
        }

        override fun onLost(network: Network) {
            vpnNetworks.remove(network)
        }
    }

    fun start() {
        if (wifiCallbackRegistered || cellularCallbackRegistered || vpnCallbackRegistered ||
            ethernetCallbackRegistered || usbCallbackRegistered) return
        val cm = connectivityManager ?: return

        // Registered one by one and recorded individually: if the second or
        // third registration throws, the first stays registered *and* flagged,
        // so stop() can still roll it back instead of leaking it.
        wifiCallbackRegistered = runCatching {
            val wifiReq = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            cm.registerNetworkCallback(wifiReq, wifiCallback)
        }.isSuccess

        cellularCallbackRegistered = runCatching {
            val cellReq = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
                .build()
            cm.registerNetworkCallback(cellReq, cellularCallback)
        }.isSuccess

        vpnCallbackRegistered = runCatching {
            val vpnReq = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build()
            cm.registerNetworkCallback(vpnReq, vpnCallback)
        }.isSuccess

        ethernetCallbackRegistered = runCatching {
            val ethReq = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
                .build()
            cm.registerNetworkCallback(ethReq, ethernetCallback)
        }.isSuccess

        usbCallbackRegistered = runCatching {
            val usbReq = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_USB)
                .build()
            cm.registerNetworkCallback(usbReq, usbCallback)
        }.isSuccess

        seedBaselines()
    }

    fun stop() {
        // Always cleans up, even after a partial start() or a null manager:
        // unregistration is attempted only for callbacks that were actually
        // registered, and every flag/map is reset regardless.
        val cm = connectivityManager
        if (cm != null) {
            if (wifiCallbackRegistered) runCatching { cm.unregisterNetworkCallback(wifiCallback) }
            if (cellularCallbackRegistered) runCatching { cm.unregisterNetworkCallback(cellularCallback) }
            if (vpnCallbackRegistered) runCatching { cm.unregisterNetworkCallback(vpnCallback) }
            if (ethernetCallbackRegistered) runCatching { cm.unregisterNetworkCallback(ethernetCallback) }
            if (usbCallbackRegistered) runCatching { cm.unregisterNetworkCallback(usbCallback) }
        }
        wifiCallbackRegistered = false
        cellularCallbackRegistered = false
        vpnCallbackRegistered = false
        ethernetCallbackRegistered = false
        usbCallbackRegistered = false
        wifiNetworks.clear()
        cellularNetworks.clear()
        vpnNetworks.clear()
        ethernetNetworks.clear()
        usbTetheringNetworks.clear()
        latestCallbackWifiInfo = null
    }

    private fun seedBaselines() {
        val wifi = readIfaceCounters(interfaceForTransport(NetworkCapabilities.TRANSPORT_WIFI))
        prevWifiRx = wifi?.first ?: 0L
        prevWifiTx = wifi?.second ?: 0L
        val mobile = readIfaceCounters(interfaceForTransport(NetworkCapabilities.TRANSPORT_CELLULAR))
        prevMobileRx = mobile?.first ?: TrafficStats.getMobileRxBytes().let { if (it == TrafficStats.UNSUPPORTED.toLong() || it < 0L) 0L else it }
        prevMobileTx = mobile?.second ?: TrafficStats.getMobileTxBytes().let { if (it == TrafficStats.UNSUPPORTED.toLong() || it < 0L) 0L else it }
    }

    fun sampleSecond(): NetworkTickResult =
        runCatching { sampleSecondInternal() }.getOrElse { fallbackTick() }

    private fun fallbackTick(): NetworkTickResult = NetworkTickResult(
        wifiIdentity = ActiveWifiIdentity(
            active = false, state = NetworkTransportState.UNKNOWN,
            ssidKey = "", displayName = "Unknown", bssid = "", linkSpeedMbps = 0, rssiDbm = -127
        ),
        simIdentity = ActiveSimIdentity(
            active = false, state = NetworkTransportState.UNKNOWN,
            simKey = "", subscriptionId = -1, slotIndex = 0, displayName = "Unknown", carrierName = "", networkTypeLabel = "Unknown"
        ),
        wifiRxDelta = 0L, wifiTxDelta = 0L, mobileRxDelta = 0L, mobileTxDelta = 0L,
        vpnActive = false
    )

    private fun sampleSecondInternal(): NetworkTickResult {
        val wifiIdentity = resolveActiveWifi()
        val simIdentity = resolveActiveSim()
        val vpnActive = vpnNetworks.isNotEmpty()
        val ethernetActive = ethernetNetworks.isNotEmpty()
        val usbTetheringActive = usbTetheringNetworks.isNotEmpty()

        // ACTUAL per-interface counters. Android's *total* counters span
        // multiple interfaces and *mobile* counters span mobile interfaces;
        // subtracting them does NOT produce reliable Wi-Fi-only usage. We read
        // the real counters of the Wi-Fi interface and the cellular interface
        // separately. When a per-interface counter is unavailable we report
        // zero for that transport rather than fabricating it.
        val wifiIface = interfaceForTransport(NetworkCapabilities.TRANSPORT_WIFI)
        val mobileIface = interfaceForTransport(NetworkCapabilities.TRANSPORT_CELLULAR)

        val curWifi = readIfaceCounters(wifiIface)
        val curMobile = readIfaceCounters(mobileIface) ?: readMobileCounters()

        // First observation: seed baselines, emit no traffic.
        if (prevWifiRx < 0L && prevMobileRx < 0L) {
            prevWifiRx = curWifi?.first ?: 0L
            prevWifiTx = curWifi?.second ?: 0L
            prevMobileRx = curMobile?.first ?: 0L
            prevMobileTx = curMobile?.second ?: 0L
            prevWifiIface = wifiIface
            prevMobileIface = mobileIface
            return NetworkTickResult(wifiIdentity, simIdentity, 0L, 0L, 0L, 0L, vpnActive)
        }

        // Interface rename/restart resets the per-interface baseline.
        val wifiSame = wifiIface == prevWifiIface
        val mobileSame = mobileIface == prevMobileIface

        val wifiRxDeltaRaw = if (wifiSame && curWifi != null && curWifi.first >= prevWifiRx) curWifi.first - prevWifiRx else 0L
        val wifiTxDeltaRaw = if (wifiSame && curWifi != null && curWifi.second >= prevWifiTx) curWifi.second - prevWifiTx else 0L
        val mobileRxDelta = if (mobileSame && curMobile != null && curMobile.first >= prevMobileRx) curMobile.first - prevMobileRx else 0L
        val mobileTxDelta = if (mobileSame && curMobile != null && curMobile.second >= prevMobileTx) curMobile.second - prevMobileTx else 0L

        prevWifiRx = curWifi?.first ?: prevWifiRx
        prevWifiTx = curWifi?.second ?: prevWifiTx
        prevMobileRx = curMobile?.first ?: prevMobileRx
        prevMobileTx = curMobile?.second ?: prevMobileTx
        prevWifiIface = wifiIface
        prevMobileIface = mobileIface

        // Wi-Fi bytes counted only while the Wi-Fi transport is actually
        // CONNECTED; disconnected Wi-Fi reports zero, never a fabricated value.
        val wifiRxDelta = if (wifiIdentity.state == NetworkTransportState.CONNECTED) wifiRxDeltaRaw else 0L
        val wifiTxDelta = if (wifiIdentity.state == NetworkTransportState.CONNECTED) wifiTxDeltaRaw else 0L

        return NetworkTickResult(
            wifiIdentity = wifiIdentity,
            simIdentity = simIdentity,
            wifiRxDelta = wifiRxDelta,
            wifiTxDelta = wifiTxDelta,
            mobileRxDelta = mobileRxDelta,
            mobileTxDelta = mobileTxDelta,
            vpnActive = vpnActive,
            ethernetActive = ethernetActive,
            usbTetheringActive = usbTetheringActive,
            simInventory = resolveSimInventory()
        )
    }

    /** Reads (rx, tx) byte counters for a network interface, or null if unavailable. */
    private fun readIfaceCounters(iface: String?): Pair<Long, Long>? {
        if (iface.isNullOrBlank()) return null
        // TrafficStats.getRxBytes(String)/getTxBytes(String) require API 31+;
        // fall back to /proc/net/dev on older devices. Neither path fabricates.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val rx = TrafficStats.getRxBytes(iface)
            val tx = TrafficStats.getTxBytes(iface)
            if (rx >= 0L && tx >= 0L) return rx to tx
        }
        return readIfaceFromProc(iface)
    }

    /** Reads per-interface counters from /proc/net/dev (rx bytes, tx bytes). */
    private fun readIfaceFromProc(iface: String): Pair<Long, Long>? {
        val lines = runCatching { java.io.File("/proc/net/dev").readLines() }.getOrNull() ?: return null
        val match = lines.map { it.trim() }.firstOrNull { it.startsWith("$iface:") } ?: return null
        val parts = match.substringAfter(':').trim().split(Regex("\\s+"))
        val rx = parts.getOrNull(0)?.toLongOrNull() ?: return null
        val tx = parts.getOrNull(8)?.toLongOrNull() ?: return null
        return rx to tx
    }

    /** Fallback cellular counters when the cellular interface name is unknown. */
    private fun readMobileCounters(): Pair<Long, Long>? {
        val rx = TrafficStats.getMobileRxBytes()
        val tx = TrafficStats.getMobileTxBytes()
        if (rx < 0L || tx < 0L) return null
        return rx to tx
    }

    /** Resolves the network interface name backing a transport, or null. */
    private fun interfaceForTransport(transport: Int): String? {
        val cm = connectivityManager ?: return null
        val candidates = LinkedHashSet<Network>()
        // Prefer networks we already track, then everything the system knows.
        if (transport == NetworkCapabilities.TRANSPORT_WIFI) candidates += wifiNetworks.keys
        if (transport == NetworkCapabilities.TRANSPORT_CELLULAR) candidates += cellularNetworks.keys
        cm.activeNetwork?.let { candidates += it }
        runCatching { candidates += cm.allNetworks.toList() }
        return candidates.firstOrNull { net ->
            runCatching { cm.getNetworkCapabilities(net) }.getOrNull()?.hasTransport(transport) == true
        }?.let { net ->
            runCatching { cm.getLinkProperties(net) }.getOrNull()?.interfaceName
        }?.takeIf { it.isNotBlank() }
    }

    @Suppress("DEPRECATION")
    private fun resolveActiveWifi(): ActiveWifiIdentity {
        val cm = connectivityManager
        // The *active* network is the source of truth for whether Wi-Fi is up.
        // Checking allNetworks instead lets stale (disconnected) network objects
        // make the transport look connected — which would then attribute traffic
        // to Wi-Fi even while the Wi-Fi radio is down.
        val wifiUp = wifiNetworks.isNotEmpty() || isTransportUp(cm, NetworkCapabilities.TRANSPORT_WIFI)
        // Tri-state: UNKNOWN when we can't tell, UNAVAILABLE when the Wi-Fi
        // radio itself is off/absent, DISCONNECTED when it's on but not linked.
        val wifiState = when {
            wifiUp -> NetworkTransportState.CONNECTED
            cm == null -> NetworkTransportState.UNKNOWN
            isWifiRadioOff() -> NetworkTransportState.UNAVAILABLE
            else -> NetworkTransportState.DISCONNECTED
        }
        if (!wifiUp) {
            return ActiveWifiIdentity(
                active = false,
                state = wifiState,
                ssidKey = "",
                displayName = "Disconnected",
                bssid = "",
                linkSpeedMbps = 0,
                rssiDbm = -127
            )
        }

        val info: WifiInfo? = latestCallbackWifiInfo ?: runCatching {
            wifiManager?.connectionInfo
        }.getOrNull()

        val rawSsid = info?.ssid?.trim()?.removePrefix("\"")?.removeSuffix("\"") ?: ""
        val rawBssid = info?.bssid?.takeIf { it != "02:00:00:00:00:00" } ?: ""
        val netId = info?.networkId ?: -1

        val hasRealSsid = rawSsid.isNotBlank() &&
            !rawSsid.equals("<unknown ssid>", ignoreCase = true) &&
            !rawSsid.equals("0x", ignoreCase = true)

        val displayName = when {
            hasRealSsid -> rawSsid
            rawBssid.isNotBlank() -> "Wi-Fi (${rawBssid.takeLast(8)})"
            netId >= 0 -> "Wi-Fi Network #$netId"
            else -> "Wi-Fi (Grant Location for SSID)"
        }

        val ssidKey = when {
            hasRealSsid -> "ssid_${rawSsid.lowercase()}"
            rawBssid.isNotBlank() -> "bssid_${rawBssid.lowercase()}"
            netId >= 0 -> "netid_$netId"
            else -> "wifi_unknown"
        }

        return ActiveWifiIdentity(
            active = true,
            state = NetworkTransportState.CONNECTED,
            ssidKey = ssidKey,
            displayName = displayName,
            bssid = rawBssid,
            linkSpeedMbps = info?.linkSpeed ?: 0,
            rssiDbm = info?.rssi ?: -127
        )
    }

    @SuppressLint("MissingPermission")
    private fun resolveActiveSim(): ActiveSimIdentity {
        val cm = connectivityManager
        val isCellUp = cellularNetworks.isNotEmpty() || isTransportUp(cm, NetworkCapabilities.TRANSPORT_CELLULAR)
        val hasPhonePerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED

        val defaultSubId = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val active = SubscriptionManager.getActiveDataSubscriptionId()
                if (active != SubscriptionManager.INVALID_SUBSCRIPTION_ID) active
                else SubscriptionManager.getDefaultDataSubscriptionId()
            } else {
                SubscriptionManager.getDefaultDataSubscriptionId()
            }
        }.getOrDefault(SubscriptionManager.getDefaultDataSubscriptionId())

        var matchedInfo: SubscriptionInfo? = null
        if (hasPhonePerm) {
            val list = runCatching { subscriptionManager?.activeSubscriptionInfoList }.getOrNull().orEmpty()
            matchedInfo = list.firstOrNull { it.subscriptionId == defaultSubId } ?: list.firstOrNull()
        }

        val subId = matchedInfo?.subscriptionId ?: defaultSubId
        val slotIndex = matchedInfo?.simSlotIndex ?: 0
        val carrier = matchedInfo?.carrierName?.toString()?.takeIf { it.isNotBlank() }
            ?: matchedInfo?.displayName?.toString()?.takeIf { it.isNotBlank() }
            ?: telephonyManager?.networkOperatorName?.takeIf { it.isNotBlank() }
            ?: "Mobile Carrier"

        val displayName = if (matchedInfo != null) {
            "SIM ${slotIndex + 1} • $carrier"
        } else if (hasPhonePerm) {
            "SIM • $carrier"
        } else {
            "Mobile ($carrier)"
        }

        val simKey = if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            "sim_${subId}_slot_$slotIndex"
        } else {
            "sim_default_${carrier.lowercase().replace(" ", "_")}"
        }

        val netTypeLabel = if (isCellUp) resolveCellularType(subId, hasPhonePerm) else "Standby"

        return ActiveSimIdentity(
            active = isCellUp,
            state = if (isCellUp) NetworkTransportState.CONNECTED else NetworkTransportState.DISCONNECTED,
            simKey = simKey,
            subscriptionId = subId,
            slotIndex = slotIndex,
            displayName = displayName,
            carrierName = carrier,
            networkTypeLabel = netTypeLabel
        )
    }

    /**
     * Full SIM inventory where READ_PHONE_STATE permits. `active=true` marks
     * the subscription currently selected for cellular data. Returns empty
     * when permission isn't granted or the device exposes nothing — never
     * invented entries. Per-SIM accounting is attempted separately and is
     * only claimed where the device exposes it.
     */
    @SuppressLint("MissingPermission")
    fun resolveSimInventory(): List<ActiveSimIdentity> = runCatching {
        resolveSimInventoryUnsafe()
    }.getOrDefault(emptyList())

    @SuppressLint("MissingPermission")
    private fun resolveSimInventoryUnsafe(): List<ActiveSimIdentity> {
        val sm = subscriptionManager ?: return emptyList()
        val hasPhonePerm = ContextCompat.checkSelfPermission(
            context, Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPhonePerm) return emptyList()
        val infos = runCatching { sm.activeSubscriptionInfoList }.getOrNull().orEmpty()
        val activeDataSubId = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                SubscriptionManager.getActiveDataSubscriptionId()
            } else {
                SubscriptionManager.getDefaultDataSubscriptionId()
            }
        }.getOrDefault(SubscriptionManager.INVALID_SUBSCRIPTION_ID)
        return infos.map { info ->
            val carrier = info.carrierName?.toString()?.takeIf { it.isNotBlank() }
                ?: info.displayName?.toString()?.takeIf { it.isNotBlank() }
                ?: ""
            val slot = info.simSlotIndex
            ActiveSimIdentity(
                active = info.subscriptionId == activeDataSubId,
                state = NetworkTransportState.CONNECTED,
                simKey = "sim_" + info.subscriptionId + "_slot_" + slot,
                subscriptionId = info.subscriptionId,
                slotIndex = slot,
                displayName = info.displayName?.toString()?.takeIf { it.isNotBlank() } ?: ("SIM " + (slot + 1)),
                carrierName = carrier,
                networkTypeLabel = resolveCellularType(info.subscriptionId, hasPhonePerm)
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun resolveCellularType(subId: Int, hasPhonePerm: Boolean): String {
        if (!hasPhonePerm) return "Cellular"
        val tm = if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            telephonyManager?.createForSubscriptionId(subId) ?: telephonyManager
        } else {
            telephonyManager
        } ?: return "Cellular"

        val netType = runCatching { tm.dataNetworkType }.getOrDefault(TelephonyManager.NETWORK_TYPE_UNKNOWN)
        return when (netType) {
            TelephonyManager.NETWORK_TYPE_NR -> "5G"
            TelephonyManager.NETWORK_TYPE_LTE -> "4G LTE"
            TelephonyManager.NETWORK_TYPE_HSPAP,
            TelephonyManager.NETWORK_TYPE_HSPA,
            TelephonyManager.NETWORK_TYPE_HSDPA,
            TelephonyManager.NETWORK_TYPE_HSUPA,
            TelephonyManager.NETWORK_TYPE_UMTS,
            TelephonyManager.NETWORK_TYPE_EVDO_0,
            TelephonyManager.NETWORK_TYPE_EVDO_A,
            TelephonyManager.NETWORK_TYPE_EVDO_B -> "3G"
            TelephonyManager.NETWORK_TYPE_GPRS,
            TelephonyManager.NETWORK_TYPE_EDGE,
            TelephonyManager.NETWORK_TYPE_CDMA,
            TelephonyManager.NETWORK_TYPE_1xRTT -> "2G"
            else -> "Mobile"
        }
    }

    /** True when the Wi-Fi radio is known to be disabled. */
    @Suppress("DEPRECATION")
    private fun isWifiRadioOff(): Boolean = runCatching {
        wifiManager?.isWifiEnabled == false
    }.getOrDefault(false)

    /**
     * Whether the transport identified by [transport] is the *currently
     * active* network.
     *
     * Keyed off the active network rather than the set of known networks (which
     * can still hold stale, disconnected entries). This is what keeps a
     * disconnected Wi-Fi radio from reading as connected and thereby fabricating
     * Wi-Fi usage from cellular/VPN/other traffic.
     */
    @Suppress("DEPRECATION")
    private fun isTransportUp(cm: ConnectivityManager?, transport: Int): Boolean {
        if (cm == null) return false
        val active = cm.activeNetwork ?: return false
        return runCatching { cm.getNetworkCapabilities(active) }.getOrNull()
            ?.hasTransport(transport) == true
    }

    @Suppress("DEPRECATION")
    fun queryTodayAppUsage(): List<AppUsageItem> {
        if (!PermissionChecker.check(context).usageAccessGranted) return emptyList()

        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val startMs = cal.timeInMillis
        val endMs = System.currentTimeMillis()
        if (endMs <= startMs) return emptyList()

        val pm = context.packageManager
        val fgMap = HashMap<String, Long>()
        val wifiByUid = HashMap<Int, Long>()
        val mobileByUid = HashMap<Int, Long>()
        val simMobileByUid = HashMap<Int, Long>()
        val wifiFgByUid = HashMap<Int, Long>()
        val wifiBgByUid = HashMap<Int, Long>()
        val mobFgByUid = HashMap<Int, Long>()
        val mobBgByUid = HashMap<Int, Long>()

        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
        runCatching {
            usm?.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, startMs, endMs)?.forEach { stat ->
                if (stat.totalTimeInForeground > 0L) {
                    fgMap[stat.packageName] = (fgMap[stat.packageName] ?: 0L) + stat.totalTimeInForeground
                }
            }
        }

        val nsm = networkStatsManager
        if (nsm != null) {
            runCatching {
                val wifiStats = nsm.querySummary(ConnectivityManager.TYPE_WIFI, null, startMs, endMs)
                val bucket = NetworkStats.Bucket()
                while (wifiStats.hasNextBucket()) {
                    wifiStats.getNextBucket(bucket)
                    val bytes = bucket.rxBytes + bucket.txBytes
                    wifiByUid[bucket.uid] = (wifiByUid[bucket.uid] ?: 0L) + bytes
                    if (bucket.state == NetworkStats.Bucket.STATE_FOREGROUND) {
                        wifiFgByUid[bucket.uid] = (wifiFgByUid[bucket.uid] ?: 0L) + bytes
                    } else {
                        wifiBgByUid[bucket.uid] = (wifiBgByUid[bucket.uid] ?: 0L) + bytes
                    }
                }
                wifiStats.close()
            }
            runCatching {
                val mobStats = nsm.querySummary(ConnectivityManager.TYPE_MOBILE, null, startMs, endMs)
                val bucket = NetworkStats.Bucket()
                while (mobStats.hasNextBucket()) {
                    mobStats.getNextBucket(bucket)
                    val bytes = bucket.rxBytes + bucket.txBytes
                    mobileByUid[bucket.uid] = (mobileByUid[bucket.uid] ?: 0L) + bytes
                    if (bucket.state == NetworkStats.Bucket.STATE_FOREGROUND) {
                        mobFgByUid[bucket.uid] = (mobFgByUid[bucket.uid] ?: 0L) + bytes
                    } else {
                        mobBgByUid[bucket.uid] = (mobBgByUid[bucket.uid] ?: 0L) + bytes
                    }
                }
                mobStats.close()
            }
            // Per-SIM breakdown via NetworkStatsManager (app.usage): where the
            // device exposes per-subscription summaries, split the mobile
            // traffic by SIM. Apps with no per-SIM attribution fall back to the
            // device-wide figure above.
            runCatching {
                val subId = SubscriptionManager.getDefaultDataSubscriptionId()
                val subIdString = if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) subId.toString() else null
                val simStats = nsm.querySummary(ConnectivityManager.TYPE_MOBILE, subIdString, startMs, endMs)
                val simBucket = NetworkStats.Bucket()
                while (simStats.hasNextBucket()) {
                    simStats.getNextBucket(simBucket)
                    simMobileByUid[simBucket.uid] = (simMobileByUid[simBucket.uid] ?: 0L) + simBucket.rxBytes + simBucket.txBytes
                }
                simStats.close()
            }
        }

        val packages = HashSet<String>()
        packages.addAll(fgMap.keys)

        val uidPackages = HashMap<Int, String>()
        runCatching {
            val apps = pm.getInstalledApplications(0)
            for (app in apps) {
                uidPackages[app.uid] = app.packageName
                if (wifiByUid.containsKey(app.uid) || mobileByUid.containsKey(app.uid)) {
                    packages.add(app.packageName)
                }
            }
        }

        val result = ArrayList<AppUsageItem>()
        for (pkg in packages) {
            val appInfo = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull() ?: continue
            val label = runCatching { pm.getApplicationLabel(appInfo).toString() }.getOrDefault(pkg)
            val fg = fgMap[pkg] ?: 0L
            val wBytes = wifiByUid[appInfo.uid] ?: 0L
            val mBytes = simMobileByUid[appInfo.uid] ?: mobileByUid[appInfo.uid] ?: 0L
            if (fg > 5_000L || wBytes + mBytes > 10_240L) {
                result += AppUsageItem(
                    packageName = pkg,
                    appName = label,
                    foregroundTimeMs = fg,
                    wifiBytes = wBytes,
                    mobileBytes = mBytes,
                    wifiForegroundBytes = wifiFgByUid[appInfo.uid] ?: 0L,
                    wifiBackgroundBytes = wifiBgByUid[appInfo.uid] ?: 0L,
                    mobileForegroundBytes = mobFgByUid[appInfo.uid] ?: 0L,
                    mobileBackgroundBytes = mobBgByUid[appInfo.uid] ?: 0L
                )
            }
        }

        return result.sortedByDescending { it.totalNetworkBytes + it.foregroundTimeMs / 10L }.take(25)
    }
}

class DeviceStatsCollector(private val context: Context) {
    private val activityManager =
        context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    private val powerManager =
        context.getSystemService(Context.POWER_SERVICE) as? PowerManager

    fun isScreenOn(): Boolean {
        return powerManager?.isInteractive ?: true
    }

    fun isPowerSaveMode(): Boolean {
        return powerManager?.isPowerSaveMode ?: false
    }

    fun readMemoryMb(): Pair<Long, Long> {
        val info = ActivityManager.MemoryInfo()
        activityManager?.getMemoryInfo(info)
        val totalMb = (info.totalMem / (1024L * 1024L)).coerceAtLeast(1L)
        val availMb = (info.availMem / (1024L * 1024L)).coerceAtLeast(0L)
        val usedMb = (totalMb - availMb).coerceAtLeast(0L)
        return usedMb to totalMb
    }

    fun readStorageGb(): Pair<Float, Float> {
        val stat = StatFs(Environment.getDataDirectory().path)
        val total = stat.totalBytes.toFloat() / (1024f * 1024f * 1024f)
        val avail = stat.availableBytes.toFloat() / (1024f * 1024f * 1024f)
        return (total - avail).coerceAtLeast(0f) to total.coerceAtLeast(1f)
    }

    fun readUptimeAndDeepSleep(): Triple<Long, Long, Int> {
        val elapsed = SystemClock.elapsedRealtime().coerceAtLeast(1L)
        val uptime = SystemClock.uptimeMillis().coerceAtLeast(0L)
        val sleepMs = (elapsed - uptime).coerceAtLeast(0L)
        val deepSleepPct = ((sleepMs * 100.0) / elapsed).toInt().coerceIn(0, 100)
        return Triple(uptime, elapsed, deepSleepPct)
    }
}
