package com.steven.nightlybudget.data

import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.BudgetItem
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Settings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.DayOfWeek

/**
 * The report is compared against what the shade says, so it has to describe the same night.
 *
 * A report taken at 1:42 AM used to be worked out for the calendar date, which is the following
 * night: the hero and the shade were still on the night that was running, while the report spread a
 * bill over the two nights left instead of the three the screen was using. The first test is that
 * 1:42 AM case; the second is the same phone after the cut-off, where the two dates agree.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DiagnosticsReportTest {

    private val context = RuntimeEnvironment.getApplication()

    private fun state(setAside: Boolean = false) = AppState(
        items = listOf(
            BudgetItem(
                id = "rental",
                name = "Cheaper rental",
                amountCents = 38_500L,
                dueDate = Dates.key(java.time.LocalDate.of(2026, 12, 1)),
                setAsideCents = 12_834L,
            ),
        ),
        settings = Settings(nightCutoffHour = 4, setAsideEnabled = setAside),
    )

    @Test
    fun `a report taken before the cutoff describes the night on the screen`() {
        val report = Diagnostics.snapshot(context, state(), LocalDateTime.of(2026, 11, 29, 1, 42))

        assertTrue(report, report.contains("date 2026-11-28 · calendar 2026-11-29 · cutoff 4:00 AM"))
    }

    @Test
    fun `after the cutoff there is one date to print`() {
        val report = Diagnostics.snapshot(context, state(), LocalDateTime.of(2026, 11, 29, 14, 0))

        assertTrue(report, report.contains("date 2026-11-29 · cutoff 4:00 AM"))
        assertFalse(report, report.contains("calendar"))
    }

    @Test
    fun `an envelope is only called reserved while set-aside is on`() {
        val off = Diagnostics.snapshot(context, state(setAside = false), LocalDateTime.of(2026, 11, 29, 14, 0))
        assertTrue(off, off.contains("kept (set-aside off) $128.34"))
        assertFalse(off, off.contains("reserved"))

        val on = Diagnostics.snapshot(context, state(setAside = true), LocalDateTime.of(2026, 11, 29, 14, 0))
        assertTrue(on, on.contains("reserved $128.34"))
        assertFalse(on, on.contains("kept (set-aside off)"))
    }

    @Test
    fun `a partially paid overdue bill shows its unpaid and unfunded amounts`() {
        val document = state(setAside = true).copy(
            items = listOf(BudgetItem(
                "late", "Bill", 10_000L, "2026-11-28", setAsideCents = 2_000L, paidTowardCents = 1_200L,
            )),
            settings = Settings(setAsideEnabled = true, drivingDays = DayOfWeek.entries.toSet()),
        )
        val report = Diagnostics.snapshot(context, document, LocalDateTime.of(2026, 11, 29, 14, 0))
        assertTrue(report, report.contains("· overdue"))
        assertTrue(report, report.contains("paid toward $12.00 · owed $88.00"))
        assertTrue(report, report.contains("reserved $20.00 · to fund $68.00"))
    }
}
