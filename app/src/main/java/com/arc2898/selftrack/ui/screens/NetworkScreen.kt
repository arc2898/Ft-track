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
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
import com.arc2898.selftrack.ui.theme.LocalSignalColors
import com.arc2898.selftrack.util.Formatters
import java.util.Locale

@Composable
fun NetworkScreen(
    state: TelemetryUiState,
    contentPadding: PaddingValues,
    onSelectTimeRange: (TimeRange) -> Unit,
    onSelectBreakdownRange: (NetworkRange) -> Unit,
    onRequestLocation: () -> Unit,
    onRequestPhoneState: () -> Unit,
    onOpenLocationSettings: () -> Unit,
    onOpenUsageAccess: () -> Unit
) {
    val net = state.network
    val perms = state.permissions
    val chartPoints = if (state.selectedNetworkTimeRange == TimeRange.LIVE_1S) {
        state.liveNetworkSeries
    } else {
        state.historyNetworkSeries
    }

    val goodSignal = LocalSignalColors.current.goodSignal
    val silverBorder = LocalSignalColors.current.silverBorder

    val totalWifiBytes = (state.totalWifiRxBytes + state.totalWifiTxBytes).coerceAtLeast(0L)
    val totalMobileBytes = (state.totalMobileRxBytes + state.totalMobileTxBytes).coerceAtLeast(0L)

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
        // Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Network Monitor",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Separate Wi-Fi & SIM Telemetry",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                LivePulseBadge(isMonitoring = state.isMonitoring)
            }
        }

        // Live Wi-Fi & Mobile Cards
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TelemetryCard(
                    modifier = Modifier
                        .weight(1f)
                        .height(130.dp),
                    borderColor = silverBorder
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
                            color = goodSignal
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
                        fontWeight = FontWeight.Bold,
                        color = goodSignal
                    )
                }

                TelemetryCard(
                    modifier = Modifier
                        .weight(1f)
                        .height(130.dp),
                    borderColor = silverBorder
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
                            color = goodSignal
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
                        fontWeight = FontWeight.Bold,
                        color = goodSignal
                    )
                }
            }
        }

        // Time Range Selector
        item {
            SegmentedPillRow(
                options = TimeRange.entries,
                selected = state.selectedNetworkTimeRange,
                labelProvider = { it.label },
                onSelect = onSelectTimeRange,
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Speed Chart
        item {
            val startTs = chartPoints.firstOrNull()?.timestampMs
            val endTs = chartPoints.lastOrNull()?.timestampMs
            TelemetryCard(borderColor = silverBorder) {
                Text(
                    text = "Wi-Fi vs Mobile Data Speed (${state.selectedNetworkTimeRange.label})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(10.dp))
                MultiSeriesLineChart(
                    seriesList = listOf(
                        ChartSeries(
                            label = "Wi-Fi",
                            color = goodSignal,
                            values = chartPoints.map { it.wifiTotalBytesPerSec / 1024f }
                        ),
                        ChartSeries(
                            label = "Mobile",
                            color = MaterialTheme.colorScheme.secondary,
                            values = chartPoints.map { it.mobileTotalBytesPerSec / 1024f }
                        )
                    ),
                    yFormatter = { kbps ->
                        if (kbps >= 1024f) String.format(Locale.US, "%.1f MB/s", kbps / 1024f)
                        else "${kbps.toInt()} KB/s"
                    },
                    startLabel = startTs?.let { Formatters.formatTimeSec(it) } ?: "--",
                    endLabel = endTs?.let { Formatters.formatTimeSec(it) } ?: "Now",
                    forcedMinY = 0f
                )
            }
        }
    }
}
