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
    val label: String get() = DomainText.t("Q$quarter $year", "T$quarter $year")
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
        row(
            "summary", "", "${pack.quarter.label} (${pack.quarter.rangeLabel})", 0L, 0,
            DomainText.t(
                "Quarterly figures from the nights logged in Gig Budget",
                "Cifras trimestrales de las noches registradas en Gig Budget",
            ),
        )
        row(
            "summary", "",
            DomainText.t("Total earnings (with tips)", "Ganancias totales (con propinas)"),
            pack.grossCents, 0,
            DomainText.t(
                "Platform pay, tips, cash rides and adjustments as logged",
                "Pago de plataformas, propinas, viajes en efectivo y ajustes según lo registrado",
            ),
        )
        row(
            "summary", "", DomainText.t("  of which tips", "  de las cuales propinas"),
            pack.tipsCents, 0, DomainText.t("Included in total earnings", "Incluidas en las ganancias totales"),
        )
        pack.platformGross.forEach { (account, cents) ->
            if (cents > 0L) {
                row(
                    "summary", "",
                    DomainText.t("${account.label} gross (with tips)", "${account.label} bruto (con propinas)"),
                    cents, 0, "",
                )
            }
        }
        row(
            "summary", "", DomainText.t("Business miles", "Millas de negocio"), 0L, pack.milesTenths,
            DomainText.t(
                "miles_tenths is tenths of a mile (${pack.milesLabel}). No mileage rate or deduction is applied.",
                "miles_tenths son décimas de milla (${pack.milesLabel}). No se aplica tarifa por milla ni deducción.",
            ),
        )
        row(
            "summary", "", DomainText.t("Fuel", "Gasolina"), pack.gasCents, 0,
            DomainText.t(
                "From fill-ups, or gas typed on a night when no fill-up is logged for that date",
                "De las cargas de gasolina, o de la gasolina escrita en una noche sin carga registrada para esa fecha",
            ),
        )
        row(
            "summary", "", DomainText.t("Car costs", "Costos del auto"), pack.carCostsCents, 0,
            DomainText.t(
                "Dated repairs, tyres, service, insurance and similar costs",
                "Reparaciones, llantas, servicio, seguro y costos similares con fecha",
            ),
        )
        if (pack.setAsidePercent > 0) {
            row(
                "summary", "", DomainText.t("Tax set aside", "Impuestos reservados"), pack.setAsideCents, 0,
                DomainText.t(
                    "Driver's own rate: ${pack.setAsidePercent}% of total earnings",
                    "Tasa del conductor: ${pack.setAsidePercent}% de las ganancias totales",
                ),
            )
        }
        // The preparer's mileage log: one row per date with miles, then the quarter total. Reported
        // as miles only; the rate and the deduction stay with the driver or preparer.
        if (pack.mileage.isNotEmpty()) {
            row(
                "mileage_log", "", DomainText.t("Mileage log", "Registro de millas"), 0L, 0,
                DomainText.t(
                    "Logged miles by date. No mileage rate or deduction is applied.",
                    "Millas registradas por fecha. No se aplica tarifa por milla ni deducción.",
                ),
            )
            pack.mileage.forEach { day ->
                row(
                    "mileage_log", Dates.key(day.date), DomainText.t("Miles", "Millas"),
                    0L, day.milesTenths, day.label,
                )
            }
            row(
                "mileage_log", "", DomainText.t("Total miles", "Millas totales"),
                0L, pack.milesTenths, pack.milesLabel,
            )
        }
        pack.shifts.forEach { shift ->
            val apps = shift.gigAccountsOn
                .filter { shift.earningsFor(it) > 0L || shift.tipsFor(it) > 0L }
                .joinToString("/") { "${it.label} ${shift.earningsFor(it) + shift.tipsFor(it)}" }
                .ifBlank { DomainText.t("Cash", "Efectivo") }
            val notes = listOfNotNull(
                shift.tipsCents.takeIf { it > 0L }?.let { DomainText.t("tips $it", "propinas $it") },
                shift.note.takeIf { it.isNotBlank() },
            ).joinToString("; ")
            row("night", shift.date, apps, shift.earningsCents.coerceAtLeast(0L), shift.milesTenths, notes)
        }
        pack.fillUps.forEach { fill ->
            row("fillup", fill.date, fill.account.label, fill.costCents, 0, DomainText.t("Fuel", "Gasolina"))
        }
        pack.carCosts.forEach { cost ->
            row("car_cost", cost.date, cost.label, cost.cents, 0, cost.kind.label)
        }
        row(
            "note", "", DomainText.t("What this file is", "Qué es este archivo"), 0L, 0,
            DomainText.t(
                "Figures as logged in Gig Budget. It is not a tax return; mileage rate, deductions and brackets stay with the driver or preparer.",
                "Cifras según lo registrado en Gig Budget. No es una declaración de impuestos; la tarifa por milla, las deducciones y los tramos quedan con el conductor o el preparador.",
            ),
        )
        if (!pack.hasData) {
            row(
                "note", "", DomainText.t("Empty quarter", "Trimestre vacío"), 0L, 0,
                DomainText.t(
                    "No shifts, fill-ups or car costs are logged for ${pack.quarter.label}.",
                    "No hay turnos, cargas de gasolina ni costos del auto registrados para ${pack.quarter.label}.",
                ),
            )
        }
    }

    /** The same quarter as short plain-text lines. */
    fun summary(pack: TaxPack): String = buildString {
        appendLine(DomainText.t("Gig Budget · quarterly tax pack", "Gig Budget · paquete de impuestos trimestral"))
        appendLine("${pack.quarter.label} · ${pack.quarter.rangeLabel}")
        appendLine()
        if (!pack.hasData) {
            appendLine(
                DomainText.t(
                    "Nothing logged for ${pack.quarter.label}.",
                    "No hay nada registrado para ${pack.quarter.label}.",
                ),
            )
            appendLine(
                DomainText.t(
                    "No shifts, fill-ups or car costs have been logged for this quarter.",
                    "No se registraron turnos, cargas de gasolina ni costos del auto en este trimestre.",
                ),
            )
            return@buildString
        }
        appendLine(
            DomainText.t(
                "Nights            ${pack.nights}",
                "Noches            ${pack.nights}",
            ),
        )
        appendLine(
            DomainText.t(
                "Total earnings    ${Money.format(pack.grossCents)}",
                "Ganancias totales ${Money.format(pack.grossCents)}",
            ),
        )
        pack.platformGross.forEach { (account, cents) ->
            if (cents > 0L) appendLine("  ${account.label.padEnd(14)}${Money.format(cents)}")
        }
        appendLine(
            DomainText.t(
                "  of which tips   ${Money.format(pack.tipsCents)}",
                "  de propinas     ${Money.format(pack.tipsCents)}",
            ),
        )
        appendLine(
            DomainText.t(
                "Business miles    ${pack.milesLabel}",
                "Millas de negocio ${pack.milesLabel}",
            ),
        )
        if (pack.mileage.isNotEmpty()) {
            appendLine(DomainText.t("Miles by date", "Millas por fecha"))
            pack.mileage.forEach { day ->
                appendLine("  ${Dates.key(day.date)}    ${day.label}")
            }
            appendLine(
                DomainText.t(
                    "  Total           ${pack.milesLabel}",
                    "  Total           ${pack.milesLabel}",
                ),
            )
        }
        appendLine(
            DomainText.t(
                "Fuel              ${Money.format(pack.gasCents)}",
                "Gasolina          ${Money.format(pack.gasCents)}",
            ),
        )
        appendLine(
            DomainText.t(
                "Car costs         ${Money.format(pack.carCostsCents)}",
                "Costos del auto   ${Money.format(pack.carCostsCents)}",
            ),
        )
        pack.carCostsByKind.forEach { line ->
            appendLine("  ${line.label.padEnd(14)}${Money.format(line.cents)}")
        }
        if (pack.setAsidePercent > 0) {
            appendLine(
                DomainText.t(
                    "Tax set aside      ${Money.format(pack.setAsideCents)} (${pack.setAsidePercent}% of total earnings)",
                    "Impuestos reservados ${Money.format(pack.setAsideCents)} (${pack.setAsidePercent}% de las ganancias totales)",
                ),
            )
        } else {
            appendLine(DomainText.t("Tax set aside      off", "Impuestos reservados sin reserva"))
        }
        appendLine()
        appendLine(
            DomainText.t(
                "No mileage rate, deduction or tax bracket is worked out here. The figures are as logged.",
                "Aquí no se calcula tarifa por milla, deducción ni tramo fiscal. Las cifras son las registradas.",
            ),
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

    /**
     * [forms] holds each gig app's form amount; a missing or null entry means the driver did not
     * enter one. Every gig app in the budget gets a line, including the built-ins and added apps,
     * because each platform issues its own 1099-K.
     */
    fun check(state: AppState, year: Int, forms: Map<Account, Long?>): Tax1099Check {
        val platforms = (state.gigAccounts() + forms.keys).filter { it.gig }.distinct()
        return Tax1099Check(
            year = year,
            lines = platforms.map { platform ->
                Tax1099Line(
                    platform = platform,
                    reportedCents = forms[platform]?.takeIf { it >= 0L },
                    loggedCents = loggedGross(state, platform, year),
                )
            },
        )
    }

    fun verdictText(line: Tax1099Line): String {
        val difference = line.differenceCents
        return when (line.verdict) {
            Tax1099Line.Verdict.NOT_ENTERED ->
                DomainText.t("No form amount entered", "No se ingresó el monto del formulario")
            Tax1099Line.Verdict.MATCH ->
                DomainText.t("Matches the logged nights", "Coincide con las noches registradas")
            Tax1099Line.Verdict.LOGGED_LOWER -> DomainText.t(
                "Logged nights are ${Money.format(abs(difference ?: 0L))} lower than this form",
                "Las noches registradas son ${Money.format(abs(difference ?: 0L))} menores que este formulario",
            )
            Tax1099Line.Verdict.LOGGED_HIGHER -> DomainText.t(
                "Logged nights are ${Money.format(abs(difference ?: 0L))} higher than this form",
                "Las noches registradas son ${Money.format(abs(difference ?: 0L))} mayores que este formulario",
            )
        }
    }
}
