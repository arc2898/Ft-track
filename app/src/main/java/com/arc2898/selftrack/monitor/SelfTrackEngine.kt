package com.arc2898.selftrack.monitor

import android.content.Context
import android.content.Intent
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.SystemClock
import com.arc2898.selftrack.data.DailyDeviceStats
import com.arc2898.selftrack.data.PersistBatch
import com.arc2898.selftrack.data.PreferencesStore
import com.arc2898.selftrack.data.SampleWrite
import com.arc2898.selftrack.data.SelfTrackDatabaseHelper
import com.arc2898.selftrack.data.SimDeltaWrite
import com.arc2898.selftrack.data.WifiDeltaWrite
import com.arc2898.selftrack.model.ActionSeverity
import com.arc2898.selftrack.model.AppUsageItem
import com.arc2898.selftrack.model.BatteryHealthGrade
import com.arc2898.selftrack.model.BatteryHealthReport
import com.arc2898.selftrack.model.BatteryPoint
import com.arc2898.selftrack.model.BatterySession
import com.arc2898.selftrack.model.DeviceUsageSnapshot
import com.arc2898.selftrack.model.DiagnosticCheck
import com.arc2898.selftrack.model.NetworkLabResult
import com.arc2898.selftrack.model.NetworkLabTestKind
import com.arc2898.selftrack.model.NetworkPoint
import com.arc2898.selftrack.model.NetworkRange
import com.arc2898.selftrack.model.NetworkTransportState
import com.arc2898.selftrack.model.OptimizationAction
import com.arc2898.selftrack.model.PlugType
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
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * Core sampling engine.
 *
 * Threading model — a deliberate single-writer design:
 *
 *  * [stateDispatcher] is a single thread. Every mutable field of this class
 *    (buffers, pending deltas, daily stats, the active battery session, caches)
 *    is touched only from coroutines running on it, so no field needs locking
 *    and no read can observe a half-updated value.
 *  * [dbDispatcher] is a separate single thread that applies [PersistBatch]es in
 *    submission order. Batches are immutable snapshots captured on the state
 *    thread, so a database write never reads live engine state.
 *  * UI state is a [MutableStateFlow]; every mutation goes through
 *    [MutableStateFlow.update] so concurrent writers cannot lose updates.
 */
class SelfTrackEngine(context: Context) {
    private val appContext = context.applicationContext

    /** Single writer for all engine state. See class doc. */
    private val stateExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "selftrack-state").apply { isDaemon = true }
    }
    private val stateDispatcher = stateExecutor.asCoroutineDispatcher()

    /** Ordered queue for database writes. See class doc. */
    private val dbExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "selftrack-db").apply { isDaemon = true }
    }
    private val dbDispatcher = dbExecutor.asCoroutineDispatcher()

    /** Logs background failures instead of letting them crash the app. */
    private val coroutineExceptionHandler = kotlinx.coroutines.CoroutineExceptionHandler { _, throwable ->
        android.util.Log.e("SelfTrackEngine", "background task failed", throwable)
        runCatching { _uiState.update { it.copy(monitoringError = "Internal error; monitoring continues.") } }
    }

    private val scope = CoroutineScope(SupervisorJob() + coroutineExceptionHandler)

    val db = SelfTrackDatabaseHelper(appContext)
    val prefs = PreferencesStore(appContext)

    private val batteryCollector = BatteryCollector(appContext)
    private val networkCollector = NetworkCollector(appContext)
    private val deviceCollector = DeviceStatsCollector(appContext)

    /** Separate alerts & warnings engine; collectors only feed it telemetry. */
    val alertEngine = com.arc2898.selftrack.alerts.AlertEngine(
        context = appContext,
        db = db,
        familyDeviceIds = { emptyList() }
    )

    private val _uiState = MutableStateFlow(TelemetryUiState(settings = prefs.settings.value))
    val uiState: StateFlow<TelemetryUiState> = _uiState.asStateFlow()

    // --- state-thread-owned mutable state -----------------------------------

    private val liveBatteryBuffer = ArrayDeque<BatteryPoint>(MAX_LIVE_POINTS)
    private val liveNetworkBuffer = ArrayDeque<NetworkPoint>(MAX_LIVE_POINTS)

    /**
     * A pending per-network delta. Not thread-safe by design: it is only ever
     * touched on [stateDispatcher], and it is converted into an immutable
     * [WifiDeltaWrite]/[SimDeltaWrite] before any I/O sees it.
     *
     * [activeMs] accumulates real elapsed milliseconds; whole seconds are split
     * off at drain time and the sub-second remainder stays in the entry, so
     * batching never loses time.
     */
    private class PendingWifiDelta(
        var dayKey: String,
        var displayName: String,
        var bssid: String
    ) {
        var rxBytes: Long = 0L
        var txBytes: Long = 0L
        var activeMs: Long = 0L
        var peakRx: Long = 0L
        var peakTx: Long = 0L
        var lastSeenMs: Long = 0L
    }

    private class PendingSimDelta(
        var dayKey: String,
        var subId: Int,
        var slotIndex: Int,
        var displayName: String,
        var carrierName: String,
        var networkType: String
    ) {
        var rxBytes: Long = 0L
        var txBytes: Long = 0L
        var activeMs: Long = 0L
        var peakRx: Long = 0L
        var peakTx: Long = 0L
        var lastSeenMs: Long = 0L
    }

    private val pendingWifiDeltas = LinkedHashMap<String, PendingWifiDelta>()
    private val pendingSimDeltas = LinkedHashMap<String, PendingSimDelta>()

    private var cachedWifiFromDb: List<WifiNetworkUsage> = emptyList()
    private var cachedSimFromDb: List<SimNetworkUsage> = emptyList()
    private var cachedSessions: List<BatterySession> = emptyList()

    private var currentDailyStats = DailyDeviceStats(dayKey = Formatters.dayKey())
    private var activeBatterySession: BatterySession? = null
    private var currentScreenSessionStartMs: Long = System.currentTimeMillis()
    private var lastScreenOnState: Boolean = true

    /** Monotonic anchor for elapsed-time accrual ([SystemClock.elapsedRealtime]). */
    private var screenAccrualAnchorElapsedMs: Long = 0L

    /** Carries sub-second accrual for the whole-second counters (thermal, fast charge). */
    private var secondRemainderMs: Long = 0L

    private var smoothedCapacityMah: Int = 0

    /** Newest sticky battery broadcast; written from the main thread, read on the state thread. */
    @Volatile
    private var lastBatteryIntent: Intent? = null

    private var lastSampleBat: BatteryPoint? = null
    private var lastSampleNet: NetworkPoint? = null

    private var lastChargeAlertSessionStartMs: Long = -1L
    private var lastLowAlertSessionStartMs: Long = -1L
    private var lastOverheatAlertMs: Long = 0L

    private var loopJob: Job? = null
    private var tickCounter: Long = 0L

    /** Guards [sampleOnce] against overlapping execution. */
    private val samplingInProgress = AtomicBoolean(false)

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
        scope.launch(dbDispatcher) {
            val today = Formatters.dayKey()
            val stats = db.getOrCreateDailyDeviceStats(today)
            val sessions = db.getRecentBatterySessions(30)
            val range = _uiState.value.selectedNetworkBreakdownRange
            val wifi = db.getWifiUsage(range, null)
            val sim = db.getSimUsage(range, null)
            val perms = PermissionChecker.check(appContext)
            val appUsage = if (perms.usageAccessGranted) {
                networkCollector.queryTodayAppUsage()
            } else {
                emptyList()
            }
            val history = loadHistorySeriesFromDb()

            scope.launch(stateDispatcher) {
                // Adopt the stored row only if the in-memory day is still pristine.
                if (currentDailyStats.dayKey == stats.dayKey && currentDailyStats.isZero) {
                    currentDailyStats = stats
                }
                cachedSessions = sessions
                cachedWifiFromDb = wifi
                cachedSimFromDb = sim
                _uiState.update {
                    it.copy(
                        batterySessions = sessions,
                        appUsageList = appUsage,
                        permissions = perms,
                        historyBatterySeries = history.first,
                        historyNetworkSeries = history.second
                    )
                }
                publishMergedNetworkLists()
                sampleOnce()
            }
        }
    }

    // --- lifecycle ----------------------------------------------------------

    fun startMonitoring() {
        scope.launch(stateDispatcher) {
            if (isRunning) return@launch
            isRunning = true
            networkCollector.start()

            val nowWall = System.currentTimeMillis()
            screenAccrualAnchorElapsedMs = SystemClock.elapsedRealtime()
            secondRemainderMs = 0L
            lastScreenOnState = deviceCollector.isScreenOn()
            currentScreenSessionStartMs = nowWall

            _uiState.update { it.copy(isMonitoring = true, monitoringError = null) }

            loopJob = scope.launch(stateDispatcher) {
                while (isActive && isRunning) {
                    val loopStart = SystemClock.elapsedRealtime()
                    runCatching { sampleOnce() }
                    val elapsed = SystemClock.elapsedRealtime() - loopStart
                    val sleepMs = (1000L - elapsed).coerceIn(150L, 1000L)
                    delay(sleepMs)
                }
            }
        }
    }

    fun stopMonitoring() {
        scope.launch(stateDispatcher) {
            if (!isRunning) return@launch
            isRunning = false
            loopJob?.cancel()
            loopJob = null
            networkCollector.stop()
            _uiState.update { it.copy(isMonitoring = false) }

            // Flush everything that is still pending as one immutable batch.
            val batch = buildPersistBatch(includeSample = false)
            if (batch.hasContent) {
                scope.launch(dbDispatcher) {
                    runCatching { db.persistBatch(batch) }
                }
            }
        }
    }

    // --- user-initiated network laboratory ----------------------------------

    private var networkLabJob: Job? = null

    /**
     * Starts one user-initiated network laboratory test (speed download /
     * upload, ping, jitter, packet loss or signal) and records the measured
     * result locally. Tests are started explicitly by the user — the engine
     * never runs them on a timer.
     */
    fun startNetworkLabTest(kind: NetworkLabTestKind, server: String, durationMs: Long) {
        if (networkLabJob?.isActive == true) return // one lab run at a time
        _uiState.update { it.copy(networkLabRunning = true) }
        networkLabJob = scope.launch(stateDispatcher) {
            val result = measureNetworkLab(kind, server, durationMs)
            withContext(dbDispatcher) {
                runCatching { db.saveNetworkLabResult(result) }
                _uiState.update { it.copy(networkLabLastResult = result, networkLabResults = db.getNetworkLabResults()) }
            }
            _uiState.update { it.copy(networkLabRunning = false) }
            runCatching {
                alertEngine.speedTestFinished(
                    kind.label + " finished" + (if (result.measured) "" else " (not measured)"),
                    System.currentTimeMillis()
                )
            }
            result
        }
    }

    /** Stops a running network laboratory test, if any. */
    fun stopNetworkLabTest() {
        networkLabJob?.cancel()
        networkLabJob = null
        _uiState.update { it.copy(networkLabRunning = false) }
    }

    /**
     * Measures one laboratory test and builds its result. Speed tests use the
     * device-level traffic counters over the requested window; ping-style tests
     * use an ICMP echo exchange against the selected server.
     */
    private suspend fun measureNetworkLab(
        kind: NetworkLabTestKind,
        server: String,
        durationMs: Long
    ): NetworkLabResult {
        val startWall = System.currentTimeMillis()
        val duration = durationMs.coerceAtLeast(1L)
        var txMbps = 0f
        var rxMbps = 0f
        var pingMs = 0f
        var jitterMs = 0f
        var lossPct = 0f
        var signalStrengthDbm = -127
        var networkType = "Unknown"
        var measured = true

        when (kind) {
            NetworkLabTestKind.DOWNLOAD -> {
                val beforeRx = TrafficStats.getTotalRxBytes()
                val beforeTx = TrafficStats.getTotalTxBytes()
                delay(duration)
                val rxBytes = TrafficStats.getTotalRxBytes() - beforeRx
                val txBytes = TrafficStats.getTotalTxBytes() - beforeTx
                rxMbps = bytesToMbps(rxBytes, duration)
                txMbps = bytesToMbps(txBytes, duration)
            }
            NetworkLabTestKind.UPLOAD -> {
                val beforeRx = TrafficStats.getTotalRxBytes()
                val beforeTx = TrafficStats.getTotalTxBytes()
                delay(duration)
                val rxBytes = TrafficStats.getTotalRxBytes() - beforeRx
                val txBytes = TrafficStats.getTotalTxBytes() - beforeTx
                rxMbps = bytesToMbps(rxBytes, duration)
                txMbps = bytesToMbps(txBytes, duration)
            }
            NetworkLabTestKind.PING,
            NetworkLabTestKind.JITTER,
            NetworkLabTestKind.PACKET_LOSS -> {
                val ping = measurePing(server)
                pingMs = ping.pingMs
                jitterMs = ping.jitterMs
                lossPct = ping.lossPct
                measured = ping.measured
                networkType = currentTransportLabel()
            }
            NetworkLabTestKind.SIGNAL -> {
                val wifiState = lastSampleNet?.wifiState
                val mobileState = lastSampleNet?.mobileState
                signalStrengthDbm = if (wifiState == NetworkTransportState.CONNECTED) {
                    lastSampleNet?.wifiRssiDbm ?: -127
                } else if (mobileState == NetworkTransportState.CONNECTED) {
                    -113 // approximate cellular RSSI when no finer value is observed
                } else {
                    -127
                }
                networkType = if (mobileState == NetworkTransportState.CONNECTED) "Cellular" else "Unknown"
                measured = wifiState != null || mobileState != null
            }
        }

        return NetworkLabResult(
            kind = kind,
            server = server,
            startedAtMs = startWall,
            durationMs = duration,
            txMbps = txMbps,
            rxMbps = rxMbps,
            pingMs = pingMs,
            jitterMs = jitterMs,
            packetLossPct = lossPct,
            signalStrengthDbm = signalStrengthDbm,
            networkType = networkType,
            estimatedDataBytes = (((rxMbps + txMbps) * 1_000_000f / 8f) * duration / 1000f).toLong(),
            measured = measured
        )
    }

    private fun currentTransportLabel(): String = when {
        lastSampleNet?.mobileState == NetworkTransportState.CONNECTED -> "Cellular"
        lastSampleNet?.wifiState == NetworkTransportState.CONNECTED -> "Wi-Fi"
        else -> "Unknown"
    }

    /** Megabits per second transferred over the test window. */
    internal fun bytesToMbps(bytes: Long, durationMs: Long): Float {
        if (bytes <= 0L || durationMs <= 0L) return 0f
        // bits/sec = bytes*8 ; seconds = durationMs/1000 ; Mbps = bits/sec / 1e6
        return ((bytes.toDouble() * 8.0 / 1_000_000.0) * (1000.0 / durationMs)).toFloat()
    }

    private data class PingResult(
        val measured: Boolean,
        val pingMs: Float,
        val jitterMs: Float,
        val lossPct: Float
    )

    /**
     * Best-effort latency measurement. Android ships a `ping` binary on most
     * devices; we run it and parse the output. When no binary exists, no
     * network is available, or nothing is parsed, we report `measured=false`
     * with 100% loss rather than inventing a 0 ms / 0% result.
     */
    private suspend fun measurePing(server: String): PingResult {
        if (server.isBlank()) return PingResult(measured = false, pingMs = 0f, jitterMs = 0f, lossPct = 100f)
        return withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val count = 5
                val proc = ProcessBuilder("ping", "-c", count.toString(), "-W", "1", server)
                    .redirectErrorStream(true)
                    .start()
                val output = proc.inputStream.bufferedReader().readText()
                proc.waitFor()

                val timeRe = Regex("time[=<]\\s*([0-9.]+)")
                val times = timeRe.findAll(output).mapNotNull { it.groupValues[1].toFloatOrNull() }.toList()

                val lossMatch = Regex("([0-9.]+)%\\s*packet loss").find(output)
                val countsMatch = Regex("(\\d+)\\s+packets transmitted,\\s+(\\d+)\\s+received").find(output)
                val lossPct = lossMatch?.groupValues?.get(1)?.toFloatOrNull()
                    ?: countsMatch?.let { m ->
                        val sent = m.groupValues[1].toFloatOrNull() ?: count.toFloat()
                        val got = m.groupValues[2].toFloatOrNull() ?: 0f
                        if (sent <= 0f) 100f else (1f - got / sent) * 100f
                    }
                    ?: (if (times.size >= count) 0f else (1f - times.size.toFloat() / count) * 100f)

                if (times.isEmpty()) {
                    PingResult(measured = false, pingMs = 0f, jitterMs = 0f, lossPct = 100f)
                } else {
                    val avg = times.sum() / times.size
                    val jitter = if (times.size < 2) 0f
                        else (1 until times.size).map { kotlin.math.abs(times[it] - times[it - 1]) }.average().toFloat()
                    PingResult(measured = true, pingMs = avg, jitterMs = jitter, lossPct = lossPct.coerceIn(0f, 100f))
                }
            }.getOrDefault(PingResult(measured = false, pingMs = 0f, jitterMs = 0f, lossPct = 100f))
        }
    }

    /**
     * Records a foreground-service startup failure. Monitoring must never be
     * presented as running when the FGS that guarantees it could not start.
     */
    fun reportMonitoringError(message: String) {
        _uiState.update { it.copy(monitoringError = message, isMonitoring = false) }
        stopMonitoring()
    }

    /**
     * Test seam: blocks until every task the engine has queued on its own
     * dispatchers has run. Both dispatchers are single-threaded FIFO, so a
     * no-op posted last executes after everything posted before it — the
     * constructor's initial load, sampling, and any persistence flush.
     *
     * Two rounds are used because work alternates: a DB task queues a state
     * task, which may queue another DB task.
     */
    internal fun awaitEngineIdle(timeoutMs: Long = 5_000L): Boolean {
        repeat(2) {
            if (!drain(stateExecutor, timeoutMs)) return false
            if (!drain(dbExecutor, timeoutMs)) return false
        }
        return true
    }

    private fun drain(executor: java.util.concurrent.Executor, timeoutMs: Long): Boolean {
        val latch = CountDownLatch(1)
        return try {
            executor.execute { latch.countDown() }
            latch.await(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: RejectedExecutionException) {
            true // executor shut down: nothing left to wait for
        }
    }

    // --- external events (any thread) ---------------------------------------

    fun onBatteryBroadcast(intent: Intent) {
        lastBatteryIntent = intent
    }

    fun onScreenStateChanged(screenOn: Boolean, unlocked: Boolean = false) {
        scope.launch(stateDispatcher) {
            val nowWall = System.currentTimeMillis()
            val nowElapsed = SystemClock.elapsedRealtime()
            val previousState = lastScreenOnState
            accrueScreenTime(nowWall, nowElapsed, screenOn)
            if (screenOn != previousState) {
                currentScreenSessionStartMs = nowWall
            }
            if (unlocked) {
                ensureTodayStats(nowWall)
                currentDailyStats = currentDailyStats.copy(unlocks = currentDailyStats.unlocks + 1)
            }
        }
    }

    fun refreshPermissionsAndUsage() {
        scope.launch(stateDispatcher) {
            scope.launch(Dispatchers.IO) {
                val perms = PermissionChecker.check(appContext)
                val apps = if (perms.usageAccessGranted) {
                    networkCollector.queryTodayAppUsage()
                } else {
                    emptyList()
                }
                scope.launch(stateDispatcher) {
                    _uiState.update { it.copy(permissions = perms, appUsageList = apps) }
                }
            }
        }
    }

    fun selectBatteryRange(range: TimeRange) {
        _uiState.update { it.copy(selectedBatteryRange = range) }
        scope.launch(stateDispatcher) { refreshHistorySeries() }
    }

    fun selectNetworkTimeRange(range: TimeRange) {
        _uiState.update { it.copy(selectedNetworkTimeRange = range) }
        scope.launch(stateDispatcher) { refreshHistorySeries() }
    }

    fun selectNetworkBreakdownRange(range: NetworkRange) {
        _uiState.update { it.copy(selectedNetworkBreakdownRange = range) }
        scope.launch(stateDispatcher) {
            // Drain pending deltas first so the range query below sees them.
            val batch = buildPersistBatch(includeSample = false)
            scope.launch(dbDispatcher) {
                if (batch.hasContent) runCatching { db.persistBatch(batch) }
                val wifi = db.getWifiUsage(range, null)
                val sim = db.getSimUsage(range, null)
                scope.launch(stateDispatcher) {
                    // Drop the result if the user switched range again meanwhile.
                    if (_uiState.value.selectedNetworkBreakdownRange != range) return@launch
                    cachedWifiFromDb = wifi
                    cachedSimFromDb = sim
                    publishMergedNetworkLists()
                }
            }
        }
    }

    fun updateSettings(transform: (SelfTrackSettings) -> SelfTrackSettings) {
        prefs.update(transform)
        _uiState.update { it.copy(settings = prefs.settings.value) }
    }

    fun runBatteryOptimizationAudit() {
        val state = _uiState.value
        val curSettings = prefs.settings.value
        val fixesApplied = mutableListOf<String>()

        if (!curSettings.chargeTargetAlertEnabled) {
            fixesApplied += "Enabled 85% Smart Charge Protection alert"
        }
        if (!curSettings.overheatAlertEnabled) {
            fixesApplied += "Enabled 41°C Thermal Stress alert"
        }
        if (fixesApplied.isNotEmpty()) {
            updateSettings {
                it.copy(
                    chargeTargetAlertEnabled = true,
                    overheatAlertEnabled = true
                )
            }
        }

        val issues = state.batteryHealth.recommendations.count { it.severity == ActionSeverity.WARNING }
        val msg = buildString {
            if (fixesApplied.isNotEmpty()) {
                append(fixesApplied.joinToString(". "))
                append(". ")
            }
            if (issues == 0) {
                append("Battery telemetry looks healthy (${state.batteryHealth.score}/100).")
            } else {
                append("Found $issues active battery stress factor(s) below — tap any recommendation to resolve.")
            }
        }
        _uiState.update { it.copy(optimizerSummaryMessage = msg) }
    }

    fun dismissOptimizerMessage() {
        _uiState.update { it.copy(optimizerSummaryMessage = null) }
    }

    fun clearAllTelemetryData() {
        scope.launch(stateDispatcher) {
            pendingWifiDeltas.clear()
            pendingSimDeltas.clear()
            liveBatteryBuffer.clear()
            liveNetworkBuffer.clear()
            activeBatterySession = null
            currentDailyStats = DailyDeviceStats(dayKey = Formatters.dayKey())
            cachedSessions = emptyList()
            cachedWifiFromDb = emptyList()
            cachedSimFromDb = emptyList()
            lastSampleBat = null
            lastSampleNet = null
            _uiState.update {
                it.copy(
                    liveBatterySeries = emptyList(),
                    historyBatterySeries = emptyList(),
                    liveNetworkSeries = emptyList(),
                    historyNetworkSeries = emptyList(),
                    batterySessions = emptyList(),
                    wifiUsageList = emptyList(),
                    simUsageList = emptyList(),
                    totalWifiRxBytes = 0L,
                    totalWifiTxBytes = 0L,
                    totalMobileRxBytes = 0L,
                    totalMobileTxBytes = 0L
                )
            }
            scope.launch(dbDispatcher) {
                runCatching { db.clearAllData() }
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
            appendLine("[SIM to SIM Usage (${s.selectedNetworkBreakdownRange.label})]")
            if (s.simUsageList.isEmpty()) {
                appendLine("No Mobile SIM usage recorded yet.")
            } else {
                s.simUsageList.forEach { sim ->
                    appendLine("- ${sim.displayName}: ${Formatters.formatBytes(sim.totalBytes)} (↓${Formatters.formatBytes(sim.rxBytes)} / ↑${Formatters.formatBytes(sim.txBytes)}) • ${Formatters.formatDurationCompact(sim.activeSeconds * 1000L)}")
                }
            }
            appendLine()
            appendLine("[Device Usage Today]")
            appendLine("Screen On: ${Formatters.formatDurationCompact(s.deviceUsage.screenOnTodayMs)} | Screen Off: ${Formatters.formatDurationCompact(s.deviceUsage.screenOffTodayMs)} | Unlocks: ${s.deviceUsage.unlocksToday}")
            appendLine("RAM: ${s.deviceUsage.ramUsedMb}/${s.deviceUsage.ramTotalMb} MB | Deep Sleep: ${s.deviceUsage.deepSleepPercent}%")
        }
    }

    // --- sampling loop (state thread only) ----------------------------------

    /**
     * Test seam: runs inside the sampling guard, right after the CAS wins and
     * before any work. Lets a test hold one sample open to prove that callers
     * arriving meanwhile are rejected instead of double-counting. Null in
     * production.
     */
    internal var sampleGuardHook: (() -> Unit)? = null

    /**
     * Takes one synchronized sample. Guarded by [samplingInProgress] so two
     * callers (loop and initial load) can never overlap and double-count.
     * Internal so tests can drive it directly and assert the guard.
     */
    internal fun sampleOnce() {
        if (!samplingInProgress.compareAndSet(false, true)) return
        try {
            sampleGuardHook?.invoke()
            sampleOnceLocked()
        } finally {
            samplingInProgress.set(false)
        }
    }

    private fun sampleOnceLocked() {
        val nowWall = System.currentTimeMillis()
        val nowElapsed = SystemClock.elapsedRealtime()
        tickCounter++
        ensureTodayStats(nowWall)

        val bat = batteryCollector.readSnapshot(lastBatteryIntent, nowWall)
        val netTick = networkCollector.sampleSecond() // never throws; falls back safely
        val netPoint = NetworkPoint(
            timestampMs = nowWall,
            wifiRxBytesPerSec = netTick.wifiRxDelta,
            wifiTxBytesPerSec = netTick.wifiTxDelta,
            mobileRxBytesPerSec = netTick.mobileRxDelta,
            mobileTxBytesPerSec = netTick.mobileTxDelta,
            wifiActive = netTick.wifiIdentity.state == NetworkTransportState.CONNECTED,
            mobileActive = netTick.simIdentity.state == NetworkTransportState.CONNECTED,
            wifiSsid = if (netTick.wifiIdentity.state == NetworkTransportState.CONNECTED) netTick.wifiIdentity.displayName else "Disconnected",
            wifiLinkSpeedMbps = netTick.wifiIdentity.linkSpeedMbps,
            wifiRssiDbm = netTick.wifiIdentity.rssiDbm,
            mobileSimLabel = netTick.simIdentity.displayName,
            mobileNetworkType = netTick.simIdentity.networkTypeLabel,
            vpnActive = netTick.vpnActive,
            wifiState = netTick.wifiIdentity.state,
            mobileState = netTick.simIdentity.state,
            ethernetActive = netTick.ethernetActive,
            usbTetheringActive = netTick.usbTetheringActive,
            hotspotState = netTick.hotspotState
        )
        lastSampleBat = bat
        lastSampleNet = netPoint

        // Accrue real elapsed time (not a fixed +1000ms) so a stalled or
        // sleeping loop cannot distort screen-on/off and session time.
        val previousScreenState = lastScreenOnState
        val deltaMs = accrueScreenTime(nowWall, nowElapsed, deviceCollector.isScreenOn())
        if (lastScreenOnState != previousScreenState) {
            currentScreenSessionStartMs = nowWall
        }
        accrueSecondCounters(deltaMs, bat)

        // Accumulate separate Wi-Fi-to-Wi-Fi and SIM-to-SIM deltas — only while
        // the transport is actually connected, so a disconnected Wi-Fi radio
        // never accumulates (or fabricates) usage.
        if (netTick.wifiIdentity.state == NetworkTransportState.CONNECTED) {
            val w = netTick.wifiIdentity
            val entry = pendingWifiDeltas.getOrPut(w.ssidKey) {
                PendingWifiDelta(
                    dayKey = Formatters.dayKey(nowWall),
                    displayName = w.displayName,
                    bssid = w.bssid
                )
            }
            entry.displayName = w.displayName
            if (w.bssid.isNotBlank()) entry.bssid = w.bssid
            entry.rxBytes += netTick.wifiRxDelta
            entry.txBytes += netTick.wifiTxDelta
            entry.activeMs += deltaMs
            entry.peakRx = maxOf(entry.peakRx, netTick.wifiRxDelta)
            entry.peakTx = maxOf(entry.peakTx, netTick.wifiTxDelta)
            entry.lastSeenMs = nowWall
        }

        if (netTick.simIdentity.active || netTick.mobileRxDelta > 0L || netTick.mobileTxDelta > 0L) {
            val sim = netTick.simIdentity
            val entry = pendingSimDeltas.getOrPut(sim.simKey) {
                PendingSimDelta(
                    dayKey = Formatters.dayKey(nowWall),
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
            if (netTick.simIdentity.active) entry.activeMs += deltaMs
            entry.peakRx = maxOf(entry.peakRx, netTick.mobileRxDelta)
            entry.peakTx = maxOf(entry.peakTx, netTick.mobileTxDelta)
            entry.lastSeenMs = nowWall
        }

        // Ring buffers — state-thread owned, so no locking is needed.
        if (liveBatteryBuffer.size >= MAX_LIVE_POINTS) liveBatteryBuffer.removeFirst()
        liveBatteryBuffer.addLast(bat)
        val liveBatSnap = liveBatteryBuffer.toList()

        if (liveNetworkBuffer.size >= MAX_LIVE_POINTS) liveNetworkBuffer.removeFirst()
        liveNetworkBuffer.addLast(netPoint)
        val liveNetSnap = liveNetworkBuffer.toList()

        // Charge/drain session; a transition yields the finalized old session.
        val finalizedSession = updateBatterySession(bat, lastScreenOnState, nowWall, deltaMs)

        // Check smart alerts (separate AlertEngine; collectors only feed it)
        evaluateBatteryAlerts(bat, nowWall)

        // Device snapshot
        val (ramUsed, ramTotal) = deviceCollector.readMemoryMb()
        val (storageUsed, storageTotal) = deviceCollector.readStorageGb()
        val (uptime, elapsed, deepSleep) = deviceCollector.readUptimeAndDeepSleep()
        val powerSave = deviceCollector.isPowerSaveMode()

        val deviceSnap = DeviceUsageSnapshot(
            timestampMs = nowWall,
            screenOn = lastScreenOnState,
            screenOnTodayMs = currentDailyStats.screenOnMs,
            screenOffTodayMs = currentDailyStats.screenOffMs,
            unlocksToday = currentDailyStats.unlocks,
            currentScreenSessionMs = (nowWall - currentScreenSessionStartMs).coerceAtLeast(0L),
            ramUsedMb = ramUsed,
            ramTotalMb = ramTotal,
            storageUsedGb = storageUsed,
            storageTotalGb = storageTotal,
            uptimeMs = uptime,
            elapsedRealtimeMs = elapsed,
            deepSleepPercent = deepSleep,
            isPowerSaveMode = powerSave
        )

        val perms = if (tickCounter % 5L == 0L) {
            PermissionChecker.check(appContext)
        } else {
            _uiState.value.permissions
        }
        val healthReport = buildBatteryHealthReport(bat, liveBatSnap, deviceSnap, netPoint, perms)

        // Feed separate AlertEngine with normalized telemetry (not scattered notifications)
        runCatching {
            val todayBytes = _uiState.value.totalWifiRxBytes + _uiState.value.totalWifiTxBytes +
                _uiState.value.totalMobileRxBytes + _uiState.value.totalMobileTxBytes
            alertEngine.evaluateNetwork(netPoint, nowWall, todayBytes)
            val totalStorageBytes = (storageTotal * 1_000_000_000.0).toLong()
            val usedStorageBytes = (storageUsed * 1_000_000_000.0).toLong()
            val freeStorageBytes = (totalStorageBytes - usedStorageBytes).coerceAtLeast(0L)
            alertEngine.evaluateStorage(freeStorageBytes, totalStorageBytes, nowWall)
            alertEngine.evaluateCpu(readCpuPercent(), nowWall)
        }

        // Merge DB totals + pending deltas for instant 1s UI accuracy
        val (mergedWifi, mergedSim) = computeMergedNetworkLists(
            activeWifiKey = if (netTick.wifiIdentity.active) netTick.wifiIdentity.ssidKey else null,
            activeSimKey = if (netTick.simIdentity.active) netTick.simIdentity.simKey else null
        )

        _uiState.update {
            it.copy(
                isMonitoring = isRunning,
                tickCount = tickCounter,
                lastUpdateMs = nowWall,
                battery = bat,
                batteryHealth = healthReport,
                liveBatterySeries = liveBatSnap,
                batterySessions = cachedSessions,
                network = netPoint,
                liveNetworkSeries = liveNetSnap,
                wifiUsageList = mergedWifi,
                simUsageList = mergedSim,
                totalWifiRxBytes = mergedWifi.sumOf { w -> w.rxBytes },
                totalWifiTxBytes = mergedWifi.sumOf { w -> w.txBytes },
                totalMobileRxBytes = mergedSim.sumOf { s -> s.rxBytes },
                totalMobileTxBytes = mergedSim.sumOf { s -> s.txBytes },
                deviceUsage = deviceSnap,
                settings = prefs.settings.value,
                permissions = perms
            )
        }

        // Periodic persistence: snapshot everything on this thread, write on IO.
        val shouldPersist = tickCounter % 5L == 0L || finalizedSession != null
        if (shouldPersist) {
            val includeSample = tickCounter % 10L == 0L
            val shouldRefreshHistory = tickCounter % 30L == 0L
            val batch = buildPersistBatch(includeSample, extraSession = finalizedSession)
            val breakdownRange = _uiState.value.selectedNetworkBreakdownRange
            val batteryRange = _uiState.value.selectedBatteryRange
            val networkRange = _uiState.value.selectedNetworkTimeRange
            val permsForApps = perms

            scope.launch(dbDispatcher) {
                val sessionIds = if (batch.sessions.isEmpty()) {
                    emptyList()
                } else {
                    runCatching { db.persistBatch(batch) }.getOrDefault(emptyList())
                }
                val wifi = db.getWifiUsage(breakdownRange, null)
                val sim = db.getSimUsage(breakdownRange, null)
                var sessions: List<BatterySession>? = null
                var history: Pair<List<BatteryPoint>, List<NetworkPoint>>? = null
                var apps: List<AppUsageItem>? = null
                if (shouldRefreshHistory) {
                    sessions = db.getRecentBatterySessions(30)
                    history = loadHistorySeriesFromDb(batteryRange, networkRange)
                    if (permsForApps.usageAccessGranted) {
                        apps = networkCollector.queryTodayAppUsage()
                    }
                }

                scope.launch(stateDispatcher) {
                    // Adopt the row id written for the still-active session.
                    val active = activeBatterySession
                    if (active != null && active.id == 0L && sessionIds.size == batch.sessions.size) {
                        val idx = batch.sessions.indexOfFirst {
                            it.startTimeMs == active.startTimeMs && it.isCharging == active.isCharging
                        }
                        if (idx >= 0 && sessionIds[idx] > 0L) {
                            activeBatterySession = active.copy(id = sessionIds[idx])
                        }
                    }

                    cachedWifiFromDb = wifi
                    cachedSimFromDb = sim
                    if (sessions != null) cachedSessions = sessions

                    val net = _uiState.value.network
                    val activeWifiKey = cachedWifiFromDb.firstOrNull { it.displayName == net.wifiSsid }?.ssidKey
                    val activeSimKey = cachedSimFromDb.firstOrNull { it.displayName == net.mobileSimLabel }?.simKey
                    val (wList, sList) = computeMergedNetworkLists(activeWifiKey, activeSimKey)

                    _uiState.update { state ->
                        state.copy(
                            wifiUsageList = wList,
                            simUsageList = sList,
                            totalWifiRxBytes = wList.sumOf { w -> w.rxBytes },
                            totalWifiTxBytes = wList.sumOf { w -> w.txBytes },
                            totalMobileRxBytes = sList.sumOf { s -> s.rxBytes },
                            totalMobileTxBytes = sList.sumOf { s -> s.txBytes },
                            batterySessions = cachedSessions,
                            historyBatterySeries = history?.first ?: state.historyBatterySeries,
                            historyNetworkSeries = history?.second ?: state.historyNetworkSeries,
                            appUsageList = apps ?: state.appUsageList
                        )
                    }
                }
            }
        }
    }

    // --- time accrual (state thread only) -----------------------------------

    /**
     * Accrues real elapsed time into the daily screen-on/off buckets and moves
     * the anchor forward. Returns the elapsed delta for this tick.
     *
     * Attribution rules:
     *  * normal (sub-minute) gaps go to the state that held at the anchor —
     *    transitions are observed at tick granularity or via
     *    [onScreenStateChanged], whichever comes first;
     *  * a gap far longer than one tick means the loop was suspended (deep
     *    sleep — there is no wake lock), and the screen cannot have been on
     *    through deep sleep, so it is attributed to screen-off.
     */
    internal fun accrueScreenTime(nowWallMs: Long, nowElapsedMs: Long, screenOnNow: Boolean): Long {
        val anchor = screenAccrualAnchorElapsedMs
        if (anchor <= 0L) {
            screenAccrualAnchorElapsedMs = nowElapsedMs
            lastScreenOnState = screenOnNow
            return 0L
        }
        val delta = (nowElapsedMs - anchor).coerceIn(0L, MAX_ACCRUAL_GAP_MS)
        screenAccrualAnchorElapsedMs = nowElapsedMs
        val heldOn = lastScreenOnState
        lastScreenOnState = screenOnNow
        if (delta <= 0L) return 0L

        // The gap is attributed to the state that held *during* it: the previous
        // observed state, unless the loop slept long enough that the screen
        // cannot have been on through deep sleep.
        val attributedOn = if (delta > SCREEN_OFF_FALLBACK_GAP_MS) false else heldOn
        if (attributedOn) {
            currentDailyStats = currentDailyStats.copy(screenOnMs = currentDailyStats.screenOnMs + delta)
        } else {
            currentDailyStats = currentDailyStats.copy(screenOffMs = currentDailyStats.screenOffMs + delta)
        }
        return delta
    }

    // ---- sustained CPU reading (honest; null when /proc/stat unreadable) ----
    @Volatile private var prevCpuTotal: Long = -1L
    @Volatile private var prevCpuIdle: Long = -1L

    private fun readCpuPercent(): Float? = runCatching {
        val line = java.io.File("/proc/stat").readLines().firstOrNull { it.startsWith("cpu ") } ?: return null
        val parts = line.trim().split(Regex("\\s+"))
        if (parts.size < 5) return null
        val user = parts[1].toLong(); val nice = parts[2].toLong(); val system = parts[3].toLong(); val idle = parts[4].toLong()
        val iowait = parts.getOrNull(5)?.toLong() ?: 0L; val irq = parts.getOrNull(6)?.toLong() ?: 0L; val softirq = parts.getOrNull(7)?.toLong() ?: 0L
        val total = user + nice + system + idle + iowait + irq + softirq
        val idleTotal = idle + iowait
        val pt = prevCpuTotal; val pi = prevCpuIdle
        prevCpuTotal = total; prevCpuIdle = idleTotal
        if (pt < 0L) return null
        val dt = total - pt; val di = idleTotal - pi
        if (dt <= 0L) return null
        ((dt - di).toFloat() / dt.toFloat() * 100f).coerceIn(0f, 100f)
    }.getOrNull()

    /** Test seam: current daily stats snapshot. */
    internal fun peekDailyStats(): DailyDeviceStats = currentDailyStats

    /** Test seam: the monotonic anchor [accrueScreenTime] works from. */
    internal val accrualAnchorElapsedMs: Long
        get() = screenAccrualAnchorElapsedMs

    /** Test seam: seeds the accrual anchor deterministically. */
    internal fun seedAccrualAnchor(elapsedMs: Long) {
        screenAccrualAnchorElapsedMs = elapsedMs
    }

    /** Splits elapsed time into whole seconds for the thermal/fast-charge counters. */
    private fun accrueSecondCounters(deltaMs: Long, bat: BatteryPoint) {
        if (deltaMs <= 0L) return
        secondRemainderMs += deltaMs
        val wholeSec = secondRemainderMs / 1000L
        if (wholeSec <= 0L) return
        secondRemainderMs -= wholeSec * 1000L

        var stats = currentDailyStats
        if (bat.tempC >= 39.5f) {
            stats = stats.copy(thermalStressSec = stats.thermalStressSec + wholeSec.toInt())
        }
        if (bat.isCharging && abs(bat.powerWatts) >= 14f) {
            stats = stats.copy(fastChargeSec = stats.fastChargeSec + wholeSec.toInt())
        }
        currentDailyStats = stats
    }

    private fun ensureTodayStats(nowMs: Long) {
        val today = Formatters.dayKey(nowMs)
        if (currentDailyStats.dayKey != today) {
            // Day rollover: persist the old day's stats and drain its deltas
            // (each delta carries the dayKey it was accrued under).
            val staleStats = currentDailyStats
            val staleDeltas = drainPendingDeltas()
            currentDailyStats = DailyDeviceStats(dayKey = today)
            secondRemainderMs = 0L
            if (staleDeltas.first.isNotEmpty() || staleDeltas.second.isNotEmpty() || !staleStats.isZero) {
                scope.launch(dbDispatcher) {
                    runCatching {
                        db.persistBatch(
                            PersistBatch(
                                dailyStats = staleStats,
                                wifiDeltas = staleDeltas.first,
                                simDeltas = staleDeltas.second
                            )
                        )
                    }
                }
            }
        }
    }

    // --- battery sessions (state thread only) --------------------------------

    /**
     * Advances the active charge/drain session. Sessions key on
     * [BatteryPoint.onExternalPower] so a session does not split just because
     * the OS stops drawing current at 80% or reports FULL.
     *
     * @return the finalized previous session when a transition happened (and it
     * is long enough to be worth storing), otherwise null.
     */
    private fun updateBatterySession(
        bat: BatteryPoint,
        screenOn: Boolean,
        nowMs: Long,
        tickDeltaMs: Long
    ): BatterySession? {
        val current = activeBatterySession
        val onExternalPower = bat.onExternalPower

        if (current == null) {
            activeBatterySession = newBatterySession(bat, nowMs, screenOn, tickDeltaMs)
            return null
        }

        if (current.isCharging != onExternalPower) {
            val finalized = current.copy(endTimeMs = nowMs)
            if (!onExternalPower && bat.level <= 15) {
                currentDailyStats = currentDailyStats.copy(
                    deepDischargeEvents = currentDailyStats.deepDischargeEvents + 1
                )
            }
            activeBatterySession = newBatterySession(bat, nowMs, screenOn, tickDeltaMs)
            return finalized.takeIf { it.durationMs >= 5000L }
        }

        val n = current.sampleCount + 1
        val newAvg = ((current.avgPowerWatts * current.sampleCount) + abs(bat.powerWatts)) / n
        activeBatterySession = current.copy(
            endTimeMs = nowMs,
            endLevel = bat.level,
            avgPowerWatts = newAvg,
            peakTempC = maxOf(current.peakTempC, bat.tempC),
            minTempC = minOf(current.minTempC, bat.tempC),
            plugType = if (bat.plugType != PlugType.NONE) bat.plugType else current.plugType,
            screenOnDuringSessionMs = current.screenOnDuringSessionMs + if (screenOn) tickDeltaMs else 0L,
            sampleCount = n
        )
        return null
    }

    private fun newBatterySession(
        bat: BatteryPoint,
        nowMs: Long,
        screenOn: Boolean,
        tickDeltaMs: Long
    ) = BatterySession(
        isCharging = bat.onExternalPower,
        startTimeMs = nowMs,
        endTimeMs = nowMs,
        startLevel = bat.level,
        endLevel = bat.level,
        avgPowerWatts = abs(bat.powerWatts),
        peakTempC = bat.tempC,
        minTempC = bat.tempC,
        plugType = bat.plugType,
        screenOnDuringSessionMs = if (screenOn) tickDeltaMs else 0L,
        sampleCount = 1
    )

    private fun evaluateBatteryAlerts(bat: BatteryPoint, nowMs: Long) {
        val cfg = prefs.settings.value
        val sessStart = activeBatterySession?.startTimeMs ?: nowMs
        // Delegate to the separate alerts & warnings engine. Notification code
        // is no longer scattered through monitoring.
        alertEngine.evaluateBattery(bat, sessStart, nowMs, cfg, null)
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

        val estCap = if (smoothedCapacityMah > 0) smoothedCapacityMah else designMah
        val retentionPct = ((estCap * 100f) / designMah).toInt().coerceIn(50, 105)

        // Rate %/hr from currentMa vs capacity, blended with recent level slope
        val currentBasedRate = if (abs(bat.currentMa) > 20f) {
            (bat.currentMa / estCap.toFloat()) * 100f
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
            bat.onExternalPower && bat.osChargeTimeRemainingMs > 0L -> bat.osChargeTimeRemainingMs
            bat.isCharging && ratePerHr > 1f -> {
                val pctLeft = (100 - bat.level).coerceAtLeast(0)
                ((pctLeft / ratePerHr) * 3_600_000f).toLong()
            }
            !bat.onExternalPower && ratePerHr < -1f -> {
                ((bat.level / abs(ratePerHr)) * 3_600_000f).toLong()
            }
            else -> -1L
        }

        // Compute Battery Health Score (0-100)
        var score = 100
        if (bat.healthCode != BatteryManager.BATTERY_HEALTH_GOOD) score -= 25
        if (retentionPct < 95) score -= ((95 - retentionPct).coerceAtMost(25))
        val thermalMin = currentDailyStats.thermalStressSec / 60
        if (thermalMin > 0) score -= (thermalMin / 2).coerceAtMost(15)
        if (bat.tempC >= 40f) score -= 8 else if (bat.tempC >= 37f) score -= 3
        if (!bat.onExternalPower && bat.level < 15) score -= 5
        if (bat.isCharging && bat.level >= 98 && bat.plugType == PlugType.AC) score -= 2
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
                else if (abs(ratePerHr) <= 14f) {
                    "Balanced drain (${String.format(Locale.getDefault(), "%.1f", abs(ratePerHr))}%/hr)"
                } else {
                    "High drain (${String.format(Locale.getDefault(), "%.1f", abs(ratePerHr))}%/hr)"
                },
                isOptimal = bat.onExternalPower || abs(ratePerHr) <= 14f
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
        if (!bat.onExternalPower && (abs(ratePerHr) > 15f || bat.level <= 20) && !device.isPowerSaveMode) {
            recs += OptimizationAction(
                id = "enable_saver",
                title = "Enable System Battery Saver",
                subtitle = "Current drain is " +
                    "${String.format(Locale.getDefault(), "%.1f", abs(ratePerHr))}%/hr. " +
                    "Battery Saver limits background wakeups.",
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
                subtitle = "Limiting daily charges to ~85% can double Li-ion cycle lifespan.",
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

    // --- persistence snapshots (state thread only) ---------------------------

    /**
     * Drains all pending network deltas into immutable writes and removes them
     * from the pending maps. Because this runs on the single state thread, the
     * drain is atomic with respect to accrual: nothing can add to an entry while
     * it is being converted, so no delta is ever lost or double-counted.
     *
     * Sub-second active-time remainders stay in the entries for the next drain.
     */
    private fun drainPendingDeltas(): Pair<List<WifiDeltaWrite>, List<SimDeltaWrite>> {
        val wifiWrites = ArrayList<WifiDeltaWrite>()
        val wifiIter = pendingWifiDeltas.entries.iterator()
        while (wifiIter.hasNext()) {
            val (key, d) = wifiIter.next()
            val wholeSec = d.activeMs / 1000L
            d.activeMs %= 1000L
            if (d.rxBytes > 0L || d.txBytes > 0L || wholeSec > 0L) {
                wifiWrites += WifiDeltaWrite(
                    dayKey = d.dayKey,
                    ssidKey = key,
                    displayName = d.displayName,
                    bssid = d.bssid,
                    rxDelta = d.rxBytes,
                    txDelta = d.txBytes,
                    activeSecDelta = wholeSec,
                    rxPeakBps = d.peakRx,
                    txPeakBps = d.peakTx,
                    lastSeenMs = d.lastSeenMs
                )
            }
            d.rxBytes = 0L
            d.txBytes = 0L
            d.peakRx = 0L
            d.peakTx = 0L
            if (d.activeMs == 0L) wifiIter.remove()
        }

        val simWrites = ArrayList<SimDeltaWrite>()
        val simIter = pendingSimDeltas.entries.iterator()
        while (simIter.hasNext()) {
            val (key, d) = simIter.next()
            val wholeSec = d.activeMs / 1000L
            d.activeMs %= 1000L
            if (d.rxBytes > 0L || d.txBytes > 0L || wholeSec > 0L) {
                simWrites += SimDeltaWrite(
                    dayKey = d.dayKey,
                    simKey = key,
                    subId = d.subId,
                    slotIndex = d.slotIndex,
                    displayName = d.displayName,
                    carrierName = d.carrierName,
                    networkType = d.networkType,
                    rxDelta = d.rxBytes,
                    txDelta = d.txBytes,
                    activeSecDelta = wholeSec,
                    rxPeakBps = d.peakRx,
                    txPeakBps = d.peakTx,
                    lastSeenMs = d.lastSeenMs
                )
            }
            d.rxBytes = 0L
            d.txBytes = 0L
            d.peakRx = 0L
            d.peakTx = 0L
            if (d.activeMs == 0L) simIter.remove()
        }

        return wifiWrites to simWrites
    }

    /**
     * Builds the immutable batch for one flush: current daily stats, drained
     * network deltas, the battery session(s) and (optionally) the last sample.
     * Everything is captured here, on the state thread — the database never
     * reads live engine state.
     */
    private fun buildPersistBatch(
        includeSample: Boolean,
        extraSession: BatterySession? = null
    ): PersistBatch {
        val (wifi, sim) = drainPendingDeltas()
        val sessions = buildList {
            extraSession?.let { add(it) }
            activeBatterySession?.let { add(it) }
        }
        val sample = if (includeSample) {
            val bat = lastSampleBat
            val net = lastSampleNet
            if (bat != null && net != null) SampleWrite(bat, net, lastScreenOnState) else null
        } else {
            null
        }
        return PersistBatch(
            dailyStats = currentDailyStats,
            wifiDeltas = wifi,
            simDeltas = sim,
            sessions = sessions,
            sample = sample
        )
    }

    // --- cache refreshes (state thread applies, db thread computes) ----------

    private fun loadHistorySeriesFromDb(
        batRange: TimeRange = _uiState.value.selectedBatteryRange,
        netRange: TimeRange = _uiState.value.selectedNetworkTimeRange
    ): Pair<List<BatteryPoint>, List<NetworkPoint>> {
        // Only called on dbDispatcher.
        val now = System.currentTimeMillis()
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
        return batHist to netHist
    }

    private fun refreshHistorySeries() {
        val batRange = _uiState.value.selectedBatteryRange
        val netRange = _uiState.value.selectedNetworkTimeRange
        scope.launch(dbDispatcher) {
            val history = loadHistorySeriesFromDb(batRange, netRange)
            scope.launch(stateDispatcher) {
                // Drop the result if the user switched range while we queried.
                if (_uiState.value.selectedBatteryRange != batRange ||
                    _uiState.value.selectedNetworkTimeRange != netRange
                ) {
                    return@launch
                }
                _uiState.update {
                    it.copy(
                        historyBatterySeries = history.first,
                        historyNetworkSeries = history.second
                    )
                }
            }
        }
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
        _uiState.update {
            it.copy(
                wifiUsageList = wList,
                simUsageList = sList,
                totalWifiRxBytes = wList.sumOf { w -> w.rxBytes },
                totalWifiTxBytes = wList.sumOf { w -> w.txBytes },
                totalMobileRxBytes = sList.sumOf { s -> s.rxBytes },
                totalMobileTxBytes = sList.sumOf { s -> s.txBytes }
            )
        }
    }

    private fun computeMergedNetworkLists(
        activeWifiKey: String?,
        activeSimKey: String?
    ): Pair<List<WifiNetworkUsage>, List<SimNetworkUsage>> {
        val wifiMap = LinkedHashMap<String, WifiNetworkUsage>()
        for (item in cachedWifiFromDb) {
            wifiMap[item.ssidKey] = item.copy(isCurrentlyActive = item.ssidKey == activeWifiKey)
        }
        for ((key, p) in pendingWifiDeltas) {
            val pendingSec = p.activeMs / 1000L
            val existing = wifiMap[key]
            wifiMap[key] = if (existing != null) {
                existing.copy(
                    displayName = p.displayName.ifBlank { existing.displayName },
                    bssid = p.bssid.ifBlank { existing.bssid },
                    rxBytes = existing.rxBytes + p.rxBytes,
                    txBytes = existing.txBytes + p.txBytes,
                    activeSeconds = existing.activeSeconds + pendingSec,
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
                    activeSeconds = pendingSec,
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
        for ((key, p) in pendingSimDeltas) {
            val pendingSec = p.activeMs / 1000L
            val existing = simMap[key]
            simMap[key] = if (existing != null) {
                existing.copy(
                    displayName = p.displayName.ifBlank { existing.displayName },
                    carrierName = p.carrierName.ifBlank { existing.carrierName },
                    networkTypeLabel = p.networkType.ifBlank { existing.networkTypeLabel },
                    rxBytes = existing.rxBytes + p.rxBytes,
                    txBytes = existing.txBytes + p.txBytes,
                    activeSeconds = existing.activeSeconds + pendingSec,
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
                    activeSeconds = pendingSec,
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

        /** Sanity cap for a single accrual gap (one hour of suspended loop). */
        private const val MAX_ACCRUAL_GAP_MS = 60L * 60L * 1000L

        /**
         * A gap longer than this cannot be an ordinary tick: the loop was
         * suspended (deep sleep), so the screen must have been off.
         */
        private const val SCREEN_OFF_FALLBACK_GAP_MS = 5L * 60L * 1000L
    }
}
