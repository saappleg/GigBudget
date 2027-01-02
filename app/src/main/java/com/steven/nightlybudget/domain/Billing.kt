package com.steven.nightlybudget.domain

/**
 * One product the driver can buy in Google Play.
 *
 * The ids are the exact product ids that must exist in Play Console (one in-app product for
 * [LIFETIME], two subscriptions for [MONTHLY] and [YEARLY]). Nothing here talks to Play: this is
 * the shared list the data layer queries and the storefront shows, so a new plan is one entry.
 */
enum class ProPlan(
    val productId: String,
    val isSubscription: Boolean,
) {
    MONTHLY(
        productId = "pro_monthly",
        isSubscription = true,
    ),
    YEARLY(
        productId = "pro_yearly",
        isSubscription = true,
    ),
    LIFETIME(
        productId = "pro_lifetime",
        isSubscription = false,
    );

    val title: String
        get() = when (this) {
            MONTHLY -> DomainText.t("Pro monthly", "Pro mensual")
            YEARLY -> DomainText.t("Pro yearly", "Pro anual")
            LIFETIME -> DomainText.t("Pro lifetime", "Pro de por vida")
        }

    val blurb: String
        get() = when (this) {
            MONTHLY -> DomainText.t(
                "Every Pro option while the subscription is active. Cancel any time in Google Play.",
                "Todas las opciones Pro mientras la suscripción esté activa. Cancela cuando quieras en Google Play.",
            )
            YEARLY -> DomainText.t(
                "One payment for a year of every Pro option. Renews through Google Play.",
                "Un pago por un año de todas las opciones Pro. Se renueva a través de Google Play.",
            )
            LIFETIME -> DomainText.t(
                "One payment. Every Pro option stays unlocked on this account.",
                "Un solo pago. Todas las opciones Pro quedan desbloqueadas en esta cuenta.",
            )
        }

    companion object {
        /** The plan a Play product id belongs to, or null for a product this app did not make. */
        fun forProductId(productId: String): ProPlan? =
            entries.firstOrNull { it.productId == productId }
    }
}

/** What Play says about one owned purchase, kept free of the Billing library's own types. */
enum class PurchaseState { PURCHASED, PENDING, OTHER }

/**
 * One purchase line as Play reports it. [productId] is one product id from the purchase, so a
 * purchase that carries more than one product becomes one row per product.
 */
data class OwnedPurchase(
    val productId: String,
    val state: PurchaseState,
    val acknowledged: Boolean,
    val purchaseTimeMillis: Long,
    val orderId: String? = null,
)

/** The three entitlement fields a billing answer writes to the document. */
data class EntitlementGrant(
    val tier: Tier,
    val permanent: Set<ProFeature>,
    val trialEndsAtMillis: Long,
)

/**
 * Turns Play purchases into the one entitlement answer every gated screen reads.
 *
 * A purchase only counts while Play reports it in the PURCHASED state: a pending payment (cash in
 * a store, a delayed card) grants nothing until it clears. A subscription grants [Tier.PRO] for as
 * long as Play reports it active. The lifetime product grants [Tier.PRO] and also unlocks every
 * [ProFeature] outright, so those options stay on even if the tier field is later reset.
 *
 * Play's Purchase carries no trial-end timestamp (only an auto-renewing flag and the
 * purchase time), so a trial is never inferred from purchase data. An existing trial end in
 * [current] is kept only while a subscription is active and cleared when no purchase is active.
 * A promo unlock that did not come from Play is not stored in [Entitlements.permanent] here:
 * billing owns those three fields, and promos would need their own field to survive a refresh.
 */
object BillingEntitlements {
    /** What the lifetime product unlocks outright. */
    val LIFETIME_FEATURES: Set<ProFeature> = ProFeature.entries.toSet()

    /**
     * The grant for [purchases], or null when [purchases] is null (Play could not be reached, so
     * the stored entitlement must stay as it is).
     */
    fun resolve(
        purchases: List<OwnedPurchase>?,
        nowMillis: Long,
        current: Entitlements,
    ): EntitlementGrant? {
        if (purchases == null) return null
        val active = purchases.filter { purchase ->
            purchase.state == PurchaseState.PURCHASED && ProPlan.forProductId(purchase.productId) != null
        }
        val lifetime = active.any { ProPlan.forProductId(it.productId) == ProPlan.LIFETIME }
        val subscription = active.any { ProPlan.forProductId(it.productId)?.isSubscription == true }
        val pro = subscription || lifetime
        return EntitlementGrant(
            tier = if (pro) Tier.PRO else Tier.FREE,
            permanent = if (lifetime) LIFETIME_FEATURES else emptySet(),
            trialEndsAtMillis = if (subscription) current.trialEndsAtMillis.coerceAtLeast(0L) else 0L,
        )
    }
}

/** One plan as the storefront shows it: the plan plus Play's own formatted price, when loaded. */
data class PlanOffer(
    val plan: ProPlan,
    val priceLabel: String?,
    /** Terms from the exact offer whose token is sent to Play. */
    val termsLabel: String? = null,
    /** The store offer token selected when these terms were read. */
    val offerToken: String? = null,
)

/**
 * What the storefront can show right now.
 *
 * [Ready] with no plans is never emitted: an empty Play answer becomes [NotConfigured] so the
 * driver sees that there is nothing to buy yet instead of an empty list. [Unavailable] means the
 * store or the connection cannot sell right now; [Error] means Play answered with a failure the
 * driver can retry. In every non-[Ready] case the stored entitlement is left untouched.
 */
sealed interface BillingUiState {
    data object Loading : BillingUiState

    data class Ready(
        val plans: List<PlanOffer>,
        val busyPlan: ProPlan? = null,
        val message: String? = null,
    ) : BillingUiState

    data object NotConfigured : BillingUiState

    data class Unavailable(val reason: String) : BillingUiState

    data class Error(val message: String) : BillingUiState
}
