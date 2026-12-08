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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Security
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
import com.arc2898.selftrack.ui.theme.LocalSignalColors

@Composable
fun PermissionsScreen(
    state: TelemetryUiState,
    contentPadding: PaddingValues,
    onRequestLocationAndPhone: () -> Unit,
    onRequestNotifications: () -> Unit,
    onRequestBatteryOptIgnore: () -> Unit,
    onOpenUsageAccess: () -> Unit
) {
    val perms = state.permissions
    val goodSignal = LocalSignalColors.current.goodSignal
    val silverBorder = LocalSignalColors.current.silverBorder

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
                text = "Device Permissions",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Manage sensors, location, background keep-alive and usage stats",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        item {
            TelemetryCard(borderColor = silverBorder) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Security,
                        contentDescription = null,
                        tint = goodSignal
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Telemetry & Sensor Access",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                PermissionRow(
                    title = "Location (Wi-Fi SSID Separation)",
                    granted = perms.fineLocationGranted,
                    goodSignal = goodSignal,
                    onGrant = onRequestLocationAndPhone
                )
                PermissionRow(
                    title = "Phone State (SIM 1 vs SIM 2 & 5G)",
                    granted = perms.phoneStateGranted,
                    goodSignal = goodSignal,
                    onGrant = onRequestLocationAndPhone
                )
                PermissionRow(
                    title = "Notifications (Live & Health Alerts)",
                    granted = perms.notificationsGranted,
                    goodSignal = goodSignal,
                    onGrant = onRequestNotifications
                )
                PermissionRow(
                    title = "Ignore Battery Optimizations (24/7)",
                    granted = perms.ignoringBatteryOptimizations,
                    goodSignal = goodSignal,
                    onGrant = onRequestBatteryOptIgnore
                )
                PermissionRow(
                    title = "Usage Access (Per-App Stats)",
                    granted = perms.usageAccessGranted,
                    goodSignal = goodSignal,
                    onGrant = onOpenUsageAccess
                )
            }
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    granted: Boolean,
    goodSignal: androidx.compose.ui.graphics.Color,
    onGrant: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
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
                tint = if (granted) goodSignal else MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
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
                color = goodSignal,
                fontWeight = FontWeight.Bold
            )
        } else {
            TextButton(onClick = onGrant) {
                Text("Grant")
            }
        }
    }
}
