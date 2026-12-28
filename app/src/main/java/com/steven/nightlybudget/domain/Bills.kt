package com.steven.nightlybudget.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * The bill that needs the driver's attention now, if there is one.
 *
 * Every reading in the app is about the money; none of them said "Rent is due tomorrow" out loud. A
 * due date could pass while the nightly number quietly caught the shortfall up over the following
 * week, which is the one way a bill gets missed without the app ever looking wrong. This names the
 * nearest bill so the evening reminder can carry it.
 */
data class DueBill(
    val item: BudgetItem,
    /** The date the payment leaves, as the bill says, not the end of any grace period. */
    val due: LocalDate,
    /** Days from today: negative once the date has passed, 0 today, 1 tomorrow. */
    val days: Long,
    /** What has to leave the account for this payment. */
    val amountCents: Long,
) {
    val overdue: Boolean get() = days < 0L

    /** "Rent is due tomorrow · $450.00", or "Rent was due 2 days ago · $450.00". */
    val line: String
        get() {
            val whenText = if (DomainText.isSpanish) {
                when {
                    days < 0L -> "venció hace ${-days} día${if (days == -1L) "" else "s"}"
                    days == 0L -> "vence hoy"
                    days == 1L -> "vence mañana"
                    else -> "vence el ${Dates.short(due)}"
                }
            } else {
                when {
                    days < 0L -> "was due ${-days} day${if (days == -1L) "" else "s"} ago"
                    days == 0L -> "is due today"
                    days == 1L -> "is due tomorrow"
                    else -> "is due ${Dates.short(due)}"
                }
            }
            return "${item.name} $whenText · ${Money.format(amountCents)}"
        }
}

object Bills {
    /** A bill further out than this does not need a line in tonight's reminder yet. */
    const val NOTICE_DAYS = 2L

    /**
     * The open bill whose date is nearest — overdue first, then today, then the next couple of days.
     * A paused or settled bill is out of the picture and a date-less one has nothing to announce.
     */
    fun nextDue(state: AppState, today: LocalDate): DueBill? = state.items
        .asSequence()
        .filter { !it.closed && !it.paused }
        .mapNotNull { item -> item.due?.let { item to it } }
        .filter { (_, due) -> !due.isAfter(today.plusDays(NOTICE_DAYS)) }
        .sortedBy { (_, due) -> due }
        .firstOrNull()
        ?.let { (item, due) ->
            DueBill(
                item = item,
                due = due,
                days = ChronoUnit.DAYS.between(today, due),
                amountCents = item.amountDueCents,
            )
        }
}
