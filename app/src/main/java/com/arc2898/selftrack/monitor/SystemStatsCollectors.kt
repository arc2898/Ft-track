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
import android.net.TetheringInterface
import android.net.TetheringManager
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
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.arc2898.selftrack.model.AppUsageItem
import com.arc2898.selftrack.model.BatteryPoint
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
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL ||
            plugged != 0

        val statusText = when (status) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
            BatteryManager.BATTERY_STATUS_FULL -> "Full"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "Draining"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not Charging"
            else -> if (plugged != 0) "Plugged" else "Draining"
        }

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
        val currentMa = normalizeCurrentMa(rawCurrent, isCharging)
        val powerWatts = if (voltageMv > 0) (voltageMv / 1000f) * (currentMa / 1000f) else 0f

        val rawChargeCounter =
            batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER) ?: 0
        val chargeCounterMah = if (rawChargeCounter > 0 && rawChargeCounter != Int.MIN_VALUE) {
            if (rawChargeCounter > 20_000) rawChargeCounter / 1000f else rawChargeCounter.toFloat()
        } else {
            0f
        }

        val osChargeRemainingMs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && isCharging) {
            batteryManager?.computeChargeTimeRemaining() ?: -1L
        } else {
            -1L
        }

        return BatteryPoint(
            timestampMs = nowMs,
            level = level,
            isCharging = isCharging,
            statusText = statusText,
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

    private fun normalizeCurrentMa(raw: Int, isCharging: Boolean): Float {
        if (raw == 0 || raw == Int.MIN_VALUE) return 0f
        val magnitudeMa = if (abs(raw) > 25_000) abs(raw) / 1000f else abs(raw).toFloat()
        return if (isCharging) magnitudeMa else -magnitudeMa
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
    val ssidKey: String,
    val displayName: String,
    val bssid: String,
    val linkSpeedMbps: Int,
    val rssiDbm: Int
)

data class ActiveSimIdentity(
    val active: Boolean,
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
    val vpnActive: Boolean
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

    @Volatile
    private var latestCallbackWifiInfo: WifiInfo? = null

    @Volatile
    private var wifiCallbackRegistered = false
    @Volatile
    private var cellularCallbackRegistered = false
    @Volatile
    private var vpnCallbackRegistered = false
    private val registered: Boolean
        get() = wifiCallbackRegistered || cellularCallbackRegistered || vpnCallbackRegistered

    private val tetheringMonitor: Api36TetheringMonitor? =
        if (Build.VERSION.SDK_INT >= 36) {
            runCatching { Api36TetheringMonitor(context) }.getOrNull()
        } else {
            null
        }

    private val usageBaselinePrefs = context.applicationContext.getSharedPreferences(
        "self_track_usage_baselines",
        Context.MODE_PRIVATE
    )

    private var prevTotalRx = -1L
    private var prevTotalTx = -1L
    private var prevMobileRx = -1L
    private var prevMobileTx = -1L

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

    @Synchronized
    fun start() {
        if (registered) return
        val cm = connectivityManager ?: return
        tetheringMonitor?.start()

        val wifiRequest = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
        wifiCallbackRegistered = runCatching {
            cm.registerNetworkCallback(wifiRequest, wifiCallback)
            true
        }.getOrDefault(false)

        val cellularRequest = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
            .build()
        cellularCallbackRegistered = runCatching {
            cm.registerNetworkCallback(cellularRequest, cellularCallback)
            true
        }.getOrDefault(false)

        val vpnRequest = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        vpnCallbackRegistered = runCatching {
            cm.registerNetworkCallback(vpnRequest, vpnCallback)
            true
        }.getOrDefault(false)

        seedBaselines()
    }

    @Synchronized
    fun stop() {
        val cm = connectivityManager
        if (cm != null) {
            if (wifiCallbackRegistered) runCatching { cm.unregisterNetworkCallback(wifiCallback) }
            if (cellularCallbackRegistered) runCatching { cm.unregisterNetworkCallback(cellularCallback) }
            if (vpnCallbackRegistered) runCatching { cm.unregisterNetworkCallback(vpnCallback) }
        }
        wifiCallbackRegistered = false
        cellularCallbackRegistered = false
        vpnCallbackRegistered = false
        wifiNetworks.clear()
        cellularNetworks.clear()
        vpnNetworks.clear()
        latestCallbackWifiInfo = null
        tetheringMonitor?.stop()
    }

    fun tetheringNetworkIdentifier(): String {
        val interfaceName = tetheringMonitor?.wifiInterfaceName().orEmpty()
        return if (interfaceName.isNotBlank()) {
            "Wi-Fi hotspot interface: $interfaceName · UID_TETHERING aggregate"
        } else {
            "Android system UID_TETHERING (aggregate)"
        }
    }

    fun resetTetheringUsageBaseline() {
        usageBaselinePrefs.edit()
            .putLong(KEY_TETHERING_RESET_AT_MS, System.currentTimeMillis())
            .apply()
    }

    fun queryTetheringUsage(range: com.arc2898.selftrack.model.NetworkRange): Long? {
        if (!PermissionChecker.check(context).usageAccessGranted) return null
        val nsm = context.getSystemService(Context.NETWORK_STATS_SERVICE) as? NetworkStatsManager ?: return null
        val now = System.currentTimeMillis()
        if (now <= 0L) return null

        val dayStart = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val selectedStart = when (range) {
            com.arc2898.selftrack.model.NetworkRange.TODAY -> dayStart.timeInMillis
            com.arc2898.selftrack.model.NetworkRange.SEVEN_DAYS -> {
                dayStart.add(Calendar.DAY_OF_YEAR, -6)
                dayStart.timeInMillis
            }
            com.arc2898.selftrack.model.NetworkRange.ALL_TIME -> 0L
        }
        val resetAt = usageBaselinePrefs.getLong(KEY_TETHERING_RESET_AT_MS, 0L)
        val startMs = maxOf(selectedStart, resetAt)
        if (startMs >= now) return 0L

        var totalBytes = 0L
        val transports = intArrayOf(
            ConnectivityManager.TYPE_WIFI,
            ConnectivityManager.TYPE_MOBILE
        )
        for (transport in transports) {
            val stats = runCatching {
                nsm.querySummary(transport, null, startMs, now)
            }.getOrNull() ?: return null

            try {
                val bucket = NetworkStats.Bucket()
                while (stats.hasNextBucket()) {
                    if (!stats.getNextBucket(bucket)) break
                    if (bucket.uid == NetworkStats.Bucket.UID_TETHERING) {
                        totalBytes += bucket.rxBytes.coerceAtLeast(0L)
                        totalBytes += bucket.txBytes.coerceAtLeast(0L)
                    }
                }
            } catch (_: SecurityException) {
                return null
            } catch (_: RuntimeException) {
                return null
            } finally {
                runCatching { stats.close() }
            }
        }
        return totalBytes
    }

    private fun seedBaselines() {
        prevTotalRx = TrafficStats.getTotalRxBytes().let { if (it == TrafficStats.UNSUPPORTED.toLong()) 0L else it }
        prevTotalTx = TrafficStats.getTotalTxBytes().let { if (it == TrafficStats.UNSUPPORTED.toLong()) 0L else it }
        prevMobileRx = TrafficStats.getMobileRxBytes().let { if (it == TrafficStats.UNSUPPORTED.toLong()) 0L else it }
        prevMobileTx = TrafficStats.getMobileTxBytes().let { if (it == TrafficStats.UNSUPPORTED.toLong()) 0L else it }
    }

    fun sampleSecond(): NetworkTickResult {
        val wifiIdentity = resolveActiveWifi()
        val simIdentity = resolveActiveSim()
        val vpnActive = vpnNetworks.isNotEmpty()

        val curTotalRx = TrafficStats.getTotalRxBytes().let { if (it < 0L) prevTotalRx.coerceAtLeast(0L) else it }
        val curTotalTx = TrafficStats.getTotalTxBytes().let { if (it < 0L) prevTotalTx.coerceAtLeast(0L) else it }
        val curMobileRx = TrafficStats.getMobileRxBytes().let { if (it < 0L) prevMobileRx.coerceAtLeast(0L) else it }
        val curMobileTx = TrafficStats.getMobileTxBytes().let { if (it < 0L) prevMobileTx.coerceAtLeast(0L) else it }

        if (prevTotalRx < 0L) {
            prevTotalRx = curTotalRx
            prevTotalTx = curTotalTx
            prevMobileRx = curMobileRx
            prevMobileTx = curMobileTx
            return NetworkTickResult(wifiIdentity, simIdentity, 0L, 0L, 0L, 0L, vpnActive)
        }

        val totalRxDelta = if (curTotalRx >= prevTotalRx) curTotalRx - prevTotalRx else 0L
        val totalTxDelta = if (curTotalTx >= prevTotalTx) curTotalTx - prevTotalTx else 0L
        val mobileRxDelta = if (curMobileRx >= prevMobileRx) curMobileRx - prevMobileRx else 0L
        val mobileTxDelta = if (curMobileTx >= prevMobileTx) curMobileTx - prevMobileTx else 0L

        prevTotalRx = curTotalRx
        prevTotalTx = curTotalTx
        prevMobileRx = curMobileRx
        prevMobileTx = curMobileTx

        // Subtract mobile bytes from total bytes to isolate Wi-Fi even when BOTH Wi-Fi and Mobile run concurrently
        val wifiRxDelta = if (wifiIdentity.active) (totalRxDelta - mobileRxDelta).coerceAtLeast(0L) else 0L
        val wifiTxDelta = if (wifiIdentity.active) (totalTxDelta - mobileTxDelta).coerceAtLeast(0L) else 0L

        return NetworkTickResult(
            wifiIdentity = wifiIdentity,
            simIdentity = simIdentity,
            wifiRxDelta = wifiRxDelta,
            wifiTxDelta = wifiTxDelta,
            mobileRxDelta = mobileRxDelta,
            mobileTxDelta = mobileTxDelta,
            vpnActive = vpnActive
        )
    }

    @Suppress("DEPRECATION")
    private fun resolveActiveWifi(): ActiveWifiIdentity {
        val isWifiHardwareEnabled = wifiManager?.isWifiEnabled == true
        val cm = connectivityManager
        val isWifiUp = isWifiHardwareEnabled && (wifiNetworks.isNotEmpty() || checkTransportActiveFallback(cm, NetworkCapabilities.TRANSPORT_WIFI))
        if (!isWifiUp) {
            return ActiveWifiIdentity(
                active = false,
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
        val isCellUp = cellularNetworks.isNotEmpty() || checkTransportActiveFallback(cm, NetworkCapabilities.TRANSPORT_CELLULAR)
        val hasPhonePerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED

        val defaultSubId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val active = SubscriptionManager.getActiveDataSubscriptionId()
            if (active != SubscriptionManager.INVALID_SUBSCRIPTION_ID) active
            else SubscriptionManager.getDefaultDataSubscriptionId()
        } else {
            SubscriptionManager.getDefaultDataSubscriptionId()
        }

        var matchedInfo: SubscriptionInfo? = null
        if (hasPhonePerm) {
            val list = runCatching { subscriptionManager?.activeSubscriptionInfoList }.getOrNull().orEmpty()
            matchedInfo = list.firstOrNull { it.subscriptionId == defaultSubId } ?: list.firstOrNull()
        }

        val subId = matchedInfo?.subscriptionId ?: defaultSubId
        val slotIndex = matchedInfo?.simSlotIndex ?: 0
        val carrier = matchedInfo?.carrierName?.toString()?.takeIf { it.isNotBlank() }
            ?: matchedInfo?.displayName?.toString()?.takeIf { it.isNotBlank() }
            ?: runCatching { telephonyManager?.networkOperatorName }.getOrNull()?.takeIf { it.isNotBlank() }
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
            simKey = simKey,
            subscriptionId = subId,
            slotIndex = slotIndex,
            displayName = displayName,
            carrierName = carrier,
            networkTypeLabel = netTypeLabel
        )
    }

    @SuppressLint("MissingPermission")
    private fun resolveCellularType(subId: Int, hasPhonePerm: Boolean): String {
        if (!hasPhonePerm) return "Cellular"
        val tm = if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            telephonyManager?.createForSubscriptionId(subId) ?: telephonyManager
        } else {
            telephonyManager
        } ?: return "Cellular"

        val hasLocationPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        // NetMonster Core inspired multi-cell inspection
        if (hasLocationPerm) {
            val cellInfoList = runCatching { tm.allCellInfo }.getOrNull().orEmpty()
            for (cell in cellInfoList) {
                if (!cell.isRegistered) continue
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && cell is android.telephony.CellInfoNr) {
                    return "5G NR"
                }
            }
        }

        val netType = runCatching { tm.dataNetworkType }.getOrDefault(TelephonyManager.NETWORK_TYPE_UNKNOWN)
        return when (netType) {
            TelephonyManager.NETWORK_TYPE_NR -> "5G NR"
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

    @Suppress("DEPRECATION")
    private fun checkTransportActiveFallback(cm: ConnectivityManager?, transport: Int): Boolean {
        if (cm == null) return false
        return runCatching {
            cm.allNetworks.any { net ->
                cm.getNetworkCapabilities(net)?.hasTransport(transport) == true
            }
        }.getOrDefault(false)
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

        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
        runCatching {
            usm?.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, startMs, endMs)?.forEach { stat ->
                if (stat.totalTimeInForeground > 0L) {
                    fgMap[stat.packageName] = (fgMap[stat.packageName] ?: 0L) + stat.totalTimeInForeground
                }
            }
        }

        val nsm = context.getSystemService(Context.NETWORK_STATS_SERVICE) as? NetworkStatsManager
        if (nsm != null) {
            runCatching {
                val wifiStats = nsm.querySummary(ConnectivityManager.TYPE_WIFI, null, startMs, endMs)
                try {
                    val bucket = NetworkStats.Bucket()
                    while (wifiStats.hasNextBucket()) {
                        if (!wifiStats.getNextBucket(bucket)) break
                        wifiByUid[bucket.uid] = (wifiByUid[bucket.uid] ?: 0L) + bucket.rxBytes + bucket.txBytes
                    }
                } finally {
                    wifiStats.close()
                }
            }
            runCatching {
                val mobStats = nsm.querySummary(ConnectivityManager.TYPE_MOBILE, null, startMs, endMs)
                try {
                    val bucket = NetworkStats.Bucket()
                    while (mobStats.hasNextBucket()) {
                        if (!mobStats.getNextBucket(bucket)) break
                        mobileByUid[bucket.uid] = (mobileByUid[bucket.uid] ?: 0L) + bucket.rxBytes + bucket.txBytes
                    }
                } finally {
                    mobStats.close()
                }
            }
        }

        val packages = HashSet<String>()
        packages.addAll(fgMap.keys)

        runCatching {
            val apps = pm.getInstalledApplications(0)
            for (app in apps) {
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
            val mBytes = mobileByUid[appInfo.uid] ?: 0L
            if (fg > 5_000L || wBytes + mBytes > 10_240L) {
                result += AppUsageItem(
                    packageName = pkg,
                    appName = label,
                    foregroundTimeMs = fg,
                    wifiBytes = wBytes,
                    mobileBytes = mBytes
                )
            }
        }

        return result.sortedWith(
            compareByDescending<AppUsageItem> { it.foregroundTimeMs }
                .thenByDescending { it.totalNetworkBytes }
        ).take(25)
    }
    @RequiresApi(36)
    private class Api36TetheringMonitor(context: Context) {
        private val manager = context.getSystemService(TetheringManager::class.java)

        @Volatile
        private var activeWifiInterface: String = ""

        private val callback = object : TetheringManager.TetheringEventCallback {
            override fun onTetheredInterfacesChanged(interfaces: MutableSet<TetheringInterface>) {
                activeWifiInterface = interfaces
                    .filter { it.getType() == TetheringManager.TETHERING_WIFI }
                    .map { it.getInterface() }
                    .distinct()
                    .joinToString()
            }
        }

        fun start() {
            runCatching {
                manager?.registerTetheringEventCallback(
                    ContextCompat.getMainExecutor(context),
                    callback
                )
            }
        }

        fun stop() {
            runCatching { manager?.unregisterTetheringEventCallback(callback) }
            activeWifiInterface = ""
        }

        fun wifiInterfaceName(): String = activeWifiInterface
    }

    companion object {
        private const val KEY_TETHERING_RESET_AT_MS = "tethering_reset_at_ms"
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

class StorageCollector(private val context: Context) {
    private var appDataBytesCache = 0L
    private var appDataCacheUpdatedAtMs = 0L

    @Synchronized
    fun readStorageStats(): com.arc2898.selftrack.model.StorageStats {
        val stat = StatFs(Environment.getDataDirectory().path)
        val totalBytes = stat.totalBytes.coerceAtLeast(1L)
        val freeBytes = stat.availableBytes.coerceAtLeast(0L)
        val usedBytes = (totalBytes - freeBytes).coerceAtLeast(0L)
        val now = System.currentTimeMillis()

        // Recursive directory sizing is throttled because this collector runs once per second.
        if (appDataCacheUpdatedAtMs == 0L || now - appDataCacheUpdatedAtMs >= 60_000L) {
            val appDirectories = listOfNotNull(
                context.dataDir,
                context.externalCacheDir
            ).distinctBy { it.absolutePath }

            appDataBytesCache = appDirectories.sumOf { directory ->
                runCatching {
                    directory.walkTopDown()
                        .filter { it.isFile }
                        .sumOf { file -> file.length().coerceAtLeast(0L) }
                }.getOrDefault(0L)
            }
            appDataCacheUpdatedAtMs = now
        }

        val usedPercent = ((usedBytes.toDouble() / totalBytes.toDouble()) * 100).toInt().coerceIn(0, 100)

        return com.arc2898.selftrack.model.StorageStats(
            totalBytes = totalBytes,
            freeBytes = freeBytes,
            usedBytes = usedBytes,
            systemBytes = 0L,
            appDataBytes = appDataBytesCache,
            usedPercent = usedPercent
        )
    }
}
