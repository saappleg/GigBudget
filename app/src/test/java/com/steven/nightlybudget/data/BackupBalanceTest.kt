package com.steven.nightlybudget.data

import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AccountKind
import com.steven.nightlybudget.domain.BackupBalancePrograms
import com.steven.nightlybudget.domain.PayoutCheck
import com.steven.nightlybudget.domain.PayoutTiming
import com.steven.nightlybudget.domain.SetAside
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupBalanceTest {

    private fun repository(): BudgetRepository {
        val context = RuntimeEnvironment.getApplication()
        File(context.filesDir, "nightly_budget.json").delete()
        return BudgetRepository(context)
    }

    @Test
    fun `advance is spendable in its account but not counted as earnings or unassigned money`() {
        val repo = repository()
        repo.setBalances(mapOf(Account.UBER to 2_000L))
        repo.setBackupBalanceLimit(Account.UBER, 10_000L)
        val beforeUnassigned = repo.state.value.unassigned()

        assertTrue(repo.recordBackupAdvance(Account.UBER, Account.UBER, 5_000L))

        val after = repo.state.value
        assertEquals(7_000L, after.balance(Account.UBER))
        assertEquals(5_000L, after.backupBalanceOwed(Account.UBER))
        assertEquals(5_000L, after.backupBalanceAvailable(Account.UBER))
        assertEquals(beforeUnassigned, after.unassigned())
        assertEquals("Uber backup advance · \$50.00", after.activity.first().description)
    }

    @Test
    fun `repayment reduces account money and debt by the same amount`() {
        val repo = repository()
        repo.setBackupBalanceLimit(Account.LYFT, 10_000L)
        assertTrue(repo.recordBackupAdvance(Account.LYFT, Account.BANK, 5_000L))
        val beforeUnassigned = repo.state.value.unassigned()

        assertTrue(repo.recordBackupRepayment(Account.LYFT, Account.BANK, 2_000L))

        val after = repo.state.value
        assertEquals(3_000L, after.balance(Account.BANK))
        assertEquals(3_000L, after.backupBalanceOwed(Account.LYFT))
        assertEquals(7_000L, after.backupBalanceAvailable(Account.LYFT))
        assertEquals(beforeUnassigned, after.unassigned())
        assertEquals("Lyft backup repayment · \$20.00", after.activity.first().description)
    }

    @Test
    fun `repayment already reflected in Money reduces debt only and is saved with undo`() {
        val repo = repository()
        repo.setBackupBalanceLimit(Account.UBER, 5_000L)
        assertTrue(repo.recordBackupAdvance(Account.UBER, Account.BANK, 5_000L))
        repo.setBalance(Account.BANK, 3_000L)

        assertTrue(repo.recordBackupRepayment(Account.UBER, null, 2_000L))

        val after = repo.state.value
        assertEquals(3_000L, after.balance(Account.BANK))
        assertEquals(3_000L, after.backupBalanceOwed(Account.UBER))
        assertTrue(after.activity.first().recordWithoutBalanceChanges)
        assertEquals("Uber backup repayment", repo.moneyUndoLabel())

        val restored = BudgetStore.decode(BudgetStore.encode(after))
        assertEquals(3_000L, restored.backupBalanceOwed(Account.UBER))
        assertEquals(5_000L, restored.settings.backupBalanceLimits[Account.UBER])
        assertTrue(restored.activity.first().recordWithoutBalanceChanges)

        assertEquals("Uber backup repayment", repo.undoMoneyMove())
        assertEquals(5_000L, repo.state.value.backupBalanceOwed(Account.UBER))
        assertEquals(3_000L, repo.state.value.balance(Account.BANK))
    }

    @Test
    fun `advance already synced into Money records debt once and leaves cash alone`() {
        val repo = repository()
        repo.setBalances(mapOf(Account.BANK to 15_000L))
        repo.setBackupBalanceLimit(Account.UBER, 10_000L)
        val before = repo.state.value

        assertTrue(repo.recordBackupAdvance(Account.UBER, null, 5_000L))

        val after = repo.state.value
        assertEquals(15_000L, after.balance(Account.BANK))
        assertEquals(5_000L, after.backupBalanceOwed(Account.UBER))
        assertEquals(10_000L, SetAside.backing(after))
        assertEquals(before.shifts, after.shifts)
        assertEquals(before.settings.lastBalancesEditedMillis, after.settings.lastBalancesEditedMillis)
        assertEquals("Uber backup advance · \$50.00", after.activity.first().description)
        assertTrue(after.activity.first().recordWithoutBalanceChanges)
        val restored = BudgetStore.decode(BudgetStore.encode(after))
        assertEquals(15_000L, restored.balance(Account.BANK))
        assertEquals(5_000L, restored.backupBalanceOwed(Account.UBER))
        assertTrue(restored.activity.first().recordWithoutBalanceChanges)

        assertFalse(repo.recordBackupAdvance(Account.UBER, null, 5_001L))
        assertEquals("Uber backup advance", repo.undoMoneyMove())
        assertEquals(0L, repo.state.value.backupBalanceOwed(Account.UBER))
        assertEquals(15_000L, repo.state.value.balance(Account.BANK))
        assertEquals(before.activity, repo.state.value.activity)
    }

    @Test
    fun `advance and repayment reject amounts outside the recorded limit and debt`() {
        val repo = repository()
        repo.setBackupBalanceLimit(Account.UBER, 5_000L)

        assertFalse(repo.recordBackupAdvance(Account.UBER, Account.UBER, 5_001L))
        assertTrue(repo.recordBackupAdvance(Account.UBER, Account.UBER, 5_000L))
        assertFalse(repo.recordBackupRepayment(Account.UBER, Account.UBER, 5_001L))
        assertTrue(repo.recordBackupRepayment(Account.UBER, Account.UBER, 5_000L))
        assertEquals(0L, repo.state.value.backupBalanceOwed(Account.UBER))
        assertEquals("Uber backup repayment", repo.moneyUndoLabel())
    }

    @Test
    fun `platform limits match the supported programs`() {
        assertTrue(BackupBalancePrograms.validLimit(Account.UBER, 5_000L))
        assertFalse(BackupBalancePrograms.validLimit(Account.UBER, 12_500L))
        assertTrue(BackupBalancePrograms.validLimit(Account.LYFT, 12_500L))
        assertFalse(BackupBalancePrograms.validLimit(Account.LYFT, 20_001L))
        assertFalse(BackupBalancePrograms.validLimit(Account.DOORDASH, 5_000L))
    }

    @Test
    fun `repayment withheld from a payout clears pending and reconciles payout history`() {
        val repo = repository()
        repo.setPayoutTiming(Account.UBER, PayoutTiming.WEEKLY)
        repo.setBackupBalanceLimit(Account.UBER, 5_000L)
        assertTrue(repo.recordBackupAdvance(Account.UBER, Account.BANK, 5_000L))
        repo.quickLog(Account.UBER, 20_000L)
        assertEquals(20_000L, repo.state.value.pendingBalance(Account.UBER))
        assertEquals(20_000L, repo.state.value.balance(Account.UBER))
        assertEquals(0L, repo.state.value.unassigned())

        assertTrue(repo.recordBackupRepaymentFromPayout(Account.UBER, 5_000L))

        val after = repo.state.value
        assertEquals(0L, after.backupBalanceOwed(Account.UBER))
        assertEquals(15_000L, after.pendingBalance(Account.UBER))
        assertEquals(15_000L, after.balance(Account.UBER))
        assertEquals(5_000L, after.balance(Account.BANK))
        assertEquals(5_000L, after.unassigned())
        assertEquals("Uber backup repayment · \$50.00", after.activity.first().description)
        assertEquals(mapOf(Account.UBER to -5_000L), after.activity.first().changes)
        assertEquals("Uber backup repayment", repo.moneyUndoLabel())
        val saved = after.backupRepayments.single()
        assertEquals(Account.UBER, saved.platform)
        assertEquals(5_000L, saved.cents)

        val restored = BudgetStore.decode(BudgetStore.encode(after))
        assertEquals(Account.UBER, restored.backupRepayments.single().platform)
        assertEquals(5_000L, restored.backupRepayments.single().cents)
        assertEquals(15_000L, restored.pendingBalance(Account.UBER))
        assertEquals(0L, restored.backupBalanceOwed(Account.UBER))

        // The payout arrives at the reduced amount; Payout history counts the withheld part.
        repo.markPayoutLanded(Account.UBER, 15_000L)
        val landed = repo.state.value
        assertEquals(0L, landed.pendingBalance(Account.UBER))
        val reading = PayoutCheck.read(landed, LocalDate.now())
        val row = reading.rows.first { it.platform == Account.UBER }
        assertEquals(20_000L, row.earnedCents)
        assertEquals(15_000L, row.paidCents)
        assertEquals(5_000L, row.withheldCents)
        assertEquals(0L, row.varianceCents)
        assertTrue(row.settled)
        assertFalse(reading.hasMismatch)
    }

    @Test
    fun `withheld repayment checks the debt and pending payout and is undone whole`() {
        val repo = repository()
        repo.setPayoutTiming(Account.UBER, PayoutTiming.WEEKLY)
        repo.setBackupBalanceLimit(Account.UBER, 10_000L)
        assertTrue(repo.recordBackupAdvance(Account.UBER, Account.UBER, 10_000L))
        repo.quickLog(Account.UBER, 4_000L)

        assertFalse(repo.recordBackupRepaymentFromPayout(Account.DOORDASH, 1_000L))
        assertFalse(repo.recordBackupRepaymentFromPayout(Account.UBER, 0L))
        assertFalse(repo.recordBackupRepaymentFromPayout(Account.UBER, 4_001L))
        assertTrue(repo.recordBackupRepaymentFromPayout(Account.UBER, 2_500L))
        val after = repo.state.value
        assertEquals(7_500L, after.backupBalanceOwed(Account.UBER))
        assertEquals(1_500L, after.pendingBalance(Account.UBER))
        assertEquals(11_500L, after.balance(Account.UBER))

        assertEquals("Uber backup repayment", repo.undoMoneyMove())
        val undone = repo.state.value
        assertEquals(10_000L, undone.backupBalanceOwed(Account.UBER))
        assertEquals(4_000L, undone.pendingBalance(Account.UBER))
        assertEquals(14_000L, undone.balance(Account.UBER))
        assertTrue(undone.backupRepayments.isEmpty())

        // With no pending payout waiting, nothing can be withheld from it.
        repo.markPayoutLanded(Account.UBER, 4_000L)
        assertFalse(repo.recordBackupRepaymentFromPayout(Account.UBER, 1_000L))
        assertEquals(10_000L, repo.state.value.backupBalanceOwed(Account.UBER))
        assertTrue(repo.state.value.backupRepayments.isEmpty())
    }

    @Test
    fun `withheld repayment does not take the platform balance below zero`() {
        val repo = repository()
        repo.setPayoutTiming(Account.UBER, PayoutTiming.WEEKLY)
        repo.setBackupBalanceLimit(Account.UBER, 5_000L)
        assertTrue(repo.recordBackupAdvance(Account.UBER, Account.BANK, 5_000L))
        repo.quickLog(Account.UBER, 10_000L)
        repo.reconcile(mapOf(Account.UBER to 0L, Account.BANK to 5_000L))

        assertTrue(repo.recordBackupRepaymentFromPayout(Account.UBER, 5_000L))

        val after = repo.state.value
        assertEquals(0L, after.balance(Account.UBER))
        assertEquals(0L, after.backupBalanceOwed(Account.UBER))
        assertEquals(5_000L, after.pendingBalance(Account.UBER))
        assertTrue(after.activity.first().recordWithoutBalanceChanges)
        val restored = BudgetStore.decode(BudgetStore.encode(after))
        assertEquals(5_000L, restored.pendingBalance(Account.UBER))
        assertEquals(5_000L, restored.backupRepayments.single().cents)
    }

    @Test
    fun `renaming an added gig app carries its withheld repayments`() {
        val repo = repository()
        assertTrue(repo.addAccount("Instacart", AccountKind.GIG))
        val insta = repo.state.value.settings.customAccounts.single()
        repo.setPayoutTiming(insta, PayoutTiming.WEEKLY)
        repo.setBackupBalanceLimit(insta, 2_500L)
        assertTrue(repo.recordBackupAdvance(insta, Account.BANK, 2_500L))
        repo.quickLog(insta, 5_000L)
        assertTrue(repo.recordBackupRepaymentFromPayout(insta, 2_500L))
        assertEquals(2_500L, repo.state.value.pendingBalance(insta))

        assertTrue(repo.renameAccount(insta, "Cart"))

        val stored = BudgetStore.decode(BudgetStore.encode(repo.state.value))
        assertEquals("Cart", stored.backupRepayments.single().platform.label)
        assertEquals(insta.id, stored.backupRepayments.single().platform.id)
    }
}
