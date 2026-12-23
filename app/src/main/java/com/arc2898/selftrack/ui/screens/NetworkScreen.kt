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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arc2898.selftrack.model.NetworkRange
import com.arc2898.selftrack.model.TelemetryUiState
import com.arc2898.selftrack.model.TimeRange
import com.arc2898.selftrack.ui.components.ChartSeries
import com.arc2898.selftrack.ui.components.LivePulseBadge
import com.arc2898.selftrack.ui.components.MultiSeriesLineChart
import com.arc2898.selftrack.ui.components.SegmentedPillRow
import com.arc2898.selftrack.ui.components.TelemetryCard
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
    val chartPoints = if (state.selectedNetworkTimeRange == TimeRange.LIVE_1S) {
        state.liveNetworkSeries
    } else {
        state.historyNetworkSeries
    }
    val goodSignal = LocalSignalColors.current.goodSignal
    val secondarySignal = MaterialTheme.colorScheme.secondary
    val wifiBytes = (state.totalWifiRxBytes + state.totalWifiTxBytes).coerceAtLeast(0L)
    val mobileBytes = (state.totalMobileRxBytes + state.totalMobileTxBytes).coerceAtLeast(0L)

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
                        text = "Network",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Wi-Fi, cellular and shared hotspot traffic",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                LivePulseBadge(isMonitoring = state.isMonitoring)
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TelemetryCard(modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.Wifi, contentDescription = null, tint = goodSignal)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Wi-Fi",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = Formatters.formatBytes(wifiBytes),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = net.wifiSsid,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "↓ ${Formatters.formatSpeed(net.wifiRxBytesPerSec)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = goodSignal
                    )
                }
                TelemetryCard(modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.SimCard, contentDescription = null, tint = secondarySignal)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Cellular total",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = Formatters.formatBytes(mobileBytes),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = net.mobileNetworkType,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "↓ ${Formatters.formatSpeed(net.mobileRxBytesPerSec)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = secondarySignal
                    )
                }
            }
        }

        item {
            TelemetryCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Wifi, contentDescription = null, tint = goodSignal)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Hotspot & Tethering",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = if (state.tetheringUsageAvailable) {
                        Formatters.formatBytes(state.tetheringUsageBytes)
                    } else {
                        "Not available"
                    },
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (state.tetheringUsageAvailable) goodSignal
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = state.tetheringNetworkIdentifier,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Android UID_TETHERING is a system aggregate. It can include Wi-Fi, USB and Bluetooth sharing; public Android APIs do not provide reliable per-client byte totals.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!state.permissions.usageAccessGranted) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(onClick = onOpenUsageAccess) {
                        Text("Grant Usage Access")
                    }
                }
            }
        }

        item {
            Text(
                text = "Usage period",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            SegmentedPillRow(
                options = NetworkRange.entries,
                selected = state.selectedNetworkBreakdownRange,
                labelProvider = { it.label },
                onSelect = onSelectBreakdownRange,
                modifier = Modifier.fillMaxWidth()
            )
        }

        item {
            Text(
                text = "Saved Wi-Fi networks",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        if (state.wifiUsageList.isEmpty()) {
            item {
                TelemetryCard {
                    Text(
                        text = "No Wi-Fi history in this period",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(state.wifiUsageList, key = { it.ssidKey }) { network ->
                TelemetryCard {
                    Text(
                        text = network.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = network.ssidKey,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Total", style = MaterialTheme.typography.labelMedium)
                        Text(
                            Formatters.formatBytes(network.totalBytes),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = "↓ ${Formatters.formatBytes(network.rxBytes)}  •  ↑ ${Formatters.formatBytes(network.txBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item {
            TelemetryCard {
                Text(
                    text = "Cellular attribution",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Cellular byte counters are device-wide. The active data subscription is shown as context, but concurrent or historical dual-SIM traffic cannot be separated accurately using public TrafficStats counters.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            val startTs = chartPoints.firstOrNull()?.timestampMs
            val endTs = chartPoints.lastOrNull()?.timestampMs
            TelemetryCard {
                Text(
                    text = "Network speed · ${state.selectedNetworkTimeRange.label}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))
                MultiSeriesLineChart(
                    seriesList = listOf(
                        ChartSeries(
                            label = "Wi-Fi",
                            color = goodSignal,
                            values = chartPoints.map { it.wifiTotalBytesPerSec / 1024f }
                        ),
                        ChartSeries(
                            label = "Mobile",
                            color = secondarySignal,
                            values = chartPoints.map { it.mobileTotalBytesPerSec / 1024f }
                        )
                    ),
                    yFormatter = { rate ->
                        if (rate >= 1024f) String.format(Locale.US, "%.1f MB/s", rate / 1024f)
                        else "${rate.toInt()} KB/s"
                    },
                    startLabel = startTs?.let { Formatters.formatTimeSec(it) } ?: "--",
                    endLabel = endTs?.let { Formatters.formatTimeSec(it) } ?: "Now",
                    forcedMinY = 0f
                )
                Spacer(modifier = Modifier.height(8.dp))
                SegmentedPillRow(
                    options = TimeRange.entries,
                    selected = state.selectedNetworkTimeRange,
                    labelProvider = { it.label },
                    onSelect = onSelectTimeRange,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
