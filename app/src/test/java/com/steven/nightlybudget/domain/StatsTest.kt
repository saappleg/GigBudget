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
    fun `an empty log reports nothing rather than dividing by zero`() {
        val insights = Stats.compute(stateWith(emptyList()), monday)

        assertEquals(6, insights.weeks.size)
        assertTrue(insights.isEmpty)
        assertEquals(0L, insights.averagePerNightCents)
        assertEquals(null, insights.bestNight)
        assertEquals(0f, insights.uberShare, 0.001f)
    }
}
