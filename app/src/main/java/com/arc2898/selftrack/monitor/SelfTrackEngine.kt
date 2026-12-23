package com.arc2898.selftrack.monitor

import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.os.SystemClock
import com.arc2898.selftrack.data.DailyDeviceStats
import com.arc2898.selftrack.data.PreferencesStore
import com.arc2898.selftrack.data.SelfTrackDatabaseHelper
import com.arc2898.selftrack.model.ActionSeverity
import com.arc2898.selftrack.model.BatteryHealthGrade
import com.arc2898.selftrack.model.BatteryHealthReport
import com.arc2898.selftrack.model.BatteryPoint
import com.arc2898.selftrack.model.BatterySession
import com.arc2898.selftrack.model.DeviceUsageSnapshot
import com.arc2898.selftrack.model.DiagnosticCheck
import com.arc2898.selftrack.model.NetworkPoint
import com.arc2898.selftrack.model.NetworkRange
import com.arc2898.selftrack.model.OptimizationAction
import com.arc2898.selftrack.model.SelfTrackSettings
import com.arc2898.selftrack.model.SimNetworkUsage
import com.arc2898.selftrack.model.SystemActionType
import com.arc2898.selftrack.model.TelemetryUiState
import com.arc2898.selftrack.model.TimeRange
import com.arc2898.selftrack.model.WifiNetworkUsage
import com.arc2898.selftrack.service.NotificationHelper
import com.arc2898.selftrack.util.Formatters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToLong

class SelfTrackEngine(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val persistenceMutex = Mutex()
    private val networkDeltaLock = Any()
    private var initialLoadJob: Job? = null
    @Volatile private var clearingData = false
    @Volatile private var dataGeneration = 0L

    val db = SelfTrackDatabaseHelper(appContext)
    val prefs = PreferencesStore(appContext)

    private val batteryCollector = BatteryCollector(appContext)
    private val networkCollector = NetworkCollector(appContext)
    private val deviceCollector = DeviceStatsCollector(appContext)
    private val storageCollector = StorageCollector(appContext)

    private val _uiState = MutableStateFlow(TelemetryUiState(settings = prefs.settings.value))
    val uiState: StateFlow<TelemetryUiState> = _uiState.asStateFlow()

    private val liveBatteryBuffer = ArrayDeque<BatteryPoint>(MAX_LIVE_POINTS)
    private val liveNetworkBuffer = ArrayDeque<NetworkPoint>(MAX_LIVE_POINTS)

    private data class PendingWifiDelta(
        val dayKey: String,
        val ssidKey: String,
        var displayName: String,
        var bssid: String,
        var rxBytes: Long = 0L,
        var txBytes: Long = 0L,
        var activeSeconds: Long = 0L,
        var peakRx: Long = 0L,
        var peakTx: Long = 0L,
        var lastSeenMs: Long = 0L
    )

    private data class PendingSimDelta(
        val dayKey: String,
        val simKey: String,
        var subId: Int,
        var slotIndex: Int,
        var displayName: String,
        var carrierName: String,
        var networkType: String,
        var rxBytes: Long = 0L,
        var txBytes: Long = 0L,
        var activeSeconds: Long = 0L,
        var peakRx: Long = 0L,
        var peakTx: Long = 0L,
        var lastSeenMs: Long = 0L
    )

    private val pendingWifiDeltas = ConcurrentHashMap<String, PendingWifiDelta>()
    private val pendingSimDeltas = ConcurrentHashMap<String, PendingSimDelta>()

    private var cachedWifiFromDb: List<WifiNetworkUsage> = emptyList()
    private var cachedSimFromDb: List<SimNetworkUsage> = emptyList()
    private var cachedSessions: List<BatterySession> = emptyList()

    private var currentDailyStats = DailyDeviceStats(dayKey = Formatters.dayKey())
    private var activeBatterySession: BatterySession? = null
    private var currentScreenSessionStartMs: Long = System.currentTimeMillis()
    private var lastScreenOnState: Boolean = true

    private var smoothedCapacityMah: Int = 0
    @Volatile
    private var lastBatteryIntent: Intent? = null
    private var lastSampleElapsedRealtimeMs: Long = 0L

    private var lastChargeAlertSessionStartMs: Long = -1L
    private var lastLowAlertSessionStartMs: Long = -1L
    private var lastOverheatAlertMs: Long = 0L

    private var loopJob: Job? = null
    private var tickCounter: Long = 0L

    @Volatile
    var isRunning: Boolean = false
        private set

    init {
        val designHint = batteryCollector.readDesignCapacityHintMah()
        if (designHint > 0 && prefs.settings.value.designBatteryMah == 4500) {
            prefs.update { it.copy(designBatteryMah = designHint) }
        }
        lastScreenOnState = deviceCollector.isScreenOn()
        loadInitialDataAsync()
    }

    private fun loadInitialDataAsync() {
        initialLoadJob = scope.launch(Dispatchers.IO) {
            val loadGeneration = dataGeneration
            val today = Formatters.dayKey()
            val dailySnapshot = db.getOrCreateDailyDeviceStats(today)
            val sessionSnapshot = db.getRecentBatterySessions(30)
            val perms = PermissionChecker.check(appContext)
            val appUsage = if (perms.usageAccessGranted) networkCollector.queryTodayAppUsage() else emptyList()
            val tetheringBytes = if (perms.usageAccessGranted) {
                networkCollector.queryTetheringUsage(NetworkRange.TODAY)
            } else null

            synchronized(this@SelfTrackEngine) {
                if (loadGeneration != dataGeneration || clearingData) return@synchronized
                currentDailyStats = dailySnapshot
                cachedSessions = sessionSnapshot
                refreshNetworkBreakdownFromDbLocked()
                refreshHistorySeriesLocked()
                _uiState.value = _uiState.value.copy(
                    batterySessions = cachedSessions,
                    appUsageList = appUsage,
                    permissions = perms,
                    tetheringUsageBytes = tetheringBytes ?: 0L,
                    tetheringUsageAvailable = tetheringBytes != null,
                    tetheringNetworkIdentifier = networkCollector.tetheringNetworkIdentifier()
                )
                if (!isRunning) sampleOnce()
            }
        }
    }

    @Synchronized
    fun startMonitoring() {
        if (isRunning) return
        isRunning = true
        networkCollector.start()
        currentScreenSessionStartMs = System.currentTimeMillis()
        lastScreenOnState = deviceCollector.isScreenOn()
        lastSampleElapsedRealtimeMs = SystemClock.elapsedRealtime()

        loopJob = scope.launch {
            initialLoadJob?.join()
            while (isActive && isRunning) {
                val loopStart = System.currentTimeMillis()
                runCatching { sampleOnce() }
                val elapsed = System.currentTimeMillis() - loopStart
                val sleepMs = (1000L - elapsed).coerceIn(150L, 1000L)
                delay(sleepMs)
            }
        }
    }

    @Synchronized
    fun stopMonitoring() {
        if (!isRunning) return
        isRunning = false
        loopJob?.cancel()
        loopJob = null
        networkCollector.stop()
        lastSampleElapsedRealtimeMs = 0L
        val flushGeneration = dataGeneration
        scope.launch(Dispatchers.IO) {
            flushAllToDb(flushGeneration)
        }
        _uiState.value = _uiState.value.copy(isMonitoring = false)
    }

    fun onBatteryBroadcast(intent: Intent) {
        lastBatteryIntent = intent
    }

    @Synchronized
    fun onScreenStateChanged(screenOn: Boolean, unlocked: Boolean = false) {
        if (clearingData) return
        val now = System.currentTimeMillis()
        if (screenOn != lastScreenOnState) {
            lastScreenOnState = screenOn
            currentScreenSessionStartMs = now
        }
        if (unlocked) {
            ensureTodayStats(now)
            currentDailyStats = currentDailyStats.copy(unlocks = currentDailyStats.unlocks + 1)
        }
    }

    fun refreshPermissionsAndUsage() {
        scope.launch(Dispatchers.IO) {
            val refreshGeneration = dataGeneration
            val perms = PermissionChecker.check(appContext)
            val apps = if (perms.usageAccessGranted) networkCollector.queryTodayAppUsage() else emptyList()
            val tetheringBytes = if (perms.usageAccessGranted) {
                networkCollector.queryTetheringUsage(_uiState.value.selectedNetworkBreakdownRange)
            } else null
            if (refreshGeneration == dataGeneration && !clearingData) {
                _uiState.value = _uiState.value.copy(
                    permissions = perms,
                    appUsageList = apps,
                    tetheringUsageBytes = tetheringBytes ?: 0L,
                    tetheringUsageAvailable = tetheringBytes != null,
                    tetheringNetworkIdentifier = networkCollector.tetheringNetworkIdentifier()
                )
            }
        }
    }

    fun selectBatteryRange(range: TimeRange) {
        _uiState.value = _uiState.value.copy(selectedBatteryRange = range)
        val generation = dataGeneration
        scope.launch(Dispatchers.IO) {
            val history = if (range == TimeRange.LIVE_1S) emptyList()
            else db.queryTelemetryHistory(System.currentTimeMillis() - rangeDurationMs(range)).first
            synchronized(this@SelfTrackEngine) {
                if (generation == dataGeneration && !clearingData) {
                    _uiState.value = _uiState.value.copy(historyBatterySeries = history)
                }
            }
        }
    }

    fun selectNetworkTimeRange(range: TimeRange) {
        _uiState.value = _uiState.value.copy(selectedNetworkTimeRange = range)
        val generation = dataGeneration
        scope.launch(Dispatchers.IO) {
            val history = if (range == TimeRange.LIVE_1S) emptyList()
            else db.queryTelemetryHistory(System.currentTimeMillis() - rangeDurationMs(range)).second
            synchronized(this@SelfTrackEngine) {
                if (generation == dataGeneration && !clearingData) {
                    _uiState.value = _uiState.value.copy(historyNetworkSeries = history)
                }
            }
        }
    }

    fun selectNetworkBreakdownRange(range: NetworkRange) {
        _uiState.value = _uiState.value.copy(selectedNetworkBreakdownRange = range)
        val generation = dataGeneration
        scope.launch(Dispatchers.IO) {
            persistenceMutex.withLock {
                if (generation != dataGeneration || clearingData) return@withLock
                flushPendingNetworkDeltasLocked()
                refreshNetworkBreakdownFromDbLocked()
                publishMergedNetworkLists()
                val tetheringBytes = if (_uiState.value.permissions.usageAccessGranted) {
                    networkCollector.queryTetheringUsage(range)
                } else null
                _uiState.value = _uiState.value.copy(
                    tetheringUsageBytes = tetheringBytes ?: 0L,
                    tetheringUsageAvailable = tetheringBytes != null,
                    tetheringNetworkIdentifier = networkCollector.tetheringNetworkIdentifier()
                )
            }
        }
    }

    fun updateSettings(transform: (SelfTrackSettings) -> SelfTrackSettings) {
        prefs.update(transform)
        _uiState.value = _uiState.value.copy(settings = prefs.settings.value)
    }

    fun runBatteryOptimizationAudit() {
        val state = _uiState.value
        val warnings = state.batteryHealth.recommendations.count {
            it.severity == ActionSeverity.WARNING
        }
        val summary = if (warnings == 0) {
            "No warning-level conditions were detected in the latest sample. The score is a telemetry heuristic, not an OEM battery-health test."
        } else {
            "Detected $warnings warning-level condition(s). Review the recommendations below; no device settings were changed."
        }
        _uiState.value = _uiState.value.copy(optimizerSummaryMessage = summary)
    }

    fun dismissOptimizerMessage() {
        _uiState.value = _uiState.value.copy(optimizerSummaryMessage = null)
    }

    @Synchronized
    fun clearAllTelemetryData() {
        clearingData = true
        dataGeneration += 1L
        val clearGeneration = dataGeneration
        scope.launch(Dispatchers.IO) {
            try {
                persistenceMutex.withLock {
                    if (clearGeneration != dataGeneration) return@withLock
                    synchronized(this@SelfTrackEngine) {
                        if (clearGeneration != dataGeneration) return@synchronized
                        synchronized(networkDeltaLock) {
                            pendingWifiDeltas.clear()
                            pendingSimDeltas.clear()
                        }
                        synchronized(liveBatteryBuffer) { liveBatteryBuffer.clear() }
                        synchronized(liveNetworkBuffer) { liveNetworkBuffer.clear() }
                        activeBatterySession = null
                        currentDailyStats = DailyDeviceStats(dayKey = Formatters.dayKey())
                        lastSampleElapsedRealtimeMs = SystemClock.elapsedRealtime()
                        currentScreenSessionStartMs = System.currentTimeMillis()
                        networkCollector.resetTetheringUsageBaseline()
                        db.clearAllData()
                        cachedSessions = emptyList()
                        cachedWifiFromDb = emptyList()
                        cachedSimFromDb = emptyList()
                        _uiState.value = _uiState.value.copy(
                            liveBatterySeries = emptyList(),
                            historyBatterySeries = emptyList(),
                            liveNetworkSeries = emptyList(),
                            historyNetworkSeries = emptyList(),
                            batterySessions = emptyList(),
                            wifiUsageList = emptyList(),
                            simUsageList = emptyList(),
                            tetheringUsageBytes = 0L,
                            tetheringUsageAvailable = false,
                            appUsageList = emptyList(),
                            deviceUsage = _uiState.value.deviceUsage.copy(
                                screenOnTodayMs = 0L,
                                screenOffTodayMs = 0L,
                                unlocksToday = 0,
                                currentScreenSessionMs = 0L
                            ),
                            totalWifiRxBytes = 0L,
                            totalWifiTxBytes = 0L,
                            totalMobileRxBytes = 0L,
                            totalMobileTxBytes = 0L
                        )
                    }
                }
            } finally {
                synchronized(this@SelfTrackEngine) {
                    if (clearGeneration == dataGeneration) clearingData = false
                }
            }
        }
    }

    fun exportSummaryText(): String {
        val s = _uiState.value
        return buildString {
            appendLine("=== Self Track Device Telemetry Report ===")
            appendLine("Generated: ${Formatters.formatDateTime(System.currentTimeMillis())}")
            appendLine()
            appendLine("[Battery]")
            appendLine("Level: ${s.battery.level}% (${s.battery.statusText}, ${s.battery.plugType.label})")
            appendLine("Current: ${Formatters.formatCurrentMa(s.battery.currentMa)} | Voltage: ${s.battery.voltageMv} mV | Power: ${Formatters.formatPowerWatts(s.battery.powerWatts)}")
            appendLine("Temperature: ${Formatters.formatTempC(s.battery.tempC)} | Health Score: ${s.batteryHealth.score}/100 (${s.batteryHealth.grade.label})")
            appendLine()
            appendLine("[Wi-Fi to Wi-Fi Usage (${s.selectedNetworkBreakdownRange.label})]")
            if (s.wifiUsageList.isEmpty()) {
                appendLine("No Wi-Fi networks recorded yet.")
            } else {
                s.wifiUsageList.forEach { w ->
                    appendLine("- ${w.displayName}: ${Formatters.formatBytes(w.totalBytes)} (↓${Formatters.formatBytes(w.rxBytes)} / ↑${Formatters.formatBytes(w.txBytes)}) • ${Formatters.formatDurationCompact(w.activeSeconds * 1000L)}")
                }
            }
            appendLine()
            val mobileRx = s.simUsageList.sumOf { it.rxBytes }
            val mobileTx = s.simUsageList.sumOf { it.txBytes }
            appendLine("[Aggregate Mobile Traffic (${s.selectedNetworkBreakdownRange.label})]")
            appendLine("RX: ${Formatters.formatBytes(mobileRx)} | TX: ${Formatters.formatBytes(mobileTx)} | Total: ${Formatters.formatBytes(mobileRx + mobileTx)}")
            appendLine("Active data subscription shown in the UI is context only; Android's public TrafficStats counters cannot attribute traffic per SIM.")
            appendLine()
            appendLine("[Hotspot & Tethering]")
            if (s.tetheringUsageAvailable) {
                appendLine("Total: ${Formatters.formatBytes(s.tetheringUsageBytes)}")
            } else {
                appendLine("Unavailable (requires Usage Access and supported NetworkStats provider).")
            }
            appendLine("Identifier: ${s.tetheringNetworkIdentifier}")
            appendLine("Android reports aggregate tethering traffic, not per-client totals.")
            appendLine()
            appendLine("[Device Usage Today]")

            appendLine("Screen On: ${Formatters.formatDurationCompact(s.deviceUsage.screenOnTodayMs)} | Screen Off: ${Formatters.formatDurationCompact(s.deviceUsage.screenOffTodayMs)} | Unlocks: ${s.deviceUsage.unlocksToday}")
            appendLine("RAM: ${s.deviceUsage.ramUsedMb}/${s.deviceUsage.ramTotalMb} MB | Suspend: ${s.deviceUsage.deepSleepPercent}%")
        }
    }

    @Synchronized
    private fun sampleOnce() {
        if (clearingData) return
        val now = System.currentTimeMillis()
        val elapsedNow = SystemClock.elapsedRealtime()
        val sampleDeltaMs = if (isRunning && lastSampleElapsedRealtimeMs > 0L) {
            (elapsedNow - lastSampleElapsedRealtimeMs).coerceAtLeast(0L)
        } else {
            0L
        }
        lastSampleElapsedRealtimeMs = elapsedNow
        val sampleDeltaSec = ((sampleDeltaMs + 500L) / 1_000L)
            .coerceAtMost(Int.MAX_VALUE.toLong())
            .toInt()
        fun bytesPerSecond(bytes: Long): Long {
            if (bytes <= 0L || sampleDeltaMs <= 0L) return 0L
            return (bytes.toDouble() * 1_000.0 / sampleDeltaMs.toDouble())
                .roundToLong()
                .coerceAtLeast(0L)
        }
        tickCounter++
        ensureTodayStats(now)

        val bat = batteryCollector.readSnapshot(lastBatteryIntent, now)
        val netTick = networkCollector.sampleSecond()
        val netPoint = NetworkPoint(
            timestampMs = now,
            wifiRxBytesPerSec = bytesPerSecond(netTick.wifiRxDelta),
            wifiTxBytesPerSec = bytesPerSecond(netTick.wifiTxDelta),
            mobileRxBytesPerSec = bytesPerSecond(netTick.mobileRxDelta),
            mobileTxBytesPerSec = bytesPerSecond(netTick.mobileTxDelta),
            wifiActive = netTick.wifiIdentity.active,
            mobileActive = netTick.simIdentity.active,
            wifiSsid = netTick.wifiIdentity.displayName,
            wifiLinkSpeedMbps = netTick.wifiIdentity.linkSpeedMbps,
            wifiRssiDbm = netTick.wifiIdentity.rssiDbm,
            mobileSimLabel = netTick.simIdentity.displayName,
            mobileNetworkType = netTick.simIdentity.networkTypeLabel,
            vpnActive = netTick.vpnActive
        )

        val screenOn = deviceCollector.isScreenOn()
        if (screenOn != lastScreenOnState) {
            lastScreenOnState = screenOn
            currentScreenSessionStartMs = now
        }
        if (screenOn) {
            currentDailyStats = currentDailyStats.copy(
                screenOnMs = currentDailyStats.screenOnMs + sampleDeltaMs
            )
        } else {
            currentDailyStats = currentDailyStats.copy(
                screenOffMs = currentDailyStats.screenOffMs + sampleDeltaMs
            )
        }
        if (sampleDeltaSec > 0 && bat.tempC >= 39.5f) {
            currentDailyStats = currentDailyStats.copy(
                thermalStressSec = currentDailyStats.thermalStressSec + sampleDeltaSec
            )
        }
        if (sampleDeltaSec > 0 && bat.isCharging && abs(bat.powerWatts) >= 14f) {
            currentDailyStats = currentDailyStats.copy(
                fastChargeSec = currentDailyStats.fastChargeSec + sampleDeltaSec
            )
        }

        // Accumulate separate Wi-Fi and aggregate mobile deltas atomically with periodic flushes.
        val sampleDayKey = Formatters.dayKey(now)
        synchronized(networkDeltaLock) {
            if (netTick.wifiIdentity.active) {
                val wifi = netTick.wifiIdentity
                val pendingKey = "$sampleDayKey|\${wifi.ssidKey}"
                val entry = pendingWifiDeltas.getOrPut(pendingKey) {
                    PendingWifiDelta(
                        dayKey = sampleDayKey,
                        ssidKey = wifi.ssidKey,
                        displayName = wifi.displayName,
                        bssid = wifi.bssid
                    )
                }
                entry.displayName = wifi.displayName
                if (wifi.bssid.isNotBlank()) entry.bssid = wifi.bssid
                entry.rxBytes += netTick.wifiRxDelta
                entry.txBytes += netTick.wifiTxDelta
                entry.activeSeconds += sampleDeltaSec.coerceAtLeast(0).toLong()
                entry.peakRx = maxOf(entry.peakRx, bytesPerSecond(netTick.wifiRxDelta))
                entry.peakTx = maxOf(entry.peakTx, bytesPerSecond(netTick.wifiTxDelta))
                entry.lastSeenMs = now
            }

            if (netTick.simIdentity.active || netTick.mobileRxDelta > 0L || netTick.mobileTxDelta > 0L) {
                val sim = netTick.simIdentity
                val pendingKey = "$sampleDayKey|\${sim.simKey}"
                val entry = pendingSimDeltas.getOrPut(pendingKey) {
                    PendingSimDelta(
                        dayKey = sampleDayKey,
                        simKey = sim.simKey,
                        subId = sim.subscriptionId,
                        slotIndex = sim.slotIndex,
                        displayName = sim.displayName,
                        carrierName = sim.carrierName,
                        networkType = sim.networkTypeLabel
                    )
                }
                entry.displayName = sim.displayName
                entry.carrierName = sim.carrierName
                entry.networkType = sim.networkTypeLabel
                entry.rxBytes += netTick.mobileRxDelta
                entry.txBytes += netTick.mobileTxDelta
                if (netTick.simIdentity.active) {
                    entry.activeSeconds += sampleDeltaSec.coerceAtLeast(0).toLong()
                }
                entry.peakRx = maxOf(entry.peakRx, bytesPerSecond(netTick.mobileRxDelta))
                entry.peakTx = maxOf(entry.peakTx, bytesPerSecond(netTick.mobileTxDelta))
                entry.lastSeenMs = now
            }
        }

        // Update ring buffers
        val liveBatSnap: List<BatteryPoint>
        synchronized(liveBatteryBuffer) {
            if (liveBatteryBuffer.size >= MAX_LIVE_POINTS) liveBatteryBuffer.removeFirst()
            liveBatteryBuffer.addLast(bat)
            liveBatSnap = liveBatteryBuffer.toList()
        }

        val liveNetSnap: List<NetworkPoint>
        synchronized(liveNetworkBuffer) {
            if (liveNetworkBuffer.size >= MAX_LIVE_POINTS) liveNetworkBuffer.removeFirst()
            liveNetworkBuffer.addLast(netPoint)
            liveNetSnap = liveNetworkBuffer.toList()
        }

        // Update active battery charge/drain session
        updateBatterySession(bat, screenOn, now, sampleDeltaMs)

        // Check smart alerts
        evaluateBatteryAlerts(bat, now)

        // Device snapshot
        val (ramUsed, ramTotal) = deviceCollector.readMemoryMb()
        val (storageUsed, storageTotal) = deviceCollector.readStorageGb()
        val (uptime, elapsed, deepSleep) = deviceCollector.readUptimeAndDeepSleep()
        val powerSave = deviceCollector.isPowerSaveMode()

        val deviceSnap = DeviceUsageSnapshot(
            timestampMs = now,
            screenOn = screenOn,
            screenOnTodayMs = currentDailyStats.screenOnMs,
            screenOffTodayMs = currentDailyStats.screenOffMs,
            unlocksToday = currentDailyStats.unlocks,
            currentScreenSessionMs = (now - currentScreenSessionStartMs).coerceAtLeast(0L),
            ramUsedMb = ramUsed,
            ramTotalMb = ramTotal,
            storageUsedGb = storageUsed,
            storageTotalGb = storageTotal,
            uptimeMs = uptime,
            elapsedRealtimeMs = elapsed,
            deepSleepPercent = deepSleep,
            isPowerSaveMode = powerSave
        )

        val perms = if (tickCounter % 5L == 0L) PermissionChecker.check(appContext) else _uiState.value.permissions
        val healthReport = buildBatteryHealthReport(bat, liveBatSnap, deviceSnap, netPoint, perms)

        // Periodic DB persistence on IO dispatcher
        if (tickCounter % 5L == 0L) {
            val shouldInsertSample = tickCounter % 10L == 0L
            val shouldRefreshHistory = tickCounter % 30L == 0L
            val persistenceGeneration = dataGeneration
            scope.launch(Dispatchers.IO) {
                persistenceMutex.withLock {
                    if (persistenceGeneration != dataGeneration || clearingData) return@withLock
                    flushPendingNetworkDeltasLocked()
                    val statsSnapshot = synchronized(this@SelfTrackEngine) { currentDailyStats }
                    db.saveDailyDeviceStats(statsSnapshot)
                    synchronized(this@SelfTrackEngine) {
                        activeBatterySession?.let { session ->
                            val id = db.upsertBatterySession(session)
                            if (session.id == 0L) {
                                activeBatterySession = session.copy(id = id)
                            }
                        }
                    }
                    if (shouldInsertSample) {
                        db.insertSample(bat, netPoint, screenOn)
                    }
                    refreshNetworkBreakdownFromDbLocked()
                    if (shouldRefreshHistory) {
                        cachedSessions = db.getRecentBatterySessions(30)
                        refreshHistorySeriesLocked()
                        val apps = if (perms.usageAccessGranted) {
                            networkCollector.queryTodayAppUsage()
                        } else {
                            emptyList()
                        }
                        val tetheringBytes = if (perms.usageAccessGranted) {
                            networkCollector.queryTetheringUsage(_uiState.value.selectedNetworkBreakdownRange)
                        } else {
                            null
                        }
                        _uiState.value = _uiState.value.copy(
                            appUsageList = apps,
                            tetheringUsageBytes = tetheringBytes ?: 0L,
                            tetheringUsageAvailable = tetheringBytes != null,
                            tetheringNetworkIdentifier = networkCollector.tetheringNetworkIdentifier()
                        )
                    }
                }
            }
        }

        // Merge DB totals + pending deltas for instant 1s UI accuracy
        val (mergedWifi, mergedSim) = computeMergedNetworkLists(
            activeWifiKey = if (netTick.wifiIdentity.active) netTick.wifiIdentity.ssidKey else null,
            activeSimKey = if (netTick.simIdentity.active) netTick.simIdentity.simKey else null
        )

        _uiState.value = _uiState.value.copy(
            isMonitoring = isRunning,
            tickCount = tickCounter,
            lastUpdateMs = now,
            battery = bat,
            batteryHealth = healthReport,
            liveBatterySeries = liveBatSnap,
            batterySessions = cachedSessions,
            network = netPoint,
            liveNetworkSeries = liveNetSnap,
            wifiUsageList = mergedWifi,
            simUsageList = mergedSim,
            totalWifiRxBytes = mergedWifi.sumOf { it.rxBytes },
            totalWifiTxBytes = mergedWifi.sumOf { it.txBytes },
            totalMobileRxBytes = mergedSim.sumOf { it.rxBytes },
            totalMobileTxBytes = mergedSim.sumOf { it.txBytes },
            deviceUsage = deviceSnap,
            storage = storageCollector.readStorageStats(),
            settings = prefs.settings.value,
            permissions = perms
        )
    }

    @Synchronized
    private fun ensureTodayStats(nowMs: Long) {
        val today = Formatters.dayKey(nowMs)
        if (currentDailyStats.dayKey != today) {
            val previousDay = currentDailyStats
            val rolloverGeneration = dataGeneration
            scope.launch(Dispatchers.IO) {
                persistenceMutex.withLock {
                    if (rolloverGeneration != dataGeneration || clearingData) return@withLock
                    flushPendingNetworkDeltasLocked()
                    db.saveDailyDeviceStats(previousDay)
                }
            }
            currentDailyStats = DailyDeviceStats(dayKey = today)
        }
    }

    private fun updateBatterySession(
        bat: BatteryPoint,
        screenOn: Boolean,
        nowMs: Long,
        sampleDeltaMs: Long
    ) {
        val current = activeBatterySession
        if (current == null) {
            activeBatterySession = BatterySession(
                isCharging = bat.isCharging,
                startTimeMs = nowMs,
                endTimeMs = nowMs,
                startLevel = bat.level,
                endLevel = bat.level,
                avgPowerWatts = abs(bat.powerWatts),
                peakTempC = bat.tempC,
                minTempC = bat.tempC,
                plugType = bat.plugType,
                screenOnDuringSessionMs = if (screenOn) sampleDeltaMs else 0L,
                sampleCount = 1
            )
            return
        }

        if (current.isCharging != bat.isCharging) {
            // Transition! Save old session if >= 5s
            val finalized = current.copy(endTimeMs = nowMs)
            if (finalized.durationMs >= 5000L) {
                val sessionGeneration = dataGeneration
                scope.launch(Dispatchers.IO) {
                    persistenceMutex.withLock {
                        if (sessionGeneration != dataGeneration || clearingData) return@withLock
                        db.upsertBatterySession(finalized)
                        cachedSessions = db.getRecentBatterySessions(30)
                    }
                }
            }
            if (!bat.isCharging && bat.level <= 15) {
                currentDailyStats = currentDailyStats.copy(
                    deepDischargeEvents = currentDailyStats.deepDischargeEvents + 1
                )
            }
            activeBatterySession = BatterySession(
                isCharging = bat.isCharging,
                startTimeMs = nowMs,
                endTimeMs = nowMs,
                startLevel = bat.level,
                endLevel = bat.level,
                avgPowerWatts = abs(bat.powerWatts),
                peakTempC = bat.tempC,
                minTempC = bat.tempC,
                plugType = bat.plugType,
                screenOnDuringSessionMs = if (screenOn) sampleDeltaMs else 0L,
                sampleCount = 1
            )
        } else {
            val n = current.sampleCount + 1
            val newAvg = ((current.avgPowerWatts * current.sampleCount) + abs(bat.powerWatts)) / n
            activeBatterySession = current.copy(
                endTimeMs = nowMs,
                endLevel = bat.level,
                avgPowerWatts = newAvg,
                peakTempC = maxOf(current.peakTempC, bat.tempC),
                minTempC = minOf(current.minTempC, bat.tempC),
                plugType = if (bat.plugType != com.arc2898.selftrack.model.PlugType.NONE) bat.plugType else current.plugType,
                screenOnDuringSessionMs = current.screenOnDuringSessionMs + if (screenOn) sampleDeltaMs else 0L,
                sampleCount = n
            )
        }
    }

    private fun evaluateBatteryAlerts(bat: BatteryPoint, nowMs: Long) {
        val cfg = prefs.settings.value
        val sessStart = activeBatterySession?.startTimeMs ?: nowMs

        if (cfg.chargeTargetAlertEnabled && bat.isCharging && bat.level >= cfg.chargeTargetPercent) {
            if (lastChargeAlertSessionStartMs != sessStart) {
                lastChargeAlertSessionStartMs = sessStart
                NotificationHelper.postBatteryAlert(
                    appContext,
                    NotificationHelper.AlertType.CHARGE_TARGET,
                    "Charge Target Reached (${bat.level}%)",
                    "Battery reached ${cfg.chargeTargetPercent}%. Unplugging now helps preserve long-term Li-ion battery health."
                )
            }
        }

        if (cfg.overheatAlertEnabled && bat.tempC >= cfg.overheatTempC) {
            if (nowMs - lastOverheatAlertMs >= 10 * 60 * 1000L) {
                lastOverheatAlertMs = nowMs
                NotificationHelper.postBatteryAlert(
                    appContext,
                    NotificationHelper.AlertType.OVERHEAT,
                    "Battery Temperature High (${Formatters.formatTempC(bat.tempC)})",
                    "High temperature accelerates battery wear. Pause heavy apps or unplug fast charger briefly."
                )
            }
        }

        if (cfg.lowBatteryAlertEnabled && !bat.isCharging && bat.level <= cfg.lowBatteryPercent) {
            if (lastLowAlertSessionStartMs != sessStart) {
                lastLowAlertSessionStartMs = sessStart
                NotificationHelper.postBatteryAlert(
                    appContext,
                    NotificationHelper.AlertType.LOW_BATTERY,
                    "Low Battery (${bat.level}%)",
                    "Avoid deep discharge below 15% when possible. Enable Battery Saver to extend remaining runtime."
                )
            }
        }
    }

    private fun buildBatteryHealthReport(
        bat: BatteryPoint,
        liveSeries: List<BatteryPoint>,
        device: DeviceUsageSnapshot,
        net: NetworkPoint,
        perms: com.arc2898.selftrack.model.PermissionStatus
    ): BatteryHealthReport {
        val cfg = prefs.settings.value
        val designMah = cfg.designBatteryMah.coerceAtLeast(1500)

        if (bat.chargeCounterMah > 100f && bat.level >= 8) {
            val rawEst = ((bat.chargeCounterMah / bat.level) * 100f).toInt()
            if (rawEst in (designMah / 3)..(designMah * 2)) {
                smoothedCapacityMah = if (smoothedCapacityMah == 0) rawEst
                else ((smoothedCapacityMah * 9) + rawEst) / 10
            }
        }

        val estCap = smoothedCapacityMah
        val retentionPct = if (estCap > 0) {
            ((estCap * 100f) / designMah).toInt().coerceIn(50, 105)
        } else {
            -1
        }
        val capacityForRate = estCap.takeIf { it > 0 } ?: designMah

        // Rate %/hr uses measured capacity when the OS reports it, otherwise design capacity.
        val currentBasedRate = if (abs(bat.currentMa) > 20f) {
            (bat.currentMa / capacityForRate.toFloat()) * 100f
        } else {
            0f
        }

        val slopeRate = if (liveSeries.size >= 30) {
            val first = liveSeries.first()
            val dtHours = (bat.timestampMs - first.timestampMs) / 3_600_000f
            if (dtHours > 0.005f) (bat.level - first.level) / dtHours else 0f
        } else {
            0f
        }

        val ratePerHr = when {
            abs(currentBasedRate) > 0.5f -> currentBasedRate
            else -> slopeRate
        }

        val estRemainingMs = when {
            bat.isCharging && bat.osChargeTimeRemainingMs > 0L -> bat.osChargeTimeRemainingMs
            bat.isCharging && ratePerHr > 1f -> {
                val pctLeft = (100 - bat.level).coerceAtLeast(0)
                ((pctLeft / ratePerHr) * 3_600_000f).toLong()
            }
            !bat.isCharging && ratePerHr < -1f -> {
                ((bat.level / abs(ratePerHr)) * 3_600_000f).toLong()
            }
            else -> -1L
        }

        // Compute Battery Health Score (0-100)
        var score = 100
        if (bat.healthCode != BatteryManager.BATTERY_HEALTH_GOOD) score -= 25
        if (retentionPct in 0..94) score -= ((95 - retentionPct).coerceAtMost(25))
        val thermalMin = currentDailyStats.thermalStressSec / 60
        if (thermalMin > 0) score -= (thermalMin / 2).coerceAtMost(15)
        if (bat.tempC >= 40f) score -= 8 else if (bat.tempC >= 37f) score -= 3
        if (!bat.isCharging && bat.level < 15) score -= 5
        if (bat.isCharging && bat.level >= 98 && bat.plugType == com.arc2898.selftrack.model.PlugType.AC) score -= 2
        score = score.coerceIn(25, 100)

        val grade = when {
            score >= 85 -> BatteryHealthGrade.EXCELLENT
            score >= 70 -> BatteryHealthGrade.GOOD
            score >= 50 -> BatteryHealthGrade.FAIR
            else -> BatteryHealthGrade.POOR
        }

        val checks = listOf(
            DiagnosticCheck(
                title = "Thermal Condition",
                detail = if (bat.tempC < 38f) "Cool & safe (${Formatters.formatTempC(bat.tempC)})"
                else "Warm (${Formatters.formatTempC(bat.tempC)}) — keep below 38°C",
                isOptimal = bat.tempC < 38f
            ),
            DiagnosticCheck(
                title = "Charge Level Zone",
                detail = if (bat.level in 20..85) "Optimal 20%–85% range (${bat.level}%)"
                else if (bat.level < 20) "Low charge (${bat.level}%) — avoid deep drain"
                else "High charge (${bat.level}%) — unplug near ${cfg.chargeTargetPercent}%",
                isOptimal = bat.level in 20..85
            ),
            DiagnosticCheck(
                title = "OS Battery Health",
                detail = "Hardware status: ${bat.healthLabel} (${bat.technology})",
                isOptimal = bat.healthCode == BatteryManager.BATTERY_HEALTH_GOOD
            ),
            DiagnosticCheck(
                title = "Power Draw / Charge Rate",
                detail = if (bat.isCharging) "Charging at ${Formatters.formatPowerWatts(bat.powerWatts)}"
                else if (abs(ratePerHr) <= 14f) "Balanced drain (${String.format("%.1f", abs(ratePerHr))}%/hr)"
                else "High drain (${String.format("%.1f", abs(ratePerHr))}%/hr)",
                isOptimal = bat.isCharging || abs(ratePerHr) <= 14f
            ),
            DiagnosticCheck(
                title = "Dual Radio Efficiency",
                detail = if (net.wifiActive && net.mobileActive) "Wi-Fi & Mobile both active simultaneously"
                else "Single active radio path",
                isOptimal = !(net.wifiActive && net.mobileActive)
            )
        )

        val recs = mutableListOf<OptimizationAction>()
        if (bat.tempC >= 38.5f) {
            recs += OptimizationAction(
                id = "temp_high",
                title = "Reduce Battery Heat (${Formatters.formatTempC(bat.tempC)})",
                subtitle = "Close intensive tasks, lower screen brightness, or pause fast charging.",
                severity = ActionSeverity.WARNING,
                actionType = SystemActionType.DISPLAY_SETTINGS
            )
        }
        if (!bat.isCharging && (abs(ratePerHr) > 15f || bat.level <= 20) && !device.isPowerSaveMode) {
            recs += OptimizationAction(
                id = "enable_saver",
                title = "Enable System Battery Saver",
                subtitle = "Current drain is ${String.format("%.1f", abs(ratePerHr))}%/hr. Battery Saver limits background wakeups.",
                severity = ActionSeverity.WARNING,
                actionType = SystemActionType.BATTERY_SAVER_SETTINGS
            )
        }
        if (net.wifiActive && net.mobileActive) {
            recs += OptimizationAction(
                id = "dual_radio",
                title = "Dual Network Active (Wi-Fi + Mobile)",
                subtitle = "Both radios are active simultaneously; disabling Mobile Data while on trusted Wi-Fi saves battery.",
                severity = ActionSeverity.SUGGESTION,
                actionType = SystemActionType.MOBILE_DATA_SETTINGS
            )
        }
        if (!cfg.chargeTargetAlertEnabled) {
            recs += OptimizationAction(
                id = "charge_limit_alert",
                title = "Enable Smart 85% Charge Alert",
                subtitle = "Shows a reminder at your chosen charge target. FT-track cannot limit or stop hardware charging.",
                severity = ActionSeverity.SUGGESTION,
                actionType = SystemActionType.ENABLE_CHARGE_LIMIT
            )
        }
        if (!perms.ignoringBatteryOptimizations) {
            recs += OptimizationAction(
                id = "keep_monitor_alive",
                title = "Allow Continuous Background Monitoring",
                subtitle = "Exempt Self Track from OEM battery killer so 1-second tracking never drops.",
                severity = ActionSeverity.INFO,
                actionType = SystemActionType.IGNORE_BATTERY_OPT
            )
        }

        return BatteryHealthReport(
            score = score,
            grade = grade,
            estimatedCapacityMah = estCap,
            designCapacityMah = designMah,
            capacityRetentionPercent = retentionPct,
            ratePercentPerHour = ratePerHr,
            estimatedTimeRemainingMs = estRemainingMs,
            thermalStressMinutesToday = thermalMin,
            fastChargeMinutesToday = currentDailyStats.fastChargeSec / 60,
            deepDischargeEventsToday = currentDailyStats.deepDischargeEvents,
            diagnosticChecks = checks,
            recommendations = recs
        )
    }

    private fun flushPendingNetworkDeltasLocked() {
        val (wifiBatch, simBatch) = synchronized(networkDeltaLock) {
            val wifi = pendingWifiDeltas.mapValues { it.value.copy() }
            val sim = pendingSimDeltas.mapValues { it.value.copy() }
            pendingWifiDeltas.clear()
            pendingSimDeltas.clear()
            wifi to sim
        }

        for ((pendingKey, delta) in wifiBatch) {
            if (delta.rxBytes <= 0L && delta.txBytes <= 0L && delta.activeSeconds <= 0L) continue
            runCatching {
                db.addWifiUsageDelta(
                    dayKey = delta.dayKey,
                    ssidKey = delta.ssidKey,
                    displayName = delta.displayName,
                    bssid = delta.bssid,
                    rxDelta = delta.rxBytes,
                    txDelta = delta.txBytes,
                    activeSecDelta = delta.activeSeconds,
                    rxRateBps = delta.peakRx,
                    txRateBps = delta.peakTx,
                    nowMs = delta.lastSeenMs
                )
            }.onFailure {
                synchronized(networkDeltaLock) {
                    val current = pendingWifiDeltas[pendingKey]
                    if (current == null) {
                        pendingWifiDeltas[pendingKey] = delta.copy()
                    } else {
                        current.rxBytes += delta.rxBytes
                        current.txBytes += delta.txBytes
                        current.activeSeconds += delta.activeSeconds
                        current.peakRx = maxOf(current.peakRx, delta.peakRx)
                        current.peakTx = maxOf(current.peakTx, delta.peakTx)
                        current.lastSeenMs = maxOf(current.lastSeenMs, delta.lastSeenMs)
                        if (current.displayName.isBlank()) current.displayName = delta.displayName
                        if (current.bssid.isBlank()) current.bssid = delta.bssid
                    }
                }
            }
        }

        for ((pendingKey, delta) in simBatch) {
            if (delta.rxBytes <= 0L && delta.txBytes <= 0L && delta.activeSeconds <= 0L) continue
            runCatching {
                db.addSimUsageDelta(
                    dayKey = delta.dayKey,
                    simKey = delta.simKey,
                    subId = delta.subId,
                    slotIndex = delta.slotIndex,
                    displayName = delta.displayName,
                    carrierName = delta.carrierName,
                    networkType = delta.networkType,
                    rxDelta = delta.rxBytes,
                    txDelta = delta.txBytes,
                    activeSecDelta = delta.activeSeconds,
                    rxRateBps = delta.peakRx,
                    txRateBps = delta.peakTx,
                    nowMs = delta.lastSeenMs
                )
            }.onFailure {
                synchronized(networkDeltaLock) {
                    val current = pendingSimDeltas[pendingKey]
                    if (current == null) {
                        pendingSimDeltas[pendingKey] = delta.copy()
                    } else {
                        current.rxBytes += delta.rxBytes
                        current.txBytes += delta.txBytes
                        current.activeSeconds += delta.activeSeconds
                        current.peakRx = maxOf(current.peakRx, delta.peakRx)
                        current.peakTx = maxOf(current.peakTx, delta.peakTx)
                        current.lastSeenMs = maxOf(current.lastSeenMs, delta.lastSeenMs)
                        if (current.displayName.isBlank()) current.displayName = delta.displayName
                        if (current.carrierName.isBlank()) current.carrierName = delta.carrierName
                        if (current.networkType.isBlank()) current.networkType = delta.networkType
                    }
                }
            }
        }
    }

    private suspend fun flushAllToDb(generation: Long) {
        persistenceMutex.withLock {
            if (generation != dataGeneration || clearingData) return@withLock
            flushPendingNetworkDeltasLocked()
            val statsSnapshot = synchronized(this@SelfTrackEngine) { currentDailyStats }
            db.saveDailyDeviceStats(statsSnapshot)
            synchronized(this@SelfTrackEngine) {
                activeBatterySession?.let { session ->
                    val id = db.upsertBatterySession(session)
                    if (session.id == 0L) {
                        activeBatterySession = session.copy(id = id)
                    }
                }
            }
        }
    }

    private fun refreshNetworkBreakdownFromDbLocked() {
        val range = _uiState.value.selectedNetworkBreakdownRange
        cachedWifiFromDb = db.getWifiUsage(range, null)
        cachedSimFromDb = db.getSimUsage(range, null)
    }

    private fun refreshHistorySeriesLocked() {
        val now = System.currentTimeMillis()
        val batRange = _uiState.value.selectedBatteryRange
        val netRange = _uiState.value.selectedNetworkTimeRange

        val batHist = if (batRange != TimeRange.LIVE_1S) {
            db.queryTelemetryHistory(now - rangeDurationMs(batRange)).first
        } else {
            emptyList()
        }

        val netHist = if (netRange != TimeRange.LIVE_1S) {
            db.queryTelemetryHistory(now - rangeDurationMs(netRange)).second
        } else {
            emptyList()
        }

        _uiState.value = _uiState.value.copy(
            historyBatterySeries = batHist,
            historyNetworkSeries = netHist
        )
    }

    private fun rangeDurationMs(range: TimeRange): Long = when (range) {
        TimeRange.LIVE_1S -> 5L * 60L * 1000L
        TimeRange.ONE_HOUR -> 60L * 60L * 1000L
        TimeRange.TWENTY_FOUR_HOURS -> 24L * 3600L * 1000L
        TimeRange.SEVEN_DAYS -> 7L * 24L * 3600L * 1000L
    }

    private fun publishMergedNetworkLists() {
        val net = _uiState.value.network
        val activeWifiKey = cachedWifiFromDb.firstOrNull { it.displayName == net.wifiSsid }?.ssidKey
        val activeSimKey = cachedSimFromDb.firstOrNull { it.displayName == net.mobileSimLabel }?.simKey
        val (wList, sList) = computeMergedNetworkLists(activeWifiKey, activeSimKey)
        _uiState.value = _uiState.value.copy(
            wifiUsageList = wList,
            simUsageList = sList,
            totalWifiRxBytes = wList.sumOf { it.rxBytes },
            totalWifiTxBytes = wList.sumOf { it.txBytes },
            totalMobileRxBytes = sList.sumOf { it.rxBytes },
            totalMobileTxBytes = sList.sumOf { it.txBytes }
        )
    }

    private fun computeMergedNetworkLists(
        activeWifiKey: String?,
        activeSimKey: String?
    ): Pair<List<WifiNetworkUsage>, List<SimNetworkUsage>> {
        val (pendingWifiSnapshot, pendingSimSnapshot) = synchronized(networkDeltaLock) {
            pendingWifiDeltas.mapValues { it.value.copy() } to pendingSimDeltas.mapValues { it.value.copy() }
        }
        val wifiMap = LinkedHashMap<String, WifiNetworkUsage>()
        for (item in cachedWifiFromDb) {
            wifiMap[item.ssidKey] = item.copy(isCurrentlyActive = item.ssidKey == activeWifiKey)
        }
        for ((_, p) in pendingWifiSnapshot) {
            val key = p.ssidKey
            val existing = wifiMap[key]
            wifiMap[key] = if (existing != null) {
                existing.copy(
                    displayName = p.displayName.ifBlank { existing.displayName },
                    bssid = p.bssid.ifBlank { existing.bssid },
                    rxBytes = existing.rxBytes + p.rxBytes,
                    txBytes = existing.txBytes + p.txBytes,
                    activeSeconds = existing.activeSeconds + p.activeSeconds,
                    peakRxBytesPerSec = maxOf(existing.peakRxBytesPerSec, p.peakRx),
                    peakTxBytesPerSec = maxOf(existing.peakTxBytesPerSec, p.peakTx),
                    lastSeenMs = maxOf(existing.lastSeenMs, p.lastSeenMs),
                    isCurrentlyActive = key == activeWifiKey
                )
            } else {
                WifiNetworkUsage(
                    ssidKey = key,
                    displayName = p.displayName,
                    bssid = p.bssid,
                    rxBytes = p.rxBytes,
                    txBytes = p.txBytes,
                    activeSeconds = p.activeSeconds,
                    peakRxBytesPerSec = p.peakRx,
                    peakTxBytesPerSec = p.peakTx,
                    lastSeenMs = p.lastSeenMs,
                    isCurrentlyActive = key == activeWifiKey
                )
            }
        }

        val simMap = LinkedHashMap<String, SimNetworkUsage>()
        for (item in cachedSimFromDb) {
            simMap[item.simKey] = item.copy(isCurrentlyActive = item.simKey == activeSimKey)
        }
        for ((_, p) in pendingSimSnapshot) {
            val key = p.simKey
            val existing = simMap[key]
            simMap[key] = if (existing != null) {
                existing.copy(
                    displayName = p.displayName.ifBlank { existing.displayName },
                    carrierName = p.carrierName.ifBlank { existing.carrierName },
                    networkTypeLabel = p.networkType.ifBlank { existing.networkTypeLabel },
                    rxBytes = existing.rxBytes + p.rxBytes,
                    txBytes = existing.txBytes + p.txBytes,
                    activeSeconds = existing.activeSeconds + p.activeSeconds,
                    peakRxBytesPerSec = maxOf(existing.peakRxBytesPerSec, p.peakRx),
                    peakTxBytesPerSec = maxOf(existing.peakTxBytesPerSec, p.peakTx),
                    lastSeenMs = maxOf(existing.lastSeenMs, p.lastSeenMs),
                    isCurrentlyActive = key == activeSimKey
                )
            } else {
                SimNetworkUsage(
                    simKey = key,
                    subscriptionId = p.subId,
                    slotIndex = p.slotIndex,
                    displayName = p.displayName,
                    carrierName = p.carrierName,
                    networkTypeLabel = p.networkType,
                    rxBytes = p.rxBytes,
                    txBytes = p.txBytes,
                    activeSeconds = p.activeSeconds,
                    peakRxBytesPerSec = p.peakRx,
                    peakTxBytesPerSec = p.peakTx,
                    lastSeenMs = p.lastSeenMs,
                    isCurrentlyActive = key == activeSimKey
                )
            }
        }

        val sortedWifi = wifiMap.values.sortedWith(
            compareByDescending<WifiNetworkUsage> { it.isCurrentlyActive }
                .thenByDescending { it.totalBytes }
        )
        val sortedSim = simMap.values.sortedWith(
            compareByDescending<SimNetworkUsage> { it.isCurrentlyActive }
                .thenByDescending { it.totalBytes }
                .thenBy { it.slotIndex }
        )
        return sortedWifi to sortedSim
    }

    companion object {
        private const val MAX_LIVE_POINTS = 300
    }
}
