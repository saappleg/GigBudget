package com.steven.nightlybudget.data

import com.steven.nightlybudget.domain.Account

internal fun PlaidBankAccountSnapshot.isMoneyEligible(): Boolean =
    type.equals("depository", ignoreCase = true) && currencyCode.equals("USD", ignoreCase = true)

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
