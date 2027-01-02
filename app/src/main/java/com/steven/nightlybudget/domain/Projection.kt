package com.steven.nightlybudget.domain

import java.time.LocalDate

/** One payment date on the way, and what the accounts read after it has been paid. */
data class ProjectedDay(
    val date: LocalDate,
    val billsCents: Long,
    val balanceCents: Long,
    /** Money known to land that day: only a payout already earned, never a night still to come. */
    val arrivesCents: Long = 0L,
)

/** One account carried through the bills that name it as the one they are paid from. */
data class AccountProjection(
    val account: Account,
    val startCents: Long,
    val days: List<ProjectedDay>,
) {
    val short: ProjectedDay? get() = days.firstOrNull { it.balanceCents < 0L }

    /** What this account holds on [date]: the last movement before it, or where it started. */
    fun balanceOn(date: LocalDate): Long =
        days.lastOrNull { !it.date.isAfter(date) }?.balanceCents ?: startCents
}

/** One weekly app's pending money and the day it should land. */
data class PayoutArrival(
    val account: Account,
    val date: LocalDate,
    val cents: Long,
)

/**
 * The money in the accounts carried forward through the bills already on the books.
 *
 * The nightly number answers "what must I earn tonight"; this answers "will I make the rent", which
 * is a different question and the one that keeps a driver up. It is deliberately pessimistic: only
 * money actually held counts, nothing is assumed about the nights still to come, and pending platform
 * money is not spendable until it lands. [low] is the tightest point on the way, which is where a
 * week goes wrong if it is going to.
 *
 * Two things it can now see that a single total cannot. A bill that names its paying account is read
 * against that account alone — rent leaving the bank while a platform balance covers the total is how
 * a payment bounces — and money that is already earned and only waiting for its payout day arrives on
 * that date instead of being invisible.
 */
data class CashProjection(
    val startCents: Long,
    val days: List<ProjectedDay>,
    /** Only accounts worth reading: one that pays a named bill, or holds money while one does. */
    val accounts: List<AccountProjection> = emptyList(),
    /** Pending money counted as landing, and the earliest day it lands. 0 and null when none waits. */
    val arrivalsCents: Long = 0L,
    val arrivalsOn: LocalDate? = null,
    /** Each weekly app's pending money on its own payout day. */
    val arrivals: List<PayoutArrival> = emptyList(),
) {
    /** The day the accounts are at their lowest, i.e. right after the heaviest payment on the way. */
    val low: ProjectedDay? get() = days.minByOrNull { it.balanceCents }

    /** The first day the known bills take the accounts below zero. */
    val short: ProjectedDay? get() = days.firstOrNull { it.balanceCents < 0L }

    private val dips: List<Pair<AccountProjection, ProjectedDay>>
        get() = accounts.mapNotNull { run -> run.short?.let { day -> run to day } }

    /** The first named account the bills take below zero. */
    val dipped: AccountProjection? get() = dips.minByOrNull { it.second.date }?.first

    val dipDay: ProjectedDay? get() = dips.minByOrNull { it.second.date }?.second

    /** The fullest other account on the day of the dip, which is where a transfer could come from. */
    val dipCover: AccountProjection? get() {
        val day = dipDay ?: return null
        val dippedAccount = dipped?.account ?: return null
        return accounts
            .filter { it.account != dippedAccount }
            .map { run -> run to run.balanceOn(day.date) }
            .filter { it.second > 0L }
            .maxByOrNull { it.second }
            ?.first
    }
}

object Projection {
    /**
     * Reads the month ahead against the money on hand. The payments come from [Horizon], so this can
     * never disagree with the list on Plan about what is due or when.
     */
    fun read(
        state: AppState,
        horizon: HorizonReading,
        today: LocalDate = horizon.asOf,
    ): CashProjection {
        // Only weekly-platform earnings arrive later. Instant platforms are already spendable and
        // must not be projected a second time.
        val waiting = state.gigAccounts().associateWith { platform ->
            if (state.payoutTiming(platform) == PayoutTiming.WEEKLY) {
                state.pendingBalance(platform)
            } else {
                0L
            }
        }
        val pendingArrivals = waiting.filterValues { it > 0L }.map { (platform, cents) ->
            PayoutArrival(platform, Nudges.nextPayoutDay(state, today, platform), cents)
        }
        val arrivals = pendingArrivals.sumOf { it.cents }
        val arrivesOn = pendingArrivals.minByOrNull { it.date }?.date

        val byDate = horizon.rows.groupBy { maxOf(it.date, today) }
        // A payout day is a day on the way even when nothing is due on it, so it has to be walked:
        // a reading that only visits payment dates can never credit the money before the payment.
        val dates = (byDate.keys + pendingArrivals.map { it.date }).distinct().sorted()
        val opening = state.totalBalance() - state.pendingTotal() - state.totalBackupBalanceOwed()
        var running = opening
        val days = dates.map { date ->
            val bills = byDate[date]?.sumOf { it.cents } ?: 0L
            val arriving = pendingArrivals.filter { it.date == date }.sumOf { it.cents }
            running += arriving - bills
            ProjectedDay(date = date, billsCents = bills, balanceCents = running, arrivesCents = arriving)
        }

        // A bill that names its account is read against that account alone. A bill that names none is
        // left in the pool: guessing an account would put a red number on the wrong row.
        val named = state.items.filter { it.payingAccount != null }.associateBy { it.id }
        val anyNamed = named.isNotEmpty()
        val accounts = state.allAccounts().mapNotNull accountLoop@{ account ->
            val own = horizon.rows.filter { row -> named[row.itemId]?.payingAccount == account }
            val waitingHere = pendingArrivals.filter { it.account == account }
            // An account is worth showing if it pays a named bill, or if it holds money while some
            // bill is named elsewhere — that is the account a transfer would come from.
            if (own.isEmpty() && waitingHere.isEmpty() && !(anyNamed && state.balance(account) > 0L)) {
                return@accountLoop null
            }
            val ownByDate = own.groupBy { maxOf(it.date, today) }
            val accountOpening = state.balance(account) - (if (state.payoutTiming(account) == PayoutTiming.WEEKLY) state.pendingBalance(account) else 0L) - state.backupBalanceOwed(account)
            var balance = accountOpening
            val accountDates = (ownByDate.keys + waitingHere.map { it.date }).distinct().sorted()
            val accountDays = accountDates.mapNotNull dayLoop@{ date ->
                val bills = ownByDate[date]?.sumOf { it.cents } ?: 0L
                val arriving = waitingHere.filter { it.date == date }.sumOf { it.cents }
                if (bills <= 0L && arriving <= 0L) return@dayLoop null
                balance += arriving - bills
                ProjectedDay(date = date, billsCents = bills, balanceCents = balance, arrivesCents = arriving)
            }
            AccountProjection(account = account, startCents = accountOpening, days = accountDays)
        }

        return CashProjection(
            startCents = opening,
            days = days,
            accounts = accounts,
            arrivalsCents = arrivals,
            arrivalsOn = arrivesOn,
            arrivals = pendingArrivals.sortedWith(compareBy({ it.date }, { it.account.label })),
        )
    }
}
