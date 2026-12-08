package com.arc2898.selftrack.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arc2898.selftrack.model.TelemetryUiState
import com.arc2898.selftrack.ui.components.ChartSeries
import com.arc2898.selftrack.ui.components.LivePulseBadge
import com.arc2898.selftrack.ui.components.MultiSeriesLineChart
import com.arc2898.selftrack.ui.components.StorageDonutChart
import com.arc2898.selftrack.ui.components.TelemetryCard
import com.arc2898.selftrack.ui.components.UsageShareBar
import com.arc2898.selftrack.ui.theme.LocalSignalColors
import com.arc2898.selftrack.util.Formatters

@Composable
fun OverviewScreen(
    state: TelemetryUiState,
    contentPadding: PaddingValues,
    onToggleMonitoring: (Boolean) -> Unit,
    onNavigateTab: (Int) -> Unit,
    onRequestLocationAndPhone: () -> Unit,
    onRequestNotifications: () -> Unit,
    onRequestBatteryOptIgnore: () -> Unit,
    onOpenUsageAccess: () -> Unit,
    onOptimizeNow: () -> Unit
) {
    val bat = state.battery
    val net = state.network
    val dev = state.deviceUsage
    val storage = state.storage
    val perms = state.permissions

    val goodSignal = LocalSignalColors.current.goodSignal
    val badSignal = LocalSignalColors.current.badSignal
    val silverBorder = LocalSignalColors.current.silverBorder

    val needsSetup = !perms.notificationsGranted ||
        !perms.fineLocationGranted ||
        !perms.phoneStateGranted ||
        !perms.ignoringBatteryOptimizations ||
        !perms.usageAccessGranted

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
        // Minimalist Header Card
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
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Self Track",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        LivePulseBadge(isMonitoring = state.isMonitoring)
                    }
                    FilledTonalButton(
                        onClick = { onToggleMonitoring(!state.isMonitoring) },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = if (state.isMonitoring) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (state.isMonitoring) "Pause" else "Start")
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Updated ${Formatters.formatTimeSec(state.lastUpdateMs)} • Samples: ${state.tickCount}s • Screen On Today: ${Formatters.formatDurationCompact(dev.screenOnTodayMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Setup Card (if needed)
        if (needsSetup) {
            item {
                TelemetryCard(
                    containerColor = MaterialTheme.colorScheme.surface,
                    borderColor = silverBorder
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Security,
                            contentDescription = null,
                            tint = goodSignal
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Enable Full Device Telemetry",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Grant permissions so Self Track can separate Wi-Fi, SIM, and storage telemetry continuously.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!perms.fineLocationGranted || !perms.phoneStateGranted) {
                            Button(
                                onClick = onRequestLocationAndPhone,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Wi-Fi & SIM", maxLines = 1)
                            }
                        }
                        if (!perms.notificationsGranted) {
                            FilledTonalButton(
                                onClick = onRequestNotifications,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Alerts", maxLines = 1)
                            }
                        }
                        if (!perms.ignoringBatteryOptimizations) {
                            FilledTonalButton(
                                onClick = onRequestBatteryOptIgnore,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Keep Alive", maxLines = 1)
                            }
                        }
                    }
                    if (!perms.usageAccessGranted) {
                        Spacer(modifier = Modifier.height(8.dp))
                        FilledTonalButton(
                            onClick = onOpenUsageAccess,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Grant Usage Access (Per-App Data)")
                        }
                    }
                }
            }
        }

        // Fixed Card Row 1: Battery & Health
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val batColor = if (bat.isCharging) goodSignal else if (bat.level <= 20) badSignal else goodSignal

                TelemetryCard(
                    modifier = Modifier
                        .weight(1f)
                        .height(140.dp),
                    borderColor = silverBorder,
                    onClick = { onNavigateTab(1) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "BATTERY",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.Bold
                        )
                        Icon(
                            imageVector = if (bat.isCharging) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryStd,
                            contentDescription = null,
                            tint = batColor,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "${bat.level}%",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = batColor
                    )
                    Text(
                        text = "${bat.statusText} • ${bat.plugType.label}",
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                TelemetryCard(
                    modifier = Modifier
                        .weight(1f)
                        .height(140.dp),
                    borderColor = silverBorder,
                    onClick = { onNavigateTab(1) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "HEALTH",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.Bold
                        )
                        Icon(
                            imageVector = Icons.Rounded.Bolt,
                            contentDescription = null,
                            tint = goodSignal,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "${state.batteryHealth.score}/100",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = goodSignal
                    )
                    Text(
                        text = state.batteryHealth.grade.label,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1
                    )
                }
            }
        }

        // Storage Telemetry Card
        item {
            TelemetryCard(
                borderColor = silverBorder,
                onClick = { onNavigateTab(3) }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Storage,
                            contentDescription = null,
                            tint = goodSignal,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Storage Telemetry",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = "${storage.usedPercent}% Used",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (storage.usedPercent > 90) badSignal else goodSignal,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    StorageDonutChart(
                        usedBytes = storage.usedBytes,
                        freeBytes = storage.freeBytes,
                        size = 80.dp
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        StatRow("Used Space", Formatters.formatBytes(storage.usedBytes))
                        StatRow("Free Space", Formatters.formatBytes(storage.freeBytes))
                        StatRow("Total Space", Formatters.formatBytes(storage.totalBytes))
                    }
                }
            }
        }

        // Fixed Network Card Row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TelemetryCard(
                    modifier = Modifier
                        .weight(1f)
                        .height(130.dp),
                    borderColor = silverBorder,
                    onClick = { onNavigateTab(2) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "WI-FI",
                            style = MaterialTheme.typography.labelSmall,
                            color = goodSignal,
                            fontWeight = FontWeight.Bold
                        )
                        Icon(
                            imageVector = Icons.Rounded.Wifi,
                            contentDescription = null,
                            tint = if (net.wifiActive) goodSignal else MaterialTheme.colorScheme.outline,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (net.wifiActive) Formatters.formatSpeed(net.wifiTotalBytesPerSec) else "Off",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (net.wifiActive) goodSignal else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = net.wifiSsid,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                TelemetryCard(
                    modifier = Modifier
                        .weight(1f)
                        .height(130.dp),
                    borderColor = silverBorder,
                    onClick = { onNavigateTab(2) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "MOBILE",
                            style = MaterialTheme.typography.labelSmall,
                            color = goodSignal,
                            fontWeight = FontWeight.Bold
                        )
                        Icon(
                            imageVector = Icons.Rounded.SimCard,
                            contentDescription = null,
                            tint = if (net.mobileActive) goodSignal else MaterialTheme.colorScheme.outline,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (net.mobileActive) Formatters.formatSpeed(net.mobileTotalBytesPerSec) else "Standby",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (net.mobileActive) goodSignal else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = net.mobileSimLabel,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Live Network Chart
        item {
            val points = state.liveNetworkSeries.takeLast(60)
            TelemetryCard(
                borderColor = silverBorder,
                onClick = { onNavigateTab(2) }
            ) {
                Text(
                    text = "Network Usage (Live 1s)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(10.dp))
                MultiSeriesLineChart(
                    seriesList = listOf(
                        ChartSeries(
                            label = "Wi-Fi",
                            color = goodSignal,
                            values = points.map { it.wifiTotalBytesPerSec / 1024f }
                        ),
                        ChartSeries(
                            label = "Mobile",
                            color = MaterialTheme.colorScheme.secondary,
                            values = points.map { it.mobileTotalBytesPerSec / 1024f }
                        )
                    ),
                    yFormatter = { kbps ->
                        if (kbps >= 1024f) String.format("%.1f MB/s", kbps / 1024f)
                        else "${kbps.toInt()} KB/s"
                    },
                    startLabel = points.firstOrNull()?.let { Formatters.formatTimeSec(it.timestampMs) } ?: "-60s",
                    endLabel = "Now",
                    chartHeight = 120.dp,
                    forcedMinY = 0f
                )
            }
        }

        // System Load Card
        item {
            TelemetryCard(
                borderColor = silverBorder,
                onClick = { onNavigateTab(3) }
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Smartphone,
                        contentDescription = null,
                        tint = goodSignal
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "System Load & Uptime",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    StatColumn("Screen On", Formatters.formatDurationCompact(dev.screenOnTodayMs))
                    StatColumn("Screen Off", Formatters.formatDurationCompact(dev.screenOffTodayMs))
                    StatColumn("Unlocks", "${dev.unlocksToday}")
                    StatColumn("Deep Sleep", "${dev.deepSleepPercent}%")
                }
            }
        }
    }
}

@Composable
private fun StatRow(label: String, value: String) {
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
private fun StatColumn(label: String, value: String) {
    Column(horizontalAlignment = Alignment.Start) {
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
