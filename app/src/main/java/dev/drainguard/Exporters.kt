package dev.drainguard

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.widget.Toast
import androidx.core.content.FileProvider
import dev.drainguard.data.BatterySample
import java.io.File

object Exporters {
    fun historyCsv(context: Context, samples: List<BatterySample>) {
        val file = File(context.cacheDir, "drainly-history.csv")
        file.bufferedWriter().use { writer ->
            writer.appendLine("timestamp,level_percent,charge_mah,charging,temperature_c")
            samples.forEach { sample ->
                writer.appendLine("${sample.timestamp},${sample.level},${sample.chargeCounterMah ?: ""},${sample.charging},${sample.temperatureTenthsC / 10.0}")
            }
        }
        share(context, file, "text/csv", "Drainly history export")
    }

    fun configuration(context: Context, content: String) {
        val file = File(context.cacheDir, "drainly-settings.json")
        file.writeText(content)
        share(context, file, "application/json", "Drainly settings export")
    }

    fun diagnosticReport(context: Context, content: String) {
        val file = File(context.cacheDir, "drainly-diagnostics.txt")
        file.writeText(content)
        share(context, file, "text/plain", "Drainly diagnostics")
    }

    fun chartPng(context: Context, samples: List<BatterySample>) {
        if (samples.size < 2) {
            Toast.makeText(context, "At least two samples are needed to export the chart", Toast.LENGTH_LONG).show()
            return
        }
        val width = 1440
        val height = 800
        val left = 120f
        val top = 64f
        val right = 56f
        val bottom = 96f
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(70, 70, 70); strokeWidth = 1f }
        val drain = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(114, 230, 185); strokeWidth = 2f; strokeCap = Paint.Cap.ROUND }
        val charging = Paint(drain).apply { color = android.graphics.Color.rgb(181, 241, 210) }
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.LTGRAY; textSize = 28f }
        val minLevel = (samples.minOf { it.level } - 1).coerceAtLeast(0)
        val maxLevel = (samples.maxOf { it.level } + 1).coerceAtMost(100)
        val levelRange = (maxLevel - minLevel).coerceAtLeast(1)
        val start = samples.first().timestamp
        val span = (samples.last().timestamp - start).coerceAtLeast(1L)
        val graphHeight = height - top - bottom
        fun x(sample: BatterySample) = left + (sample.timestamp - start).toFloat() / span * (width - left - right)
        fun y(sample: BatterySample) = top + (maxLevel - sample.level).toFloat() / levelRange * graphHeight

        canvas.drawColor(android.graphics.Color.BLACK)
        listOf(0f, .5f, 1f).forEach { fraction -> canvas.drawLine(left, top + graphHeight * fraction, width - right, top + graphHeight * fraction, grid) }
        canvas.drawText("$maxLevel%", 16f, top + 10f, text)
        canvas.drawText("$minLevel%", 16f, height - bottom + 10f, text)
        samples.zipWithNext().forEach { (first, second) -> canvas.drawLine(x(first), y(first), x(second), y(second), if (first.charging) charging else drain) }
        canvas.drawText(timeLabel(samples.first().timestamp).replace("\n", " "), left, height - 34f, text)
        val endLabel = timeLabel(samples.last().timestamp).replace("\n", " ")
        canvas.drawText(endLabel, width - right - text.measureText(endLabel), height - 34f, text)

        val file = File(context.cacheDir, "drainly-chart.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        share(context, file, "image/png", "Drainly chart")
    }

    private fun share(context: Context, file: File, mimeType: String, chooserTitle: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }, chooserTitle))
    }
}
