package com.steven.nightlybudget.data

import com.steven.nightlybudget.domain.Account
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotEquals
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
    @Test
    fun `review shows before and after for changed mapped accounts only`() {
        val state = PlaidBalanceState(
            items = listOf(
                item("bank", 12_000L, 200L),
                item("uber", 4_000L, 200L, Account.UBER),
                item("private", 80_000L, 100L, null),
            ),
            moneySyncBatchAtMillis = 200L,
        )
        val money = mapOf(Account.BANK to 15_000L, Account.UBER to 4_000L)
        val review = state.moneySyncReview { money.getValue(it) }
        assertEquals(PlaidMoneySyncReview(
            200L, listOf(PlaidMoneySyncChange(Account.BANK, 15_000L, 12_000L)),
        ), review)
        assertEquals(mapOf(Account.BANK to 12_000L), review?.replacements)
        assertNull(state.moneySyncReview { state.moneySyncPreview()!!.getValue(it) })
    }

    @Test
    fun `review becomes invalid when Money changes or Plaid refreshes even to the same totals`() {
        val state = PlaidBalanceState(
            items = listOf(item("bank", 12_000L, 200L)), moneySyncBatchAtMillis = 200L,
        )
        val review = state.moneySyncReview { 15_000L }
        assertNotEquals(review, state.moneySyncReview { 14_000L })
        assertNotEquals(review, state.copy(
            items = listOf(item("bank", 12_000L, 300L)), moneySyncBatchAtMillis = 300L,
        ).moneySyncReview { 15_000L })
        assertNull(state.copy(isLoading = true).moneySyncReview { 15_000L })
    }

    @Test
    fun `missing or reclassified assigned accounts block refresh while Plaid-only accounts may disappear`() {
        val assignment = mapOf("mapped" to Account.BANK)
        val reclassified = PlaidBankAccountSnapshot(
            "mapped", "Card", null, "credit", "credit card", 8_000L, 8_000L, "USD", Account.BANK,
        )
        assertTrue(hasMissingAssignedAccount(assignment, emptyList()))
        assertTrue(hasMissingAssignedAccount(assignment, listOf(reclassified)))
        assertFalse(hasMissingAssignedAccount(mapOf("private" to null), emptyList()))
    }

}
