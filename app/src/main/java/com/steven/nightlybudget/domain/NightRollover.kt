package com.steven.nightlybudget.domain

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** A frozen share of an open payment, not a new charge or an automatic transfer. */
data class NightTargetShare(
    val itemId: String,
    val dueDate: String?,
    val repeatPaid: Int,
    val lastPaidDate: String?,
    val targetCents: Long,
    val outstandingCents: Long,
    val nextDate: String? = null,
    val nextUncoveredCents: Long? = null,
)

/**
 * Record what was actually on the plan before today's first logged earnings. No snapshots are
 * invented for past imports or legacy shifts. Corrections reuse the original snapshot while
 * funding progress is read from the current ledger, so replacing a shift never adds another gap.
 */
data class NightGap(val cents: Long, val nextDate: String?, val nextUncoveredCents: Long?)

object NightRollover {
    private const val KEEP_NIGHTS = 60

    fun record(
        before: AppState,
        after: AppState,
        at: LocalDateTime = LocalDateTime.now(),
        atMillis: Long? = null,
    ): AppState {
        val started = before.activeShiftStartedAt == null && after.activeShiftStartedAt != null
        if (before.activeShiftStartedAt != null && after.activeShiftStartedAt == null &&
            after.pendingShiftCloseOut
        ) {
            val ended = Dates.key(timerDate(before.activeShiftStartedAt, before.settings.cutoffMinuteOfDay))
            if (ended in before.nightTargets) {
                return after.copy(completedNightTargets = after.completedNightTargets + ended)
            }
        }
        if (before.shifts === after.shifts && !started) return after
        val date = Dates.nightDateAt(before.settings.cutoffMinuteOfDay, atMillis ?: at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
        val key = Dates.key(date)
        if (!Schedule.isNight(before, date)) return after
        val old = before.shifts.firstOrNull { it.date == key && !it.costOnly }
        val incoming = after.shifts.firstOrNull { it.date == key && !it.costOnly }
        if (old != null && incoming == null && before.nightTargets.containsKey(key)) {
            return after.copy(nightTargets = after.nightTargets - key, completedNightTargets = after.completedNightTargets - key)
        }
        if (old != null || (incoming == null && !started) || key in before.nightTargets) return after

        val scheduledTime = if (date == at.toLocalDate()) at.toLocalTime() else java.time.LocalTime.MAX
        val projected = TargetEngine.compute(before, date, scheduledTime, actualNow = at)
        val plan = projected.nextShift?.takeIf { it.date == date } ?: return after
        val nextPlan = projected.week.firstOrNull { it.isNight && it.date.isAfter(date) }
        val nextShares = nextPlan?.funded.orEmpty().associateBy { it.itemId }
        val items = before.items.associateBy { it.id }
        val targets = plan.funded.mapNotNull { share ->
            val item = items[share.itemId] ?: return@mapNotNull null
            val uncovered = share.cents - share.coveredCents
            if (uncovered <= 0L) return@mapNotNull null
            NightTargetShare(
                item.id, item.dueDate, item.repeatPaid, item.lastPaidDate, uncovered, before.remainingFor(item),
                nextPlan?.date?.let(Dates::key),
                nextShares[item.id]?.let { it.cents - it.coveredCents },
            )
        }
        val updated = (after.nightTargets + (key to targets)).entries.sortedByDescending { it.key }
        val retained = updated.take(KEEP_NIGHTS).associate { it.key to it.value }
        return after.copy(
            nightTargets = retained,
            completedNightTargets = after.completedNightTargets.intersect(retained.keys),
        )
    }

    /**
     * Only the latest planned and logged night supplies carry. Its target already included any
     * older carry, and any correction replaces that night's earnings. A planned day off or a skip
     * never generates a shortfall. Actual fuel, meals and other costs reduce earnings; unused
     * allowances expire. Existing Money is not a second source of shift earnings.
     */
    fun unpaid(state: AppState, today: LocalDate): Map<String, NightGap> {
        val active = state.activeShiftStartedAt?.let { timerDate(it, state.settings.cutoffMinuteOfDay) }
        val logged = state.shifts.filterNot { it.costOnly }.associateBy { it.date }
        val key = state.nightTargets.keys.asSequence()
            .filter { it in logged || it in state.completedNightTargets }
            .filter {
                val night = Dates.parse(it)
                night != null && night.isBefore(today) && night != active && Schedule.isNight(state, night)
            }
            .maxOrNull() ?: return emptyMap()
        val shift = logged[key]
        var earned = ((shift?.availableEarningsCents(state) ?: 0L) - state.spentGasOn(key) -
            (shift?.foodCents ?: 0L) - (shift?.otherCents ?: 0L)).coerceAtLeast(0L)
        val items = state.items.associateBy { it.id }
        return buildMap {
            state.nightTargets.getValue(key).forEach { row ->
                val fromEarnings = minOf(row.targetCents, earned)
                earned -= fromEarnings
                val item = items[row.itemId]?.takeIf {
                    !it.closed && !it.paused && it.dueDate == row.dueDate &&
                        it.repeatPaid == row.repeatPaid && it.lastPaidDate == row.lastPaidDate
                } ?: return@forEach
                val outstanding = state.remainingFor(item)
                val alreadyFunded = (row.outstandingCents - outstanding).coerceAtLeast(0L)
                // A paid/reserved dollar may also be in logged earnings. Never credit it twice.
                val remainder = (row.targetCents - maxOf(fromEarnings, alreadyFunded)).coerceIn(0L, outstanding)
                if (remainder > 0L) put(item.id, NightGap(remainder, row.nextDate, row.nextUncoveredCents))
            }
        }
    }

    private fun timerDate(epochMillis: Long, cutoff: Int): LocalDate = Dates.nightDateAt(cutoff, epochMillis)
}
