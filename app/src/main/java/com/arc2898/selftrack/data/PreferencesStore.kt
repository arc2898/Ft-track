package com.arc2898.selftrack.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.arc2898.selftrack.model.AccentPreset
import com.arc2898.selftrack.model.SelfTrackSettings
import com.arc2898.selftrack.model.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class PreferencesStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("self_track_prefs", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<SelfTrackSettings> = _settings.asStateFlow()

    private fun loadSettings(): SelfTrackSettings {
        val themeName = prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.name) ?: ThemeMode.SYSTEM.name
        val accentName = prefs.getString(KEY_ACCENT_PRESET, AccentPreset.OCEAN.name) ?: AccentPreset.OCEAN.name
        val themeMode = runCatching { ThemeMode.valueOf(themeName) }.getOrDefault(ThemeMode.SYSTEM)
        val accentPreset = runCatching { AccentPreset.valueOf(accentName) }.getOrDefault(AccentPreset.OCEAN)

        return SelfTrackSettings(
            monitoringEnabled = prefs.getBoolean(KEY_MONITORING_ENABLED, true),
            startOnBoot = prefs.getBoolean(KEY_START_ON_BOOT, true),
            showSpeedInNotification = prefs.getBoolean(KEY_SHOW_SPEED_NOTIF, true),
            notifyShowTemp = prefs.getBoolean(KEY_NOTIFY_SHOW_TEMP, true),
            notifyShowStorage = prefs.getBoolean(KEY_NOTIFY_SHOW_STORAGE, true),
            notifyShowDataToday = prefs.getBoolean(KEY_NOTIFY_SHOW_DATA_TODAY, true),
            notifyShowRadioType = prefs.getBoolean(KEY_NOTIFY_SHOW_RADIO_TYPE, true),
            chargeTargetAlertEnabled = prefs.getBoolean(KEY_CHARGE_TARGET_ENABLED, true),
            chargeTargetPercent = prefs.getInt(KEY_CHARGE_TARGET_PERCENT, 85).coerceIn(60, 100),
            overheatAlertEnabled = prefs.getBoolean(KEY_OVERHEAT_ENABLED, true),
            overheatTempC = prefs.getFloat(KEY_OVERHEAT_TEMP, 41f).coerceIn(35f, 50f),
            lowBatteryAlertEnabled = prefs.getBoolean(KEY_LOW_BATTERY_ENABLED, true),
            lowBatteryPercent = prefs.getInt(KEY_LOW_BATTERY_PERCENT, 15).coerceIn(5, 35),
            designBatteryMah = prefs.getInt(KEY_DESIGN_BATTERY_MAH, 4500).coerceIn(1800, 15000),
            themeMode = themeMode,
            accentPreset = accentPreset
        )
    }

    @Synchronized
    fun update(transform: (SelfTrackSettings) -> SelfTrackSettings) {
        val candidate = transform(_settings.value)
        val updated = candidate.copy(
            chargeTargetPercent = candidate.chargeTargetPercent.coerceIn(60, 100),
            overheatTempC = candidate.overheatTempC.coerceIn(35f, 50f),
            lowBatteryPercent = candidate.lowBatteryPercent.coerceIn(5, 35),
            designBatteryMah = candidate.designBatteryMah.coerceIn(1800, 15000)
        )
        prefs.edit {
            putBoolean(KEY_MONITORING_ENABLED, updated.monitoringEnabled)
            putBoolean(KEY_START_ON_BOOT, updated.startOnBoot)
            putBoolean(KEY_SHOW_SPEED_NOTIF, updated.showSpeedInNotification)
            putBoolean(KEY_NOTIFY_SHOW_TEMP, updated.notifyShowTemp)
            putBoolean(KEY_NOTIFY_SHOW_STORAGE, updated.notifyShowStorage)
            putBoolean(KEY_NOTIFY_SHOW_DATA_TODAY, updated.notifyShowDataToday)
            putBoolean(KEY_NOTIFY_SHOW_RADIO_TYPE, updated.notifyShowRadioType)
            putBoolean(KEY_CHARGE_TARGET_ENABLED, updated.chargeTargetAlertEnabled)
            putInt(KEY_CHARGE_TARGET_PERCENT, updated.chargeTargetPercent)
            putBoolean(KEY_OVERHEAT_ENABLED, updated.overheatAlertEnabled)
            putFloat(KEY_OVERHEAT_TEMP, updated.overheatTempC)
            putBoolean(KEY_LOW_BATTERY_ENABLED, updated.lowBatteryAlertEnabled)
            putInt(KEY_LOW_BATTERY_PERCENT, updated.lowBatteryPercent)
            putInt(KEY_DESIGN_BATTERY_MAH, updated.designBatteryMah)
            putString(KEY_THEME_MODE, updated.themeMode.name)
            putString(KEY_ACCENT_PRESET, updated.accentPreset.name)
        }
        _settings.value = updated
    }

    companion object {
        private const val KEY_MONITORING_ENABLED = "monitoring_enabled"
        private const val KEY_START_ON_BOOT = "start_on_boot"
        private const val KEY_SHOW_SPEED_NOTIF = "show_speed_notif"
        private const val KEY_NOTIFY_SHOW_TEMP = "notify_show_temp"
        private const val KEY_NOTIFY_SHOW_STORAGE = "notify_show_storage"
        private const val KEY_NOTIFY_SHOW_DATA_TODAY = "notify_show_data_today"
        private const val KEY_NOTIFY_SHOW_RADIO_TYPE = "notify_show_radio_type"
        private const val KEY_CHARGE_TARGET_ENABLED = "charge_target_enabled"
        private const val KEY_CHARGE_TARGET_PERCENT = "charge_target_percent"
        private const val KEY_OVERHEAT_ENABLED = "overheat_enabled"
        private const val KEY_OVERHEAT_TEMP = "overheat_temp"
        private const val KEY_LOW_BATTERY_ENABLED = "low_battery_enabled"
        private const val KEY_LOW_BATTERY_PERCENT = "low_battery_percent"
        private const val KEY_DESIGN_BATTERY_MAH = "design_battery_mah"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_ACCENT_PRESET = "accent_preset"
    }
}
