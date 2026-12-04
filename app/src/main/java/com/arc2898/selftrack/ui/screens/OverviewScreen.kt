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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arc2898.selftrack.model.TelemetryUiState
import com.arc2898.selftrack.ui.components.ChartSeries
import com.arc2898.selftrack.ui.components.LivePulseBadge
import com.arc2898.selftrack.ui.components.MultiSeriesLineChart
import com.arc2898.selftrack.ui.components.TelemetryCard
import com.arc2898.selftrack.ui.components.UsageShareBar
import com.arc2898.selftrack.ui.theme.SelfTrackColors
import com.arc2898.selftrack.util.Formatters
import java.util.Locale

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
    val perms = state.permissions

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
        // Header Card
        item {
            TelemetryCard(
                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.32f),
                borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Self Track",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        LivePulseBadge(isMonitoring = state.isMonitoring)
                    }
                    FilledTonalButton(
                        onClick = { onToggleMonitoring(!state.isMonitoring) },
                        shape = RoundedCornerShape(14.dp)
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

        // Monitoring failure banner — shown when the foreground service could
        // not start, so the user knows monitoring is genuinely off.
        if (state.monitoringError != null) {
            item {
                TelemetryCard(
                    containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
                    borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.4f)
                ) {
                    Text(
                        text = state.monitoringError,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = { onToggleMonitoring(true) },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Try Again")
                    }
                }
            }
        }

        // Setup / Permission Readiness Card (if anything recommended is missing)
        if (needsSetup) {
            item {
                TelemetryCard(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Security,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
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
                        text = "Grant permissions so Self Track can separate Wi-Fi-to-Wi-Fi SSIDs, SIM-to-SIM usage, and stay alive 24/7.",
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
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Wi-Fi & SIM", maxLines = 1)
                            }
                        }
                        if (!perms.notificationsGranted) {
                            FilledTonalButton(
                                onClick = onRequestNotifications,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Alerts", maxLines = 1)
                            }
                        }
                        if (!perms.ignoringBatteryOptimizations) {
                            FilledTonalButton(
                                onClick = onRequestBatteryOptIgnore,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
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
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Grant Usage Access (Per-App Screen & Data)")
                        }
                    }
                }
            }
        }

        // Bento Grid Row 1: Battery & Health
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val batColor = if (bat.isCharging) SelfTrackColors.ChargeGreen
                else if (bat.level <= 20) SelfTrackColors.HotCoral
                else SelfTrackColors.DrainAmber

                TelemetryCard(
                    modifier = Modifier.weight(1f),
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
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "${bat.level}%",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = batColor
                    )
                    Text(
                        text = "${bat.statusText} • ${bat.plugType.label}",
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "${Formatters.formatCurrentMa(bat.currentMa)} • ${Formatters.formatPowerWatts(bat.powerWatts)} • ${Formatters.formatTempC(bat.tempC)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                val healthColor = when {
                    state.batteryHealth.score >= 85 -> SelfTrackColors.ChargeGreen
                    state.batteryHealth.score >= 70 -> SelfTrackColors.MintTeal
                    else -> SelfTrackColors.DrainAmber
                }

                TelemetryCard(
                    modifier = Modifier.weight(1f),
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
                            tint = healthColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "${state.batteryHealth.score}/100",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = healthColor
                    )
                    Text(
                        text = state.batteryHealth.grade.label,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    FilledTonalButton(
                        onClick = {
                            onOptimizeNow()
                            onNavigateTab(1)
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                        modifier = Modifier.height(28.dp),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("Optimize", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        // Bento Grid Row 2: Simultaneous Wi-Fi & Mobile Data
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TelemetryCard(
                    modifier = Modifier.weight(1f),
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
                            color = SelfTrackColors.WifiCyan,
                            fontWeight = FontWeight.Bold
                        )
                        Icon(
                            imageVector = Icons.Rounded.Wifi,
                            contentDescription = null,
                            tint = if (net.wifiActive) SelfTrackColors.WifiCyan else MaterialTheme.colorScheme.outline,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (net.wifiActive) Formatters.formatSpeed(net.wifiTotalBytesPerSec) else "Off",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (net.wifiActive) SelfTrackColors.WifiCyan else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = net.wifiSsid,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Used: ${Formatters.formatBytes(state.totalWifiRxBytes + state.totalWifiTxBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                TelemetryCard(
                    modifier = Modifier.weight(1f),
                    onClick = { onNavigateTab(2) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "MOBILE SIM",
                            style = MaterialTheme.typography.labelSmall,
                            color = SelfTrackColors.MobileViolet,
                            fontWeight = FontWeight.Bold
                        )
                        Icon(
                            imageVector = Icons.Rounded.SimCard,
                            contentDescription = null,
                            tint = if (net.mobileActive) SelfTrackColors.MobileViolet else MaterialTheme.colorScheme.outline,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (net.mobileActive) Formatters.formatSpeed(net.mobileTotalBytesPerSec) else "Standby",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (net.mobileActive) SelfTrackColors.MobileViolet else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${net.mobileSimLabel} (${net.mobileNetworkType})",
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Used: ${Formatters.formatBytes(state.totalMobileRxBytes + state.totalMobileTxBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Live 1s Network Graph (Wi-Fi & Mobile Simultaneous)
        item {
            val points = state.liveNetworkSeries.takeLast(60)
            TelemetryCard(onClick = { onNavigateTab(2) }) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Simultaneous Network (Live 1s)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    if (net.wifiActive && net.mobileActive) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = SelfTrackColors.MintTeal.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = "DUAL ACTIVE",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = SelfTrackColors.MintTeal,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                MultiSeriesLineChart(
                    seriesList = listOf(
                        ChartSeries(
                            label = "Wi-Fi",
                            color = SelfTrackColors.WifiCyan,
                            values = points.map { it.wifiTotalBytesPerSec / 1024f }
                        ),
                        ChartSeries(
                            label = "Mobile",
                            color = SelfTrackColors.MobileViolet,
                            values = points.map { it.mobileTotalBytesPerSec / 1024f }
                        )
                    ),
                    yFormatter = { kbps ->
                        if (kbps >= 1024f) String.format(Locale.getDefault(), "%.1f MB/s", kbps / 1024f)
                        else "${kbps.toInt()} KB/s"
                    },
                    startLabel = points.firstOrNull()?.let { Formatters.formatTimeSec(it.timestampMs) } ?: "-60s",
                    endLabel = "Now",
                    chartHeight = 128.dp,
                    forcedMinY = 0f
                )
            }
        }

        // Live 1s Battery Power/Current Graph
        item {
            val batPoints = state.liveBatterySeries.takeLast(60)
            TelemetryCard(onClick = { onNavigateTab(1) }) {
                Text(
                    text = "Battery Charge / Drain Flow (Live 1s)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(10.dp))
                MultiSeriesLineChart(
                    seriesList = listOf(
                        ChartSeries(
                            label = "Current",
                            color = if (bat.isCharging) SelfTrackColors.ChargeGreen else SelfTrackColors.DrainAmber,
                            values = batPoints.map { it.currentMa }
                        )
                    ),
                    yFormatter = { "${it.toInt()} mA" },
                    startLabel = batPoints.firstOrNull()?.let { Formatters.formatTimeSec(it.timestampMs) } ?: "-60s",
                    endLabel = "Now",
                    chartHeight = 120.dp
                )
            }
        }

        // Device Usage Snapshot Card
        item {
            TelemetryCard(onClick = { onNavigateTab(3) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Smartphone,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Device Usage & System Load",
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
                Spacer(modifier = Modifier.height(12.dp))
                val ramRatio = (dev.ramUsedMb.toFloat() / dev.ramTotalMb.coerceAtLeast(1L)).coerceIn(0f, 1f)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Memory,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("RAM", style = MaterialTheme.typography.labelMedium)
                    }
                    Text(
                        text = "${dev.ramUsedMb} / ${dev.ramTotalMb} MB (${(ramRatio * 100).toInt()}%)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                UsageShareBar(
                    fraction = ramRatio,
                    color = if (ramRatio > 0.85f) SelfTrackColors.HotCoral else MaterialTheme.colorScheme.primary
                )
            }
        }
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
