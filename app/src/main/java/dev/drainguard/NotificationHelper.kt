package dev.drainguard

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import dev.drainguard.data.BatterySample
import java.util.Locale

/**
 * Helper class for managing and displaying high-importance notifications
 * related to battery drain alerts.
 */
class NotificationHelper(private val context: Context) {
    private val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    init {
        createNotificationChannel()
    }

    /**
     * Creates the necessary notification channel for Android O and above.
     * The channel is named "Drain Alerts" with high importance to ensure visibility.
     */
    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "High-priority alerts for rapid battery drain."
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    /**
     * Displays a high-importance notification for drain alerts with a battery icon.
     * Tapping the notification opens MainActivity.
     * Uses a fixed notification ID so a repeat alert updates the old one instead of stacking.
     *
     * @param title The title of the notification.
     * @param message The detailed message.
     */
    fun showDrainAlert(title: String, message: String) {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_drainguard) // Battery/shield icon
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()

        notificationManager.notify(NOTIFICATION_ID, notification)
        Log.d("NotificationHelper", "Drain alert sent: $title - $message")
    }

    companion object {
        const val CHANNEL_ID = "drain_alerts"
        const val CHANNEL_NAME = "Drain Alerts"
        const val NOTIFICATION_ID = 1001

        /**
         * Pure Kotlin function checkDrainAlert(readings, now) that:
         * 1. Takes the non-charging readings from the last 60 minutes.
         * 2. Needs at least 2 readings spanning 10 minutes or more, otherwise no alert.
         * 3. Rate (%/hour) = (first level - last level) / hours between them. Negative becomes 0.
         * 4. If rate >= 10 %/hour, return an alert with this message:
         *    "Battery is draining {rate}%/hour over the last hour. Now at {level}%."
         */
        fun checkDrainAlert(readings: List<BatterySample>, now: Long): String? {
            val oneHourAgo = now - 60 * 60_000L
            val validReadings = readings.filter { it.timestamp >= oneHourAgo && !it.charging }
                .sortedBy { it.timestamp }

            if (validReadings.size < 2) return null

            val first = validReadings.first()
            val last = validReadings.last()
            val spanMs = last.timestamp - first.timestamp

            if (spanMs < 10 * 60_000L) return null

            val hours = spanMs.toDouble() / 3_600_000.0
            if (hours <= 0.0) return null

            val drop = (first.level - last.level).toDouble()
            val rate = (drop / hours).coerceAtLeast(0.0)

            if (rate >= 10.0) {
                val formattedRate = String.format(Locale.US, "%.1f", rate)
                return "Battery is draining $formattedRate%/hour over the last hour. Now at ${last.level}%."
            }

            return null
        }

        /**
         * Cooldown: do not alert again within 2 hours. Save the last-alert time in SharedPreferences.
         * Check and update it in one guarded function so two callers cannot fire the same alert twice.
         */
        @Synchronized
        fun checkAndTriggerCooldown(context: Context, now: Long, cooldownMs: Long = 2 * 60 * 60_000L): Boolean {
            val prefs = context.getSharedPreferences("drain_alert_prefs", Context.MODE_PRIVATE)
            val lastAlert = prefs.getLong("last_alert_time", 0L)
            if (now - lastAlert < cooldownMs) {
                return false
            }
            prefs.edit().putLong("last_alert_time", now).apply()
            return true
        }
    }
}
