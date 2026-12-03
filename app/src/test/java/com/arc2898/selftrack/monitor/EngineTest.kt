package com.arc2898.selftrack.monitor

import androidx.test.core.app.ApplicationProvider
import com.arc2898.selftrack.SelfTrackApplication
import com.arc2898.selftrack.awaitTrue
import com.arc2898.selftrack.model.NetworkLabTestKind
import com.arc2898.selftrack.model.NetworkTransportState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Engine tests for the P0 fixes: no overlapping sampling, single-writer state,
 * monitoring lifecycle, error reporting and elapsed-time screen accrual.
 */
@RunWith(RobolectricTestRunner::class)
class EngineTest {

    private lateinit var engine: SelfTrackEngine

    @Before
    fun setUp() {
        engine = ApplicationProvider.getApplicationContext<SelfTrackApplication>().engine
        // Guarantee quiescence: no loop may sample while a test asserts exact
        // tick counts, and the constructor's initial load (which ends in the
        // first sampleOnce()) must have finished and drained.
        engine.stopMonitoring()
        awaitTrue(3_000L) { !engine.isRunning }
        awaitTrue { engine.uiState.value.tickCount >= 1 }
        assertTrue(engine.awaitEngineIdle())
    }

    @After
    fun tearDown() {
        engine.stopMonitoring()
        awaitTrue(3_000L) { !engine.isRunning }
        engine.awaitEngineIdle()
    }

    // --- re-entrancy guard --------------------------------------------------

    @Test
    fun sampleOnce_rejectsCallersWhileAnotherSampleIsInFlight() {
        // Note: the guard is mutual exclusion, not "only ever one sample" —
        // callers that arrive *after* a sample finished are allowed to take
        // their own. What must never happen is two samples overlapping, which
        // is what would double-count deltas. So the first caller is held open
        // inside the guarded region and the rest must be rejected.
        val baseline = engine.uiState.value.tickCount
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)

        engine.sampleGuardHook = {
            entered.countDown()
            release.await(2, TimeUnit.SECONDS)
        }
        try {
            val holder = Thread { engine.sampleOnce() }
            holder.start()
            assertTrue("first caller never entered the guard", entered.await(2, TimeUnit.SECONDS))

            val others = (1..8).map { Thread { engine.sampleOnce() } }
            others.forEach { it.start() }
            others.forEach { it.join(3_000) }

            release.countDown()
            holder.join(3_000)
        } finally {
            release.countDown()
            engine.sampleGuardHook = null
        }

        assertEquals(
            "callers arriving mid-sample must be rejected, not queued in",
            baseline + 1,
            engine.uiState.value.tickCount
        )

        // And once the guard is free again, sampling resumes normally.
        engine.sampleOnce()
        assertEquals(baseline + 2, engine.uiState.value.tickCount)
    }

    // --- lifecycle ----------------------------------------------------------

    @Test
    fun startAndStopMonitoring_driveUiState() {
        engine.startMonitoring()
        awaitTrue { engine.isRunning }
        awaitTrue { engine.uiState.value.isMonitoring }

        engine.stopMonitoring()
        awaitTrue { !engine.isRunning }
        awaitTrue { !engine.uiState.value.isMonitoring }
    }

    @Test
    fun startMonitoring_isIdempotent() {
        engine.startMonitoring()
        awaitTrue { engine.isRunning }
        engine.startMonitoring() // second call must not spawn a second loop
        Thread.sleep(300)
        assertTrue(engine.isRunning)

        engine.stopMonitoring()
        awaitTrue { !engine.isRunning }
    }

    @Test
    fun monitoringError_isRecordedAndMonitoringStaysOff() {
        engine.startMonitoring()
        awaitTrue { engine.isRunning }

        engine.reportMonitoringError("Foreground service could not start (test).")

        assertEquals("Foreground service could not start (test).", engine.uiState.value.monitoringError)
        awaitTrue { !engine.isRunning }
        awaitTrue { !engine.uiState.value.isMonitoring }
    }

    @Test
    fun startMonitoring_clearsPreviousError() {
        engine.reportMonitoringError("boom")
        assertEquals("boom", engine.uiState.value.monitoringError)

        engine.startMonitoring()
        awaitTrue { engine.isRunning }
        awaitTrue { engine.uiState.value.monitoringError == null }
    }

    // --- elapsed-time accrual ----------------------------------------------

    @Test
    fun accrueScreenTime_usesRealElapsedDeltas() {
        engine.seedAccrualAnchor(10_000L)
        // Establish "screen on" with zero time passing.
        engine.accrueScreenTime(nowWallMs = 1_000L, nowElapsedMs = 10_000L, screenOnNow = true)
        val base = engine.peekDailyStats()

        // 30s later, still on.
        engine.accrueScreenTime(31_000L, 40_000L, true)
        assertEquals(30_000L, engine.peekDailyStats().screenOnMs - base.screenOnMs)
        assertEquals(0L, engine.peekDailyStats().screenOffMs - base.screenOffMs)

        // Transition to off: the gap up to the transition belonged to ON.
        engine.accrueScreenTime(46_000L, 46_000L, false)
        assertEquals(36_000L, engine.peekDailyStats().screenOnMs - base.screenOnMs)

        // Then 20s of screen-off.
        engine.accrueScreenTime(66_000L, 66_000L, false)
        assertEquals(36_000L, engine.peekDailyStats().screenOnMs - base.screenOnMs)
        assertEquals(20_000L, engine.peekDailyStats().screenOffMs - base.screenOffMs)
    }

    @Test
    fun accrueScreenTime_longSuspendedGapIsAttributedToScreenOff() {
        engine.seedAccrualAnchor(10_000L)
        engine.accrueScreenTime(1_000L, 10_000L, true) // screen on, no time passes
        val base = engine.peekDailyStats()

        // 10 minutes elapse in one tick: the loop was suspended in deep sleep,
        // so the screen cannot have been on. Even though the state reads "on"
        // now, the gap must be attributed to screen-off.
        engine.accrueScreenTime(601_000L, 610_000L, true)

        assertEquals(0L, engine.peekDailyStats().screenOnMs - base.screenOnMs)
        assertEquals(600_000L, engine.peekDailyStats().screenOffMs - base.screenOffMs)
    }

    @Test
    fun accrueScreenTime_neverAccruesNegativeTimeFromClockJumps() {
        engine.seedAccrualAnchor(100_000L)
        engine.accrueScreenTime(1_000L, 100_000L, false)
        val base = engine.peekDailyStats()

        // The monotonic clock going backwards must not add or subtract time.
        engine.accrueScreenTime(900L, 50_000L, false)
        assertEquals(0L, engine.peekDailyStats().screenOffMs - base.screenOffMs)
        assertEquals(0L, engine.peekDailyStats().screenOnMs - base.screenOnMs)
    }

    // --- network laboratory --------------------------------------------------

    @Test
    fun networkLabTest_userInitiated_recordsResultLocally_andClearsRunning() {
        val before = engine.uiState.value.networkLabResults.size

        engine.startNetworkLabTest(NetworkLabTestKind.SIGNAL, server = "test", durationMs = 1L)

        awaitTrue { engine.uiState.value.networkLabLastResult != null && !engine.uiState.value.networkLabRunning }

        val r = engine.uiState.value.networkLabLastResult!!
        assertEquals(NetworkLabTestKind.SIGNAL, r.kind)
        assertEquals("test", r.server)
        assertTrue(engine.uiState.value.networkLabResults.size >= before + 1)
        assertFalse(engine.uiState.value.networkLabRunning)
    }

    @Test
    fun networkLabTest_bytesToMbps_isCorrect() {
        // 1,000,000 bytes over 1 second = 8 Mbps
        assertEquals(8.0f, engine.bytesToMbps(1_000_000L, 1000L), 0.0001f)
        // 8000 bytes over 1 second = 0.064 Mbps
        assertEquals(0.064f, engine.bytesToMbps(8_000L, 1000L), 0.0001f)
        // no bytes -> 0
        assertEquals(0f, engine.bytesToMbps(0L, 1000L), 0f)
        // no duration -> 0
        assertEquals(0f, engine.bytesToMbps(100L, 0L), 0f)
    }

    @Test
    fun stopNetworkLabTest_whenIdle_doesNotThrow_andClearsRunning() {
        engine.stopNetworkLabTest()
        assertFalse(engine.uiState.value.networkLabRunning)
    }

    // --- network classification ---------------------------------------------

    @Test
    fun sampleOnce_reportsExplicitDisconnectedNetworkState() {
        val baseline = engine.uiState.value.tickCount

        engine.sampleOnce()

        val net = engine.uiState.value.network
        assertEquals(NetworkTransportState.DISCONNECTED, net.wifiState)
        assertFalse(net.wifiActive)
        assertEquals("Disconnected", net.wifiSsid)
        assertEquals(0L, net.wifiRxBytesPerSec)
        assertEquals(0L, net.wifiTxBytesPerSec)
        assertEquals(baseline + 1, engine.uiState.value.tickCount)
    }

    // --- external events ----------------------------------------------------

    @Test
    fun unlockEvents_areCountedOnceEach() {
        val base = engine.peekDailyStats().unlocks

        engine.onScreenStateChanged(screenOn = true, unlocked = true)
        awaitTrue { engine.peekDailyStats().unlocks == base + 1 }

        engine.onScreenStateChanged(screenOn = true, unlocked = true)
        awaitTrue { engine.peekDailyStats().unlocks == base + 2 }

        // A plain screen event does not count as an unlock.
        engine.onScreenStateChanged(screenOn = false, unlocked = false)
        Thread.sleep(200)
        assertEquals(base + 2, engine.peekDailyStats().unlocks)
    }

    @Test
    fun updateSettings_isReflectedInUiState() {
        engine.updateSettings { it.copy(chargeTargetPercent = 77) }
        assertEquals(77, engine.uiState.value.settings.chargeTargetPercent)
        assertEquals(77, engine.prefs.settings.value.chargeTargetPercent)
    }

    @Test
    fun uiStateUpdates_neverLoseConcurrentWrites() {
        // Two threads writing different fields through the atomic update path;
        // with plain read-modify-write one of the writes could be lost.
        val t1 = Thread {
            repeat(50) { i -> engine.updateSettings { it.copy(designBatteryMah = 3000 + i) } }
        }
        val t2 = Thread {
            repeat(50) { engine.updateSettings { it.copy(showSpeedInNotification = false) } }
        }
        t1.start(); t2.start(); t1.join(); t2.join()

        assertEquals(3049, engine.prefs.settings.value.designBatteryMah)
        assertFalse(engine.prefs.settings.value.showSpeedInNotification)
        assertEquals(3049, engine.uiState.value.settings.designBatteryMah)
        assertFalse(engine.uiState.value.settings.showSpeedInNotification)
    }
}
