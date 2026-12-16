package com.steven.nightlybudget.domain

import java.time.LocalDate

data class TargetReadingSnapshot(
    val budgetDate: LocalDate,
    val targetDate: LocalDate,
    val remainingCents: Long,
    val lastActivityAtMillis: Long,
)

/** Explains target changes only when the current document provides evidence for the reason. */
object WhatChanged {
    fun explain(
        before: TargetReadingSnapshot,
        after: TargetReadingSnapshot,
        latestActivity: MoneyActivity?,
    ): String? {
        if (before.budgetDate == after.budgetDate && before.targetDate == after.targetDate &&
            before.remainingCents == after.remainingCents
        ) return null
        val reason = when {
            before.budgetDate != after.budgetDate ->
                "The budget night moved from ${Dates.short(before.budgetDate)} to " +
                    "${Dates.short(after.budgetDate)} at the selected cutoff."
            before.targetDate != after.targetDate ->
                "The displayed target moved from ${Dates.short(before.targetDate)} to " +
                    "${Dates.short(after.targetDate)}."
            latestActivity != null && activityExplainsChange(before, after, latestActivity) ->
                "Most recent recorded activity: ${latestActivity.description}."
            else ->
                "The amount was recalculated from current bill shares, carry and available balances; " +
                    "no single recorded activity explains the full change."
        }
        return "${Dates.short(before.targetDate)} ${Money.format(before.remainingCents)} → " +
            "${Dates.short(after.targetDate)} ${Money.format(after.remainingCents)}. $reason"
    }

    private fun activityExplainsChange(
        before: TargetReadingSnapshot,
        after: TargetReadingSnapshot,
        activity: MoneyActivity,
    ): Boolean {
        if (activity.recordedAtMillis <= before.lastActivityAtMillis) return false
        val balanceChange = activity.changes.values.sum()
        val targetChange = before.remainingCents - after.remainingCents
        // Item association and description identify what an event concerns, not how much of this
        // target it explains. Only name an event when its recorded balance movement accounts for
        // the full change; otherwise the neutral recalculation explanation is more trustworthy.
        return balanceChange != 0L && balanceChange == targetChange
    }
}
