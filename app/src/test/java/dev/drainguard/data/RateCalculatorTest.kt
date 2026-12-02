package dev.drainguard.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RateCalculatorTest {

    @Test fun `supports an interpolated window boundary`() {
        assertEquals(4.0, RateCalculator.hourlyDelta(80.0, 79.0, 900_000L, true))
    }
    @Test fun `calculates percentage delta per hour`() = assertEquals(6.0, RateCalculator.hourlyDelta(75, 69, 3_600_000, true)!!, 0.0001)
    @Test fun `scales a partial interval to an hour`() = assertEquals(10.0, RateCalculator.hourlyDelta(75, 70, 1_800_000, true)!!, 0.0001)
    @Test fun `clamps a gain when charging is excluded`() = assertEquals(0.0, RateCalculator.hourlyDelta(70, 75, 3_600_000, true)!!, 0.0001)
    @Test fun `keeps signed delta when charging is included`() = assertEquals(-5.0, RateCalculator.hourlyDelta(70, 75, 3_600_000, false)!!, 0.0001)
    @Test fun `calculates mah delta per hour`() = assertEquals(420.0, RateCalculator.hourlyDelta(3500, 3290, 1_800_000, false)!!, 0.0001)
    @Test fun `rejects zero and negative elapsed time`() {
        assertNull(RateCalculator.hourlyDelta(75, 70, 0, true))
        assertNull(RateCalculator.hourlyDelta(75, 70, -1, true))
    }
}
