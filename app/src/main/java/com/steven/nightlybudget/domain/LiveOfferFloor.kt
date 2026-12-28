package com.steven.nightlybudget.domain

/**
 * Tonight's remaining target read as an hourly floor while the shift clock runs.
 *
 * [remainingCents] spread over the working time left answers the one question an offer asks mid
 * shift: what does the rest of the night have to average to land on the target? It is the same
 * arithmetic as the hero's rate, kept honest by the clock: the running session's own length and
 * its breaks decide [minutesLeft], and a session already at its end has no floor to show.
 *
 * [savedFloorCents] is the driver's own per-hour offer floor, the one the offer checker uses.
 * [atOrAboveSavedFloor] and [savedFloorLabel] say how the live figure compares with it, so the
 * pad can explain the gap in words instead of leaving two rates to be compared in the head.
 */
data class LiveOfferFloor(
    /** Tonight's target that is still to be earned. */
    val remainingCents: Long,
    /** Working minutes left in the running session; breaks do not count against it. */
    val minutesLeft: Int,
    /** [remainingCents] divided by the hours left, rounded up to the whole cent. */
    val perHourCents: Long,
    /** The saved per-hour offer floor, 0 when the driver has none set. */
    val savedFloorCents: Long,
) {
    /** True when the saved floor is on and the live floor reaches it; null when it is off. */
    val atOrAboveSavedFloor: Boolean?
        get() = if (savedFloorCents <= 0L) null else perHourCents >= savedFloorCents

    /** Names the arithmetic behind the rate: remaining money ÷ the working time left. */
    val label: String
        get() = DomainText.t(
            "Live floor ${Money.format(perHourCents)}/hr · " +
                "${Money.format(remainingCents)} left ÷ ${ShiftClock.short(minutesLeft.toLong())} left",
            "Umbral en vivo ${Money.format(perHourCents)}/hora · faltan " +
                "${Money.format(remainingCents)} ÷ faltan ${ShiftClock.short(minutesLeft.toLong())}",
        )

    /** How the live floor sits against the saved floor, or null when the saved floor is off. */
    val savedFloorLabel: String?
        get() = when {
            savedFloorCents <= 0L -> null
            perHourCents > savedFloorCents -> DomainText.t(
                "Above your ${Money.format(savedFloorCents)}/hr saved floor",
                "Por encima de tu umbral guardado de ${Money.format(savedFloorCents)}/hora",
            )
            perHourCents == savedFloorCents -> DomainText.t(
                "Matches your ${Money.format(savedFloorCents)}/hr saved floor",
                "Igual a tu umbral guardado de ${Money.format(savedFloorCents)}/hora",
            )
            else -> DomainText.t(
                "Below your ${Money.format(savedFloorCents)}/hr saved floor",
                "Por debajo de tu umbral guardado de ${Money.format(savedFloorCents)}/hora",
            )
        }

    companion object {
        /**
         * The live floor for [state] and tonight's still-uncovered [remainingCents], or null when
         * there is nothing to divide: no running clock, a covered target, a session already at its
         * stored end, or no working time left in it. [nowMillis] is passed in so a caller — and a
         * test — can pin the moment being read.
         */
        fun read(
            state: AppState,
            remainingCents: Long,
            nowMillis: Long = System.currentTimeMillis(),
        ): LiveOfferFloor? {
            if (state.activeShiftStartedAt == null) return null
            if (remainingCents <= 0L) return null
            val endAt = state.activeShiftEndAtMillis
            if (endAt > 0L && nowMillis >= endAt) return null

            // The running session's own length minus the time actually worked. ShiftClock removes
            // banked and in-progress breaks, caps work at the real end, and falls back to the
            // scheduled shift window when the session stored no length of its own.
            val planned = ShiftClock.plannedMinutes(state)
            val worked = ShiftClock.workingMinutes(state, nowMillis).toInt().coerceAtLeast(0)
            val minutesLeft = planned - worked
            if (minutesLeft <= 0) return null

            // Rounded up, so the floor never reads lower than the night still needs.
            val perHour = (remainingCents * 60L + minutesLeft - 1L) / minutesLeft
            return LiveOfferFloor(
                remainingCents = remainingCents,
                minutesLeft = minutesLeft,
                perHourCents = perHour,
                savedFloorCents = state.settings.minPerHourCents.coerceAtLeast(0L),
            )
        }
    }
}
