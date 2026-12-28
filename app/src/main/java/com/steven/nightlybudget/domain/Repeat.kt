package com.steven.nightlybudget.domain

import java.time.LocalDate

/**
 * One date in a repeating bill's future, numbered the way the driver counts payments: the date due
 * now is number [number], and it carries on from however many have already been paid.
 */
data class RepeatOccurrence(
    val number: Int,
    val date: LocalDate,
    /** Nothing follows this one: the count or the end date is spent. */
    val last: Boolean,
)

/**
 * The repeat schedule of a bill, worked out in one place.
 *
 * A repeating bill stays one bill: paying it takes the money once and moves its due date on, so the
 * list shows a numbered run of dates under that one bill rather than a row per occurrence that could
 * be paid twice. The card, the payment and the store all read "what comes next" from here, so a bill
 * that was told to stop cannot quietly ask for another payment.
 */
object Repeat {
    /** How many dates a card lists before it says how many are left. */
    const val VISIBLE = 6

    fun isRepeat(item: BudgetItem): Boolean = item.recurrence != Recurrence.ONE_TIME

    /** The last date the driver allowed, or null when the bill never stops. */
    fun endsOn(item: BudgetItem): LocalDate? = Dates.parse(item.repeatUntil)

    /** The total number of payments allowed, or null when it never stops. */
    fun total(item: BudgetItem): Int? = item.repeatCount?.takeIf { it > 0 }

    /** Payments still to come, counting the one due now. Null when it never stops. */
    fun remaining(item: BudgetItem): Int? =
        total(item)?.let { (it - item.repeatPaid).coerceAtLeast(0) }

    /**
     * The dates ahead, starting with the one due now. Stops at the bill's own limit so the list never
     * promises a payment the bill will not reach.
     */
    fun schedule(item: BudgetItem, limit: Int = VISIBLE): List<RepeatOccurrence> {
        if (!isRepeat(item)) return emptyList()
        val start = item.due ?: return emptyList()
        val end = endsOn(item)
        val total = total(item)
        var date = start
        var number = item.repeatPaid.coerceAtLeast(0) + 1
        val out = mutableListOf<RepeatOccurrence>()
        while (out.size < limit) {
            val next = Dates.advance(date, item.recurrence)
            val last = next == null ||
                (end != null && (date.isAfter(end) || next.isAfter(end))) ||
                (total != null && number >= total)
            out += RepeatOccurrence(number, date, last)
            if (last) break
            date = next
            number += 1
        }
        return out
    }

    /** True when the payment due now is the bill's last one. */
    fun endsWithCurrent(item: BudgetItem): Boolean =
        schedule(item, limit = 1).firstOrNull()?.last == true

    /**
     * The date to ask for after the occurrence due on [due] is paid, or null when this was the last
     * one the driver allowed.
     */
    fun nextAfter(due: LocalDate, item: BudgetItem, paidCount: Int): LocalDate? {
        val next = Dates.advance(due, item.recurrence) ?: return null
        val end = endsOn(item)
        if (end != null && next.isAfter(end)) return null
        val total = total(item)
        if (total != null && paidCount >= total) return null
        return next
    }

    /** One line saying when the repeats stop, or null when there is no limit to report. */
    fun limitText(item: BudgetItem): String? {
        if (!isRepeat(item)) return null
        val end = endsOn(item)
        val total = total(item)
        val left = remaining(item)
        return when {
            end != null && total != null -> {
                val endLabel = Dates.withYear(end)
                DomainText.t(
                    "$total payments, or $endLabel, whichever comes first",
                    if (total == 1) "1 pago, o $endLabel, lo que ocurra primero"
                    else "$total pagos, o $endLabel, lo que ocurra primero",
                )
            }
            end != null -> DomainText.t(
                "Stops after ${Dates.withYear(end)}",
                "Termina después del ${Dates.withYear(end)}",
            )
            total != null && left != null -> when {
                left <= 0 -> DomainText.t(
                    "All $total payments logged",
                    if (total == 1) "1 pago registrado" else "Los $total pagos registrados",
                )
                left == 1 -> DomainText.t(
                    "Last of $total payments",
                    if (total == 1) "Último pago" else "Último de $total pagos",
                )
                else -> DomainText.t(
                    "$left of $total payments left",
                    if (left == 1) "Queda 1 de $total pagos" else "Quedan $left de $total pagos",
                )
            }
            else -> null
        }
    }
}
