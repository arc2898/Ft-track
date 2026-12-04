package com.arc2898.selftrack.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arc2898.selftrack.model.NetworkLabTestKind
import com.arc2898.selftrack.model.NetworkRange
import com.arc2898.selftrack.model.SimNetworkUsage
import com.arc2898.selftrack.model.TelemetryUiState
import com.arc2898.selftrack.model.TimeRange
import com.arc2898.selftrack.model.WifiNetworkUsage
import com.arc2898.selftrack.ui.components.ChartSeries
import com.arc2898.selftrack.ui.components.LivePulseBadge
import com.arc2898.selftrack.ui.components.MultiSeriesLineChart
import com.arc2898.selftrack.ui.components.SegmentedPillRow
import com.arc2898.selftrack.ui.components.TelemetryCard
import com.arc2898.selftrack.ui.components.UsageShareBar
import com.arc2898.selftrack.ui.theme.SelfTrackColors
import com.arc2898.selftrack.util.Formatters
import java.util.Locale

private val wifiPalette = listOf(
    Color(0xFF06B6D4),
    Color(0xFF3B82F6),
    Color(0xFF14B8A6),
    Color(0xFF6366F1),
    Color(0xFF0EA5E9)
)

private val simPalette = listOf(
    Color(0xFFA855F7),
    Color(0xFFEC4899),
    Color(0xFFF59E0B),
    Color(0xFF8B5CF6)
)

@Composable
fun NetworkScreen(
    state: TelemetryUiState,
    contentPadding: PaddingValues,
    onSelectTimeRange: (TimeRange) -> Unit,
    onSelectBreakdownRange: (NetworkRange) -> Unit,
    onRequestLocation: () -> Unit,
    onRequestPhoneState: () -> Unit,
    onOpenLocationSettings: () -> Unit,
    onOpenUsageAccess: () -> Unit,
    onStartNetworkLab: (NetworkLabTestKind, String, Long) -> Unit,
    onStopNetworkLab: () -> Unit
) {
    val net = state.network
    val perms = state.permissions
    val chartPoints = if (state.selectedNetworkTimeRange == TimeRange.LIVE_1S) {
        state.liveNetworkSeries
    } else {
        state.historyNetworkSeries
    }

    val totalWifiBytes = (state.totalWifiRxBytes + state.totalWifiTxBytes).coerceAtLeast(0L)
    val totalMobileBytes = (state.totalMobileRxBytes + state.totalMobileTxBytes).coerceAtLeast(0L)

    var selectedLabKind by remember { mutableStateOf(NetworkLabTestKind.DOWNLOAD) }
    var labServer by remember { mutableStateOf("cloudflare.com") }
    var labDurationSec by remember { mutableStateOf(10) }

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
        // Header + Simultaneous status
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Network Monitor",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (net.wifiActive && net.mobileActive) {
                            "Wi-Fi & Mobile Data active simultaneously"
                        } else if (net.vpnActive) {
                            "VPN tunnel active • Per-interface tracking"
                        } else {
                            "Separate Wi-Fi-to-Wi-Fi & SIM-to-SIM tracking"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                LivePulseBadge(isMonitoring = state.isMonitoring)
            }
        }

        // Simultaneous Wi-Fi + Mobile Data Live Cards
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TelemetryCard(
                    modifier = Modifier.weight(1f),
                    containerColor = SelfTrackColors.WifiCyan.copy(alpha = 0.08f),
                    borderColor = SelfTrackColors.WifiCyan.copy(alpha = 0.30f)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "WI-FI LIVE",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = SelfTrackColors.WifiCyan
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
                        text = net.wifiSsid,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "↓ ${Formatters.formatSpeed(net.wifiRxBytesPerSec)}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = SelfTrackColors.WifiCyan
                    )
                    Text(
                        text = "↑ ${Formatters.formatSpeed(net.wifiTxBytesPerSec)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (net.wifiActive && net.wifiLinkSpeedMbps > 0) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "${net.wifiLinkSpeedMbps} Mbps • ${net.wifiRssiDbm} dBm",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                TelemetryCard(
                    modifier = Modifier.weight(1f),
                    containerColor = SelfTrackColors.MobileViolet.copy(alpha = 0.08f),
                    borderColor = SelfTrackColors.MobileViolet.copy(alpha = 0.30f)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "MOBILE LIVE",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = SelfTrackColors.MobileViolet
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
                        text = net.mobileSimLabel,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "↓ ${Formatters.formatSpeed(net.mobileRxBytesPerSec)}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = SelfTrackColors.MobileViolet
                    )
                    Text(
                        text = "↑ ${Formatters.formatSpeed(net.mobileTxBytesPerSec)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = net.mobileNetworkType,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // ==================== NETWORK LABORATORY ====================
        item {
            TelemetryCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Speed,
                            contentDescription = null,
                            tint = SelfTrackColors.WifiCyan
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "Network Laboratory",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (state.networkLabRunning) {
                                    "Measuring network conditions..."
                                } else {
                                    "User-started tests - results stay on this device"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                SegmentedPillRow(
                    options = NetworkLabTestKind.entries,
                    selected = selectedLabKind,
                    labelProvider = { it.label },
                    onSelect = { selectedLabKind = it },
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = labServer,
                    onValueChange = { labServer = it },
                    label = { Text("Test server") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Duration: " + labDurationSec + "s",
                    style = MaterialTheme.typography.labelMedium
                )
                Slider(
                    value = labDurationSec.toFloat(),
                    onValueChange = { labDurationSec = it.toInt().coerceIn(1, 30) },
                    valueRange = 1f..30f,
                    steps = 9
                )
                Text(
                    text = "Estimated data consumption: " + estimateLabDataLabel(selectedLabKind, labDurationSec * 1000L, net, state.networkLabLastResult),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(12.dp))
                if (state.networkLabRunning) {
                    FilledTonalButton(
                        onClick = onStopNetworkLab,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("Stop Test") }
                } else {
                    Button(
                        onClick = { onStartNetworkLab(selectedLabKind, labServer.trim(), labDurationSec * 1000L) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("Start " + selectedLabKind.label + " Test") }
                }

                // ---- network comparison: Wi-Fi vs cellular ----
                if (net.wifiActive && net.mobileActive) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("Live Wi-Fi vs Cellular comparison", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Wi-Fi", style = MaterialTheme.typography.labelMedium, color = SelfTrackColors.WifiCyan)
                            Text("Down " + Formatters.formatSpeed(net.wifiRxBytesPerSec), style = MaterialTheme.typography.bodySmall)
                            Text("Up " + Formatters.formatSpeed(net.wifiTxBytesPerSec), style = MaterialTheme.typography.bodySmall)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Cellular", style = MaterialTheme.typography.labelMedium, color = SelfTrackColors.MobileViolet)
                            Text("Down " + Formatters.formatSpeed(net.mobileRxBytesPerSec), style = MaterialTheme.typography.bodySmall)
                            Text("Up " + Formatters.formatSpeed(net.mobileTxBytesPerSec), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                // ---- last result ----
                state.networkLabLastResult?.let { r ->
                    Spacer(modifier = Modifier.height(12.dp))
                    Column {
                        Text("Last result", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(r.kind.label + " - " + r.server, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                        Text(Formatters.formatDateTime(r.startedAtMs) + " - " + Formatters.formatDurationCompact(r.durationMs) + " - " + r.networkType, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        when (r.kind) {
                            NetworkLabTestKind.DOWNLOAD -> {
                                Text("Down " + formatMbps(r.rxMbps), style = MaterialTheme.typography.bodySmall)
                                Text("Up " + formatMbps(r.txMbps), style = MaterialTheme.typography.bodySmall)
                            }
                            NetworkLabTestKind.UPLOAD -> {
                                Text("Up " + formatMbps(r.txMbps), style = MaterialTheme.typography.bodySmall)
                                Text("Down " + formatMbps(r.rxMbps), style = MaterialTheme.typography.bodySmall)
                            }
                            NetworkLabTestKind.PING, NetworkLabTestKind.JITTER, NetworkLabTestKind.PACKET_LOSS -> {
                                if (!r.measured) {
                                    Text("Not measured (unsupported / no network)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                } else {
                                    Text("Ping " + trim1(r.pingMs) + " ms", style = MaterialTheme.typography.bodySmall)
                                    Text("Jitter " + trim1(r.jitterMs) + " ms", style = MaterialTheme.typography.bodySmall)
                                    Text("Packet loss " + trim1(r.packetLossPct) + "%", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            NetworkLabTestKind.SIGNAL -> {
                                Text("Signal " + r.signalStrengthDbm + " dBm", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        Text("Estimated data " + Formatters.formatBytes(r.estimatedDataBytes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                // ---- test history ----
                if (state.networkLabResults.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("Test history", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    state.networkLabResults.take(10).forEach { r ->
                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(r.kind.label + " - " + r.server, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Text(Formatters.formatShortTime(r.startedAtMs), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(historyLine(r), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        // Throughput Graph + Time Range
        item {
            SegmentedPillRow(
                options = TimeRange.entries,
                selected = state.selectedNetworkTimeRange,
                labelProvider = { it.label },
                onSelect = onSelectTimeRange,
                modifier = Modifier.fillMaxWidth()
            )
        }

        item {
            val startTs = chartPoints.firstOrNull()?.timestampMs
            val endTs = chartPoints.lastOrNull()?.timestampMs
            TelemetryCard {
                Text(
                    text = "Wi-Fi vs Mobile Data Speed (${state.selectedNetworkTimeRange.label})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(10.dp))
                MultiSeriesLineChart(
                    seriesList = listOf(
                        ChartSeries(
                            label = "Wi-Fi ↓↑",
                            color = SelfTrackColors.WifiCyan,
                            values = chartPoints.map { it.wifiTotalBytesPerSec / 1024f }
                        ),
                        ChartSeries(
                            label = "Mobile ↓↑",
                            color = SelfTrackColors.MobileViolet,
                            values = chartPoints.map { it.mobileTotalBytesPerSec / 1024f }
                        )
                    ),
                    yFormatter = { kbps ->
                        if (kbps >= 1024f) String.format(Locale.US, "%.1f MB/s", kbps / 1024f)
                        else "${kbps.toInt()} KB/s"
                    },
                    startLabel = startTs?.let {
                        if (state.selectedNetworkTimeRange == TimeRange.LIVE_1S) Formatters.formatTimeSec(it)
                        else Formatters.formatShortTime(it)
                    } ?: "--",
                    endLabel = endTs?.let { Formatters.formatTimeSec(it) } ?: "Now",
                    forcedMinY = 0f
                )
            }
        }

        // Breakdown Time Window Selector (Today / 7 Days / All Time)
        item {
            Column {
                Text(
                    text = "Separate Network Usage Breakdown",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))
                SegmentedPillRow(
                    options = NetworkRange.entries,
                    selected = state.selectedNetworkBreakdownRange,
                    labelProvider = { it.label },
                    onSelect = onSelectBreakdownRange,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // ==================== WI-FI TO WI-FI SECTION ====================
        item {
            TelemetryCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Wifi,
                            contentDescription = null,
                            tint = SelfTrackColors.WifiCyan
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "Wi-Fi to Wi-Fi Usage",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${state.wifiUsageList.size} network(s) • ${state.selectedNetworkBreakdownRange.label}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = Formatters.formatBytes(totalWifiBytes),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = SelfTrackColors.WifiCyan
                        )
                        Text(
                            text = "↓${Formatters.formatBytes(state.totalWifiRxBytes)}  ↑${Formatters.formatBytes(state.totalWifiTxBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (!perms.fineLocationGranted || !perms.locationServicesEnabled) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = SelfTrackColors.DrainAmber.copy(alpha = 0.12f)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (!perms.fineLocationGranted) {
                                    "Grant Location permission so Android reveals exact Wi-Fi SSID names."
                                } else {
                                    "Turn on Location Services so Android reports the connected Wi-Fi SSID."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = {
                                    if (!perms.fineLocationGranted) onRequestLocation()
                                    else onOpenLocationSettings()
                                }
                            ) {
                                Text("Enable")
                            }
                        }
                    }
                }

                if (state.wifiUsageList.isEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Connect to any Wi-Fi network — Self Track will record each SSID separately every second.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Spacer(modifier = Modifier.height(12.dp))
                    // Visual stacked comparison bar across Wi-Fi SSIDs
                    if (totalWifiBytes > 0L) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            state.wifiUsageList.forEachIndexed { idx, w ->
                                val weight = (w.totalBytes.toFloat() / totalWifiBytes.toFloat()).coerceAtLeast(0.02f)
                                Box(
                                    modifier = Modifier
                                        .weight(weight)
                                        .height(10.dp)
                                        .background(wifiPalette[idx % wifiPalette.size])
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                    }

                    state.wifiUsageList.forEachIndexed { idx, wifi ->
                        if (idx > 0) {
                            HorizontalDivider(
                                modifier = Modifier.padding(vertical = 8.dp),
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                        }
                        WifiUsageItemRow(
                            wifi = wifi,
                            totalWifiBytes = totalWifiBytes,
                            color = wifiPalette[idx % wifiPalette.size]
                        )
                    }
                }
            }
        }

        // ==================== SIM TO SIM SECTION ====================
        item {
            TelemetryCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.SimCard,
                            contentDescription = null,
                            tint = SelfTrackColors.MobileViolet
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "SIM to SIM Usage",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${state.simUsageList.size} SIM profile(s) • ${state.selectedNetworkBreakdownRange.label}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = Formatters.formatBytes(totalMobileBytes),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = SelfTrackColors.MobileViolet
                        )
                        Text(
                            text = "↓${Formatters.formatBytes(state.totalMobileRxBytes)}  ↑${Formatters.formatBytes(state.totalMobileTxBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (!perms.phoneStateGranted) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = SelfTrackColors.MobileViolet.copy(alpha = 0.12f)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Grant Phone permission to separate SIM 1 vs SIM 2 and detect 5G/4G radio type.",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onRequestPhoneState) {
                                Text("Grant")
                            }
                        }
                    }
                }

                if (state.simUsageList.isEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Turn on Mobile Data on any SIM — Self Track isolates SIM 1 vs SIM 2 usage automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Spacer(modifier = Modifier.height(12.dp))
                    if (totalMobileBytes > 0L) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            state.simUsageList.forEachIndexed { idx, sim ->
                                val weight = (sim.totalBytes.toFloat() / totalMobileBytes.toFloat()).coerceAtLeast(0.02f)
                                Box(
                                    modifier = Modifier
                                        .weight(weight)
                                        .height(10.dp)
                                        .background(simPalette[idx % simPalette.size])
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                    }

                    state.simUsageList.forEachIndexed { idx, sim ->
                        if (idx > 0) {
                            HorizontalDivider(
                                modifier = Modifier.padding(vertical = 8.dp),
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                        }
                        SimUsageItemRow(
                            sim = sim,
                            totalMobileBytes = totalMobileBytes,
                            color = simPalette[idx % simPalette.size]
                        )
                    }
                }
            }
        }

        // ==================== PER-APP NETWORK USAGE ====================
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Apps,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Per-App Network Usage (Today)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        if (!perms.usageAccessGranted) {
            item {
                TelemetryCard {
                    Text(
                        text = "Grant Usage Access to view per-app Wi-Fi vs Mobile Data consumption and foreground screen time.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    FilledTonalButton(
                        onClick = onOpenUsageAccess,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Open Usage Access Settings")
                    }
                }
            }
        } else if (state.appUsageList.isEmpty()) {
            item {
                TelemetryCard {
                    Text(
                        text = "Gathering per-app network statistics for today...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(state.appUsageList.take(15), key = { it.packageName }) { app ->
                TelemetryCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = app.appName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Screen: ${Formatters.formatDurationCompact(app.foregroundTimeMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "Wi-Fi ${Formatters.formatBytes(app.wifiBytes)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = SelfTrackColors.WifiCyan,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Mobile ${Formatters.formatBytes(app.mobileBytes)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = SelfTrackColors.MobileViolet,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WifiUsageItemRow(
    wifi: WifiNetworkUsage,
    totalWifiBytes: Long,
    color: Color
) {
    val share = if (totalWifiBytes > 0L) wifi.totalBytes.toFloat() / totalWifiBytes.toFloat() else 0f
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(color)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = wifi.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (wifi.isCurrentlyActive) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = SelfTrackColors.ChargeGreen.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = "ACTIVE",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = SelfTrackColors.ChargeGreen,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            Text(
                text = "${Formatters.formatBytes(wifi.totalBytes)} (${(share * 100).toInt()}%)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.ExtraBold
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        UsageShareBar(fraction = share, color = color)
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "↓ ${Formatters.formatBytes(wifi.rxBytes)}  •  ↑ ${Formatters.formatBytes(wifi.txBytes)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "${Formatters.formatDurationCompact(wifi.activeSeconds * 1000L)} • Peak ${Formatters.formatSpeed(wifi.peakRxBytesPerSec)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SimUsageItemRow(
    sim: SimNetworkUsage,
    totalMobileBytes: Long,
    color: Color
) {
    val share = if (totalMobileBytes > 0L) sim.totalBytes.toFloat() / totalMobileBytes.toFloat() else 0f
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(color)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = sim.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.width(6.dp))
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = color.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = sim.networkTypeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = color,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                if (sim.isCurrentlyActive) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = SelfTrackColors.ChargeGreen.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = "ACTIVE",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = SelfTrackColors.ChargeGreen,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            Text(
                text = "${Formatters.formatBytes(sim.totalBytes)} (${(share * 100).toInt()}%)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.ExtraBold
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        UsageShareBar(fraction = share, color = color)
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "↓ ${Formatters.formatBytes(sim.rxBytes)}  •  ↑ ${Formatters.formatBytes(sim.txBytes)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "${Formatters.formatDurationCompact(sim.activeSeconds * 1000L)} • Peak ${Formatters.formatSpeed(sim.peakRxBytesPerSec)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// ---- Network Laboratory helpers --------------------------------------------

private fun formatMbps(mbps: Float): String =
    if (mbps >= 1000f) String.format(Locale.US, "%.2f Gbps", mbps / 1000f)
    else String.format(Locale.US, "%.2f Mbps", mbps)

private fun trim1(v: Float): String = String.format(Locale.US, "%.1f", v)

private fun historyLine(r: com.arc2898.selftrack.model.NetworkLabResult): String = when (r.kind) {
    NetworkLabTestKind.DOWNLOAD, NetworkLabTestKind.UPLOAD -> {
        "Down " + formatMbps(r.rxMbps) + "  Up " + formatMbps(r.txMbps) +
            "  " + Formatters.formatBytes(r.estimatedDataBytes) + "  " + Formatters.formatDurationCompact(r.durationMs)
    }
    NetworkLabTestKind.PING, NetworkLabTestKind.JITTER, NetworkLabTestKind.PACKET_LOSS -> {
        if (!r.measured) "Not measured" else "Ping " + trim1(r.pingMs) + " ms  Jitter " + trim1(r.jitterMs) + " ms  Loss " + trim1(r.packetLossPct) + "%"
    }
    NetworkLabTestKind.SIGNAL -> (if (!r.measured) "Not measured  " else "") + "Signal " + r.signalStrengthDbm + " dBm  " + r.networkType
}

@Composable
private fun estimateLabDataLabel(
    kind: NetworkLabTestKind,
    durationMs: Long,
    net: com.arc2898.selftrack.model.NetworkPoint,
    last: com.arc2898.selftrack.model.NetworkLabResult?
): String {
    val seconds = durationMs / 1000f
    if (kind != NetworkLabTestKind.DOWNLOAD && kind != NetworkLabTestKind.UPLOAD) return "no transfer (measurement only)"
    // Assume ~10 Mbps each way as a rough planning figure unless we already
    // measured faster; this is a clearly-labelled estimate, not a result.
    val mbps = (last?.let { if (kind == NetworkLabTestKind.DOWNLOAD) it.rxMbps else it.txMbps } ?: 0f).coerceAtLeast(1f)
    val bytes = ((mbps * 1_000_000f / 8f) * seconds).toLong()
    return Formatters.formatBytes(bytes) + " (estimated)"
}
