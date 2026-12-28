package com.steven.nightlybudget.data

import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AccountKind
import com.steven.nightlybudget.domain.AutoTransfer
import com.steven.nightlybudget.domain.BudgetItem
import com.steven.nightlybudget.domain.PayoutTiming
import com.steven.nightlybudget.domain.TaxReminder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate

/** Persistence and actions for the release follow-ups: several auto-transfer rules, per-app
 * payout days, reminder switches and the mileage rate. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FollowUpStoreTest {
    private fun freshRepository(): BudgetRepository {
        val context = RuntimeEnvironment.getApplication()
        File(context.filesDir, "nightly_budget.json").delete()
        return BudgetRepository(context)
    }

    private fun reload(): BudgetRepository =
        BudgetRepository(RuntimeEnvironment.getApplication())

    @Test
    fun `several auto transfer rules persist and run in order on a landed payout`() {
        val repo = freshRepository()
        repo.update(recordActivity = false) {
            it.copy(settings = it.settings.copy(pendingEnabled = true))
        }
        assertTrue(repo.addAccount("Bills", AccountKind.BANK))
        val bills = repo.state.value.settings.customAccounts.single()

        val rules = listOf(
            AutoTransfer(Account.UBER, bills, 10),
            AutoTransfer(Account.UBER, Account.CASH, 20),
            AutoTransfer(Account.LYFT, bills, 25),
        )
        assertTrue(repo.setAutoTransfers(rules))
        assertEquals(rules, repo.state.value.settings.autoTransfers)
        assertEquals(rules, reload().state.value.settings.autoTransfers)

        repo.quickLog(Account.UBER, 10_000L)
        repo.markPayoutLanded(Account.UBER, 10_000L)

        val landed = repo.state.value
        // 10% and 20% of the same landed payout both move; 70% stays with Uber.
        assertEquals(7_000L, landed.balance(Account.UBER))
        assertEquals(1_000L, landed.balance(bills))
        assertEquals(2_000L, landed.balance(Account.CASH))
        assertEquals("Uber payout landed · 10% → Bills, 20% → Cash", repo.moneyUndoLabel())

        // Rules that add to more than 100% for one app are refused as a set.
        assertFalse(
            repo.setAutoTransfers(
                listOf(
                    AutoTransfer(Account.UBER, bills, 60),
                    AutoTransfer(Account.UBER, Account.CASH, 50),
                ),
            ),
        )
        assertEquals(rules, repo.state.value.settings.autoTransfers)
    }

    @Test
    fun `removing an account drops its per app payout day and its auto transfer rules`() {
        val repo = freshRepository()
        assertTrue(repo.addAccount("Insta", AccountKind.GIG))
        val insta = repo.state.value.settings.customAccounts.single()
        assertTrue(repo.addAccount("Bills", AccountKind.BANK))
        val bills = repo.state.value.settings.customAccounts.first { it.id != insta.id }

        repo.setPayoutDayFor(insta, DayOfWeek.THURSDAY)
        assertEquals(DayOfWeek.THURSDAY, repo.state.value.settings.payoutDayFor(insta))
        assertTrue(repo.setAutoTransfers(listOf(
            AutoTransfer(insta, bills, 20),
            AutoTransfer(Account.UBER, bills, 10),
        )))

        assertTrue(repo.removeAccount(insta))
        assertFalse(insta in repo.state.value.settings.payoutDays)
        assertEquals(
            listOf(Account.UBER),
            repo.state.value.settings.autoTransfers.map { it.from },
        )
        val reloaded = reload().state.value
        assertFalse(insta in reloaded.settings.payoutDays)
        assertEquals(listOf(Account.UBER), reloaded.settings.autoTransfers.map { it.from })
    }

    @Test
    fun `per app payout day mileage rate and reminder switches survive a reload`() {
        val repo = freshRepository()
        repo.update(recordActivity = false) {
            it.copy(settings = it.settings.copy(taxPercent = 20))
        }

        repo.setPayoutDayFor(Account.LYFT, DayOfWeek.WEDNESDAY)
        repo.setMileageRate(67)
        repo.setPayoutReminderEnabled(true)
        repo.setTaxReminderEnabled(true)

        val settings = reload().state.value.settings
        assertEquals(DayOfWeek.WEDNESDAY, settings.payoutDayFor(Account.LYFT))
        assertEquals(settings.payoutDay, settings.payoutDayFor(Account.UBER))
        assertEquals(67L, settings.mileageRateCents)
        assertTrue(settings.payoutReminderEnabled)
        assertTrue(settings.taxReminderEnabled)

        // Setting the app back to the budget day clears the override.
        repo.setPayoutDayFor(Account.LYFT, null)
        assertTrue(repo.state.value.settings.payoutDays.isEmpty())
        assertFalse(Account.LYFT in reload().state.value.settings.payoutDays)
        // The stored rate is clamped to a sane range.
        repo.setMileageRate(9_999)
        assertEquals(500L, reload().state.value.settings.mileageRateCents)
    }

    @Test
    fun `a legacy single auto transfer file becomes a one rule list`() {
        val repo = freshRepository()
        repo.update(recordActivity = false) {
            it.copy(settings = it.settings.copy(pendingEnabled = true))
        }
        repo.quickLog(Account.UBER, 1_000L)
        val json = BudgetStore.encode(repo.state.value)
        val settings = json.getJSONObject("settings")
        settings.remove("autoTransfers")
        settings.put(
            "autoTransfer",
            org.json.JSONObject().apply {
                put("from", Account.UBER.name)
                put("to", Account.BANK.name)
                put("percent", 30)
            },
        )
        val decoded = BudgetStore.decodeBackup(json).settings
        assertEquals(1, decoded.autoTransfers.size)
        assertEquals(Account.UBER, decoded.autoTransfers.single().from)
        assertEquals(Account.BANK, decoded.autoTransfers.single().to)
        assertEquals(30, decoded.autoTransfers.single().percent)
    }

    @Test
    fun `tax reminder has no due date until a rate and switch are set`() {
        val repo = freshRepository()
        val today = LocalDate.of(2026, 4, 10)
        val base = repo.state.value.copy(
            settings = repo.state.value.settings.copy(taxPercent = 0, taxReminderEnabled = false),
        )
        assertEquals(null, TaxReminder.dueSoon(base, today))

        repo.update(recordActivity = false) {
            it.copy(settings = it.settings.copy(taxPercent = 20))
        }
        repo.setTaxReminderEnabled(true)
        assertEquals(LocalDate.of(2026, 4, 15), TaxReminder.dueSoon(repo.state.value, today))
    }
}
