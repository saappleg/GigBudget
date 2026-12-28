package com.steven.nightlybudget.data

import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AccountKind
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.GigBlock
import com.steven.nightlybudget.domain.SettingsSearch
import com.steven.nightlybudget.ui.gigSuggestions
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
 * Follow-ups on added accounts: bank hints from Plaid, renaming, removing with a balance move and
 * Undo, payroll-style auto-transfer on landed payouts, and the tools (blocks, backup balance,
 * shortcuts order and Plaid matching) that now accept added gig apps and accounts.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AccountToolsTest {

    private fun freshRepository(): BudgetRepository {
        val context = RuntimeEnvironment.getApplication()
        File(context.filesDir, "nightly_budget.json").delete()
        return BudgetRepository(context)
    }

    private fun reload(): AppState = BudgetRepository(RuntimeEnvironment.getApplication()).state.value

    private fun weekly(repo: BudgetRepository) {
        repo.update(recordActivity = false) {
            it.copy(settings = it.settings.copy(pendingEnabled = true))
        }
    }

    @Test
    fun `a bank hint added from plaid is stored, shown and kept through a rename and reload`() {
        val repo = freshRepository()
        assertTrue(repo.addAccount("  Chase   Checking ", AccountKind.BANK, " Chase ", "12-34-5678"))

        val chase = repo.state.value.settings.customAccounts.single()
        assertEquals("Chase", chase.institution)
        assertEquals("1234", chase.mask)
        assertEquals("Chase ••1234", chase.hint)
        assertEquals("Chase Checking · Chase ••1234", chase.displayLabel)
        assertNull(Account.BANK.hint)

        assertTrue(repo.renameAccount(chase, "Main Chase"))
        val renamed = repo.state.value.settings.customAccounts.single()
        assertEquals("Main Chase", renamed.label)
        assertEquals("Main Chase · Chase ••1234", renamed.displayLabel)

        val reloaded = reload().settings.customAccounts.single()
        assertEquals("Chase", reloaded.institution)
        assertEquals("1234", reloaded.mask)
        assertEquals("Main Chase", reloaded.label)
    }

    @Test
    fun `renaming refuses built-ins, duplicate names and no-ops`() {
        val repo = freshRepository()
        assertTrue(repo.addAccount("Chase", AccountKind.BANK))
        assertTrue(repo.addAccount("Savings", AccountKind.CASH))
        val chase = repo.state.value.settings.customAccounts.first()

        assertFalse(repo.renameAccount(Account.BANK, "Main Bank"))
        assertFalse(repo.renameAccount(chase, "savings"))
        assertFalse(repo.renameAccount(chase, "Chase"))
        assertFalse(repo.renameAccount(chase, "Uber"))
        assertFalse(repo.renameAccount(chase, "   "))
        assertTrue(repo.renameAccount(chase, "  Chase   Checking "))
        assertEquals("Chase Checking", repo.state.value.settings.customAccounts.first().label)
        assertEquals("Chase Checking", reload().settings.customAccounts.first().label)
    }

    @Test
    fun `renaming swaps the old name in saved nights, blocks and the auto-transfer rule`() {
        val repo = freshRepository()
        weekly(repo)
        assertTrue(repo.addAccount("Insta", AccountKind.GIG))
        val insta = repo.state.value.settings.customAccounts.single()
        assertTrue(repo.addAccount("Bills", AccountKind.BANK))
        val bills = repo.state.value.settings.customAccounts.first { it.id != insta.id }
        assertTrue(repo.setAutoTransfer(insta, bills, 25))

        repo.quickLog(insta, 4_000L)
        repo.logBlock(GigBlock("b1", "2026-12-20", insta, payoutCents = 5_000L, estimatedMinutes = 60))

        assertTrue(repo.renameAccount(insta, "Instacart"))

        fun assertFreshNames(state: AppState) {
            val night = state.shifts.single()
            assertEquals("Instacart", night.gigAccountsOn.first { it.id == insta.id }.label)
            assertEquals("Instacart", night.gigCents.keys.single().label)
            assertEquals("Instacart", night.pendingEarnings?.keys?.single()?.label)
            assertEquals("Instacart", state.blocks.single().platform.label)
            assertEquals("Instacart", state.settings.autoTransfers.single().from.label)
            assertEquals("Instacart", state.settings.customAccounts.first { it.id == insta.id }.label)
            assertEquals("Instacart", state.balances.keys.first { it.id == insta.id }.label)
            assertEquals("Instacart", state.pending.keys.first { it.id == insta.id }.label)
        }
        assertFreshNames(repo.state.value)
        assertFreshNames(reload())
    }

    @Test
    fun `removing an account that holds money moves it in one step and undo puts both back`() {
        val repo = freshRepository()
        repo.setBalances(mapOf(Account.BANK to 10_000L))
        assertTrue(repo.addAccount("Savings", AccountKind.BANK))
        val savings = repo.state.value.settings.customAccounts.single()
        repo.setBalance(savings, 2_500L)

        assertFalse(repo.removeAccount(savings))
        assertTrue(savings in repo.state.value.settings.customAccounts)

        assertTrue(repo.removeAccount(savings, Account.BANK))
        val state = repo.state.value
        assertEquals(0L, state.balance(savings))
        assertEquals(12_500L, state.balance(Account.BANK))
        assertTrue(savings in state.settings.retiredAccounts)
        assertFalse(savings in state.settings.customAccounts)

        val label = "Removed Savings · \$25.00 → Bank"
        assertEquals(label, repo.moneyUndoLabel())
        val row = state.activity.first()
        assertEquals(label, row.description)
        assertEquals(-2_500L, row.changes[savings])
        assertEquals(2_500L, row.changes[Account.BANK])

        assertEquals(label, repo.undoMoneyMove(label))
        val undone = repo.state.value
        assertEquals(2_500L, undone.balance(savings))
        assertEquals(10_000L, undone.balance(Account.BANK))
        assertTrue(savings in undone.settings.customAccounts)
        assertEquals(10_000L, reload().balance(Account.BANK))
    }

    @Test
    fun `an added gig app opens backup balance and blocks but still cannot be removed while it owes`() {
        val repo = freshRepository()
        assertTrue(repo.addAccount("Instacart", AccountKind.GIG))
        val insta = repo.state.value.settings.customAccounts.single()
        assertTrue(repo.addAccount("Savings", AccountKind.BANK))
        val savings = repo.state.value.settings.customAccounts.first { it.id != insta.id }

        // Backup balance: common limits only.
        repo.setBackupBalanceLimit(insta, 5_000L)
        assertEquals(5_000L, repo.state.value.backupBalanceLimit(insta))
        repo.setBackupBalanceLimit(insta, 3_000L)
        assertEquals(5_000L, repo.state.value.backupBalanceLimit(insta))
        assertTrue(repo.recordBackupAdvance(insta, savings, 2_500L))
        assertEquals(2_500L, repo.state.value.backupBalanceOwed(insta))
        assertEquals(2_500L, reload().backupBalanceOwed(insta))
        assertEquals(5_000L, reload().backupBalanceLimit(insta))
        assertTrue(
            repo.state.value.accountRemovalBlocker(insta, ignoreBalance = true)?.contains("backup funds") == true,
        )
        assertFalse(repo.removeAccount(insta, savings))

        // Blocks work on an added gig app, not on DoorDash (which has no blocks).
        repo.logBlock(GigBlock("b1", "2026-12-20", insta, payoutCents = 5_000L, estimatedMinutes = 60))
        assertEquals(1, repo.state.value.blocks.size)
        assertEquals(1, reload().blocks.size)
        repo.logBlock(GigBlock("b2", "2026-12-21", Account.DOORDASH, payoutCents = 5_000L, estimatedMinutes = 60))
        assertEquals(1, repo.state.value.blocks.size)

        // Once repaid and empty, the app can be removed.
        assertTrue(repo.recordBackupRepayment(insta, savings, 2_500L))
        assertEquals(0L, repo.state.value.backupBalanceOwed(insta))
        assertNull(repo.state.value.accountRemovalBlocker(insta))
        assertTrue(repo.removeAccount(insta))
        assertTrue(insta in repo.state.value.settings.retiredAccounts)
    }

    @Test
    fun `auto-transfer moves a share of one landed payout and undo reverts payout and move`() {
        val repo = freshRepository()
        weekly(repo)
        assertTrue(repo.addAccount("Bills", AccountKind.BANK))
        val bills = repo.state.value.settings.customAccounts.single()

        assertFalse(repo.setAutoTransfer(Account.UBER, Account.UBER, 25))
        assertFalse(repo.setAutoTransfer(Account.UBER, bills, 0))
        assertFalse(repo.setAutoTransfer(Account.BANK, bills, 25))
        assertFalse(repo.setAutoTransfer(Account.UBER, Account("CUSTOM_99", "Ghost", AccountKind.BANK), 25))
        assertTrue(repo.setAutoTransfer(Account.UBER, bills, 25))
        assertEquals(25, repo.state.value.settings.autoTransfers.single().percent)

        val encoded = BudgetStore.encode(repo.state.value)
        val decoded = BudgetStore.decodeBackup(encoded)
        assertEquals(Account.UBER, decoded.settings.autoTransfers.single().from)
        assertEquals(bills.id, decoded.settings.autoTransfers.single().to.id)
        assertEquals("Bills", decoded.settings.autoTransfers.single().to.label)
        assertEquals(25, decoded.settings.autoTransfers.single().percent)
        val ruleJson = encoded.getJSONObject("settings").getJSONArray("autoTransfers").getJSONObject(0)
        ruleJson.put("percent", 150)
        assertTrue(BudgetStore.decodeBackup(encoded).settings.autoTransfers.isEmpty())
        ruleJson.put("percent", 25).put("to", "CUSTOM_99")
        assertTrue(BudgetStore.decodeBackup(encoded).settings.autoTransfers.isEmpty())

        repo.quickLog(Account.UBER, 10_000L)
        repo.markPayoutLanded(Account.UBER, 10_000L)
        val landed = repo.state.value
        assertEquals(7_500L, landed.balance(Account.UBER))
        assertEquals(2_500L, landed.balance(bills))
        assertEquals(0L, landed.pendingBalance(Account.UBER))

        val label = "Uber payout landed · 25% → Bills"
        assertEquals(label, repo.moneyUndoLabel())
        assertEquals(label, landed.activity.first().description)
        assertEquals(-2_500L, landed.activity.first().changes[Account.UBER])
        assertEquals(2_500L, landed.activity.first().changes[bills])

        assertEquals(label, repo.undoMoneyMove(label))
        val undone = repo.state.value
        assertEquals(10_000L, undone.balance(Account.UBER))
        assertEquals(0L, undone.balance(bills))
        assertEquals(10_000L, undone.pendingBalance(Account.UBER))
        assertEquals(10_000L, reload().balance(Account.UBER))
    }

    @Test
    fun `auto-transfer works across all landed payouts, partial payouts and clamps to the balance`() {
        val repo = freshRepository()
        weekly(repo)
        assertTrue(repo.addAccount("Bills", AccountKind.BANK))
        val bills = repo.state.value.settings.customAccounts.single()
        assertTrue(repo.setAutoTransfer(Account.UBER, bills, 25))
        repo.quickLog(Account.UBER, 10_000L)
        repo.quickLog(Account.LYFT, 4_000L)

        repo.markPayoutLanded()
        val all = repo.state.value
        assertEquals(7_500L, all.balance(Account.UBER))
        assertEquals(4_000L, all.balance(Account.LYFT))
        assertEquals(2_500L, all.balance(bills))
        assertEquals(0L, all.pendingBalance(Account.UBER))
        assertEquals(0L, all.pendingBalance(Account.LYFT))
        assertEquals("Payout landed · 25% → Bills", repo.moneyUndoLabel())

        // Partial payout: half of what actually landed moves.
        val partial = freshRepository()
        weekly(partial)
        assertTrue(partial.addAccount("Bills", AccountKind.BANK))
        val bills2 = partial.state.value.settings.customAccounts.single()
        assertTrue(partial.setAutoTransfer(Account.UBER, bills2, 50))
        partial.quickLog(Account.UBER, 10_000L)
        partial.markPayoutLanded(Account.UBER, 4_000L)
        assertEquals(8_000L, partial.state.value.balance(Account.UBER))
        assertEquals(2_000L, partial.state.value.balance(bills2))
        assertEquals(6_000L, partial.state.value.pendingBalance(Account.UBER))

        // The share never takes the app balance below zero.
        partial.setBalance(Account.UBER, 1_000L)
        partial.markPayoutLanded(Account.UBER, 6_000L)
        assertEquals(0L, partial.state.value.balance(Account.UBER))
        assertEquals(3_000L, partial.state.value.balance(bills2))
        assertEquals(0L, partial.state.value.pendingBalance(Account.UBER))
    }

    @Test
    fun `turning off or removing a linked account clears the auto-transfer rule`() {
        val repo = freshRepository()
        weekly(repo)
        assertTrue(repo.addAccount("Bills", AccountKind.BANK))
        val bills = repo.state.value.settings.customAccounts.single()
        assertTrue(repo.addAccount("Insta", AccountKind.GIG))
        val insta = repo.state.value.settings.customAccounts.first { it.id != bills.id }

        assertTrue(repo.setAutoTransfer(insta, bills, 20))
        assertTrue(repo.setAutoTransfer(insta, bills, 20).not())
        assertTrue(repo.setAutoTransfer(null, null, 0))
        assertTrue(repo.state.value.settings.autoTransfers.isEmpty())

        assertTrue(repo.setAutoTransfer(insta, bills, 20))
        assertTrue(repo.removeAccount(bills))
        assertTrue(repo.state.value.settings.autoTransfers.isEmpty())

        assertTrue(repo.setAutoTransfer(insta, Account.CASH, 20))
        assertTrue(repo.removeAccount(insta))
        assertTrue(repo.state.value.settings.autoTransfers.isEmpty())
    }

    @Test
    fun `plaid matching offers one clear added account and ignores active links`() {
        val chase = Account("CUSTOM_1", "Chase Checking", AccountKind.BANK, false, "Chase", "1234")
        val savings = Account("CUSTOM_2", "Savings", AccountKind.CASH)
        val accounts = listOf(Account.BANK, chase, savings)
        val snapshot = PlaidBankAccountSnapshot(
            "acc1", "Checking", "00001234", "depository", "checking", 1_000L, 1_000L, "USD", null,
        )

        assertEquals(chase, suggestedPlaidTarget(snapshot, "Chase", accounts))
        val byName = PlaidBankAccountSnapshot(
            "acc2", "Savings", null, "depository", "savings", 1_000L, 1_000L, "USD", null,
        )
        assertEquals(savings, suggestedPlaidTarget(byName, "Bank", accounts))
        assertNull(suggestedPlaidTarget(snapshot, "Other Bank", accounts))

        // Linked to an active account: leave it alone. Linked to a removed one: offer the match.
        assertNull(suggestedPlaidTarget(snapshot.copy(assignedBudgetAccount = savings), "Chase", accounts))
        val stale = snapshot.copy(assignedBudgetAccount = Account("CUSTOM_9", "Gone", AccountKind.BANK))
        assertEquals(chase, suggestedPlaidTarget(stale, "Chase", accounts))

        // Credit cards are not money accounts.
        val card = snapshot.copy(type = "credit", subtype = "credit card")
        assertNull(suggestedPlaidTarget(card, "Chase", accounts))
    }

    @Test
    fun `plaid suggested account names avoid clashes with the last digits or a number`() {
        assertEquals("Chase Checking", suggestedAccountLabel("Chase", "Checking", "1234", emptyList()))
        assertEquals("Chase Checking", suggestedAccountLabel("Chase", "Chase Checking", "1234", emptyList()))
        assertEquals(
            "Chase Checking ••1234",
            suggestedAccountLabel("Chase", "Checking", "1234", listOf("Chase Checking")),
        )
        assertEquals(
            "Chase Checking 2",
            suggestedAccountLabel("Chase", "Checking", null, listOf("Chase Checking")),
        )
        assertEquals(
            "Chase Checking ••1234",
            suggestedAccountLabel("Chase", "Checking", "1234", listOf("chase checking")),
        )
    }

    @Test
    fun `recent use puts the added gig app first for the live card and quick pad`() {
        val repo = freshRepository()
        assertTrue(repo.addAccount("Instacart", AccountKind.GIG))
        val insta = repo.state.value.settings.customAccounts.single()
        assertEquals(listOf(Account.UBER, Account.LYFT), repo.state.value.platformsByRecentUse().take(2))

        repo.quickLog(Account.UBER, 2_000L)
        repo.quickLog(insta, 3_000L)
        val ordered = repo.state.value.platformsByRecentUse()
        assertEquals(insta, ordered.first())
        assertEquals(Account.UBER, ordered[1])
        assertEquals("Instacart", reload().platformsByRecentUse().first().label)
    }

    @Test
    fun `gig suggestions skip names already used`() {
        assertEquals(listOf("Instacart", "Shipt", "Grubhub", "Uber Eats"), gigSuggestions(listOf("Bank", "Uber")))
        assertEquals(listOf("Shipt", "Grubhub"), gigSuggestions(listOf("Bank", "instacart", "UBER EATS")))
    }

    @Test
    fun `settings search finds auto-transfer and rename under gigs and keeps plaid in security`() {
        assertEquals("gigs", SettingsSearch.find("auto-transfer").first().sectionKey)
        assertEquals("Auto-transfer payouts", SettingsSearch.find("bills account").first().title)
        assertEquals("Add or remove accounts", SettingsSearch.find("rename").first().title)
        assertEquals("Add or remove accounts", SettingsSearch.find("move balance").first().title)
        assertEquals("security", SettingsSearch.find("plaid").first().sectionKey)
        assertNotNull(SettingsSearch.find("payouts").firstOrNull())
        assertFalse(SettingsSearch.find("auto-transfer").any { it.sectionKey == "security" })
    }
}
