package com.steven.nightlybudget.domain

import com.steven.nightlybudget.data.BudgetRepository
import com.steven.nightlybudget.data.BudgetStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * The seven ideas from the 11.1 batch, each read as arithmetic first: the tax envelope, the car's
 * ledger, a night off priced before it is taken, payouts against the nights, cash tips and
 * adjustments, the hour the night stops paying, and which account a bill should come from.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SevenIdeasTest {

    private val today = LocalDate.of(2026, 11, 24)

    private fun repository() = BudgetRepository(RuntimeEnvironment.getApplication())

    private fun shift(
        id: String,
        date: String,
        uber: Long = 0L,
        lyft: Long = 0L,
        miles: Int = 0,
        fares: List<FareEntry> = emptyList(),
        cashTips: Long = 0L,
        adjustment: Long = 0L,
        note: String = "",
    ) = Shift(
        id = id,
        date = date,
        uberCents = uber,
        lyftCents = lyft,
        milesTenths = miles,
        fares = fares,
        cashTipsCents = cashTips,
        adjustmentCents = adjustment,
        adjustmentNote = note,
    )

    // ---- Tax ---------------------------------------------------------------------------------

    @Test
    fun `tax holds back the rate on what landed since the last deadline`() {
        val state = AppState(
            settings = Settings(taxPercent = 20),
            shifts = listOf(
                shift("this-period", "2026-11-20", uber = 100_000L),
                // Before Sep 16, so it belongs to the payment that was already made.
                shift("last-period", "2026-09-10", uber = 50_000L),
            ),
        )

        val reading = Tax.reading(state, today)

        assertEquals(LocalDate.of(2027, 1, 15), reading.dueDate)
        assertEquals(LocalDate.of(2026, 9, 16), reading.periodStart)
        assertEquals(100_000L, reading.grossCents)
        assertEquals(20_000L, reading.setAsideCents)
        assertTrue(reading.nightsUntilDue > 0)
        assertTrue(reading.perNightCents * reading.nightsUntilDue >= reading.setAsideCents)
    }

    @Test
    fun `the deadline in the middle of a month is the next one`() {
        // Apr 10 must still see Apr 15; reading quarters from the current quarter start skipped it.
        assertEquals(LocalDate.of(2026, 4, 15), Tax.nextDue(LocalDate.of(2026, 4, 10)))
        assertEquals(LocalDate.of(2026, 6, 15), Tax.nextDue(LocalDate.of(2026, 4, 16)))
        assertEquals(LocalDate.of(2027, 1, 15), Tax.nextDue(LocalDate.of(2026, 9, 16)))
    }

    @Test
    fun `zero percent leaves the envelope off`() {
        val state = AppState(shifts = listOf(shift("n", "2026-11-20", uber = 90_000L)))
        val reading = Tax.reading(state, today)
        assertFalse(reading.enabled)
        assertEquals(0L, reading.setAsideCents)
    }

    // ---- Car ledger --------------------------------------------------------------------------

    @Test
    fun `the car ledger measures upkeep per mile and per night`() {
        val state = AppState(
            settings = Settings(carYearlyCents = 240_000L, carYearlyMilesTenths = 300_000),
            carCosts = listOf(
                CarCost("tyres", "2026-06-01", "Four tyres", 60_000L, CarCostKind.TYRES),
                CarCost("insurance", "2026-08-01", "Insurance", 120_000L, CarCostKind.INSURANCE),
                // Outside the window: an old repair is not this year's cost.
                CarCost("old", "2025-01-05", "Old repair", 99_000L, CarCostKind.REPAIR),
            ),
            shifts = listOf(
                shift("a", "2026-11-02", uber = 9_000L, miles = 15_000),
                shift("b", "2026-11-03", uber = 8_000L, miles = 15_000),
            ),
        )

        val reading = CarLedger.read(state, today)

        assertEquals(180_000L, reading.totalCents)
        assertEquals(15_000L, reading.perMonthCents)
        assertEquals(2, reading.nights)
        assertEquals(90_000L, reading.perNightCents)
        // 180,000 cents over 3,000 miles is 60 cents a mile.
        assertEquals(60L, reading.perMileCents)
        assertEquals(8L, reading.estimatedPerMileCents)
        assertTrue(reading.aboveEstimate)
        assertEquals(CarCostKind.INSURANCE, reading.byKind.first().kind)
    }

    @Test
    fun `a car cost is stored and read back`() {
        val repo = repository()
        repo.addCarCost(CarCost("brakes", "2026-11-10", "  Front brakes ", 42_000L, CarCostKind.REPAIR))
        repo.addCarCost(CarCost("nothing", "2026-11-10", "Zero", 0L))

        val costs = repo.state.value.carCosts
        assertEquals(1, costs.size)
        assertEquals("Front brakes", costs.single().label)
        assertEquals(42_000L, costs.single().cents)
    }

    // ---- Night off ---------------------------------------------------------------------------

    @Test
    fun `a night off is priced by the same engine that builds the target`() {
        val state = AppState(
            items = listOf(
                BudgetItem("rent", "Rent", 30_000L, "2026-11-30", Recurrence.ONE_TIME),
            ),
        )

        val reading = NightOff.read(state, today, LocalDate.of(2026, 11, 26))

        assertTrue(reading.isNight)
        assertEquals(reading.baselineNightsLeft - 1, reading.withoutNightsLeft)
        assertTrue(reading.withoutPerNightCents > reading.baselinePerNightCents)
        assertTrue(reading.extraPerNightCents > 0L)
        assertFalse(reading.costsNothing)
    }

    @Test
    fun `a date already planned off reads as already off`() {
        val state = AppState(timeOff = setOf("2026-11-26"))
        val reading = NightOff.read(state, today, LocalDate.of(2026, 11, 26))
        assertTrue(reading.alreadyOff)
    }

    @Test
    fun `a range of nights off is priced as one decision`() {
        val state = AppState(
            items = listOf(
                BudgetItem("rent", "Rent", 30_000L, "2026-11-30", Recurrence.ONE_TIME),
            ),
        )
        val single = NightOff.read(state, today, LocalDate.of(2026, 11, 26))
        val two = NightOff.readRange(state, today, LocalDate.of(2026, 11, 26), LocalDate.of(2026, 11, 27))

        assertTrue(two.isNight)
        assertEquals(single.withoutNightsLeft - 1, two.withoutNightsLeft)
        assertTrue(two.withoutPerNightCents >= single.withoutPerNightCents)
        val reversed = NightOff.readRange(state, today, LocalDate.of(2026, 11, 27), LocalDate.of(2026, 11, 26))
        assertEquals(two.withoutNightsLeft, reversed.withoutNightsLeft)
        assertEquals(two.withoutPerNightCents, reversed.withoutPerNightCents)
        val sameDay = NightOff.readRange(state, today, LocalDate.of(2026, 11, 26), LocalDate.of(2026, 11, 26))
        assertEquals(single.withoutNightsLeft, sameDay.withoutNightsLeft)
        assertEquals(single.withoutPerNightCents, sameDay.withoutPerNightCents)
    }

    // ---- Payouts -----------------------------------------------------------------------------

    @Test
    fun `a payout is read against the nights it should be made of`() {
        val state = AppState(
            shifts = listOf(
                shift("u", "2026-11-10", uber = 50_000L),
                shift("l", "2026-11-12", lyft = 30_000L),
            ),
            payouts = listOf(
                Payout("p1", "2026-11-17", Account.UBER, 52_000L),
                Payout("p2", "2026-11-17", Account.LYFT, 25_000L),
            ),
        )
        // Uber tips are part of what the platform sends.
        val withTips = state.copy(
            shifts = state.shifts.map {
                if (it.id == "u") it.copy(uberTipsCents = 2_000L) else it
            },
        )

        val reading = PayoutCheck.read(withTips, today)
        val uber = reading.rows.first { it.platform == Account.UBER }
        val lyft = reading.rows.first { it.platform == Account.LYFT }

        assertEquals(52_000L, uber.earnedCents)
        assertEquals(52_000L, uber.paidCents)
        assertTrue(uber.settled)
        assertEquals(30_000L, lyft.earnedCents)
        assertEquals(5_000L, lyft.shortCents)
        assertFalse(lyft.settled)
        assertTrue(reading.hasMismatch)
    }

    @Test
    fun `backup repayments withheld from a payout count toward the payout check`() {
        val state = AppState(
            shifts = listOf(shift("u", "2026-11-10", uber = 50_000L)),
            payouts = listOf(Payout("p1", "2026-11-17", Account.UBER, 45_000L)),
            backupRepayments = listOf(BackupRepayment("r1", "2026-11-17", Account.UBER, 5_000L)),
        )

        val reading = PayoutCheck.read(state, today)
        val uber = reading.rows.first { it.platform == Account.UBER }

        assertEquals(45_000L, uber.paidCents)
        assertEquals(5_000L, uber.withheldCents)
        assertEquals(1, uber.withheldCount)
        assertEquals(0L, uber.varianceCents)
        assertTrue(uber.settled)
        assertEquals(5_000L, reading.withheldCents)
        assertEquals(0L, reading.varianceCents)
        assertFalse(reading.hasMismatch)

        // A payout that arrived lighter than the withheld amount still shows the rest as short.
        val lighter = state.copy(
            payouts = listOf(Payout("p1", "2026-11-17", Account.UBER, 44_000L)),
        )
        val short = PayoutCheck.read(lighter, today).rows.first { it.platform == Account.UBER }
        assertEquals(1_000L, short.shortCents)
        assertFalse(short.settled)

        // A withheld repayment from outside the pay-week window does not settle this payout.
        val outside = state.copy(
            backupRepayments = listOf(BackupRepayment("r2", "2026-09-01", Account.UBER, 5_000L)),
        )
        val missed = PayoutCheck.read(outside, today)
        assertEquals(5_000L, missed.rows.first { it.platform == Account.UBER }.shortCents)
        assertTrue(missed.hasMismatch)
    }

    @Test
    fun `a payout can only be a platform transfer`() {
        val repo = repository()
        repo.addPayout(Payout("bad", "2026-11-17", Account.CASH, 10_000L))
        repo.addPayout(Payout("good", "2026-11-17", Account.UBER, 10_000L))

        assertEquals(listOf("good"), repo.state.value.payouts.map { it.id })
        repo.deletePayout("good")
        assertTrue(repo.state.value.payouts.isEmpty())
    }

    // ---- Cash tips and adjustments -----------------------------------------------------------

    @Test
    fun `cash tips count as earnings but never as a platform tip`() {
        val night = shift(
            "n",
            "2026-11-20",
            uber = 10_000L,
            cashTips = 500L,
            adjustment = -200L,
            note = "Uber correction",
        ).copy(uberTipsCents = 1_000L)

        assertEquals(1_500L, night.tipsCents)
        assertEquals(11_300L, night.earningsCents)
        // The platform side is untouched by a note in a pocket.
        assertEquals(1_000L, night.uberTipsCents)
    }

    @Test
    fun `cash tips reach the cash balance and an adjustment the bank`() {
        val repo = repository()
        repo.setBalances(
            mapOf(Account.CASH to 1_000L, Account.BANK to 5_000L, Account.UBER to 0L, Account.LYFT to 0L),
        )
        repo.logShift(
            shift("n", "2026-11-20", uber = 8_000L, cashTips = 700L, adjustment = 300L, note = "Bonus fix"),
        )

        val after = repo.state.value
        assertEquals(1_700L, after.balance(Account.CASH))
        assertEquals(5_300L, after.balance(Account.BANK))
        assertEquals(8_000L, after.balance(Account.UBER))

        repo.deleteShift("n")
        val removed = repo.state.value
        assertEquals(1_000L, removed.balance(Account.CASH))
        assertEquals(5_000L, removed.balance(Account.BANK))
    }

    @Test
    fun `cash tips and an adjustment survive a reload`() {
        val state = AppState(
            shifts = listOf(
                shift("n", "2026-11-20", uber = 9_000L, cashTips = 450L, adjustment = -150L, note = "Short fare"),
            ),
        )
        val reloaded = BudgetStore.decode(BudgetStore.encode(state)).shifts.single()

        assertEquals(450L, reloaded.cashTipsCents)
        assertEquals(-150L, reloaded.adjustmentCents)
        assertEquals("Short fare", reloaded.adjustmentNote)
        assertEquals(9_000L + 450L - 150L, reloaded.earningsCents)
    }

    @Test
    fun `the signed adjustment field reads a minus and an empty field as zero`() {
        assertEquals(0L, com.steven.nightlybudget.ui.signedCentsOrZero(""))
        assertEquals(1_250L, com.steven.nightlybudget.ui.signedCentsOrZero("12.50"))
        assertEquals(1_250L, com.steven.nightlybudget.ui.signedCentsOrZero("+12.50"))
        assertEquals(-1_250L, com.steven.nightlybudget.ui.signedCentsOrZero("-12.50"))
        assertNull(com.steven.nightlybudget.ui.signedCentsOrZero("twelve"))
    }

    // ---- Hour of the night -------------------------------------------------------------------

    @Test
    fun `the night is read from the usual start and says when it stops paying`() {
        val state = AppState(
            settings = Settings(shiftStartHour = 20),
            shifts = listOf(
                shift(
                    "a",
                    "2026-11-20",
                    uber = 10_500L,
                    fares = listOf(
                        FareEntry("f1", atMinute = 22 * 60, cents = 5_000L),
                        FareEntry("f2", atMinute = 23 * 60, cents = 4_000L),
                        FareEntry("f3", atMinute = 0, cents = 1_000L),
                        FareEntry("f4", atMinute = 2 * 60, cents = 500L),
                    ),
                ),
                shift(
                    "b",
                    "2026-11-21",
                    uber = 3_200L,
                    fares = listOf(
                        FareEntry("g1", atMinute = 22 * 60, cents = 3_000L),
                        FareEntry("g2", atMinute = 60, cents = 200L),
                    ),
                ),
            ),
        )

        val reading = NightCurve.read(state)

        assertEquals(20, reading.points.first().hour)
        assertEquals(22, reading.bestHour)
        assertEquals(4_000L, reading.peakCents)
        // 23:00 still clears the 2,000 floor; midnight does not.
        assertEquals(23, reading.lastPayingHour)
        assertEquals(1_700L, reading.afterLastPayingCents)
        assertTrue(reading.hasReading)
        assertEquals(2, reading.timedNights)
    }

    @Test
    fun `no timed fares means no curve rather than a flat zero`() {
        val state = AppState(shifts = listOf(shift("n", "2026-11-20", uber = 9_000L)))
        val reading = NightCurve.read(state)
        assertFalse(reading.hasReading)
        assertNull(reading.bestHour)
        assertNull(reading.lastPayingHour)
    }

    // ---- Which account pays ------------------------------------------------------------------

    @Test
    fun `the named account pays when it covers the bill`() {
        val state = AppState(
            balances = mapOf(Account.BANK to 50_000L, Account.CASH to 10_000L),
            items = listOf(
                BudgetItem("rent", "Rent", 20_000L, "2026-11-30", payingAccount = Account.BANK),
            ),
        )
        val suggestion = PaySuggest.forItem(state, state.items.single(), today)

        assertEquals(mapOf(Account.BANK to 20_000L), suggestion.allocations)
        assertTrue(suggestion.coversOwed)
        assertTrue(suggestion.reason.contains("paid from"))
    }

    @Test
    fun `a short named account gives way to one that covers it`() {
        val state = AppState(
            balances = mapOf(Account.BANK to 10_000L, Account.CASH to 30_000L),
            items = listOf(
                BudgetItem("rent", "Rent", 20_000L, "2026-11-30", payingAccount = Account.BANK),
            ),
        )
        val suggestion = PaySuggest.forItem(state, state.items.single(), today)

        assertEquals(mapOf(Account.CASH to 20_000L), suggestion.allocations)
        assertTrue(suggestion.coversOwed)
    }

    @Test
    fun `a bill another account already answers for is not spent twice`() {
        val state = AppState(
            balances = mapOf(Account.BANK to 10_000L, Account.CASH to 10_000L, Account.UBER to 5_000L),
            items = listOf(
                BudgetItem("rent", "Rent", 20_000L, "2026-11-30", payingAccount = Account.BANK),
                BudgetItem("gas-card", "Gas card", 8_000L, "2026-11-27", payingAccount = Account.CASH),
            ),
        )
        val suggestion = PaySuggest.forItem(state, state.items.first(), today)

        assertEquals(20_000L, suggestion.totalCents)
        assertTrue(suggestion.coversOwed)
        assertEquals(10_000L, suggestion.allocations[Account.BANK])
        // The gas card's own money is reached into, and the sentence says so.
        assertTrue(suggestion.reason.contains("spoken for"))
    }

    @Test
    fun `money that is not there is never allocated`() {
        val state = AppState(
            items = listOf(BudgetItem("rent", "Rent", 20_000L, "2026-11-30")),
        )
        val suggestion = PaySuggest.forItem(state, state.items.single(), today)

        assertFalse(suggestion.hasSuggestion)
        assertFalse(suggestion.coversOwed)
        assertTrue(suggestion.reason.contains("still be owed"))
    }

    // ---- What survives a save ----------------------------------------------------------------

    @Test
    fun `the tax rate the car ledger and the payouts survive a reload`() {
        val state = AppState(
            settings = Settings(taxPercent = 25),
            carCosts = listOf(CarCost("c", "2026-10-02", "Battery", 18_000L, CarCostKind.REPAIR)),
            payouts = listOf(Payout("p", "2026-11-17", Account.LYFT, 32_000L)),
        )

        val reloaded = BudgetStore.decode(BudgetStore.encode(state))

        assertEquals(25, reloaded.settings.taxPercent)
        assertEquals(18_000L, reloaded.carCosts.single().cents)
        assertEquals(CarCostKind.REPAIR, reloaded.carCosts.single().kind)
        assertEquals(Account.LYFT, reloaded.payouts.single().platform)
        assertEquals(32_000L, reloaded.payouts.single().cents)
    }

    @Test
    fun `an unseen rate above the cap is clamped rather than kept`() {
        val repo = repository()
        repo.setTaxPercent(90)
        assertEquals(40, repo.state.value.settings.taxPercent)
        repo.setTaxPercent(-5)
        assertEquals(0, repo.state.value.settings.taxPercent)
    }

    @Test
    fun `the repository remembers a cost and a payout across a reload`() {
        val context = RuntimeEnvironment.getApplication()
        val first = BudgetRepository(context)
        first.addCarCost(CarCost("c", "2026-10-02", " Wheel bearing ", 21_000L, CarCostKind.REPAIR))
        first.addPayout(Payout("p", "2026-11-17", Account.UBER, 44_000L))
        first.setTaxPercent(15)

        val second = BudgetRepository(context)

        assertNotNull(second.state.value.carCosts.firstOrNull { it.id == "c" })
        assertEquals("Wheel bearing", second.state.value.carCosts.single().label)
        assertEquals(44_000L, second.state.value.payouts.single().cents)
        assertEquals(15, second.state.value.settings.taxPercent)
    }
}
