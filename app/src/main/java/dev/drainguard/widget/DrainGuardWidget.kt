package dev.drainguard.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import dev.drainguard.MainActivity
import dev.drainguard.R
import dev.drainguard.data.RateReading
import dev.drainguard.data.SlotMetric

class DrainGuardWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        update(context, ids, "Open Drainly", emptyList())
    }
    companion object {
        fun updateAll(context: Context, summary: String, readings: List<RateReading>) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, DrainGuardWidget::class.java))
            update(context, ids, summary, readings)
        }
        private fun update(context: Context, ids: IntArray, summary: String, readings: List<RateReading>) {
            val primary = readings.firstOrNull { if (it.slot.metric == SlotMetric.PERCENT) it.ratePerHour != null else it.mahPerHour != null }
            val rate = primary?.let { if (it.slot.metric == SlotMetric.PERCENT) String.format(java.util.Locale.US, "%.1f%%/h", it.ratePerHour) else String.format(java.util.Locale.US, "%.0f mAh/h", it.mahPerHour) } ?: "—"
            val alternate = primary?.let { if (it.slot.metric == SlotMetric.PERCENT) it.mahPerHour?.let { v -> String.format(java.util.Locale.US, " · %.0f mAh/h", v) } else it.ratePerHour?.let { v -> String.format(java.util.Locale.US, " · %.1f%%/h", v) } } ?: ""
            val subtitle = primary?.slot?.label?.plus(alternate) ?: summary
            ids.forEach { id ->
                val view = RemoteViews(context.packageName, R.layout.widget_drain_guard).apply {
                    setTextViewText(R.id.widget_value, rate)
                    setTextViewText(R.id.widget_subtitle, subtitle)
                    setOnClickPendingIntent(R.id.widget_value, PendingIntent.getActivity(context, id, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                }
                AppWidgetManager.getInstance(context).updateAppWidget(id, view)
            }
        }
    }
}
