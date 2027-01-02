package com.steven.nightlybudget.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Payments owed now and scheduled renewals through a calendar date. */
object BillOccurrences {
    fun through(item: BudgetItem, today: LocalDate, end: LocalDate): List<BillOccurrence> {
        if (item.closed || item.paused) return emptyList()
        val first = item.due ?: return emptyList()
        if (first.isAfter(end)) return emptyList()
        val result = mutableListOf<BillOccurrence>()
        val limit = Repeat.total(item)
        val lastDate = Repeat.endsOn(item)
        var number = item.repeatPaid.coerceAtLeast(0) + 1
        if (limit != null && number > limit) return emptyList()
        result += BillOccurrence(first, number, item.amountDueCents)
        if (!Repeat.isRepeat(item)) return result
        var date = first
        // Skip old unrecorded schedule dates. The current unpaid occurrence remains
        // visible once, even when its original due date is far in the past.
        val step = when (item.recurrence) {
            Recurrence.DAILY -> 1L
            Recurrence.WEEKLY -> 7L
            Recurrence.BIWEEKLY -> 14L
            else -> 0L
        }
        if (step > 0 && date.isBefore(today)) {
            val skip = (ChronoUnit.DAYS.between(date, today) / step).coerceAtMost(Int.MAX_VALUE.toLong() - number)
            if (skip > 0) {
                date = date.plusDays(skip * step)
                number += skip.toInt()
            }
        }
        while (number < Int.MAX_VALUE && (limit == null || number < limit)) {
            val next = Dates.advance(date, item.recurrence) ?: break
            if (next.isAfter(end) || (lastDate != null && next.isAfter(lastDate))) break
            date = next
            number++
            if (!date.isBefore(today)) result += BillOccurrence(date, number, item.amountCents)
        }
        // A fast-forward can land exactly today. That renewal is distinct from the
        // original unpaid occurrence.
        if (date == today && date != first && result.none { it.date == today }) {
            if (lastDate == null || !date.isAfter(lastDate)) result.add(1, BillOccurrence(date, number, item.amountCents))
        }
        return result
    }
}

data class BillOccurrence(val date: LocalDate, val number: Int, val cents: Long)
