package com.steven.nightlybudget.domain

import java.time.LocalDate

/**
 * Tonight's number, computed once.
 *
 * Every surface — the shade, the widget, the hero, the pace card, the "show the math" panel — used
 * to work this out for itself, and they had quietly drifted apart: the shade subtracted the money on
 * hand, the pace card subtracted only what had been logged, the widget did a third thing. Two bugs
 * were reported for exactly that reason. They all read this now, so a disagreement is a test failure
 * rather than a screenshot.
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
            leftMinutes >= 60 -> "${leftMinutes / 60}h left"
            leftMinutes > 0 -> "${leftMinutes}m left"
            else -> "past the planned $hoursLabel"
        }
    val isNight: Boolean get() = plan?.isNight == true
    val covered: Boolean get() = targetCents > 0L && remainingCents == 0L

    /** The notification's headline, word for word. */
    val title: String
        get() = when {
            targetCents <= 0L -> "Nothing due tonight"
            remainingCents <= 0L -> "Tonight is covered"
            else -> "${Money.format(remainingCents)} to go tonight"
        }

    /** The line under it, with the hourly rate and the money already on hand. */
    val detail: String
        get() {
            val line = when {
                targetCents <= 0L ->
                    "No bills land tonight · ${Money.format(inHandCents)} in hand"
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
            return if (onBreak) "$line · on break" else line
        }

    val split: String
        get() {
            if (platformBalances.isEmpty()) {
                return "Uber ${Money.format(uberCents)} · Lyft ${Money.format(lyftCents)}"
            }
            val ordered = Account.GIGS.mapNotNull { platform ->
                platformBalances[platform]?.let { platform to it }
            }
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
            targetCents <= 0L -> "Nothing due"
            remainingCents <= 0L -> "Covered"
            else -> "${Money.format(remainingCents)} to go"
        }

    /**
     * The status-chip figure of a live update: the same fact as [title], cut to what a chip can
     * hold. Android prints a chip's whole text only under seven characters, so the cents a chip
     * cannot show are dropped ("$84", "$1.3k") and the sentence with the exact figure stays in
     * the card — a chip that read "$1,250.0" would be cut to "$1,25" and mean nothing.
     */
    val chipLabel: String
        get() = when {
            targetCents <= 0L -> "None"
            remainingCents <= 0L -> "Covered"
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
        val target = TargetEngine.compute(state, date)
        val plan = target.week.firstOrNull { it.date == date } ?: target.nextShift
        val total = (plan?.totalCents ?: 0L).coerceAtLeast(0L)
        val covered = (plan?.coveredCents ?: 0L).coerceIn(0L, total)
        val remaining = total - covered
        // The timer's own length while a clock runs, the plan otherwise.
        val shiftMinutes = ShiftClock.plannedMinutes(state)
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
        )
    }
}
