package com.steven.nightlybudget.domain

import java.time.ZoneId

/** Checks the arithmetic of a calculated plan without changing the budget. */
object TargetAudit {
    /** Cross-check the plan against the source balances, deadlines and obligations. */
    fun problems(
        state: AppState,
        target: TargetResult,
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<String> = buildList {
        addAll(problems(target))
        val weekly = state.gigAccounts().filter { state.payoutTiming(it) == PayoutTiming.WEEKLY }
        if (weekly.any { state.pendingBalance(it) < 0L || state.pendingBalance(it) > state.balance(it).coerceAtLeast(0L) }) {
            add("Pending payouts exceed their account balance")
        }
        val pending = weekly.sumOf { state.pendingBalance(it) }
        val open = state.items.filter { !it.closed && !it.paused }
        val reserved = if (state.settings.setAsideEnabled) open.sumOf { it.setAsideCents } else 0L
        val advances = state.gigAccounts().sumOf { state.backupBalanceOwed(it) }
        val available = (state.allAccounts().sumOf { state.balance(it) } - pending - reserved - advances).coerceAtLeast(0L)
        if (target.unassignedCents != available) add("Available cash does not match the account balances")

        val end = target.today.plusDays(TargetEngine.SOON_DAYS.toLong() - 1)
        val bills = open.sumOf { item ->
            val reserve = if (state.settings.setAsideEnabled) item.setAsideCents else 0L
            (item.amountDueCents - reserve).coerceAtLeast(0L) +
                BillOccurrences.through(item, end).drop(1).sumOf { it.cents }
        }
        val allowances = Schedule.nightsThrough(state, target.today, end).sumOf { date ->
            val key = Dates.key(date)
            (state.settings.gasAllowanceCents - state.spentGasOn(key)).coerceAtLeast(0L) +
                (state.settings.foodAllowanceCents - state.spentFoodOn(key)).coerceAtLeast(0L)
        }
        if (state.safeToSpend(target) != (available - bills - allowances).coerceAtLeast(0L)) {
            add("Safe-to-spend cash does not match protected obligations")
        }
        target.items.forEachIndexed { index, pressure ->
            val item = pressure.item
            val status = item.statusAt(nowMillis, state.settings.setAsideEnabled, zone)
            val label = "Bill ${index + 1}"
            if (pressure.inGrace && status.phase != BillPhase.GRACE) add("$label has an incorrect grace status")
            if (status.phase == BillPhase.OVERDUE && pressure.remainingCents > 0L && !pressure.catchUp) {
                add("$label is overdue without a catch-up allocation")
            }
            if (status.phase == BillPhase.OVERDUE || status.phase == BillPhase.GRACE) {
                val through = if (item.recurrence == Recurrence.DAILY) target.today else
                    java.time.Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
                val overdueRenewals = BillOccurrences.through(item, through).drop(1).filter { occurrence ->
                    item.copy(dueDate = Dates.key(occurrence.date))
                        .statusAt(nowMillis, false, zone).phase == BillPhase.OVERDUE
                }.sumOf { it.cents }
                if (pressure.additionalOverdueCents != overdueRenewals) {
                    add("$label is missing an overdue recurring installment")
                }
            }
            val due = item.due
            if (item.recurrence == Recurrence.DAILY && item.pinned == null && due != null && due.isAfter(target.today)) {
                val first = if (due.isAfter(end.plusDays(1))) due
                    else Schedule.nightsBetween(state, target.today, due).lastOrNull() ?: due
                if (target.plannedNights.any { night -> night.date.isBefore(first) && night.funded.any { it.itemId == item.id } }) {
                    add("$label is charged before its first eligible shift")
                }
            }
            val limit = Repeat.remaining(item)
            if (item.recurrence == Recurrence.DAILY && limit != null && limit > 0) {
                val allocated = target.plannedNights.sumOf { night ->
                    night.funded.filter { it.itemId == item.id }.sumOf { it.cents }
                }
                val maximum = pressure.remainingCents + (limit - 1L) * item.amountCents
                if (allocated > maximum) add("$label exceeds its remaining number of payments")
            }
        }
        val current = target.week.firstOrNull()?.takeIf { it.isNight } ?: target.nextShift
        val overdueOnCurrent = current != null && target.items.any { pressure ->
            pressure.catchUp && pressure.remainingCents > 0L && current.funded.any { it.itemId == pressure.item.id }
        }
        val expected = if (current != null && current.date == target.today && current.totalCents > 0L &&
            current.shortfallCents == 0L && !overdueOnCurrent
        ) target.plannedNights.firstOrNull { it.isNight && it.date.isAfter(target.today) } ?: current else current
        val displayed = Tonight.display(state, target.today, now = nowMillis, calculatedTarget = target)
        if (displayed.targetDate != (expected?.date ?: target.today) ||
            displayed.targetCents != (expected?.totalCents ?: 0L) || displayed.coveredCents != (expected?.coveredCents ?: 0L)
        ) add("The displayed target differs from its dated allocation")
    }

    fun problems(target: TargetResult): List<String> = buildList {
        if (target.week.size != 7 || target.week.withIndex().any { (index, night) ->
                night.date != target.today.plusDays(index.toLong())
            }
        ) add("The plan does not contain seven consecutive dates")

        val plans = (target.week + listOfNotNull(target.nextShift) + target.plannedNights).distinctBy { it.date }
        plans.forEach { night ->
            val date = Dates.key(night.date)
            if (night.dueCents < 0L || night.goalCents < 0L || night.allowanceCents < 0L ||
                night.totalCents < 0L || night.coveredCents !in 0L..night.totalCents
            ) add("Invalid target or coverage on $date")
            if (night.funded.sumOf { it.cents } != night.dueCents + night.goalCents ||
                night.funded.any { it.cents < 0L || it.coveredCents !in 0L..it.cents || it.rolledCents !in 0L..it.cents } ||
                night.funded.sumOf { it.coveredCents } > night.coveredCents
            ) add("Bill shares do not reconcile on $date")
        }
        if (plans.sumOf { it.coveredCents } > target.unassignedCents) {
            add("The same available money covers more than one night")
        }
        val scheduledByItem = plans.flatMap { it.funded }.groupBy { it.itemId }
        target.items.filter { it.item.recurrence != Recurrence.DAILY }.forEach { pressure ->
            val allocated = scheduledByItem[pressure.item.id].orEmpty().sumOf { it.cents }
            val scheduledAmount = pressure.remainingCents + pressure.additionalCents
            if (allocated > scheduledAmount) {
                add("A bill is allocated more than its remaining amount")
            }
            if (pressure.catchUp && pressure.fundingNights.any { date -> plans.any { it.date == date } } &&
                allocated != scheduledAmount
            ) add("An overdue bill is missing part of its unpaid amount")
        }
        val nights = target.week.filter { it.isNight }
        if (target.nextSeven.nightsLeft != nights.size ||
            target.nextSeven.targetCents != nights.sumOf { it.totalCents } ||
            target.nextSeven.dueCents != nights.sumOf { it.dueCents } ||
            target.nextSeven.allowanceCents != nights.sumOf { it.allowanceCents } ||
            target.nextSeven.goalCents != nights.sumOf { it.goalCents } ||
            target.nextSeven.stillNeededCents != nights.sumOf { it.shortfallCents }
        ) add("The seven-day summary does not match the dated plan")
        if (target.plannedNights.map { it.date }.distinct().size != target.plannedNights.size) {
            add("The plan contains duplicate dates")
        }
        target.nextShift?.let { next ->
            target.week.firstOrNull { it.date == next.date }?.let { dated ->
                if (next != dated) add("The next night differs from the dated plan")
            }
        }
    }
}
