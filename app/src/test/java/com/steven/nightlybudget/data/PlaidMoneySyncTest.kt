package com.steven.nightlybudget.data

import com.steven.nightlybudget.domain.Account
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaidMoneySyncTest {
    private fun item(id: String, available: Long?, batch: Long, target: Account? = Account.BANK) =
        PlaidLinkedItemSnapshot(
            id, id, listOf(
                PlaidBankAccountSnapshot(id, id, null, "depository", null, available, available, "USD", target),
            ), batch,
        )

    @Test
    fun `a failed institution does not mix stale cash into a fresh balance`() {
        val items = listOf(item("New", 12_000L, 200L), item("Old", 8_000L, 100L))
        assertNull(PlaidBalanceState(items = items, moneySyncBatchAtMillis = 200L).moneySyncPreview())
    }

    @Test
    fun `complete refresh sums assigned accounts and ignores stale Plaid-only cash`() {
        val items = listOf(item("A", 12_000L, 200L), item("B", 8_000L, 200L), item("C", 50_000L, 100L, null))
        val state = PlaidBalanceState(items = items, moneySyncBatchAtMillis = 200L)
        assertEquals(mapOf(Account.BANK to 20_000L), state.moneySyncPreview())
        assertNull(state.copy(isLoading = true).moneySyncPreview())
        assertNull(state.copy(moneySyncBatchAtMillis = null).moneySyncPreview())
    }

    @Test
    fun `missing amounts and overflowing totals cannot replace Money`() {
        assertNull(PlaidBalanceState(
            items = listOf(item("Missing", null, 200L)), moneySyncBatchAtMillis = 200L,
        ).moneySyncPreview())
        assertNull(PlaidBalanceState(
            items = listOf(item("A", Long.MAX_VALUE, 200L), item("B", 1L, 200L)),
            moneySyncBatchAtMillis = 200L,
        ).moneySyncPreview())
    }
}
