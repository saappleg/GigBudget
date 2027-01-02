package com.steven.nightlybudget.domain

import java.time.LocalDate

/**
 * Tonight's number, computed once.
 *
 * The home hero and live notification use [Tonight.display] to move forward after a night is covered;
 * date-specific workflows use [Tonight.of]. Both paths share this calculation and TargetEngine, so
 * a disagreement is a test failure rather than a screenshot.
 *
 * Only money that is still there is ever counted. The Uber and Lyft figures are account balances,
 * not the night's gross takings, and "in hand" is the sum of all four accounts: a fare raises them,
 * a bill payment or a fill-up lowers them. A logged fare is already in the balances, so it is never
 * subtracted twice.
 */
data class TonightNumber(
    val date: LocalDate,
    val plan: NightPlan?,
    /** What the night asks for in total: bills due plus the gas and food allowance. */
    val targetCents: Long,
    /** How much of that the money already on hand covers. */
    val coveredCents: Long,
    /** The one figure every surface prints: [targetCents] minus [coveredCents]. */
    val remainingCents: Long,
    /** Earnings logged for this date, which is what the pace strip compares with the clock. */
    val earnedCents: Long,
    val inHandCents: Long,
    /** Earned and in a platform balance, but not paid out yet. 0 unless pending money is on. */
    val pendingCents: Long,
    val perHourCents: Long,
    val shiftMinutes: Int,
    /**
     * Minutes worked on the running clock, breaks already removed. 0 when no shift is running, which
     * is how a night that has not started reads.
     */
    val workedMinutes: Int = 0,
    val onBreak: Boolean,
    /** The two platform balances, which the notification prints under the title. */
    val uberCents: Long = 0L,
    val lyftCents: Long = 0L,
    /**
     * The gig balances the driver still works, in the app's own order. The shade prints this instead
     * of a fixed Uber/Lyft pair, so an app switched off in Settings never appears there. Empty falls
     * back to the two named fields, which is how every caller before this field read.
     */
    val platformBalances: Map<Account, Long> = emptyMap(),
    /** Bills held outside the selected target's funding window, for the home explanation. */
    val laterCents: Long = 0L,
    val laterItemCount: Int = 0,
    val windowEnd: LocalDate? = null,
) {
    /** The whole shift as planned. */
    val hoursLabel: String get() = "${shiftMinutes / 60}h"

    /** True once the clock has run: the per-hour figure is about what is left, not the whole shift. */
    val running: Boolean get() = workedMinutes > 0

    /** Minutes left before the planned shift ends, 0 once it has. */
    val leftMinutes: Int get() = (shiftMinutes - workedMinutes).coerceAtLeast(0)

    /** The time the per-hour figure divides, named for the reader. */
    val leftLabel: String
        get() = when {
            !running -> hoursLabel
            leftMinutes >= 60 -> DomainText.t("${leftMinutes / 60}h left", "quedan ${leftMinutes / 60} h")
            leftMinutes > 0 -> DomainText.t("${leftMinutes}m left", "quedan ${leftMinutes} min")
            else -> DomainText.t("past the planned $hoursLabel", "pasó el turno previsto de $hoursLabel")
        }
    val isNight: Boolean get() = plan?.isNight == true
    val covered: Boolean get() = targetCents > 0L && remainingCents == 0L
    /** The date whose target this number describes; earnings remain attached to [date]. */
    val targetDate: LocalDate get() = plan?.date ?: date

    private val targetDateLabel: String
        get() = when {
            targetDate == date -> DomainText.t("Tonight", "Esta noche")
            targetDate == date.plusDays(1) -> DomainText.t("Tomorrow night", "Mañana por la noche")
            else -> Dates.short(targetDate)
        }

    private val targetDatePhrase: String
        get() = when {
            targetDate == date -> DomainText.t("tonight", "esta noche")
            targetDate == date.plusDays(1) -> DomainText.t("tomorrow night", "mañana por la noche")
            else -> if (DomainText.isSpanish) "el ${Dates.short(targetDate)}" else Dates.short(targetDate)
        }

    /** The notification's headline, word for word. */
    val title: String
        get() = if (DomainText.isSpanish) {
            when {
                targetCents <= 0L -> "No hay nada que pagar para $targetDatePhrase"
                remainingCents <= 0L -> "Meta cubierta para $targetDatePhrase"
                targetDate == date -> "Faltan ${Money.format(remainingCents)} para esta noche"
                else -> "Faltan ${Money.format(remainingCents)} para $targetDatePhrase"
            }
        } else {
            when {
                targetCents <= 0L -> "Nothing due $targetDatePhrase"
                remainingCents <= 0L -> "$targetDateLabel is covered"
                targetDate == date -> "${Money.format(remainingCents)} to go tonight"
                else -> "${Money.format(remainingCents)} to go for $targetDatePhrase"
            }
        }

    /** The line under it, with the hourly rate and the money already on hand. */
    val detail: String
        get() {
            val line = if (DomainText.isSpanish) {
                when {
                    targetDate != date && targetCents > 0L ->
                        "${Money.format(coveredCents)} de ${Money.format(targetCents)} cubiertos para " +
                            "$targetDatePhrase · ${Money.format(earnedCents)} ganados esta noche · " +
                            "${Money.format(inHandCents)} disponible"
                    targetCents <= 0L ->
                        "No hay facturas para $targetDatePhrase · ${Money.format(inHandCents)} disponible"
                    remainingCents <= 0L ->
                        "Meta de ${Money.format(targetCents)} cubierta · ${Money.format(inHandCents)} disponible"
                    else -> {
                        val rate = when {
                            !running -> "${Money.format(perHourCents)}/hora por $hoursLabel"
                            leftMinutes > 0 -> "${Money.format(perHourCents)}/hora · $leftLabel"
                            else -> "pasó el turno previsto de $hoursLabel"
                        }
                        "$rate · ${Money.format(inHandCents)} disponible"
                    }
                }
            } else {
                when {
                    targetDate != date && targetCents > 0L ->
                        "${Money.format(coveredCents)} of ${Money.format(targetCents)} covered for " +
                            "$targetDatePhrase · ${Money.format(earnedCents)} earned tonight · " +
                            "${Money.format(inHandCents)} in hand"
                    targetCents <= 0L ->
                        "No bills land $targetDatePhrase · ${Money.format(inHandCents)} in hand"
                    remainingCents <= 0L ->
                        "${Money.format(targetCents)} target covered · ${Money.format(inHandCents)} in hand"
                    else -> {
                        // The rate is for the time actually left: an hour into a twelve-hour night it
                        // is what the remaining eleven hours need, not another whole shift. Said in
                        // the fewest words that still carry both figures: the live update card is one
                        // narrow line, and "in the 11h left" pushed the last figure onto a second one.
                        val rate = when {
                            !running -> "${Money.format(perHourCents)}/hr over $hoursLabel"
                            leftMinutes > 0 -> "${Money.format(perHourCents)}/hr · $leftLabel"
                            else -> "past the planned $hoursLabel"
                        }
                        "$rate · ${Money.format(inHandCents)} in hand"
                    }
                }
            }
            return if (onBreak) DomainText.t("$line · on break", "$line · en descanso") else line
        }

    val split: String
        get() {
            if (platformBalances.isEmpty()) {
                return "Uber ${Money.format(uberCents)} · Lyft ${Money.format(lyftCents)}"
            }
            val ordered = platformBalances.entries.map { (platform, cents) -> platform to cents }
            // An app with nothing in it is left out; when they are all empty the first app still
            // gets its zero printed, so the line never becomes blank.
            val shown = ordered.filter { it.second != 0L }.ifEmpty { ordered.take(1) }
            return shown.joinToString(" · ") { (platform, cents) ->
                "${platform.label} ${Money.format(cents)}"
            }
        }

    /**
     * The Quick Settings line: the same fact as [title], shortened for a tile. Kept here so the tile
     * cannot drift from the shade and the hero.
     */
    val tileLabel: String
        get() = when {
            targetCents <= 0L -> DomainText.t("Nothing due", "Nada vence")
            remainingCents <= 0L -> DomainText.t("Covered", "Cubierto")
            else -> DomainText.t("${Money.format(remainingCents)} to go", "Faltan ${Money.format(remainingCents)}")
        }

    /**
     * The status-chip figure of a live update: the same fact as [title], cut to what a chip can
     * hold. Android prints a chip's whole text only under seven characters, so the cents a chip
     * cannot show are dropped ("$84", "$1.3k") and the sentence with the exact figure stays in
     * the card — a chip that read "$1,250.0" would be cut to "$1,25" and mean nothing.
     */
    val chipLabel: String
        get() = when {
            targetCents <= 0L -> DomainText.t("None", "Nada")
            remainingCents <= 0L -> DomainText.t("Covered", "Cubierto")
            else -> Money.compact(remainingCents)
        }

    /**
     * How much of the night is already covered, in whole percent, or null when nothing is due. The
     * card draws this as a progress bar, so a glance in the cradle reads a distance instead of a
     * sentence.
     */
    val coveredPercent: Int?
        get() = if (targetCents <= 0L) {
            null
        } else {
            ((coveredCents.coerceIn(0L, targetCents) * 100) / targetCents).toInt()
        }
}

object Tonight {
    /**
     * Reads the document and answers the one question every surface asks. Pure, so the same numbers
     * can be asserted in a test instead of read off a phone.
     */
    fun of(
        state: AppState,
        date: LocalDate = LocalDate.now(),
        onBreak: Boolean = false,
        /** The moment being read. Pinned in tests, so a shift's hour is not the wall's. */
        now: Long = System.currentTimeMillis(),
    ): TonightNumber {
        return calculate(state, date, onBreak, now, advanceAfterCoveredNight = false)
    }

    /**
     * The main hero and ongoing notification move on to the next scheduled night after this one is
     * fully covered. TargetEngine has already allocated balances in date order, so the next plan's
     * covered amount is only the money left after tonight; it must not be added to tonight's target.
     * Shift earnings and the running clock still describe [date].
     */
    fun display(
        state: AppState,
        date: LocalDate = LocalDate.now(),
        onBreak: Boolean = false,
        now: Long = System.currentTimeMillis(),
        calculatedTarget: TargetResult? = null,
    ): TonightNumber = calculate(
        state,
        date,
        onBreak,
        now,
        advanceAfterCoveredNight = true,
        precomputedTarget = calculatedTarget,
    )

    private fun calculate(
        state: AppState,
        date: LocalDate,
        onBreak: Boolean,
        now: Long,
        advanceAfterCoveredNight: Boolean,
        precomputedTarget: TargetResult? = null,
    ): TonightNumber {
        val actualNow = java.time.Instant.ofEpochMilli(now)
            .atZone(java.time.ZoneId.systemDefault())
            .toLocalDateTime()
        val target = precomputedTarget?.takeIf { it.today == date } ?: TargetEngine.compute(
            state = state,
            today = date,
            now = actualNow.toLocalTime(),
            actualNow = actualNow,
            actualNowMillis = now,
        )
        var selectedTarget = target
        val datedPlan = target.week.firstOrNull { it.date == date }
        val currentPlan = if (advanceAfterCoveredNight) {
            datedPlan?.takeIf { it.isNight } ?: target.nextShift
        } else {
            datedPlan ?: target.nextShift
        }
        val plan = if (
            advanceAfterCoveredNight &&
            currentPlan != null &&
            currentPlan.date == date &&
            currentPlan.isNight &&
            currentPlan.totalCents > 0L &&
            currentPlan.shortfallCents == 0L &&
            // Keep the overdue payment visible until it is marked paid. Having enough cash
            // available does not settle the bill.
            target.items.none { pressure ->
                pressure.catchUp && pressure.remainingCents > 0L &&
                    currentPlan.funded.any { it.itemId == pressure.item.id }
            }
        ) {
            val availableAfterTonight =
                (state.unassigned() - currentPlan.coveredCents).coerceAtLeast(0L)
            val continuation = TargetEngine.computeContinuation(
                state = state,
                today = date.plusDays(1),
                availableCents = availableAfterTonight,
                now = actualNow.toLocalTime(),
                actualNow = actualNow,
                actualNowMillis = now,
            )
            if (continuation.nextShift != null) selectedTarget = continuation
            continuation.nextShift ?: currentPlan
        } else {
            currentPlan
        }
        val total = (plan?.totalCents ?: 0L).coerceAtLeast(0L)
        val covered = (plan?.coveredCents ?: 0L).coerceIn(0L, total)
        val remaining = total - covered
        // The timer's own length while a clock runs, the plan otherwise.
        val shiftMinutes = ShiftClock.plannedMinutes(state, date)
        // Time actually worked, from the running clock. Dividing the night by its whole planned
        // length was the old reading: an hour into a twelve-hour shift it still promised twelve
        // hours of earning and never moved. This divides by what is left instead.
        val worked = ShiftClock.workingMinutes(state, now).toInt().coerceIn(0, shiftMinutes)
        val left = (shiftMinutes - worked).coerceAtLeast(0)
        val perHour = if (left <= 0) 0L else remaining * 60L / left
        val earned = state.shifts.filter { it.date == Dates.key(date) }.sumOf { it.earningsCents }

        return TonightNumber(
            date = date,
            plan = plan,
            targetCents = total,
            coveredCents = covered,
            remainingCents = remaining,
            earnedCents = earned,
            inHandCents = state.totalBalance(),
            pendingCents = state.pendingTotal(),
            perHourCents = perHour,
            shiftMinutes = shiftMinutes,
            workedMinutes = worked,
            onBreak = onBreak,
            uberCents = state.balance(Account.UBER),
            lyftCents = state.balance(Account.LYFT),
            platformBalances = state.platforms().associateWith { state.balance(it) },
            laterCents = selectedTarget.laterCents,
            laterItemCount = selectedTarget.laterItems.size,
            windowEnd = selectedTarget.windowEnd,
        )
    }
}
