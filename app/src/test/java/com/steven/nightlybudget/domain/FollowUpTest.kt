package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * The release follow-ups: per-app payout days, the payout and tax reminders, the multi-rule
 * auto-transfer validation, the 1099-K check for every gig app, and the mileage deduction.
 */
class FollowUpTest {
    private val today: LocalDate = LocalDate.of(2026, 12, 28) // Monday
    private val utc: ZoneId = ZoneId.of("UTC")

    private fun millis(text: String): Long =
        LocalDateTime.parse(text).atZone(utc).toInstant().toEpochMilli()

    private fun pendingState(settings: Settings = Settings()) = AppState(
        balances = mapOf(Account.BANK to 100_000L, Account.UBER to 10_000L, Account.LYFT to 20_000L),
        pending = mapOf(Account.UBER to 10_000L, Account.LYFT to 20_000L),
        settings = settings.copy(
            pendingEnabled = true,
            payoutDay = DayOfWeek.MONDAY,
            payoutDays = mapOf(Account.LYFT to DayOfWeek.THURSDAY),
            payoutTimings = mapOf(
                Account.UBER to PayoutTiming.WEEKLY,
                Account.LYFT to PayoutTiming.WEEKLY,
            ),
        ),
    )

    // ---- Per-app payout day -------------------------------------------------------------------

    @Test
    fun `each weekly app forecasts on its own payout day`() {
        val forecast = PayoutForecast.read(pendingState(), today)

        val uber = forecast.weeklyLines.first { it.platform == Account.UBER }
        val lyft = forecast.weeklyLines.first { it.platform == Account.LYFT }
        assertEquals(today, uber.expectedDate)
        assertEquals(LocalDate.of(2026, 12, 31), lyft.expectedDate)
        assertEquals(today, forecast.expectedDate)
    }

    @Test
    fun `payout check reads each app's own four week window`() {
        val reading = PayoutCheck.read(pendingState(), today)

        val uber = reading.rows.first { it.platform == Account.UBER }
        val lyft = reading.rows.first { it.platform == Account.LYFT }
        assertEquals(LocalDate.of(2026, 12, 7), uber.start)
        assertEquals(LocalDate.of(2027, 1, 3), uber.end)
        assertEquals(LocalDate.of(2026, 12, 3), lyft.start)
        assertEquals(LocalDate.of(2026, 12, 30), lyft.end)
    }

    @Test
    fun `projection lands each app's pending money on its own payout day`() {
        val state = pendingState()
        val projection = Projection.read(state, Horizon.read(state, today), today)

        assertEquals(30_000L, projection.arrivalsCents)
        assertEquals(today, projection.arrivalsOn)
        assertEquals(2, projection.arrivals.size)
        assertEquals(LocalDate.of(2026, 12, 28), projection.arrivals[0].date)
        assertEquals(Account.UBER, projection.arrivals[0].account)
        assertEquals(LocalDate.of(2026, 12, 31), projection.arrivals[1].date)
        assertEquals(Account.LYFT, projection.arrivals[1].account)
        assertEquals(110_000L, projection.days.first { it.date == today }.balanceCents)
        assertEquals(
            130_000L,
            projection.days.first { it.date == LocalDate.of(2026, 12, 31) }.balanceCents,
        )

        // The Uber account only sees money on Monday; Lyft only on Thursday.
        val uberAccount = projection.accounts.first { it.account == Account.UBER }
        val lyftAccount = projection.accounts.first { it.account == Account.LYFT }
        assertEquals(today, uberAccount.days.single().date)
        assertEquals(LocalDate.of(2026, 12, 31), lyftAccount.days.single().date)
    }

    @Test
    fun `nudges use the paying app's own day and the earliest pending payout`() {
        val state = pendingState()
        assertEquals(LocalDate.of(2026, 12, 31), Nudges.nextPayoutDay(state, today, Account.LYFT))
        assertEquals(today, Nudges.nextPendingPayoutDay(state, today))

        val lyftOnly = state.copy(pending = mapOf(Account.LYFT to 20_000L))
        assertEquals(LocalDate.of(2026, 12, 31), Nudges.nextPendingPayoutDay(lyftOnly, today))
    }

    // ---- Reminders ----------------------------------------------------------------------------

    @Test
    fun `payout reminder speaks at 9 on the next day that pays out`() {
        val settings = Settings(
            pendingEnabled = true,
            payoutDay = DayOfWeek.MONDAY,
            payoutDays = mapOf(Account.LYFT to DayOfWeek.THURSDAY),
            payoutTimings = mapOf(
                Account.UBER to PayoutTiming.WEEKLY,
                Account.LYFT to PayoutTiming.WEEKLY,
            ),
            payoutReminderEnabled = true,
        )

        assertEquals(
            millis("2026-12-28T09:00:00"),
            PayoutReminder.next(settings, millis("2026-12-28T08:00:00"), utc),
        )
        assertEquals(
            millis("2026-12-31T09:00:00"),
            PayoutReminder.next(settings, millis("2026-12-28T10:00:00"), utc),
        )
        assertEquals(
            listOf(Account.LYFT),
            PayoutReminder.platformsOn(settings, DayOfWeek.THURSDAY),
        )
        assertTrue(PayoutReminder.platformsOn(settings, DayOfWeek.MONDAY).contains(Account.UBER))
        assertFalse(PayoutReminder.platformsOn(settings, DayOfWeek.MONDAY).contains(Account.LYFT))

        val off = settings.copy(payoutReminderEnabled = false)
        assertNull(PayoutReminder.next(off, millis("2026-12-28T08:00:00"), utc))
    }

    @Test
    fun `tax reminder fires a week before the deadline and once per deadline`() {
        val settings = Settings(taxPercent = 20, taxReminderEnabled = true)

        // The next deadline after April 1 is April 15, so it speaks on April 8 at 9:00.
        assertEquals(
            millis("2026-04-08T09:00:00"),
            TaxReminder.next(settings, millis("2026-04-01T10:00:00"), null, utc),
        )
        // Switching on inside the last week speaks soon, not at the next deadline.
        assertEquals(
            millis("2026-04-10T10:00:00") + TaxReminder.SOON_MILLIS,
            TaxReminder.next(settings, millis("2026-04-10T10:00:00"), null, utc),
        )
        // Once this deadline was announced, the next one is June 15.
        assertEquals(
            millis("2026-06-08T09:00:00"),
            TaxReminder.next(settings, millis("2026-04-10T10:00:00"), "2026-04-15", utc),
        )
        assertNull(TaxReminder.next(settings.copy(taxPercent = 0), millis("2026-04-01T10:00:00"), null, utc))
        assertNull(
            TaxReminder.next(
                settings.copy(taxReminderEnabled = false),
                millis("2026-04-01T10:00:00"),
                null,
                utc,
            ),
        )

        val state = AppState(settings = settings)
        assertEquals(LocalDate.of(2026, 4, 15), TaxReminder.dueSoon(state, LocalDate.of(2026, 4, 8)))
        assertNull(TaxReminder.dueSoon(state, LocalDate.of(2026, 4, 1)))
        assertNull(TaxReminder.dueSoon(AppState(settings = settings.copy(taxPercent = 0)), LocalDate.of(2026, 4, 10)))
    }

    // ---- Multi-rule auto-transfer -------------------------------------------------------------

    @Test
    fun `auto transfer rules reject bad shares duplicates and totals over 100 percent`() {
        val rules = listOf(
            AutoTransfer(Account.UBER, Account.BANK, 50),
            AutoTransfer(Account.UBER, Account.CASH, 40),
            AutoTransfer(Account.UBER, Account.FLEX, 20),
        )
        assertFalse(AutoTransfers.valid(rules, Account.BUILT_INS))

        val duplicate = listOf(
            AutoTransfer(Account.UBER, Account.BANK, 10),
            AutoTransfer(Account.UBER, Account.BANK, 20),
        )
        assertFalse(AutoTransfers.valid(duplicate, Account.BUILT_INS))
        assertEquals(1, AutoTransfers.clean(duplicate, Account.BUILT_INS).size)

        val badSource = listOf(AutoTransfer(Account.BANK, Account.CASH, 10))
        assertFalse(AutoTransfers.valid(badSource, Account.BUILT_INS))
        // Cleaning keeps the two rules that fit (50% + 40%) and drops the one that would pass 100%.
        assertEquals(2, AutoTransfers.clean(rules, Account.BUILT_INS).size)
        assertEquals(listOf(50, 40), AutoTransfers.clean(rules, Account.BUILT_INS).map { it.percent })
        assertEquals(Account.CASH, AutoTransfers.clean(rules, Account.BUILT_INS)[1].to)

        val tooMany = (0 until AutoTransfers.MAX_RULES + 1).map { index ->
            AutoTransfer(Account.UBER, Account("CUSTOM_$index", "Bank $index", AccountKind.BANK), 1)
        }
        val accounts = Account.BUILT_INS + tooMany.map { it.to }
        assertEquals(AutoTransfers.MAX_RULES, AutoTransfers.clean(tooMany, accounts).size)
        assertFalse(AutoTransfers.valid(tooMany, accounts))
    }

    // ---- 1099-K for every gig app -------------------------------------------------------------

    @Test
    fun `every gig app gets a 1099-K line including an added app`() {
        val insta = Account("CUSTOM_1", "Instacart", AccountKind.GIG)
        val state = AppState(
            settings = Settings(customAccounts = listOf(insta)),
            shifts = listOf(
                Shift(id = "a", date = "2026-03-01", uberCents = 40_000L, uberTipsCents = 2_000L),
                Shift(id = "b", date = "2026-03-02", gigCents = mapOf(insta to 7_000L)),
            ),
        )

        val result = Form1099K.check(state, 2026, mapOf(insta to 7_050L))

        assertTrue(result.lines.any { it.platform == Account.UBER && it.loggedCents == 42_000L })
        val added = result.lines.first { it.platform == insta }
        assertEquals(7_000L, added.loggedCents)
        assertEquals(50L, added.differenceCents)
        assertEquals(Tax1099Line.Verdict.MATCH, added.verdict)
        assertTrue(result.lines.any { it.platform == Account.DOORDASH })
        assertTrue(result.lines.size >= Account.GIGS.size + 1)
    }

    // ---- Mileage deduction --------------------------------------------------------------------

    @Test
    fun `mileage deduction uses the driver's own rate and rounds to the nearest cent`() {
        // 123.4 miles at 67 cents = $82.678, rounded to $82.68.
        assertEquals(8_268L, Mileage.deduction(1_234, 67))
        assertEquals(0L, Mileage.deduction(1_234, 0))
        assertEquals(0L, Mileage.deduction(0, 67))
        assertEquals(0L, Mileage.deduction(-5, 67))
        assertEquals(0L, Mileage.deduction(1_234, -1))

        val state = AppState(
            settings = Settings(mileageRateCents = 70),
            shifts = listOf(Shift(id = "a", date = "2026-12-01", milesTenths = 1_000)),
        )
        assertEquals(7_000L, Mileage.deduction(state))
    }
}
