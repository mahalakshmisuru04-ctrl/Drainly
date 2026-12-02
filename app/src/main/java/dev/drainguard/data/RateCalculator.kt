package dev.drainguard.data

/** Pure calculation core, kept free of Android so every rate rule is testable. */
object RateCalculator {
    fun hourlyDelta(first: Double, last: Double, elapsedMs: Long, clampToDrain: Boolean): Double? {
        if (elapsedMs <= 0L) return null
        val value = (first - last) * 3_600_000.0 / elapsedMs
        return if (clampToDrain) value.coerceAtLeast(0.0) else value
    }

    fun hourlyDelta(first: Long, last: Long, elapsedMs: Long, clampToDrain: Boolean): Double? {
        return hourlyDelta(first.toDouble(), last.toDouble(), elapsedMs, clampToDrain)
    }
}
