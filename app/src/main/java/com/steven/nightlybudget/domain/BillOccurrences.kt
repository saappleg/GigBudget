package com.steven.nightlybudget.domain

import java.time.LocalDate
import java.time.ZoneId

/** Payments still owed, followed by scheduled renewals through a calendar date. */
object BillOccurrences {
    /**
     * A repeat advances when it is paid or explicitly skipped. Keep the dates between the
     * current unpaid payment and today as well, so missed installments do not disappear.
     */
    fun through(item: BudgetItem, end: LocalDate): Sequence<BillOccurrence> = sequence {
        if (item.closed || item.paused) return@sequence
        var date = item.due ?: return@sequence
        if (date.isAfter(end)) return@sequence
        val limit = Repeat.total(item)
        var number = item.repeatPaid.coerceIn(0, Int.MAX_VALUE - 1) + 1
        if (limit != null && number > limit) return@sequence
        yield(BillOccurrence(date, number, item.amountDueCents))
        while (number < Int.MAX_VALUE) {
            val next = Repeat.nextAfter(date, item, number) ?: break
            if (next.isAfter(end)) break
            date = next
            number++
            yield(BillOccurrence(date, number, item.amountCents.coerceAtLeast(0L)))
        }
    }

    /** Later installments in the funding window, each with its own deadline. */
    fun activeRenewals(
        item: BudgetItem,
        nowMillis: Long,
        zone: ZoneId,
        throughDate: LocalDate,
    ): Sequence<Pair<BillOccurrence, BillPhase>> =
        through(item, throughDate).drop(1).map { occurrence ->
            val phase = item.copy(dueDate = Dates.key(occurrence.date), onceAmountCents = null,
                paidTowardCents = 0L, setAsideCents = 0L)
                .statusAt(nowMillis, false, zone).phase
            occurrence to phase
        }
}

data class BillOccurrence(val date: LocalDate, val number: Int, val cents: Long)
