package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

class PaceTest {

    private fun pace(
        target: Long = 11_400L,
        earned: Long = 0L,
        start: Int = 18,
        length: Int = 300,
        now: LocalTime,
    ) = Pace.compute(
        targetCents = target,
        earnedCents = earned,
        startHour = start,
        shiftMinutes = length,
        now = now,
        earlyHourCutoff = 4,
    )

    @Test
    fun `before the shift the whole target is the pace`() {
        val result = pace(now = LocalTime.of(17, 0))

        assertEquals(PaceStage.BEFORE, result.stage)
        assertEquals(300, result.minutesLeft)
        assertEquals(11_400L, result.remainingCents)
        assertEquals(2_280L, result.neededPerHourCents)
        assertEquals(0L, result.expectedByNowCents)
    }

    @Test
    fun `mid shift the rest of the night becomes an hourly number`() {
        val result = pace(earned = 6_700L, now = LocalTime.of(20, 30))

        assertEquals(PaceStage.DURING, result.stage)
        assertEquals(150, result.minutesLeft)
        assertEquals(4_700L, result.remainingCents)
        assertEquals(1_880L, result.neededPerHourCents)
        assertEquals(5_700L, result.expectedByNowCents)
        assertEquals(1_000L, result.aheadCents)
        assertTrue(result.onPace)
        assertEquals(0.587f, result.progress, 0.01f)
    }

    @Test
    fun `a slow night reads as behind pace`() {
        val result = pace(earned = 3_000L, now = LocalTime.of(21, 0))

        assertEquals(120, result.minutesLeft)
        assertEquals(4_200L, result.neededPerHourCents)
        // Three hours in, a flat pace would have made 6,840; 3,000 is well behind it.
        assertEquals(-3_840L, result.aheadCents)
        assertFalse(result.onPace)
    }

    @Test
    fun `after the shift only the shortfall is left`() {
        val result = pace(earned = 6_700L, now = LocalTime.of(23, 30))

        assertEquals(PaceStage.AFTER, result.stage)
        assertEquals(0, result.minutesLeft)
        assertEquals(0L, result.neededPerHourCents)
        assertEquals(4_700L, result.remainingCents)
    }

    @Test
    fun `a night that runs past midnight is still in progress at one in the morning`() {
        val result = pace(length = 480, now = LocalTime.of(1, 0))

        assertEquals(PaceStage.DURING, result.stage)
        assertEquals(60, result.minutesLeft)
    }

    @Test
    fun `an early morning long after the shift has ended is after, not before`() {
        val result = pace(now = LocalTime.of(3, 30))

        assertEquals(PaceStage.AFTER, result.stage)
        assertEquals(0, result.minutesLeft)
    }

    @Test
    fun `a met target has nothing left to earn`() {
        val result = pace(earned = 15_000L, now = LocalTime.of(22, 0))

        assertEquals(0L, result.remainingCents)
        assertEquals(0L, result.neededPerHourCents)
        assertTrue(result.onPace)
        assertEquals(1f, result.progress, 0.001f)
    }

    @Test
    fun `a morning shift paces against its own window`() {
        val during = pace(start = 8, now = LocalTime.of(10, 0))

        assertEquals(PaceStage.DURING, during.stage)
        assertEquals(180, during.minutesLeft)
        assertEquals(3_800L, during.neededPerHourCents)

        val before = pace(start = 8, now = LocalTime.of(7, 0))

        assertEquals(PaceStage.BEFORE, before.stage)
        assertEquals(300, before.minutesLeft)
    }

    @Test
    fun `a morning start is still ahead in the small hours`() {
        val result = pace(start = 8, now = LocalTime.of(1, 0))

        assertEquals(PaceStage.BEFORE, result.stage)
        assertEquals(300, result.minutesLeft)
        assertEquals(2_280L, result.neededPerHourCents)
    }

    @Test
    fun `a minute precision cutoff keeps an overnight shift active until its selected end`() {
        val beforeEnd = Pace.compute(
            targetCents = 6_000L,
            earnedCents = 0L,
            startHour = 22,
            shiftMinutes = 270,
            now = LocalTime.of(2, 29),
            earlyHourCutoff = 4,
            startMinuteOfDay = 22 * 60,
            earlyCutoffMinuteOfDay = 4 * 60 + 15,
        )
        val afterEnd = Pace.compute(
            targetCents = 6_000L,
            earnedCents = 0L,
            startHour = 22,
            shiftMinutes = 270,
            now = LocalTime.of(2, 30),
            earlyHourCutoff = 4,
            startMinuteOfDay = 22 * 60,
            earlyCutoffMinuteOfDay = 4 * 60 + 15,
        )

        assertEquals(PaceStage.DURING, beforeEnd.stage)
        assertEquals(1, beforeEnd.minutesLeft)
        assertEquals(PaceStage.AFTER, afterEnd.stage)
        assertEquals(0, afterEnd.minutesLeft)
    }
}
