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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.arc2898.selftrack.model.TelemetryUiState
import com.arc2898.selftrack.ui.components.TelemetryCard
import com.arc2898.selftrack.ui.components.UsageShareBar
import com.arc2898.selftrack.ui.theme.SelfTrackColors
import com.arc2898.selftrack.util.Formatters
import androidx.compose.ui.text.style.TextOverflow
import java.util.Locale

@Composable
fun DeviceScreen(
    state: TelemetryUiState,
    contentPadding: PaddingValues,
    onRequestLocationAndPhone: () -> Unit,
    onRequestNotifications: () -> Unit,
    onRequestBatteryOptIgnore: () -> Unit,
    onOpenUsageAccess: () -> Unit,
    onExportReport: () -> Unit
) {
    val dev = state.deviceUsage
    val perms = state.permissions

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
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${Build.MANUFACTURER} ${Build.MODEL} • Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Screen & System Usage Card
        item {
            TelemetryCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Smartphone,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Screen & Activity Usage (Today)",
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
                    InfoStat("Deep Sleep", "${dev.deepSleepPercent}%")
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
                UsageShareBar(fraction = ramRatio, color = MaterialTheme.colorScheme.primary)

                Spacer(modifier = Modifier.height(12.dp))
                // Storage bar
                val storRatio = (dev.storageUsedGb / dev.storageTotalGb.coerceAtLeast(1f)).coerceIn(0f, 1f)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Storage, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Internal Storage", style = MaterialTheme.typography.labelMedium)
                    }
                    Text(
                        text = "${String.format(Locale.US, "%.1f", dev.storageUsedGb)} / ${String.format(Locale.US, "%.1f", dev.storageTotalGb)} GB",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(5.dp))
                UsageShareBar(fraction = storRatio, color = SelfTrackColors.MintTeal)
            }
        }

        // Permissions Center
        item {
            TelemetryCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Security,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Telemetry Permissions",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                PermissionRow(
                    title = "Location (Wi-Fi-to-Wi-Fi SSID)",
                    granted = perms.fineLocationGranted,
                    onGrant = onRequestLocationAndPhone
                )
                PermissionRow(
                    title = "Phone State (SIM-to-SIM & 5G/4G)",
                    granted = perms.phoneStateGranted,
                    onGrant = onRequestLocationAndPhone
                )
                PermissionRow(
                    title = "Notifications (Live & Health Alerts)",
                    granted = perms.notificationsGranted,
                    onGrant = onRequestNotifications
                )
                PermissionRow(
                    title = "Ignore Battery Optimizations (24/7)",
                    granted = perms.ignoringBatteryOptimizations,
                    onGrant = onRequestBatteryOptIgnore
                )
                PermissionRow(
                    title = "Usage Access (Per-App Stats)",
                    granted = perms.usageAccessGranted,
                    onGrant = onOpenUsageAccess
                )
            }
        }

        // Export Report
        item {
            FilledTonalButton(
                onClick = onExportReport,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Rounded.IosShare, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Export Full Device Telemetry Report")
            }
        }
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

@Composable
private fun PermissionRow(
    title: String,
    granted: Boolean,
    onGrant: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            Icon(
                imageVector = if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (granted) SelfTrackColors.ChargeGreen else MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium
            )
        }
        if (granted) {
            Text(
                text = "Granted",
                style = MaterialTheme.typography.labelSmall,
                color = SelfTrackColors.ChargeGreen,
                fontWeight = FontWeight.Bold
            )
        } else {
            TextButton(onClick = onGrant) {
                Text("Grant")
            }
        }
    }
}
