package com.steven.nightlybudget.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Where the miles in a measured cost-per-mile reading came from. */
enum class MileageSource { NONE, ODOMETER, LOGGED_NIGHTS }

/**
 * The car's yearly upkeep plan in Settings beside what its own ledger came to per mile.
 *
 * The Settings figure is a plan: a year of upkeep divided by a year of miles. The ledger is the
 * measurement: repairs, tyres, services and insurance the driver actually paid for, divided by the
 * miles driven while those costs were being logged. Fuel is never part of either side here — a pump
 * receipt is already counted as fuel spending, and adding it to wear would charge the same mile
 * twice. A measured fuel figure, when the fill-ups support one, is carried separately so the card can
 * show it without mixing it into the comparison.
 *
 * Registration is left out of the per-mile comparison because it is a yearly fee, not a mile of
 * wear. A small sample (under 1,000 miles or under 60 days) is still shown, with a flag, because one
 * big repair in a short stretch is a real cost but not yet a rate.
 */
data class CostPerMileReading(
    /** The Settings wear plan, cents per mile. 0 when no yearly upkeep is set. */
    val estimatePerMileCents: Long,
    /** Logged upkeep divided by the miles covered, cents per mile. 0 without both. */
    val measuredPerMileCents: Long,
    /** The upkeep rows counted in the measured figure, in cents. Fuel is not here. */
    val totalCostCents: Long,
    val costRows: Int,
    val byKind: List<CarKindTotal>,
    val milesTenths: Int,
    val milesSource: MileageSource,
    /** First day the measured window covers, or null when there are no costs to measure. */
    val start: LocalDate?,
    val end: LocalDate,
    /** Days the measured window spans, both ends counted. 0 with no window. */
    val days: Int,
    /** The separate measured fuel cost per mile, 0 until two full tanks exist. Never added in. */
    val fuelPerMileCents: Long = 0L,
    /** True when the window is under 1,000 miles or under 60 days. */
    val smallSample: Boolean = false,
) {
    val hasEstimate: Boolean get() = estimatePerMileCents > 0L
    val hasMeasured: Boolean get() = totalCostCents > 0L && milesTenths > 0 && measuredPerMileCents > 0L
    val hasReading: Boolean get() = hasEstimate || hasMeasured

    /** Logged upkeep costs more per mile than the plan. */
    val aboveEstimate: Boolean
        get() = hasMeasured && hasEstimate && measuredPerMileCents > estimatePerMileCents

    /** Logged upkeep costs less per mile than the plan. */
    val belowEstimate: Boolean
        get() = hasMeasured && hasEstimate && measuredPerMileCents < estimatePerMileCents

    /** Measured minus planned, or null when one side is missing. Positive means the plan is low. */
    val differencePerMileCents: Long?
        get() = if (hasMeasured && hasEstimate) measuredPerMileCents - estimatePerMileCents else null
    val estimateLabel: String
        get() = if (hasEstimate) "${Money.format(estimatePerMileCents)}/mi"
        else DomainText.t("Not set", "Sin configurar")
    val measuredLabel: String
        get() = if (hasMeasured) "${Money.format(measuredPerMileCents)}/mi"
        else DomainText.t("No reading", "Sin lectura")
    val milesLabel: String get() = CostPerMile.milesText(milesTenths)
    val totalCostLabel: String get() = Money.format(totalCostCents)
    val sourceLabel: String
        get() = when (milesSource) {
            MileageSource.ODOMETER -> DomainText.t("odometer readings", "lecturas del odómetro")
            MileageSource.LOGGED_NIGHTS -> DomainText.t("logged night miles", "millas de noches registradas")
            MileageSource.NONE -> DomainText.t("no miles", "sin millas")
        }

    /** "1,240.0 mi over 92 days" for the sample line; null without a measured window. */
    val sampleLabel: String?
        get() = if (start == null || days <= 0) null
        else DomainText.t(
            "$milesLabel over $days ${if (days == 1) "day" else "days"} (${sourceLabel})",
            "$milesLabel en $days ${if (days == 1) "día" else "días"} (${sourceLabel})",
        )
}

object CostPerMile {
    /** A measured rate under this many miles is a hint, not yet a rate. */
    const val SMALL_SAMPLE_MILES = 1_000
    /** A measured rate over a shorter stretch than this is a hint, not yet a rate. */
    const val SMALL_SAMPLE_DAYS = 60

    /**
     * A reading taken up to this many days before the earliest cost may anchor the odometer span.
     * Further back, it would add miles that no cost in the window paid for, so the span starts at
     * the first reading on or after the cost instead.
     */
    const val BASELINE_DAYS = 14L

    /**
     * The kinds that are part of what a mile of wear costs. Registration is a yearly fee rather
     * than a mile of driving, so it stays out of the per-mile comparison.
     */
    val WEAR_KINDS: Set<CarCostKind> = setOf(
        CarCostKind.REPAIR,
        CarCostKind.TYRES,
        CarCostKind.SERVICE,
        CarCostKind.INSURANCE,
        CarCostKind.OTHER,
    )

    private data class Point(val date: LocalDate, val tenths: Int)

    /** A distance in tenths of a mile written with its decimals, e.g. "1,240.0 mi". */
    fun milesText(tenths: Int): String =
        String.format(Locale.US, "%,.1f mi", tenths.coerceAtLeast(0) / 10.0)

    fun read(state: AppState, today: LocalDate): CostPerMileReading {
        val settings = state.settings
        val estimate = Vehicle.wearPerMileCents(settings.carYearlyCents, settings.carYearlyMilesTenths)
        val fuel = Fuel.summary(state.fillUps).costPerMileCents
        val rows = state.carCosts.filter { cost ->
            val day = cost.day ?: return@filter false
            cost.cents > 0L && cost.kind in WEAR_KINDS && !day.isAfter(today)
        }.sortedByDescending { it.date }
        val earliest = rows.mapNotNull { it.day }.minOrNull()
        if (rows.isEmpty() || earliest == null) {
            return CostPerMileReading(
                estimatePerMileCents = estimate,
                measuredPerMileCents = 0L,
                totalCostCents = 0L,
                costRows = 0,
                byKind = emptyList(),
                milesTenths = 0,
                milesSource = MileageSource.NONE,
                start = null,
                end = today,
                days = 0,
                fuelPerMileCents = fuel,
            )
        }

        // The measured window starts at the earliest cost. An odometer span is preferred because it
        // measures every mile driven. The span is anchored either by a reading just before the
        // earliest cost (so the cost lands inside the span) or by the first reading on or after it;
        // in both cases costs dated after the anchor are the ones the miles cover.
        val points = odometerPoints(state, today)
        val before = points.filter { !it.date.isAfter(earliest) }
            .groupBy { it.date }
            .maxByOrNull { it.key }
            ?.value
            ?.maxByOrNull { it.tenths }
        val firstAfter = points.filter { !it.date.isBefore(earliest) }
            .groupBy { it.date }
            .minByOrNull { it.key }
            ?.value
            ?.minByOrNull { it.tenths }
        val latest = points.filter { !it.date.isAfter(today) }
            .groupBy { it.date }
            .maxByOrNull { it.key }
            ?.value
            ?.maxByOrNull { it.tenths }

        var windowStart = earliest
        var milesTenths = 0
        var source = MileageSource.NONE
        var counted = rows

        val baseline: Point? = when {
            before != null && latest != null && latest.date.isAfter(before.date) &&
                latest.tenths > before.tenths &&
                ChronoUnit.DAYS.between(before.date, earliest) <= BASELINE_DAYS -> before
            firstAfter != null && latest != null && latest.date.isAfter(firstAfter.date) &&
                latest.tenths > firstAfter.tenths -> firstAfter
            else -> null
        }
        if (baseline != null && latest != null) {
            val from = if (baseline === before) earliest else baseline.date
            val inSpan = rows.filter { cost ->
                val day = cost.day ?: return@filter false
                !day.isBefore(from)
            }
            if (inSpan.isNotEmpty()) {
                windowStart = from
                milesTenths = latest.tenths - baseline.tenths
                source = MileageSource.ODOMETER
                counted = inSpan
            }
        }

        if (source == MileageSource.NONE) {
            // No odometer span covers the costs. Fall back to the miles the logged nights hold in
            // the same window, which is the same source the car ledger reads.
            milesTenths = state.shifts.sumOf { shift ->
                val day = Dates.parse(shift.date) ?: return@sumOf 0
                if (day.isBefore(earliest) || day.isAfter(today)) 0 else shift.milesTenths
            }
            if (milesTenths > 0) source = MileageSource.LOGGED_NIGHTS
        }

        val total = counted.sumOf { it.cents }
        val byKind = WEAR_KINDS.mapNotNull { kind ->
            val cents = counted.filter { it.kind == kind }.sumOf { it.cents }
            if (cents <= 0L) null else CarKindTotal(kind, cents)
        }.sortedByDescending { it.cents }
        val days = (ChronoUnit.DAYS.between(windowStart, today) + 1L).coerceAtLeast(1L).toInt()
        val measured = if (milesTenths > 0) total * 10L / milesTenths else 0L
        val small = milesTenths < SMALL_SAMPLE_MILES * 10 || days < SMALL_SAMPLE_DAYS

        return CostPerMileReading(
            estimatePerMileCents = estimate,
            measuredPerMileCents = measured,
            totalCostCents = total,
            costRows = counted.size,
            byKind = byKind,
            milesTenths = milesTenths,
            milesSource = source,
            start = windowStart,
            end = today,
            days = days,
            fuelPerMileCents = fuel,
            smallSample = small,
        )
    }

    /** Every odometer reading the document holds, up to [today], as dated tenths of a mile. */
    private fun odometerPoints(state: AppState, today: LocalDate): List<Point> = buildList {
        state.shifts.forEach { shift ->
            val day = Dates.parse(shift.date) ?: return@forEach
            if (shift.odometerTenths > 0 && !day.isAfter(today)) add(Point(day, shift.odometerTenths))
        }
        state.fillUps.forEach { fill ->
            val day = Dates.parse(fill.date) ?: return@forEach
            if (fill.odometerTenths > 0 && !day.isAfter(today)) add(Point(day, fill.odometerTenths))
        }
    }
}
