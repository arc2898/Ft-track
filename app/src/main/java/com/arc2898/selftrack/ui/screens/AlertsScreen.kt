package com.arc2898.selftrack.ui.screens

import android.Manifest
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
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.arc2898.selftrack.alerts.AlertCategory
import com.arc2898.selftrack.alerts.AlertKind
import com.arc2898.selftrack.alerts.AlertOrigin
import com.arc2898.selftrack.alerts.AlertSettings
import com.arc2898.selftrack.alerts.QuietHours
import com.arc2898.selftrack.model.SystemActionType
import com.arc2898.selftrack.monitor.SelfTrackEngine
import com.arc2898.selftrack.ui.components.SegmentedPillRow
import com.arc2898.selftrack.ui.components.TelemetryCard
import com.arc2898.selftrack.util.Formatters
import com.arc2898.selftrack.util.SystemActionsHelper

/** Dedicated Alerts & Warnings screen backed by the separate AlertEngine. */
@Composable
fun AlertsScreen(
    engine: SelfTrackEngine,
    contentPadding: PaddingValues,
    onRequestNotifications: () -> Unit
) {
    val context = LocalContext.current
    val alertEngine = engine.alertEngine
    var revision by remember { mutableIntStateOf(0) }
    var s by remember { mutableStateOf(alertEngine.settings) }

    fun update(t: (AlertSettings) -> AlertSettings) {
        alertEngine.updateSettings(t); s = alertEngine.settings; revision++
    }

    val notificationsGranted = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
    } else true

    val history = remember(revision) { alertEngine.history(100) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = contentPadding.calculateTopPadding() + 12.dp, bottom = contentPadding.calculateBottomPadding() + 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column {
                Text("Alerts & Warnings", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
                Text("Separate alert engine. Real device warnings vs predictions vs recommendations.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        // Android 13+ notification permission
        item {
            TelemetryCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Notifications", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            if (notificationsGranted) "Notification permission granted."
                            else "Android 13+ requires notification permission before ordinary app notifications can be sent. In-app history still works.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (!notificationsGranted) Button(onClick = onRequestNotifications) { Text("Grant") }
                }
            }
        }

        // category legend
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AlertCategory.entries.forEach { cat -> CategoryChip(cat) }
            }
        }

        // master + per-category
        item {
            TelemetryCard {
                SwitchRow("Alerts enabled", s.enabled) { v -> update { it.copy(enabled = v) } }
                SwitchRow("Information (blue)", s.notifyInformation) { v -> update { it.copy(notifyInformation = v) } }
                SwitchRow("Notice (neutral)", s.notifyNotice) { v -> update { it.copy(notifyNotice = v) } }
                SwitchRow("Warning (amber)", s.notifyWarning) { v -> update { it.copy(notifyWarning = v) } }
                SwitchRow("Critical (red)", s.notifyCritical) { v -> update { it.copy(notifyCritical = v) } }
                Text("Notification channels are created per category.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        // custom thresholds
        item {
            TelemetryCard {
                Text("Custom thresholds", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                SliderRow("Charge target", s.chargeTargetPercent.toFloat(), 50f..100f, "${s.chargeTargetPercent}%") { v -> update { it.copy(chargeTargetPercent = v.toInt()) } }
                SliderRow("Overheat", s.overheatTempC, 30f..55f, "${fmt1(s.overheatTempC)}°C") { v -> update { it.copy(overheatTempC = v) } }
                SliderRow("Critical temp", s.criticalTempC, 40f..70f, "${fmt1(s.criticalTempC)}°C") { v -> update { it.copy(criticalTempC = v) } }
                SliderRow("Low battery", s.lowBatteryPercent.toFloat(), 5f..40f, "${s.lowBatteryPercent}%") { v -> update { it.copy(lowBatteryPercent = v.toInt()) } }
                SliderRow("Critical battery", s.criticalLowBatteryPercent.toFloat(), 1f..20f, "${s.criticalLowBatteryPercent}%") { v -> update { it.copy(criticalLowBatteryPercent = v.toInt()) } }
                SliderRow("Storage low", s.storageLowPercent.toFloat(), 5f..50f, "${s.storageLowPercent}% free") { v -> update { it.copy(storageLowPercent = v.toInt()) } }
                SliderRow("Sustained CPU", s.sustainedHighCpuPercent.toFloat(), 50f..100f, "${s.sustainedHighCpuPercent}%") { v -> update { it.copy(sustainedHighCpuPercent = v.toInt()) } }
                SliderRow("Cooldown", s.cooldownMinutes.toFloat(), 0f..120f, "${s.cooldownMinutes} min") { v -> update { it.copy(cooldownMinutes = v.toInt()) } }
                SliderRow("Repeat", s.repeatMinutes.toFloat(), 0f..240f, if (s.repeatMinutes == 0) "off" else "${s.repeatMinutes} min") { v -> update { it.copy(repeatMinutes = v.toInt()) } }
            }
        }

        // quiet hours
        item {
            TelemetryCard {
                SwitchRow("Quiet hours", s.quietHours.enabled) { v -> update { it.copy(quietHours = it.quietHours.copy(enabled = v)) } }
                if (s.quietHours.enabled) {
                    SliderRow("Start", s.quietHours.startMinuteOfDay.toFloat(), 0f..1439f, timeLabel(s.quietHours.startMinuteOfDay)) { v -> update { it.copy(quietHours = it.quietHours.copy(startMinuteOfDay = v.toInt())) } }
                    SliderRow("End", s.quietHours.endMinuteOfDay.toFloat(), 0f..1439f, timeLabel(s.quietHours.endMinuteOfDay)) { v -> update { it.copy(quietHours = it.quietHours.copy(endMinuteOfDay = v.toInt())) } }
                    Text("Notifications suppressed during quiet hours; in-app history still recorded.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        // family-device notifications
        item {
            TelemetryCard {
                SwitchRow("Optional family-device notifications", s.familyNotificationsEnabled) { v -> update { it.copy(familyNotificationsEnabled = v) } }
                Text("Sends notifications to paired family devices when family sync is available. No paired devices in this build.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        // history actions
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { alertEngine.acknowledgeAll(); revision++ }) { Text("Acknowledge all") }
                FilledTonalButton(onClick = { alertEngine.clearHistory(); revision++ }) { Text("Clear history") }
                TextButton(onClick = { alertEngine.resetCooldowns(); revision++ }) { Text("Reset cooldowns") }
            }
        }

        item { Text("In-app alert history", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }

        if (history.isEmpty()) {
            item { Text("No alerts yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        } else {
            items(history, key = { it["id"] ?: it.hashCode().toString() }) { row ->
                AlertHistoryRow(row, context) { id -> alertEngine.acknowledge(id); revision++ }
            }
        }
    }
}

@Composable
private fun CategoryChip(cat: AlertCategory) {
    Surface(shape = RoundedCornerShape(10.dp), color = Color(cat.colorHex).copy(alpha = 0.15f)) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.foundation.layout.Box(Modifier.size(8.dp).clip(CircleShape).background(Color(cat.colorHex)))
            Spacer(Modifier.width(5.dp)); Text(cat.label, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, valueLabel: String, onChange: (Float) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelMedium); Text(valueLabel, style = MaterialTheme.typography.labelMedium)
        }
        Slider(value = value.coerceIn(range), onValueChange = onChange, valueRange = range)
    }
}

@Composable
private fun AlertHistoryRow(row: Map<String, String>, context: android.content.Context, onAck: (Long) -> Unit) {
    val category = runCatching { AlertCategory.valueOf(row["severity"] ?: "") }.getOrDefault(AlertCategory.NOTICE)
    val color = Color(category.colorHex)
    val ack = row["acknowledged"] == "1"
    val kind = row["category"] ?: ""
    Surface(shape = RoundedCornerShape(12.dp), color = color.copy(alpha = 0.10f)) {
        Column(Modifier.fillMaxWidth().padding(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.foundation.layout.Box(Modifier.size(8.dp).clip(CircleShape).background(color))
                    Spacer(Modifier.width(6.dp))
                    Text(kind.ifBlank { category.label }, style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(row["ts"]?.toLongOrNull()?.let { Formatters.formatDateTime(it) } ?: "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(row["title"] ?: "", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
            Text(row["body"] ?: "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // distinguish a real device warning from a prediction or recommendation
            val origin = runCatching { AlertOrigin.valueOf(row["origin"] ?: "REAL_DEVICE_WARNING") }.getOrDefault(AlertOrigin.REAL_DEVICE_WARNING)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(origin.label, style = MaterialTheme.typography.labelSmall, color = when (origin) {
                    AlertOrigin.REAL_DEVICE_WARNING -> color
                    AlertOrigin.PREDICTION -> MaterialTheme.colorScheme.tertiary
                    AlertOrigin.RECOMMENDATION -> MaterialTheme.colorScheme.onSurfaceVariant
                })
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(if (ack) "Acknowledged" else "Unacknowledged", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!ack) TextButton(onClick = { onAck(row["id"]?.toLongOrNull() ?: 0L) }) { Text("Acknowledge") }
            }
            // deep link to relevant device settings
            val deepLink = row["deep_link"]?.takeIf { it.isNotBlank() }?.let { runCatching { SystemActionType.valueOf(it) }.getOrNull() } ?: inferDeepLink(kind)
            if (deepLink != null) {
                TextButton(onClick = { SystemActionsHelper.openSystemAction(context, deepLink) }) { Text("Open settings") }
            }
        }
    }
}

private fun inferDeepLink(kindLabel: String): SystemActionType? = when {
    kindLabel.contains("Network switched") || kindLabel.contains("Network", true) -> SystemActionType.WIFI_SETTINGS
    kindLabel.contains("data", true) -> SystemActionType.MOBILE_DATA_SETTINGS
    kindLabel.contains("Battery", true) || kindLabel.contains("Charg", true) || kindLabel.contains("thermal", true) || kindLabel.contains("heating", true) || kindLabel.contains("drain", true) -> SystemActionType.BATTERY_SAVER_SETTINGS
    else -> null
}

private fun fmt1(v: Float) = String.format(java.util.Locale.US, "%.1f", v)
private fun timeLabel(minuteOfDay: Int): String = "%02d:%02d".format(java.util.Locale.US, minuteOfDay / 60, minuteOfDay % 60)
