package com.steven.nightlybudget.domain

import java.time.LocalDate

/**
 * The clock behind the shift timer. Break time is not time on the road, so every reading here is
 * elapsed time minus the breaks — including a break that is still running. Nothing is stored as a
 * float: the clock is whole milliseconds, and the timer only ever formats what this returns.
 */
object ShiftClock {
    /** Time actually worked since the shift started, with every break removed. Never negative. */
    fun workingMillis(state: AppState, now: Long): Long {
        val started = state.activeShiftStartedAt ?: return 0L
        val effectiveNow = state.activeShiftEndAtMillis.takeIf { it > 0L }
            ?.let { minOf(now, it) } ?: now
        val breaking = breakMillis(state, effectiveNow)
        return (effectiveNow - started - state.activeBreakMillis - breaking).coerceAtLeast(0L)
    }

    fun workingMinutes(state: AppState, now: Long): Long = workingMillis(state, now) / 60_000L

    /**
     * How long tonight is. While the clock runs, the length it was started with is the truth: a
     * six-hour night must not be divided as if twelve hours were left, whatever the Settings figure
     * says. A night the clock has not started reads the plan.
     */
    fun plannedMinutes(state: AppState, night: LocalDate? = null): Int {
        val activeDate = state.activeShiftStartedAt?.let { Dates.nightDateAt(state.settings, it) }
        val running = if (state.activeShiftStartedAt != null && (night == null || night == activeDate)) {
            state.activeShiftMinutes
        } else {
            0
        }
        if (running > 0) return running.coerceIn(1, 1_440)
        val targetDate = night ?: activeDate ?: Dates.nightDateAt(state.settings)
        return state.settings.shiftMinutesFor(targetDate).coerceIn(60, 720)
    }

    /** How long the break in progress has run, or 0 when the clock is running. */
    fun breakMillis(state: AppState, now: Long): Long =
        state.activeBreakStartedAt?.let { (now - it).coerceAtLeast(0L) } ?: 0L

    /** Break time already banked this shift, in millis. */
    fun bankedBreakMillis(state: AppState): Long = state.activeBreakMillis

    /** Sixteen hours of driving is not a night; a clock past this was left running. */
    private const val FORGOTTEN_CLOCK_MINUTES = 960

    /**
     * What to keep as the shift's length when the clock stops. A clock that ran past any possible
     * night was forgotten rather than worked, so its length is not known and nothing is offered: a
     * blank field the driver fills in beats a day invented on their behalf.
     */
    fun settledMinutes(workedMinutes: Int): Int =
        if (workedMinutes < 0 || workedMinutes > FORGOTTEN_CLOCK_MINUTES) 0
        else workedMinutes.coerceAtMost(1_440)

    /** "25m" or "1h 05m" for the totals, and "4m 12s" while a break is ticking. */
    fun short(minutes: Long): String {
        val safe = minutes.coerceAtLeast(0L)
        return if (safe < 60L) {
            DomainText.t("${safe}m", "${safe} min")
        } else {
            val hours = safe / 60
            val rest = (safe % 60).toString().padStart(2, '0')
            DomainText.t("${hours}h ${rest}m", "$hours h $rest min")
        }
    }

    fun ticking(millis: Long): String {
        val seconds = (millis.coerceAtLeast(0L) / 1_000L)
        val rest = (seconds % 60).toString().padStart(2, '0')
        return DomainText.t(
            "${seconds / 60}m ${rest}s",
            "${seconds / 60} min $rest s",
        )
    }
}
