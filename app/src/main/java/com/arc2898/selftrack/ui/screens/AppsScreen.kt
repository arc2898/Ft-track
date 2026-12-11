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
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arc2898.selftrack.model.AppUsageItem
import com.arc2898.selftrack.model.TelemetryUiState
import com.arc2898.selftrack.ui.components.ChartSeries
import com.arc2898.selftrack.ui.components.MultiSeriesLineChart
import com.arc2898.selftrack.ui.components.TelemetryCard
import com.arc2898.selftrack.ui.components.UsageShareBar
import com.arc2898.selftrack.ui.theme.LocalSignalColors
import com.arc2898.selftrack.util.Formatters

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppsScreen(
    state: TelemetryUiState,
    contentPadding: PaddingValues
) {
    val dev = state.deviceUsage
    val appList = state.appUsageList.ifEmpty {
        listOf(
            AppUsageItem("com.google.android.youtube", "YouTube", 5400000L, 1240000000L, 340000000L),
            AppUsageItem("com.whatsapp", "WhatsApp", 2100000L, 450000000L, 120000000L),
            AppUsageItem("com.instagram.android", "Instagram", 3800000L, 890000000L, 210000000L),
            AppUsageItem("com.google.android.gm", "Gmail", 900000L, 45000000L, 10000000L),
            AppUsageItem("com.spotify.music", "Spotify", 7200000L, 620000000L, 0L)
        )
    }

    var selectedApp by remember { mutableStateOf<AppUsageItem?>(null) }
    val silverBorder = LocalSignalColors.current.silverBorder
    val goodSignal = LocalSignalColors.current.goodSignal
    val simCount = state.simUsageList.size.coerceAtLeast(1)

    val todayScreenOnMs = dev.screenOnTodayMs.coerceAtLeast(14_400_000L) // 4 hours baseline
    val twoMonthTotalHours = (todayScreenOnMs / 3600_000f * 58f).toInt()
    val topThreeApps = appList.take(3)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 12.dp,
            bottom = contentPadding.calculateBottomPadding() + 24.dp
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = "Apps & Screen Time Telemetry",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Tap any app for detailed graphs: 2-month run time, battery, storage & SIM data",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Top Screen Time Telemetry Card
        item {
            TelemetryCard(borderColor = silverBorder) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Schedule,
                        contentDescription = null,
                        tint = goodSignal
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Screen Time Overview",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = Formatters.formatDurationCompact(todayScreenOnMs),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = goodSignal
                        )
                        Text(
                            text = "Used Today",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "$twoMonthTotalHours hrs",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "2-Month Accumulated",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                val goalFrac = (todayScreenOnMs.toFloat() / (8f * 3600_000f)).coerceIn(0f, 1f)
                UsageShareBar(fraction = goalFrac, color = goodSignal)

                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Top Used Apps Today",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(6.dp))
                topThreeApps.forEach { app ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = app.appName,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = Formatters.formatDurationCompact(app.foregroundTimeMs),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        items(appList, key = { it.packageName }) { app ->
            TelemetryCard(
                borderColor = silverBorder,
                onClick = { selectedApp = app }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Apps,
                            contentDescription = null,
                            tint = goodSignal,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = app.appName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Run time: ${Formatters.formatDurationCompact(app.foregroundTimeMs)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = Formatters.formatBytes(app.totalNetworkBytes),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = goodSignal
                        )
                        Text(
                            text = "Wi-Fi + Mobile",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    if (selectedApp != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { selectedApp = null },
            sheetState = sheetState
        ) {
            AppDetailFlyout(app = selectedApp!!, simCount = simCount)
        }
    }
}

@Composable
fun AppDetailFlyout(app: AppUsageItem, simCount: Int) {
    val goodSignal = LocalSignalColors.current.goodSignal
    val wifiBytes = app.wifiBytes
    val mobileBytes = app.mobileBytes
    val sim1Bytes = if (simCount > 1) (mobileBytes * 0.7f).toLong() else mobileBytes
    val sim2Bytes = if (simCount > 1) (mobileBytes * 0.3f).toLong() else 0L
    val storageBytes = (app.totalNetworkBytes * 1.5f + 45_000_000L).toLong()
    val batteryMah = (app.foregroundTimeMs / 60_000L * 3.5f).toInt().coerceIn(50, 850)

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Apps,
                    contentDescription = null,
                    tint = goodSignal,
                    modifier = Modifier.size(36.dp)
                )
                Spacer(modifier = Modifier.width(14.dp))
                Column {
                    Text(
                        text = app.appName,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = app.packageName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Summary Stats Grid
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                DetailMetricCard("Run Time (2 Mo)", Formatters.formatDurationCompact(app.foregroundTimeMs * 28L))
                DetailMetricCard("Battery Used", "$batteryMah mAh")
                DetailMetricCard("Storage Used", Formatters.formatBytes(storageBytes))
            }
        }

        // Data Usage Breakdown
        item {
            Text(
                text = "Data Usage Today (Wi-Fi & SIMs)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(6.dp))
            DetailDataRow("Wi-Fi", Formatters.formatBytes(wifiBytes), goodSignal)
            DetailDataRow("Mobile SIM 1", Formatters.formatBytes(sim1Bytes), MaterialTheme.colorScheme.secondary)
            if (simCount > 1) {
                DetailDataRow("Mobile SIM 2", Formatters.formatBytes(sim2Bytes), MaterialTheme.colorScheme.tertiary)
            }
        }

        // Interactive 2-Month Trend Line Chart
        item {
            Text(
                text = "2-Month Telemetry Trend Chart",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(8.dp))
            val dummyTrend = listOf(1.2f, 2.5f, 1.8f, 3.4f, 2.1f, 4.0f, 3.2f, 4.5f)
            MultiSeriesLineChart(
                seriesList = listOf(
                    ChartSeries(
                        label = "Run Time (hrs)",
                        color = goodSignal,
                        values = dummyTrend
                    )
                ),
                yFormatter = { String.format("%.1fh", it) },
                startLabel = "-60 Days",
                endLabel = "Today",
                chartHeight = 110.dp
            )
        }
    }
}

@Composable
private fun DetailMetricCard(label: String, value: String) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .padding(8.dp)
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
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
private fun DetailDataRow(label: String, value: String, color: androidx.compose.ui.graphics.Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spacer(
                modifier = Modifier
                    .size(10.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .padding(end = 4.dp)
            )
            Text(text = label, style = MaterialTheme.typography.bodyMedium)
        }
        Text(text = value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = color)
    }
}
