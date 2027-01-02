package com.steven.nightlybudget.data

import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.BudgetItem
import java.time.DayOfWeek
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SetupAuditTest {
    @Test fun firstBillAndBalancesSaveTogether() {
        val repo = BudgetRepository(RuntimeEnvironment.getApplication())
        val before = repo.state.value
        val bill = BudgetItem("first", "Phone", 3500, "2027-01-12")
        assertFalse(repo.completeSetup(emptySet(), 100, 200, DayOfWeek.FRIDAY, mapOf(Account.CASH to 5000), bill))
        assertFalse(repo.completeSetup(setOf(DayOfWeek.MONDAY), 100, 200, DayOfWeek.FRIDAY,
            mapOf(Account.CASH to 5000), bill.copy(amountCents = 0)))
        assertEquals(before, repo.state.value)
        assertTrue(repo.completeSetup(setOf(DayOfWeek.MONDAY), 100, 200, DayOfWeek.FRIDAY,
            mapOf(Account.CASH to 5000), bill))
        assertEquals(5000L, repo.state.value.balance(Account.CASH))
        assertEquals(bill, repo.state.value.items.single())
        assertTrue(repo.state.value.settings.onboarded)
        assertFalse(repo.completeSetup(setOf(DayOfWeek.MONDAY), 100, 200, DayOfWeek.FRIDAY,
            mapOf(Account.CASH to 5000), bill))
    }
}
