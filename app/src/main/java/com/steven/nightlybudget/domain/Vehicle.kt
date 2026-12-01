package com.steven.nightlybudget.domain

import java.time.LocalDate

/**
 * What the car costs to run, read the way the driver actually pays for it.
 *
 * A gas car is priced from the pump: only a measured miles-per-gallon reading between two full tanks
 * can give a cost per mile, which is why that number is blank until there is one. An electric car is
 * priced from the charger instead: the rate per kWh and the car's miles per kWh are both numbers the
 * driver knows, so the per-mile figure is exact from the first entry and never guessed.
 *
 * The rental allowance is separate: a rental week includes so many miles, and anything beyond them
 * is billed per mile. It is measured over the same pay week the rest of the app uses, so the figure
 * on screen matches the week the driver is being charged for.
 */
data class VehicleReading(
    val energyPerMileCents: Long,
    val electric: Boolean,
    val rentalAllowanceTenths: Int,
    val rentalUsedTenths: Int,
    val rentalOverageCents: Long,
    /**
     * A mile of wear beyond fuel: maintenance, tyres, insurance, washes. Fuel is what a night spends
     * at the pump; this is what the car quietly spends just by being driven, and a net figure that
     * leaves it out flatters every night by a few dollars.
     */
    val wearPerMileCents: Long = 0L,
) {
    val hasEnergy: Boolean get() = energyPerMileCents > 0L
    val hasWear: Boolean get() = wearPerMileCents > 0L
    val allInPerMileCents: Long get() = energyPerMileCents + wearPerMileCents

    /** What [tenths] of a mile cost at the all-in rate, in whole cents. */
    fun costFor(tenths: Int): Long = tenths.toLong() * allInPerMileCents / 10L

    /** The all-in cost of the miles logged in this pay week. */
    val weekCostCents: Long get() = costFor(rentalUsedTenths)
    val hasRental: Boolean get() = rentalAllowanceTenths > 0
    val rentalRemainingTenths: Int get() = (rentalAllowanceTenths - rentalUsedTenths).coerceAtLeast(0)
    val rentalOverTenths: Int get() = (rentalUsedTenths - rentalAllowanceTenths).coerceAtLeast(0)
    val rentalUsedShare: Float
        get() = if (rentalAllowanceTenths <= 0) 0f
        else (rentalUsedTenths.toFloat() / rentalAllowanceTenths).coerceIn(0f, 1f)
}

object Vehicle {
    /**
     * Cents per mile from a charger: 30c/kWh at 3.0 mi/kWh is 10c/mi. Both inputs are per-unit
     * prices, so the result is exact in integer cents rather than a rounded float.
     */
    fun electricPerMileCents(kwhRateCents: Long, milesPerKwhTenths: Int): Long =
        if (kwhRateCents <= 0L || milesPerKwhTenths <= 0) 0L
        else kwhRateCents * 10L / milesPerKwhTenths

    /**
     * A year of upkeep over the miles that year covers: $2,400 over 30,000 miles is 8c a mile. Both
     * are the driver's own numbers, and the division keeps whole cents per mile.
     */
    fun wearPerMileCents(yearCents: Long, yearMilesTenths: Int): Long =
        if (yearCents <= 0L || yearMilesTenths <= 0) 0L
        else yearCents * 10L / yearMilesTenths

    /**
     * Everything a mile costs: energy plus wear. The night receipt and the week read this, so the
     * figure that decides whether to drive is the same one the Money tab shows.
     */
    fun allInPerMileCents(state: AppState, gasPerMileCents: Long = 0L): Long {
        val settings = state.settings
        val energy = if (settings.electricVehicle) {
            electricPerMileCents(settings.kwhRateCents, settings.milesPerKwhTenths)
        } else {
            gasPerMileCents
        }
        return energy + wearPerMileCents(settings.carYearlyCents, settings.carYearlyMilesTenths)
    }

    /**
     * Miles past a rental's allowance over [start]..[end], billed at the per-mile rate. The same
     * arithmetic the Money card uses, but for any pay week, so a week's spending can include the
     * invoice the rental company will actually send.
     */
    fun rentalOverageCents(state: AppState, start: LocalDate, end: LocalDate): Long {
        val settings = state.settings
        if (settings.rentalMilesTenths <= 0 || settings.rentalOverageCents <= 0L) return 0L
        val used = state.shifts.sumOf { shift ->
            val date = Dates.parse(shift.date) ?: return@sumOf 0
            if (date.isBefore(start) || date.isAfter(end)) 0 else shift.milesTenths
        }
        val over = (used - settings.rentalMilesTenths).coerceAtLeast(0)
        return over.toLong() * settings.rentalOverageCents / 10L
    }

    /**
     * [gasPerMileCents] is the measured pump figure, which is 0 until two full tanks exist. Passing it
     * in keeps this function free of the fuel log, so the electric side can be checked on its own.
     */
    fun reading(
        state: AppState,
        today: LocalDate,
        gasPerMileCents: Long = 0L,
    ): VehicleReading {
        val settings = state.settings
        val energy = if (settings.electricVehicle) {
            electricPerMileCents(settings.kwhRateCents, settings.milesPerKwhTenths)
        } else {
            gasPerMileCents
        }
        val weekStart = Dates.payWeekStart(today, settings.payoutDay)
        val weekEnd = weekStart.plusDays(6)
        val used = state.shifts.sumOf { shift ->
            val date = Dates.parse(shift.date) ?: return@sumOf 0
            if (date.isBefore(weekStart) || date.isAfter(weekEnd)) 0 else shift.milesTenths
        }
        val over = (used - settings.rentalMilesTenths).coerceAtLeast(0)
        return VehicleReading(
            energyPerMileCents = energy,
            electric = settings.electricVehicle,
            rentalAllowanceTenths = settings.rentalMilesTenths,
            rentalUsedTenths = used,
            // Tenths of a mile against cents per mile, so the division keeps whole cents.
            rentalOverageCents = over.toLong() * settings.rentalOverageCents / 10L,
            wearPerMileCents = wearPerMileCents(
                settings.carYearlyCents,
                settings.carYearlyMilesTenths,
            ),
        )
    }
}
