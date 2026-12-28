package com.steven.nightlybudget.domain

/** One account's stored balance against the balance the driver actually sees. */
data class BalanceDrift(
    val account: Account,
    val storedCents: Long,
    val actualCents: Long,
) {
    val deltaCents: Long get() = actualCents - storedCents
    val moved: Boolean get() = deltaCents != 0L
}

/**
 * The app's numbers are only as good as the balances it starts from. This compares what it believes
 * with what the driver reads off each account, so missed cash, forgotten gas or a mistyped payout
 * shows up as a number instead of silently skewing every target downstream.
 */
object Reconcile {
    fun drift(state: AppState, actual: Map<Account, Long>): List<BalanceDrift> =
        state.allAccounts().map { account ->
            BalanceDrift(
                account = account,
                storedCents = state.balance(account),
                actualCents = (actual[account] ?: state.balance(account)).coerceAtLeast(0L),
            )
        }

    fun totalDelta(state: AppState, actual: Map<Account, Long>): Long =
        drift(state, actual).sumOf { it.deltaCents }

    /** True when any account differs enough to be worth logging a reconciliation. */
    fun needsAttention(state: AppState, actual: Map<Account, Long>): Boolean =
        drift(state, actual).any { it.moved }
}
