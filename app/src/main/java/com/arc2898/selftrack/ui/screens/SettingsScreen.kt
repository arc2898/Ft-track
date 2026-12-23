package com.arc2898.selftrack.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Security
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
import androidx.compose.ui.unit.dp
import com.arc2898.selftrack.model.AccentPreset
import com.arc2898.selftrack.model.SelfTrackSettings
import com.arc2898.selftrack.model.TelemetryUiState
import com.arc2898.selftrack.model.ThemeMode
import com.arc2898.selftrack.ui.components.TelemetryCard
import com.arc2898.selftrack.ui.theme.LocalSignalColors
import com.arc2898.selftrack.ui.theme.SelfTrackColors
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    state: TelemetryUiState,
    contentPadding: PaddingValues,
    onToggleMonitoring: (Boolean) -> Unit,
    onUpdateSettings: ((SelfTrackSettings) -> SelfTrackSettings) -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
    onOpenTerms: () -> Unit,
    onExportReport: () -> Unit,
    onClearAllData: () -> Unit
) {
    val settings = state.settings
    val accent = LocalSignalColors.current.goodSignal
    var showClearDialog by remember { mutableStateOf(false) }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Clear local telemetry?") },
            text = {
                Text("This permanently removes saved samples, battery sessions, network totals and daily device statistics from this device.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onClearAllData()
                        showClearDialog = false
                    }
                ) {
                    Text("Clear data", color = SelfTrackColors.HotCoral)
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
            bottom = contentPadding.calculateBottomPadding() + 24.dp
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Appearance, alerts and privacy controls",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        item {
            SettingsSection(title = "Appearance", icon = Icons.Rounded.Palette) {
                Text("Theme", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.height(8.dp))
                SegmentedControlRow(
                    values = ThemeMode.entries,
                    selected = settings.themeMode,
                    label = { it.label },
                    onSelect = { selected -> onUpdateSettings { it.copy(themeMode = selected) } }
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text("Accent colour", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    AccentPreset.entries.forEach { preset ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onUpdateSettings { it.copy(accentPreset = preset) } }
                                .padding(horizontal = 3.dp, vertical = 4.dp)
                        ) {
                            Surface(
                                modifier = Modifier.size(30.dp),
                                shape = CircleShape,
                                color = Color(preset.hex),
                                border = if (settings.accentPreset == preset) {
                                    BorderStroke(3.dp, MaterialTheme.colorScheme.onSurface)
                                } else {
                                    BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                }
                            ) {}
                            Spacer(modifier = Modifier.height(5.dp))
                            Text(
                                text = preset.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (settings.accentPreset == preset) accent
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        item {
            SettingsSection(title = "Monitoring", icon = Icons.Rounded.Speed) {
                SettingSwitchRow(
                    title = "Background monitoring",
                    subtitle = "Sample battery and network while the foreground service is running",
                    checked = state.isMonitoring,
                    onCheckedChange = onToggleMonitoring
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.outlineVariant)
                SettingSwitchRow(
                    title = "Start after reboot",
                    subtitle = "Restart monitoring after the device finishes booting",
                    checked = settings.startOnBoot,
                    onCheckedChange = { value -> onUpdateSettings { it.copy(startOnBoot = value) } }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.outlineVariant)
                NavigationSettingRow(
                    icon = Icons.Rounded.Security,
                    title = "Device permissions",
                    subtitle = "Usage Access, location, phone state and notifications",
                    onClick = onOpenPermissions
                )
            }
        }

        item {
            SettingsSection(title = "Battery reminders", icon = Icons.Rounded.Notifications) {
                SettingSwitchRow(
                    title = "Charge target reminder",
                    subtitle = "Notify when charging reaches the selected level",
                    checked = settings.chargeTargetAlertEnabled,
                    onCheckedChange = { value -> onUpdateSettings { it.copy(chargeTargetAlertEnabled = value) } }
                )
                if (settings.chargeTargetAlertEnabled) {
                    SliderSetting(
                        label = "Charge target",
                        valueLabel = "${settings.chargeTargetPercent}%",
                        value = settings.chargeTargetPercent.toFloat(),
                        range = 60f..100f,
                        steps = 7,
                        onChange = { value -> onUpdateSettings { it.copy(chargeTargetPercent = value.roundToInt()) } }
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.outlineVariant)
                SettingSwitchRow(
                    title = "Temperature warning",
                    subtitle = "Notify when battery temperature exceeds the threshold",
                    checked = settings.overheatAlertEnabled,
                    onCheckedChange = { value -> onUpdateSettings { it.copy(overheatAlertEnabled = value) } }
                )
                if (settings.overheatAlertEnabled) {
                    SliderSetting(
                        label = "Temperature threshold",
                        valueLabel = "${settings.overheatTempC.toInt()}°C",
                        value = settings.overheatTempC,
                        range = 35f..50f,
                        steps = 14,
                        onChange = { value -> onUpdateSettings { it.copy(overheatTempC = value.roundToInt().toFloat()) } }
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.outlineVariant)
                SettingSwitchRow(
                    title = "Low battery warning",
                    subtitle = "Notify when the battery falls below the threshold",
                    checked = settings.lowBatteryAlertEnabled,
                    onCheckedChange = { value -> onUpdateSettings { it.copy(lowBatteryAlertEnabled = value) } }
                )
                if (settings.lowBatteryAlertEnabled) {
                    SliderSetting(
                        label = "Low battery threshold",
                        valueLabel = "${settings.lowBatteryPercent}%",
                        value = settings.lowBatteryPercent.toFloat(),
                        range = 5f..35f,
                        steps = 29,
                        onChange = { value -> onUpdateSettings { it.copy(lowBatteryPercent = value.roundToInt()) } }
                    )
                }
                Text(
                    text = "Reminders are advisory. FT-track cannot control the phone's charging hardware.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            SettingsSection(title = "Notification details", icon = Icons.Rounded.Notifications) {
                SettingSwitchRow(
                    title = "Show live speed",
                    subtitle = "Include combined network speed in the ongoing notification",
                    checked = settings.showSpeedInNotification,
                    onCheckedChange = { value -> onUpdateSettings { it.copy(showSpeedInNotification = value) } }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                SettingSwitchRow(
                    title = "Show battery temperature",
                    subtitle = "Include the current battery temperature",
                    checked = settings.notifyShowTemp,
                    onCheckedChange = { value -> onUpdateSettings { it.copy(notifyShowTemp = value) } }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                SettingSwitchRow(
                    title = "Show storage",
                    subtitle = "Include free internal storage percentage",
                    checked = settings.notifyShowStorage,
                    onCheckedChange = { value -> onUpdateSettings { it.copy(notifyShowStorage = value) } }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                SettingSwitchRow(
                    title = "Show data used today",
                    subtitle = "Include Wi-Fi and cellular totals",
                    checked = settings.notifyShowDataToday,
                    onCheckedChange = { value -> onUpdateSettings { it.copy(notifyShowDataToday = value) } }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                SettingSwitchRow(
                    title = "Show radio type",
                    subtitle = "Include cellular generation when connected",
                    checked = settings.notifyShowRadioType,
                    onCheckedChange = { value -> onUpdateSettings { it.copy(notifyShowRadioType = value) } }
                )
            }
        }

        item {
            SettingsSection(title = "About & legal", icon = Icons.Rounded.Info) {
                NavigationSettingRow(
                    icon = Icons.Rounded.Info,
                    title = "About FT-track",
                    subtitle = "Version and open-source information",
                    onClick = onOpenAbout
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                NavigationSettingRow(
                    icon = Icons.Rounded.PrivacyTip,
                    title = "Privacy policy",
                    subtitle = "Local storage and Android permissions",
                    onClick = onOpenPrivacyPolicy
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                NavigationSettingRow(
                    icon = Icons.Rounded.Security,
                    title = "Terms & conditions",
                    subtitle = "Software terms and limitations",
                    onClick = onOpenTerms
                )
            }
        }

        item {
            SettingsSection(title = "Your data", icon = Icons.Rounded.DeleteForever) {
                Text(
                    text = "Telemetry stays in this app's private storage. Android backup is disabled.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilledTonalButton(onClick = onExportReport, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.IosShare, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Export")
                    }
                    FilledTonalButton(
                        onClick = { showClearDialog = true },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = SelfTrackColors.HotCoral.copy(alpha = 0.12f),
                            contentColor = SelfTrackColors.HotCoral
                        )
                    ) {
                        Icon(Icons.Rounded.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Clear data")
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSection(
    title: String,
    icon: ImageVector,
    content: @Composable ColumnScope.() -> Unit
) {
    TelemetryCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(modifier = Modifier.width(8.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        Spacer(modifier = Modifier.height(12.dp))
        content()
    }
}

@Composable
private fun <T> SegmentedControlRow(
    values: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        values.forEach { option ->
            val isSelected = option == selected
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onSelect(option) },
                shape = RoundedCornerShape(12.dp),
                color = if (isSelected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surfaceVariant
            ) {
                Text(
                    text = label(option),
                    modifier = Modifier.padding(vertical = 9.dp, horizontal = 3.dp),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSelected) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun SliderSetting(
    label: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onChange: (Float) -> Unit
) {
    Column(modifier = Modifier.padding(top = 4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(valueLabel, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            steps = steps
        )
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
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(
                subtitle,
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
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
