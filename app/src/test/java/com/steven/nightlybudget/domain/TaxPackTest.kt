package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * The quarterly tax pack, the paid-through date on the tax envelope, and the 1099-K check.
 */
class TaxPackTest {
    private val today: LocalDate = LocalDate.of(2026, 11, 20)

    private fun shift(
        id: String,
        date: String,
        uber: Long = 0L,
        lyft: Long = 0L,
        uberTips: Long = 0L,
        lyftTips: Long = 0L,
        miles: Int = 0,
        gas: Long = 0L,
        note: String = "",
    ) = Shift(
        id = id,
        date = date,
        uberCents = uber,
        lyftCents = lyft,
        uberTipsCents = uberTips,
        lyftTipsCents = lyftTips,
        milesTenths = miles,
        gasCents = gas,
        note = note,
    )

    private fun sampleState() = AppState(
        settings = Settings(taxPercent = 20),
        shifts = listOf(
            shift("q4a", "2026-10-05", uber = 100_000L, lyft = 20_000L, uberTips = 5_000L, miles = 1_200),
            shift("q4b", "2026-11-20", uber = 50_000L, miles = 800, note = "Airport, \"long\"\nride"),
            shift("q3", "2026-09-30", uber = 99_000L, miles = 500),
        ),
        fillUps = listOf(
            FillUp("f1", "2026-11-01", gallonsThousandths = 8_500, costCents = 4_000L),
            FillUp("f2", "2026-09-01", gallonsThousandths = 8_000, costCents = 3_000L),
        ),
        carCosts = listOf(
            CarCost("c1", "2026-10-12", "Rear pads", 30_000L, CarCostKind.REPAIR),
            CarCost("c2", "2026-11-02", "Four tyres", 20_000L, CarCostKind.TYRES),
            CarCost("c3", "2026-09-15", "Old service", 15_000L, CarCostKind.SERVICE),
        ),
    )

    // ---- Quarter -------------------------------------------------------------------------------

    @Test
    fun `a date maps to its calendar quarter and quarters step across years`() {
        assertEquals(TaxQuarter(2026, 1), TaxQuarter.of(LocalDate.of(2026, 1, 1)))
        assertEquals(TaxQuarter(2026, 2), TaxQuarter.of(LocalDate.of(2026, 6, 30)))
        assertEquals(TaxQuarter(2026, 4), TaxQuarter.of(LocalDate.of(2026, 12, 31)))
        assertEquals(LocalDate.of(2026, 1, 1), TaxQuarter.of(2026, 1).start)
        assertEquals(LocalDate.of(2026, 3, 31), TaxQuarter.of(2026, 1).end)
        assertEquals(LocalDate.of(2026, 6, 30), TaxQuarter.of(2026, 2).end)
        assertEquals(TaxQuarter(2025, 4), TaxQuarter.of(2026, 1).previous())
        assertEquals(TaxQuarter(2027, 1), TaxQuarter.of(2026, 4).next())
        assertEquals(LocalDate.of(2025, 12, 31), TaxQuarter.of(2026, 1).previous().end)
        assertEquals("Q3 2026", TaxQuarter.of(LocalDate.of(2026, 8, 15)).label)
        // A bad quarter number is clamped, not allowed to reach LocalDate.of with month 0 or 13.
        assertEquals(4, TaxQuarter.of(2026, 9).quarter)
        assertEquals(1, TaxQuarter.of(2026, 0).quarter)
    }

    // ---- Tax pack ------------------------------------------------------------------------------

    @Test
    fun `the pack sums one quarter and leaves the other quarters out`() {
        val pack = TaxPackBuilder.build(sampleState(), TaxQuarter.of(2026, 4))

        assertTrue(pack.hasData)
        assertEquals(2, pack.nights)
        assertEquals(175_000L, pack.grossCents)
        assertEquals(5_000L, pack.tipsCents)
        assertEquals(155_000L, pack.platformGross[Account.UBER])
        assertEquals(20_000L, pack.platformGross[Account.LYFT])
        assertEquals(0L, pack.platformGross[Account.DOORDASH])
        assertEquals(2_000, pack.milesTenths)
        assertEquals("200.0 mi", pack.milesLabel)
        assertEquals(4_000L, pack.gasCents)
        assertEquals(50_000L, pack.carCostsCents)
        assertEquals(listOf(CarCostKind.REPAIR, CarCostKind.TYRES), pack.carCostsByKind.map { it.kind })
        assertEquals(30_000L, pack.carCostsByKind.first().cents)
        assertEquals(20, pack.setAsidePercent)
        assertEquals(35_000L, pack.setAsideCents)
        assertEquals(2, pack.shifts.size)
        assertEquals(1, pack.fillUps.size)
        assertEquals(2, pack.carCosts.size)
    }

    @Test
    fun `fuel logged on a night and at the pump on the same date is counted once`() {
        val state = AppState(
            shifts = listOf(
                shift("a", "2026-11-01", uber = 10_000L, gas = 1_500L),
                shift("b", "2026-11-02", uber = 10_000L, gas = 1_000L),
            ),
            fillUps = listOf(
                FillUp("f1", "2026-11-01", gallonsThousandths = 8_000, costCents = 4_000L),
            ),
        )

        val pack = TaxPackBuilder.build(state, TaxQuarter.of(2026, 4))

        // Nov 1 uses the pump receipt; Nov 2 has only the gas typed on the night.
        assertEquals(5_000L, pack.gasCents)
    }

    @Test
    fun `an empty quarter says so instead of dressing zeros as a report`() {
        val pack = TaxPackBuilder.build(AppState(), TaxQuarter.of(2026, 1))

        assertFalse(pack.hasData)
        assertEquals(0, pack.nights)
        assertEquals(0L, pack.grossCents)
        assertEquals(0L, pack.setAsideCents)
        val csv = TaxPackBuilder.csv(pack)
        assertTrue(csv.startsWith("section,date,label,amount_cents,miles_tenths,note"))
        assertTrue(csv.contains("Empty quarter"))
        assertFalse(csv.contains("night,"))
        val summary = TaxPackBuilder.summary(pack)
        assertTrue(summary.contains("Nothing logged for Q1 2026."))
        assertTrue(summary.contains("No shifts, fill-ups or car costs have been logged for this quarter."))
    }

    @Test
    fun `csv carries the summary, the nights, the costs and escaped notes`() {
        val pack = TaxPackBuilder.build(sampleState(), TaxQuarter.of(2026, 4))
        val csv = TaxPackBuilder.csv(pack)

        assertTrue(csv.startsWith("section,date,label,amount_cents,miles_tenths,note"))
        assertTrue(csv.contains("summary,,Total earnings (with tips),175000,0,"))
        assertTrue(csv.contains("summary,,  of which tips,5000,0,"))
        assertTrue(csv.contains("summary,,Uber gross (with tips),155000,0,"))
        assertTrue(csv.contains("summary,,Business miles,0,2000,"))
        assertTrue(csv.contains("summary,,Fuel,4000,0,"))
        assertTrue(csv.contains("summary,,Car costs,50000,0,"))
        assertTrue(csv.contains("summary,,Tax set aside,35000,0,Driver's own rate: 20% of total earnings"))
        assertTrue(csv.contains("night,2026-10-05,Uber 105000/Lyft 20000,125000,1200,tips 5000"))
        assertTrue(csv.contains("\"Airport, \"\"long\"\"\nride\""))
        assertTrue(csv.contains("fillup,2026-11-01,Bank,4000,0,Fuel"))
        assertTrue(csv.contains("car_cost,2026-11-02,Four tyres,20000,0,Tyres"))
        assertTrue(csv.contains("note,,What this file is,0,0,"))
        assertTrue(csv.contains("No mileage rate"))
        // Other quarters stay out of the file.
        assertFalse(csv.contains("2026-09-30"))
        assertFalse(csv.contains("2026-09-01"))
        assertFalse(csv.contains("2026-09-15"))
    }

    @Test
    fun `summary names the figures and keeps the rate with the driver`() {
        val pack = TaxPackBuilder.build(sampleState(), TaxQuarter.of(2026, 4))
        val summary = TaxPackBuilder.summary(pack)

        assertTrue(summary.contains("Q4 2026"))
        assertTrue(summary.contains("Total earnings    $1,750.00"))
        assertTrue(summary.contains("of which tips   $50.00"))
        assertTrue(summary.contains("Business miles    200.0 mi"))
        assertTrue(summary.contains("Fuel              $40.00"))
        assertTrue(summary.contains("Car costs         $500.00"))
        assertTrue(summary.contains("Tax set aside      $350.00 (20% of total earnings)"))
        assertTrue(summary.contains("No mileage rate, deduction or tax bracket is worked out here"))
    }

    @Test
    fun `zero tax percent leaves the set aside out of the pack`() {
        val state = sampleState().copy(settings = Settings(taxPercent = 0))
        val pack = TaxPackBuilder.build(state, TaxQuarter.of(2026, 4))

        assertEquals(0L, pack.setAsideCents)
        assertFalse(TaxPackBuilder.csv(pack).contains("Tax set aside"))
        assertTrue(TaxPackBuilder.summary(pack).contains("Tax set aside      off"))
    }

    // ---- Mileage log ---------------------------------------------------------------------------

    @Test
    fun `the mileage log keeps only quarter dates with miles sorted and summed by date`() {
        val state = AppState(
            shifts = listOf(
                shift("late", "2026-11-20", uber = 10_000L, miles = 800),
                shift("early", "2026-10-05", uber = 10_000L, miles = 1_200),
                shift("sameDay", "2026-10-05", uber = 5_000L, miles = 300),
                shift("noMiles", "2026-10-06", uber = 5_000L, miles = 0),
                shift("otherQuarter", "2026-09-30", uber = 9_000L, miles = 500),
            ),
        )

        val pack = TaxPackBuilder.build(state, TaxQuarter.of(2026, 4))

        assertEquals(2, pack.mileage.size)
        assertEquals(MileageRow(LocalDate.of(2026, 10, 5), 1_500), pack.mileage[0])
        assertEquals(MileageRow(LocalDate.of(2026, 11, 20), 800), pack.mileage[1])
        assertEquals("150.0 mi", pack.mileage[0].label)
        // Dates with no miles recorded have no row.
        assertFalse(pack.mileage.any { it.date == LocalDate.of(2026, 10, 6) })
        assertFalse(pack.mileage.any { it.date == LocalDate.of(2026, 9, 30) })
        assertEquals(pack.milesTenths, pack.mileage.sumOf { it.milesTenths })
    }

    @Test
    fun `csv and summary carry the same mileage log and the total agrees with business miles`() {
        val pack = TaxPackBuilder.build(sampleState(), TaxQuarter.of(2026, 4))
        val csv = TaxPackBuilder.csv(pack)
        val summary = TaxPackBuilder.summary(pack)

        assertEquals(listOf(LocalDate.of(2026, 10, 5), LocalDate.of(2026, 11, 20)), pack.mileage.map { it.date })
        assertEquals(1_200, pack.mileage[0].milesTenths)
        assertEquals(800, pack.mileage[1].milesTenths)
        assertEquals(pack.milesTenths, pack.mileage.sumOf { it.milesTenths })

        assertTrue(csv.contains("mileage_log,,Mileage log,0,0,"))
        assertTrue(csv.contains("mileage_log,2026-10-05,Miles,0,1200,120.0 mi"))
        assertTrue(csv.contains("mileage_log,2026-11-20,Miles,0,800,80.0 mi"))
        assertTrue(csv.contains("mileage_log,,Total miles,0,2000,200.0 mi"))
        // No rate or deduction is added anywhere in the log.
        assertTrue(csv.contains("No mileage rate"))
        assertFalse(csv.contains("Deduction"))

        assertTrue(summary.contains("Miles by date\n  2026-10-05    120.0 mi\n  2026-11-20    80.0 mi\n  Total           200.0 mi"))
        assertTrue(summary.contains("Business miles    200.0 mi"))
        // Other quarters never reach the log.
        assertFalse(csv.contains("mileage_log,2026-09-30"))
    }

    @Test
    fun `a quarter with no logged miles has no mileage rows in csv or summary`() {
        val state = AppState(
            fillUps = listOf(FillUp("f1", "2026-11-01", gallonsThousandths = 8_500, costCents = 4_000L)),
        )

        val pack = TaxPackBuilder.build(state, TaxQuarter.of(2026, 4))
        val csv = TaxPackBuilder.csv(pack)
        val summary = TaxPackBuilder.summary(pack)

        assertTrue(pack.mileage.isEmpty())
        assertFalse(csv.contains("mileage_log"))
        assertFalse(summary.contains("Miles by date"))
        assertTrue(csv.contains("summary,,Business miles,0,0,"))
        assertFalse(csv.contains("Total miles"))
    }

    // ---- Tax envelope with a recorded payment --------------------------------------------------

    @Test
    fun `a recorded tax payment moves the envelope start the day after it`() {
        val state = AppState(
            settings = Settings(taxPercent = 20, taxPaidThrough = "2026-11-15"),
            shifts = listOf(
                shift("paid", "2026-11-10", uber = 50_000L),
                shift("after", "2026-11-16", uber = 10_000L),
            ),
        )

        val reading = Tax.reading(state, today)

        assertEquals(LocalDate.of(2026, 11, 16), reading.periodStart)
        assertEquals(10_000L, reading.grossCents)
        assertEquals(2_000L, reading.setAsideCents)
    }

    @Test
    fun `payments recorded through today leave nothing to set aside`() {
        val state = AppState(
            settings = Settings(taxPercent = 20, taxPaidThrough = "2026-11-20"),
            shifts = listOf(shift("today", "2026-11-20", uber = 10_000L)),
        )

        val reading = Tax.reading(state, today)

        assertEquals(LocalDate.of(2026, 11, 21), reading.periodStart)
        assertEquals(0L, reading.grossCents)
        assertEquals(0L, reading.setAsideCents)
        assertFalse(reading.hasEarnings)
    }

    @Test
    fun `an older paid-through date never moves the start before the last deadline`() {
        val state = AppState(
            settings = Settings(taxPercent = 20, taxPaidThrough = "2026-09-01"),
            shifts = listOf(shift("nov", "2026-11-01", uber = 10_000L)),
        )

        val reading = Tax.reading(state, today)

        assertEquals(LocalDate.of(2026, 9, 16), reading.periodStart)
        assertEquals(10_000L, reading.grossCents)
    }

    @Test
    fun `a damaged paid-through date is ignored`() {
        val state = AppState(
            settings = Settings(taxPercent = 20, taxPaidThrough = "not-a-date"),
            shifts = listOf(shift("nov", "2026-11-01", uber = 10_000L)),
        )

        val reading = Tax.reading(state, today)

        assertEquals(LocalDate.of(2026, 9, 16), reading.periodStart)
        assertEquals(10_000L, reading.grossCents)
    }

    // ---- 1099-K check --------------------------------------------------------------------------

    private fun formState() = AppState(
        shifts = listOf(
            shift("u", "2026-02-01", uber = 40_000L, uberTips = 2_000L),
            shift("l", "2026-12-31", lyft = 10_000L, lyftTips = 1_000L),
            shift("old", "2025-12-31", uber = 99_000L),
            shift("next", "2027-01-01", uber = 77_000L),
        ),
    )

    @Test
    fun `logged gross counts one year and includes tips`() {
        val state = formState()

        assertEquals(42_000L, Form1099K.loggedGross(state, Account.UBER, 2026))
        assertEquals(11_000L, Form1099K.loggedGross(state, Account.LYFT, 2026))
        assertEquals(99_000L, Form1099K.loggedGross(state, Account.UBER, 2025))
        assertEquals(0L, Form1099K.loggedGross(state, Account.LYFT, 2025))
    }

    @Test
    fun `a form within one dollar of the log matches`() {
        val result = Form1099K.check(
            formState(),
            2026,
            mapOf(Account.UBER to 42_000L, Account.LYFT to 11_100L),
        )

        assertEquals(Tax1099Line.Verdict.MATCH, result.lines[0].verdict)
        assertEquals(Tax1099Line.Verdict.MATCH, result.lines[1].verdict)
        assertEquals(100L, result.lines[1].differenceCents)
        assertEquals("Matches the logged nights", Form1099K.verdictText(result.lines[0]))
        assertTrue(result.hasAny)
    }

    @Test
    fun `a form above or below the log says which side is short`() {
        val result = Form1099K.check(
            formState(),
            2026,
            mapOf(Account.UBER to 44_000L, Account.LYFT to 9_000L),
        )

        val uber = result.lines[0]
        val lyft = result.lines[1]
        assertEquals(2_000L, uber.differenceCents)
        assertEquals(Tax1099Line.Verdict.LOGGED_LOWER, uber.verdict)
        assertEquals("Logged nights are $20.00 lower than this form", Form1099K.verdictText(uber))
        assertEquals(-2_000L, lyft.differenceCents)
        assertEquals(Tax1099Line.Verdict.LOGGED_HIGHER, lyft.verdict)
        assertEquals("Logged nights are $20.00 higher than this form", Form1099K.verdictText(lyft))
    }

    @Test
    fun `a blank or negative form amount is not treated as entered`() {
        val blank = Form1099K.check(
            formState(),
            2026,
            mapOf(Account.UBER to null, Account.LYFT to null),
        )
        assertFalse(blank.hasAny)
        assertEquals(Tax1099Line.Verdict.NOT_ENTERED, blank.lines[0].verdict)
        assertEquals(Tax1099Line.Verdict.NOT_ENTERED, blank.lines[1].verdict)
        assertEquals(null, blank.lines[0].differenceCents)
        assertEquals("No form amount entered", Form1099K.verdictText(blank.lines[0]))

        val onlyUber = Form1099K.check(
            formState(),
            2026,
            mapOf(Account.UBER to 42_000L, Account.LYFT to null),
        )
        assertTrue(onlyUber.hasAny)
        assertEquals(Tax1099Line.Verdict.MATCH, onlyUber.lines[0].verdict)
        assertEquals(Tax1099Line.Verdict.NOT_ENTERED, onlyUber.lines[1].verdict)

        val negative = Form1099K.check(
            formState(),
            2026,
            mapOf(Account.UBER to -5L, Account.LYFT to 11_000L),
        )
        assertEquals(Tax1099Line.Verdict.NOT_ENTERED, negative.lines[0].verdict)
        assertEquals(Tax1099Line.Verdict.MATCH, negative.lines[1].verdict)
    }
}
