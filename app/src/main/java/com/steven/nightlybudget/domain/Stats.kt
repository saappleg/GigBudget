package com.steven.nightlybudget.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** One pay week of logged work. [start] is the driver's payout day. */
data class WeekStat(
    val start: LocalDate,
    val end: LocalDate,
    val earnedCents: Long,
    val spentCents: Long,
    val nights: Int,
) {
    val netCents: Long get() = earnedCents - spentCents
}

data class NightEarning(val date: LocalDate, val cents: Long)

/** One night read as an hourly rate, so the night that paid worst per hour can be named. */
data class NightRate(val date: LocalDate, val perHourCents: Long, val minutes: Int)

/**
 * One platform's side of the work. Hours are only counted from nights when that platform was the
 * only one earning, because a night split between Uber and Lyft cannot say which app owned which
 * minute — an hourly rate built on a guess would be worse than no hourly rate.
 */
data class PlatformStat(
    val platform: Account,
    val earnedCents: Long,
    val tipsCents: Long,
    val nights: Int,
    /** Minutes from nights this platform earned alone. 0 means the hours are not attributable. */
    val minutes: Int,
    /** Offers logged for this platform, taken or declined. */
    val offers: Int,
    val accepted: Int,
) {
    val perNightCents: Long get() = if (nights <= 0) 0L else earnedCents / nights
    val perHourCents: Long get() = if (minutes <= 0) 0L else earnedCents * 60L / minutes
    val hasHours: Boolean get() = minutes > 0
    /** Share of the offers taken, or null when none were logged. */
    val acceptancePercent: Int? get() = if (offers <= 0) null else accepted * 100 / offers
    val isEmpty: Boolean get() = nights == 0 && offers == 0
}

data class Insights(
    /** Oldest first; the last entry is the pay week containing today. */
    val weeks: List<WeekStat>,
    val nightsWorked: Int,
    val totalEarnedCents: Long,
    val totalSpentCents: Long,
    val averagePerNightCents: Long,
    val bestNight: NightEarning?,
    val uberCents: Long,
    val lyftCents: Long,
    /** The part of the platform totals that riders added as tips. */
    val tipsCents: Long,
    val gasCents: Long,
    val foodCents: Long,
    /** Minutes on the clock across the worked nights, from the shift timer or a typed figure. */
    val totalMinutes: Int = 0,
    /** What those hours actually paid, per hour. 0 until at least one night carries its hours. */
    val realisedPerHourCents: Long = 0L,
    /**
     * The worst paid hour among the logged nights. A long night with an ordinary gross is the one
     * that hides: on dollars it looks fine, and per hour it is the worst of the week.
     */
    val weakestRate: NightRate? = null,
    /** Tolls, parking and other night costs, kept apart from fuel and food. */
    val otherCents: Long = 0L,
    /** Uber and Lyft read separately: what each one paid, per night, and per attributable hour. */
    val platforms: List<PlatformStat> = emptyList(),
    /**
     * What the miles driven cost in wear: upkeep, tyres, insurance and washes. Fuel is not here,
     * because a pump receipt is already counted in spending; this is the part of the car that the
     * pump never shows.
     */
    val wearCents: Long = 0L,
) {
    val netCents: Long get() = totalEarnedCents - totalSpentCents

    /** What the work left once the car's own wear is paid too, per night. */
    val netAfterCarCents: Long get() = netCents - wearCents
    val netAfterCarPerNightCents: Long
        get() = if (nightsWorked <= 0) 0L else netAfterCarCents / nightsWorked
    val hasWear: Boolean get() = wearCents > 0L
    val isEmpty: Boolean get() = nightsWorked == 0

    /** What a night left after gas and food, which is the figure that decides whether to drive. */
    val netPerNightCents: Long
        get() = if (nightsWorked <= 0) 0L else netCents / nightsWorked

    /** Share of everything earned that went back into the tank. 0f with nothing logged. */
    val gasShareOfGross: Float
        get() = if (totalEarnedCents <= 0L) 0f else gasCents.toFloat() / totalEarnedCents

    /** "12h 40m" for the hours actually logged, or null when no night recorded them. */
    val hoursLabel: String?
        get() = when {
            totalMinutes <= 0 -> null
            totalMinutes < 60 -> "${totalMinutes}m"
            else -> "${totalMinutes / 60}h ${(totalMinutes % 60).toString().padStart(2, '0')}m"
        }
    val biggestWeekCents: Long get() = weeks.maxOfOrNull { it.earnedCents } ?: 0L
    val weeksWithWork: Int get() = weeks.count { it.nights > 0 }

    /** Share of platform earnings that came from Uber, 0f when nothing was logged. */
    val uberShare: Float
        get() {
            val total = uberCents + lyftCents
            return if (total <= 0L) 0f else uberCents.toFloat() / total.toFloat()
        }
}

/**
 * What the accounts actually kept over the pay weeks on the Weeks tab: money that came into the
 * balances less money that left them, read from the recorded money moves.
 *
 * The driving's own net (earnings less gas and food) leaves every bill paid from the same accounts
 * out, so a driver who earned five thousand and paid four thousand of rent saw a "net" that was
 * never in the bank. Transfers between accounts cancel out, and balance edits (setup, saved
 * balances, reconciliation) are left out: an opening balance is not income.
 */
data class KeptReading(
    val weeks: Int,
    val broughtInCents: Long,
    val wentOutCents: Long,
    val historyIncomplete: Boolean = false,
) {
    val keptCents: Long get() = broughtInCents - wentOutCents
}

object Kept {
    fun read(state: AppState, today: LocalDate, weeks: Int = Stats.DEFAULT_WEEKS): KeptReading {
        val span = weeks.coerceIn(1, 52)
        val currentStart = Dates.payWeekStart(today, state.settings.payoutDay)
        val start = currentStart.minusWeeks((span - 1).toLong())
        val end = currentStart.plusDays(6)
        val zone = ZoneId.systemDefault()
        var broughtIn = 0L
        var wentOut = 0L
        var hasActivity = false
        state.activity.forEach { event ->
            if (event.adjustment) return@forEach
            val day = Instant.ofEpochMilli(event.recordedAtMillis).atZone(zone).toLocalDate()
            if (day.isBefore(start) || day.isAfter(end)) return@forEach
            val delta = event.changes.values.sum()
            // A transfer moves money between the driver's own accounts and changes nothing.
            if (delta == 0L) return@forEach
            hasActivity = true
            if (delta > 0L) {
                // A night that earned more than it cost brings its gross in and its costs out.
                event.changes.values.forEach { cents ->
                    if (cents > 0L) broughtIn += cents else if (cents < 0L) wentOut += -cents
                }
            } else {
                wentOut += -delta
            }
        }
        // Weekly platform money still waiting to land is not in hand yet. Hold it out until the
        // payout is recorded, so pending earnings cannot read as money kept.
        val pendingHere = state.shifts
            .filter { shift ->
                val date = Dates.parse(shift.date) ?: return@filter false
                !date.isBefore(start) && !date.isAfter(end)
            }
            .sumOf { shift -> shift.pendingEarnings?.values?.sum() ?: 0L }
        broughtIn = (broughtIn - pendingHere).coerceAtLeast(0L)
        val loggedNights = state.shifts.any { shift ->
            val date = Dates.parse(shift.date)
            date != null && !date.isBefore(start) && !date.isAfter(end) && shift.earningsCents > 0L
        }
        return KeptReading(span, broughtIn, wentOut, historyIncomplete = loggedNights && !hasActivity)
    }
}

/**
 * Turns logged shifts into the numbers a driver actually cares about: what each pay week brought in,
 * what a night averages, which night was best, and how the two platforms split.
 */
object Stats {
    const val DEFAULT_WEEKS = 6

    fun compute(state: AppState, today: LocalDate, weeks: Int = DEFAULT_WEEKS): Insights {
        val payoutDay = state.settings.payoutDay
        val currentStart = Dates.payWeekStart(today, payoutDay)
        val starts = (weeks - 1 downTo 0).map { currentStart.minusWeeks(it.toLong()) }
        val buckets = starts.associateWith { mutableListOf<Shift>() }

        state.shifts.forEach { shift ->
            val date = Dates.parse(shift.date) ?: return@forEach
            buckets[Dates.payWeekStart(date, payoutDay)]?.add(shift)
        }

        // Gas is an expense like any other, counted once per day: a pump receipt replaces a rough gas
        // figure typed into the same night's shift, so the two are never added together.
        fun gasFor(start: LocalDate): Long = state.spentGasBetween(start, start.plusDays(6))

        val weekStats = starts.map { start ->
            val rows = buckets[start].orEmpty()
            WeekStat(
                start = start,
                end = start.plusDays(6),
                earnedCents = rows.sumOf { it.earningsCents },
                // Tolls and parking are a night cost like food, so a week's net is not flattered by
                // leaving them out of the spending side.
                spentCents = rows.sumOf { it.foodCents + it.otherCents } + gasFor(start) +
                    // A rental bills the miles past its allowance, so the week carries that invoice
                    // instead of reading better than the bill will.
                    Vehicle.rentalOverageCents(state, start, start.plusDays(6)),
                nights = rows.count { it.earningsCents > 0L },
            )
        }

        val allRows = buckets.values.flatten()
        val worked = allRows.filter { it.earningsCents > 0L }
        val totalEarned = worked.sumOf { it.earningsCents }
        val best = state.shifts
            .filter { it.earningsCents > 0L }
            .maxByOrNull { it.earningsCents }
            ?.let { shift -> Dates.parse(shift.date)?.let { NightEarning(it, shift.earningsCents) } }

        val minutes = worked.sumOf { it.minutes }
        val rates = worked
            .filter { it.minutes > 0 }
            .mapNotNull { shift ->
                Dates.parse(shift.date)?.let { NightRate(it, shift.perHourCents, shift.minutes) }
            }
        // Offers are counted inside the same window as the nights, so a platform's acceptance rate
        // describes the weeks on screen rather than everything ever logged.
        val windowStart = starts.firstOrNull()
        val windowEnd = starts.lastOrNull()?.plusDays(6)
        val windowOffers = if (windowStart == null || windowEnd == null) {
            emptyList()
        } else {
            state.offers.filter { offer ->
                val date = Dates.parse(offer.date) ?: return@filter false
                !date.isBefore(windowStart) && !date.isAfter(windowEnd)
            }
        }
        return Insights(
            weeks = weekStats,
            totalMinutes = minutes,
            realisedPerHourCents = if (minutes <= 0) 0L else totalEarned * 60L / minutes,
            weakestRate = rates.minByOrNull { it.perHourCents },
            nightsWorked = worked.size,
            totalEarnedCents = totalEarned,
            totalSpentCents = weekStats.sumOf { it.spentCents },
            averagePerNightCents = if (worked.isEmpty()) 0L else totalEarned / worked.size,
            bestNight = best,
            uberCents = worked.sumOf { it.uberCents + it.uberTipsCents },
            lyftCents = worked.sumOf { it.lyftCents + it.lyftTipsCents },
            tipsCents = worked.sumOf { it.tipsCents },
            gasCents = starts.sumOf { gasFor(it) },
            foodCents = allRows.sumOf { it.foodCents },
            otherCents = allRows.sumOf { it.otherCents },
            // Only the apps this driver keeps switched on: an app turned off in Settings should
            // not hold a row in the split it no longer takes part in.
            platforms = state.platforms().map { platform ->
                platformStat(platform, worked, windowOffers)
            },
            wearCents = allRows.sumOf { it.milesTenths }.toLong() *
                Vehicle.wearPerMileCents(
                    state.settings.carYearlyCents,
                    state.settings.carYearlyMilesTenths,
                ) / 10L,
        )
    }

    private fun platformStat(
        platform: Account,
        worked: List<Shift>,
        offers: List<Offer>,
    ): PlatformStat {
        fun own(shift: Shift): Long = shift.earningsFor(platform) + shift.tipsFor(platform)
        fun tips(shift: Shift): Long = shift.tipsFor(platform)
        val rows = worked.filter { own(it) > 0L }
        // Only a night this platform had to itself can lend its hours to this platform's rate.
        val solo = rows.filter { shift ->
            shift.gigAccountsOn.none { other ->
                other != platform &&
                    (shift.earningsFor(other) > 0L || shift.tipsFor(other) > 0L)
            }
        }
        val mine = offers.filter { it.platform == platform }
        return PlatformStat(
            platform = platform,
            earnedCents = rows.sumOf { own(it) },
            tipsCents = rows.sumOf { tips(it) },
            nights = rows.size,
            minutes = solo.sumOf { it.minutes },
            offers = mine.size,
            accepted = mine.count { it.accepted },
        )
    }
}
