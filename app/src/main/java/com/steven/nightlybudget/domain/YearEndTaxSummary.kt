package com.steven.nightlybudget.domain

/**
 * One calendar year of logged driving, built from the same four quarterly tax packs the driver
 * already sees. No rate, deduction or bracket is guessed here: the summary only adds up what was
 * logged so a preparer gets one clean page for the year.
 */
data class YearEndTaxSummary(
    val year: Int,
    val quarters: List<TaxPack>,
) {
    val nights: Int get() = quarters.sumOf { it.nights }
    val grossCents: Long get() = quarters.sumOf { it.grossCents }
    val tipsCents: Long get() = quarters.sumOf { it.tipsCents }
    val milesTenths: Int get() = quarters.sumOf { it.milesTenths }
    val gasCents: Long get() = quarters.sumOf { it.gasCents }
    val carCostsCents: Long get() = quarters.sumOf { it.carCostsCents }
    val setAsideCents: Long get() = quarters.sumOf { it.setAsideCents }
    val hasData: Boolean get() = quarters.any { it.hasData }

    /** Car costs split by kind across the year, biggest first. Fuel is not in this ledger. */
    val carCostsByKind: List<CarKindTotal>
        get() = quarters
            .flatMap { it.carCostsByKind }
            .groupBy({ it.kind }, { it.cents })
            .map { (kind, cents) -> CarKindTotal(kind, cents.sum()) }
            .sortedByDescending { it.cents }

    /** Gross pay plus tips per gig app across the whole year. */
    val platformGross: Map<Account, Long>
        get() = quarters
            .flatMap { it.platformGross.entries }
            .groupBy({ it.key }, { it.value })
            .mapValues { (_, values) -> values.sum() }

    val milesLabel: String get() = "${Coach.tenthsToMiles(milesTenths)} mi"
}

/** Builds a [YearEndTaxSummary] and writes it as plain text for the PDF page. */
object YearEndTaxSummaryBuilder {
    fun build(state: AppState, year: Int): YearEndTaxSummary = YearEndTaxSummary(
        year = year,
        quarters = (1..4).map { quarter -> TaxPackBuilder.build(state, TaxQuarter.of(year, quarter)) },
    )

    /** Short labelled lines, localised at call time like the rest of the domain copy. */
    fun lines(summary: YearEndTaxSummary): List<String> = buildList {
        add(DomainText.t("Gig Budget · year-end tax summary", "Gig Budget · resumen fiscal anual"))
        add(DomainText.t("Tax year ${summary.year}", "Año fiscal ${summary.year}"))
        add("")
        if (!summary.hasData) {
            add(
                DomainText.t(
                    "No nights, fill-ups or car costs are logged for ${summary.year}.",
                    "No hay turnos, cargas de gasolina ni costos del auto registrados para ${summary.year}.",
                ),
            )
            add(
                DomainText.t(
                    "Figures as logged. It is not a tax return.",
                    "Cifras según lo registrado. No es una declaración de impuestos.",
                ),
            )
            return@buildList
        }
        add(DomainText.t("Nights            ${summary.nights}", "Noches            ${summary.nights}"))
        add(
            DomainText.t(
                "Total earnings    ${Money.format(summary.grossCents)}",
                "Ganancias totales ${Money.format(summary.grossCents)}",
            ),
        )
        summary.platformGross.forEach { (account, cents) ->
            if (cents > 0L) add("  ${account.label.padEnd(14)}${Money.format(cents)}")
        }
        add(
            DomainText.t(
                "  of which tips   ${Money.format(summary.tipsCents)}",
                "  de propinas     ${Money.format(summary.tipsCents)}",
            ),
        )
        add(
            DomainText.t(
                "Business miles    ${summary.milesLabel}",
                "Millas de negocio ${summary.milesLabel}",
            ),
        )
        add(DomainText.t("Fuel              ${Money.format(summary.gasCents)}", "Gasolina          ${Money.format(summary.gasCents)}"))
        add(
            DomainText.t(
                "Car costs         ${Money.format(summary.carCostsCents)}",
                "Costos del auto   ${Money.format(summary.carCostsCents)}",
            ),
        )
        summary.carCostsByKind.forEach { line ->
            add("  ${line.kind.label.padEnd(16)}${Money.format(line.cents)}")
        }
        if (summary.setAsideCents > 0L) {
            add(
                DomainText.t(
                    "Tax set aside     ${Money.format(summary.setAsideCents)}",
                    "Impuestos reservados ${Money.format(summary.setAsideCents)}",
                ),
            )
        }
        add("")
        add(DomainText.t("Quarter totals", "Totales por trimestre"))
        summary.quarters.forEach { pack ->
            add(
                "  ${pack.quarter.label.padEnd(8)}" +
                    Money.format(pack.grossCents).padStart(12) +
                    "  ${pack.milesLabel.padStart(10)}",
            )
        }
        add("")
        add(
            DomainText.t(
                "No mileage rate, deduction or tax bracket is worked out here. The figures are as logged.",
                "Aquí no se calcula tarifa por milla, deducción ni tramo fiscal. Las cifras son las registradas.",
            ),
        )
    }

    fun text(summary: YearEndTaxSummary): String = lines(summary).joinToString("\n")
}
