package com.arc2898.selftrack.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arc2898.selftrack.model.AccentPreset
import com.arc2898.selftrack.model.SelfTrackSettings
import com.arc2898.selftrack.model.TelemetryUiState
import com.arc2898.selftrack.model.ThemeMode
import com.arc2898.selftrack.ui.components.SegmentedPillRow
import com.arc2898.selftrack.ui.components.TelemetryCard
import com.arc2898.selftrack.ui.theme.SelfTrackColors
import java.util.Locale

@Composable
fun SettingsScreen(
    state: TelemetryUiState,
    contentPadding: PaddingValues,
    onToggleMonitoring: (Boolean) -> Unit,
    onUpdateSettings: ((SelfTrackSettings) -> SelfTrackSettings) -> Unit,
    onOpenAbout: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
    onOpenTerms: () -> Unit,
    onExportReport: () -> Unit,
    onClearAllData: () -> Unit
) {
    val cfg = state.settings
    var showClearDialog by remember { mutableStateOf(false) }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Reset Telemetry History?") },
            text = {
                Text("This clears all saved battery sessions, historical graphs, and Wi-Fi-to-Wi-Fi / SIM-to-SIM counters.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onClearAllData()
                        showClearDialog = false
                    }
                ) {
                    Text("Clear All", color = SelfTrackColors.HotCoral)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text("Cancel")
                }
            }
        )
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
        item {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "Customize theme, accent colors, 1s monitoring, alerts & legal info",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // ==================== APPEARANCE (DARK MODE & ACCENT COLORS) ====================
        item {
            TelemetryCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Palette,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Appearance",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Theme Mode",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(8.dp))
                SegmentedPillRow(
                    options = ThemeMode.entries,
                    selected = cfg.themeMode,
                    labelProvider = { it.label },
                    onSelect = { mode -> onUpdateSettings { it.copy(themeMode = mode) } },
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "Accent Color (${cfg.accentPreset.label})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    AccentPreset.entries.forEach { preset ->
                        val isSelected = preset == cfg.accentPreset
                        val swatchColor = Color(preset.hex)
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    onUpdateSettings { it.copy(accentPreset = preset) }
                                }
                                .padding(4.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = swatchColor,
                                border = if (isSelected) {
                                    BorderStroke(3.dp, MaterialTheme.colorScheme.onSurface)
                                } else {
                                    null
                                },
                                modifier = Modifier.size(38.dp)
                            ) {
                                if (isSelected) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = preset.label,
                                            tint = Color.White,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = preset.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                color = if (isSelected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // ==================== MONITORING & TELEMETRY ====================
        item {
            TelemetryCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Speed,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Monitoring & Telemetry",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))

                SettingSwitchRow(
                    title = "Always-On 1s Background Monitor",
                    subtitle = "Continuously track battery & network every second",
                    checked = state.isMonitoring,
                    onCheckedChange = onToggleMonitoring
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)

                SettingSwitchRow(
                    title = "Auto-Start on Device Boot",
                    subtitle = "Automatically resume monitoring after restart",
                    checked = cfg.startOnBoot,
                    onCheckedChange = { enabled -> onUpdateSettings { it.copy(startOnBoot = enabled) } }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)

                SettingSwitchRow(
                    title = "Show Live Speed in Notification",
                    subtitle = "Display real-time Wi-Fi & SIM speed in status bar notification",
                    checked = cfg.showSpeedInNotification,
                    onCheckedChange = { enabled -> onUpdateSettings { it.copy(showSpeedInNotification = enabled) } }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)

                Text(
                    text = "Design Battery Capacity: ${cfg.designBatteryMah} mAh",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Used to calculate battery health retention & charge/drain rate",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = cfg.designBatteryMah.toFloat(),
                    onValueChange = { v ->
                        val rounded = ((v.toInt() + 50) / 100) * 100
                        onUpdateSettings { it.copy(designBatteryMah = rounded.coerceIn(1500, 8000)) }
                    },
                    valueRange = 2000f..7000f
                )
            }
        }

        // ==================== BATTERY PROTECTION ALERTS ====================
        item {
            TelemetryCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.BatteryAlert,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Battery Health Alerts",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))

                SettingSwitchRow(
                    title = "Smart Charge Limit Alert (${cfg.chargeTargetPercent}%)",
                    subtitle = "Alert when charging hits target % to reduce cell wear",
                    checked = cfg.chargeTargetAlertEnabled,
                    onCheckedChange = { enabled -> onUpdateSettings { it.copy(chargeTargetAlertEnabled = enabled) } }
                )
                if (cfg.chargeTargetAlertEnabled) {
                    Slider(
                        value = cfg.chargeTargetPercent.toFloat(),
                        onValueChange = { v -> onUpdateSettings { it.copy(chargeTargetPercent = v.toInt()) } },
                        valueRange = 70f..100f,
                        steps = 5
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)

                SettingSwitchRow(
                    title = "Overheat Alert (${String.format(Locale.US, "%.0f", cfg.overheatTempC)}°C)",
                    subtitle = "Warn when battery temperature enters high-wear zone",
                    checked = cfg.overheatAlertEnabled,
                    onCheckedChange = { enabled -> onUpdateSettings { it.copy(overheatAlertEnabled = enabled) } }
                )
                if (cfg.overheatAlertEnabled) {
                    Slider(
                        value = cfg.overheatTempC,
                        onValueChange = { v -> onUpdateSettings { it.copy(overheatTempC = v.toInt().toFloat()) } },
                        valueRange = 36f..46f,
                        steps = 9
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)

                SettingSwitchRow(
                    title = "Low Battery Alert (${cfg.lowBatteryPercent}%)",
                    subtitle = "Remind to plug in before deep Li-ion discharge",
                    checked = cfg.lowBatteryAlertEnabled,
                    onCheckedChange = { enabled -> onUpdateSettings { it.copy(lowBatteryAlertEnabled = enabled) } }
                )
                if (cfg.lowBatteryAlertEnabled) {
                    Slider(
                        value = cfg.lowBatteryPercent.toFloat(),
                        onValueChange = { v -> onUpdateSettings { it.copy(lowBatteryPercent = v.toInt()) } },
                        valueRange = 5f..30f,
                        steps = 4
                    )
                }
            }
        }

        // ==================== ABOUT & LEGAL PAGES ====================
        item {
            TelemetryCard {
                Text(
                    text = "About & Legal",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(6.dp))
                NavigationSettingRow(
                    icon = Icons.Rounded.Info,
                    title = "About Self Track",
                    subtitle = "Created by arc • Open Source on GitHub",
                    onClick = onOpenAbout
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                NavigationSettingRow(
                    icon = Icons.Rounded.PrivacyTip,
                    title = "Privacy Policy",
                    subtitle = "100% local telemetry, zero data collection",
                    onClick = onOpenPrivacyPolicy
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                NavigationSettingRow(
                    icon = Icons.Rounded.Gavel,
                    title = "Terms & Conditions",
                    subtitle = "Open-source license & sensor disclaimers",
                    onClick = onOpenTerms
                )
            }
        }

        // ==================== DATA MANAGEMENT ====================
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                FilledTonalButton(
                    onClick = onExportReport,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.IosShare, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Export Report")
                }

                FilledTonalButton(
                    onClick = { showClearDialog = true },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = SelfTrackColors.HotCoral.copy(alpha = 0.14f),
                        contentColor = SelfTrackColors.HotCoral
                    )
                ) {
                    Icon(Icons.Rounded.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Reset Data")
                }
            }
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun NavigationSettingRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
