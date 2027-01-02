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
import com.steven.nightlybudget.domain.BillingOwnershipQueries
import com.steven.nightlybudget.domain.BillingProductGroup
import com.steven.nightlybudget.domain.OwnershipAnswer
import com.steven.nightlybudget.domain.OwnershipPart
import com.steven.nightlybudget.domain.BillingUiState
import com.steven.nightlybudget.domain.EntitlementGrant
import com.steven.nightlybudget.domain.DomainText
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
    private var connectionGeneration = 0L
    private val ownershipQueries = BillingOwnershipQueries<Purchase, BillingResult>()

    private fun localized(english: String, spanish: String) = DomainText.t(english, spanish)

    /** Connects to Play, reads the plans and refreshes the entitlement from owned purchases. */
    fun start(ownershipOnly: Boolean = false) {
        if (closed) return
        teardown()
        emit(BillingUiState.Loading)
        val generation = connectionGeneration
        val listener = PurchasesUpdatedListener { result, purchases ->
            onMain { if (generation == connectionGeneration) handlePurchaseUpdate(result, purchases) }
        }
        val billing = try {
            BillingClient.newBuilder(appContext)
                .setListener(listener)
                .enableAutoServiceReconnection()
                .enablePendingPurchases(
                    PendingPurchasesParams.newBuilder()
                        .enableOneTimeProducts()
                        .enablePrepaidPlans()
                        .build(),
                )
                .build()
        } catch (e: Exception) {
            emit(BillingUiState.Unavailable(localized("Google Play Billing is not available on this phone.", "Google Play Billing no está disponible en este teléfono.")))
            return
        }
        client = billing
        try {
            billing.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(billingResult: BillingResult) {
                onMain {
                    if (closed || client !== billing) return@onMain
                    if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                        queryOwnedPurchases(fromRestore = false)
                        if (!ownershipOnly) loadProducts {}
                    } else {
                        emit(setupFailure(billingResult))
                    }
                }
            }

            override fun onBillingServiceDisconnected() {
                onMain {
                    if (closed || client !== billing) return@onMain
                    busyPlan = null
                    emit(BillingUiState.Unavailable(localized("Google Play disconnected. Tap Try again to reconnect.", "Google Play se desconectó. Pulsa Reintentar para conectar.")))
                }
            }
            })
        } catch (_: RuntimeException) {
            teardown()
            emit(BillingUiState.Unavailable(localized(
                "Could not connect to Google Play. Try again.",
                "No se pudo conectar con Google Play. Inténtalo de nuevo.",
            )))
        }
    }

    /** Opens Play's purchase sheet for [plan]. Call from the main thread with the live Activity. */
    fun buy(activity: Activity, offer: PlanOffer) {
        if (closed) return
        val plan = offer.plan
        if (offer !in plans) {
            ready(localized("This offer changed. Refresh the plans and try again.", "Esta oferta cambió. Actualiza los planes e inténtalo de nuevo."))
            return
        }
        val billing = client
        if (billing == null || !billing.isReady) {
            emit(BillingUiState.Unavailable(localized("Google Play is not connected yet. Tap Try again.", "Google Play aún no está conectado. Pulsa Reintentar.")))
            return
        }
        val detail = details[plan.productId]
        if (detail == null) {
            ready(localized("This plan is not for sale on this account right now.", "Este plan no está a la venta para esta cuenta."))
            return
        }
        val currentToken = if (plan.isSubscription) subscriptionOffer(detail)?.offerToken
            else detail.oneTimePurchaseOfferDetails?.offerToken?.takeIf { it.isNotBlank() }
        val offerToken = offer.offerToken
        if (currentToken != offerToken || plan.isSubscription && offerToken.isNullOrBlank()) {
            emit(BillingUiState.Error(localized(
                "This offer changed. Refresh the plans and try again.",
                "Esta oferta cambió. Actualiza los planes e inténtalo de nuevo.",
            )))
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
        val launched = runCatching { billing.launchBillingFlow(activity, flow) }.getOrNull()
        if (launched == null) {
            busyPlan = null
            emit(BillingUiState.Error(localized("Could not open Google Play. Try again.", "No se pudo abrir Google Play. Inténtalo de nuevo.")))
        } else if (launched.responseCode != BillingClient.BillingResponseCode.OK) {
            busyPlan = null
            emit(failureState(localized("Play could not open the purchase sheet", "Play no pudo abrir la pantalla de compra"), launched))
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
        ready(localized("Checking Google Play…", "Comprobando Google Play…"))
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
        connectionGeneration++
        details.clear()
        plans = emptyList()
        busyPlan = null
        runCatching { old?.endConnection() }
    }

    private fun loadProducts(onLoaded: () -> Unit) {
        val billing = client ?: return
        val groups = ProPlan.entries.groupBy {
            if (it.isSubscription) BillingClient.ProductType.SUBS else BillingClient.ProductType.INAPP
        }
        var remaining = groups.size
        var error: BillingResult? = null
        var requestFailed = false
        val fetched = mutableMapOf<String, ProductDetails>()
        fun finishGroup() {
            remaining--
            if (remaining != 0 || closed || client !== billing) return
            details.clear()
            details.putAll(fetched)
            plans = ProPlan.entries.mapNotNull { plan ->
                details[plan.productId]?.let { detail ->
                    val price = priceLabel(detail)
                    val offer = if (plan.isSubscription) subscriptionOffer(detail) else null
                    val hasOffer = !plan.isSubscription || offer != null
                    val terms = offer?.pricingPhases?.pricingPhaseList?.map { phase ->
                        com.steven.nightlybudget.domain.BillingPhase(
                            phase.formattedPrice, phase.billingPeriod, phase.billingCycleCount,
                            phase.priceAmountMicros == 0L,
                            phase.recurrenceMode == ProductDetails.RecurrenceMode.INFINITE_RECURRING,
                        )
                    }?.let { com.steven.nightlybudget.domain.BillingTerms.describe(it) }
                    if (price != null && hasOffer && (!plan.isSubscription || terms != null)) {
                        val token = if (plan.isSubscription) offer?.offerToken else detail.oneTimePurchaseOfferDetails?.offerToken?.takeIf { it.isNotBlank() }
                        PlanOffer(plan, price, terms, token)
                    } else null
                }
            }
            busyPlan = null
            when {
                requestFailed -> emit(BillingUiState.Unavailable(localized("Could not read Google Play plans. Try again.", "No se pudieron leer los planes de Google Play. Inténtalo de nuevo.")))
                error != null -> emit(failureState(localized("Could not read the Pro plans from Google Play", "No se pudieron leer los planes Pro de Google Play"), error!!))
                plans.isEmpty() -> emit(BillingUiState.NotConfigured)
                else -> emit(BillingUiState.Ready(plans))
            }
            onLoaded()
        }
        groups.forEach { (type, group) ->
            val catalog = group.map { plan ->
                QueryProductDetailsParams.Product.newBuilder()
                    .setProductId(plan.productId).setProductType(type).build()
            }
            val params = QueryProductDetailsParams.newBuilder().setProductList(catalog).build()
            try {
                billing.queryProductDetailsAsync(params) { result, response ->
                    onMain {
                        if (closed || client !== billing) return@onMain
                        if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                            response.productDetailsList.forEach { fetched[it.productId] = it }
                        } else if (result.responseCode != BillingClient.BillingResponseCode.ITEM_UNAVAILABLE) {
                            error = result
                        }
                        finishGroup()
                    }
                }
            } catch (failure: RuntimeException) {
                requestFailed = true
                finishGroup()
            }
        }
    }

    private fun queryOwnedPurchases(fromRestore: Boolean) {
        val billing = client ?: return
        val generation = ownershipQueries.begin()

        fun receive(group: BillingProductGroup, part: OwnershipPart<Purchase, BillingResult>) {
            if (closed || client !== billing) return
            when (val answer = ownershipQueries.accept(generation, group, part)) {
                null -> Unit
                is OwnershipAnswer.Complete -> applyPurchases(answer.values, fromRestore)
                is OwnershipAnswer.Failed -> {
                    busyPlan = null
                    // A failed or partial query leaves the last verified access unchanged.
                    if (fromRestore) emit(failureState(localized("Could not restore purchases", "No se pudieron restaurar las compras"), answer.error))
                    else ready()
                }
            }
        }

        val groups = listOf(
            BillingProductGroup.SUBSCRIPTIONS to BillingClient.ProductType.SUBS,
            BillingProductGroup.ONE_TIME to BillingClient.ProductType.INAPP,
        )
        groups.forEach { (group, type) ->
            val params = QueryPurchasesParams.newBuilder().setProductType(type).build()
            try {
                billing.queryPurchasesAsync(params) { result, purchases ->
                    onMain {
                        val part = if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                            OwnershipPart.Success(purchases)
                        } else {
                            OwnershipPart.Failure(result)
                        }
                        receive(group, part)
                    }
                }
            } catch (_: RuntimeException) {
                receive(group, OwnershipPart.Failure(BillingResult.newBuilder()
                    .setResponseCode(BillingClient.BillingResponseCode.ERROR).build()))
            }
        }
    }

    private fun handlePurchaseUpdate(result: BillingResult, purchases: List<Purchase>?) {
        if (closed) return
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                val list = purchases ?: emptyList()
                // A purchase callback contains only changed purchases. Read the complete
                // ownership set before deciding whether a previous entitlement has expired.
                queryOwnedPurchases(fromRestore = false)
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> {
                busyPlan = null
                ready(localized("Purchase cancelled. Nothing was charged.", "Compra cancelada. No se hizo ningún cargo."))
            }
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                // The account already owns this plan: read what Play holds and grant from that.
                busyPlan = null
                queryOwnedPurchases(fromRestore = true)
            }
            else -> {
                busyPlan = null
                emit(failureState(localized("Play could not finish the purchase", "Play no pudo completar la compra"), result))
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
            fromRestore && grant?.tier == Tier.PRO -> localized("Restored from Google Play.", "Restaurado desde Google Play.")
            fromRestore -> localized("No active Pro purchase was found on this account.", "No se encontró una compra Pro activa en esta cuenta.")
            grant?.tier == Tier.PRO -> localized("Pro is active on this account.", "Pro está activo en esta cuenta.")
            pending -> localized("Payment is pending in Google Play. Pro turns on when it clears.", "El pago está pendiente en Google Play. Pro se activará cuando se complete.")
            else -> null
        }
        ready(message)
    }

    private fun acknowledge(purchaseToken: String) {
        val billing = client ?: return
        val params = AcknowledgePurchaseParams.newBuilder().setPurchaseToken(purchaseToken).build()
        try {
            billing.acknowledgePurchase(params) { result ->
                if (result.responseCode != BillingClient.BillingResponseCode.OK) {
                    AppLog.record(appContext, "billing acknowledgement", "Play code ${result.responseCode}")
                }
            }
        } catch (_: RuntimeException) {
            AppLog.record(appContext, "billing acknowledgement", "Request failed")
        }
    }

    /** Choose the same complete offer for its displayed terms and its purchase token. */
    private fun subscriptionOffer(detail: ProductDetails): ProductDetails.SubscriptionOfferDetails? =
        detail.subscriptionOfferDetails?.firstOrNull {
            it.offerToken.isNotBlank() && it.pricingPhases.pricingPhaseList.isNotEmpty()
        }

    private fun priceLabel(detail: ProductDetails): String? =
        detail.oneTimePurchaseOfferDetails?.formattedPrice
            ?: subscriptionOffer(detail)?.pricingPhases?.pricingPhaseList?.lastOrNull()?.formattedPrice

    private fun setupFailure(result: BillingResult): BillingUiState = when (result.responseCode) {
        BillingClient.BillingResponseCode.BILLING_UNAVAILABLE ->
            BillingUiState.Unavailable(
                localized("Google Play Billing is not available on this phone. Install or update Google Play, then try again.", "Google Play Billing no está disponible en este teléfono. Instala o actualiza Google Play e inténtalo de nuevo."),
            )
        BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE,
        BillingClient.BillingResponseCode.SERVICE_TIMEOUT,
        BillingClient.BillingResponseCode.SERVICE_DISCONNECTED,
        BillingClient.BillingResponseCode.NETWORK_ERROR,
        ->
            BillingUiState.Unavailable(
                localized("Google Play is not reachable right now. Check the connection and try again.", "No se puede conectar con Google Play. Comprueba la conexión e inténtalo de nuevo."),
            )
        else ->
            BillingUiState.Error("Google Play Billing could not start (code ${result.responseCode}). Try again.")
    }

    private fun failureState(prefix: String, result: BillingResult): BillingUiState = when (result.responseCode) {
        BillingClient.BillingResponseCode.BILLING_UNAVAILABLE ->
            BillingUiState.Unavailable(
                localized("Google Play Billing is not available on this phone. Install or update Google Play, then try again.", "Google Play Billing no está disponible en este teléfono. Instala o actualiza Google Play e inténtalo de nuevo."),
            )
        BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE,
        BillingClient.BillingResponseCode.SERVICE_TIMEOUT,
        BillingClient.BillingResponseCode.SERVICE_DISCONNECTED,
        BillingClient.BillingResponseCode.NETWORK_ERROR,
        ->
            BillingUiState.Unavailable(
                localized("Google Play is not reachable right now. Check the connection and try again.", "No se puede conectar con Google Play. Comprueba la conexión e inténtalo de nuevo."),
            )
        BillingClient.BillingResponseCode.FEATURE_NOT_SUPPORTED ->
            BillingUiState.Unavailable(
                localized("This version of Google Play does not support this purchase. Update the Play Store, then try again.", "Esta versión de Google Play no admite la compra. Actualiza Play Store e inténtalo de nuevo."),
            )
        BillingClient.BillingResponseCode.ITEM_UNAVAILABLE ->
            BillingUiState.Error("$prefix: this plan is not for sale on this account right now.")
        BillingClient.BillingResponseCode.DEVELOPER_ERROR ->
            BillingUiState.Error(localized(
                "$prefix. Google Play rejected the request. Try again later.",
                "$prefix. Google Play rechazó la solicitud. Inténtalo más tarde.",
            ))
        else ->
            BillingUiState.Error("$prefix (Google Play code ${result.responseCode}). Try again.")
    }

    private fun ready(message: String? = null) {
        val offers = plans
        emit(
            if (offers.isEmpty() && message == null) {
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
