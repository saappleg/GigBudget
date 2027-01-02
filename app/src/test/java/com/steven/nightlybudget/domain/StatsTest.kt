package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class StatsTest {

    private val monday = LocalDate.of(2026, 3, 2)

    private fun stateWith(shifts: List<Shift>, payoutDay: DayOfWeek = DayOfWeek.TUESDAY) = AppState(
        shifts = shifts,
        settings = Settings(payoutDay = payoutDay),
    )

    private fun shift(id: String, date: LocalDate, uber: Long, lyft: Long, gas: Long = 0L, food: Long = 0L) =
        Shift(
            id = id,
            date = Dates.key(date),
            uberCents = uber,
            lyftCents = lyft,
            gasCents = gas,
            foodCents = food,
            gasAccount = Account.LYFT,
            foodAccount = Account.BANK,
        )

    @Test
    fun `insights align weeks to the payout day`() {
        val insights = Stats.compute(
            stateWith(
                listOf(
                    shift("a", monday.minusDays(1), uber = 8_000L, lyft = 2_000L),
                    shift("b", monday, uber = 5_000L, lyft = 1_000L, gas = 3_000L, food = 500L),
                ),
            ),
            monday,
        )

        // Both shifts fall in the pay week that started Tuesday 24 February.
        assertEquals(LocalDate.of(2026, 2, 24), insights.weeks.last().start)
        assertEquals(2, insights.nightsWorked)
        assertEquals(16_000L, insights.totalEarnedCents)
        assertEquals(8_000L, insights.averagePerNightCents)
        // Sunday brought in 10,000 (Uber 8,000 + Lyft 2,000), more than Monday's 6,000.
        assertEquals(monday.minusDays(1), insights.bestNight?.date)
        assertEquals(10_000L, insights.bestNight?.cents)
        assertEquals(3_500L, insights.totalSpentCents)
        assertEquals(12_500L, insights.netCents)
        assertEquals(1, insights.weeksWithWork) // only the current pay week carries work
    }

    @Test
    fun `platform split sums to the earnings of logged nights`() {
        val insights = Stats.compute(
            stateWith(
                listOf(
                    shift("a", monday, uber = 9_000L, lyft = 1_000L),
                    shift("b", monday.minusDays(3), uber = 3_000L, lyft = 3_000L),
                ),
            ),
            monday,
        )

        assertEquals(12_000L, insights.uberCents)
        assertEquals(4_000L, insights.lyftCents)
        assertEquals(0.75f, insights.uberShare, 0.001f)
        assertFalse(insights.isEmpty)
    }

    @Test
    fun `kept over six weeks reads the accounts and not the driving net`() {
        val today = LocalDate.of(2026, 3, 30)
        fun at(date: LocalDate): Long =
            date.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val state = AppState(
            settings = Settings(payoutDay = DayOfWeek.TUESDAY),
            activity = listOf(
                // A night that brought in $520 and cost $20 in gas.
                MoneyActivity(
                    "in",
                    at(today.minusDays(1)),
                    "Shift",
                    mapOf(Account.UBER to 52_000L, Account.BANK to -2_000L),
                ),
                MoneyActivity(
                    "rent",
                    at(today.minusDays(2)),
                    "Payment · Rent",
                    mapOf(Account.BANK to -35_000L),
                    itemId = "rent",
                ),
                // A transfer moves money between accounts and changes nothing overall.
                MoneyActivity(
                    "move",
                    at(today.minusDays(3)),
                    "Transfer",
                    mapOf(Account.CASH to -5_000L, Account.BANK to 5_000L),
                ),
                // An opening balance or reconciliation is not income.
                MoneyActivity(
                    "opening",
                    at(today.minusDays(4)),
                    "Balances saved",
                    mapOf(Account.BANK to 200_000L),
                    adjustment = true,
                ),
                // Outside the six pay weeks.
                MoneyActivity("old", at(today.minusWeeks(8)), "Shift", mapOf(Account.UBER to 90_000L)),
            ),
        )

        val kept = Kept.read(state, today)

        assertEquals(6, kept.weeks)
        assertEquals(52_000L, kept.broughtInCents)
        assertEquals(37_000L, kept.wentOutCents)
        assertEquals(15_000L, kept.keptCents)
    }

    @Test
    fun `pending platform money is held out until it lands`() {
        val today = LocalDate.of(2026, 3, 30)
        fun at(date: LocalDate): Long =
            date.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val night = Shift(
            id = "s1",
            date = Dates.key(today.minusDays(1)),
            uberCents = 20_000L,
            pendingEarnings = mapOf(Account.UBER to 20_000L),
        )
        val waiting = AppState(
            settings = Settings(payoutDay = DayOfWeek.TUESDAY),
            shifts = listOf(night),
            activity = listOf(
                MoneyActivity("in", at(today.minusDays(1)), "Shift logged", mapOf(Account.UBER to 20_000L)),
            ),
        )

        val pending = Kept.read(waiting, today)

        assertEquals(0L, pending.broughtInCents)
        assertEquals(0L, pending.keptCents)

        val landed = waiting.copy(shifts = listOf(night.copy(pendingEarnings = emptyMap())))
        val kept = Kept.read(landed, today)
        assertEquals(20_000L, kept.broughtInCents)
        assertEquals(20_000L, kept.keptCents)
    }

    @Test
    fun `kept goes negative when more left the accounts than came in`() {
        val today = LocalDate.of(2026, 3, 30)
        val at = today.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val state = AppState(
            settings = Settings(payoutDay = DayOfWeek.TUESDAY),
            activity = listOf(
                MoneyActivity("bill", at, "Payment · Rent", mapOf(Account.BANK to -40_000L)),
            ),
        )

        val kept = Kept.read(state, today)

        assertEquals(0L, kept.broughtInCents)
        assertEquals(40_000L, kept.wentOutCents)
        assertEquals(-40_000L, kept.keptCents)
    }

    @Test
    fun `an empty log reports nothing rather than dividing by zero`() {
        val insights = Stats.compute(stateWith(emptyList()), monday)

        assertEquals(6, insights.weeks.size)
        assertTrue(insights.isEmpty)
        assertEquals(0L, insights.averagePerNightCents)
        assertEquals(null, insights.bestNight)
        assertEquals(0f, insights.uberShare, 0.001f)
    }
    @Test fun `legacy nights without account activity are marked incomplete`() {
        val today = LocalDate.of(2026, 3, 30)
        val state = AppState(shifts = listOf(Shift("legacy", Dates.key(today), uberCents = 10_000L)))
        assertTrue(Kept.read(state, today).historyIncomplete)
        val event = MoneyActivity(
            "logged", today.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(),
            "Shift", mapOf(Account.UBER to 10_000L),
        )
        assertFalse(Kept.read(state.copy(activity = listOf(event)), today).historyIncomplete)
    }

}
