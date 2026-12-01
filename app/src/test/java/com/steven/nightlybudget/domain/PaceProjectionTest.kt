package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

/** The measured rate answers a different question from the needed rate, so both have to be right. */
class PaceProjectionTest {

    @Test
    fun `the measured rate projects where the night lands`() {
        val pace = Pace.fromClock(
            targetCents = 20_000L,
            earnedCents = 4_000L,
            workedMinutes = 120,
            plannedMinutes = 300,
            measuredPerHourCents = 2_000L,
        )

        // 180 minutes left at $20/hr is $60 more, so the night lands at $100 against a $200 target.
        assertEquals(10_000L, pace.projectedFinishCents)
        assertEquals(10_000L, pace.shortfallCents)
        assertTrue(pace.canProject)
        assertEquals(2_000L, pace.measuredPerHourCents)
    }

    @Test
    fun `a night already ahead projects no shortfall`() {
        val pace = Pace.fromClock(
            targetCents = 10_000L,
            earnedCents = 9_000L,
            workedMinutes = 120,
            plannedMinutes = 300,
            measuredPerHourCents = 3_000L,
        )

        assertEquals(18_000L, pace.projectedFinishCents)
        assertEquals(0L, pace.shortfallCents)
    }

    @Test
    fun `without a measured rate there is no projection to promise`() {
        val pace = Pace.compute(
            targetCents = 20_000L,
            earnedCents = 0L,
            startHour = 18,
            shiftMinutes = 300,
            now = LocalTime.of(19, 0),
            earlyHourCutoff = 4,
        )

        assertEquals(0L, pace.projectedFinishCents)
        assertEquals(0L, pace.shortfallCents)
        assertFalse(pace.canProject)
        // The arithmetic the card already showed is untouched.
        assertEquals(4_000L, pace.expectedByNowCents)
        assertEquals(-4_000L, pace.aheadCents)
    }
}
