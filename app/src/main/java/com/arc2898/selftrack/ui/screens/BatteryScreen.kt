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
import androidx.compose.ui.text.style.TextOverflow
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
import com.arc2898.selftrack.ui.theme.SelfTrackColors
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

    val stateColor = when {
        bat.isCharging -> SelfTrackColors.ChargeGreen
        bat.level <= 20 -> SelfTrackColors.HotCoral
        else -> SelfTrackColors.DrainAmber
    }

    val healthColor = when {
        health.score >= 85 -> SelfTrackColors.ChargeGreen
        health.score >= 70 -> SelfTrackColors.MintTeal
        health.score >= 50 -> SelfTrackColors.DrainAmber
        else -> SelfTrackColors.HotCoral
    }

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
        // Live Battery Hero Card
        item {
            TelemetryCard(
                containerColor = stateColor.copy(alpha = 0.09f),
                borderColor = stateColor.copy(alpha = 0.3f)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (bat.isCharging) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryStd,
                            contentDescription = null,
                            tint = stateColor,
                            modifier = Modifier.size(34.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${bat.level}% • ${bat.statusText}",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = stateColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${bat.plugType.label} • ${bat.technology} • OS Health: ${bat.healthLabel}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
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

                Spacer(modifier = Modifier.height(10.dp))
                val rateLabel = if (bat.isCharging) {
                    "+${String.format(Locale.US, "%.1f", abs(health.ratePercentPerHour))}%/hr charge"
                } else {
                    "-${String.format(Locale.US, "%.1f", abs(health.ratePercentPerHour))}%/hr drain"
                }
                val etaLabel = if (health.estimatedTimeRemainingMs > 0L) {
                    val verb = if (bat.isCharging) "Est. full in" else "Est. remaining"
                    "$verb ${Formatters.formatDurationCompact(health.estimatedTimeRemainingMs)}"
                } else {
                    "Calibrating runtime estimate..."
                }
                Text(
                    text = "$rateLabel • $etaLabel",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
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

        // Battery Level Graph
        item {
            val startTs = series.firstOrNull()?.timestampMs
            val endTs = series.lastOrNull()?.timestampMs
            TelemetryCard {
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

        // Battery Current (mA) & Temperature (°C) Graphs
        item {
            val startTs = series.firstOrNull()?.timestampMs
            val endTs = series.lastOrNull()?.timestampMs
            TelemetryCard {
                Text(
                    text = "Charging / Draining Current & Temperature",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(10.dp))
                MultiSeriesLineChart(
                    seriesList = listOf(
                        ChartSeries(
                            label = "Current",
                            color = SelfTrackColors.WifiCyan,
                            values = series.map { it.currentMa }
                        )
                    ),
                    yFormatter = { "${it.toInt()} mA" },
                    startLabel = startTs?.let { Formatters.formatTimeSec(it) } ?: "--",
                    endLabel = endTs?.let { Formatters.formatTimeSec(it) } ?: "Now",
                    chartHeight = 132.dp
                )
                Spacer(modifier = Modifier.height(16.dp))
                MultiSeriesLineChart(
                    seriesList = listOf(
                        ChartSeries(
                            label = "Temp",
                            color = SelfTrackColors.HotCoral,
                            values = series.map { it.tempC }
                        )
                    ),
                    yFormatter = { String.format(Locale.US, "%.1f°C", it) },
                    startLabel = startTs?.let { Formatters.formatTimeSec(it) } ?: "--",
                    endLabel = endTs?.let { Formatters.formatTimeSec(it) } ?: "Now",
                    chartHeight = 116.dp
                )
            }
        }

        // Battery Health & Optimization Engine
        item {
            TelemetryCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HealthScoreRing(
                        score = health.score,
                        label = health.grade.label,
                        ringColor = healthColor
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Battery Health & Optimizer",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Est. Capacity: ${health.estimatedCapacityMah} / ${health.designCapacityMah} mAh (${health.capacityRetentionPercent}%)",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            text = "Thermal Stress Today: ${health.thermalStressMinutesToday}m • Fast Charge: ${health.fastChargeMinutesToday}m",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = onOptimizeNow,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoFixHigh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Optimize Battery Now")
                        }
                    }
                }

                if (state.optimizerSummaryMessage != null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = state.optimizerSummaryMessage,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onDismissMessage) {
                                Text("OK")
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = "Live Diagnostic Checks",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))
                health.diagnosticChecks.forEach { check ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (check.isOptimal) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = if (check.isOptimal) SelfTrackColors.ChargeGreen else SelfTrackColors.DrainAmber,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = check.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = check.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (health.recommendations.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Optimization Actions",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    health.recommendations.forEach { rec ->
                        val badgeColor = when (rec.severity) {
                            ActionSeverity.WARNING -> SelfTrackColors.HotCoral
                            ActionSeverity.SUGGESTION -> SelfTrackColors.DrainAmber
                            ActionSeverity.INFO -> MaterialTheme.colorScheme.primary
                        }
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            shape = RoundedCornerShape(14.dp),
                            color = badgeColor.copy(alpha = 0.09f)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = rec.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = badgeColor
                                    )
                                    Text(
                                        text = rec.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                TextButton(
                                    onClick = {
                                        if (rec.actionType == SystemActionType.ENABLE_CHARGE_LIMIT) {
                                            onUpdateSettings { it.copy(chargeTargetAlertEnabled = true) }
                                        } else {
                                            SystemActionsHelper.openSystemAction(context, rec.actionType)
                                        }
                                    }
                                ) {
                                    Text("Fix")
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Smart Charge Limit Alert (${cfg.chargeTargetPercent}%)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Notify when charging reaches target % to reduce wear",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = cfg.chargeTargetAlertEnabled,
                        onCheckedChange = { enabled ->
                            onUpdateSettings { it.copy(chargeTargetAlertEnabled = enabled) }
                        }
                    )
                }
                if (cfg.chargeTargetAlertEnabled) {
                    Slider(
                        value = cfg.chargeTargetPercent.toFloat(),
                        onValueChange = { v ->
                            onUpdateSettings { it.copy(chargeTargetPercent = v.toInt()) }
                        },
                        valueRange = 70f..100f,
                        steps = 5
                    )
                }
            }
        }

        // Charge & Drain Sessions History
        item {
            Text(
                text = "Recent Charging & Draining Sessions",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        if (state.batterySessions.isEmpty()) {
            item {
                TelemetryCard {
                    Text(
                        text = "Sessions will appear here automatically as your device charges and drains.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(state.batterySessions.take(15), key = { it.id }) { session ->
                BatterySessionRow(session)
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

@Composable
private fun BatterySessionRow(session: BatterySession) {
    val accent = if (session.isCharging) SelfTrackColors.ChargeGreen else SelfTrackColors.DrainAmber
    val deltaStr = if (session.deltaPercent >= 0) "+${session.deltaPercent}%" else "${session.deltaPercent}%"
    TelemetryCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (session.isCharging) "Charged (${session.plugType.label})" else "Discharged",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = accent
                )
                Text(
                    text = "${Formatters.formatDateTime(session.startTimeMs)} • Duration ${Formatters.formatDurationCompact(session.durationMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Avg ${Formatters.formatPowerWatts(session.avgPowerWatts)} • Peak ${Formatters.formatTempC(session.peakTempC)} • SOT ${Formatters.formatDurationCompact(session.screenOnDuringSessionMs)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "${session.startLevel}% → ${session.endLevel}%",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = deltaStr,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = accent
                )
            }
        }
    }
}
