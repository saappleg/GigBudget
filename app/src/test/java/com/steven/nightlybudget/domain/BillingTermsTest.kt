package com.steven.nightlybudget.domain

import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BillingTermsTest {
    @Test fun selectedOfferShowsTrialAndRenewal() {
        val text = BillingTerms.describe(listOf(
            BillingPhase("$0.00", "P1W", 1, free = true, recurring = false),
            BillingPhase("$4.99", "P1M", 0, free = false, recurring = true),
        ))!!
        assertTrue(text.contains("Free for 7 days"))
        assertTrue(text.contains("$4.99 every 1 month until canceled"))
    }

    @Test fun unknownPeriodCannotBeSold() {
        assertNull(BillingTerms.describe(emptyList()))
        assertNull(BillingTerms.describe(listOf(BillingPhase("$4.99", "unknown", 1, false, true))))
    }
}
