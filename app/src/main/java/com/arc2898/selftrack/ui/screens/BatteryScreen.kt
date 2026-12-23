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
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
    val battery = state.battery
    val health = state.batteryHealth
    val series = if (state.selectedBatteryRange == TimeRange.LIVE_1S) {
        state.liveBatterySeries
    } else {
        state.historyBatterySeries
    }
    val goodSignal = LocalSignalColors.current.goodSignal
    val warningSignal = LocalSignalColors.current.badSignal
    val batteryColor = if (battery.isCharging) goodSignal
    else if (battery.level <= 20) warningSignal
    else goodSignal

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Battery",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Live electrical and thermal readings",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                LivePulseBadge(isMonitoring = state.isMonitoring)
            }
        }

        item {
            TelemetryCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (battery.isCharging) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryStd,
                        contentDescription = null,
                        tint = batteryColor,
                        modifier = Modifier.size(36.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${battery.level}% · ${battery.statusText}",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = batteryColor
                        )
                        Text(
                            text = "${battery.plugType.label} · ${battery.technology} · ${battery.healthLabel}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    MetricBlock("Current", Formatters.formatCurrentMa(battery.currentMa))
                    MetricBlock("Power", Formatters.formatPowerWatts(battery.powerWatts))
                    MetricBlock("Voltage", String.format(Locale.US, "%.2f V", battery.voltageMv / 1000f))
                    MetricBlock("Temperature", Formatters.formatTempC(battery.tempC))
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = if (health.estimatedTimeRemainingMs > 0L) {
                        "Estimated time remaining · ${Formatters.formatDuration(health.estimatedTimeRemainingMs)}"
                    } else {
                        "Estimated time remaining · Not available"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            SegmentedPillRow(
                options = TimeRange.entries,
                selected = state.selectedBatteryRange,
                labelProvider = { it.label },
                onSelect = onSelectRange,
                modifier = Modifier.fillMaxWidth()
            )
        }

        item {
            val startTs = series.firstOrNull()?.timestampMs
            val endTs = series.lastOrNull()?.timestampMs
            TelemetryCard {
                Text(
                    text = "Charge level",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))
                MultiSeriesLineChart(
                    seriesList = listOf(
                        ChartSeries("Level", batteryColor, series.map { it.level.toFloat() })
                    ),
                    yFormatter = { "${it.toInt()}%" },
                    startLabel = startTs?.let { Formatters.formatTimeSec(it) } ?: "--",
                    endLabel = endTs?.let { Formatters.formatTimeSec(it) } ?: "Now",
                    forcedMinY = 0f,
                    forcedMaxY = 100f
                )
            }
        }

        item {
            val startTs = series.firstOrNull()?.timestampMs
            val endTs = series.lastOrNull()?.timestampMs
            TelemetryCard {
                Text(
                    text = "Battery current",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))
                MultiSeriesLineChart(
                    seriesList = listOf(
                        ChartSeries("Current", goodSignal, series.map { it.currentMa })
                    ),
                    yFormatter = { "${it.toInt()} mA" },
                    startLabel = startTs?.let { Formatters.formatTimeSec(it) } ?: "--",
                    endLabel = endTs?.let { Formatters.formatTimeSec(it) } ?: "Now",
                    chartHeight = 120.dp
                )
            }
        }

        item {
            val startTs = series.firstOrNull()?.timestampMs
            val endTs = series.lastOrNull()?.timestampMs
            TelemetryCard {
                Text(
                    text = "Battery temperature",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))
                MultiSeriesLineChart(
                    seriesList = listOf(
                        ChartSeries("Temperature", warningSignal, series.map { it.tempC })
                    ),
                    yFormatter = { String.format(Locale.US, "%.1f°C", it) },
                    startLabel = startTs?.let { Formatters.formatTimeSec(it) } ?: "--",
                    endLabel = endTs?.let { Formatters.formatTimeSec(it) } ?: "Now",
                    chartHeight = 120.dp
                )
            }
        }

        item {
            TelemetryCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HealthScoreRing(
                        score = health.score,
                        label = health.grade.label,
                        ringColor = when {
                            health.score >= 80 -> goodSignal
                            health.score >= 60 -> MaterialTheme.colorScheme.tertiary
                            else -> warningSignal
                        }
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Battery condition estimate",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (health.estimatedCapacityMah > 0 && health.capacityRetentionPercent >= 0) {
                                "Measured capacity estimate · ${health.estimatedCapacityMah} mAh · ${health.capacityRetentionPercent}% of design capacity"
                            } else {
                                "Capacity estimate is unavailable from this device"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "This score is a heuristic from current telemetry and OS status. It is not a laboratory battery test or an OEM health reading.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    MetricBlock("Thermal stress", "${health.thermalStressMinutesToday} min")
                    MetricBlock("Fast charge", "${health.fastChargeMinutesToday} min")
                    MetricBlock("Deep discharge", "${health.deepDischargeEventsToday}")
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Diagnostics",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Button(onClick = onOptimizeNow) {
                    Text("Run audit")
                }
            }
        }

        if (state.optimizerSummaryMessage != null) {
            item {
                TelemetryCard {
                    Text(
                        text = state.optimizerSummaryMessage,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    TextButton(
                        onClick = onDismissMessage,
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Text("Dismiss")
                    }
                }
            }
        }

        if (health.diagnosticChecks.isEmpty()) {
            item {
                TelemetryCard {
                    Text(
                        text = "Diagnostics will appear after the first battery sample.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(health.diagnosticChecks, key = { it.title }) { check ->
                TelemetryCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (check.isOptimal) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = if (check.isOptimal) goodSignal else warningSignal
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(check.title, fontWeight = FontWeight.SemiBold)
                            Text(
                                check.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        if (health.recommendations.isNotEmpty()) {
            item {
                Text(
                    text = "Recommended actions",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            items(health.recommendations, key = { it.id }) { recommendation ->
                TelemetryCard(
                    onClick = {
                        if (recommendation.actionType == SystemActionType.ENABLE_CHARGE_LIMIT) {
                            onUpdateSettings { it.copy(chargeTargetAlertEnabled = true) }
                        } else {
                            SystemActionsHelper.openSystemAction(context, recommendation.actionType)
                        }
                    }
                ) {
                    Text(
                        text = recommendation.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = recommendation.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Open",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun MetricBlock(label: String, value: String) {
    Column(modifier = Modifier.width(76.dp)) {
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
