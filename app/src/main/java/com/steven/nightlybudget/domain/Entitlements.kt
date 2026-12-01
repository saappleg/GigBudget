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
enum class ProFeature(val title: String, val blurb: String) {
    ENCRYPTED_SYNC(
        "Encrypted backup",
        "A sealed copy of the week, written on a schedule to a folder or drive you choose.",
    ),
    TAX_EXPORT(
        "Quarterly tax export",
        "One file per quarter: gross, tips, miles and deductions, ready for a preparer.",
    ),
    MILEAGE_DEDUCTION(
        "Mileage deduction",
        "The standard-rate deduction tracked beside the money, so the tax envelope reads the real bill.",
    ),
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
