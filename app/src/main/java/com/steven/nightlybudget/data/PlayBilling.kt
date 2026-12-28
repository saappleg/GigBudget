package com.steven.nightlybudget.data

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.steven.nightlybudget.domain.BillingEntitlements
import com.steven.nightlybudget.domain.BillingUiState
import com.steven.nightlybudget.domain.EntitlementGrant
import com.steven.nightlybudget.domain.Entitlements
import com.steven.nightlybudget.domain.OwnedPurchase
import com.steven.nightlybudget.domain.PlanOffer
import com.steven.nightlybudget.domain.ProPlan
import com.steven.nightlybudget.domain.PurchaseState
import com.steven.nightlybudget.domain.Tier

/**
 * Talks to Google Play Billing for the Pro plans.
 *
 * The gateway owns the BillingClient and the product details, and reports two things back: the
 * storefront state to draw ([onState]) and the entitlement answer to store ([onGrant]). It grants
 * nothing on its own and never writes a purchase the store did not report. Play's listeners arrive
 * on the main thread; every state change is posted there so the caller can update Compose state
 * directly.
 *
 * Wiring in a screen:
 * ```
 * val context = LocalContext.current
 * val activity = context.findActivity()
 * var state by remember { mutableStateOf<BillingUiState>(BillingUiState.Loading) }
 * val gateway = remember {
 *     PlayBillingGateway(
 *         context = context,
 *         currentEntitlements = { state.settings.entitlements }, // read the live value via rememberUpdatedState
 *         onState = { state = it },
 *         onGrant = { grant -> actions.applyEntitlements(grant.tier, grant.permanent, grant.trialEndsAtMillis) },
 *     )
 * }
 * LaunchedEffect(Unit) { gateway.start() }
 * DisposableEffect(Unit) { onDispose { gateway.close() } }
 * // Buy: gateway.buy(activity, plan) from a click; Restore: gateway.restore(); Retry: gateway.start().
 * ```
 * [currentEntitlements] is called when a purchase answer arrives; pass a lambda that reads the
 * latest stored entitlement (for example through `rememberUpdatedState`).
 *
 * Play Console products needed: `pro_monthly` and `pro_yearly` as subscriptions (one base plan
 * each, auto-renewing) and `pro_lifetime` as a one-time in-app product. Without those products
 * the storefront reports [BillingUiState.NotConfigured].
 */
class PlayBillingGateway(
    context: Context,
    private val currentEntitlements: () -> Entitlements,
    private val onState: (BillingUiState) -> Unit,
    private val onGrant: (EntitlementGrant) -> Unit,
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private var client: BillingClient? = null
    private val details = mutableMapOf<String, ProductDetails>()
    private var plans: List<PlanOffer> = emptyList()
    private var busyPlan: ProPlan? = null
    private var closed = false

    /** Connects to Play, reads the plans and refreshes the entitlement from owned purchases. */
    fun start() {
        if (closed) return
        teardown()
        emit(BillingUiState.Loading)
        val listener = PurchasesUpdatedListener { result, purchases ->
            onMain { handlePurchaseUpdate(result, purchases) }
        }
        val billing = try {
            BillingClient.newBuilder(appContext)
                .setListener(listener)
                .enablePendingPurchases(
                    PendingPurchasesParams.newBuilder()
                        .enableOneTimeProducts()
                        .enablePrepaidPlans()
                        .build(),
                )
                .build()
        } catch (e: Exception) {
            emit(BillingUiState.Unavailable("Google Play Billing is not available on this phone."))
            return
        }
        client = billing
        billing.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(billingResult: BillingResult) {
                onMain {
                    if (closed || client !== billing) return@onMain
                    if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                        loadProducts { queryOwnedPurchases(fromRestore = false) }
                    } else {
                        emit(setupFailure(billingResult))
                    }
                }
            }

            override fun onBillingServiceDisconnected() {
                onMain {
                    if (closed || client !== billing) return@onMain
                    busyPlan = null
                    emit(BillingUiState.Unavailable("Google Play disconnected. Tap Try again to reconnect."))
                }
            }
        })
    }

    /** Opens Play's purchase sheet for [plan]. Call from the main thread with the live Activity. */
    fun buy(activity: Activity, plan: ProPlan) {
        if (closed) return
        val billing = client
        if (billing == null || !billing.isReady) {
            emit(BillingUiState.Unavailable("Google Play is not connected yet. Tap Try again."))
            return
        }
        val detail = details[plan.productId]
        if (detail == null) {
            ready("This plan is not for sale on this account right now.")
            return
        }
        val offerToken = if (plan.isSubscription) {
            detail.subscriptionOfferDetails?.firstOrNull()?.offerToken
        } else {
            null
        }
        if (plan.isSubscription && offerToken.isNullOrBlank()) {
            emit(BillingUiState.Error("Google Play did not return an offer for ${plan.title}. Try again."))
            return
        }
        val productParams = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(detail)
            .apply { if (offerToken != null) setOfferToken(offerToken) }
            .build()
        val flow = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productParams))
            .build()
        busyPlan = plan
        ready()
        val launched = billing.launchBillingFlow(activity, flow)
        if (launched.responseCode != BillingClient.BillingResponseCode.OK) {
            busyPlan = null
            emit(failureState("Play could not open the purchase sheet", launched))
        }
    }

    /** Reads what this account already owns from Play and grants it; never invents a purchase. */
    fun restore() {
        if (closed) return
        val billing = client
        if (billing == null || !billing.isReady) {
            start()
            return
        }
        busyPlan = null
        ready("Checking Google Play…")
        queryOwnedPurchases(fromRestore = true)
    }

    /** Ends the Play connection. Call from `DisposableEffect` when the screen leaves composition. */
    fun close() {
        if (closed) return
        closed = true
        teardown()
    }

    private fun teardown() {
        val old = client
        client = null
        busyPlan = null
        runCatching { old?.endConnection() }
    }

    private fun loadProducts(onLoaded: () -> Unit) {
        val billing = client ?: return
        val catalog = ProPlan.entries.map { plan ->
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(plan.productId)
                .setProductType(
                    if (plan.isSubscription) BillingClient.ProductType.SUBS else BillingClient.ProductType.INAPP,
                )
                .build()
        }
        val params = QueryProductDetailsParams.newBuilder().setProductList(catalog).build()
        billing.queryProductDetailsAsync(params) { result, detailsList ->
            onMain {
                if (closed) return@onMain
                when (result.responseCode) {
                    BillingClient.BillingResponseCode.OK -> {
                        val list: List<ProductDetails> = detailsList ?: emptyList()
                        details.clear()
                        list.forEach { detail ->
                            if (ProPlan.forProductId(detail.productId) != null) {
                                details[detail.productId] = detail
                            }
                        }
                        plans = ProPlan.entries.mapNotNull { plan ->
                            details[plan.productId]?.let { detail -> PlanOffer(plan, priceLabel(detail)) }
                        }
                        busyPlan = null
                        if (plans.isEmpty()) emit(BillingUiState.NotConfigured) else emit(BillingUiState.Ready(plans))
                        onLoaded()
                    }
                    // Play answered but none of the products are listed for sale: not an error the
                    // driver caused, and nothing can be bought until Play Console has them.
                    BillingClient.BillingResponseCode.ITEM_UNAVAILABLE -> {
                        details.clear()
                        plans = emptyList()
                        busyPlan = null
                        emit(BillingUiState.NotConfigured)
                        onLoaded()
                    }
                    else -> {
                        busyPlan = null
                        emit(failureState("Could not read the Pro plans from Google Play", result))
                    }
                }
            }
        }
    }

    private fun queryOwnedPurchases(fromRestore: Boolean) {
        val billing = client ?: return
        val subscriptions = mutableListOf<Purchase>()
        val inApps = mutableListOf<Purchase>()
        var failure: BillingResult? = null
        var remaining = 2

        fun finished() {
            remaining--
            if (remaining > 0) return
            val error = failure
            if (error != null) {
                busyPlan = null
                // Keep the stored entitlement when Play could not be read.
                if (fromRestore) emit(failureState("Could not restore purchases", error)) else ready()
                return
            }
            applyPurchases(subscriptions + inApps, fromRestore)
        }

        val queries = listOf(
            BillingClient.ProductType.SUBS to subscriptions,
            BillingClient.ProductType.INAPP to inApps,
        )
        queries.forEach { (type, out) ->
            val params = QueryPurchasesParams.newBuilder().setProductType(type).build()
            billing.queryPurchasesAsync(params) { result, purchases ->
                onMain {
                    if (closed) return@onMain
                    if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                        out += purchases ?: emptyList()
                    } else if (failure == null) {
                        failure = result
                    }
                    finished()
                }
            }
        }
    }

    private fun handlePurchaseUpdate(result: BillingResult, purchases: List<Purchase>?) {
        if (closed) return
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                val list = purchases ?: emptyList()
                if (list.isEmpty()) {
                    queryOwnedPurchases(fromRestore = false)
                } else {
                    applyPurchases(list, fromRestore = false)
                }
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> {
                busyPlan = null
                ready("Purchase cancelled. Nothing was charged.")
            }
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                // The account already owns this plan: read what Play holds and grant from that.
                busyPlan = null
                queryOwnedPurchases(fromRestore = true)
            }
            else -> {
                busyPlan = null
                emit(failureState("Play could not finish the purchase", result))
            }
        }
    }

    private fun applyPurchases(purchases: List<Purchase>, fromRestore: Boolean) {
        val owned = purchases.flatMap { purchase ->
            val state = when (purchase.purchaseState) {
                Purchase.PurchaseState.PURCHASED -> PurchaseState.PURCHASED
                Purchase.PurchaseState.PENDING -> PurchaseState.PENDING
                else -> PurchaseState.OTHER
            }
            purchase.products.map { productId ->
                OwnedPurchase(
                    productId = productId,
                    state = state,
                    acknowledged = purchase.isAcknowledged,
                    purchaseTimeMillis = purchase.purchaseTime,
                    orderId = purchase.orderId,
                )
            }
        }
        // Acknowledge a real purchase so Play does not refund it after three days. A failure is
        // not shown to the driver: the next query sees it unacknowledged and tries again.
        purchases
            .filter { it.purchaseState == Purchase.PurchaseState.PURCHASED && !it.isAcknowledged }
            .filter { purchase -> purchase.products.any { ProPlan.forProductId(it) != null } }
            .forEach { purchase -> acknowledge(purchase.purchaseToken) }

        val grant = BillingEntitlements.resolve(owned, System.currentTimeMillis(), currentEntitlements())
        busyPlan = null
        if (grant != null) onGrant(grant)
        val pending = owned.any { it.state == PurchaseState.PENDING && ProPlan.forProductId(it.productId) != null }
        val message = when {
            fromRestore && grant?.tier == Tier.PRO -> "Restored from Google Play."
            fromRestore -> "No active Pro purchase was found on this account."
            grant?.tier == Tier.PRO -> "Pro is active on this account."
            pending -> "Payment is pending in Google Play. Pro turns on when it clears."
            else -> null
        }
        ready(message)
    }

    private fun acknowledge(purchaseToken: String) {
        val billing = client ?: return
        val params = AcknowledgePurchaseParams.newBuilder().setPurchaseToken(purchaseToken).build()
        billing.acknowledgePurchase(params) { _ ->
            // Kept quiet on purpose; see applyPurchases.
        }
    }

    /** The recurring price for a subscription (the last phase) or the one-time price. */
    private fun priceLabel(detail: ProductDetails): String? =
        detail.oneTimePurchaseOfferDetails?.formattedPrice
            ?: detail.subscriptionOfferDetails?.firstOrNull()
                ?.pricingPhases?.pricingPhaseList?.lastOrNull()?.formattedPrice

    private fun setupFailure(result: BillingResult): BillingUiState = when (result.responseCode) {
        BillingClient.BillingResponseCode.BILLING_UNAVAILABLE ->
            BillingUiState.Unavailable(
                "Google Play Billing is not available on this phone. Install or update Google Play, then try again.",
            )
        BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE,
        BillingClient.BillingResponseCode.SERVICE_TIMEOUT,
        BillingClient.BillingResponseCode.SERVICE_DISCONNECTED,
        BillingClient.BillingResponseCode.NETWORK_ERROR,
        ->
            BillingUiState.Unavailable(
                "Google Play is not reachable right now. Check the connection and try again.",
            )
        else ->
            BillingUiState.Error("Google Play Billing could not start (code ${result.responseCode}). Try again.")
    }

    private fun failureState(prefix: String, result: BillingResult): BillingUiState = when (result.responseCode) {
        BillingClient.BillingResponseCode.BILLING_UNAVAILABLE ->
            BillingUiState.Unavailable(
                "Google Play Billing is not available on this phone. Install or update Google Play, then try again.",
            )
        BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE,
        BillingClient.BillingResponseCode.SERVICE_TIMEOUT,
        BillingClient.BillingResponseCode.SERVICE_DISCONNECTED,
        BillingClient.BillingResponseCode.NETWORK_ERROR,
        ->
            BillingUiState.Unavailable(
                "Google Play is not reachable right now. Check the connection and try again.",
            )
        BillingClient.BillingResponseCode.FEATURE_NOT_SUPPORTED ->
            BillingUiState.Unavailable(
                "This version of Google Play does not support this purchase. Update the Play Store, then try again.",
            )
        BillingClient.BillingResponseCode.ITEM_UNAVAILABLE ->
            BillingUiState.Error("$prefix: this plan is not for sale on this account right now.")
        BillingClient.BillingResponseCode.DEVELOPER_ERROR ->
            BillingUiState.Error("$prefix: Google Play rejected the request. Check the Pro products in Play Console.")
        else ->
            BillingUiState.Error("$prefix (Google Play code ${result.responseCode}). Try again.")
    }

    private fun ready(message: String? = null) {
        val offers = plans
        emit(
            if (offers.isEmpty()) {
                BillingUiState.NotConfigured
            } else {
                BillingUiState.Ready(plans = offers, busyPlan = busyPlan, message = message)
            },
        )
    }

    private fun emit(state: BillingUiState) {
        if (!closed) onState(state)
    }

    private fun onMain(block: () -> Unit) {
        if (closed) return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post { if (!closed) block() }
        }
    }
}
