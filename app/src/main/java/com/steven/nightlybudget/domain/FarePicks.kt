package com.steven.nightlybudget.domain

/**
 * The amounts this driver actually types, so a fare is one tap instead of a keyboard while the car
 * is moving.
 *
 * Every figure comes from a fare already saved — never from a guess about what a ride "usually"
 * costs. They are read newest first, de-duplicated, and filtered to the platform the button was
 * for. A night logged from an earnings screenshot has totals but no itemised fares, so it
 * contributes nothing here rather than inventing an amount.
 */
object FarePicks {
    const val DEFAULT_LIMIT = 3

    /** The last few fares on this platform, most recent first. */
    fun fares(state: AppState, platform: Account, limit: Int = DEFAULT_LIMIT): List<Long> =
        picks(state, platform, limit) { it.cents }

    /** The last few tips on this platform, so a tip is one tap too. */
    fun tips(state: AppState, platform: Account, limit: Int = DEFAULT_LIMIT): List<Long> =
        picks(state, platform, limit) { it.tipCents }

    private fun picks(
        state: AppState,
        platform: Account,
        limit: Int,
        amount: (FareEntry) -> Long,
    ): List<Long> {
        if (limit <= 0) return emptyList()
        return state.shifts
            // The list is kept newest first, but the picks must not depend on that being true.
            .sortedByDescending { it.date }
            .flatMap { shift -> shift.fares.asReversed() }
            .asSequence()
            .filter { it.platform == platform }
            .map(amount)
            .filter { it > 0L }
            .distinct()
            .take(limit)
            .toList()
    }
}
