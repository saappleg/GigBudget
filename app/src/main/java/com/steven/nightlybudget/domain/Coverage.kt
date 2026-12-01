package com.steven.nightlybudget.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** One input a reading needs, what is missing from it, and what that costs the numbers. */
data class CoverageGap(val title: String, val detail: String, val effect: String)

/**
 * How complete the log is, over the pay weeks the other readings look at.
 *
 * Every card in the app is downstream of five inputs: the miles on a night, its hours, the offers
 * logged, the odometer on a fill-up and a balance that has been checked against reality. A missing
 * input does not look like a bug — it looks like a confident number that happens to be low. The
 * health check repairs what the app controls; this says what the driver has not told it, and which
 * of the readings is therefore a floor rather than a fact.
 */
data class CoverageReading(val weeks: Int, val nights: Int, val gaps: List<CoverageGap>) {
    val complete: Boolean get() = gaps.isEmpty()

    val headline: String
        get() = when {
            nights == 0 -> "Log a night and this says which figures the readings are still missing."
            complete -> "Every night in the last $weeks pay weeks carries what the readings need."
            gaps.size == 1 -> "One figure is missing from the last $weeks pay weeks."
            else -> "${gaps.size} figures are missing from the last $weeks pay weeks."
        }
}

object Coverage {
    const val DEFAULT_WEEKS = 4

    /** A week without a balance check is long enough for a mistyped payout to skew every target. */
    const val STALE_DAYS = 7

    fun read(state: AppState, today: LocalDate, weeks: Int = DEFAULT_WEEKS): CoverageReading {
        val span = weeks.coerceIn(1, 26)
        val start = Dates.payWeekStart(today, state.settings.payoutDay)
            .minusWeeks((span - 1).toLong())
        val end = start.plusWeeks(span.toLong()).minusDays(1)

        fun inside(date: String?): Boolean {
            val parsed = Dates.parse(date) ?: return false
            return !parsed.isBefore(start) && !parsed.isAfter(end)
        }

        val nights = state.shifts.filter { inside(it.date) && it.earningsCents > 0L }
        // Nothing logged and nothing on the books is a fresh install, not a gap: naming the balance
        // check there would tell a driver who just finished setup that they have not started.
        if (nights.isEmpty() && state.items.none { !it.closed }) {
            return CoverageReading(weeks = span, nights = 0, gaps = emptyList())
        }
        val noMiles = nights.count { it.milesTenths <= 0 }
        val noHours = nights.count { it.minutes <= 0 }
        val fills = state.fillUps.filter { inside(it.date) }
        val noOdometer = fills.count { it.odometerTenths <= 0 }
        val offers = state.offers.filter { inside(it.date) }
        val undated = state.items.count { !it.closed && it.due == null }
        val checkedDays = state.settings.lastReconciledMillis.takeIf { it > 0L }?.let { millis ->
            val checked = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
            ChronoUnit.DAYS.between(checked, today).coerceAtLeast(0L)
        }

        val gaps = buildList {
            if (noMiles > 0) add(
                CoverageGap(
                    title = "Miles",
                    detail = "$noMiles of ${nights.size} nights have no miles",
                    effect = "Wear, the all-in cost of a mile and the deadhead split are low by " +
                        "however far those nights went.",
                ),
            )
            if (noHours > 0) add(
                CoverageGap(
                    title = "Hours",
                    detail = "$noHours of ${nights.size} nights have no hours",
                    effect = "Those nights have no hourly rate, so the week's paid hour and the worst " +
                        "paid hour are read from the nights that do.",
                ),
            )
            if (offers.isEmpty() && nights.isNotEmpty()) add(
                CoverageGap(
                    title = "Offers",
                    detail = "No offers logged in these weeks",
                    effect = "The offer floor is still the coach's recommendation rather than what " +
                        "your own offers taught it.",
                ),
            )
            if (noOdometer > 0) add(
                CoverageGap(
                    title = "Odometer",
                    detail = "$noOdometer of ${fills.size} fill-ups have no odometer",
                    effect = "Miles per gallon cannot be measured, so a gas car's cost of a mile " +
                        "stays blank until two full tanks carry one.",
                ),
            )
            if (checkedDays == null) add(
                CoverageGap(
                    title = "Balances",
                    detail = "Never checked against the real accounts",
                    effect = "Every target starts from a balance nobody has confirmed.",
                ),
            ) else if (checkedDays >= STALE_DAYS) add(
                CoverageGap(
                    title = "Balances",
                    detail = "Last checked $checkedDays days ago",
                    effect = "A payout or a payment since then is missing from the money the night " +
                        "is measured against.",
                ),
            )
            if (undated > 0) add(
                CoverageGap(
                    title = "Bills",
                    detail = "$undated open bill${if (undated == 1) " has" else "s have"} no due date",
                    effect = "A bill without a date never reaches a night, so its money is never " +
                        "planned for.",
                ),
            )
        }
        return CoverageReading(weeks = span, nights = nights.size, gaps = gaps)
    }
}
