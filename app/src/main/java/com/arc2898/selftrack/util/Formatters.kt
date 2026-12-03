package com.arc2898.selftrack.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

object Formatters {
    private val dayFormatter = ThreadLocal.withInitial {
        SimpleDateFormat("yyyy-MM-dd", Locale.US)
    }
    private val timeFormatter = ThreadLocal.withInitial {
        SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    }
    private val shortTimeFormatter = ThreadLocal.withInitial {
        SimpleDateFormat("HH:mm", Locale.getDefault())
    }
    private val dateTimeFormatter = ThreadLocal.withInitial {
        SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
    }

    fun dayKey(timestampMs: Long = System.currentTimeMillis()): String {
        return dayFormatter.get()?.format(Date(timestampMs)) ?: "1970-01-01"
    }

    fun formatTimeSec(timestampMs: Long): String {
        return timeFormatter.get()?.format(Date(timestampMs)) ?: ""
    }

    fun formatShortTime(timestampMs: Long): String {
        return shortTimeFormatter.get()?.format(Date(timestampMs)) ?: ""
    }

    fun formatDateTime(timestampMs: Long): String {
        return dateTimeFormatter.get()?.format(Date(timestampMs)) ?: ""
    }

    fun formatBytes(bytes: Long): String {
        val b = bytes.coerceAtLeast(0L)
        return when {
            b < 1024L -> "$b B"
            b < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", b / 1024.0)
            b < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f MB", b / (1024.0 * 1024.0))
            else -> String.format(Locale.US, "%.2f GB", b / (1024.0 * 1024.0 * 1024.0))
        }
    }

    fun formatSpeed(bytesPerSec: Long): String {
        val b = bytesPerSec.coerceAtLeast(0L)
        return when {
            b < 1024L -> "$b B/s"
            b < 1024L * 1024L -> String.format(Locale.US, "%.1f KB/s", b / 1024.0)
            else -> String.format(Locale.US, "%.2f MB/s", b / (1024.0 * 1024.0))
        }
    }

    fun formatDuration(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val days = totalSec / 86400L
        val hours = (totalSec % 86400L) / 3600L
        val minutes = (totalSec % 3600L) / 60L
        val seconds = totalSec % 60L
        return when {
            days > 0 -> "${days}d ${hours}h"
            hours > 0 -> "${hours}h ${minutes}m"
            minutes > 0 -> "${minutes}m ${seconds}s"
            else -> "${seconds}s"
        }
    }

    fun formatDurationCompact(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSec / 3600L
        val minutes = (totalSec % 3600L) / 60L
        val seconds = totalSec % 60L
        return when {
            hours > 0 -> "${hours}h ${minutes}m"
            minutes > 0 -> "${minutes}m"
            else -> "${seconds}s"
        }
    }

    fun formatCurrentMa(currentMa: Float): String {
        val sign = if (currentMa > 5f) "+" else if (currentMa < -5f) "-" else ""
        return "$sign${abs(currentMa).toInt()} mA"
    }

    fun formatPowerWatts(watts: Float): String {
        return String.format(Locale.US, "%.1f W", abs(watts))
    }

    fun formatTempC(tempC: Float): String {
        return String.format(Locale.US, "%.1f°C", tempC)
    }
}
