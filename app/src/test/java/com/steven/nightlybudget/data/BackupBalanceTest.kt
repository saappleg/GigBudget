package com.steven.nightlybudget.data

import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.BackupBalancePrograms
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
}
