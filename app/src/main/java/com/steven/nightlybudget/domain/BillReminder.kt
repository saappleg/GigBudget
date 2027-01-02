package com.steven.nightlybudget.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * One open bill inside its reminder window: what is still owed and how many days are left.
 */
data class DueReminderBill(
    val item: BudgetItem,
    /** The date the payment leaves, as the bill says. */
    val due: LocalDate,
    /** Days from the active day: 0 today, 1 tomorrow, up to [BillReminder.DAYS_BEFORE]. */
    val days: Long,
    /** What is still owed on this payment after any part payment. */
    val amountCents: Long,
) {
    /** One payment of one bill, so the reminder does not speak twice about the same date. */
    val key: String get() = key(item, due)

    companion object {
        fun key(item: BudgetItem, due: LocalDate): String = "${item.id}@${Dates.key(due)}"
    }
}

/**
 * The bill reminder: one notification at 9:00, three days before an open bill is due, naming what
 * is still owed. It speaks once per payment; turning the switch on inside that window speaks once
 * shortly after instead of waiting for the next bill.
 *
 * Pure date maths only; [com.steven.nightlybudget.reminders.BillReminderAlarm] owns the alarm, the
 * notification and the note of which payment was already announced.
 */
object BillReminder {
    /** How many days before a bill is due the reminder speaks. */
    const val DAYS_BEFORE = 3

    /** The local hour the reminder speaks. */
    const val HOUR = 9

    /** How soon an already-open window speaks after the switch is turned on. */
    const val SOON_MILLIS = 15_000L

    /** Open bills with money still owed, earliest due first. Paused and settled bills stay out. */
    private fun openBills(state: AppState): List<Pair<BudgetItem, LocalDate>> =
        state.items
            .asSequence()
            .filter { !it.closed && !it.paused && it.amountDueCents > 0L }
            .mapNotNull { item -> item.due?.let { item to it } }
            .sortedBy { it.second }
            .toList()

    private fun reminder(item: BudgetItem, due: LocalDate, today: LocalDate) = DueReminderBill(
        item = item,
        due = due,
        days = ChronoUnit.DAYS.between(today, due),
        amountCents = item.amountDueCents,
    )

    /**
     * The first bill due inside the reminder window on [today] that was not handled yet. Overdue
     * bills are left to the target and the bill card; this reminder is about the date coming up.
     */
    fun dueSoon(state: AppState, today: LocalDate, lastHandled: String? = null): DueReminderBill? {
        return dueSoonExcluding(state, today, setOfNotNull(lastHandled))
    }

    fun dueSoonExcluding(state: AppState, today: LocalDate, handled: Set<String>): DueReminderBill? {
        if (!state.settings.billReminderEnabled) return null
        return openBills(state)
            .asSequence()
            .map { (item, due) -> reminder(item, due, today) }
            .firstOrNull { it.days in 0..DAYS_BEFORE.toLong() && it.key !in handled }
    }

    /**
     * The next trigger in epoch millis, or null when the switch is off or no bill is coming. A
     * bill whose 9:00, three days before its due date, is still ahead arms that exact time. Only
     * when that moment has already passed and the payment was not announced yet does it speak
     * shortly after now, so opening the app on the reminder morning cannot pull the alarm early.
     */
    fun next(
        state: AppState,
        nowMillis: Long,
        lastHandled: String?,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long? {
        return nextExcluding(state, nowMillis, setOfNotNull(lastHandled), zone)
    }

    fun nextExcluding(
        state: AppState, nowMillis: Long, handled: Set<String>, zone: ZoneId = ZoneId.systemDefault(),
    ): Long? {
        if (!state.settings.billReminderEnabled) return null
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        var soon: Long? = null
        var scheduled: Long? = null
        openBills(state).forEach { (item, due) ->
            if (DueReminderBill.key(item, due) in handled) return@forEach
            val remindAt = due.minusDays(DAYS_BEFORE.toLong()).atTime(HOUR, 0)
                .atZone(zone).toInstant().toEpochMilli()
            if (remindAt > nowMillis) {
                val earlier = scheduled
                if (earlier == null || remindAt < earlier) scheduled = remindAt
                return@forEach
            }
            val days = ChronoUnit.DAYS.between(today, due)
            if (days in 0..DAYS_BEFORE.toLong()) {
                val at = nowMillis + SOON_MILLIS
                val earlier = soon
                if (earlier == null || at < earlier) soon = at
            }
        }
        return soon ?: scheduled
    }
}
