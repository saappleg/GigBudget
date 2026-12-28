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

private fun normalizedName(value: String): String = value.lowercase().filter { it.isLetterOrDigit() }

/**
 * An added bank or cash account that looks like [account] before the driver has linked it: same
 * bank and last digits recorded earlier, or the same name. Only one clear match is offered, and
 * the driver still taps to link it. A target that is still an active account is left alone; a
 * stale target that was removed can be replaced by a match.
 */
internal fun suggestedPlaidTarget(
    account: PlaidBankAccountSnapshot,
    institutionName: String,
    accounts: List<Account>,
): Account? {
    if (!account.isMoneyEligible()) return null
    val assignedId = account.assignedBudgetAccount?.id
    if (assignedId != null && accounts.any { it.id == assignedId }) return null
    val choices = accounts.filter { !it.builtIn && !it.gig }.distinctBy { it.id }
    if (choices.isEmpty()) return null
    val mask = account.mask?.filter { it.isDigit() }?.take(4)?.takeIf { it.isNotEmpty() }
    if (mask != null) {
        val bank = institutionName.trim()
        val byHint = choices.filter { candidate ->
            val savedBank = candidate.institution ?: return@filter false
            candidate.mask == mask && (
                savedBank.equals(bank, ignoreCase = true) ||
                    savedBank.contains(bank, ignoreCase = true) ||
                    bank.contains(savedBank, ignoreCase = true)
                )
        }
        if (byHint.size == 1) return byHint.single()
    }
    val names = listOf(
        normalizedName(account.name),
        normalizedName("$institutionName ${account.name}"),
    ).filter { it.isNotEmpty() }.toSet()
    return choices.filter { normalizedName(it.label) in names }.singleOrNull()
}

/**
 * The name an account added from a Plaid row starts with: the bank and the account name, with the
 * last digits or a number added when that name is already used. The driver can edit it before
 * saving.
 */
internal fun suggestedAccountLabel(
    institutionName: String,
    plaidName: String,
    mask: String?,
    existingLabels: List<String>,
): String {
    fun tidy(value: String): String = value.trim().replace(Regex("\\s+"), " ")
    val institution = tidy(institutionName).ifBlank { "Bank" }
    val name = tidy(plaidName).ifBlank { "Account" }
    val primary = if (name.contains(institution, ignoreCase = true)) name else "$institution $name"
    fun taken(candidate: String): Boolean = existingLabels.any { it.equals(candidate, ignoreCase = true) }
    fun clean(value: String): String? = Account.cleanLabel(value)?.takeIf { it.isNotBlank() }
    val base = clean(primary) ?: "Bank account"
    if (!taken(base)) return base
    val last4 = mask?.filter { it.isDigit() }?.take(4)?.takeIf { it.isNotEmpty() }
    if (last4 != null) {
        clean("$base ••$last4")?.takeIf { !taken(it) }?.let { return it }
    }
    for (number in 2..30) {
        val numbered = clean("$base $number") ?: continue
        if (!taken(numbered)) return numbered
    }
    return clean("$base 31") ?: base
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
