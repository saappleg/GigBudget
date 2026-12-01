package com.steven.nightlybudget.domain

import java.time.LocalDate

/** One kind of car cost with what it came to over the ledger's window. */
data class CarKindTotal(val kind: CarCostKind, val cents: Long) {
    val label: String get() = kind.label
}

/**
 * What the car has actually cost to keep, as opposed to what a year of upkeep was assumed to be.
 *
 * The wear figure in Settings is one yearly number divided by one yearly mileage; it is a plan, and
 * a plan is wrong the moment a transmission goes. This reads the ledger the driver typed in, so the
 * per-mile cost of the car becomes a measurement and the nightly reserve becomes what the car has
 * really been taking rather than what it was hoped it would.
 */
data class CarLedgerReading(
    val months: Int,
    val totalCents: Long,
    val byKind: List<CarKindTotal>,
    val perMonthCents: Long,
    /** Miles driven inside the window, in tenths. */
    val milesTenths: Int,
    val perMileCents: Long,
    /** Nights with earnings inside the window, which is what a reserve can be spread over. */
    val nights: Int,
    val perNightCents: Long,
    /** The planned per-mile upkeep from Settings, so the two can be compared. */
    val estimatedPerMileCents: Long,
    val rows: List<CarCost>,
) {
    val hasReading: Boolean get() = totalCents > 0L
    val hasMiles: Boolean get() = milesTenths > 0 && perMileCents > 0L
    /** True when the measured upkeep is above the plan, which is the case worth acting on. */
    val aboveEstimate: Boolean get() = hasMiles && estimatedPerMileCents > 0L && perMileCents > estimatedPerMileCents
    val biggest: CarKindTotal? get() = byKind.maxByOrNull { it.cents }
}

object CarLedger {
    const val DEFAULT_MONTHS = 12

    fun read(state: AppState, today: LocalDate, months: Int = DEFAULT_MONTHS): CarLedgerReading {
        val span = months.coerceIn(1, 60)
        val start = today.minusMonths(span.toLong())
        val rows = state.carCosts
            .filter { cost ->
                val day = cost.day ?: return@filter false
                !day.isBefore(start) && !day.isAfter(today) && cost.cents > 0L
            }
            .sortedByDescending { it.date }
        val total = rows.sumOf { it.cents }
        val inWindow = state.shifts.filter { shift ->
            val day = Dates.parse(shift.date) ?: return@filter false
            !day.isBefore(start) && !day.isAfter(today)
        }
        val miles = inWindow.sumOf { it.milesTenths }
        val nights = inWindow.count { it.earningsCents > 0L }
        val byKind = CarCostKind.entries.mapNotNull { kind ->
            val cents = rows.filter { it.kind == kind }.sumOf { it.cents }
            if (cents <= 0L) null else CarKindTotal(kind, cents)
        }.sortedByDescending { it.cents }
        return CarLedgerReading(
            months = span,
            totalCents = total,
            byKind = byKind,
            perMonthCents = total / span,
            milesTenths = miles,
            // Tenths of a mile against cents, so the division keeps whole cents.
            perMileCents = if (miles <= 0) 0L else total * 10L / miles,
            nights = nights,
            perNightCents = if (nights <= 0) 0L else total / nights,
            estimatedPerMileCents = Vehicle.wearPerMileCents(
                state.settings.carYearlyCents,
                state.settings.carYearlyMilesTenths,
            ),
            rows = rows,
        )
    }
}
