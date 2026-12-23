package com.arc2898.selftrack.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.arc2898.selftrack.model.BatteryPoint
import com.arc2898.selftrack.model.BatterySession
import com.arc2898.selftrack.model.NetworkPoint
import com.arc2898.selftrack.model.NetworkRange
import com.arc2898.selftrack.model.PlugType
import com.arc2898.selftrack.model.SimNetworkUsage
import com.arc2898.selftrack.model.WifiNetworkUsage
import com.arc2898.selftrack.util.Formatters

data class DailyDeviceStats(
    val dayKey: String,
    val screenOnMs: Long = 0L,
    val screenOffMs: Long = 0L,
    val unlocks: Int = 0,
    val thermalStressSec: Int = 0,
    val fastChargeSec: Int = 0,
    val deepDischargeEvents: Int = 0
)

class SelfTrackDatabaseHelper(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE telemetry_samples (
                ts INTEGER PRIMARY KEY,
                bat_level INTEGER NOT NULL,
                bat_charging INTEGER NOT NULL,
                bat_current_ma REAL NOT NULL,
                bat_voltage_mv INTEGER NOT NULL,
                bat_power_w REAL NOT NULL,
                bat_temp_c REAL NOT NULL,
                wifi_rx_bps INTEGER NOT NULL,
                wifi_tx_bps INTEGER NOT NULL,
                mob_rx_bps INTEGER NOT NULL,
                mob_tx_bps INTEGER NOT NULL,
                screen_on INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_samples_ts ON telemetry_samples(ts)")

        db.execSQL(
            """
            CREATE TABLE battery_sessions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                is_charging INTEGER NOT NULL,
                start_ts INTEGER NOT NULL,
                end_ts INTEGER NOT NULL,
                start_level INTEGER NOT NULL,
                end_level INTEGER NOT NULL,
                avg_power_w REAL NOT NULL,
                peak_temp_c REAL NOT NULL,
                min_temp_c REAL NOT NULL,
                plug_type TEXT NOT NULL,
                sot_ms INTEGER NOT NULL,
                sample_count INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE wifi_daily_usage (
                day_key TEXT NOT NULL,
                ssid_key TEXT NOT NULL,
                display_name TEXT NOT NULL,
                bssid TEXT NOT NULL,
                rx_bytes INTEGER NOT NULL,
                tx_bytes INTEGER NOT NULL,
                active_seconds INTEGER NOT NULL,
                peak_rx_bps INTEGER NOT NULL,
                peak_tx_bps INTEGER NOT NULL,
                last_seen_ts INTEGER NOT NULL,
                PRIMARY KEY (day_key, ssid_key)
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE sim_daily_usage (
                day_key TEXT NOT NULL,
                sim_key TEXT NOT NULL,
                sub_id INTEGER NOT NULL,
                slot_index INTEGER NOT NULL,
                display_name TEXT NOT NULL,
                carrier_name TEXT NOT NULL,
                network_type TEXT NOT NULL,
                rx_bytes INTEGER NOT NULL,
                tx_bytes INTEGER NOT NULL,
                active_seconds INTEGER NOT NULL,
                peak_rx_bps INTEGER NOT NULL,
                peak_tx_bps INTEGER NOT NULL,
                last_seen_ts INTEGER NOT NULL,
                PRIMARY KEY (day_key, sim_key)
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE device_daily_usage (
                day_key TEXT PRIMARY KEY,
                screen_on_ms INTEGER NOT NULL,
                screen_off_ms INTEGER NOT NULL,
                unlocks INTEGER NOT NULL,
                thermal_stress_sec INTEGER NOT NULL,
                fast_charge_sec INTEGER NOT NULL,
                deep_discharge_events INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Future migrations go here
    }

    @Synchronized
    fun insertSample(bat: BatteryPoint, net: NetworkPoint, screenOn: Boolean) {
        val db = writableDatabase
        val values = ContentValues().apply {
            put("ts", bat.timestampMs)
            put("bat_level", bat.level)
            put("bat_charging", if (bat.isCharging) 1 else 0)
            put("bat_current_ma", bat.currentMa)
            put("bat_voltage_mv", bat.voltageMv)
            put("bat_power_w", bat.powerWatts)
            put("bat_temp_c", bat.tempC)
            put("wifi_rx_bps", net.wifiRxBytesPerSec)
            put("wifi_tx_bps", net.wifiTxBytesPerSec)
            put("mob_rx_bps", net.mobileRxBytesPerSec)
            put("mob_tx_bps", net.mobileTxBytesPerSec)
            put("screen_on", if (screenOn) 1 else 0)
        }
        db.insertWithOnConflict("telemetry_samples", null, values, SQLiteDatabase.CONFLICT_REPLACE)

        // Prune samples older than 7 days
        val cutoff = System.currentTimeMillis() - 7L * 24L * 3600L * 1000L
        db.delete("telemetry_samples", "ts < ?", arrayOf(cutoff.toString()))
    }

    @Synchronized
    fun queryTelemetryHistory(sinceMs: Long, maxPoints: Int = 180): Pair<List<BatteryPoint>, List<NetworkPoint>> {
        val db = readableDatabase
        val allBat = mutableListOf<BatteryPoint>()
        val allNet = mutableListOf<NetworkPoint>()

        db.rawQuery(
            """
            SELECT ts, bat_level, bat_charging, bat_current_ma, bat_voltage_mv, bat_power_w, bat_temp_c,
                   wifi_rx_bps, wifi_tx_bps, mob_rx_bps, mob_tx_bps
            FROM telemetry_samples
            WHERE ts >= ?
            ORDER BY ts ASC
            """.trimIndent(),
            arrayOf(sinceMs.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val ts = c.getLong(0)
                val charging = c.getInt(2) == 1
                allBat += BatteryPoint(
                    timestampMs = ts,
                    level = c.getInt(1),
                    isCharging = charging,
                    statusText = if (charging) "Charging" else "Discharging",
                    currentMa = c.getFloat(3),
                    voltageMv = c.getInt(4),
                    powerWatts = c.getFloat(5),
                    tempC = c.getFloat(6)
                )
                allNet += NetworkPoint(
                    timestampMs = ts,
                    wifiRxBytesPerSec = c.getLong(7),
                    wifiTxBytesPerSec = c.getLong(8),
                    mobileRxBytesPerSec = c.getLong(9),
                    mobileTxBytesPerSec = c.getLong(10)
                )
            }
        }

        if (maxPoints <= 0) return emptyList<BatteryPoint>() to emptyList()
        if (allBat.size <= maxPoints) return allBat to allNet
        if (maxPoints == 1) {
            return listOf(allBat.last()) to listOf(allNet.last())
        }

        // Pick indices across [0, lastIndex] so both endpoints are guaranteed to survive.
        val sampledBat = ArrayList<BatteryPoint>(maxPoints)
        val sampledNet = ArrayList<NetworkPoint>(maxPoints)
        val lastIndex = allBat.lastIndex
        for (pointIndex in 0 until maxPoints) {
            val sourceIndex = (pointIndex.toLong() * lastIndex / (maxPoints - 1)).toInt()
            sampledBat += allBat[sourceIndex]
            sampledNet += allNet[sourceIndex]
        }
        return sampledBat to sampledNet
    }

    @Synchronized
    fun upsertBatterySession(session: BatterySession): Long {
        val db = writableDatabase
        val values = ContentValues().apply {
            put("is_charging", if (session.isCharging) 1 else 0)
            put("start_ts", session.startTimeMs)
            put("end_ts", session.endTimeMs)
            put("start_level", session.startLevel)
            put("end_level", session.endLevel)
            put("avg_power_w", session.avgPowerWatts)
            put("peak_temp_c", session.peakTempC)
            put("min_temp_c", session.minTempC)
            put("plug_type", session.plugType.name)
            put("sot_ms", session.screenOnDuringSessionMs)
            put("sample_count", session.sampleCount)
        }
        return if (session.id > 0L) {
            db.update("battery_sessions", values, "id = ?", arrayOf(session.id.toString()))
            session.id
        } else {
            db.insert("battery_sessions", null, values)
        }
    }

    @Synchronized
    fun getRecentBatterySessions(limit: Int = 30): List<BatterySession> {
        val db = readableDatabase
        val list = mutableListOf<BatterySession>()
        db.rawQuery(
            """
            SELECT id, is_charging, start_ts, end_ts, start_level, end_level, avg_power_w,
                   peak_temp_c, min_temp_c, plug_type, sot_ms, sample_count
            FROM battery_sessions
            ORDER BY start_ts DESC
            LIMIT ?
            """.trimIndent(),
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val plug = runCatching { PlugType.valueOf(c.getString(9)) }.getOrDefault(PlugType.NONE)
                list += BatterySession(
                    id = c.getLong(0),
                    isCharging = c.getInt(1) == 1,
                    startTimeMs = c.getLong(2),
                    endTimeMs = c.getLong(3),
                    startLevel = c.getInt(4),
                    endLevel = c.getInt(5),
                    avgPowerWatts = c.getFloat(6),
                    peakTempC = c.getFloat(7),
                    minTempC = c.getFloat(8),
                    plugType = plug,
                    screenOnDuringSessionMs = c.getLong(10),
                    sampleCount = c.getInt(11)
                )
            }
        }
        return list
    }

    @Synchronized
    fun addWifiUsageDelta(
        dayKey: String,
        ssidKey: String,
        displayName: String,
        bssid: String,
        rxDelta: Long,
        txDelta: Long,
        activeSecDelta: Long,
        rxRateBps: Long,
        txRateBps: Long,
        nowMs: Long
    ) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            var existingFound = false
            var curRx = 0L
            var curTx = 0L
            var curSec = 0L
            var curPeakRx = 0L
            var curPeakTx = 0L
            var curName = displayName
            var curBssid = bssid

            db.rawQuery(
                """
                SELECT rx_bytes, tx_bytes, active_seconds, peak_rx_bps, peak_tx_bps, display_name, bssid
                FROM wifi_daily_usage WHERE day_key = ? AND ssid_key = ?
                """.trimIndent(),
                arrayOf(dayKey, ssidKey)
            ).use { c ->
                if (c.moveToFirst()) {
                    existingFound = true
                    curRx = c.getLong(0)
                    curTx = c.getLong(1)
                    curSec = c.getLong(2)
                    curPeakRx = c.getLong(3)
                    curPeakTx = c.getLong(4)
                    if (displayName.isBlank()) curName = c.getString(5)
                    if (bssid.isBlank()) curBssid = c.getString(6)
                }
            }

            val values = ContentValues().apply {
                put("day_key", dayKey)
                put("ssid_key", ssidKey)
                put("display_name", curName)
                put("bssid", curBssid)
                put("rx_bytes", curRx + rxDelta)
                put("tx_bytes", curTx + txDelta)
                put("active_seconds", curSec + activeSecDelta)
                put("peak_rx_bps", maxOf(curPeakRx, rxRateBps))
                put("peak_tx_bps", maxOf(curPeakTx, txRateBps))
                put("last_seen_ts", nowMs)
            }
            if (existingFound) {
                db.update("wifi_daily_usage", values, "day_key = ? AND ssid_key = ?", arrayOf(dayKey, ssidKey))
            } else {
                db.insert("wifi_daily_usage", null, values)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun addSimUsageDelta(
        dayKey: String,
        simKey: String,
        subId: Int,
        slotIndex: Int,
        displayName: String,
        carrierName: String,
        networkType: String,
        rxDelta: Long,
        txDelta: Long,
        activeSecDelta: Long,
        rxRateBps: Long,
        txRateBps: Long,
        nowMs: Long
    ) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            var existingFound = false
            var curRx = 0L
            var curTx = 0L
            var curSec = 0L
            var curPeakRx = 0L
            var curPeakTx = 0L

            db.rawQuery(
                """
                SELECT rx_bytes, tx_bytes, active_seconds, peak_rx_bps, peak_tx_bps
                FROM sim_daily_usage WHERE day_key = ? AND sim_key = ?
                """.trimIndent(),
                arrayOf(dayKey, simKey)
            ).use { c ->
                if (c.moveToFirst()) {
                    existingFound = true
                    curRx = c.getLong(0)
                    curTx = c.getLong(1)
                    curSec = c.getLong(2)
                    curPeakRx = c.getLong(3)
                    curPeakTx = c.getLong(4)
                }
            }

            val values = ContentValues().apply {
                put("day_key", dayKey)
                put("sim_key", simKey)
                put("sub_id", subId)
                put("slot_index", slotIndex)
                put("display_name", displayName)
                put("carrier_name", carrierName)
                put("network_type", networkType)
                put("rx_bytes", curRx + rxDelta)
                put("tx_bytes", curTx + txDelta)
                put("active_seconds", curSec + activeSecDelta)
                put("peak_rx_bps", maxOf(curPeakRx, rxRateBps))
                put("peak_tx_bps", maxOf(curPeakTx, txRateBps))
                put("last_seen_ts", nowMs)
            }
            if (existingFound) {
                db.update("sim_daily_usage", values, "day_key = ? AND sim_key = ?", arrayOf(dayKey, simKey))
            } else {
                db.insert("sim_daily_usage", null, values)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun getWifiUsage(range: NetworkRange, activeSsidKey: String?): List<WifiNetworkUsage> {
        val db = readableDatabase
        val (whereClause, args) = buildDayRangeWhere(range)
        val sql = """
            SELECT ssid_key, MAX(display_name), MAX(bssid),
                   SUM(rx_bytes), SUM(tx_bytes), SUM(active_seconds),
                   MAX(peak_rx_bps), MAX(peak_tx_bps), MAX(last_seen_ts)
            FROM wifi_daily_usage
            $whereClause
            GROUP BY ssid_key
            ORDER BY (SUM(rx_bytes) + SUM(tx_bytes)) DESC, MAX(last_seen_ts) DESC
        """.trimIndent()

        val result = mutableListOf<WifiNetworkUsage>()
        db.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                val key = c.getString(0)
                result += WifiNetworkUsage(
                    ssidKey = key,
                    displayName = c.getString(1),
                    bssid = c.getString(2),
                    rxBytes = c.getLong(3),
                    txBytes = c.getLong(4),
                    activeSeconds = c.getLong(5),
                    peakRxBytesPerSec = c.getLong(6),
                    peakTxBytesPerSec = c.getLong(7),
                    lastSeenMs = c.getLong(8),
                    isCurrentlyActive = key == activeSsidKey
                )
            }
        }
        return result
    }

    @Synchronized
    fun getSimUsage(range: NetworkRange, activeSimKey: String?): List<SimNetworkUsage> {
        val db = readableDatabase
        val (whereClause, args) = buildDayRangeWhere(range)
        val sql = """
            SELECT sim_key, MAX(sub_id), MAX(slot_index), MAX(display_name), MAX(carrier_name),
                   MAX(network_type), SUM(rx_bytes), SUM(tx_bytes), SUM(active_seconds),
                   MAX(peak_rx_bps), MAX(peak_tx_bps), MAX(last_seen_ts)
            FROM sim_daily_usage
            $whereClause
            GROUP BY sim_key
            ORDER BY (SUM(rx_bytes) + SUM(tx_bytes)) DESC, MAX(slot_index) ASC
        """.trimIndent()

        val result = mutableListOf<SimNetworkUsage>()
        db.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                val key = c.getString(0)
                result += SimNetworkUsage(
                    simKey = key,
                    subscriptionId = c.getInt(1),
                    slotIndex = c.getInt(2),
                    displayName = c.getString(3),
                    carrierName = c.getString(4),
                    networkTypeLabel = c.getString(5),
                    rxBytes = c.getLong(6),
                    txBytes = c.getLong(7),
                    activeSeconds = c.getLong(8),
                    peakRxBytesPerSec = c.getLong(9),
                    peakTxBytesPerSec = c.getLong(10),
                    lastSeenMs = c.getLong(11),
                    isCurrentlyActive = key == activeSimKey
                )
            }
        }
        return result
    }

    private fun buildDayRangeWhere(range: NetworkRange): Pair<String, Array<String>> {
        val now = System.currentTimeMillis()
        return when (range) {
            NetworkRange.TODAY -> "WHERE day_key = ?" to arrayOf(Formatters.dayKey(now))
            NetworkRange.SEVEN_DAYS -> {
                val weekAgo = Formatters.dayKey(now - 6L * 24L * 3600L * 1000L)
                "WHERE day_key >= ?" to arrayOf(weekAgo)
            }
            NetworkRange.ALL_TIME -> "" to emptyArray()
        }
    }

    @Synchronized
    fun getOrCreateDailyDeviceStats(dayKey: String): DailyDeviceStats {
        val db = readableDatabase
        db.rawQuery(
            """
            SELECT screen_on_ms, screen_off_ms, unlocks, thermal_stress_sec, fast_charge_sec, deep_discharge_events
            FROM device_daily_usage WHERE day_key = ?
            """.trimIndent(),
            arrayOf(dayKey)
        ).use { c ->
            if (c.moveToFirst()) {
                return DailyDeviceStats(
                    dayKey = dayKey,
                    screenOnMs = c.getLong(0),
                    screenOffMs = c.getLong(1),
                    unlocks = c.getInt(2),
                    thermalStressSec = c.getInt(3),
                    fastChargeSec = c.getInt(4),
                    deepDischargeEvents = c.getInt(5)
                )
            }
        }
        return DailyDeviceStats(dayKey = dayKey)
    }

    @Synchronized
    fun saveDailyDeviceStats(stats: DailyDeviceStats) {
        val db = writableDatabase
        val values = ContentValues().apply {
            put("day_key", stats.dayKey)
            put("screen_on_ms", stats.screenOnMs)
            put("screen_off_ms", stats.screenOffMs)
            put("unlocks", stats.unlocks)
            put("thermal_stress_sec", stats.thermalStressSec)
            put("fast_charge_sec", stats.fastChargeSec)
            put("deep_discharge_events", stats.deepDischargeEvents)
        }
        db.insertWithOnConflict("device_daily_usage", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    @Synchronized
    fun clearAllData() {
        val db = writableDatabase
        db.delete("telemetry_samples", null, null)
        db.delete("battery_sessions", null, null)
        db.delete("wifi_daily_usage", null, null)
        db.delete("sim_daily_usage", null, null)
        db.delete("device_daily_usage", null, null)
    }

    companion object {
        private const val DB_NAME = "self_track.db"
        private const val DB_VERSION = 1
    }
}
