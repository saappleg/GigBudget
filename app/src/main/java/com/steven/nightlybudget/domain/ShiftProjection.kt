package com.steven.nightlybudget.domain

/** Pure close-out projection shared by the preview and the saved shift path. */
object ShiftProjection {
    fun log(state: AppState, shift: Shift): AppState {
        val costOnly = state.shifts.firstOrNull {
            it.date == shift.date && it.id != shift.id && it.costOnly
        }?.takeIf { shift.gasCents == 0L && shift.foodCents == 0L && shift.otherCents == 0L }
        val incoming = costOnly?.let { row ->
            shift.copy(
                gasCents = row.gasCents,
                gasAccount = row.gasAccount,
                foodCents = row.foodCents,
                foodAccount = row.foodAccount,
                foodItems = row.foodItems,
                otherCents = row.otherCents,
                otherAccount = row.otherAccount,
                otherItems = row.otherItems,
            )
        } ?: shift

        val timingPrevious = state.shifts.firstOrNull { it.id == incoming.id }
            ?: state.shifts.firstOrNull { it.date == incoming.date }
        val classified = classifyPending(state, timingPrevious, incoming)
        val merged = Shifts.upsert(state.shifts, classified)
        val previous = merged.replaced ?: timingPrevious
        val pendingNight = state.lastShiftStartedAtMillis.takeIf { it > 0L }?.let { started ->
            Dates.nightDateAt(state.settings, started)
        }
        val closesPending = state.pendingShiftCloseOut &&
            pendingNight?.let(Dates::key) == classified.date

        val pendingWithoutPrevious = if (previous == null) state.pending
            else applyPending(state, state.pending, previous, -1)
        val balancesWithoutPrevious = if (previous == null) state.balances
            else applyShift(state.balances, previous, -1)
        return state.copy(
            balances = applyShift(balancesWithoutPrevious, classified, 1),
            pending = applyPending(state, pendingWithoutPrevious, classified, 1),
            shifts = merged.shifts,
            lastShiftMinutes = if (state.pendingShiftCloseOut && !closesPending) state.lastShiftMinutes else 0,
            lastShiftStartedAtMillis = if (state.pendingShiftCloseOut && !closesPending) {
                state.lastShiftStartedAtMillis
            } else {
                0L
            },
            lastShiftEndedAtMillis = if (state.pendingShiftCloseOut && !closesPending) {
                state.lastShiftEndedAtMillis
            } else {
                0L
            },
            pendingShiftCloseOut = state.pendingShiftCloseOut && !closesPending,
        )
    }

    private fun classifyPending(state: AppState, previous: Shift?, incoming: Shift): Shift {
        if (previous == null && incoming.pendingEarnings != null) return incoming
        val pending = state.gigAccounts().mapNotNull { platform ->
            val currentTotal = (incoming.earningsFor(platform) + incoming.tipsFor(platform)).coerceAtLeast(0L)
            val previousTotal = previous?.let {
                (it.earningsFor(platform) + it.tipsFor(platform)).coerceAtLeast(0L)
            } ?: 0L
            val previousPending = when {
                previous == null -> 0L
                previous.pendingEarnings != null -> previous.pendingEarnings[platform] ?: 0L
                state.payoutTiming(platform) == PayoutTiming.WEEKLY -> previousTotal
                else -> 0L
            }.coerceIn(0L, previousTotal)
            val newPending = when {
                currentTotal < previousTotal ->
                    (previousPending - (previousTotal - currentTotal)).coerceAtLeast(0L)
                currentTotal > previousTotal && state.payoutTiming(platform) == PayoutTiming.WEEKLY ->
                    previousPending + (currentTotal - previousTotal)
                else -> previousPending
            }.coerceAtMost(currentTotal)
            if (newPending > 0L) platform to newPending else null
        }.toMap()
        return incoming.copy(pendingEarnings = pending)
    }

    private fun applyPending(
        state: AppState,
        pending: Map<Account, Long>,
        shift: Shift,
        sign: Int,
    ): Map<Account, Long> {
        val out = pending.toMutableMap()
        state.gigAccounts().forEach { platform ->
            val cents = if (shift.pendingEarnings != null) {
                shift.pendingEarnings[platform] ?: 0L
            } else if (state.payoutTiming(platform) == PayoutTiming.WEEKLY) {
                    shift.earningsFor(platform) + shift.tipsFor(platform)
                } else {
                    0L
                }
            if (cents > 0L) out[platform] = ((out[platform] ?: 0L) + sign * cents).coerceAtLeast(0L)
        }
        return out.filterValues { it > 0L }
    }

    private fun applyShift(balances: Map<Account, Long>, shift: Shift, sign: Int): Map<Account, Long> {
        val out = balances.toMutableMap()
        fun bump(account: Account, cents: Long) {
            out[account] = (out[account] ?: 0L) + sign * cents
        }
        shift.gigAccountsOn.forEach { platform ->
            bump(platform, shift.earningsFor(platform) + shift.tipsFor(platform))
        }
        bump(Account.CASH, shift.cashTipsCents)
        bump(Account.BANK, shift.adjustmentCents)
        bump(shift.gasAccount, -shift.gasCents)
        shift.foodCharges.forEach { (account, cents) -> bump(account, -cents) }
        val claimedOther = shift.otherItems.filter { it.account != null }
        claimedOther.forEach { cost -> bump(cost.account ?: shift.otherAccount, -cost.cents) }
        bump(shift.otherAccount, -(shift.otherCents - claimedOther.sumOf { it.cents }).coerceAtLeast(0L))
        shift.cashRides.forEach { ride ->
            bump(Account.CASH, ride.cashCents)
            bump(Account.UBER, -ride.feeCents)
        }
        return out
    }
}
