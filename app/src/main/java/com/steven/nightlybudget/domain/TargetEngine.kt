package com.steven.nightlybudget.domain

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** One bill's share of one night's target, so the plan can say what tonight is earning for. */
data class FundedShare(
    val itemId: String,
    val itemName: String,
    val cents: Long,
    /** The payment date this share is earning toward, so a night can say what it is for. */
    val dueDate: LocalDate? = null,
    /** The time of day that payment leaves, which puts a payment due tonight first. */
    val dueTime: LocalTime? = null,
    /**
     * How much of this share the money already on hand covers. A night's money is applied in due-date
     * order, so the payment that leaves first is the one it is actually for.
     */
    val coveredCents: Long = 0L,
    /** Part of this share moved from the prior work night; already included in cents. */
    val rolledCents: Long = 0L,
    /** Pre-roll amount used only to keep otherwise equal deadlines in their original order. */
    val originalCents: Long = cents,
)

data class NightPlan(
    val date: LocalDate,
    val isScheduled: Boolean,
    val isSkipped: Boolean,
    /** Due-item cents assigned to this night. */
    val dueCents: Long,
    /** Gas + food allowance still left for this night after any logged spend. */
    val allowanceCents: Long,
    /** How much of the total the current unassigned balance can actually cover. */
    val coveredCents: Long,
    /** Which bills this night's due share is made of, by payment deadline. */
    val funded: List<FundedShare> = emptyList(),
    /** The share of a goal the driver chose to count in the nightly number. Never late. */
    val goalCents: Long = 0L,
    /** True when the driver added this date even though it is not a usual night. */
    val drivenAnyway: Boolean = false,
    /** A date the driver planned off: not a night, and not a missed one either. */
    val isOff: Boolean = false,
) {
    val totalCents: Long get() = dueCents + goalCents + allowanceCents
    val shortfallCents: Long get() = (totalCents - coveredCents).coerceAtLeast(0L)
    val rolledCents: Long get() = funded.sumOf { it.rolledCents }
    val isNight: Boolean get() = !isSkipped && !isOff && (isScheduled || drivenAnyway)
}

data class ItemPressure(
    val item: BudgetItem,
    val remainingCents: Long,
    /** Nights inside the funding window that carry this item; 0 when it is held back. */
    val nightsBeforeDue: Int,
    val perNightCents: Long,
    /** The payment date has passed, or no scheduled night is left before it. */
    val urgent: Boolean,
    val assignedDate: LocalDate?,
    /** Set for a bill due more than a week out: the day it joins the nightly number. */
    val startsOn: LocalDate? = null,
    /** The payment deadline has passed and the unpaid amount is due on the next scheduled night. */
    val catchUp: Boolean = false,
    /** Set when the driver pinned the whole amount to a single night. */
    val pinnedDate: LocalDate? = null,
    /** Past the due date but still inside the bill's grace period. */
    val inGrace: Boolean = false,
    /** Exactly which nights carry this payment, in order. Named so the card can list them. */
    val fundingNights: List<LocalDate> = emptyList(),
    /**
     * Usual driving nights before the due date that cannot carry it: skipped, or planned off. A
     * night the driver still expects to work that silently stops paying for a bill is how one night
     * ends up carrying a whole payment.
     */
    val droppedNights: List<LocalDate> = emptyList(),
    /** Other installments in the funding window while the first remains open. */
    val additionalCents: Long = 0L,
    val additionalOverdueCents: Long = 0L,
    val additionalInstallments: Int = 0,
)

/** What this pay week still has to earn, and how much of it is already earned. */
data class WeekSummary(
    val start: LocalDate,
    val end: LocalDate,
    /** Scheduled, not-skipped nights from today to the end of the week. */
    val nightsLeft: Int,
    val targetCents: Long,
    val allowanceCents: Long,
    val dueCents: Long,
    /** Earnings logged against shifts dated inside this week. */
    val earnedCents: Long,
    val spentCents: Long,
    val lastWeekEarnedCents: Long,
    /** Last week's unmet target, spread over the nights left in this one. */
    val carriedCents: Long = 0L,
    /** The part of this week's target that is a goal the driver chose to count, not a bill. */
    val goalCents: Long = 0L,
    /** Cash shortfall across the dated plans, when this is a forward plan. */
    val cashShortfallCents: Long? = null,
) {
    val netCents: Long get() = earnedCents - spentCents
    val stillNeededCents: Long get() = cashShortfallCents ?: (targetCents - netCents).coerceAtLeast(0L)
    val metCents: Long get() = (netCents - targetCents).coerceAtLeast(0L)
}

data class TargetResult(
    val today: LocalDate,
    /** The next live night (scheduled, not skipped). */
    val nextShift: NightPlan?,
    /** Seven days starting today, for the plan screen. */
    val week: List<NightPlan>,
    val items: List<ItemPressure>,
    val dueTotalCents: Long,
    val allowanceCents: Long,
    val totalCents: Long,
    val coveredCents: Long,
    val unassignedCents: Long,
    val atRisk: Boolean,
    val riskItems: List<ItemPressure>,
    val weekSummary: WeekSummary,
    /** Last night the nightly number looks at; a bill due after it is not counted yet. */
    val windowEnd: LocalDate,
    /** Bills due more than a week out, held back until they come inside the week. */
    val laterItems: List<ItemPressure> = emptyList(),
    val laterCents: Long = 0L,
    /**
     * The seven nights in front of the driver, rolling. This is the week the plan and the hero
     * describe; [weekSummary] stays the pay cycle, which is about money that has already landed.
     */
    val nextSeven: WeekSummary = weekSummary,
    /** Dated allocations beyond the visible week are retained for the next-shift display. */
    val plannedNights: List<NightPlan> = week,
)

/**
 * Builds the nightly minimum earning target.
 *
 * Rules implemented here, in one place so they can be tested:
 *  - the nightly number only counts bills due inside the next week; anything further out is held
 *    back and joins a week before it is due, so a big rent payment never spikes one night, unless
 *    the driver turns on "count from tonight" for it, which spreads it over every night until due;
 *  - a payment deadline is exact: a scheduled shift only funds a bill when it ends before the
 *    due timestamp (or the same timestamp moved by its grace period);
 *  - a daily bill is not one payment spread over a week: it is charged once on every night it
 *    runs, so a rental renewal keeps appearing on the list after the last one was paid;
 *  - remaining cents are split as evenly as possible, the extra cents going to the nights furthest
 *    out so the first night is never the heaviest;
 *  - a passed deadline puts the full unpaid amount on the next scheduled night until it is paid.
 *    Grace days extend that deadline and allow the unpaid amount to spread over the nights left;
 *  - a pinned bill is earned whole on one chosen night, so a renewal never smears across the week;
 *  - a date without a time lasts the whole day, and a timed bill uses its saved local time;
 *  - skipped nights are removed and everything is recalculated over the nights that remain;
 *  - with no eligible night left the full remainder moves to the next scheduled night and is flagged urgent;
 *  - a night's target is its due shares plus the gas/food allowance left for that shift;
 *  - reserved (set-aside) money reduces the remaining target without touching real balances,
 *    and stops counting at all when set-aside is turned off in Settings;
 *  - a week runs from the driver's payout day to the day before it;
 *  - if the last pay week finished short, the part no unpaid bill is already waiting for is carried
 *    into this week and spread over the nights that are left, instead of vanishing from the count.
 */
object TargetEngine {
    const val LABEL_HORIZON_DAYS = 120

    const val CARRY_ID = "carry-over"
    val CARRY_NAME: String
        get() = DomainText.t("Last week's gap", "Faltante de la semana pasada")
    /** Carry-over only applies to a week that was actually driven, not to an empty install. */
    private const val MIN_CARRY_NIGHTS = 2

    /** How many nights ahead the nightly target funds. A week: anything further out waits. */
    const val SOON_DAYS = 7

    /**
     * [today] is the active budget date. [actualNow] is the actual local wall-clock moment used for
     * bill deadlines, so a previous budget date is never paired with a post-midnight clock time.
     * The default stays date-controlled for deterministic domain callers; live callers pass the
     * moment they already used to resolve their budget date.
     */
    fun compute(
        state: AppState,
        today: LocalDate = LocalDate.now(),
        now: LocalTime = LocalTime.now(),
        /** Actual wall-clock moment, distinct from [today] when the cutoff keeps last night's plan open. */
        actualNow: java.time.LocalDateTime = java.time.LocalDateTime.of(today, now),
        /** Supply the real instant on live screens to distinguish the repeated fall-back hour. */
        actualNowMillis: Long? = null,
        zone: ZoneId = ZoneId.systemDefault(),
    ): TargetResult = computeInternal(
        state, today, withCarry = true, now = now, actualNow = actualNow,
        actualNowMillis = actualNowMillis, zone = zone,
    )

    /**
     * Computes the next target after an earlier night has already consumed its allocated share of
     * the available money. The document remains untouched; this only changes the starting amount
     * used by the same target and rollover rules.
     */
    internal fun computeContinuation(
        state: AppState,
        today: LocalDate,
        availableCents: Long,
        now: LocalTime = LocalTime.now(),
        actualNow: java.time.LocalDateTime = java.time.LocalDateTime.of(today, now),
        actualNowMillis: Long? = null,
        zone: ZoneId = ZoneId.systemDefault(),
    ): TargetResult = computeInternal(
        state,
        today,
        withCarry = true,
        now = now,
        actualNow = actualNow,
        actualNowMillis = actualNowMillis,
        zone = zone,
        startingAvailableCents = availableCents.coerceAtLeast(0L),
    )

    private fun computeInternal(
        state: AppState,
        today: LocalDate,
        withCarry: Boolean,
        now: LocalTime,
        actualNow: java.time.LocalDateTime = java.time.LocalDateTime.of(today, now),
        startingAvailableCents: Long? = null,
        actualNowMillis: Long? = null,
        zone: ZoneId = ZoneId.systemDefault(),
    ): TargetResult {
        val drivingDays = state.settings.drivingDays
        val skipped = state.skipped
        // A caller may ask for a historical night's target while using Tonight's default wall
        // clock. Keep that calculation on the requested date; live budget dates can differ from
        // the local calendar date by one day while an overnight cutoff is still open.
        val daysBetweenPlanAndClock = java.time.temporal.ChronoUnit.DAYS.between(
            today,
            actualNow.toLocalDate(),
        )
        val effectiveNow = if (daysBetweenPlanAndClock > 1L) {
            java.time.LocalDateTime.of(today, actualNow.toLocalTime())
        } else {
            actualNow
        }
        val nowMillis = if (daysBetweenPlanAndClock > 1L) {
            effectiveNow.atZone(zone).toInstant().toEpochMilli()
        } else {
            actualNowMillis ?: effectiveNow.atZone(zone).toInstant().toEpochMilli()
        }

        val shares = mutableMapOf<LocalDate, MutableList<FundedShare>>()
        val pressures = mutableListOf<ItemPressure>()

        fun addShare(date: LocalDate, item: BudgetItem, cents: Long, due: LocalDate? = item.due) {
            if (cents <= 0L) return
            val rows = shares.getOrPut(date) { mutableListOf() }
            val index = rows.indexOfFirst { it.itemId == item.id && it.dueDate == due }
            if (index < 0) rows += FundedShare(item.id, item.name, cents, due, item.dueClock)
            else rows[index] = rows[index].copy(
                cents = rows[index].cents + cents,
                originalCents = rows[index].originalCents + cents,
            )
        }

        /**
         * One night's shares in the order the money should serve them: the payment that leaves first
         * is the first line, whatever its size. Two payments on the same day are ordered by time, and
         * a share with no date (a goal, last week's carry) sits last because nothing about it is
         * due.
         */
        fun byUrgency(rows: List<FundedShare>): List<FundedShare> = rows.sortedWith(
            compareBy(
                { it.dueDate ?: LocalDate.MAX },
                { it.dueTime ?: LocalTime.MAX },
                { -it.originalCents },
                { it.itemId },
            ),
        )

        /**
         * The night's covered money laid onto its shares in that order, so the earliest bill is the
         * one the balance has actually paid for. Without this the night could only say "$299.37 of
         * $434.37 covered" and leave the driver to guess which bill had been paid.
         */
        fun cover(rows: List<FundedShare>, coveredCents: Long): List<FundedShare> {
            var left = coveredCents
            return byUrgency(rows).map { share ->
                val take = minOf(left, share.cents)
                left -= take
                share.copy(coveredCents = take)
            }
        }

        val windowEnd = today.plusDays(SOON_DAYS.toLong() - 1)
        val cutoff = today.plusDays(SOON_DAYS.toLong())

        /**
         * Usual driving nights before [until] that a skip or a planned night off has removed. A bill
         * spread over fewer nights than the driver can see is only ever right for one reason, and
         * this is it — so it is named beside the nights that do carry the payment.
         */
        fun droppedNights(from: LocalDate, until: LocalDate): List<LocalDate> {
            val out = mutableListOf<LocalDate>()
            var cursor = from
            while (cursor.isBefore(until)) {
                if (cursor.dayOfWeek in drivingDays && !Schedule.isNight(state, cursor)) out += cursor
                cursor = cursor.plusDays(1)
            }
            return out
        }

        fun nextNightEndingAfter(from: LocalDate): LocalDate? {
            var cursor = from
            repeat(LABEL_HORIZON_DAYS * 3) {
                if (Schedule.isNight(state, cursor) &&
                    (cursor == today || ShiftSchedule.nightEndAtMillis(cursor, state.settings, zone) > nowMillis)
                ) return cursor
                cursor = cursor.plusDays(1)
            }
            return null
        }
        val weekStart = Dates.payWeekStart(today, state.settings.payoutDay)
        val weekEnd = weekStart.plusDays(6)

        val activeRenewals = mutableMapOf<String, List<Pair<BillOccurrence, BillPhase>>>()
        val calendarDate = java.time.Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        for (item in state.items) {
            // A closed bill is settled and a paused one is held back on purpose: neither may put a
            // share on a night while it is out of the picture.
            if (item.closed || item.paused) continue
            val remaining = state.remainingFor(item)
            val status = item.statusAt(nowMillis, state.settings.setAsideEnabled, zone)
            if (status.phase in setOf(BillPhase.OVERDUE, BillPhase.GRACE) && item.recurrence != Recurrence.ONE_TIME) {
                // Daily targets already include future driving nights. Only add earlier
                // installments through the active budget date to avoid charging those nights twice.
                val through = if (item.recurrence == Recurrence.DAILY) today else maxOf(
                    calendarDate, today.plusDays(SOON_DAYS.toLong()),
                )
                activeRenewals[item.id] = BillOccurrences.activeRenewals(item, nowMillis, zone, through).toList()
            }
            // After a normal payment, the next cycle starts tomorrow. A late payment must
            // preserve funding already assigned to the next cycle.
            val due = item.due
            val paidOn = item.lastPaidDate?.let { Dates.parse(it) }
            // Paying an old installment today must not postpone the next installment's
            // funding when that next date is already inside the current cycle.
            val catchingUp = paidOn?.let { Dates.advance(it, item.recurrence) }
                ?.let { next -> due != null && due.isBefore(next) } == true
            val firstNight = if (catchingUp) today else
                paidOn?.plusDays(1)?.takeIf { it.isAfter(today) } ?: today
            if (remaining <= 0L && (item.recurrence != Recurrence.DAILY || item.due == null)) {
                pressures += ItemPressure(item, 0L, 0, 0L, false, null)
                continue
            }
            // The grace period moves the last night that can fund the bill. It never moves the due
            // date the driver (and the payment) sees.
            val payBy = due?.plusDays(item.graceDays.coerceAtLeast(0).toLong())
            val payByAt = payBy?.atTime(item.dueClock ?: LocalTime.MAX)
            if (payBy == null || payByAt == null) {
                // Nothing is waiting on a date, so this is never late and never urgent — but it is
                // still money the year has to earn. An undated bill used to sit in "still to earn"
                // forever because it put no share on any night. It now takes a share of every night
                // in the window, the same way a bill already past due does.
                val nights = Schedule.nightsBetween(state, firstNight, windowEnd.plusDays(1))
                if (nights.isEmpty()) {
                    val fallback = nextNightEndingAfter(firstNight)
                    if (fallback != null) addShare(fallback, item, remaining)
                    pressures += ItemPressure(item, remaining, 0, remaining, false, fallback)
                } else {
                    val share = split(remaining, nights)
                    share.forEach { (date, cents) -> addShare(date, item, cents) }
                    pressures += ItemPressure(
                        item = item,
                        remainingCents = remaining,
                        nightsBeforeDue = nights.size,
                        perNightCents = share.values.maxOrNull() ?: 0L,
                        urgent = false,
                        assignedDate = null,
                        fundingNights = nights,
                    )
                }
                continue
            }
            // Compare real instants even when the budget date is still the previous day.
            // Grace extends the funding deadline. Once it expires, the full remainder is due.
            val deadlineMillis = ShiftSchedule.localDateTimeAtMillis(
                payByAt.toLocalDate(), payByAt.toLocalTime(), zone,
            )
            val dueDate = requireNotNull(due)
            val late = status.phase == BillPhase.OVERDUE
            val inGrace = status.phase == BillPhase.GRACE
            if (late && (item.recurrence != Recurrence.DAILY || item.pinned != null)) {
                // An overdue payment is still owed in full. A future pin must not defer it.
                // The next occurrence can itself already be overdue on the day the previous
                // one was paid. It still belongs on the active night.
                val night = nextNightEndingAfter(today)
                if (night != null) addShare(night, item, remaining)
                pressures += ItemPressure(
                    item = item,
                    remainingCents = remaining,
                    nightsBeforeDue = if (night == null) 0 else 1,
                    perNightCents = remaining,
                    urgent = true,
                    assignedDate = night,
                    catchUp = true,
                    fundingNights = listOfNotNull(night),
                )
                continue
            }
            fun eligibleNights(from: LocalDate): List<LocalDate> = buildList {
                var night = from
                while (night.isBefore(payBy)) {
                    val endAt = ShiftSchedule.nightEndAtMillis(night, state.settings, zone)
                    // Keep the active budget date visible until its cutoff.
                    val isOpenBudgetNight = night == today || endAt > nowMillis
                    if (Schedule.isNight(state, night) && isOpenBudgetNight && endAt < deadlineMillis) {
                        add(night)
                    }
                    night = night.plusDays(1)
                }
            }
            val pinned = item.pinned
            if (pinned != null && !inGrace) {
                // A pinned bill is earned whole on one night, so a renewal never smears across the
                // week. A pin on a rest day rolls forward to the next planned night.
                // The one schedule rule decides what a night is, so a pin is never earned on a date
                // the driver planned off.
                val night = nextNightEndingAfter(maxOf(pinned, firstNight))
                if (night == null) {
                    pressures += ItemPressure(item, remaining, 0, remaining, true, null)
                } else {
                    addShare(night, item, remaining)
                    pressures += ItemPressure(
                        item = item,
                        remainingCents = remaining,
                        nightsBeforeDue = 1,
                        perNightCents = remaining,
                        urgent = pinned.isBefore(today),
                        assignedDate = night,
                        pinnedDate = night,
                    )
                }
                continue
            }
            if (dueDate.isAfter(cutoff) && !item.countNow) {
                // Start funding a week before the original due date. Grace extends the nights
                // available for funding once the bill enters the plan.
                pressures += ItemPressure(
                    item = item,
                    remainingCents = remaining,
                    nightsBeforeDue = 0,
                    perNightCents = 0L,
                    urgent = false,
                    assignedDate = null,
                    startsOn = dueDate.minusDays(SOON_DAYS.toLong()),
                )
                continue
            }

            if (item.recurrence == Recurrence.DAILY) {
                // Daily payments use one driving night each. Start on the last scheduled shift
                // before the first due date, so tomorrow's renewal can be funded tonight without
                // charging a new bill several nights before it starts.
                val lastNight = listOfNotNull(windowEnd, Repeat.endsOn(item)).minOrNull() ?: windowEnd
                val allowed = Repeat.remaining(item)?.let {
                    (it - activeRenewals[item.id].orEmpty().size).coerceAtLeast(1)
                }
                val firstChargeNight = if (dueDate.isAfter(today)) {
                    if (dueDate.isAfter(windowEnd.plusDays(1))) dueDate
                    else Schedule.nightsBetween(state, today, dueDate).lastOrNull() ?: dueDate
                } else today
                val nights = Schedule.nightsThrough(state, firstChargeNight, lastNight)
                // A count limit is a number of payments, and a daily bill makes one a night.
                val charged = allowed?.let { nights.take(it.coerceAtLeast(0)) } ?: nights
                if (inGrace) {
                    // Spread the unpaid occurrence over the grace nights left. Later daily
                    // renewals remain separate charges in the projected nightly totals.
                    val currentNights = eligibleNights(today).ifEmpty {
                        listOfNotNull(nextNightEndingAfter(today))
                    }
                    val amounts = charged.drop(1).associateWith { item.amountCents.coerceAtLeast(0L) }.toMutableMap()
                    split(remaining, currentNights).forEach { (night, cents) ->
                        amounts[night] = (amounts[night] ?: 0L) + cents
                    }
                    val funding = amounts.filterValues { it > 0L }.keys.sorted()
                    funding.forEach { night -> addShare(night, item, amounts.getValue(night)) }
                    pressures += ItemPressure(
                        item, remaining, funding.size, amounts.values.maxOrNull() ?: 0L, false, null,
                        inGrace = true, fundingNights = funding,
                    )
                } else if (charged.isEmpty()) {
                    val fallback = if (late) nextNightEndingAfter(today) else null
                    if (fallback != null) addShare(fallback, item, remaining)
                    pressures += ItemPressure(item, remaining, if (fallback == null) 0 else 1,
                        if (fallback == null) 0L else remaining, late, fallback, catchUp = late,
                        fundingNights = listOfNotNull(fallback))
                } else {
                    charged.forEachIndexed { index, night ->
                        // The payment due now may carry a one-off amount; the days after it do not.
                        addShare(night, item, if (index == 0) remaining else item.amountCents.coerceAtLeast(0L))
                    }
                    pressures += ItemPressure(
                        item = item,
                        remainingCents = remaining,
                        nightsBeforeDue = charged.size,
                        perNightCents = maxOf(remaining, item.amountCents),
                        urgent = late,
                        assignedDate = null,
                        catchUp = late,
                        inGrace = false,
                        fundingNights = charged,
                    )
                }
                continue
            }

            // The final deadline date is excluded; a shift must also finish before the deadline.
            val firstFundingNight = if (inGrace) today else firstNight
            val nights = eligibleNights(firstFundingNight)

            if (nights.isEmpty()) {
                val fallback = nextNightEndingAfter(firstFundingNight)
                if (fallback != null) addShare(fallback, item, remaining)
                // A bill due today stays visible on today's budget night if no earlier night is
                // left. If it would have to wait for a later date, it is urgent because the payment
                // deadline arrives before that shift can contribute.
                val dueToday = !late && fallback == payBy
                pressures += ItemPressure(item, remaining, 0, remaining, !dueToday, fallback, inGrace = inGrace)
            } else {
                val share = split(remaining, nights)
                share.forEach { (date, cents) -> addShare(date, item, cents) }
                pressures += ItemPressure(
                    item = item,
                    remainingCents = remaining,
                    nightsBeforeDue = nights.size,
                    perNightCents = share.values.maxOrNull() ?: 0L,
                    urgent = late,
                    assignedDate = null,
                    inGrace = inGrace,
                    fundingNights = nights,
                    droppedNights = droppedNights(firstNight, payByAt.toLocalDate()),
                )
            }
        }

        // A repeating bill can have several unpaid installments. Each expired deadline is
        // immediately due. An installment still in grace can use its own remaining nights.
        for (index in pressures.indices) {
            val pressure = pressures[index]
            val item = pressure.item
            val renewals = activeRenewals[item.id].orEmpty()
            if (renewals.isEmpty()) continue
            val extraNights = mutableSetOf<LocalDate>()
            var extraOverdue = 0L
            var extraTotal = 0L
            for ((occurrence, phase) in renewals) {
                val cents = occurrence.cents
                if (cents <= 0L) continue
                extraTotal += cents
                if (phase == BillPhase.OVERDUE) {
                    extraOverdue += cents
                    nextNightEndingAfter(today)?.let { night ->
                        addShare(night, item, cents, occurrence.date)
                        extraNights += night
                    }
                    continue
                }
                if (phase == BillPhase.UPCOMING && item.pinned != null) {
                    nextNightEndingAfter(maxOf(today, requireNotNull(item.pinned)))?.let { night ->
                        addShare(night, item, cents, occurrence.date)
                        extraNights += night
                    }
                    continue
                }
                val payBy = occurrence.date.plusDays(item.graceDays.coerceAtLeast(0).toLong())
                val deadline = ShiftSchedule.localDateTimeAtMillis(payBy, item.dueClock ?: LocalTime.MAX, zone)
                val nights = buildList {
                    var night = today
                    while (night.isBefore(payBy)) {
                        if (Schedule.isNight(state, night) &&
                            (night == today || ShiftSchedule.nightEndAtMillis(night, state.settings, zone) > nowMillis) &&
                            ShiftSchedule.nightEndAtMillis(night, state.settings, zone) < deadline
                        ) add(night)
                        night = night.plusDays(1)
                    }
                }.ifEmpty { listOfNotNull(nextNightEndingAfter(today)) }
                split(cents, nights).forEach { (night, share) ->
                    addShare(night, item, share, occurrence.date)
                    if (share > 0L) extraNights += night
                }
            }
            val funding = (pressure.fundingNights + extraNights).distinct().sorted()
            pressures[index] = pressure.copy(
                nightsBeforeDue = funding.size,
                perNightCents = funding.maxOfOrNull { night ->
                    shares[night].orEmpty().filter { it.itemId == item.id }.sumOf { it.cents }
                } ?: 0L,
                urgent = pressure.urgent || extraOverdue > 0L,
                catchUp = pressure.catchUp || extraOverdue > 0L,
                fundingNights = funding,
                additionalCents = extraTotal,
                additionalOverdueCents = extraOverdue,
                additionalInstallments = renewals.size,
            )
        }

        // Pull the unfunded share into the next eligible night without creating a second bill.
        // Re-split what is left over the same dates. Daily bills and pinned bills are already
        // assigned by occurrence/date: show the overlap, but don't take money from a later charge.
        if (withCarry) {
            val destination = Schedule.nextNight(state, today)
            if (destination != null) {
                val gaps = NightRollover.forNextNight(state, today)
                val destinationKey = Dates.key(destination)
                val shift = state.shifts.firstOrNull { it.date == destinationKey && !it.costOnly }
                val earnedOnDestination = ((shift?.availableEarningsCents(state) ?: 0L) -
                    state.spentGasOn(destinationKey) - (shift?.foodCents ?: 0L) - (shift?.otherCents ?: 0L))
                // Older snapshots lack an opening balance. Remove this night's net earnings
                // from the available cash when using their original allocation rule.
                var unassigned = ((startingAvailableCents ?: state.unassigned()) - earnedOnDestination)
                    .coerceAtLeast(0L)
                // This is the money available at the start of the destination night. Its own
                // earnings must cover the plan without changing the shares that plan assigned.
                var openingBalance = gaps.values.firstNotNullOfOrNull { it.availableAfterNightCents }
                    ?.minus(gaps.values.sumOf { it.fundedSinceCents })?.coerceAtLeast(0L)
                byUrgency(shares[destination].orEmpty()).forEach { current ->
                    val itemId = current.itemId
                    val gap = gaps[itemId]
                    if (gap == null) {
                        unassigned -= minOf(current.cents, unassigned)
                        openingBalance = openingBalance?.let { (it - current.cents).coerceAtLeast(0L) }
                        return@forEach
                    }
                    val pressureIndex = pressures.indexOfFirst { it.item.id == itemId }
                    if (pressureIndex < 0) return@forEach
                    val pressure = pressures[pressureIndex]
                    if (pressure.inGrace || pressure.additionalCents > 0L) {
                        // Grace and multiple installments already have separate dated allocations.
                        unassigned -= minOf(current.cents, unassigned)
                        openingBalance = openingBalance?.let { (it - current.cents).coerceAtLeast(0L) }
                        return@forEach
                    }
                    val applicable = minOf(gap.cents, pressure.remainingCents)
                    val savedAllocation = gap.nextDate == destinationKey &&
                        gap.targetGrossCents != null && gap.nextTargetCents != null &&
                        gap.nextUncoveredCents != null && openingBalance != null
                    if (applicable <= 0L && !savedAllocation) {
                        unassigned -= minOf(current.cents, unassigned)
                        openingBalance = openingBalance?.let { (it - current.cents).coerceAtLeast(0L) }
                        return@forEach
                    }
                    if (pressure.item.recurrence == Recurrence.DAILY || pressure.pinnedDate != null) {
                        val onNight = shares.getValue(destination)
                        onNight[onNight.indexOf(current)] = current.copy(rolledCents = minOf(applicable, current.cents))
                        unassigned -= minOf(current.cents, unassigned)
                        openingBalance = openingBalance?.let { (it - current.cents).coerceAtLeast(0L) }
                    } else {
                        val dates = shares.keys.filter { date -> shares[date]?.any { it.itemId == itemId } == true }
                            .sorted()
                        val sum = dates.sumOf { date ->
                            shares.getValue(date).first { it.itemId == itemId }.cents
                        }
                        val rolled = minOf(applicable, sum)
                        // Preserve the two gross shares recorded before the prior shift. New
                        // earnings cover that allocation through the balance calculation below.
                        // Using today's balance to grow the share would cancel out those earnings.
                        val gross = if (savedAllocation) {
                            val cap = (gap.targetGrossCents + gap.nextTargetCents - gap.fundedSinceCents)
                                .coerceAtLeast(0L)
                            minOf(cap, gap.nextUncoveredCents + rolled + minOf(openingBalance, sum))
                        } else {
                            // Older saved snapshots lack gross shares. Retain their original rule.
                            val freshUncovered = (current.cents - unassigned).coerceAtLeast(0L)
                            val baseline = gap.nextUncoveredCents?.takeIf { gap.nextDate == destinationKey }
                                ?: freshUncovered
                            baseline + rolled + minOf(unassigned, sum)
                        }
                        val first = maxOf(current.cents, minOf(sum, gross))
                        unassigned -= minOf(first, unassigned)
                        openingBalance = openingBalance?.let { (it - first).coerceAtLeast(0L) }
                        val rest = split(sum - first, dates.filter { it != destination })
                        dates.forEach { date ->
                            val list = shares.getValue(date)
                            val index = list.indexOfFirst { it.itemId == itemId }
                            val cents = if (date == destination) first else rest[date] ?: 0L
                            if (cents == 0L) list.removeAt(index)
                            else list[index] = list[index].copy(
                                cents = cents,
                                rolledCents = if (date == destination) rolled else 0L,
                            )
                        }
                        if (pressure.fundingNights.isNotEmpty()) {
                            val stillFunding = dates.filter { it == destination || (rest[it] ?: 0L) > 0L }
                            pressures[pressureIndex] = pressure.copy(
                                nightsBeforeDue = stillFunding.size,
                                perNightCents = maxOf(first, rest.values.maxOrNull() ?: 0L),
                                fundingNights = stillFunding,
                            )
                        }
                    }
                }
            }
        }

        // A goal the driver chose to count is spread over the nights before its date and lands in the
        // same shares map as a bill, so everything downstream (the night's total, the week summary,
        // the cover line) reads it without a second set of arithmetic. Its shares are kept apart by
        // id so the night can still say how much of the number is a bill and how much is a want.
        val goalIds = mutableSetOf<String>()
        for (goal in state.goals) {
            if (!goal.countInTarget || goal.closed) continue
            val due = goal.due ?: continue
            val progress = Goals.progress(goal, state, today)
            if (progress.remainingCents <= 0L) continue
            val nights = Schedule.nightsBetween(state, today, due)
            if (nights.isEmpty()) continue
            goalIds += goal.id
            split(progress.remainingCents, nights).forEach { (date, cents) ->
                if (cents > 0L) {
                    shares.getOrPut(date) { mutableListOf() } +=
                        FundedShare(goal.id, goal.name, cents, due)
                }
            }
        }

        // A short last week carries into this one. The inner run is carry-free, so it cannot recurse.
        var carriedCents = 0L
        if (withCarry) {
            val gap = previousWeekGap(state, weekStart, zone)
            if (gap > 0L) {
                val nights = Schedule.nightsThrough(state, today, weekEnd)
                if (nights.isNotEmpty()) {
                    split(gap, nights).forEach { (date, cents) ->
                        if (cents > 0L) {
                            shares.getOrPut(date) { mutableListOf() } +=
                                FundedShare(CARRY_ID, CARRY_NAME, cents)
                        }
                    }
                    carriedCents = gap
                }
            }
        }

        fun allowanceFor(date: LocalDate): Long {
            if (!Schedule.isNight(state, date)) return 0L
            val key = Dates.key(date)
            val gasLeft = (state.settings.gasAllowanceCents - state.spentGasOn(key)).coerceAtLeast(0L)
            val foodLeft = (state.settings.foodAllowanceCents - state.spentFoodOn(key)).coerceAtLeast(0L)
            return gasLeft + foodLeft
        }

        fun dueFor(date: LocalDate): Long = shares[date]?.sumOf { it.cents } ?: 0L

        var available = startingAvailableCents ?: state.unassigned()
        val lastShare = shares.keys.maxOrNull()
        var end = maxOf(today.plusDays(6), Schedule.nextNight(state, today.plusDays(1)) ?: today)
        if (lastShare != null && lastShare.isAfter(end)) end = lastShare
        val horizonEnd = today.plusDays(LABEL_HORIZON_DAYS.toLong())
        if (end.isAfter(horizonEnd)) end = horizonEnd

        val nights = mutableListOf<NightPlan>()
        var cursor = today
        while (!cursor.isAfter(end)) {
            val scheduled = cursor.dayOfWeek in drivingDays
            val isSkipped = Dates.key(cursor) in skipped
            val drivenAnyway = Dates.key(cursor) in state.drivenAnyway
            val off = Dates.key(cursor) in state.timeOff
            // The one schedule rule, so a skip still wins over a date the driver added.
            val live = Schedule.isNight(state, cursor)
            val rows = shares[cursor] ?: emptyList()
            val goalCents = rows.filter { it.itemId in goalIds }.sumOf { it.cents }
            val dueCents = rows.sumOf { it.cents } - goalCents
            val allowance = if (live) allowanceFor(cursor) else 0L
            val need = dueCents + goalCents + allowance
            val covered = if (live) minOf(need, available) else 0L
            available -= covered
            val funded = cover(rows, covered)
            nights += NightPlan(
                date = cursor,
                isScheduled = scheduled,
                isSkipped = isSkipped,
                isOff = off,
                dueCents = dueCents,
                allowanceCents = allowance,
                coveredCents = covered,
                funded = funded,
                goalCents = goalCents,
                drivenAnyway = drivenAnyway,
            )
            cursor = cursor.plusDays(1)
        }

        val week = nights.take(7)
        var nextShift = week.firstOrNull { it.isNight }

        if (nextShift == null) {
            val far = Schedule.nextNight(state, today)
            if (far != null) {
                // The allocation loop may already have covered this night beyond the visible
                // week. Reusing it prevents consuming the same available balance a second time.
                val allocated = nights.firstOrNull { it.date == far }
                if (allocated != null) {
                    nextShift = allocated
                } else {
                    val rows = shares[far] ?: emptyList()
                    val goalCents = rows.filter { it.itemId in goalIds }.sumOf { it.cents }
                    val dueCents = rows.sumOf { it.cents } - goalCents
                    val allowance = allowanceFor(far)
                    val need = dueCents + goalCents + allowance
                    val covered = minOf(need, available)
                    val funded = cover(rows, covered)
                    nextShift = NightPlan(
                        date = far,
                        isScheduled = far.dayOfWeek in drivingDays,
                        isSkipped = false,
                        dueCents = dueCents,
                        allowanceCents = allowance,
                        coveredCents = covered,
                        funded = funded,
                        goalCents = goalCents,
                        drivenAnyway = Dates.key(far) in state.drivenAnyway,
                    )
                }
            }
        }

        val riskItems = pressures.filter { it.urgent }
        val laterItems = pressures.filter { it.startsOn != null }
        val atRisk = riskItems.isNotEmpty() ||
            (nextShift == null && pressures.any { it.remainingCents > 0L && it.item.due != null })

        val weekPlans = mutableListOf<NightPlan>()
        var weekCursor = weekStart
        while (!weekCursor.isAfter(weekEnd)) {
            val existing = nights.firstOrNull { it.date == weekCursor }
            weekPlans += existing ?: NightPlan(
                date = weekCursor,
                isScheduled = weekCursor.dayOfWeek in drivingDays,
                isSkipped = Dates.key(weekCursor) in skipped,
                isOff = Dates.key(weekCursor) in state.timeOff,
                dueCents = 0L,
                allowanceCents = 0L,
                coveredCents = 0L,
                drivenAnyway = Dates.key(weekCursor) in state.drivenAnyway,
            )
            weekCursor = weekCursor.plusDays(1)
        }
        val liveThisWeek = weekPlans.filter { it.isNight && !it.date.isBefore(today) }
        val weekShifts = state.shifts.filter { shift ->
            val date = Dates.parse(shift.date)
            date != null && !date.isBefore(weekStart) && !date.isAfter(weekEnd)
        }
        val lastWeekEarned = state.shifts.filter { shift ->
            val date = Dates.parse(shift.date)
            date != null && !date.isBefore(weekStart.minusDays(7)) && !date.isAfter(weekStart.minusDays(1))
        }.sumOf { it.earningsCents }

        val weekSummary = WeekSummary(
            start = weekStart,
            end = weekEnd,
            nightsLeft = liveThisWeek.size,
            targetCents = liveThisWeek.sumOf { it.totalCents },
            allowanceCents = liveThisWeek.sumOf { it.allowanceCents },
            dueCents = liveThisWeek.sumOf { it.dueCents },
            earnedCents = weekShifts.sumOf { it.earningsCents },
            // Gas is counted once per day: a pump receipt replaces a rough gas figure typed into the
            // same night's shift, instead of the two being added together.
            spentCents = weekShifts.sumOf { it.foodCents + it.otherCents } +
                state.spentGasBetween(weekStart, weekEnd) +
                // Miles past a rental's allowance are a real bill for the week, so the week's net is
                // not allowed to look better than the invoice will.
                Vehicle.rentalOverageCents(state, weekStart, weekEnd),
            lastWeekEarnedCents = lastWeekEarned,
            carriedCents = carriedCents,
            goalCents = liveThisWeek.sumOf { it.goalCents },
        )

        // What the plan and the hero call "the week" rolls with the driver: the seven nights in
        // front of them, not the pay cycle. A pay week that ended on a Sunday told a driver sitting
        // on the Sunday night that there were no nights left in the week, while six nights were
        // listed underneath it and a bill due on Tuesday was waiting on the Monday. Money already
        // earned and spent since the payout still belongs to the pay week in [weekSummary]; the
        // planning week no longer stops at its boundary.
        val rollingEnd = today.plusDays(6)
        val rollingNights = nights.filter { it.isNight && !it.date.isBefore(today) && !it.date.isAfter(rollingEnd) }
        val rollingShifts = state.shifts.filter { shift ->
            val date = Dates.parse(shift.date)
            date != null && !date.isBefore(today) && !date.isAfter(rollingEnd)
        }
        val nextSeven = WeekSummary(
            start = today,
            end = rollingEnd,
            nightsLeft = rollingNights.size,
            targetCents = rollingNights.sumOf { it.totalCents },
            allowanceCents = rollingNights.sumOf { it.allowanceCents },
            dueCents = rollingNights.sumOf { it.dueCents },
            earnedCents = rollingShifts.sumOf { it.earningsCents },
            spentCents = rollingShifts.sumOf { it.foodCents + it.otherCents } +
                state.spentGasBetween(today, rollingEnd) +
                Vehicle.rentalOverageCents(state, today, rollingEnd),
            lastWeekEarnedCents = lastWeekEarned,
            carriedCents = carriedCents,
            goalCents = rollingNights.sumOf { it.goalCents },
            cashShortfallCents = rollingNights.sumOf { it.shortfallCents },
        )

        return TargetResult(
            today = today,
            nextShift = nextShift,
            week = week,
            items = pressures,
            dueTotalCents = nextShift?.dueCents ?: 0L,
            allowanceCents = nextShift?.allowanceCents ?: 0L,
            totalCents = nextShift?.totalCents ?: 0L,
            coveredCents = nextShift?.coveredCents ?: 0L,
            unassignedCents = state.unassigned(),
            atRisk = atRisk,
            riskItems = riskItems,
            weekSummary = weekSummary,
            windowEnd = windowEnd,
            laterItems = laterItems,
            laterCents = laterItems.sumOf { it.remainingCents },
            nextSeven = nextSeven,
            plannedNights = nights,
        )
    }

    /**
     * What last week finished short by, less the bills from it that are still unpaid. Those bills
     * are already caught up by their own due date, so subtracting them stops the same money being
     * counted twice. A week with fewer than two paid nights is treated as an empty install.
     */
    private fun previousWeekGap(state: AppState, weekStart: LocalDate, zone: ZoneId): Long {
        val lastStart = weekStart.minusWeeks(1)
        val lastEnd = lastStart.plusDays(6)
        if (state.shifts.any { shift ->
                !shift.costOnly && shift.date in state.nightTargets &&
                    Dates.parse(shift.date)?.let { !it.isBefore(lastStart) && !it.isAfter(lastEnd) } == true
            }
        ) return 0L
        // A week planned off entirely has no night that could have been missed, so nothing carries out
        // of it. One day off in a bad week is still a bad week, and its gap still carries.
        if ((0L..6L).all { Dates.key(lastStart.plusDays(it)) in state.timeOff }) return 0L
        val nightsWorked = state.shifts.count { shift ->
            val date = Dates.parse(shift.date)
            date != null && shift.earningsCents > 0L &&
                !date.isBefore(lastStart) && !date.isAfter(lastEnd)
        }
        if (nightsWorked < MIN_CARRY_NIGHTS) return 0L

        // That week has fully elapsed, so its due times are read at the end of its first day.
        val lastWeek = computeInternal(state, lastStart, withCarry = false, now = LocalTime.MAX, zone = zone).weekSummary
        val gap = (lastWeek.targetCents - lastWeek.netCents).coerceAtLeast(0L)
        if (gap <= 0L) return 0L

        val stillOwed = state.items
            .filter { !it.closed }
            .filter { item -> item.graceUntil?.let { !it.isAfter(lastEnd) } ?: false }
            .sumOf { state.remainingFor(it) }
        return (gap - stillOwed).coerceAtLeast(0L)
    }

    /**
     * Spreads [remainingCents] over [nights] with the extra cents on the nights furthest out, so the
     * first night is never the heaviest one. Exposed for unit tests and for the UI's "per night" line.
     */
    fun split(remainingCents: Long, nights: List<LocalDate>): Map<LocalDate, Long> {
        if (nights.isEmpty() || remainingCents <= 0L) return emptyMap()
        val base = remainingCents / nights.size
        val remainder = (remainingCents % nights.size).toInt()
        return nights.mapIndexed { index, date ->
            val extra = remainder > 0 && index >= nights.size - remainder
            date to base + if (extra) 1L else 0L
        }.toMap()
    }
}
