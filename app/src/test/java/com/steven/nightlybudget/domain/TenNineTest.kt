package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * The seven readings 10.9 added: measured miles, quarterly and yearly bills, the log's own gaps, a
 * bill's paying account, the night's hourly floor, a price that changed for good, and the payout that
 * lands inside the month.
 */
class TenNineTest {

    /** A Tuesday, which is also the date the other date-based tests use. */
    private val today = LocalDate.of(2026, 11, 24)

    // ---- measured miles ----------------------------------------------------

    @Test
    fun `an odometer reading becomes the night's miles`() {
        val state = AppState(
            shifts = listOf(
                Shift(id = "s1", date = "2026-11-20", uberCents = 9_000L, odometerTenths = 148_230),
            ),
        )
        val miles = Odometer.measure(state, today, 148_444)
        assertTrue(miles.measured)
        assertEquals(214, miles.tenths)
        assertEquals(LocalDate.of(2026, 11, 20), miles.from?.date)
    }

    @Test
    fun `a reading below the last one is refused rather than saved`() {
        val state = AppState(
            shifts = listOf(Shift(id = "s1", date = "2026-11-20", odometerTenths = 148_230)),
        )
        val miles = Odometer.measure(state, today, 148_000)
        assertFalse(miles.measured)
        assertEquals(0, miles.tenths)
        assertNotNull(miles.problem)
    }

    @Test
    fun `a night with no earlier reading cannot be measured`() {
        val miles = Odometer.measure(AppState(), today, 148_230)
        assertFalse(miles.measured)
        assertTrue(miles.problem!!.contains("earlier"))
    }

    @Test
    fun `the smallest reading on the day is where the night began`() {
        // A fill-up at the start of the night and the close-out reading at the end: measuring from
        // the fill-up is what makes the night's miles the night's own.
        val state = AppState(
            fillUps = listOf(
                FillUp(
                    id = "f1",
                    date = "2026-11-24",
                    odometerTenths = 148_300,
                    gallonsThousandths = 9_000,
                    costCents = 4_000L,
                ),
            ),
        )
        val miles = Odometer.measure(state, today, 148_500)
        assertEquals(200, miles.tenths)
        assertEquals(148_300, miles.from?.tenths)
    }

    @Test
    fun `the night is never measured against its own saved reading`() {
        // Re-logging a night must measure from the previous reading, not from the row it replaces.
        val state = AppState(
            shifts = listOf(
                Shift(id = "s1", date = "2026-11-20", odometerTenths = 148_000),
                Shift(id = "s2", date = "2026-11-24", odometerTenths = 148_500),
            ),
        )
        val miles = Odometer.measure(state, today, 148_900)
        assertTrue(miles.measured)
        assertEquals(900, miles.tenths)
        assertEquals(148_000, miles.from?.tenths)
    }

    // ---- the bills that come round once a year -------------------------------

    @Test
    fun `a quarterly bill keeps a month end at the month end`() {
        assertEquals(
            LocalDate.of(2027, 4, 30),
            Dates.advance(LocalDate.of(2027, 1, 31), Recurrence.QUARTERLY),
        )
    }

    @Test
    fun `a yearly bill moves a year on and lists one date a year`() {
        assertEquals(
            LocalDate.of(2029, 2, 28),
            Dates.advance(LocalDate.of(2028, 2, 29), Recurrence.YEARLY),
        )
        val registration = BudgetItem(
            id = "reg",
            name = "Registration",
            amountCents = 12_000L,
            dueDate = "2026-12-01",
            recurrence = Recurrence.YEARLY,
            repeatCount = 2,
        )
        val run = Repeat.schedule(registration)
        assertEquals(2, run.size)
        assertEquals(LocalDate.of(2027, 12, 1), run[1].date)
        assertTrue(run[1].last)
    }

    // ---- what an hour is worth ------------------------------------------------

    @Test
    fun `a night under the floor says so`() {
        val grade = NightFloor.grade(earnedCents = 7_500L, minutes = 300, floorCents = 2_500L)!!
        assertEquals(1_500L, grade.perHourCents)
        assertTrue(grade.below)
        assertTrue(grade.line.contains("under"))
    }

    @Test
    fun `no floor leaves the night ungraded`() {
        assertNull(NightFloor.grade(earnedCents = 7_500L, minutes = 300, floorCents = 0L))
        // No hours is not a bad night, it is an unmeasured one.
        assertNull(NightFloor.grade(earnedCents = 7_500L, minutes = 0, floorCents = 2_500L))
    }

    // ---- a price that changed for good ---------------------------------------

    private fun payment(id: String, cents: Long, at: Long) = MoneyActivity(
        id = id,
        recordedAtMillis = at,
        description = "Payment",
        changes = mapOf(Account.BANK to -cents),
        itemId = "rent",
    )

    @Test
    fun `three payments at a new price are drift`() {
        val rent = BudgetItem(id = "rent", name = "Rent", amountCents = 120_000L)
        val state = AppState(
            items = listOf(rent),
            activity = listOf(
                payment("a3", 121_500L, 3_000L),
                payment("a2", 121_500L, 2_000L),
                payment("a1", 121_500L, 1_000L),
            ),
        )
        val drift = BillDrift.forItem(state, rent)!!
        assertEquals(121_500L, drift.paidCents)
        assertEquals(1_500L, drift.differenceCents)
    }

    @Test
    fun `two payments are not a price change`() {
        val rent = BudgetItem(id = "rent", name = "Rent", amountCents = 120_000L)
        val state = AppState(
            items = listOf(rent),
            activity = listOf(payment("a2", 121_500L, 2_000L), payment("a1", 121_500L, 1_000L)),
        )
        assertNull(BillDrift.forItem(state, rent))
    }

    // ---- what the readings are missing ---------------------------------------

    @Test
    fun `a night without miles or hours is named`() {
        val state = AppState(
            shifts = listOf(Shift(id = "s1", date = "2026-11-20", uberCents = 10_000L)),
            settings = Settings(payoutDay = DayOfWeek.MONDAY),
        )
        val reading = Coverage.read(state, today)
        assertFalse(reading.complete)
        assertTrue(reading.gaps.any { it.title == "Miles" })
        assertTrue(reading.gaps.any { it.title == "Hours" })
    }

    @Test
    fun `a complete night leaves nothing to name but the balance check`() {
        val state = AppState(
            shifts = listOf(
                Shift(
                    id = "s1",
                    date = "2026-11-20",
                    uberCents = 10_000L,
                    milesTenths = 210,
                    minutes = 300,
                ),
            ),
            settings = Settings(
                payoutDay = DayOfWeek.MONDAY,
                lastReconciledMillis = 1L,
            ),
        )
        val reading = Coverage.read(state, today)
        assertFalse(reading.gaps.any { it.title == "Miles" })
        assertFalse(reading.gaps.any { it.title == "Hours" })
    }

    // ---- which account pays, and what lands -----------------------------------

    @Test
    fun `a bill that names its account warns before that account dips`() {
        val rent = BudgetItem(
            id = "rent",
            name = "Rent",
            amountCents = 100_000L,
            dueDate = "2026-11-27",
            payingAccount = Account.BANK,
        )
        val state = AppState(
            items = listOf(rent),
            balances = mapOf(Account.BANK to 40_000L, Account.UBER to 200_000L),
        )
        val projection = Projection.read(state, Horizon.read(state, today), today)
        // The total covers it, which is exactly why a single pot misses the bounced payment.
        assertNull(projection.short)
        assertEquals(Account.BANK, projection.dipped?.account)
        assertEquals(-60_000L, projection.dipDay?.balanceCents)
        assertEquals(Account.UBER, projection.dipCover?.account)
    }

    @Test
    fun `pending money lands on the payout day instead of being invisible`() {
        val phone = BudgetItem(
            id = "phone",
            name = "Phone",
            amountCents = 60_000L,
            dueDate = "2026-12-02",
        )
        val waiting = AppState(
            items = listOf(phone),
            balances = mapOf(Account.BANK to 10_000L, Account.UBER to 80_000L),
            pending = mapOf(Account.UBER to 80_000L),
            settings = Settings(pendingEnabled = true, payoutDay = DayOfWeek.MONDAY),
        )
        val projection = Projection.read(waiting, Horizon.read(waiting, today), today)
        assertEquals(80_000L, projection.arrivalsCents)
        assertEquals(LocalDate.of(2026, 11, 30), projection.arrivalsOn)
        assertNull(projection.short)

        // With pending switched off the same document has nothing arriving, so the bill is short:
        // the reading must not invent money that is already counted in the balance.
        val spendable = waiting.copy(balances = mapOf(Account.BANK to 10_000L), settings = waiting.settings.copy(pendingEnabled = false))
        val flat = Projection.read(spendable, Horizon.read(spendable, today), today)
        assertNull(flat.arrivalsOn)
        assertNotNull(flat.short)
    }
}
