package com.steven.nightlybudget.domain

import java.time.LocalDate

/** One payment in the weeks ahead, with the total of everything due up to and including it. */
data class HorizonRow(
    val date: LocalDate,
    val name: String,
    val cents: Long,
    val number: Int,
    val last: Boolean,
    /** Everything due from today through this row, this one included. */
    val runningCents: Long,
    /**
     * The bill this payment belongs to. The cash-flow reading needs it to know which account pays
     * the payment, which a name and a date cannot say.
     */
    val itemId: String = "",
)

data class HorizonWeek(val label: String, val rows: List<HorizonRow>) {
    val cents: Long get() = rows.sumOf { it.cents }
}

data class HorizonReading(
    val days: Int,
    val weeks: List<HorizonWeek>,
    val rows: List<HorizonRow>,
    /** Driving nights between today and the last payment, today included. */
    val nightsLeft: Int,
    /** The same total read at the only rate a driver can act on. */
    val perNightCents: Long,
) {
    val totalCents: Long get() = rows.sumOf { it.cents }
    val isEmpty: Boolean get() = rows.isEmpty()
    val next: HorizonRow? get() = rows.firstOrNull()
    val largest: HorizonRow? get() = rows.maxByOrNull { it.cents }
}

/**
 * The month ahead, read off the bills the app already knows how to repeat.
 *
 * Tonight and this pay week are the two horizons the app has always shown, and both stop at the end
 * of the week. A large bill three weeks out therefore arrives as a surprise on a single impossible
 * Tuesday. This lays every occurrence in the next [DEFAULT_DAYS] days in date order with a running
 * total, so the month can be planned against instead of reacted to.
 */
object Horizon {
    const val DEFAULT_DAYS = 30

    fun read(state: AppState, today: LocalDate, days: Int = DEFAULT_DAYS): HorizonReading {
        val span = days.coerceIn(1, 120)
        val end = today.plusDays(span.toLong())
        val rows = state.items
            .filter { !it.closed && !it.paused }
            .flatMap { item ->
                val scheduled = Repeat.schedule(item, limit = span + 2).mapNotNull { occurrence ->
                    if (occurrence.date.isBefore(today) || occurrence.date.isAfter(end)) {
                        null
                    } else {
                        HorizonRow(
                            date = occurrence.date,
                            name = item.name,
                            // The occurrence due now carries only what is still owed on it: a bill
                            // already half paid must not be projected as if nothing had left.
                            cents = if (occurrence.number == item.repeatPaid + 1) {
                                item.amountDueCents
                            } else {
                                item.currentAmountCents
                            },
                            number = occurrence.number,
                            last = occurrence.last,
                            runningCents = 0L,
                            itemId = item.id,
                        )
                    }
                }
                // A one-off bill is still a payment on the books: a single insurance renewal three
                // weeks out belongs on the month's list even though it never repeats.
                val once = if (Repeat.isRepeat(item)) {
                    emptyList()
                } else {
                    listOfNotNull(item.due)
                        .filter { !it.isBefore(today) && !it.isAfter(end) }
                        .map { date ->
                            HorizonRow(
                                date = date,
                                name = item.name,
                                cents = item.amountDueCents,
                                number = item.repeatPaid + 1,
                                last = true,
                                runningCents = 0L,
                                itemId = item.id,
                            )
                        }
                }
                scheduled + once
            }
            .sortedWith(compareBy({ it.date }, { it.name }))
        var running = 0L
        val counted = rows.map { row ->
            running += row.cents
            row.copy(runningCents = running)
        }
        val grouped = counted.groupBy { block(it.date, today) }
            .toSortedMap()
            .map { (index, blockRows) -> HorizonWeek(label(index), blockRows) }
        // The total read per night, worked out once here rather than by every card that shows it.
        val last = counted.lastOrNull()?.date
        val nights = if (last == null) 0 else Schedule.nightsThrough(state, today, last).size
        val total = counted.sumOf { it.cents }
        return HorizonReading(
            days = span,
            weeks = grouped,
            rows = counted,
            nightsLeft = nights,
            perNightCents = if (nights <= 0) 0L else (total + nights - 1) / nights,
        )
    }

    /** Which seven-day block from today a date falls in: 0 is today through day six. */
    private fun block(date: LocalDate, today: LocalDate): Int =
        (java.time.temporal.ChronoUnit.DAYS.between(today, date) / 7).toInt().coerceAtLeast(0)

    private fun label(index: Int): String = when (index) {
        0 -> DomainText.t("The next 7 days", "Los próximos 7 días")
        1 -> DomainText.t("Days 8–14", "Días 8–14")
        else -> DomainText.t(
            "Days ${index * 7 + 1}–${index * 7 + 7}",
            "Días ${index * 7 + 1}–${index * 7 + 7}",
        )
    }
}
