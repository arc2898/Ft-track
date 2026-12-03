package com.arc2898.selftrack.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.arc2898.selftrack.model.BatteryPoint
import com.arc2898.selftrack.model.BatterySession
import com.arc2898.selftrack.model.ChargeState
import com.arc2898.selftrack.model.NetworkLabResult
import com.arc2898.selftrack.model.NetworkLabTestKind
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
) {
    /** True when no time or event has been accrued yet (used to merge a first DB load). */
    val isZero: Boolean
        get() = screenOnMs == 0L && screenOffMs == 0L && unlocks == 0 &&
            thermalStressSec == 0 && fastChargeSec == 0 && deepDischargeEvents == 0
}

/**
 * One pending per-Wi-Fi delta, captured on the monitor thread and handed to the
 * DB as an immutable value. The active-time delta is kept in milliseconds so
 * sub-second accrual survives batching; the remainder is carried back into the
 * pending map.
 */
data class WifiDeltaWrite(
    val dayKey: String,
    val ssidKey: String,
    val displayName: String,
    val bssid: String,
    val rxDelta: Long,
    val txDelta: Long,
    val activeSecDelta: Long,
    val rxPeakBps: Long,
    val txPeakBps: Long,
    val lastSeenMs: Long
)

/** One pending per-SIM delta, same contract as [WifiDeltaWrite]. */
data class SimDeltaWrite(
    val dayKey: String,
    val simKey: String,
    val subId: Int,
    val slotIndex: Int,
    val displayName: String,
    val carrierName: String,
    val networkType: String,
    val rxDelta: Long,
    val txDelta: Long,
    val activeSecDelta: Long,
    val rxPeakBps: Long,
    val txPeakBps: Long,
    val lastSeenMs: Long
)

/** A telemetry sample captured at flush time; [screenOn] is the observed state. */
data class SampleWrite(
    val bat: BatteryPoint,
    val net: NetworkPoint,
    val screenOn: Boolean
)

/**
 * An immutable snapshot of everything the engine wants persisted from one
 * sampling tick. Captured on the single monitor thread, written on IO inside
 * one transaction — no database write ever reads live engine state.
 */
data class PersistBatch(
    val dailyStats: DailyDeviceStats,
    val wifiDeltas: List<WifiDeltaWrite> = emptyList(),
    val simDeltas: List<SimDeltaWrite> = emptyList(),
    /** Battery sessions to upsert, finalized session first when both are present. */
    val sessions: List<BatterySession> = emptyList(),
    val sample: SampleWrite? = null
) {
    /** True when the batch carries anything worth opening a transaction for. */
    val hasContent: Boolean
        get() = wifiDeltas.isNotEmpty() || simDeltas.isNotEmpty() ||
            sessions.isNotEmpty() || sample != null || !dailyStats.isZero
}

class SelfTrackDatabaseHelper(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE telemetry_samples (
                ts INTEGER PRIMARY KEY,
                bat_level INTEGER NOT NULL,
                bat_charging INTEGER NOT NULL,
                bat_charge_state TEXT NOT NULL DEFAULT 'UNKNOWN',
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
        db.execSQL("CREATE INDEX idx_sessions_start ON battery_sessions(start_ts)")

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

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS network_lab_tests (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                kind TEXT NOT NULL,
                server TEXT NOT NULL,
                started_at_ms INTEGER NOT NULL,
                duration_ms INTEGER NOT NULL,
                tx_mbps REAL NOT NULL,
                rx_mbps REAL NOT NULL,
                ping_ms REAL NOT NULL,
                jitter_ms REAL NOT NULL,
                packet_loss_pct REAL NOT NULL,
                signal_strength_dbm INTEGER NOT NULL,
                network_type TEXT NOT NULL,
                estimated_data_bytes INTEGER NOT NULL,
                measured INTEGER NOT NULL DEFAULT 1
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Explicit, step-wise migrations. Never run destructively: a user's
        // stored telemetry is the whole point of the app, so every step is
        // additive and idempotent.
        var version = oldVersion
        while (version < newVersion) {
            when (version) {
                // v1 -> v2: record the battery charge *state* (charging/full/
                // discharging/not-charging) alongside the legacy boolean, and
                // index sessions by start time for the history queries.
                1 -> {
                    if (!columnExists(db, "telemetry_samples", "bat_charge_state")) {
                        db.execSQL(
                            "ALTER TABLE telemetry_samples " +
                                "ADD COLUMN bat_charge_state TEXT NOT NULL DEFAULT 'UNKNOWN'"
                        )
                        // Backfill legacy rows from the boolean they do have, so
                        // history reads don't have to guess later.
                        db.execSQL(
                            "UPDATE telemetry_samples SET bat_charge_state = " +
                                "CASE WHEN bat_charging = 1 THEN 'CHARGING' ELSE 'DISCHARGING' END " +
                                "WHERE bat_charge_state = 'UNKNOWN'"
                        )
                    }
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS idx_sessions_start " +
                            "ON battery_sessions(start_ts)"
                    )
                }
                // v2 -> v3: network laboratory test history.
                2 -> {
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS network_lab_tests (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            kind TEXT NOT NULL,
                            server TEXT NOT NULL,
                            started_at_ms INTEGER NOT NULL,
                            duration_ms INTEGER NOT NULL,
                            tx_mbps REAL NOT NULL,
                            rx_mbps REAL NOT NULL,
                            ping_ms REAL NOT NULL,
                            jitter_ms REAL NOT NULL,
                            packet_loss_pct REAL NOT NULL,
                            signal_strength_dbm INTEGER NOT NULL,
                            network_type TEXT NOT NULL,
                            estimated_data_bytes INTEGER NOT NULL,
                            measured INTEGER NOT NULL DEFAULT 1
                        )
                        """.trimIndent()
                    )
                }
                else -> error("No migration path from DB version $version to $newVersion")
            }
            version++
        }
    }

    private fun columnExists(db: SQLiteDatabase, table: String, column: String): Boolean =
        db.rawQuery("PRAGMA table_info($table)", null).use { cursor ->
            val nameIndex = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                if (cursor.getString(nameIndex) == column) return true
            }
            false
        }

    @Synchronized
    fun insertSample(bat: BatteryPoint, net: NetworkPoint, screenOn: Boolean) {
        writableDatabase.insertWithOnConflict(
            "telemetry_samples",
            null,
            sampleValues(bat, net, screenOn),
            SQLiteDatabase.CONFLICT_REPLACE
        )
        pruneOldSamples(writableDatabase)
    }

    /**
     * Persist one sampling tick's worth of state — daily stats, pending
     * per-network deltas, the battery sessions and the raw sample — in a single
     * transaction.
     *
     * The whole [PersistBatch] is an immutable snapshot captured on the monitor
     * thread, so no write here can read half-updated engine state, and every
     * row that must be mutually consistent (a network delta and its carry-over
     * remainder, a session and its sample) lands atomically or not at all.
     *
     * @return the row ids of [PersistBatch.sessions] in the same order, so the
     * caller can adopt the id of the session that is still active.
     */
    @Synchronized
    fun persistBatch(batch: PersistBatch): List<Long> {
        val db = writableDatabase
        db.beginTransaction()
        try {
            upsertDailyStats(db, batch.dailyStats)
            for (wifi in batch.wifiDeltas) upsertWifiStats(db, wifi)
            for (sim in batch.simDeltas) upsertSimStats(db, sim)
            val sessionIds = batch.sessions.map { upsertBatterySession(db, it) }
            batch.sample?.let {
                db.insertWithOnConflict(
                    "telemetry_samples",
                    null,
                    sampleValues(it.bat, it.net, it.screenOn),
                    SQLiteDatabase.CONFLICT_REPLACE
                )
                pruneOldSamples(db)
            }
            db.setTransactionSuccessful()
            return sessionIds
        } finally {
            db.endTransaction()
        }
    }

    private fun sampleValues(bat: BatteryPoint, net: NetworkPoint, screenOn: Boolean): ContentValues =
        ContentValues().apply {
            put("ts", bat.timestampMs)
            put("bat_level", bat.level)
            put("bat_charging", if (bat.isCharging) 1 else 0)
            put("bat_charge_state", bat.chargeState.name)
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

    private fun pruneOldSamples(db: SQLiteDatabase) {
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
            SELECT ts, bat_level, bat_charging, bat_charge_state, bat_current_ma, bat_voltage_mv, bat_power_w, bat_temp_c,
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
                val chargeState = runCatching {
                    ChargeState.valueOf(c.getString(3))
                }.getOrDefault(
                    if (charging) ChargeState.CHARGING else ChargeState.DISCHARGING
                )
                allBat += BatteryPoint(
                    timestampMs = ts,
                    level = c.getInt(1),
                    chargeState = chargeState,
                    currentMa = c.getFloat(4),
                    voltageMv = c.getInt(5),
                    powerWatts = c.getFloat(6),
                    tempC = c.getFloat(7)
                )
                allNet += NetworkPoint(
                    timestampMs = ts,
                    wifiRxBytesPerSec = c.getLong(8),
                    wifiTxBytesPerSec = c.getLong(9),
                    mobileRxBytesPerSec = c.getLong(10),
                    mobileTxBytesPerSec = c.getLong(11)
                )
            }
        }

        if (allBat.size <= maxPoints) return allBat to allNet

        // Downsample evenly while preserving endpoints
        val step = allBat.size.toDouble() / maxPoints
        val sampledBat = ArrayList<BatteryPoint>(maxPoints)
        val sampledNet = ArrayList<NetworkPoint>(maxPoints)
        var idx = 0.0
        while (idx.toInt() < allBat.size && sampledBat.size < maxPoints) {
            val i = idx.toInt()
            sampledBat += allBat[i]
            sampledNet += allNet[i]
            idx += step
        }
        return sampledBat to sampledNet
    }

    @Synchronized
    fun upsertBatterySession(session: BatterySession): Long =
        upsertBatterySession(writableDatabase, session)

    private fun upsertBatterySession(db: SQLiteDatabase, session: BatterySession): Long {
        // Idempotent upsert: a session with no adopted id is resolved by its
        // start timestamp, so a retried or out-of-order write can never insert
        // the same session twice.
        val id = if (session.id > 0L) session.id else {
            db.rawQuery(
                "SELECT id FROM battery_sessions WHERE start_ts = ? LIMIT 1",
                arrayOf(session.startTimeMs.toString())
            ).use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }
        }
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
        return if (id > 0L) {
            db.update("battery_sessions", values, "id = ?", arrayOf(id.toString()))
            id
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
            upsertWifiStats(
                db, WifiDeltaWrite(
                    dayKey = dayKey,
                    ssidKey = ssidKey,
                    displayName = displayName,
                    bssid = bssid,
                    rxDelta = rxDelta,
                    txDelta = txDelta,
                    activeSecDelta = activeSecDelta,
                    rxPeakBps = rxRateBps,
                    txPeakBps = txRateBps,
                    lastSeenMs = nowMs
                )
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun upsertWifiStats(db: SQLiteDatabase, delta: WifiDeltaWrite) {
        var existingFound = false
        var curRx = 0L
        var curTx = 0L
        var curSec = 0L
        var curPeakRx = 0L
        var curPeakTx = 0L
        var curName = delta.displayName
        var curBssid = delta.bssid

        db.rawQuery(
            """
            SELECT rx_bytes, tx_bytes, active_seconds, peak_rx_bps, peak_tx_bps, display_name, bssid
            FROM wifi_daily_usage WHERE day_key = ? AND ssid_key = ?
            """.trimIndent(),
            arrayOf(delta.dayKey, delta.ssidKey)
        ).use { c ->
            if (c.moveToFirst()) {
                existingFound = true
                curRx = c.getLong(0)
                curTx = c.getLong(1)
                curSec = c.getLong(2)
                curPeakRx = c.getLong(3)
                curPeakTx = c.getLong(4)
                if (delta.displayName.isBlank()) curName = c.getString(5)
                if (delta.bssid.isBlank()) curBssid = c.getString(6)
            }
        }

        val values = ContentValues().apply {
            put("day_key", delta.dayKey)
            put("ssid_key", delta.ssidKey)
            put("display_name", curName)
            put("bssid", curBssid)
            put("rx_bytes", curRx + delta.rxDelta)
            put("tx_bytes", curTx + delta.txDelta)
            put("active_seconds", curSec + delta.activeSecDelta)
            put("peak_rx_bps", maxOf(curPeakRx, delta.rxPeakBps))
            put("peak_tx_bps", maxOf(curPeakTx, delta.txPeakBps))
            put("last_seen_ts", delta.lastSeenMs)
        }
        if (existingFound) {
            db.update(
                "wifi_daily_usage", values,
                "day_key = ? AND ssid_key = ?",
                arrayOf(delta.dayKey, delta.ssidKey)
            )
        } else {
            db.insert("wifi_daily_usage", null, values)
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
            upsertSimStats(
                db, SimDeltaWrite(
                    dayKey = dayKey,
                    simKey = simKey,
                    subId = subId,
                    slotIndex = slotIndex,
                    displayName = displayName,
                    carrierName = carrierName,
                    networkType = networkType,
                    rxDelta = rxDelta,
                    txDelta = txDelta,
                    activeSecDelta = activeSecDelta,
                    rxPeakBps = rxRateBps,
                    txPeakBps = txRateBps,
                    lastSeenMs = nowMs
                )
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun upsertSimStats(db: SQLiteDatabase, delta: SimDeltaWrite) {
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
            arrayOf(delta.dayKey, delta.simKey)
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
            put("day_key", delta.dayKey)
            put("sim_key", delta.simKey)
            put("sub_id", delta.subId)
            put("slot_index", delta.slotIndex)
            put("display_name", delta.displayName)
            put("carrier_name", delta.carrierName)
            put("network_type", delta.networkType)
            put("rx_bytes", curRx + delta.rxDelta)
            put("tx_bytes", curTx + delta.txDelta)
            put("active_seconds", curSec + delta.activeSecDelta)
            put("peak_rx_bps", maxOf(curPeakRx, delta.rxPeakBps))
            put("peak_tx_bps", maxOf(curPeakTx, delta.txPeakBps))
            put("last_seen_ts", delta.lastSeenMs)
        }
        if (existingFound) {
            db.update(
                "sim_daily_usage", values,
                "day_key = ? AND sim_key = ?",
                arrayOf(delta.dayKey, delta.simKey)
            )
        } else {
            db.insert("sim_daily_usage", null, values)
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

    @Synchronized
    fun saveNetworkLabResult(result: NetworkLabResult) {
        writableDatabase.insert(
            "network_lab_tests",
            null,
            ContentValues().apply {
                put("kind", result.kind.name)
                put("server", result.server)
                put("started_at_ms", result.startedAtMs)
                put("duration_ms", result.durationMs)
                put("tx_mbps", result.txMbps)
                put("rx_mbps", result.rxMbps)
                put("ping_ms", result.pingMs)
                put("jitter_ms", result.jitterMs)
                put("packet_loss_pct", result.packetLossPct)
                put("signal_strength_dbm", result.signalStrengthDbm)
                put("network_type", result.networkType)
                put("estimated_data_bytes", result.estimatedDataBytes)
                put("measured", if (result.measured) 1 else 0)
            }
        )
    }

    @Synchronized
    fun getNetworkLabResults(limit: Int = 50): List<NetworkLabResult> {
        val rows = mutableListOf<NetworkLabResult>()
        val sql = """
            SELECT id, kind, server, started_at_ms, duration_ms, tx_mbps, rx_mbps, ping_ms, jitter_ms,
                   packet_loss_pct, signal_strength_dbm, network_type, estimated_data_bytes, measured
            FROM network_lab_tests
            ORDER BY started_at_ms DESC
            LIMIT ?
        """.trimIndent()

        writableDatabase.rawQuery(sql, arrayOf(limit.toString())).use { c ->
            while (c.moveToNext()) {
                rows += NetworkLabResult(
                    id = c.getLong(0),
                    kind = NetworkLabTestKind.fromToken(c.getString(1)) ?: NetworkLabTestKind.DOWNLOAD,
                    server = c.getString(2),
                    startedAtMs = c.getLong(3),
                    durationMs = c.getLong(4),
                    txMbps = c.getFloat(5),
                    rxMbps = c.getFloat(6),
                    pingMs = c.getFloat(7),
                    jitterMs = c.getFloat(8),
                    packetLossPct = c.getFloat(9),
                    signalStrengthDbm = c.getInt(10),
                    networkType = c.getString(11),
                    estimatedDataBytes = c.getLong(12),
                    measured = c.getInt(13) != 0
                )
            }
        }
        return rows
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
        upsertDailyStats(writableDatabase, stats)
    }

    private fun upsertDailyStats(db: SQLiteDatabase, stats: DailyDeviceStats) {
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

        /**
         * v1: original schema. v2: adds `bat_charge_state` to
         * `telemetry_samples` and `idx_sessions_start` to `battery_sessions`.
         * v3: adds `network_lab_tests` for user-initiated network laboratory
         * history. Any change here needs a matching `when` branch in [onUpgrade].
         */
        private const val DB_VERSION = 3
    }
}
