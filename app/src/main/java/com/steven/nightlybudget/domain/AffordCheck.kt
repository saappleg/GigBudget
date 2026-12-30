package com.steven.nightlybudget.domain

import java.time.LocalDateTime
import java.time.LocalTime

/**
 * What a price asks of the plan: the driving time at the driver's own logged rate, the share of
 * each night ahead, and how this week's target moves if the price leaves the budget soon.
 */
data class AffordReading(
    val amountCents: Long,
    /** Minutes at the driver's own logged rate; null while there is too little history. */
    val minutesAtLoggedRate: Int?,
    /** Driving nights scheduled in the next seven days. */
    val nightsAhead: Int,
    /** The price spread over [nightsAhead] nights, rounded up to the cent; 0 with no night. */
    val perNightCents: Long,
    val weekTargetBeforeCents: Long,
    val weekTargetAfterCents: Long,
) {
    val weekTargetDeltaCents: Long get() = weekTargetAfterCents - weekTargetBeforeCents
}

/**
 * The "Can I afford it?" preview: type a price and read the consequence without touching the
 * budget. Nothing is saved. The hours come only from the driver's own logged shifts, and a driver
 * with too little history gets the learning state instead of an invented rate.
 *
 * The price is priced the way the existing What-if bill is: a one-time cost due in three days, so
 * the target it shows is the engine's own number and cannot disagree with Plan or Tonight.
 */
object AffordCheck {
    /** A price is previewed as a one-time cost due in three days, like a What-if bill. */
    const val DUE_IN_DAYS = 3L

    fun read(
        state: AppState,
        target: TargetResult,
        amountCents: Long,
        now: LocalTime = LocalTime.NOON,
        actualNow: LocalDateTime = LocalDateTime.of(target.today, now),
    ): AffordReading? {
        if (amountCents <= 0L) return null
        val today = target.today
        val evidence = WhatIfExtra.evidence(state, today)
        val nights = target.week.count { it.isNight }
        val perNight = if (nights > 0) (amountCents + nights - 1) / nights else 0L
        val minutes = if (evidence.learning) {
            null
        } else {
            ((amountCents * 60L + evidence.ratePerHourCents - 1) / evidence.ratePerHourCents).toInt()
        }
        val withCost = state.copy(
            items = state.items + BudgetItem(
                id = "afford-check",
                name = DomainText.t("Afford check", "Prueba de gasto"),
                amountCents = amountCents,
                dueDate = Dates.key(today.plusDays(DUE_IN_DAYS)),
            ),
        )
        val after = TargetEngine.compute(withCost, today, now, actualNow)
        return AffordReading(
            amountCents = amountCents,
            minutesAtLoggedRate = minutes,
            nightsAhead = nights,
            perNightCents = perNight,
            weekTargetBeforeCents = target.weekSummary.targetCents,
            weekTargetAfterCents = after.weekSummary.targetCents,
        )
    }
}
