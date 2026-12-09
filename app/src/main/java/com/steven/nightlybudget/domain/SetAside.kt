package com.steven.nightlybudget.domain

import java.time.LocalDate

/**
 * Envelopes are a claim on money that is really in the accounts.
 *
 * Nothing used to make that claim shrink when the money left. Reserve $100 for rent, then take $30
 * out of Uber for something the app never saw — or type the balance down to what the bank really
 * holds — and the rent still read as funded. The nightly number then asked for $30 less than the
 * week needed, and the shortfall only appeared at the end of the week, as a bill that had been
 * promised money that was gone.
 *
 * This trims the claim back to the money behind it. It runs on every write, so a withdrawal, a
 * spend the app did not record and a hand-corrected balance all come out of the envelopes in the
 * same place, and the amount that still has to be earned goes back up by exactly what left.
 */
object SetAside {

    /**
     * Money that can back an envelope: every account, less platform earnings not yet landed and
     * backup advances still owed. Pending money remains inside its balance, and borrowed money is
     * spendable but cannot be promised to a bill twice.
     */
    fun backing(state: AppState): Long =
        (state.totalBalance() - state.pendingTotal() - state.totalBackupBalanceOwed()).coerceAtLeast(0L)

    /** How much of the envelopes has no money behind it at a given set of account totals. */
    fun overhangAt(state: AppState, totalCents: Long): Long =
        (state.reservedForItems() - (
            totalCents - state.pendingTotal() - state.totalBackupBalanceOwed()
        ).coerceAtLeast(0L))
            .coerceAtLeast(0L)

    /** How much of the envelopes has no money behind it right now. */
    fun overhang(state: AppState): Long = overhangAt(state, state.totalBalance())

    /**
     * Trims the envelopes until they claim no more than the accounts hold. The bill due furthest out
     * gives way first, so the payment that is about to leave keeps its money for as long as possible;
     * a bill with no date gives way before one with a date, since nothing is waiting on it.
     *
     * Returns the same document when there is nothing to trim, so a write that does not move a
     * balance is not a write. Envelopes are only trimmed while set-aside is switched on: with it off
     * they are inert bookkeeping, and turning it back on brings them back.
     */
    fun fit(state: AppState): AppState {
        // A paused or settled bill is out of the picture, so it must not sit on an envelope either.
        // Either hold is excluded from the reserved total and from the trim below, which made the
        // money invisible: it read as unassigned and could be held for a second bill, and resuming
        // the paused one then took it back from that bill without a word. Releasing it here also
        // repairs a document written before this rule existed — including one whose bill was skipped
        // into the settled list while still holding money, which no other path would ever release.
        val live = if (state.items.any { (it.paused || it.closed) && it.setAsideCents > 0L }) {
            state.copy(
                items = state.items.map {
                    if (it.paused || it.closed) it.copy(setAsideCents = 0L) else it
                },
            )
        } else {
            state
        }
        if (!live.settings.setAsideEnabled) return live
        var over = overhang(live)
        if (over <= 0L) return live
        val order = live.items
            .filter { !it.closed && !it.paused && it.setAsideCents > 0L }
            .sortedWith(
                compareByDescending<BudgetItem> { it.due ?: LocalDate.MAX }
                    .thenByDescending { it.setAsideCents },
            )
        val trimmed = LinkedHashMap<String, Long>()
        order.forEach { item ->
            if (over > 0L) {
                val cut = minOf(over, item.setAsideCents)
                over -= cut
                trimmed[item.id] = item.setAsideCents - cut
            }
        }
        if (trimmed.isEmpty()) return live
        return live.copy(
            items = live.items.map { item ->
                trimmed[item.id]?.let { cents -> item.copy(setAsideCents = cents) } ?: item
            },
        )
    }
}
