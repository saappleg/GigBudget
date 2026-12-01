package com.steven.nightlybudget.reminders

import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.BudgetItem
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Settings
import com.steven.nightlybudget.domain.Shift
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * The shade is read at a glance while the car is parked, so a figure there is taken as money in
 * hand. These pin the rule that it only ever repeats balances, never the night's gross takings, and
 * that "to go" is what is left after those balances rather than the whole nightly minimum.
 */
class ShadeTextTest {

    private val monday = LocalDate.of(2026, 3, 2)

    private fun stateOf(
        balances: Map<Account, Long>,
        shifts: List<Shift> = emptyList(),
        itemCents: Long = 40_000L,
        shiftMinutes: Int = 300,
    ) = AppState(
        balances = balances,
        items = listOf(
            BudgetItem(
                id = "rent",
                name = "Rental",
                amountCents = itemCents,
                dueDate = Dates.key(monday.plusDays(1)),
            ),
        ),
        shifts = shifts,
        settings = Settings(
            gasAllowanceCents = 0L,
            foodAllowanceCents = 0L,
            shiftMinutes = shiftMinutes,
            drivingDays = setOf(monday.dayOfWeek),
        ),
    )

    private fun fare(cents: Long) = Shift(
        id = "tonight",
        date = Dates.key(monday),
        uberCents = cents,
    )

    @Test
    fun `the uber and lyft figures are the balances, not tonight's takings`() {
        // $250 came in tonight and $150 of it has already gone back out: the shade must say $100.
        val shade = ShadeText.of(stateOf(mapOf(Account.UBER to 10_000L), listOf(fare(25_000L))), monday)

        assertEquals("Uber $100.00", shade.subtext)
        // $400 night, $100 already on hand: $300 is what is actually left to earn.
        assertEquals("$300.00 to go tonight", shade.title)
        assertTrue(shade.body, shade.body.contains("$100.00 in hand"))
    }

    @Test
    fun `a payment raises what is left to earn instead of leaving the old figure behind`() {
        val before = ShadeText.of(stateOf(mapOf(Account.UBER to 25_000L), listOf(fare(25_000L))), monday)
        val after = ShadeText.of(stateOf(mapOf(Account.UBER to 4_000L), listOf(fare(25_000L))), monday)

        assertNotEquals(before.subtext, after.subtext)
        assertEquals("Uber $40.00", after.subtext)
        assertEquals("$150.00 to go tonight", before.title)
        assertEquals("$360.00 to go tonight", after.title)
        assertTrue(after.body, after.body.contains("$40.00 in hand"))
    }

    @Test
    fun `money in hand lowers the figure the shade asks for`() {
        // The reported case: a $68.34 night with $28.29 already in the accounts is $40.05 to go,
        // not $68.34, and the hourly rate divides that same figure over the shift.
        val shade = ShadeText.of(
            stateOf(
                balances = mapOf(Account.UBER to 2_488L, Account.LYFT to 341L),
                itemCents = 6_834L,
                shiftMinutes = 720,
            ),
            monday,
        )

        assertEquals("$40.05 to go tonight", shade.title)
        assertEquals("Uber $24.88 · Lyft $3.41", shade.subtext)
        assertEquals("$3.33/hr over 12h · $28.29 in hand", shade.body)
    }

    @Test
    fun `a covered night still shows the money that is actually left`() {
        val shade = ShadeText.of(stateOf(mapOf(Account.UBER to 45_000L), listOf(fare(40_000L))), monday)

        assertEquals("Tonight is covered", shade.title)
        assertEquals("Uber $450.00", shade.subtext)
        assertTrue(shade.body, shade.body.contains("$450.00 in hand"))
    }

    @Test
    fun `a running break is mentioned without changing the money`() {
        val state = stateOf(mapOf(Account.UBER to 5_000L), listOf(fare(10_000L)))
        val shade = ShadeText.of(state, monday, onBreak = true)

        assertTrue(shade.body.endsWith("on break"))
        assertEquals("Uber $50.00", shade.subtext)
    }
}
