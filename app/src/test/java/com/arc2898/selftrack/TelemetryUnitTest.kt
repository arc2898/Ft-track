package com.arc2898.selftrack

import com.arc2898.selftrack.model.BatterySession
import com.arc2898.selftrack.model.NetworkPoint
import com.arc2898.selftrack.model.PlugType
import com.arc2898.selftrack.model.SimNetworkUsage
import com.arc2898.selftrack.model.WifiNetworkUsage
import com.arc2898.selftrack.util.Formatters
import org.junit.Assert.assertEquals
import org.junit.Test

class TelemetryUnitTest {

    @Test
    fun formatBytes_formatsUnitsAccurately() {
        assertEquals("512 B", Formatters.formatBytes(512L))
        assertEquals("2.0 KB", Formatters.formatBytes(2048L))
        assertEquals("1.50 MB", Formatters.formatBytes(1572864L))
        assertEquals("1.00 GB", Formatters.formatBytes(1073741824L))
    }

    @Test
    fun formatSpeed_formatsPerSecondRates() {
        assertEquals("0 B/s", Formatters.formatSpeed(0L))
        assertEquals("500.0 KB/s", Formatters.formatSpeed(512_000L))
        assertEquals("2.00 MB/s", Formatters.formatSpeed(2L * 1024L * 1024L))
    }

    @Test
    fun formatCurrentAndPower_signsMatchDirection() {
        assertEquals("+1450 mA", Formatters.formatCurrentMa(1450f))
        assertEquals("-320 mA", Formatters.formatCurrentMa(-320f))
        assertEquals("18.4 W", Formatters.formatPowerWatts(18.42f))
        assertEquals("34.5°C", Formatters.formatTempC(34.5f))
    }

    @Test
    fun batterySession_computesDeltaAndDuration() {
        val session = BatterySession(
            id = 1L,
            isCharging = true,
            startTimeMs = 1_000L,
            endTimeMs = 601_000L,
            startLevel = 22,
            endLevel = 80,
            avgPowerWatts = 19.5f,
            peakTempC = 37.2f,
            minTempC = 31.0f,
            plugType = PlugType.AC,
            screenOnDuringSessionMs = 120_000L
        )
        assertEquals(58, session.deltaPercent)
        assertEquals(600_000L, session.durationMs)
    }

    @Test
    fun networkPoint_tracksWifiAndMobileSimultaneously() {
        val point = NetworkPoint(
            wifiRxBytesPerSec = 1_000_000L,
            wifiTxBytesPerSec = 250_000L,
            mobileRxBytesPerSec = 100_000L,
            mobileTxBytesPerSec = 25_000L,
            wifiActive = true,
            mobileActive = true
        )
        assertEquals(1_250_000L, point.wifiTotalBytesPerSec)
        assertEquals(125_000L, point.mobileTotalBytesPerSec)
        assertEquals(1_375_000L, point.combinedBytesPerSec)
    }

    @Test
    fun wifiAndSimUsage_keepSeparateTotals() {
        val homeWifi = WifiNetworkUsage("ssid_home", "Home_5G", "", 800_000_000L, 100_000_000L, 3600L, 50_000_000L, 10_000_000L, 1000L, true)
        val officeWifi = WifiNetworkUsage("ssid_office", "Office_WiFi", "", 200_000_000L, 50_000_000L, 1800L, 20_000_000L, 5_000_000L, 900L, false)
        val sim1 = SimNetworkUsage("sim_1", 1, 0, "SIM 1 • CarrierA", "CarrierA", "5G", 500_000_000L, 40_000_000L, 2400L, 12_000_000L, 3_000_000L, 1000L, true)
        val sim2 = SimNetworkUsage("sim_2", 2, 1, "SIM 2 • CarrierB", "CarrierB", "4G LTE", 60_000_000L, 10_000_000L, 600L, 4_000_000L, 1_000_000L, 800L, false)

        assertEquals(900_000_000L, homeWifi.totalBytes)
        assertEquals(250_000_000L, officeWifi.totalBytes)
        assertEquals(540_000_000L, sim1.totalBytes)
        assertEquals(70_000_000L, sim2.totalBytes)
    }
}
