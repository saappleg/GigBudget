package com.steven.nightlybudget.domain

import java.time.LocalDate
import kotlin.math.abs

/**
 * One calendar quarter (Q1 January–March, Q2 April–June, Q3 July–September, Q4 October–December).
 * The quarter is a calendar quarter, not a tax deadline: it is the period a preparer usually asks
 * for, while the tax envelope in [Tax] keeps its own estimated-payment deadlines.
 */
data class TaxQuarter(val year: Int, val quarter: Int) {
    val start: LocalDate get() = LocalDate.of(year, (quarter - 1) * 3 + 1, 1)
    val end: LocalDate get() = start.plusMonths(3).minusDays(1)
    val label: String get() = "Q$quarter $year"
    val rangeLabel: String get() = "${Dates.withYear(start)} – ${Dates.withYear(end)}"

    fun previous(): TaxQuarter =
        if (quarter <= 1) of(year - 1, 4) else of(year, quarter - 1)

    fun next(): TaxQuarter =
        if (quarter >= 4) of(year + 1, 1) else of(year, quarter + 1)

    companion object {
        /** The quarter that contains [date]. */
        fun of(date: LocalDate): TaxQuarter = of(date.year, (date.monthValue - 1) / 3 + 1)

        /** Clamps a quarter number to 1..4 so a bad saved or typed value cannot break a month. */
        fun of(year: Int, quarter: Int): TaxQuarter = TaxQuarter(year, quarter.coerceIn(1, 4))
    }
}

/** One kind of car cost with what it came to inside the quarter. */
data class TaxCostLine(val kind: CarCostKind, val cents: Long) {
    val label: String get() = kind.label
}

/**
 * One date's logged miles inside the quarter. A night's miles sit on the shift, so two shifts on
 * the same date add up to one row; a date with no miles recorded has no row rather than a zero.
 */
data class MileageRow(val date: LocalDate, val milesTenths: Int) {
    /** "12.0 mi" for this date's miles. */
    val label: String get() = "${Coach.tenthsToMiles(milesTenths)} mi"
}

/**
 * What one quarter of driving looks like for a tax preparer, built only from rows the driver logged.
 *
 * The figures are reported as logged: total earnings (with tips), tips on their own, each app's
 * share, business miles, fuel and car costs. No mileage rate, deduction or bracket is calculated or
 * guessed here — those stay with the driver or the preparer. Fuel comes from the fill-ups, or from
 * the gas typed on a night when no fill-up is logged for that date, so the same tank is never counted
 * twice. Car costs are the dated ledger entries only; fuel is not in that ledger, so it is never
 * counted twice either.
 */
data class TaxPack(
    val quarter: TaxQuarter,
    val nights: Int,
    /** Total earnings as the app logged them: platform pay, tips, cash rides and adjustments. */
    val grossCents: Long,
    val tipsCents: Long,
    /** Gross pay plus tips per gig app inside the quarter. */
    val platformGross: Map<Account, Long>,
    val milesTenths: Int,
    val gasCents: Long,
    val carCostsCents: Long,
    val carCostsByKind: List<TaxCostLine>,
    val setAsidePercent: Int,
    val setAsideCents: Long,
    val shifts: List<Shift>,
    val fillUps: List<FillUp>,
    val carCosts: List<CarCost>,
    /** Date-by-date miles for the quarter, oldest first; empty when no miles are logged. */
    val mileage: List<MileageRow> = emptyList(),
) {
    val hasData: Boolean
        get() = nights > 0 || gasCents > 0L || carCostsCents > 0L || milesTenths > 0

    /** "123.4 mi" for the logged business miles. */
    val milesLabel: String get() = "${Coach.tenthsToMiles(milesTenths)} mi"
}

/** Builds a [TaxPack] from the document and writes it as CSV or plain text. */
object TaxPackBuilder {
    private const val HEADER = "section,date,label,amount_cents,miles_tenths,note"

    fun build(state: AppState, quarter: TaxQuarter): TaxPack {
        val start = quarter.start
        val end = quarter.end
        val rows = state.shifts
            .filter { shift ->
                val day = Dates.parse(shift.date) ?: return@filter false
                !day.isBefore(start) && !day.isAfter(end)
            }
            .sortedBy { it.date }
        val gross = rows.sumOf { it.earningsCents.coerceAtLeast(0L) }
        val tips = rows.sumOf { it.tipsCents.coerceAtLeast(0L) }
        val gigAccounts = (state.gigAccounts() + rows.flatMap { it.gigAccountsOn }).distinct()
        val platformGross = gigAccounts.associateWith { account ->
            rows.sumOf { shift ->
                (shift.earningsFor(account).coerceAtLeast(0L) + shift.tipsFor(account).coerceAtLeast(0L))
            }
        }
        val miles = rows.sumOf { it.milesTenths.coerceAtLeast(0) }
        // One row per date: the shifts were filtered to the quarter already, so every date parses.
        val mileage = rows
            .groupBy { it.date }
            .mapNotNull { (date, dayShifts) ->
                val tenths = dayShifts.sumOf { it.milesTenths.coerceAtLeast(0) }
                val day = Dates.parse(date) ?: return@mapNotNull null
                if (tenths > 0) MileageRow(day, tenths) else null
            }
            .sortedBy { it.date }
        val fillUps = state.fillUps
            .filter { fill ->
                val day = Dates.parse(fill.date) ?: return@filter false
                !day.isBefore(start) && !day.isAfter(end)
            }
            .sortedBy { it.date }
        val costs = state.carCosts
            .filter { cost ->
                val day = cost.day ?: return@filter false
                !day.isBefore(start) && !day.isAfter(end) && cost.cents > 0L
            }
            .sortedBy { it.date }
        val byKind = CarCostKind.entries.mapNotNull { kind ->
            val cents = costs.filter { it.kind == kind }.sumOf { it.cents }
            if (cents <= 0L) null else TaxCostLine(kind, cents)
        }.sortedByDescending { it.cents }
        val percent = state.settings.taxPercent.coerceIn(0, 40)
        return TaxPack(
            quarter = quarter,
            nights = rows.size,
            grossCents = gross,
            tipsCents = tips,
            platformGross = platformGross,
            milesTenths = miles,
            gasCents = state.spentGasBetween(start, end),
            carCostsCents = costs.sumOf { it.cents },
            carCostsByKind = byKind,
            setAsidePercent = percent,
            setAsideCents = gross * percent / 100L,
            shifts = rows,
            fillUps = fillUps,
            carCosts = costs,
            mileage = mileage,
        )
    }

    /** A CSV the driver can hand to a preparer; amounts are integer cents, as everywhere in the app. */
    fun csv(pack: TaxPack): String = buildString {
        appendLine(HEADER)
        row("summary", "", "${pack.quarter.label} (${pack.quarter.rangeLabel})", 0L, 0, "Quarterly figures from the nights logged in Gig Budget")
        row("summary", "", "Total earnings (with tips)", pack.grossCents, 0, "Platform pay, tips, cash rides and adjustments as logged")
        row("summary", "", "  of which tips", pack.tipsCents, 0, "Included in total earnings")
        pack.platformGross.forEach { (account, cents) ->
            if (cents > 0L) {
                row("summary", "", "${account.label} gross (with tips)", cents, 0, "")
            }
        }
        row(
            "summary", "", "Business miles", 0L, pack.milesTenths,
            "miles_tenths is tenths of a mile (${pack.milesLabel}). No mileage rate or deduction is applied.",
        )
        row("summary", "", "Fuel", pack.gasCents, 0, "From fill-ups, or gas typed on a night when no fill-up is logged for that date")
        row("summary", "", "Car costs", pack.carCostsCents, 0, "Dated repairs, tyres, service, insurance and similar costs")
        if (pack.setAsidePercent > 0) {
            row("summary", "", "Tax set aside", pack.setAsideCents, 0, "Driver's own rate: ${pack.setAsidePercent}% of total earnings")
        }
        // The preparer's mileage log: one row per date with miles, then the quarter total. Reported
        // as miles only; the rate and the deduction stay with the driver or preparer.
        if (pack.mileage.isNotEmpty()) {
            row("mileage_log", "", "Mileage log", 0L, 0, "Logged miles by date. No mileage rate or deduction is applied.")
            pack.mileage.forEach { day ->
                row("mileage_log", Dates.key(day.date), "Miles", 0L, day.milesTenths, day.label)
            }
            row("mileage_log", "", "Total miles", 0L, pack.milesTenths, pack.milesLabel)
        }
        pack.shifts.forEach { shift ->
            val apps = shift.gigAccountsOn
                .filter { shift.earningsFor(it) > 0L || shift.tipsFor(it) > 0L }
                .joinToString("/") { "${it.label} ${shift.earningsFor(it) + shift.tipsFor(it)}" }
                .ifBlank { "Cash" }
            val notes = listOfNotNull(
                shift.tipsCents.takeIf { it > 0L }?.let { "tips $it" },
                shift.note.takeIf { it.isNotBlank() },
            ).joinToString("; ")
            row("night", shift.date, apps, shift.earningsCents.coerceAtLeast(0L), shift.milesTenths, notes)
        }
        pack.fillUps.forEach { fill ->
            row("fillup", fill.date, fill.account.label, fill.costCents, 0, "Fuel")
        }
        pack.carCosts.forEach { cost ->
            row("car_cost", cost.date, cost.label, cost.cents, 0, cost.kind.label)
        }
        row(
            "note", "", "What this file is", 0L, 0,
            "Figures as logged in Gig Budget. It is not a tax return; mileage rate, deductions and brackets stay with the driver or preparer.",
        )
        if (!pack.hasData) {
            row("note", "", "Empty quarter", 0L, 0, "No shifts, fill-ups or car costs are logged for ${pack.quarter.label}.")
        }
    }

    /** The same quarter as short plain-text lines. */
    fun summary(pack: TaxPack): String = buildString {
        appendLine("Gig Budget · quarterly tax pack")
        appendLine("${pack.quarter.label} · ${pack.quarter.rangeLabel}")
        appendLine()
        if (!pack.hasData) {
            appendLine("Nothing logged for ${pack.quarter.label}.")
            appendLine("No shifts, fill-ups or car costs have been logged for this quarter.")
            return@buildString
        }
        appendLine("Nights            ${pack.nights}")
        appendLine("Total earnings    ${Money.format(pack.grossCents)}")
        pack.platformGross.forEach { (account, cents) ->
            if (cents > 0L) appendLine("  ${account.label.padEnd(14)}${Money.format(cents)}")
        }
        appendLine("  of which tips   ${Money.format(pack.tipsCents)}")
        appendLine("Business miles    ${pack.milesLabel}")
        if (pack.mileage.isNotEmpty()) {
            appendLine("Miles by date")
            pack.mileage.forEach { day ->
                appendLine("  ${Dates.key(day.date)}    ${day.label}")
            }
            appendLine("  Total           ${pack.milesLabel}")
        }
        appendLine("Fuel              ${Money.format(pack.gasCents)}")
        appendLine("Car costs         ${Money.format(pack.carCostsCents)}")
        pack.carCostsByKind.forEach { line ->
            appendLine("  ${line.label.padEnd(14)}${Money.format(line.cents)}")
        }
        if (pack.setAsidePercent > 0) {
            appendLine(
                "Tax set aside      ${Money.format(pack.setAsideCents)} (${pack.setAsidePercent}% of total earnings)",
            )
        } else {
            appendLine("Tax set aside      off")
        }
        appendLine()
        appendLine(
            "No mileage rate, deduction or tax bracket is worked out here. The figures are as logged.",
        )
    }

    private fun StringBuilder.row(
        section: String,
        date: String,
        label: String,
        cents: Long,
        milesTenths: Int,
        note: String,
    ) {
        append(section).append(',')
        append(date).append(',')
        append(escape(label)).append(',')
        append(cents).append(',')
        append(milesTenths).append(',')
        appendLine(escape(note))
    }

    /** Quotes a field that could otherwise break the row, doubling any quote inside it. */
    private fun escape(value: String): String =
        if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"" + value.replace("\"", "\"\"") + "\""
        } else {
            value
        }
}

/** One platform's side of the 1099-K check: what the form says and what the app logged. */
data class Tax1099Line(
    val platform: Account,
    /** Gross from the form, or null when the driver has not typed it. */
    val reportedCents: Long?,
    val loggedCents: Long,
) {
    enum class Verdict { NOT_ENTERED, MATCH, LOGGED_LOWER, LOGGED_HIGHER }

    /** Form amount minus logged amount; null when the form was not entered. */
    val differenceCents: Long? get() = reportedCents?.let { it - loggedCents }

    val verdict: Verdict
        get() {
            val reported = reportedCents ?: return Verdict.NOT_ENTERED
            val difference = reported - loggedCents
            return when {
                abs(difference) <= Form1099K.MATCH_TOLERANCE_CENTS -> Verdict.MATCH
                // The form reports more than the app: the logged nights are lower than the form.
                difference > 0L -> Verdict.LOGGED_LOWER
                else -> Verdict.LOGGED_HIGHER
            }
        }
}

data class Tax1099Check(val year: Int, val lines: List<Tax1099Line>) {
    val hasAny: Boolean get() = lines.any { it.reportedCents != null }
}

/**
 * Compares the yearly gross on the driver's 1099-K forms with the nights logged in the app. It only
 * compares: no shift is changed, and a difference is reported as a fact for the driver to look into.
 */
object Form1099K {
    /** One dollar, the rounding a platform can differ by when it reports yearly totals. */
    const val MATCH_TOLERANCE_CENTS = 100L

    fun loggedGross(state: AppState, platform: Account, year: Int): Long {
        val start = LocalDate.of(year, 1, 1)
        val end = LocalDate.of(year, 12, 31)
        return state.shifts.sumOf { shift ->
            val day = Dates.parse(shift.date) ?: return@sumOf 0L
            if (day.isBefore(start) || day.isAfter(end)) 0L
            else (shift.earningsFor(platform).coerceAtLeast(0L) + shift.tipsFor(platform).coerceAtLeast(0L))
        }
    }

    /** [uberCents] and [lyftCents] are the form amounts; null means the driver did not enter one. */
    fun check(state: AppState, year: Int, uberCents: Long?, lyftCents: Long?): Tax1099Check =
        Tax1099Check(
            year = year,
            lines = listOf(
                Tax1099Line(
                    platform = Account.UBER,
                    reportedCents = uberCents?.takeIf { it >= 0L },
                    loggedCents = loggedGross(state, Account.UBER, year),
                ),
                Tax1099Line(
                    platform = Account.LYFT,
                    reportedCents = lyftCents?.takeIf { it >= 0L },
                    loggedCents = loggedGross(state, Account.LYFT, year),
                ),
            ),
        )

    fun verdictText(line: Tax1099Line): String {
        val difference = line.differenceCents
        return when (line.verdict) {
            Tax1099Line.Verdict.NOT_ENTERED -> "No form amount entered"
            Tax1099Line.Verdict.MATCH -> "Matches the logged nights"
            Tax1099Line.Verdict.LOGGED_LOWER ->
                "Logged nights are ${Money.format(abs(difference ?: 0L))} lower than this form"
            Tax1099Line.Verdict.LOGGED_HIGHER ->
                "Logged nights are ${Money.format(abs(difference ?: 0L))} higher than this form"
        }
    }
}
