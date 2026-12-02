package dev.drainguard

import android.app.ActivityManager
import android.content.Context
import android.os.PowerManager
import dev.drainguard.data.SlotMetric
import dev.drainguard.monitor.BatteryMonitorService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun formatPercentPerHour(value: Double) = String.format(Locale.US, "%.1f%%/h", value)
fun formatMahPerHour(value: Double) = String.format(Locale.US, "%.0f mAh/h", value)
fun formatValue(value: Double, metric: SlotMetric) = if (metric == SlotMetric.PERCENT) formatPercentPerHour(value) else formatMahPerHour(value)

fun durationLabel(minutes: Int) = when {
    minutes < 60 -> "$minutes min"
    minutes % 60 == 0 -> "${minutes / 60} h"
    else -> "${minutes / 60} h ${minutes % 60} min"
}

fun timeLabel(timestamp: Long) = SimpleDateFormat("dd.MM\nHH:mm", Locale.getDefault()).format(Date(timestamp))

@Suppress("DEPRECATION")
fun isServiceRunning(context: Context): Boolean =
    (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager)
        .getRunningServices(Int.MAX_VALUE)
        .any { it.service.className == BatteryMonitorService::class.java.name }

fun isBatteryOptimizationIgnored(context: Context): Boolean =
    context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
