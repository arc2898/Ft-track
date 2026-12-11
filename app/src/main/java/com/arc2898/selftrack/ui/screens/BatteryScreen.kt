package com.arc2898.selftrack.ui.screens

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.arc2898.selftrack.model.ActionSeverity
import com.arc2898.selftrack.model.BatterySession
import com.arc2898.selftrack.model.SelfTrackSettings
import com.arc2898.selftrack.model.SystemActionType
import com.arc2898.selftrack.model.TelemetryUiState
import com.arc2898.selftrack.model.TimeRange
import com.arc2898.selftrack.ui.components.ChartSeries
import com.arc2898.selftrack.ui.components.HealthScoreRing
import com.arc2898.selftrack.ui.components.LivePulseBadge
import com.arc2898.selftrack.ui.components.MultiSeriesLineChart
import com.arc2898.selftrack.ui.components.SegmentedPillRow
import com.arc2898.selftrack.ui.components.TelemetryCard
import com.arc2898.selftrack.ui.theme.LocalSignalColors
import com.arc2898.selftrack.util.Formatters
import com.arc2898.selftrack.util.SystemActionsHelper
import java.util.Locale
import kotlin.math.abs

@Composable
fun BatteryScreen(
    state: TelemetryUiState,
    contentPadding: PaddingValues,
    onSelectRange: (TimeRange) -> Unit,
    onOptimizeNow: () -> Unit,
    onDismissMessage: () -> Unit,
    onUpdateSettings: ((SelfTrackSettings) -> SelfTrackSettings) -> Unit
) {
    val context = LocalContext.current
    val bat = state.battery
    val health = state.batteryHealth
    val cfg = state.settings
    val series = if (state.selectedBatteryRange == TimeRange.LIVE_1S) {
        state.liveBatterySeries
    } else {
        state.historyBatterySeries
    }

    val goodSignal = LocalSignalColors.current.goodSignal
    val badSignal = LocalSignalColors.current.badSignal
    val silverBorder = LocalSignalColors.current.silverBorder

    val stateColor = if (bat.isCharging) goodSignal else if (bat.level <= 20) badSignal else goodSignal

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
        // Live Battery Card
        item {
            TelemetryCard(
                containerColor = MaterialTheme.colorScheme.surface,
                borderColor = silverBorder
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (bat.isCharging) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryStd,
                            contentDescription = null,
                            tint = stateColor,
                            modifier = Modifier.size(34.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "${bat.level}% • ${bat.statusText}",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = stateColor
                            )
                            Text(
                                text = "${bat.plugType.label} • ${bat.technology} • OS Health: ${bat.healthLabel}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    LivePulseBadge(isMonitoring = state.isMonitoring)
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    MetricBlock("Current", Formatters.formatCurrentMa(bat.currentMa))
                    MetricBlock("Power", Formatters.formatPowerWatts(bat.powerWatts))
                    MetricBlock("Voltage", "${String.format(Locale.US, "%.2f", bat.voltageMv / 1000f)} V")
                    MetricBlock("Temp", Formatters.formatTempC(bat.tempC))
                }
            }
        }

        // Time Range Selector
        item {
            SegmentedPillRow(
                options = TimeRange.entries,
                selected = state.selectedBatteryRange,
                labelProvider = { it.label },
                onSelect = onSelectRange,
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Fixed Battery Level Graph
        item {
            val startTs = series.firstOrNull()?.timestampMs
            val endTs = series.lastOrNull()?.timestampMs
            TelemetryCard(borderColor = silverBorder) {
                Text(
                    text = "Battery Level (${state.selectedBatteryRange.label})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(10.dp))
                MultiSeriesLineChart(
                    seriesList = listOf(
                        ChartSeries(
                            label = "Level",
                            color = stateColor,
                            values = series.map { it.level.toFloat() }
                        )
                    ),
                    yFormatter = { "${it.toInt()}%" },
                    startLabel = startTs?.let {
                        if (state.selectedBatteryRange == TimeRange.LIVE_1S) Formatters.formatTimeSec(it)
                        else Formatters.formatShortTime(it)
                    } ?: "--",
                    endLabel = endTs?.let { Formatters.formatTimeSec(it) } ?: "Now",
                    forcedMinY = 0f,
                    forcedMaxY = 100f
                )
            }
        }

        // Fixed Battery Current & Temperature Graphs
        item {
            val startTs = series.firstOrNull()?.timestampMs
            val endTs = series.lastOrNull()?.timestampMs
            TelemetryCard(borderColor = silverBorder) {
                Text(
                    text = "Current & Temperature",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(10.dp))
                MultiSeriesLineChart(
                    seriesList = listOf(
                        ChartSeries(
                            label = "Current",
                            color = goodSignal,
                            values = series.map { it.currentMa }
                        )
                    ),
                    yFormatter = { "${it.toInt()} mA" },
                    startLabel = startTs?.let { Formatters.formatTimeSec(it) } ?: "--",
                    endLabel = endTs?.let { Formatters.formatTimeSec(it) } ?: "Now",
                    chartHeight = 120.dp
                )
            }
        }

        // Battery Health Card
        item {
            TelemetryCard(borderColor = silverBorder) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HealthScoreRing(
                        score = health.score,
                        label = health.grade.label,
                        ringColor = goodSignal
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Battery Health",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Est. Capacity: ${health.estimatedCapacityMah} / ${health.designCapacityMah} mAh (${health.capacityRetentionPercent}%)",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricBlock(label: String, value: String) {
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
