package dev.drainguard

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.BatteryManager
import android.os.PowerManager
import androidx.core.app.NotificationCompat

data class DeviceBatteryInfo(
    val level: Int,
    val charging: Boolean,
    val temperatureTenthsC: Int,
    val voltageMv: Int,
    val currentUa: Int?,
    val chargeCounterMah: Long?,
)

fun deviceBatteryInfo(context: Context): DeviceBatteryInfo? {
    val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
    val manager = context.getSystemService(BatteryManager::class.java)
    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
    if (level < 0 || scale <= 0) return null
    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
    val current = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW).takeIf { it != 0 && it != Int.MIN_VALUE }
    val charge = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER).takeIf { it > 0 }?.div(1000L)
    return DeviceBatteryInfo(
        level = (level * 100f / scale).toInt(),
        charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL,
        temperatureTenthsC = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0),
        voltageMv = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0),
        currentUa = current,
        chargeCounterMah = charge,
    )
}

fun isPowerSaveMode(context: Context): Boolean = context.getSystemService(PowerManager::class.java).isPowerSaveMode
fun isDeviceIdleMode(context: Context): Boolean = context.getSystemService(PowerManager::class.java).isDeviceIdleMode

fun postDiagnosticNotification(context: Context) {
    val manager = context.getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(NotificationChannel("diagnostics", "Drainly diagnostics", NotificationManager.IMPORTANCE_DEFAULT))
    manager.notify(9_001, NotificationCompat.Builder(context, "diagnostics")
        .setSmallIcon(R.drawable.ic_stat_drainguard)
        .setContentTitle("Drainly")
        .setContentText("Test notification: alerts are available.")
        .setAutoCancel(true)
        .build())
}
