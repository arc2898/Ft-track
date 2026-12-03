package com.arc2898.selftrack.monitor

import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import androidx.test.core.app.ApplicationProvider
import com.arc2898.selftrack.model.BatteryPoint
import com.arc2898.selftrack.model.ChargeState
import com.arc2898.selftrack.model.NetworkTransportState
import com.arc2898.selftrack.model.PlugType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Collector-level tests: the four-way charge state, current sign derivation,
 * intent parsing and the network callback registration lifecycle.
 */
@RunWith(RobolectricTestRunner::class)
class CollectorsTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    // --- charge state -------------------------------------------------------

    @Test
    fun chargeState_mapsEveryBatteryManagerStatus() {
        // Matched via the framework constants: AOSP numbers them
        // 3 = DISCHARGING and 4 = NOT_CHARGING, which is easy to swap.
        assertEquals(
            ChargeState.CHARGING,
            ChargeState.fromBatteryManagerStatus(BatteryManager.BATTERY_STATUS_CHARGING)
        )
        assertEquals(
            ChargeState.DISCHARGING,
            ChargeState.fromBatteryManagerStatus(BatteryManager.BATTERY_STATUS_DISCHARGING)
        )
        assertEquals(
            ChargeState.NOT_CHARGING,
            ChargeState.fromBatteryManagerStatus(BatteryManager.BATTERY_STATUS_NOT_CHARGING)
        )
        assertEquals(
            ChargeState.FULL,
            ChargeState.fromBatteryManagerStatus(BatteryManager.BATTERY_STATUS_FULL)
        )
        assertEquals(
            ChargeState.UNKNOWN,
            ChargeState.fromBatteryManagerStatus(BatteryManager.BATTERY_STATUS_UNKNOWN)
        )
        assertEquals(ChargeState.UNKNOWN, ChargeState.fromBatteryManagerStatus(0))
        assertEquals(ChargeState.UNKNOWN, ChargeState.fromBatteryManagerStatus(99))
    }

    @Test
    fun batteryPoint_derivedFlagsAskPreciseQuestions() {
        val charging = BatteryPoint(chargeState = ChargeState.CHARGING, plugType = PlugType.USB)
        assertTrue(charging.isCharging)
        assertTrue(charging.onExternalPower)
        assertEquals("Charging", charging.statusText)

        // Full but still plugged: not charging, yet a session must not end.
        val full = BatteryPoint(chargeState = ChargeState.FULL, plugType = PlugType.AC)
        assertFalse(full.isCharging)
        assertTrue(full.onExternalPower)
        assertEquals("Full", full.statusText)

        // Plugged but paused by the OS (85% limit, throttling): same story.
        val paused = BatteryPoint(chargeState = ChargeState.NOT_CHARGING, plugType = PlugType.AC)
        assertFalse(paused.isCharging)
        assertTrue(paused.onExternalPower)

        val discharging = BatteryPoint(chargeState = ChargeState.DISCHARGING, plugType = PlugType.NONE)
        assertFalse(discharging.isCharging)
        assertFalse(discharging.onExternalPower)
        assertFalse(discharging.isPlugged)
    }

    // --- battery collector --------------------------------------------------

    @Test
    fun batteryCollector_parsesChargeStateFromStickyIntent() {
        val collector = BatteryCollector(context)
        val intent = Intent(Intent.ACTION_BATTERY_CHANGED).apply {
            putExtra(BatteryManager.EXTRA_LEVEL, 80)
            putExtra(BatteryManager.EXTRA_SCALE, 100)
            putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_FULL)
            putExtra(BatteryManager.EXTRA_PLUGGED, BatteryManager.BATTERY_PLUGGED_AC)
            putExtra(BatteryManager.EXTRA_TEMPERATURE, 320) // 32.0 C
            putExtra(BatteryManager.EXTRA_VOLTAGE, 4100)
        }

        val point = collector.readSnapshot(intent, nowMs = 12_345L)

        assertEquals(12_345L, point.timestampMs)
        assertEquals(80, point.level)
        assertEquals(ChargeState.FULL, point.chargeState)
        assertEquals(PlugType.AC, point.plugType)
        assertFalse(point.isCharging)
        assertTrue(point.onExternalPower)
        assertEquals(32f, point.tempC, 0.01f)
        assertEquals(4100, point.voltageMv)
        assertEquals("Full", point.statusText)
    }

    @Test
    fun batteryCollector_dischargingIntentIsNotTreatedAsCharging() {
        val collector = BatteryCollector(context)
        val intent = Intent(Intent.ACTION_BATTERY_CHANGED).apply {
            putExtra(BatteryManager.EXTRA_LEVEL, 40)
            putExtra(BatteryManager.EXTRA_SCALE, 100)
            putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_DISCHARGING)
            putExtra(BatteryManager.EXTRA_PLUGGED, 0)
        }

        val point = collector.readSnapshot(intent, nowMs = 1L)
        assertEquals(ChargeState.DISCHARGING, point.chargeState)
        assertEquals(PlugType.NONE, point.plugType)
        assertFalse(point.onExternalPower)
    }

    @Test
    fun normalizeCurrentMa_signFollowsChargeStateNotRawSensorSign() {
        val collector = BatteryCollector(context)

        // Microamp magnitudes (OEM convention above 25000).
        assertEquals(
            250f,
            collector.normalizeCurrentMa(250_000, ChargeState.CHARGING, PlugType.AC),
            0.01f
        )
        assertEquals(
            -250f,
            collector.normalizeCurrentMa(250_000, ChargeState.DISCHARGING, PlugType.NONE),
            0.01f
        )

        // Already in milliamps.
        assertEquals(
            150f,
            collector.normalizeCurrentMa(150, ChargeState.CHARGING, PlugType.USB),
            0.01f
        )

        // Full / paused while plugged: still treated as into-cell, so the UI
        // does not claim the phone is draining while on the charger.
        assertEquals(
            80f,
            collector.normalizeCurrentMa(80, ChargeState.FULL, PlugType.AC),
            0.01f
        )
        assertEquals(
            60f,
            collector.normalizeCurrentMa(60, ChargeState.NOT_CHARGING, PlugType.AC),
            0.01f
        )

        // Unknown state falls back to the plug presence.
        assertEquals(
            -40f,
            collector.normalizeCurrentMa(40, ChargeState.UNKNOWN, PlugType.NONE),
            0.01f
        )

        // Zero and the Int.MIN_VALUE sentinel stay zero.
        assertEquals(0f, collector.normalizeCurrentMa(0, ChargeState.CHARGING, PlugType.AC), 0.01f)
        assertEquals(
            0f,
            collector.normalizeCurrentMa(Int.MIN_VALUE, ChargeState.DISCHARGING, PlugType.NONE),
            0.01f
        )
    }

    // --- network collector lifecycle ----------------------------------------

    @Test
    fun networkCollector_startAndStopAreIdempotent() {
        val collector = NetworkCollector(context)
        collector.start()
        collector.start() // must not double-register
        collector.stop()
        collector.stop() // must be safe to stop twice
    }

    @Test
    fun networkCollector_stopIsSafeWithoutStart_andRestartWorks() {
        val collector = NetworkCollector(context)
        collector.stop() // nothing registered yet — must not throw
        collector.start()
        collector.stop()
        collector.start() // restart after stop works
        collector.stop()
    }

    // --- network classification ---------------------------------------------

    @Test
    fun networkCollector_reportsNoWifiUsageWhenTransportIsDisconnected() {
        val collector = NetworkCollector(context)
        collector.start() // seeds TrafficStats baselines
        collector.stop()

        val tick = collector.sampleSecond()

        // With no Wi-Fi transport up, the collector must report a disconnected
        // state and emit no Wi-Fi traffic — never fabricate usage from the
        // cellular/VPN/other counters.
        assertEquals(NetworkTransportState.DISCONNECTED, tick.wifiIdentity.state)
        assertEquals(false, tick.wifiIdentity.active)
        assertEquals("Disconnected", tick.wifiIdentity.displayName)
        assertEquals(0L, tick.wifiRxDelta)
        assertEquals(0L, tick.wifiTxDelta)
        assertEquals(0L, tick.mobileRxDelta)
        assertEquals(0L, tick.mobileTxDelta)
    }

    @Test
    fun permissionChecker_returnsCoherentStatusWithoutThrowing() {
        // No assertions on granted/denied values: Robolectric's defaults for
        // AppOps/permissions are not the real device's. The point is that every
        // field is populated, no binder call blows up on a fresh install, and
        // repeated checks are deterministic.
        val perms = PermissionChecker.check(context)
        assertEquals(perms, PermissionChecker.check(context))
    }
}
