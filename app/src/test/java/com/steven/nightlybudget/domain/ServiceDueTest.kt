package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ServiceDueTest {

    private val today = LocalDate.of(2026, 12, 27)

    private fun day(daysAgo: Long): String = Dates.key(today.minusDays(daysAgo))

    private fun state(
        intervalMiles: Int = 0,
        lastServiceMiles: Int = 0,
        lastServiceDate: LocalDate? = null,
        fillUps: List<FillUp> = emptyList(),
        shifts: List<Shift> = emptyList(),
    ) = AppState(
        fillUps = fillUps,
        shifts = shifts,
        settings = Settings(
            serviceIntervalMiles = intervalMiles,
            lastServiceMiles = lastServiceMiles,
            lastServiceDate = lastServiceDate?.let { Dates.key(it) }.orEmpty(),
        ),
    )

    private fun fill(daysAgo: Long, odometerTenths: Int) = FillUp(
        id = "f$daysAgo-$odometerTenths",
        date = day(daysAgo),
        odometerTenths = odometerTenths,
        gallonsThousandths = 1_000,
        costCents = 4_000L,
    )

    private fun night(daysAgo: Long, odometerTenths: Int) = Shift(
        id = "s$daysAgo-$odometerTenths",
        date = day(daysAgo),
        uberCents = 5_000L,
        odometerTenths = odometerTenths,
    )

    @Test
    fun `a zero interval turns tracking off`() {
        val reading = ServiceDue.read(
            state(intervalMiles = 0, lastServiceMiles = 100_000, fillUps = listOf(fill(1, 1_010_000))),
            today,
        )
        assertEquals(ServiceState.OFF, reading.state)
        assertFalse(reading.isTracked)
        assertFalse(reading.hasMeasurement)
        assertNull(reading.milesSinceLabel)
        assertNull(reading.milesUntilLabel)
        assertTrue(reading.message.contains("off", ignoreCase = true))
    }

    @Test
    fun `without the last service odometer it asks for that reading`() {
        val reading = ServiceDue.read(
            state(intervalMiles = 5_000, lastServiceMiles = 0, fillUps = listOf(fill(0, 1_000_000))),
            today,
        )
        assertEquals(ServiceState.NEED_READING, reading.state)
        assertFalse(reading.hasMeasurement)
        assertEquals(1_000_000, reading.latestOdometer?.tenths)
        assertTrue(reading.message.contains("last service"))
    }

    @Test
    fun `without any odometer reading it says where readings come from`() {
        val reading = ServiceDue.read(
            state(intervalMiles = 5_000, lastServiceMiles = 100_000),
            today,
        )
        assertEquals(ServiceState.NEED_READING, reading.state)
        assertNull(reading.latestOdometer)
        assertNull(reading.latestReadingLabel)
        assertTrue(reading.message.contains("fill-up"))
    }

    @Test
    fun `a reading below the last service reading asks for a newer one`() {
        val reading = ServiceDue.read(
            state(
                intervalMiles = 5_000,
                lastServiceMiles = 100_000,
                fillUps = listOf(fill(1, 990_000)), // 99,000.0 mi
            ),
            today,
        )
        assertEquals(ServiceState.NEED_READING, reading.state)
        assertFalse(reading.hasMeasurement)
        assertTrue(reading.message.contains("below"))
        assertTrue(reading.message.contains("99,000.0 mi"))
        assertTrue(reading.message.contains("100,000.0 mi"))
    }

    @Test
    fun `a single reading with plenty of miles left reads as ok and undated`() {
        // 102,420.5 mi against 100,000.0 at the last service is 2,420.5 mi since, 2,579.5 mi left.
        val reading = ServiceDue.read(
            state(
                intervalMiles = 5_000,
                lastServiceMiles = 100_000,
                fillUps = listOf(fill(0, 1_024_205)),
            ),
            today,
        )
        assertEquals(ServiceState.OK, reading.state)
        assertTrue(reading.hasMeasurement)
        assertEquals(24_205, reading.milesSinceServiceTenths)
        assertEquals(25_795, reading.milesUntilDueTenths)
        assertEquals("2,420.5 mi", reading.milesSinceLabel)
        assertEquals("2,579.5 mi left", reading.milesUntilLabel)
        assertTrue(reading.latestReadingLabel!!.startsWith("102,420.5 mi on "))
        assertTrue(reading.latestReadingLabel!!.endsWith("(a fill-up)"))
        assertEquals(0, reading.milesPerDayTenths)
        assertNull(reading.estimatedDaysLeft)
        assertNull(reading.estimatedDate)
        assertNull(reading.rateLabel)
        assertTrue(reading.message.contains("2,579.5 mi until service"))
    }

    @Test
    fun `within 500 miles the service reads as due soon`() {
        val reading = ServiceDue.read(
            state(
                intervalMiles = 5_000,
                lastServiceMiles = 100_000,
                fillUps = listOf(fill(0, 1_047_000)), // 104,700.0 mi, 4,700.0 since
            ),
            today,
        )
        assertEquals(ServiceState.DUE_SOON, reading.state)
        assertTrue(reading.isDueSoon)
        assertEquals(3_000, reading.milesUntilDueTenths)
        assertEquals("300.0 mi left", reading.milesUntilLabel)
    }

    @Test
    fun `within 14 estimated days the service reads as due soon even with 600 miles left`() {
        // 500 mi over 10 days is 50 mi/day. 600 mi left is 12 days at that rate.
        val reading = ServiceDue.read(
            state(
                intervalMiles = 1_100,
                lastServiceMiles = 100_000,
                fillUps = listOf(
                    fill(10, 1_000_000), // 100,000.0 mi
                    fill(0, 1_005_000), // 100,500.0 mi
                ),
            ),
            today,
        )
        assertEquals(ServiceState.DUE_SOON, reading.state)
        assertEquals(6_000, reading.milesUntilDueTenths) // 600.0 mi, above the 500-mile rule
        assertEquals(500, reading.milesPerDayTenths) // 50.0 mi/day
        assertEquals(12, reading.estimatedDaysLeft)
        assertEquals(today.plusDays(12), reading.estimatedDate)
        assertEquals("50.0 mi/day", reading.rateLabel)
        assertEquals(Dates.withYear(today.plusDays(12)), reading.estimatedDateLabel)
        assertTrue(reading.message.contains("around ${Dates.withYear(today.plusDays(12))}"))
    }

    @Test
    fun `with a rate and plenty left it reads as ok with a dated estimate`() {
        // 500 mi over 10 days is 50 mi/day; 1,500 mi left is 30 days.
        val reading = ServiceDue.read(
            state(
                intervalMiles = 2_000,
                lastServiceMiles = 100_000,
                fillUps = listOf(
                    fill(10, 1_000_000),
                    fill(0, 1_005_000),
                ),
            ),
            today,
        )
        assertEquals(ServiceState.OK, reading.state)
        assertEquals(15_000, reading.milesUntilDueTenths)
        assertEquals(500, reading.milesPerDayTenths)
        assertEquals(30, reading.estimatedDaysLeft)
        assertEquals(today.plusDays(30), reading.estimatedDate)
    }

    @Test
    fun `once the interval is used up the service is overdue`() {
        val reading = ServiceDue.read(
            state(
                intervalMiles = 5_000,
                lastServiceMiles = 100_000,
                fillUps = listOf(fill(0, 1_052_000)), // 105,200.0 mi, 5,200.0 since
            ),
            today,
        )
        assertEquals(ServiceState.OVERDUE, reading.state)
        assertTrue(reading.isOverdue)
        assertEquals(52_000, reading.milesSinceServiceTenths)
        assertEquals(-2_000, reading.milesUntilDueTenths)
        assertEquals("200.0 mi past due", reading.milesUntilLabel)
        assertTrue(reading.message.contains("Service is due"))
        assertTrue(reading.message.contains("past the 5000-mile interval"))
        assertNull(reading.estimatedDaysLeft)
        assertNull(reading.estimatedDate)
    }

    @Test
    fun `readings three days apart are too short a stretch for a miles-per-day rate`() {
        val reading = ServiceDue.read(
            state(
                intervalMiles = 2_000,
                lastServiceMiles = 100_000,
                fillUps = listOf(
                    fill(3, 1_000_000),
                    fill(0, 1_001_000),
                ),
            ),
            today,
        )
        assertEquals(ServiceState.OK, reading.state)
        assertEquals(0, reading.milesPerDayTenths)
        assertNull(reading.estimatedDaysLeft)
        assertNull(reading.estimatedDate)
        assertNull(reading.rateLabel)
    }

    @Test
    fun `the rate uses readings from the last service date onward`() {
        // An older reading 30 days back would triple the apparent daily mileage. Only the readings
        // since the service date (10 days back) describe this car now: 1,000 mi over 10 days.
        val reading = ServiceDue.read(
            state(
                intervalMiles = 2_500,
                lastServiceMiles = 100_000,
                lastServiceDate = today.minusDays(10),
                fillUps = listOf(
                    fill(30, 900_000), // before the last service; ignored for the rate
                    fill(10, 1_000_000), // 100,000.0 mi, the last service reading
                    fill(0, 1_010_000), // 101,000.0 mi
                ),
            ),
            today,
        )
        assertEquals(1_000, reading.milesPerDayTenths) // 100.0 mi/day
        assertEquals("100.0 mi/day", reading.rateLabel)
        assertEquals(10_000, reading.milesSinceServiceTenths)
        assertEquals(15_000, reading.milesUntilDueTenths)
        assertEquals(15, reading.estimatedDaysLeft)
        assertEquals(today.plusDays(15), reading.estimatedDate)
        assertEquals(ServiceState.OK, reading.state)
    }

    @Test
    fun `the highest reading on the newest day is the current odometer`() {
        val reading = ServiceDue.read(
            state(
                intervalMiles = 5_000,
                lastServiceMiles = 100_000,
                fillUps = listOf(
                    fill(1, 1_000_000),
                    fill(0, 1_020_000),
                    fill(0, 1_025_000),
                ),
                shifts = listOf(night(0, 1_022_000)),
            ),
            today,
        )
        assertEquals(1_025_000, reading.latestOdometer?.tenths)
        assertEquals(25_000, reading.milesSinceServiceTenths)
        assertEquals(25_000, reading.milesUntilDueTenths)
    }

    @Test
    fun `a logged night can be the newest reading`() {
        val reading = ServiceDue.read(
            state(
                intervalMiles = 5_000,
                lastServiceMiles = 100_000,
                fillUps = listOf(fill(20, 1_000_000)),
                shifts = listOf(night(2, 1_010_000)),
            ),
            today,
        )
        assertEquals(today.minusDays(2), reading.latestOdometer?.date)
        assertEquals("a logged night", reading.latestOdometer?.source)
        assertEquals(10_000, reading.milesSinceServiceTenths)
    }
}
