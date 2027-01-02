package com.steven.nightlybudget.domain

/** Checks the arithmetic of a calculated plan without changing the budget. */
object TargetAudit {
    fun problems(target: TargetResult): List<String> = buildList {
        if (target.week.size != 7 || target.week.withIndex().any { (index, night) ->
                night.date != target.today.plusDays(index.toLong())
            }
        ) add("The plan does not contain seven consecutive dates")

        val plans = (target.week + listOfNotNull(target.nextShift)).distinctBy { it.date }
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
            if (allocated > pressure.remainingCents) {
                add("A bill is allocated more than its remaining amount")
            }
            if (pressure.catchUp && pressure.fundingNights.any { date -> plans.any { it.date == date } } &&
                allocated != pressure.remainingCents
            ) add("An overdue bill is missing part of its unpaid amount")
        }
        val nights = target.week.filter { it.isNight }
        if (target.nextSeven.nightsLeft != nights.size ||
            target.nextSeven.targetCents != nights.sumOf { it.totalCents } ||
            target.nextSeven.dueCents != nights.sumOf { it.dueCents } ||
            target.nextSeven.allowanceCents != nights.sumOf { it.allowanceCents } ||
            target.nextSeven.goalCents != nights.sumOf { it.goalCents }
        ) add("The seven-day summary does not match the dated plan")
        target.nextShift?.let { next ->
            target.week.firstOrNull { it.date == next.date }?.let { dated ->
                if (next != dated) add("The next night differs from the dated plan")
            }
        }
    }
}
