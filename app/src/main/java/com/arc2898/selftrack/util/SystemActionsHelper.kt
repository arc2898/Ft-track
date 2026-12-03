package com.arc2898.selftrack.util

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import com.arc2898.selftrack.model.SystemActionType

object SystemActionsHelper {
    @SuppressLint("BatteryLife")
    fun intentFor(context: Context, type: SystemActionType): Intent? = when (type) {
        SystemActionType.BATTERY_SAVER_SETTINGS -> Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)
        SystemActionType.BATTERY_OPTIMIZATION_SETTINGS -> Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        SystemActionType.IGNORE_BATTERY_OPT -> Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}")
        )
        SystemActionType.DISPLAY_SETTINGS -> Intent(Settings.ACTION_DISPLAY_SETTINGS)
        SystemActionType.WIFI_SETTINGS -> Intent(Settings.ACTION_WIFI_SETTINGS)
        SystemActionType.MOBILE_DATA_SETTINGS -> Intent(Settings.ACTION_DATA_ROAMING_SETTINGS)
        SystemActionType.LOCATION_SETTINGS -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
        SystemActionType.USAGE_ACCESS_SETTINGS -> Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
        SystemActionType.ENABLE_CHARGE_LIMIT -> null
    }

    @SuppressLint("BatteryLife")
    fun openSystemAction(context: Context, type: SystemActionType) {
        val intent = intentFor(context, type) ?: return
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching {
            context.startActivity(intent)
        }.onFailure {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }

    fun openAppDetails(context: Context) {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }
}
