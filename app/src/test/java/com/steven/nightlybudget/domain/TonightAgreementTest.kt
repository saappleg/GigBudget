package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * Every surface quotes one figure. The widget, the tile and the shade each build their own string,
 * so this pins the wording to [TonightNumber.remainingCents] instead of trusting three files to
 * agree by inspection.
 */
class TonightAgreementTest {

    private val today = LocalDate.of(2026, 11, 24)

    private fun state(balances: Long): AppState = AppState(
        items = listOf(
            BudgetItem(
                id = "phone",
                name = "Phone",
                amountCents = 12_000L,
                dueDate = Dates.key(today.plusDays(1)),
            ),
        ),
        balances = mapOf(Account.BANK to balances),
        settings = Settings(
            onboarded = true,
            gasAllowanceCents = 0L,
            foodAllowanceCents = 0L,
            drivingDays = setOf(
                DayOfWeek.TUESDAY,
                DayOfWeek.WEDNESDAY,
                DayOfWeek.THURSDAY,
                DayOfWeek.FRIDAY,
            ),
        ),
    )

    @Test
    fun `the tile quotes the same figure the shade and hero do`() {
        val night = Tonight.of(state(balances = 0L), today)

        assertTrue(night.remainingCents > 0L)
        assertEquals(night.targetCents - night.coveredCents, night.remainingCents)
        assertEquals("${Money.format(night.remainingCents)} to go", night.tileLabel)
        assertTrue(night.title.startsWith(Money.format(night.remainingCents)))
    }

    @Test
    fun `a covered night says so everywhere`() {
        val night = Tonight.of(state(balances = 50_000L), today)

        assertEquals(0L, night.remainingCents)
        assertEquals("Covered", night.tileLabel)
        assertEquals("Tonight is covered", night.title)
    }

    @Test
    fun `a night with no bills and no allowance has nothing to earn`() {
        val night = Tonight.of(
            AppState(
                settings = Settings(
                    onboarded = true,
                    gasAllowanceCents = 0L,
                    foodAllowanceCents = 0L,
                    drivingDays = setOf(DayOfWeek.TUESDAY),
                ),
            ),
            today,
        )

        assertEquals(0L, night.targetCents)
        assertEquals("Nothing due", night.tileLabel)
        assertEquals("Nothing due tonight", night.title)
    }
}
