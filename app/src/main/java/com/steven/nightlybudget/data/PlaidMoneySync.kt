package com.steven.nightlybudget.data

import com.steven.nightlybudget.domain.Account

internal fun PlaidBankAccountSnapshot.isMoneyEligible(): Boolean =
    type.equals("depository", ignoreCase = true) && currencyCode.equals("USD", ignoreCase = true)

internal fun hasMissingAssignedAccount(
    previousAssignments: Map<String, Account?>,
    refreshedAccounts: List<PlaidBankAccountSnapshot>,
): Boolean {
    val eligibleIds = refreshedAccounts.filter { it.isMoneyEligible() }.mapTo(mutableSetOf()) { it.accountId }
    return previousAssignments.any { (id, target) -> target != null && id !in eligibleIds }
}

/** Never mix cached balances with a fresh refresh when replacing Money balances. */
internal fun PlaidBalanceState.moneySyncPreview(): Map<Account, Long>? {
    if (isLoading || isLocked) return null
    val batch = moneySyncBatchAtMillis ?: return null
    val totals = mutableMapOf<Account, Long>()
    for (item in items) {
        for (account in item.accounts) {
            val target = account.assignedBudgetAccount ?: continue
            if (!account.isMoneyEligible() || item.refreshedAtMillis != batch) return null
            val available = account.availableCents ?: return null
            totals[target] = runCatching {
                Math.addExact(totals[target] ?: 0L, available)
            }.getOrNull() ?: return null
        }
    }
    return totals
}

internal data class PlaidMoneySyncChange(
    val account: Account,
    val previousCents: Long,
    val newCents: Long,
)

/** Freeze the exact fresh batch and every visible change the user is asked to approve. */
internal data class PlaidMoneySyncReview(
    val batch: Long,
    val changes: List<PlaidMoneySyncChange>,
) {
    val replacements: Map<Account, Long>
        get() = changes.associate { it.account to it.newCents }
}

internal fun PlaidBalanceState.moneySyncReview(
    /** The accounts Money shows now. A target that was removed since it was assigned is skipped. */
    accounts: List<Account> = Account.entries,
    currentBalance: (Account) -> Long,
): PlaidMoneySyncReview? {
    val batch = moneySyncBatchAtMillis ?: return null
    val proposed = moneySyncPreview() ?: return null
    val changes = accounts.mapNotNull { account ->
        val new = proposed[account] ?: return@mapNotNull null
        val previous = currentBalance(account)
        if (previous == new) null else PlaidMoneySyncChange(account, previous, new)
    }
    return if (changes.isEmpty()) null else PlaidMoneySyncReview(batch, changes)
}
