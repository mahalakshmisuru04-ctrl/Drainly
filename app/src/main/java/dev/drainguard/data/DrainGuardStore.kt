package dev.drainguard.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

class DrainGuardStore(context: Context) : SQLiteOpenHelper(context, "drainguard.db", null, 3) {
    private val preferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE samples (timestamp INTEGER PRIMARY KEY, level INTEGER NOT NULL, charging INTEGER NOT NULL, temperature INTEGER NOT NULL, charge_mah INTEGER, screen_off INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("CREATE INDEX samples_time ON samples(timestamp)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) db.execSQL("ALTER TABLE samples ADD COLUMN charge_mah INTEGER")
        if (oldVersion < 3) db.execSQL("ALTER TABLE samples ADD COLUMN screen_off INTEGER NOT NULL DEFAULT 0")
    }

    fun add(sample: BatterySample, retentionDays: Int = 30) {
        writableDatabase.execSQL(
            "INSERT OR REPLACE INTO samples(timestamp, level, charging, temperature, charge_mah, screen_off) VALUES (?, ?, ?, ?, ?, ?)",
            arrayOf<Any?>(sample.timestamp, sample.level, if (sample.charging) 1 else 0, sample.temperatureTenthsC, sample.chargeCounterMah, if (sample.screenOff) 1 else 0),
        )
        // Keep 30 days. A one-minute cadence fits comfortably in this small local database.
        writableDatabase.execSQL("DELETE FROM samples WHERE timestamp < ?", arrayOf(sample.timestamp - retentionDays.coerceIn(1, 90) * 86_400_000L))
    }

    fun latest(): BatterySample? = oneSample("SELECT timestamp, level, charging, temperature, charge_mah, screen_off FROM samples ORDER BY timestamp DESC LIMIT 1")

    fun sampleCount(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM samples", null).use { cursor -> cursor.moveToFirst(); cursor.getInt(0) }

    fun oldestSample(): BatterySample? = oneSample("SELECT timestamp, level, charging, temperature, charge_mah, screen_off FROM samples ORDER BY timestamp ASC LIMIT 1")

    fun clearHistory() = writableDatabase.delete("samples", null, null)

    fun logEvent(type: String, detail: String, timestamp: Long = System.currentTimeMillis()) {
        val events = events().toMutableList()
        events += DiagnosticEvent(timestamp, type.take(32), detail.take(180))
        preferences.edit().putString("diagnostic_events", JSONArray().apply {
            events.takeLast(80).forEach { put(JSONObject().put("time", it.timestamp).put("type", it.type).put("detail", it.detail)) }
        }.toString()).apply()
    }

    fun events(): List<DiagnosticEvent> = runCatching {
        val array = JSONArray(preferences.getString("diagnostic_events", "[]") ?: "[]")
        List(array.length()) { index -> array.getJSONObject(index).let { DiagnosticEvent(it.getLong("time"), it.getString("type"), it.getString("detail")) } }
    }.getOrDefault(emptyList())

    fun samplesSince(from: Long): List<BatterySample> = readableDatabase.rawQuery(
        "SELECT timestamp, level, charging, temperature, charge_mah, screen_off FROM samples WHERE timestamp >= ? ORDER BY timestamp ASC",
        arrayOf(from.toString()),
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(cursor.toSample())
        }
    }

    private fun oneSample(query: String): BatterySample? = readableDatabase.rawQuery(query, null).use { cursor ->
        if (!cursor.moveToFirst()) return null
        cursor.toSample()
    }

    private fun sampleAtOrBefore(timestamp: Long): BatterySample? = readableDatabase.rawQuery(
        "SELECT timestamp, level, charging, temperature, charge_mah, screen_off FROM samples WHERE timestamp <= ? ORDER BY timestamp DESC LIMIT 1",
        arrayOf(timestamp.toString()),
    ).use { cursor -> if (cursor.moveToFirst()) cursor.toSample() else null }

    private fun android.database.Cursor.toSample() = BatterySample(
        getLong(0), getInt(1), getInt(2) == 1, getInt(3), if (isNull(4)) null else getLong(4), getInt(5) == 1,
    )

    /** Returns null when the requested window crosses charging or lacks enough samples. */
    fun rate(slot: MonitorSlot, now: Long = System.currentTimeMillis()): RateReading {
        val last = latest() ?: return RateReading(slot, null, 0)
        // Use the latest completed measurement as the end of a precise fixed-length window.
        // This keeps a 15-minute slot a 15-minute average even if the UI is opened between ticks.
        val requestedStart = last.timestamp - slot.minutes * 60_000L
        val boundary = sampleAtOrBefore(requestedStart) ?: return RateReading(slot, null, 0)
        val window = samplesSince(boundary.timestamp)
        val next = window.firstOrNull { it.timestamp >= requestedStart } ?: return RateReading(slot, null, 0)
        val fullWindow = window.filter { it.timestamp >= requestedStart }
        if (!slot.includeCharging && (boundary.charging || fullWindow.any { it.charging })) return RateReading(slot, null, 0)
        if (slot.screenOffOnly && (!boundary.screenOff || fullWindow.any { !it.screenOff })) return RateReading(slot, null, 0)
        val boundaryFraction = if (next.timestamp == boundary.timestamp) 0.0 else
            (requestedStart - boundary.timestamp).toDouble() / (next.timestamp - boundary.timestamp)
        val startLevel = boundary.level + (next.level - boundary.level) * boundaryFraction
        val startMah = if (boundary.chargeCounterMah != null && next.chargeCounterMah != null) {
            boundary.chargeCounterMah + (next.chargeCounterMah - boundary.chargeCounterMah) * boundaryFraction
        } else null
        val elapsed = slot.minutes * 60_000L
        val hourly = RateCalculator.hourlyDelta(startLevel, last.level.toDouble(), elapsed, !slot.includeCharging)
        val mah = if (startMah != null && last.chargeCounterMah != null) RateCalculator.hourlyDelta(startMah, last.chargeCounterMah.toDouble(), elapsed, false) else null
        return RateReading(slot, hourly, elapsed, mah)
    }

    fun slots(): List<MonitorSlot> {
        val raw = preferences.getString("slots", null) ?: return defaultSlots().also(::saveSlots)
        return runCatching {
            val array = JSONArray(raw)
            List(array.length()) { i -> array.getJSONObject(i).toSlot() }
        }.getOrElse { defaultSlots() }
    }

    fun saveSlots(slots: List<MonitorSlot>) {
        val array = JSONArray()
        slots.forEach { slot -> array.put(JSONObject().apply {
            put("id", slot.id); put("label", slot.label); put("minutes", slot.minutes)
            put("threshold", slot.thresholdPerHour); put("enabled", slot.enabled); put("alerts", slot.alertsEnabled); put("includeCharging", slot.includeCharging); put("metric", slot.metric.name); put("screenOffOnly", slot.screenOffOnly)
        }) }
        preferences.edit().putString("slots", array.toString()).apply()
    }

    fun themeId(): String = preferences.getString("theme", "jade") ?: "jade"

    fun saveThemeId(id: String) {
        preferences.edit().putString("theme", id).apply()
    }

    fun settings(): AppSettings = runCatching { parseSettings(JSONObject(preferences.getString("app_settings", "{}") ?: "{}")) }.getOrDefault(AppSettings())

    private fun parseSettings(json: JSONObject): AppSettings {
        val rawTitle = json.optString("alertTitle", "High drain: {value}")
        val rawMessage = json.optString("alertMessage", "{slot}: threshold {threshold} exceeded")
        val title = if (rawTitle.contains("Высокий") || rawTitle.isBlank()) "High drain: {value}" else rawTitle
        val message = if (rawMessage.contains("порог") || rawMessage.isBlank()) "{slot}: threshold {threshold} exceeded" else rawMessage
        return AppSettings(
            sampleIntervalMinutes = json.optInt("interval", 1).coerceIn(1, 60),
            historyRetentionDays = json.optInt("retention", 30).coerceIn(1, 90),
            globalAlertsEnabled = json.optBoolean("globalAlerts", true),
            alertCooldownMinutes = json.optInt("cooldown", 30).coerceIn(5, 240),
            alertConfirmations = json.optInt("confirmations", 2).coerceIn(1, 5),
            alertTitleTemplate = title,
            alertMessageTemplate = message,
        )
    }

    fun saveSettings(settings: AppSettings) {
        preferences.edit().putString("app_settings", JSONObject().apply {
            put("interval", settings.sampleIntervalMinutes); put("retention", settings.historyRetentionDays)
            put("globalAlerts", settings.globalAlertsEnabled); put("cooldown", settings.alertCooldownMinutes); put("confirmations", settings.alertConfirmations)
            put("alertTitle", settings.alertTitleTemplate); put("alertMessage", settings.alertMessageTemplate)
        }.toString()).apply()
    }

    /** Requires a stable breach instead of reacting to a one-sample battery-percentage jump. */
    fun alertAllowed(slot: MonitorSlot, breached: Boolean, confirmations: Int, now: Long, cooldownMinutes: Int = 30): Boolean {
        val key = "alert_${slot.id}"
        val countKey = "${key}_count"
        if (!breached) {
            preferences.edit().remove(countKey).apply()
            return false
        }
        val count = (preferences.getInt(countKey, 0) + 1).coerceAtMost(confirmations.coerceIn(1, 5))
        preferences.edit().putInt(countKey, count).apply()
        if (count < confirmations.coerceIn(1, 5)) return false
        val previous = preferences.getLong(key, 0)
        if (now - previous < cooldownMinutes.coerceIn(5, 240) * 60_000L) return false
        preferences.edit().putLong(key, now).apply()
        return true
    }

    fun setMonitoringRequested(requested: Boolean) { preferences.edit().putBoolean("monitoring_requested", requested).apply() }
    fun monitoringRequested(): Boolean = preferences.getBoolean("monitoring_requested", false)

    fun exportConfiguration(): String = JSONObject().apply {
        put("format", "Drainly configuration")
        put("version", 1)
        put("theme", themeId())
        put("settings", JSONObject(preferences.getString("app_settings", "{}") ?: "{}"))
        put("slots", JSONArray(preferences.getString("slots", "[]") ?: "[]"))
    }.toString(2)

    /** Imports settings and slots only. History and alert cooldowns intentionally stay on this device. */
    fun importConfiguration(raw: String): Boolean = runCatching {
        val backup = JSONObject(raw)
        require(backup.optString("format") == "Drainly configuration")
        val slots = backup.getJSONArray("slots")
        List(slots.length()) { index -> slots.getJSONObject(index).toSlot() }
        val importedSettings = parseSettings(backup.getJSONObject("settings"))
        saveSlots(List(slots.length()) { index -> slots.getJSONObject(index).toSlot() })
        saveSettings(importedSettings)
        saveThemeId(backup.optString("theme", "jade"))
        true
    }.getOrDefault(false)

    private fun JSONObject.toSlot() = MonitorSlot(
        getLong("id"), getString("label"), getInt("minutes"), getDouble("threshold"), optBoolean("enabled", true), optBoolean("alerts", true), optBoolean("includeCharging", false),
        runCatching { SlotMetric.valueOf(optString("metric", SlotMetric.PERCENT.name)) }.getOrDefault(SlotMetric.PERCENT),
        optBoolean("screenOffOnly", false),
    )
    private fun defaultSlots() = listOf(
        MonitorSlot(60, "Last hour", 60, 5.0),
        MonitorSlot(120, "Last 2 hours", 120, 5.0),
        MonitorSlot(600, "Last 10 hours", 600, 5.0),
    )
}
