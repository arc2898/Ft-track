package com.arc2898.selftrack.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.arc2898.selftrack.SelfTrackApplication
import com.arc2898.selftrack.awaitTrue
import com.arc2898.selftrack.model.BatteryPoint
import com.arc2898.selftrack.model.BatterySession
import com.arc2898.selftrack.model.ChargeState
import com.arc2898.selftrack.model.NetworkPoint
import com.arc2898.selftrack.model.NetworkRange
import com.arc2898.selftrack.model.PlugType
import com.arc2898.selftrack.util.Formatters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Verifies the batched persistence path: one immutable [PersistBatch] lands all
 * sections atomically, network deltas accumulate correctly across batches, and
 * battery sessions are upserted idempotently.
 */
@RunWith(RobolectricTestRunner::class)
class PersistenceTest {

    private lateinit var context: Context
    private lateinit var helper: SelfTrackDatabaseHelper

    private val dayKey = Formatters.dayKey()

    @Before
    fun setUp() {
        // Stop any engine another test class may have left sampling, then
        // drain its dispatchers: the engine's constructor queues an async DB
        // load that would otherwise recreate the file we are about to delete,
        // racing our own writes with a second schema creator.
        val app = ApplicationProvider.getApplicationContext<SelfTrackApplication>()
        app.engine.stopMonitoring()
        awaitTrue(3_000L) { !app.engine.isRunning }
        app.engine.awaitEngineIdle()

        context = app
        context.deleteDatabase("self_track.db")
        helper = SelfTrackDatabaseHelper(context)
    }

    @Test
    fun networkLabResult_roundTrips_includingMeasuredFlag() {
        val result = com.arc2898.selftrack.model.NetworkLabResult(
            kind = com.arc2898.selftrack.model.NetworkLabTestKind.PING,
            server = "cloudflare.com",
            startedAtMs = 1_700_000_000_000L,
            durationMs = 10_000L,
            pingMs = 12.5f,
            jitterMs = 1.2f,
            packetLossPct = 0f,
            networkType = "Wi-Fi",
            estimatedDataBytes = 0L,
            measured = true
        )
        helper.saveNetworkLabResult(result)
        helper.saveNetworkLabResult(result.copy(kind = com.arc2898.selftrack.model.NetworkLabTestKind.DOWNLOAD, measured = false))

        val history = helper.getNetworkLabResults()
        assertTrue(history.isNotEmpty())
        val ping = history.firstOrNull { it.kind == com.arc2898.selftrack.model.NetworkLabTestKind.PING }
        val dl = history.firstOrNull { it.kind == com.arc2898.selftrack.model.NetworkLabTestKind.DOWNLOAD }
        assertEquals(12.5f, ping?.pingMs ?: 0f, 0.01f)
        assertEquals("cloudflare.com", ping?.server)
        assertTrue(ping?.measured ?: false)
        assertFalse(dl?.measured ?: true)
    }

    @Test
    fun networkSamples_writtenByBatchedPersistence_andCsvExport() {
        val now = System.currentTimeMillis()
        val batch = PersistBatch(
            dailyStats = DailyDeviceStats(dayKey = dayKey),
            sample = SampleWrite(
                bat = BatteryPoint(timestampMs = now),
                net = NetworkPoint(timestampMs = now, wifiActive = true, wifiRxBytesPerSec = 100L, wifiTxBytesPerSec = 50L),
                screenOn = true
            )
        )
        helper.persistBatch(batch)

        val rows = helper.queryRange("network_samples", "ts", 0L, Long.MAX_VALUE)
        assertEquals(1, rows.size)
        assertEquals("wifi", rows.first()["transport"])
        assertEquals("100", rows.first()["wifi_rx_bps"])

        val agg = helper.queryAggregate("network_samples", "wifi_rx_bps", "ts", 0L, Long.MAX_VALUE)
        assertEquals(100.0, agg["sum"] ?: -1.0, 0.01)

        val csv = helper.exportCsv("network_samples", "ts", 0L, Long.MAX_VALUE)
        assertTrue(csv.isNotBlank())
        assertTrue(csv.lines().first().contains("transport"))
        assertTrue(csv.contains("wifi"))

        helper.clearTable("network_samples")
        assertEquals(0, helper.queryRange("network_samples", "ts", 0L, Long.MAX_VALUE).size)
    }

    @Test
    fun applyRetention_deletesOldRows_acrossHistoryTables() {
        val now = System.currentTimeMillis()
        val old = now - 100L * 86_400_000L // 100 days ago
        helper.persistBatch(
            PersistBatch(
                dailyStats = DailyDeviceStats(dayKey = dayKey),
                sample = SampleWrite(bat = BatteryPoint(timestampMs = old), net = NetworkPoint(timestampMs = old, wifiActive = true), screenOn = true)
            )
        )
        assertEquals(1, helper.queryRange("network_samples", "ts", 0L, Long.MAX_VALUE).size)
        val removed = helper.applyRetention(30)
        assertTrue(removed >= 1)
        assertEquals(0, helper.queryRange("network_samples", "ts", 0L, Long.MAX_VALUE).size)
    }

    @org.junit.After
    fun tearDown() {
        // Leave no connection open: a leaked handle keeps the file alive and
        // can make the next test's deleteDatabase silently fail.
        if (::helper.isInitialized) runCatching { helper.close() }
    }

    @Test
    fun persistBatch_writesAllSections() {
        val ts = System.currentTimeMillis()
        val ids = helper.persistBatch(sampleBatch(ts))

        // The session row id came back so the engine can adopt it.
        assertEquals(1, ids.size)
        assertTrue(ids[0] > 0L)

        // Daily stats.
        val stats = helper.getOrCreateDailyDeviceStats(dayKey)
        assertEquals(1_234L, stats.screenOnMs)
        assertEquals(3, stats.unlocks)

        // Wi-Fi delta.
        val wifi = helper.getWifiUsage(NetworkRange.TODAY, null)
        assertEquals(1, wifi.size)
        assertEquals(100L, wifi[0].rxBytes)
        assertEquals(50L, wifi[0].txBytes)
        assertEquals(2L, wifi[0].activeSeconds)

        // SIM delta.
        val sim = helper.getSimUsage(NetworkRange.TODAY, null)
        assertEquals(1, sim.size)
        assertEquals(10L, sim[0].rxBytes)
        assertEquals(5L, sim[0].txBytes)

        // Session.
        val sessions = helper.getRecentBatterySessions()
        assertEquals(1, sessions.size)
        assertEquals(75, sessions[0].startLevel)

        // Sample round-trips with its charge state intact. Looked up by its
        // exact timestamp so a stray row from another writer can't satisfy
        // (or spoil) the assertion. Timestamps must be recent: samples older
        // than the 7-day retention window are pruned.
        val (bat, net) = helper.queryTelemetryHistory(sinceMs = ts)
        val sample = bat.first { it.timestampMs == ts }
        assertEquals(ChargeState.FULL, sample.chargeState)
        // NB: telemetry_samples has no plug_type column — only the charge
        // state is persisted for history, and that is what charts read.
        val netSample = net.first { it.timestampMs == ts }
        assertEquals(5L, netSample.wifiRxBytesPerSec)
    }

    @Test
    fun persistBatch_accumulatesNetworkDeltasAcrossWrites() {
        helper.persistBatch(sampleBatch())
        helper.persistBatch(sampleBatch())

        val wifi = helper.getWifiUsage(NetworkRange.TODAY, null)
        assertEquals(1, wifi.size)
        assertEquals(200L, wifi[0].rxBytes)
        assertEquals(100L, wifi[0].txBytes)
        assertEquals(4L, wifi[0].activeSeconds)
        assertEquals(60L, wifi[0].peakRxBytesPerSec) // peaks are max, not sum

        val sim = helper.getSimUsage(NetworkRange.TODAY, null)
        assertEquals(1, sim.size)
        assertEquals(20L, sim[0].rxBytes)
        assertEquals(2L, sim[0].activeSeconds)
    }

    @Test
    fun persistBatch_upsertsTheSameSessionExactlyOnce() {
        val session = batterySession(id = 0L)

        // First write inserts; the engine adopts the id.
        val ids1 = helper.persistBatch(
            PersistBatch(dailyStats = zeroStats(), sessions = listOf(session))
        )
        assertEquals(1, ids1.size)

        // Writing the same session again (still id 0 — adoption lost) must
        // resolve to the existing row by start timestamp, not insert a twin.
        val ids2 = helper.persistBatch(
            PersistBatch(dailyStats = zeroStats(), sessions = listOf(session))
        )
        assertEquals(ids1[0], ids2[0])

        assertEquals(1, helper.getRecentBatterySessions().size)
    }

    @Test
    fun persistBatch_replacesDailyStatsByDay() {
        helper.persistBatch(
            PersistBatch(dailyStats = DailyDeviceStats(dayKey, screenOnMs = 5_000L, unlocks = 2))
        )
        helper.persistBatch(
            PersistBatch(dailyStats = DailyDeviceStats(dayKey, screenOnMs = 9_000L, unlocks = 5))
        )

        val stats = helper.getOrCreateDailyDeviceStats(dayKey)
        assertEquals(9_000L, stats.screenOnMs)
        assertEquals(5, stats.unlocks)
    }

    @Test
    fun persistBatch_emptyBatchReportsNoContent() {
        assertFalse(PersistBatch(dailyStats = zeroStats()).hasContent)
        assertTrue(sampleBatch().hasContent)
        assertTrue(
            PersistBatch(dailyStats = zeroStats(), wifiDeltas = listOf(wifiDelta())).hasContent
        )
    }

    @Test
    fun sampleWrite_roundTripsChargeStates() {
        val now = System.currentTimeMillis()
        val states = listOf(
            ChargeState.CHARGING to PlugType.USB,
            ChargeState.FULL to PlugType.AC,
            ChargeState.NOT_CHARGING to PlugType.WIRELESS,
            ChargeState.DISCHARGING to PlugType.NONE,
            ChargeState.UNKNOWN to PlugType.NONE
        )
        states.forEachIndexed { i, (state, plug) ->
            helper.persistBatch(
                PersistBatch(
                    dailyStats = zeroStats(),
                    sample = SampleWrite(
                        bat = BatteryPoint(
                            timestampMs = now + i,
                            level = 50 + i,
                            chargeState = state,
                            plugType = plug
                        ),
                        net = NetworkPoint(timestampMs = now + i),
                        screenOn = true
                    )
                )
            )
        }

        val (bat, _) = helper.queryTelemetryHistory(sinceMs = now)
        // Only the rows this test wrote (other writers may share the table).
        val ours = bat.filter { it.timestampMs in now until now + states.size }
        assertEquals(states.map { it.first }, ours.map { it.chargeState })
        // Derived flags follow the state, not a stored boolean.
        val full = ours.first { it.chargeState == ChargeState.FULL }
        assertFalse(full.isCharging)
        assertTrue(full.onExternalPower)
    }

    // --- fixtures -----------------------------------------------------------

    private fun zeroStats() = DailyDeviceStats(dayKey = dayKey)

    private fun wifiDelta() = WifiDeltaWrite(
        dayKey = dayKey,
        ssidKey = "ssid_home",
        displayName = "Home",
        bssid = "aa:bb:cc:dd:ee:ff",
        rxDelta = 100L,
        txDelta = 50L,
        activeSecDelta = 2L,
        rxPeakBps = 60L,
        txPeakBps = 30L,
        lastSeenMs = 999L
    )

    private fun batterySession(id: Long) = BatterySession(
        id = id,
        isCharging = true,
        startTimeMs = 1_000L,
        endTimeMs = 6_000L,
        startLevel = 75,
        endLevel = 80,
        avgPowerWatts = 8f,
        peakTempC = 32f,
        minTempC = 30f,
        plugType = PlugType.AC,
        screenOnDuringSessionMs = 5_000L,
        sampleCount = 5
    )

    private fun sampleBatch(ts: Long = System.currentTimeMillis()) = PersistBatch(
        dailyStats = DailyDeviceStats(dayKey, screenOnMs = 1_234L, unlocks = 3),
        wifiDeltas = listOf(wifiDelta()),
        simDeltas = listOf(
            SimDeltaWrite(
                dayKey = dayKey,
                simKey = "sim_1_slot_0",
                subId = 1,
                slotIndex = 0,
                displayName = "SIM 1 • Carrier",
                carrierName = "Carrier",
                networkType = "5G",
                rxDelta = 10L,
                txDelta = 5L,
                activeSecDelta = 1L,
                rxPeakBps = 12L,
                txPeakBps = 6L,
                lastSeenMs = 999L
            )
        ),
        sessions = listOf(batterySession(id = 0L)),
        sample = SampleWrite(
            bat = BatteryPoint(
                timestampMs = ts,
                level = 75,
                chargeState = ChargeState.FULL,
                plugType = PlugType.AC,
                tempC = 31f
            ),
            net = NetworkPoint(timestampMs = ts, wifiRxBytesPerSec = 5L),
            screenOn = true
        )
    )
}
