package dev.drainguard.data

data class BatterySample(
    val timestamp: Long,
    val level: Int,
    val charging: Boolean,
    val temperatureTenthsC: Int,
    /** Remaining charge reported by the fuel gauge. Null when a device does not expose it. */
    val chargeCounterMah: Long? = null,
    /** Whether the display was off when this sample was collected. */
    val screenOff: Boolean = false,
)

data class DiagnosticEvent(val timestamp: Long, val type: String, val detail: String)

data class MonitorSlot(
    val id: Long,
    val label: String,
    val minutes: Int,
    val thresholdPerHour: Double,
    val enabled: Boolean = true,
    val alertsEnabled: Boolean = true,
    val includeCharging: Boolean = false,
    val metric: SlotMetric = SlotMetric.PERCENT,
    /** Reject a measurement window that contains any screen-on sample. */
    val screenOffOnly: Boolean = false,
)

enum class SlotMetric { PERCENT, MAH }

data class AppSettings(
    val sampleIntervalMinutes: Int = 1,
    val historyRetentionDays: Int = 30,
    val globalAlertsEnabled: Boolean = true,
    val alertCooldownMinutes: Int = 30,
    /** Consecutive completed measurements above a threshold required before an alert. */
    val alertConfirmations: Int = 2,
    val alertTitleTemplate: String = "High drain: {value}",
    val alertMessageTemplate: String = "{slot}: threshold {threshold} exceeded",
)

data class RateReading(
    val slot: MonitorSlot,
    val ratePerHour: Double?,
    val elapsedMs: Long,
    val mahPerHour: Double? = null,
)
