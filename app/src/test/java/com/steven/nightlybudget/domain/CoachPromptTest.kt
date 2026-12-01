package com.steven.nightlybudget.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * What leaves the phone is a product decision, so it is tested like one: the prompt must carry the
 * figures the coach reasons over, and must not carry anything that identifies the driver's bills.
 */
class CoachPromptTest {

    private val today = LocalDate.of(2026, 3, 2)
    private val state = AppState(
        items = listOf(
            BudgetItem(id = "rent", name = "Rent", amountCents = 20_000L, dueDate = "2026-03-05"),
        ),
        settings = Settings(
            onboarded = true,
            gasAllowanceCents = 3_000L,
            foodAllowanceCents = 3_000L,
            shiftMinutes = 300,
            shiftStartHour = 18,
            minPerMileCents = 120L,
            minPerHourCents = 2_200L,
            maxPickupMinutes = 8,
        ),
    )

    @Test
    fun thePromptCarriesTheNightlyFiguresAndTheFloor() {
        val target = TargetEngine.compute(state, today)
        val prompt = CoachPrompt.build(target, state.settings)

        assertTrue(prompt.contains(Money.format(target.totalCents)))
        assertTrue(prompt.contains(Money.format(target.allowanceCents)))
        assertTrue(prompt.contains(Money.format(state.settings.minPerHourCents)))
        assertTrue(prompt.contains("70 words"))
    }

    @Test
    fun nothingThatNamesABillOrAnAccountIsSent() {
        val target = TargetEngine.compute(state, today)
        val prompt = CoachPrompt.build(target, state.settings)

        assertFalse(prompt.contains("Rent"))
        assertFalse(prompt.contains("Cash"))
        assertFalse(prompt.contains("Bank"))
    }
}
