package com.steven.nightlybudget.reminders

import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.BudgetItem
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Settings
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TargetBoundaryAlarmTest {
    private val zone = ZoneId.of("America/New_York")

    @Test
    fun `the live refresh wakes at the selected cutoff minute`() {
        val state = AppState(settings = Settings(nightCutoffMinuteOfDay = 4 * 60 + 15))
        val before = ZonedDateTime.of(2026, 12, 14, 4, 14, 59, 0, zone)
            .toInstant().toEpochMilli()

        assertEquals(
            ZonedDateTime.of(2026, 12, 14, 4, 15, 0, 0, zone).toInstant().toEpochMilli(),
            TargetBoundaryAlarm.nextBoundaryAtMillis(state, before, zone),
        )
    }

    @Test
    fun `a timed bill gets a refresh just after its exact due time`() {
        val date = LocalDate.of(2026, 12, 14)
        val dueMillis = ZonedDateTime.of(2026, 12, 14, 21, 30, 0, 0, zone)
            .toInstant().toEpochMilli()
        val state = AppState(
            settings = Settings(nightCutoffMinuteOfDay = 4 * 60),
            items = listOf(
                BudgetItem(
                    id = "rent",
                    name = "Rent",
                    amountCents = 10_000L,
                    dueDate = Dates.key(date),
                    dueTime = "21:30",
                ),
            ),
        )

        assertEquals(
            dueMillis + 1L,
            TargetBoundaryAlarm.nextBoundaryAtMillis(state, dueMillis - 30_000L, zone),
        )
    }
}
