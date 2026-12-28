package com.steven.nightlybudget.data

import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AccountKind
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.BudgetItem
import com.steven.nightlybudget.domain.PayoutTiming
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * Accounts the driver adds: a second bank account, another cash stash or a gig app. They behave
 * like the built-in ones in every picker, balance and payout, and can be removed once they are
 * empty; the nights saved on them keep their name.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DynamicAccountsTest {

    private fun freshRepository(): BudgetRepository {
        val context = RuntimeEnvironment.getApplication()
        File(context.filesDir, "nightly_budget.json").delete()
        return BudgetRepository(context)
    }

    @Test
    fun `an added bank account joins the pickers and survives a reload`() {
        val repo = freshRepository()
        repo.setBalances(mapOf(Account.BANK to 10_000L))

        assertTrue(repo.addAccount("  Chase   Checking ", AccountKind.BANK))

        val state = repo.state.value
        val chase = state.settings.customAccounts.single()
        assertEquals("CUSTOM_1", chase.id)
        assertEquals("Chase Checking", chase.label)
        assertEquals(AccountKind.BANK, chase.kind)
        assertEquals(listOf(Account.CASH, Account.BANK, chase), state.moneyAccounts())
        assertEquals(listOf(Account.CASH, Account.BANK, chase) + Account.GIGS, state.visibleAccounts())
        assertEquals(10_000L, state.totalBalance())

        val reloaded = BudgetRepository(RuntimeEnvironment.getApplication()).state.value
        assertEquals(listOf(chase), reloaded.settings.customAccounts)
        assertEquals(listOf(Account.CASH, Account.BANK, chase), reloaded.moneyAccounts())
        assertEquals(0L, reloaded.balance(chase))
    }

    @Test
    fun `blank, duplicate and built-in names are refused`() {
        val repo = freshRepository()

        assertFalse(repo.addAccount("   ", AccountKind.BANK))
        assertFalse(repo.addAccount("Bank", AccountKind.BANK))
        assertFalse(repo.addAccount("uber", AccountKind.GIG))
        assertTrue(repo.addAccount("Savings", AccountKind.CASH))
        assertFalse(repo.addAccount("savings", AccountKind.BANK))

        assertEquals(1, repo.state.value.settings.customAccounts.size)
    }

    @Test
    fun `a removed account cannot be added again under its old name`() {
        val repo = freshRepository()
        assertTrue(repo.addAccount("Savings", AccountKind.BANK))
        assertTrue(repo.removeAccount(repo.state.value.settings.customAccounts.single()))

        assertFalse(repo.addAccount("Savings", AccountKind.BANK))
        assertTrue(repo.addAccount("Savings 2", AccountKind.BANK))
    }

    @Test
    fun `an added gig app logs fares, tips and instant cash-outs in its own balance`() {
        val repo = freshRepository()
        assertTrue(repo.addAccount("Instacart", AccountKind.GIG))
        val app = repo.state.value.settings.customAccounts.single()
        assertTrue(app in repo.state.value.platforms())
        assertTrue(app in repo.state.value.visibleAccounts())

        repo.quickLog(app, 4_000L, tipCents = 500L)

        val state = repo.state.value
        assertEquals(4_500L, state.balance(app))
        val shift = state.shifts.single()
        assertEquals(4_000L, shift.earningsFor(app))
        assertEquals(500L, shift.tipsFor(app))
        assertEquals(4_500L, shift.earningsCents)
        assertEquals(500L, shift.tipsCents)
        assertTrue(app in shift.gigAccountsOn)

        assertTrue(repo.transfer(app, Account.BANK, 4_500L, 150L))
        assertEquals(0L, repo.state.value.balance(app))
        assertEquals(4_350L, repo.state.value.balance(Account.BANK))
        assertEquals(4_350L, repo.state.value.totalBalance())
        assertEquals(150L, repo.state.value.shifts.single().otherCents)
    }

    @Test
    fun `a removed account must be empty and pay no open bill`() {
        val repo = freshRepository()
        assertFalse(repo.removeAccount(Account.BANK))
        assertTrue(repo.addAccount("Savings", AccountKind.BANK))
        assertTrue(repo.addAccount("Bills", AccountKind.BANK))
        val savings = repo.state.value.settings.customAccounts[0]
        val bills = repo.state.value.settings.customAccounts[1]

        repo.setBalance(savings, 2_500L)
        assertFalse(repo.removeAccount(savings))
        assertTrue(savings in repo.state.value.settings.customAccounts)
        val balanceBlocker = repo.state.value.accountRemovalBlocker(savings)
        assertNotNull(balanceBlocker)
        assertTrue(balanceBlocker!!.contains("$25.00"))

        repo.setBalance(savings, 0L)
        repo.addItem(BudgetItem("rent", "Rent", 50_000L, payingAccount = bills))
        assertFalse(repo.removeAccount(bills))
        val billBlocker = repo.state.value.accountRemovalBlocker(bills)
        assertNotNull(billBlocker)
        assertTrue(billBlocker!!.contains("Rent"))

        assertTrue(repo.removeAccount(savings))
        val state = repo.state.value
        assertFalse(savings in state.visibleAccounts())
        assertFalse(savings in state.allAccounts())
        assertTrue(savings in state.settings.retiredAccounts)
        assertFalse(savings in state.moneyAccounts())
    }

    @Test
    fun `history and activity keep the label of a removed account after a reload`() {
        val repo = freshRepository()
        assertTrue(repo.addAccount("Instacart", AccountKind.GIG))
        val app = repo.state.value.settings.customAccounts.single()
        repo.quickLog(app, 4_000L)
        assertTrue(repo.transfer(app, Account.BANK, 4_000L))
        assertTrue(repo.removeAccount(app))

        val reloaded = BudgetRepository(RuntimeEnvironment.getApplication()).state.value
        assertFalse(app in reloaded.gigAccounts())
        assertFalse(app in reloaded.platforms())
        assertTrue(reloaded.settings.retiredAccounts.any { it.id == app.id && it.label == "Instacart" })
        val shift = reloaded.shifts.single()
        assertEquals(4_000L, shift.earningsFor(app))
        assertEquals("Instacart", shift.gigAccountsOn.first { it.id == app.id }.label)
        val transferEvent = reloaded.activity.firstOrNull { "Instacart" in it.description }
        assertNotNull(transferEvent)
        assertTrue(transferEvent!!.changes.keys.any { it.id == app.id && it.label == "Instacart" })
        assertEquals(4_000L, reloaded.balance(Account.BANK))
    }

    @Test
    fun `a pending payout on an added gig app waits for the weekly run`() {
        val repo = freshRepository()
        repo.replaceAll(repo.state.value.copy(settings = repo.state.value.settings.copy(pendingEnabled = true)))
        assertTrue(repo.addAccount("Instacart", AccountKind.GIG))
        val app = repo.state.value.settings.customAccounts.single()
        repo.setPayoutTiming(app, PayoutTiming.WEEKLY)

        repo.quickLog(app, 4_000L)

        val state = repo.state.value
        assertEquals(4_000L, state.pendingTotal())
        assertEquals(4_000L, state.pending[app])
        assertEquals(4_000L, state.balance(app))
        assertEquals(4_000L, state.pendingBalance(app))
    }

    @Test
    fun `malformed stored accounts are dropped and valid added accounts load`() {
        val base = BudgetStore.encode(AppState())
        val settings = base.getJSONObject("settings")
        settings.put("customAccounts", JSONArray().apply {
            put(JSONObject().put("id", "CUSTOM_2").put("label", " Chase ").put("kind", "BANK"))
            put(JSONObject().put("id", "UBER").put("label", "Fake Uber").put("kind", "GIG"))
            put(JSONObject().put("id", "CUSTOM_0").put("label", "Zero").put("kind", "BANK"))
            put(JSONObject().put("id", "CUSTOM_3").put("label", "   ").put("kind", "BANK"))
            put(JSONObject().put("id", "CUSTOM_4").put("label", "Odd").put("kind", "UNKNOWN"))
            put(JSONObject().put("id", "CUSTOM_2").put("label", "Twin").put("kind", "CASH"))
        })

        val decoded = BudgetStore.decode(base)

        val account = decoded.settings.customAccounts.single()
        assertEquals("CUSTOM_2", account.id)
        assertEquals("Chase", account.label)
        assertEquals(AccountKind.BANK, account.kind)
    }

    @Test
    fun `plaid review syncs an added account and skips one that was removed`() {
        val chase = Account("CUSTOM_1", "Chase", AccountKind.BANK)
        val item = PlaidLinkedItemSnapshot(
            "item", "Bank", listOf(
                PlaidBankAccountSnapshot("a1", "Checking", null, "depository", "checking", 12_000L, 12_500L, "USD", Account.BANK),
                PlaidBankAccountSnapshot("a2", "Savings", null, "depository", "savings", 30_000L, 30_000L, "USD", chase),
            ), 200L,
        )
        val linked = PlaidBalanceState(items = listOf(item), moneySyncBatchAtMillis = 200L)

        val review = linked.moneySyncReview(listOf(Account.CASH, Account.BANK, chase)) { 0L }
        assertEquals(listOf(Account.BANK, chase), review!!.changes.map { it.account })
        assertEquals(mapOf(Account.BANK to 12_500L, chase to 30_000L), review.replacements)

        // Chase was removed from Money: the stale assignment is not written into any account.
        val afterRemoval = linked.moneySyncReview(listOf(Account.CASH, Account.BANK)) {
            if (it == Account.BANK) 12_500L else 0L
        }
        assertNull(afterRemoval)
    }
}
