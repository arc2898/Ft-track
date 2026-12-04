package com.arc2898.selftrack.ui.screens

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arc2898.selftrack.monitor.SelfTrackEngine
import com.arc2898.selftrack.ui.components.SegmentedPillRow
import com.arc2898.selftrack.ui.components.TelemetryCard
import com.arc2898.selftrack.util.Formatters
import java.io.File

/**
 * A dedicated data-viewing experience (separate from the live dashboard).
 * Reads structured history tables, supports time ranges, search/filter,
 * sort, honest empty-states, CSV export, data deletion and retention.
 */
@Composable
fun DataExplorerScreen(
    engine: SelfTrackEngine,
    contentPadding: PaddingValues
) {
    val context = LocalContext.current
    val db = engine.db

    var section by remember { mutableStateOf(DataSection.OVERVIEW) }
    var range by remember { mutableStateOf(DataRange.D7) }
    var customDays by remember { mutableIntStateOf(14) }
    var search by remember { mutableStateOf("") }
    var sortDesc by remember { mutableStateOf(true) }
    var revision by remember { mutableIntStateOf(0) }
    var exportMessage by remember { mutableStateOf<String?>(null) }
    var rows by remember { mutableStateOf<List<Map<String, String>>>(emptyList()) }
    var aggregate by remember { mutableStateOf<Map<String, Double>>(emptyMap()) }
    var summary by remember { mutableStateOf("") }

    val table = section.table
    val tsCol = section.tsColumn

    fun computeRange(): Pair<Long, Long> {
        val now = System.currentTimeMillis()
        val dayMs = 86_400_000L
        return when (range) {
            DataRange.TODAY -> {
                val start = now - (now % dayMs)
                start to now
            }
            DataRange.YESTERDAY -> {
                val start = now - (now % dayMs) - dayMs
                start to (start + dayMs)
            }
            DataRange.D7 -> (now - 7L * dayMs) to now
            DataRange.D30 -> (now - 30L * dayMs) to now
            DataRange.CUSTOM -> (now - customDays.toLong() * dayMs) to now
        }
    }

    LaunchedEffect(section, range, customDays, search, sortDesc, revision) {
        runCatching {
            val (from, to) = computeRange()
            val raw = db.queryRange(table, tsCol, from, to, limit = 1000)
            val filtered = if (search.isBlank()) raw
            else raw.filter { r -> r.values.any { it.contains(search, ignoreCase = true) } }
            val sorted = filtered.sortedBy { it[tsCol]?.toDoubleOrNull() ?: 0.0 }
            rows = if (sortDesc) sorted.reversed() else sorted
            aggregate = if (section.numericColumn != null) {
                db.queryAggregate(table, section.numericColumn!!, tsCol, from, to)
            } else emptyMap()
            summary = buildSummary(section, rows, aggregate)
        }.onFailure {
            rows = emptyList(); aggregate = emptyMap(); summary = "Could not read data."
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp, end = 16.dp,
            top = contentPadding.calculateTopPadding() + 12.dp,
            bottom = contentPadding.calculateBottomPadding() + 20.dp
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column {
                Text(
                    text = "Data Explorer",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Browse your local history. Nothing leaves this device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        item {
            SegmentedPillRow(
                options = DataSection.entries,
                selected = section,
                labelProvider = { it.label },
                onSelect = { section = it },
                modifier = Modifier.fillMaxWidth()
            )
        }

        item {
            SegmentedPillRow(
                options = DataRange.entries,
                selected = range,
                labelProvider = { it.label },
                onSelect = { range = it },
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (range == DataRange.CUSTOM) {
            item {
                Text("Custom days: $customDays", style = MaterialTheme.typography.labelMedium)
                androidx.compose.material3.Slider(
                    value = customDays.toFloat(),
                    onValueChange = { customDays = it.toInt().coerceIn(1, 365) },
                    valueRange = 1f..365f
                )
            }
        }

        item {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                label = { Text("Search / filter") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
        }

        item {
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { sortDesc = !sortDesc }) { Text(if (sortDesc) "Sort: newest" else "Sort: oldest") }
                Text(rows.size.toString() + " row(s)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        item {
            TelemetryCard {
                Text("Summary", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(4.dp))
                Text(summary.ifBlank { section.description }, style = MaterialTheme.typography.bodySmall)
                if (aggregate.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        "count=" + aggregate["count"]?.toInt() + "  sum=" + fmt(aggregate["sum"]) +
                            "  min=" + fmt(aggregate["min"]) + "  max=" + fmt(aggregate["max"]) + "  avg=" + fmt(aggregate["avg"]),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (section.unpopulatedNote != null) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(section.unpopulatedNote!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = {
                        exportMessage = exportCsv(context, db, section, table, tsCol, computeRange(), search)
                    }
                ) {
                    Icon(Icons.Rounded.IosShare, contentDescription = null); Spacer(Modifier.width(6.dp)); Text("CSV")
                }
                FilledTonalButton(onClick = {
                    val (from, to) = computeRange()
                    val report = buildReport(section, summary, rows)
                    val f = File(context.cacheDir, "selftrack-report-" + section.name + ".txt")
                    runCatching { f.writeText(report) }
                    exportMessage = "Report: " + f.absolutePath
                }) { Text("Report") }
                FilledTonalButton(onClick = {
                    runCatching { db.clearTable(table); revision++ }
                    exportMessage = "Cleared " + table
                }) {
                    Icon(Icons.Rounded.DeleteForever, contentDescription = null); Spacer(Modifier.width(6.dp)); Text("Delete")
                }
            }
        }

        item {
            var retainDays by remember { mutableIntStateOf(30) }
            TelemetryCard {
                Text("Retention", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(4.dp))
                Text("Keep $retainDays days", style = MaterialTheme.typography.labelMedium)
                androidx.compose.material3.Slider(value = retainDays.toFloat(), onValueChange = { retainDays = it.toInt().coerceIn(1, 365) }, valueRange = 1f..365f)
                FilledTonalButton(onClick = {
                    val removed = runCatching { db.applyRetention(retainDays) }.getOrDefault(0)
                    revision++; exportMessage = "Retention applied; removed $removed row(s)"
                }) { Text("Apply retention") }
                TextButton(onClick = { runCatching { db.clearAllData(); revision++ }; exportMessage = "All data deleted" }) { Text("Clear ALL data") }
            }
        }

        exportMessage?.let { msg ->
            item { Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis) }
        }

        if (rows.isEmpty()) {
            item { Text(section.emptyMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        } else {
            items(rows.take(200), key = { it.hashCode() }) { row -> DataRow(row) }
        }
    }
}

@Composable
private fun DataRow(row: Map<String, String>) {
    Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)) {
        Column(modifier = Modifier.fillMaxWidth().padding(10.dp)) {
            row.entries.take(8).forEach { (k, v) ->
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(k, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.45f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(v, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(0.55f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (row.size > 8) Text("+" + (row.size - 8) + " more fields", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun fmt(v: Double?): String = if (v == null) "0" else String.format(java.util.Locale.US, "%.2f", v)

private fun buildSummary(section: DataSection, rows: List<Map<String, String>>, aggregate: Map<String, Double>): String =
    section.label + ": " + rows.size + " row(s)"

private fun buildReport(section: DataSection, summary: String, rows: List<Map<String, String>>): String = buildString {
    appendLine("Self Track - Data Explorer Report")
    appendLine("Section: " + section.label + " (" + section.table + ")")
    appendLine("Generated: " + Formatters.formatDateTime(System.currentTimeMillis()))
    appendLine(summary)
    appendLine()
    rows.take(500).forEach { r -> appendLine(r.entries.joinToString("; ") { it.key + "=" + it.value }) }
}

private fun exportCsv(
    context: Context,
    db: com.arc2898.selftrack.data.SelfTrackDatabaseHelper,
    section: DataSection,
    table: String,
    tsCol: String,
    range: Pair<Long, Long>,
    search: String
): String {
    return runCatching {
        val csv = db.exportCsv(table, tsCol, range.first, range.second)
        val f = File(context.cacheDir, "selftrack-" + section.name + "-" + System.currentTimeMillis() + ".csv")
        f.writeText(csv)
        if (csv.isEmpty()) "No rows to export." else "CSV exported: " + f.absolutePath
    }.getOrElse { "CSV export failed: " + it.message }
}

enum class DataRange(val label: String) {
    TODAY("Today"), YESTERDAY("Yesterday"), D7("7 days"), D30("30 days"), CUSTOM("Custom")
}

enum class DataSection(
    val label: String,
    val table: String,
    val tsColumn: String,
    val numericColumn: String?,
    val description: String,
    val emptyMessage: String,
    val unpopulatedNote: String? = null
) {
    OVERVIEW("Overview", "telemetry_samples", "ts", "bat_level", "Total usage and key statistics.", "No samples yet."),
    NETWORK("Network", "network_samples", "ts", "wifi_rx_bps", "Wi-Fi, mobile and hotspot history.", "No network history yet."),
    APPLICATIONS("Apps", "app_network_usage", "day_key", "wifi_bytes", "App usage, data and time.", "No app usage history yet.", "app_usage/app_network_usage are created; live per-app data comes from NetworkStatsManager."),
    DEVICE("Device", "device_metrics", "ts", "battery_level", "CPU, RAM, battery and thermal history.", "No device metrics history yet."),
    STORAGE("Storage", "storage_snapshots", "ts", "used_bytes", "Storage consumption and changes.", "No storage snapshots yet."),
    SPEED_TESTS("Speed Tests", "speed_tests", "started_at_ms", "rx_mbps", "Previous network test results.", "No speed tests yet."),
    EVENTS("Events", "alerts", "ts", "acknowledged", "Warnings and system events.", "No events yet."),
    FAMILY("Family", "paired_devices", "paired_at_ms", null, "Historical reports from paired devices.", "No paired devices.", "Pairing/sync is not available in this build; table reserved.")
}
