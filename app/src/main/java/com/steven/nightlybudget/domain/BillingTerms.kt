package com.steven.nightlybudget.domain

import java.time.Period

/** Pricing phases supplied by the store for one selected offer. */
data class BillingPhase(
    val price: String, val period: String, val cycles: Int, val free: Boolean, val recurring: Boolean,
)

object BillingTerms {
    private fun duration(period: String, cycles: Int = 1): String? {
        val value = runCatching { Period.parse(period).multipliedBy(cycles.coerceAtLeast(1)) }.getOrNull()
            ?: return null
        val units = listOf(
            Triple(value.years, "year", "año"),
            Triple(value.months, "month", "mes"),
            Triple(value.days, "day", "día"),
        ).filter { it.first > 0 }
        if (units.isEmpty()) return null
        return units.joinToString(", ") { (n, en, es) ->
            if (n == 1) DomainText.t("$n $en", "$n $es")
            else DomainText.t("$n ${en}s", "$n ${if (es == "mes") "meses" else es + "s"}")
        }
    }

    fun describe(phases: List<BillingPhase>): String? {
        if (phases.isEmpty()) return null
        return phases.map { phase ->
            val period = duration(phase.period) ?: return null
            val total = duration(phase.period, phase.cycles) ?: return null
            when {
                phase.free -> DomainText.t("Free for $total", "Gratis durante $total")
                phase.recurring -> DomainText.t("${phase.price} every $period until canceled", "${phase.price} cada $period hasta cancelar")
                phase.cycles > 1 -> DomainText.t("${phase.price} every $period for $total", "${phase.price} cada $period durante $total")
                else -> DomainText.t("${phase.price} for $period", "${phase.price} por $period")
            }
        }.joinToString(" · ")
    }
}
