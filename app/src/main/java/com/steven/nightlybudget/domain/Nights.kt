package com.steven.nightlybudget.domain

import java.time.DayOfWeek
import java.time.LocalDate

/** How far back the Weeks list reaches. */
enum class NightRange {
    ALL,
    WEEK,
    MONTH,
    ;

    val label: String
        get() = when (this) {
            ALL -> DomainText.t("All", "Todas")
            WEEK -> DomainText.t("This week", "Esta semana")
            MONTH -> DomainText.t("30 nights", "30 noches")
        }
}

/** Which platform a night has to have earned on to be listed. */
enum class NightPlatform {
    ANY,
    UBER,
    LYFT,
    DOORDASH,
    SPARK,
    FLEX,
    ;

    val label: String
        get() = when (this) {
            ANY -> DomainText.t("Both", "Ambas")
            UBER -> "Uber"
            LYFT -> "Lyft"
            DOORDASH -> "DoorDash"
            SPARK -> "Walmart Spark"
            FLEX -> "Amazon Flex"
        }

    /** The app this filter asks for, or null for "any app". */
    val account: Account?
        get() = when (this) {
            ANY -> null
            UBER -> Account.UBER
            LYFT -> Account.LYFT
            DOORDASH -> Account.DOORDASH
            SPARK -> Account.SPARK
            FLEX -> Account.FLEX
        }
}

/**
 * The filter behind the Weeks list. It lives here rather than in the screen so the date window and
 * the platform rule can be checked without composing anything.
 */
object Nights {
    fun filter(
        shifts: List<Shift>,
        range: NightRange,
        platform: NightPlatform,
        today: LocalDate,
        payoutDay: DayOfWeek,
    ): List<Shift> {
        val window = window(range, today, payoutDay)
        return shifts.filter { shift ->
            val date = Dates.parse(shift.date) ?: return@filter false
            val inside = window == null || (!date.isBefore(window.first) && !date.isAfter(window.second))
            val account = platform.account
            val earned = account == null ||
                shift.earningsFor(account) + shift.tipsFor(account) > 0L
            inside && earned
        }.sortedByDescending { it.date }
    }

    /** Both ends included, or null for everything ever logged. */
    private fun window(
        range: NightRange,
        today: LocalDate,
        payoutDay: DayOfWeek,
    ): Pair<LocalDate, LocalDate>? = when (range) {
        NightRange.ALL -> null
        NightRange.WEEK -> Dates.payWeekStart(today, payoutDay).let { it to it.plusDays(6) }
        NightRange.MONTH -> today.minusDays(29) to today
    }

    /**
     * What the list header counts. The range is left out on purpose: the chip right above already
     * says it, and repeating it read as "12 nights · 30 nights".
     */
    fun label(platform: NightPlatform, count: Int): String = buildString {
        append(count)
        append(
            if (count == 1) DomainText.t(" night", " noche")
            else DomainText.t(" nights", " noches"),
        )
        if (platform != NightPlatform.ANY) {
            append(" · ")
            append(platform.label)
        }
    }
}
