package com.arc2898.selftrack.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.arc2898.selftrack.SelfTrackApplication
import com.arc2898.selftrack.awaitTrue
import com.arc2898.selftrack.model.ChargeState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Verifies the explicit v1 -> v2 migration: additive, idempotent, and
 * data-preserving. A user's stored telemetry is the point of the app, so the
 * migration must never drop a row.
 */
@RunWith(RobolectricTestRunner::class)
class DatabaseMigrationTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        // Stop any engine another test class may have left sampling: its loop
        // writes to this same database file and would break the v1 fixture.
        // Then drain its dispatchers — the engine's constructor queues an
        // async DB load that would otherwise recreate the file we are about
        // to delete, right after we delete it.
        val app = ApplicationProvider.getApplicationContext<SelfTrackApplication>()
        app.engine.stopMonitoring()
        awaitTrue(3_000L) { !app.engine.isRunning }
        app.engine.awaitEngineIdle()

        context = app
        context.deleteDatabase(DB_NAME)
    }

    @Test
    fun upgradeFromV1_addsChargeStateColumn_andBackfillsLegacyRows() {
        createV1Database()

        val helper = SelfTrackDatabaseHelper(context)
        val db = helper.readableDatabase // triggers onUpgrade(1, 5)

        // The new column exists and legacy rows were backfilled from bat_charging.
        val states = readChargeStates(db)
        assertEquals(listOf("CHARGING", "DISCHARGING"), states)

        // The history query reads the migrated rows with the right charge state.
        val (bat, net) = helper.queryTelemetryHistory(sinceMs = 0L)
        assertEquals(2, bat.size)
        assertEquals(2, net.size)
        assertEquals(ChargeState.CHARGING, bat[0].chargeState)
        assertEquals(ChargeState.DISCHARGING, bat[1].chargeState)
        assertEquals(55, bat[0].level)

        // The new index exists.
        assertTrue(indexExists(db, "idx_sessions_start"))

        // Version was bumped to the current schema (v4).
        assertEquals(5, db.version)

        helper.close()
    }

    @Test
    fun upgradeFromV1_preservesBatterySessions() {
        createV1Database()

        val helper = SelfTrackDatabaseHelper(context)
        helper.readableDatabase

        val sessions = helper.getRecentBatterySessions()
        assertEquals(1, sessions.size)
        val s = sessions[0]
        assertTrue(s.isCharging)
        assertEquals(1000L, s.startTimeMs)
        assertEquals(6000L, s.endTimeMs)
        assertEquals(50, s.startLevel)
        assertEquals(55, s.endLevel)
        assertEquals(5, s.sampleCount)

        helper.close()
    }

    @Test
    fun upgrade_isIdempotent_secondOpenDoesNotMigrateAgain() {
        createV1Database()

        val helper = SelfTrackDatabaseHelper(context)
        helper.readableDatabase
        helper.close()

        // Re-open: user_version is already 4, so onUpgrade must not run (and
        // certainly must not fail on an unknown from-version).
        val helper2 = SelfTrackDatabaseHelper(context)
        val db = helper2.readableDatabase
        assertEquals(5, db.version)
        assertEquals(2, helper2.queryTelemetryHistory(sinceMs = 0L).first.size)
        helper2.close()
    }

    @Test
    fun freshInstall_createsV5SchemaDirectly() {
        val helper = SelfTrackDatabaseHelper(context)
        val db = helper.readableDatabase // onCreate path

        assertEquals(5, db.version)
        val columns = columnNames(db, "telemetry_samples")
        assertTrue(
            "expected bat_charge_state in $columns",
            columns.contains("bat_charge_state")
        )
        assertTrue(indexExists(db, "idx_sessions_start"))
        assertTrue(tableExists(db, "network_lab_tests"))
        // Data Explorer v4 tables
        listOf(
            "network_samples", "network_sessions", "app_usage", "app_network_usage",
            "device_metrics", "storage_snapshots", "speed_tests", "thermal_events",
            "alerts", "paired_devices"
        ).forEach { t -> assertTrue("expected table $t", tableExists(db, t)) }
        assertTrue(indexExists(db, "idx_network_samples_ts"))
        assertTrue(indexExists(db, "idx_speed_tests_started"))
        helper.close()
    }

    // --- helpers ------------------------------------------------------------

    private fun readChargeStates(db: SQLiteDatabase): List<String> =
        db.rawQuery(
            "SELECT bat_charge_state FROM telemetry_samples ORDER BY ts ASC",
            null
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(c.getString(0))
            }
        }

    private fun columnNames(db: SQLiteDatabase, table: String): List<String> =
        db.rawQuery("PRAGMA table_info($table)", null).use { c ->
            val nameIdx = c.getColumnIndex("name")
            buildList {
                while (c.moveToNext()) add(c.getString(nameIdx))
            }
        }

    private fun columnExists(db: SQLiteDatabase, table: String, column: String): Boolean =
        columnNames(db, table).contains(column)

    private fun tableExists(db: SQLiteDatabase, table: String): Boolean =
        db.rawQuery(
            "SELECT name FROM sqlite_master WHERE type = 'table' AND name = ?",
            arrayOf(table)
        ).use { c ->
            if (!c.moveToFirst()) return false
            c.getString(0) == table
        }

    private fun indexExists(db: SQLiteDatabase, name: String): Boolean =
        db.rawQuery(
            "SELECT name FROM sqlite_master WHERE type = 'index' AND name = ?",
            arrayOf(name)
        ).use { it.moveToFirst() }

    /** Creates the database exactly as DB_VERSION = 1 shipped it. */
    private fun createV1Database() {
        val dbFile = context.getDatabasePath(DB_NAME)
        dbFile.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
            db.version = 1

            // v1 telemetry_samples: no bat_charge_state column yet.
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

            // v1 battery_sessions: no start_ts index yet.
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

            // Two legacy samples: one charging, one discharging.
            db.execSQL(
                "INSERT INTO telemetry_samples (ts, bat_level, bat_charging, bat_current_ma, " +
                    "bat_voltage_mv, bat_power_w, bat_temp_c, wifi_rx_bps, wifi_tx_bps, " +
                    "mob_rx_bps, mob_tx_bps, screen_on) " +
                    "VALUES (1000, 55, 1, -500.0, 4100, 3.7, 30.5, 100, 200, 0, 0, 1)"
            )
            db.execSQL(
                "INSERT INTO telemetry_samples (ts, bat_level, bat_charging, bat_current_ma, " +
                    "bat_voltage_mv, bat_power_w, bat_temp_c, wifi_rx_bps, wifi_tx_bps, " +
                    "mob_rx_bps, mob_tx_bps, screen_on) " +
                    "VALUES (2000, 54, 0, -300.0, 4050, 3.6, 29.5, 110, 210, 0, 0, 0)"
            )

            db.execSQL(
                "INSERT INTO battery_sessions (is_charging, start_ts, end_ts, start_level, " +
                    "end_level, avg_power_w, peak_temp_c, min_temp_c, plug_type, sot_ms, sample_count) " +
                    "VALUES (1, 1000, 6000, 50, 55, 4.5, 31.0, 29.0, 'AC', 5000, 5)"
            )
        }
    }

    companion object {
        private const val DB_NAME = "self_track.db"
    }
}
