package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BillingTest {

    private val now = 1_800_000_000_000L

    private fun owned(
        plan: ProPlan,
        state: PurchaseState = PurchaseState.PURCHASED,
        acknowledged: Boolean = true,
    ) = OwnedPurchase(
        productId = plan.productId,
        state = state,
        acknowledged = acknowledged,
        purchaseTimeMillis = now - 60_000L,
    )

    @Test
    fun `plan product ids are distinct and stable`() {
        assertEquals("pro_monthly", ProPlan.MONTHLY.productId)
        assertEquals("pro_yearly", ProPlan.YEARLY.productId)
        assertEquals("pro_lifetime", ProPlan.LIFETIME.productId)
        assertEquals(3, ProPlan.entries.map { it.productId }.toSet().size)
        assertTrue(ProPlan.MONTHLY.isSubscription)
        assertTrue(ProPlan.YEARLY.isSubscription)
        assertFalse(ProPlan.LIFETIME.isSubscription)
    }

    @Test
    fun `a product id maps back to its plan and unknown ids map to nothing`() {
        ProPlan.entries.forEach { plan ->
            assertEquals(plan, ProPlan.forProductId(plan.productId))
        }
        assertNull(ProPlan.forProductId("pro_weekly"))
        assertNull(ProPlan.forProductId(""))
    }

    @Test
    fun `lifetime unlocks every pro feature`() {
        assertEquals(ProFeature.entries.toSet(), BillingEntitlements.LIFETIME_FEATURES)
    }

    @Test
    fun `no purchases gives the free plan`() {
        val grant = BillingEntitlements.resolve(emptyList(), now, Entitlements())
        assertNotNull(grant)
        assertEquals(Tier.FREE, grant!!.tier)
        assertTrue(grant.permanent.isEmpty())
        assertEquals(0L, grant.trialEndsAtMillis)
    }

    @Test
    fun `an unreachable store keeps the stored answer`() {
        assertNull(BillingEntitlements.resolve(null, now, Entitlements(tier = Tier.PRO)))
    }

    @Test
    fun `an active monthly subscription grants pro`() {
        val grant = BillingEntitlements.resolve(listOf(owned(ProPlan.MONTHLY)), now, Entitlements())
        assertEquals(Tier.PRO, grant!!.tier)
        assertTrue(grant.permanent.isEmpty())
        val entitlements = Entitlements(grant.tier, grant.permanent, grant.trialEndsAtMillis)
        ProFeature.entries.forEach { assertTrue(entitlements.grants(it, now)) }
    }

    @Test
    fun `an active yearly subscription grants pro`() {
        val grant = BillingEntitlements.resolve(listOf(owned(ProPlan.YEARLY)), now, Entitlements())
        assertEquals(Tier.PRO, grant!!.tier)
        assertTrue(grant.permanent.isEmpty())
    }

    @Test
    fun `a pending purchase grants nothing`() {
        val grant = BillingEntitlements.resolve(
            listOf(owned(ProPlan.MONTHLY, state = PurchaseState.PENDING)),
            now,
            Entitlements(trialEndsAtMillis = now + 5_000L),
        )
        assertEquals(Tier.FREE, grant!!.tier)
        assertTrue(grant.permanent.isEmpty())
        assertEquals("a pending purchase clears any earlier trial end", 0L, grant.trialEndsAtMillis)
    }

    @Test
    fun `a pending lifetime purchase grants nothing outright`() {
        val grant = BillingEntitlements.resolve(
            listOf(owned(ProPlan.LIFETIME, state = PurchaseState.PENDING)),
            now,
            Entitlements(),
        )
        assertEquals(Tier.FREE, grant!!.tier)
        assertTrue(grant.permanent.isEmpty())
    }

    @Test
    fun `a purchase in another state grants nothing`() {
        val grant = BillingEntitlements.resolve(
            listOf(owned(ProPlan.LIFETIME, state = PurchaseState.OTHER)),
            now,
            Entitlements(),
        )
        assertEquals(Tier.FREE, grant!!.tier)
        assertTrue(grant.permanent.isEmpty())
    }

    @Test
    fun `the lifetime purchase grants pro and every feature outright`() {
        val grant = BillingEntitlements.resolve(listOf(owned(ProPlan.LIFETIME)), now, Entitlements())
        assertEquals(Tier.PRO, grant!!.tier)
        assertEquals(ProFeature.entries.toSet(), grant.permanent)
        val entitlements = Entitlements(grant.tier, grant.permanent, grant.trialEndsAtMillis)
        ProFeature.entries.forEach { assertTrue(entitlements.grants(it, now)) }
    }

    @Test
    fun `a monthly subscription beside the lifetime purchase keeps both grants`() {
        val grant = BillingEntitlements.resolve(
            listOf(owned(ProPlan.MONTHLY), owned(ProPlan.LIFETIME)),
            now,
            Entitlements(),
        )
        assertEquals(Tier.PRO, grant!!.tier)
        assertEquals(BillingEntitlements.LIFETIME_FEATURES, grant.permanent)
    }

    @Test
    fun `products this app did not make are ignored`() {
        val unknown = OwnedPurchase("some_other_sku", PurchaseState.PURCHASED, true, now)
        val grant = BillingEntitlements.resolve(listOf(unknown), now, Entitlements())
        assertEquals(Tier.FREE, grant!!.tier)
        assertTrue(grant.permanent.isEmpty())
    }

    @Test
    fun `an active subscription keeps an existing trial end`() {
        val trialEnd = now + 86_400_000L
        val grant = BillingEntitlements.resolve(
            listOf(owned(ProPlan.YEARLY)),
            now,
            Entitlements(trialEndsAtMillis = trialEnd),
        )
        assertEquals(trialEnd, grant!!.trialEndsAtMillis)
    }

    @Test
    fun `a lapsed subscription clears the old trial end`() {
        val grant = BillingEntitlements.resolve(
            emptyList(),
            now,
            Entitlements(tier = Tier.PRO, trialEndsAtMillis = now + 86_400_000L),
        )
        assertEquals(Tier.FREE, grant!!.tier)
        assertEquals(0L, grant.trialEndsAtMillis)
    }

    @Test
    fun `the lifetime purchase alone does not keep a subscription trial`() {
        val grant = BillingEntitlements.resolve(
            listOf(owned(ProPlan.LIFETIME)),
            now,
            Entitlements(trialEndsAtMillis = now + 86_400_000L),
        )
        assertEquals(Tier.PRO, grant!!.tier)
        assertEquals(0L, grant.trialEndsAtMillis)
    }

    @Test
    fun `the purchase time in the past does not expire an active subscription`() {
        val old = OwnedPurchase(
            productId = ProPlan.MONTHLY.productId,
            state = PurchaseState.PURCHASED,
            acknowledged = true,
            purchaseTimeMillis = now - 400L * 24 * 60 * 60 * 1000,
        )
        val grant = BillingEntitlements.resolve(listOf(old), now, Entitlements())
        assertEquals(Tier.PRO, grant!!.tier)
    }
}
