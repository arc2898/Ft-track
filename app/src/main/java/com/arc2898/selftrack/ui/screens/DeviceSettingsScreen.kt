package com.arc2898.selftrack.ui.screens

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.arc2898.selftrack.model.TelemetryUiState
import com.arc2898.selftrack.ui.components.StorageDonutChart
import com.arc2898.selftrack.ui.components.TelemetryCard
import com.arc2898.selftrack.ui.components.UsageShareBar
import com.arc2898.selftrack.ui.theme.LocalSignalColors
import com.arc2898.selftrack.util.Formatters

@Composable
fun DeviceScreen(
    state: TelemetryUiState,
    contentPadding: PaddingValues,
    onExportReport: () -> Unit
) {
    val dev = state.deviceUsage
    val storage = state.storage

    val goodSignal = LocalSignalColors.current.goodSignal
    val silverBorder = LocalSignalColors.current.silverBorder

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 12.dp,
            bottom = contentPadding.calculateBottomPadding() + 20.dp
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = "Device Telemetry",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "${Build.MANUFACTURER} ${Build.MODEL} • Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Full Storage Breakdown Card
        item {
            TelemetryCard(borderColor = silverBorder) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Storage,
                        contentDescription = null,
                        tint = goodSignal
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Storage Telemetry Breakdown",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    StorageDonutChart(
                        usedBytes = storage.usedBytes,
                        freeBytes = storage.freeBytes,
                        systemBytes = storage.systemBytes,
                        size = 110.dp
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        DetailStatRow("Used Space", Formatters.formatBytes(storage.usedBytes))
                        DetailStatRow("Free Space", Formatters.formatBytes(storage.freeBytes))
                        DetailStatRow("App Private Data", Formatters.formatBytes(storage.appDataBytes))
                        DetailStatRow("Total Storage", Formatters.formatBytes(storage.totalBytes))
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                val storFrac = (storage.usedBytes.toFloat() / storage.totalBytes.coerceAtLeast(1L)).coerceIn(0f, 1f)
                UsageShareBar(fraction = storFrac, color = goodSignal)
            }
        }

        // Screen & System Usage Card
        item {
            TelemetryCard(borderColor = silverBorder) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Smartphone,
                        contentDescription = null,
                        tint = goodSignal
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Screen & Activity (while monitoring)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    InfoStat("Screen On", Formatters.formatDurationCompact(dev.screenOnTodayMs))
                    InfoStat("Screen Off", Formatters.formatDurationCompact(dev.screenOffTodayMs))
                    InfoStat("Unlocks", "${dev.unlocksToday}")
                    InfoStat("Session", Formatters.formatDurationCompact(dev.currentScreenSessionMs.coerceAtLeast(0L)))
                }
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    InfoStat("System Uptime", Formatters.formatDurationCompact(dev.uptimeMs))
                    InfoStat("Since Boot", Formatters.formatDurationCompact(dev.elapsedRealtimeMs))
                    InfoStat("Suspend", "${dev.deepSleepPercent}%")
                }
                Spacer(modifier = Modifier.height(14.dp))

                // RAM bar
                val ramRatio = (dev.ramUsedMb.toFloat() / dev.ramTotalMb.coerceAtLeast(1L)).coerceIn(0f, 1f)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Memory, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("RAM Memory", style = MaterialTheme.typography.labelMedium)
                    }
                    Text(
                        text = "${dev.ramUsedMb} / ${dev.ramTotalMb} MB (${(ramRatio * 100).toInt()}%)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(5.dp))
                UsageShareBar(fraction = ramRatio, color = goodSignal)
            }
        }

        // Export Report
        item {
            FilledTonalButton(
                onClick = onExportReport,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Rounded.IosShare, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Export Full Device Telemetry Report")
            }
        }
    }
}

@Composable
private fun DetailStatRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun InfoStat(label: String, value: String) {
    Column {
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
