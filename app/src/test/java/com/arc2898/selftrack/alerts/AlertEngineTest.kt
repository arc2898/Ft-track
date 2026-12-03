package com.arc2898.selftrack.alerts

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.arc2898.selftrack.SelfTrackApplication
import com.arc2898.selftrack.model.BatteryPoint
import com.arc2898.selftrack.model.ChargeState
import com.arc2898.selftrack.model.NetworkPoint
import com.arc2898.selftrack.model.SelfTrackSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

class FakeNotifier : AlertNotifier {
    val posted = mutableListOf<Alert>()
    val familyPosted = mutableListOf<Pair<Alert, String>>()
    override fun post(alert: Alert) { posted += alert }
    override fun postFamily(alert: Alert, deviceId: String) { familyPosted += alert to deviceId }
}

@RunWith(RobolectricTestRunner::class)
class AlertEngineTest {

    private lateinit var context: Context
    private lateinit var db: com.arc2898.selftrack.data.SelfTrackDatabaseHelper
    private lateinit var notifier: FakeNotifier
    private lateinit var engine: AlertEngine

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<SelfTrackApplication>()
        context = app
        app.engine.awaitEngineIdle()
        db = com.arc2898.selftrack.data.SelfTrackDatabaseHelper(context)
        notifier = FakeNotifier()
        engine = AlertEngine(context, db, notifier, familyDeviceIds = { listOf("fam-1") })
        engine.clearHistory(); engine.resetCooldowns()
    }

    @Test
    fun quietHours_isQuiet_crossingMidnight() {
        val qh = QuietHours(enabled = true, startMinuteOfDay = 22 * 60, endMinuteOfDay = 7 * 60)
        assertTrue(qh.isQuiet(23 * 60)); assertTrue(qh.isQuiet(3 * 60)); assertFalse(qh.isQuiet(12 * 60))
        assertFalse(QuietHours(enabled = false, 0, 1439).isQuiet(600))
    }

    @Test
    fun lowBattery_isRealWarning_persisted_andAcknowledged() {
        val bat = BatteryPoint(level = 10, tempC = 30f, chargeState = ChargeState.DISCHARGING)
        engine.evaluateBattery(bat, sessionStartMs = 1L, nowMs = 1_000L, cfg = SelfTrackSettings())

        assertTrue(notifier.posted.any { it.kind == AlertKind.LOW_BATTERY })
        assertTrue(notifier.posted.any { it.origin == AlertOrigin.REAL_DEVICE_WARNING })
        val history = engine.history()
        assertTrue(history.any { it["kind"] == "LOW_BATTERY" })
        assertTrue(history.any { it["origin"] == "REAL_DEVICE_WARNING" })

        val id = history.first { it["kind"] == "LOW_BATTERY" }["id"]!!.toLong()
        assertTrue(engine.acknowledge(id))
        assertTrue(engine.history().any { it["id"] == id.toString() && it["acknowledged"] == "1" })
    }

    @Test
    fun severeThermal_isCritical() {
        val bat = BatteryPoint(level = 80, tempC = 55f, chargeState = ChargeState.CHARGING)
        engine.evaluateBattery(bat, 1L, 1_000L, SelfTrackSettings())
        assertTrue(notifier.posted.any { it.kind == AlertKind.SEVERE_THERMAL && it.category == AlertCategory.CRITICAL })
    }

    @Test
    fun duplicateSuppression_andCooldown() {
        val bat = BatteryPoint(level = 8, tempC = 30f, chargeState = ChargeState.DISCHARGING)
        engine.evaluateBattery(bat, 1L, 1_000L, SelfTrackSettings())
        val afterFirst = notifier.posted.count { it.kind == AlertKind.LOW_BATTERY }
        engine.evaluateBattery(bat, 1L, 2_000L, SelfTrackSettings())
        val afterSecond = notifier.posted.count { it.kind == AlertKind.LOW_BATTERY }
        assertEquals(afterFirst, afterSecond)
        assertEquals(1, afterFirst)
    }

    @Test
    fun quietHours_suppressesNotification_butRecordsInAppHistory() {
        engine.updateSettings { it.copy(quietHours = QuietHours(enabled = true, startMinuteOfDay = 0, endMinuteOfDay = 1439)) }
        val nowMs = System.currentTimeMillis()
        engine.emit(AlertKind.STORAGE_LOW, nowMs, title = "Storage low", body = "x", origin = AlertOrigin.REAL_DEVICE_WARNING)
        assertTrue(notifier.posted.isEmpty())
        assertTrue(engine.history().any { it["kind"] == "STORAGE_LOW" })
    }

    @Test
    fun networkSwitched_isInformation() {
        engine.evaluateNetwork(NetworkPoint(wifiActive = true), 1_000L)
        engine.evaluateNetwork(NetworkPoint(mobileActive = true), 2_000L)
        assertTrue(notifier.posted.any { it.kind == AlertKind.NETWORK_SWITCHED && it.category == AlertCategory.INFORMATION })
    }

    @Test
    fun speedTestFinished_isInformation() {
        engine.speedTestFinished("Download finished", 1_000L)
        assertTrue(notifier.posted.any { it.kind == AlertKind.SPEED_TEST_FINISHED })
    }

    @Test
    fun storageCritical_isCritical() {
        engine.evaluateStorage(freeBytes = 1L, totalBytes = 100L, nowMs = 1_000L)
        assertTrue(notifier.posted.any { it.kind == AlertKind.CRITICAL_LOW_STORAGE && it.category == AlertCategory.CRITICAL })
    }

    @Test
    fun chargingStarted_isInformation() {
        engine.evaluateBattery(BatteryPoint(level = 50, tempC = 30f, chargeState = ChargeState.CHARGING), 1L, 1_000L, SelfTrackSettings())
        assertTrue(notifier.posted.any { it.kind == AlertKind.CHARGING_STARTED })
    }

    @Test
    fun familyNotifications_optional() {
        engine.updateSettings { it.copy(familyNotificationsEnabled = true) }
        engine.emit(AlertKind.UNUSUAL_NETWORK_CONSUMPTION, 1_000L, title = "x", body = "y", origin = AlertOrigin.REAL_DEVICE_WARNING, dedupeKey = "famtest")
        assertTrue(notifier.familyPosted.any { it.second == "fam-1" })
    }

    @Test
    fun cpuSustained_honestNoOpWhenNull() {
        engine.evaluateCpu(null, 1_000L)
        assertFalse(notifier.posted.any { it.kind == AlertKind.SUSTAINED_HIGH_CPU })
    }
}
