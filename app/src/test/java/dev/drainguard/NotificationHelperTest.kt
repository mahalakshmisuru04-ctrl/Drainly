package dev.drainguard

import dev.drainguard.data.BatterySample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class NotificationHelperTest {

    @Test
    fun `empty list returns null`() {
        assertNull(NotificationHelper.checkDrainAlert(emptyList(), System.currentTimeMillis()))
    }

    @Test
    fun `not enough data returns null`() {
        val now = System.currentTimeMillis()
        val samples = listOf(
            BatterySample(timestamp = now - 30 * 60_000L, level = 80, charging = false, temperatureTenthsC = 250)
        )
        assertNull(NotificationHelper.checkDrainAlert(samples, now))
    }

    @Test
    fun `span less than 10 minutes returns null`() {
        val now = System.currentTimeMillis()
        val samples = listOf(
            BatterySample(timestamp = now - 5 * 60_000L, level = 80, charging = false, temperatureTenthsC = 250),
            BatterySample(timestamp = now, level = 78, charging = false, temperatureTenthsC = 250)
        )
        assertNull(NotificationHelper.checkDrainAlert(samples, now))
    }

    @Test
    fun `charging readings ignored returns null`() {
        val now = System.currentTimeMillis()
        val samples = listOf(
            BatterySample(timestamp = now - 30 * 60_000L, level = 70, charging = true, temperatureTenthsC = 250),
            BatterySample(timestamp = now, level = 80, charging = true, temperatureTenthsC = 250)
        )
        assertNull(NotificationHelper.checkDrainAlert(samples, now))
    }

    @Test
    fun `negative drop or gain returns null`() {
        val now = System.currentTimeMillis()
        val samples = listOf(
            BatterySample(timestamp = now - 60 * 60_000L, level = 70, charging = false, temperatureTenthsC = 250),
            BatterySample(timestamp = now, level = 80, charging = false, temperatureTenthsC = 250)
        )
        assertNull(NotificationHelper.checkDrainAlert(samples, now))
    }

    @Test
    fun `below threshold returns null`() {
        val now = System.currentTimeMillis()
        // 5% drop over 60 minutes = 5%/hour (< 10%/hour threshold)
        val samples = listOf(
            BatterySample(timestamp = now - 60 * 60_000L, level = 80, charging = false, temperatureTenthsC = 250),
            BatterySample(timestamp = now, level = 75, charging = false, temperatureTenthsC = 250)
        )
        assertNull(NotificationHelper.checkDrainAlert(samples, now))
    }

    @Test
    fun `normal drain meeting threshold triggers alert message`() {
        val now = System.currentTimeMillis()
        // 12% drop over 60 minutes = 12%/hour (>= 10%/hour threshold)
        val samples = listOf(
            BatterySample(timestamp = now - 60 * 60_000L, level = 90, charging = false, temperatureTenthsC = 250),
            BatterySample(timestamp = now, level = 78, charging = false, temperatureTenthsC = 250)
        )
        val alert = NotificationHelper.checkDrainAlert(samples, now)
        assertNotNull(alert)
        assertEquals("Battery is draining 12.0%/hour over the last hour. Now at 78%.", alert)
    }
}
