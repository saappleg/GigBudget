package com.steven.nightlybudget.domain

/**
 * What a backup would change if it replaced the document, counted rather than described. A file can
 * hold more bills and fewer nights at the same time, and the loss is the half that matters: it is
 * the reason a restore is a decision rather than a leap.
 */
data class BackupDiff(
    val billsAdded: Int,
    val billsRemoved: Int,
    val nightsAdded: Int,
    val nightsRemoved: Int,
    val billsAfter: Int,
    val nightsAfter: Int,
    val balancesBeforeCents: Long,
    val balancesAfterCents: Long,
) {
    val balanceDeltaCents: Long get() = balancesAfterCents - balancesBeforeCents

    /** True when the file would take something away, which is the case worth saying out loud. */
    val losesAnything: Boolean get() = billsRemoved > 0 || nightsRemoved > 0

    val changesAnything: Boolean
        get() = billsAdded > 0 || billsRemoved > 0 || nightsAdded > 0 || nightsRemoved > 0 ||
            balanceDeltaCents != 0L

    companion object {
        /**
         * Bills are matched by id and nights by date, because that is how saving replaces one: the
         * same night logged twice is one row, not two.
         */
        fun between(current: AppState, incoming: AppState): BackupDiff {
            val bills = current.items.map { it.id }.toSet()
            val incomingBills = incoming.items.map { it.id }.toSet()
            val nights = current.shifts.map { it.date }.toSet()
            val incomingNights = incoming.shifts.map { it.date }.toSet()
            return BackupDiff(
                billsAdded = (incomingBills - bills).size,
                billsRemoved = (bills - incomingBills).size,
                nightsAdded = (incomingNights - nights).size,
                nightsRemoved = (nights - incomingNights).size,
                billsAfter = incoming.items.size,
                nightsAfter = incoming.shifts.size,
                balancesBeforeCents = current.totalBalance(),
                balancesAfterCents = incoming.totalBalance(),
            )
        }
    }
}
