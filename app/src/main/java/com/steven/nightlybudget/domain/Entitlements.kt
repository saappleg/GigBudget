package com.steven.nightlybudget.domain

/**
 * What the driver has paid for.
 *
 * The app never asks a paywall question at the call site: every paid surface reads one
 * [Entitlements] value, and the answer comes from here. Billing is not wired yet, so the tier is
 * stored in the document and set by a switch in Settings; when Play Billing lands, a purchase
 * updates these same fields and nothing above this file changes.
 */
enum class Tier { FREE, PRO }

/** The things that will be sold. Adding one here is the only change a new option needs. */
enum class ProFeature {
    ENCRYPTED_SYNC,
    TAX_EXPORT,
    MILEAGE_DEDUCTION,
    ;

    val title: String
        get() = when (this) {
            ENCRYPTED_SYNC -> DomainText.t("Encrypted backup", "Copia cifrada")
            TAX_EXPORT -> DomainText.t("Quarterly tax export", "Exportación trimestral de impuestos")
            MILEAGE_DEDUCTION -> DomainText.t("Mileage deduction", "Deducción por millas")
        }

    val blurb: String
        get() = when (this) {
            ENCRYPTED_SYNC -> DomainText.t(
                "A sealed copy of the week, written on a schedule to a folder or drive you choose.",
                "Una copia sellada de la semana, escrita según un horario en una carpeta o unidad que elijas.",
            )
            TAX_EXPORT -> DomainText.t(
                "One CSV per quarter: gross, tips, miles and costs, ready for a preparer.",
                "Un CSV por trimestre: bruto, propinas, millas y costos, listo para tu preparador.",
            )
            MILEAGE_DEDUCTION -> DomainText.t(
                "Set your own cents per mile and see the deduction beside the logged miles.",
                "Fija tus propios centavos por milla y mira la deducción junto a las millas registradas.",
            )
        }
}

/**
 * The one answer every gated screen asks for.
 *
 * [permanent] is a feature unlocked outright — a promo or a lifetime purchase — which is why it is
 * separate from the tier: it stays unlocked even if the subscription lapses. [trialEndsAtMillis] is
 * 0 when there is no trial, and the comparison is inclusive of nothing: a trial that ended at this
 * instant no longer grants.
 */
data class Entitlements(
    val tier: Tier = Tier.FREE,
    val permanent: Set<ProFeature> = emptySet(),
    val trialEndsAtMillis: Long = 0L,
) {
    fun grants(feature: ProFeature, nowMillis: Long = System.currentTimeMillis()): Boolean =
        feature in permanent || tier == Tier.PRO || trialEndsAtMillis > nowMillis
}
