package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BillingOwnershipQueriesTest {
    private class FakeGateway {
        val queries = BillingOwnershipQueries<String, String>()
        val replies = mutableListOf<OwnershipAnswer<String, String>>()

        fun start(): (BillingProductGroup, OwnershipPart<String, String>) -> Unit {
            val generation = queries.begin()
            return { group, part ->
                queries.accept(generation, group, part)?.let(replies::add)
            }
        }
    }

    @Test fun completeOwnershipInEitherOrder() {
        val gateway = FakeGateway()
        val reply = gateway.start()
        reply(BillingProductGroup.ONE_TIME, OwnershipPart.Success(listOf("lifetime")))
        assertEquals(emptyList<Any>(), gateway.replies)
        reply(BillingProductGroup.SUBSCRIPTIONS, OwnershipPart.Success(listOf("monthly")))
        assertEquals(listOf(OwnershipAnswer.Complete(listOf("monthly", "lifetime"))), gateway.replies)
    }

    @Test fun partialFailureNeverProducesAnOwnershipList() {
        val gateway = FakeGateway()
        val reply = gateway.start()
        reply(BillingProductGroup.SUBSCRIPTIONS, OwnershipPart.Success(listOf("monthly")))
        reply(BillingProductGroup.ONE_TIME, OwnershipPart.Failure("offline"))
        assertEquals(listOf(OwnershipAnswer.Failed("offline")), gateway.replies)
        assertNull(BillingEntitlements.resolve(null, 0, Entitlements(tier = Tier.PRO)))
    }

    @Test fun retryIgnoresStaleAndDuplicateCallbacks() {
        val gateway = FakeGateway()
        val old = gateway.start()
        old(BillingProductGroup.SUBSCRIPTIONS, OwnershipPart.Success(listOf("old")))
        val retry = gateway.start()
        old(BillingProductGroup.ONE_TIME, OwnershipPart.Success(listOf("stale")))
        retry(BillingProductGroup.SUBSCRIPTIONS, OwnershipPart.Success(emptyList()))
        retry(BillingProductGroup.SUBSCRIPTIONS, OwnershipPart.Failure("duplicate"))
        retry(BillingProductGroup.ONE_TIME, OwnershipPart.Success(listOf("lifetime")))
        retry(BillingProductGroup.ONE_TIME, OwnershipPart.Failure("duplicate"))
        assertEquals(listOf(OwnershipAnswer.Complete(listOf("lifetime"))), gateway.replies)
    }
}
