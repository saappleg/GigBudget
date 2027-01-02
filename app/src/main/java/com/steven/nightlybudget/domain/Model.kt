package com.steven.nightlybudget.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** What an account is for: where money sits, or an app that pays. */
enum class AccountKind {
    BANK,
    CASH,
    GIG,
    ;

    val label: String
        get() = when (this) {
            BANK -> DomainText.t("Bank account", "Cuenta bancaria")
            CASH -> DomainText.t("Cash account", "Cuenta de efectivo")
            GIG -> DomainText.t("Gig app", "App de reparto")
        }
}

/**
 * One pot of money or one earning app. The seven accounts the app ships with are constants on the
 * companion; the driver can add more (a second bank, another delivery app) and remove the ones they
 * added. Identity is [id] alone, so a changed label never forks the balances, nights and history
 * that point at the same account.
 */
data class Account(
    val id: String,
    val label: String,
    val kind: AccountKind = AccountKind.BANK,
    /** True for the seven built-in accounts: they can be switched off but not deleted. */
    val builtIn: Boolean = false,
    /**
     * Where an added bank account came from when it was created from a Plaid connection: the bank
     * name and the last digits Plaid shows. A hint only; it never changes which account this is.
     */
    val institution: String? = null,
    val mask: String? = null,
) {
    /** True when this account is an app that pays earnings. */
    val gig: Boolean get() = kind == AccountKind.GIG

    /** The bank hint shown beside the label, such as "Chase ••1234", or null when there is none. */
    val hint: String?
        get() {
            val bank = institution?.takeIf { it.isNotBlank() }
            val last = mask?.takeIf { it.isNotBlank() }?.let { "••$it" }
            return listOfNotNull(bank, last).joinToString(" ").ifBlank { null }
        }

    /** The label with its bank hint, for menus and lists where two accounts can look alike. */
    val displayLabel: String get() = hint?.let { "$label · $it" } ?: label

    /** The stable key this account is saved under in the budget document. */
    val name: String get() = id

    override fun equals(other: Any?): Boolean = other is Account && other.id == id

    override fun hashCode(): Int = id.hashCode()

    override fun toString(): String = label

    companion object {
        val CASH = Account("CASH", "Cash", AccountKind.CASH, builtIn = true)
        val BANK = Account("BANK", "Bank", AccountKind.BANK, builtIn = true)
        val UBER = Account("UBER", "Uber", AccountKind.GIG, builtIn = true)
        val LYFT = Account("LYFT", "Lyft", AccountKind.GIG, builtIn = true)
        val DOORDASH = Account("DOORDASH", "DoorDash", AccountKind.GIG, builtIn = true)
        val SPARK = Account("SPARK", "Walmart Spark", AccountKind.GIG, builtIn = true)
        val FLEX = Account("FLEX", "Amazon Flex", AccountKind.GIG, builtIn = true)

        /** Every built-in earning app, in the order the app offers them wherever a driver picks one. */
        val GIGS = listOf(UBER, LYFT, DOORDASH, SPARK, FLEX)

        /** The seven accounts the app ships with, in picker order. */
        val BUILT_INS = listOf(CASH, BANK) + GIGS

        /**
         * The built-in accounts. Kept under the old enum's name so code that only ever means the
         * fixed accounts reads the same; anything that must also see the driver's own accounts
         * asks [AppState.visibleAccounts] or [AppState.allAccounts] instead.
         */
        val entries: List<Account> get() = BUILT_INS

        const val MAX_LABEL_LENGTH = 32
        const val MAX_CUSTOM_ACCOUNTS = 20
        const val MAX_INSTITUTION_LENGTH = 60
        private val CUSTOM_ID = Regex("CUSTOM_[1-9][0-9]{0,5}")

        /** A bank name from Plaid tidied for storage, or null when nothing usable is left. */
        fun cleanInstitution(raw: String?): String? = raw?.trim()
            ?.replace(Regex("\\s+"), " ")?.take(MAX_INSTITUTION_LENGTH)?.ifBlank { null }

        /** The last digits of a bank account from Plaid, tidied to at most four digits. */
        fun cleanMask(raw: String?): String? = raw?.filter { it.isDigit() }?.take(4)?.ifBlank { null }

        /** The built-in account saved under [name], or null when [name] is not one of them. */
        fun builtIn(name: String): Account? = BUILT_INS.firstOrNull { it.name == name }

        /** True for an id this app generates when the driver adds an account. */
        fun isCustomId(id: String): Boolean = CUSTOM_ID.matches(id)

        /** The next free CUSTOM_n id, counting active and removed accounts alike. */
        fun nextCustomId(used: Collection<Account>): String {
            val next = used.mapNotNull { it.id.removePrefix("CUSTOM_").toIntOrNull() }
                .maxOrNull()?.plus(1) ?: 1
            return "CUSTOM_$next"
        }

        /** A typed account name trimmed and tidied, or null when nothing usable is left. */
        fun cleanLabel(raw: String): String? {
            val clean = raw.trim().replace(Regex("\\s+"), " ").take(MAX_LABEL_LENGTH)
            return clean.ifBlank { null }
        }

        /** The app a piece of pasted screen text names, or null when it names none of them. */
        fun fromText(text: String): Account? {
            val lower = text.lowercase()
            return when {
                "lyft" in lower -> LYFT
                "doordash" in lower || "door dash" in lower -> DOORDASH
                "walmart" in lower || "spark" in lower -> SPARK
                "amazon flex" in lower || ("amazon" in lower && "flex" in lower) -> FLEX
                "uber" in lower -> UBER
                else -> null
            }
        }
    }
}

/**
 * A standing rule for payouts: each time a payout of [from] lands, move [percent] of it into [to].
 * A short list of rules can split each payout; an empty list means every payout stays where it
 * landed until the driver moves it.
 */
data class AutoTransfer(
    val from: Account,
    val to: Account,
    val percent: Int,
) {
    val valid: Boolean get() = from.gig && to.id != from.id && percent in 1..100

    /** How much of a landed payout of [cents] moves: rounded down to whole cents. */
    fun shareCents(cents: Long): Long = if (!valid || cents <= 0L) 0L else cents * percent / 100L
}

/** Rules that keep a set of payout transfers safe: real accounts, no repeats, shares up to 100%. */
object AutoTransfers {
    /** The most standing rules one budget can hold. */
    const val MAX_RULES = 8

    /** True when every rule is usable and one app's shares never add up to more than 100%. */
    fun valid(rules: List<AutoTransfer>, accounts: Collection<Account>): Boolean {
        if (rules.size > MAX_RULES) return false
        val ids = accounts.map { it.id }.toSet()
        val sources = accounts.filter { it.gig }.map { it.id }.toSet()
        if (rules.any { it.from.id !in sources || it.to.id !in ids || !it.valid }) return false
        if (rules.map { it.from.id to it.to.id }.toSet().size != rules.size) return false
        return rules.groupBy { it.from.id }.all { (_, group) -> group.sumOf { it.percent } <= 100 }
    }

    /** Keeps the usable rules in order, dropping bad ones and anything over a 100% total. */
    fun clean(rules: List<AutoTransfer>, accounts: Collection<Account>): List<AutoTransfer> {
        val kept = mutableListOf<AutoTransfer>()
        val seen = mutableSetOf<Pair<String, String>>()
        rules.forEach { rule ->
            if (kept.size >= MAX_RULES) return@forEach
            val key = rule.from.id to rule.to.id
            if (!valid(listOf(rule), accounts) || !seen.add(key)) return@forEach
            if (valid(kept + rule, accounts)) kept += rule else seen.remove(key)
        }
        return kept
    }
}

/** Cash-advance limits the driver can manually mirror from each platform's own app. */
object BackupBalancePrograms {
    /** Uber and Lyft program limits, plus any gig app the driver added (a manual tracker only). */
    fun supports(account: Account): Boolean =
        account == Account.UBER || account == Account.LYFT || (account.gig && !account.builtIn)

    /** Limits offered for an added gig app: $0 then $25 steps up to $200. */
    private val ADDED_LIMITS = (0..8).map { it * 2_500L }

    fun commonLimits(account: Account): List<Long> = when {
        account == Account.UBER -> listOf(0L, 5_000L, 10_000L, 15_000L)
        account == Account.LYFT -> listOf(0L, 5_000L, 10_000L, 15_000L, 20_000L)
        supports(account) -> ADDED_LIMITS
        else -> listOf(0L)
    }

    fun maximumLimit(account: Account): Long = when {
        account == Account.UBER -> 15_000L
        account == Account.LYFT -> 20_000L
        supports(account) -> ADDED_LIMITS.last()
        else -> 0L
    }

    fun validLimit(account: Account, cents: Long): Boolean = when {
        account == Account.UBER -> cents in commonLimits(account)
        account == Account.LYFT -> cents == 0L || cents in 5_000L..maximumLimit(account)
        supports(account) -> cents in ADDED_LIMITS
        else -> false
    }
}

/** What a car cost was for. Tyres and insurance are the two that arrive without warning. */
enum class CarCostKind {
    REPAIR,
    TYRES,
    SERVICE,
    INSURANCE,
    REGISTRATION,
    OTHER,
    ;

    val label: String
        get() = when (this) {
            REPAIR -> DomainText.t("Repair", "Reparación")
            TYRES -> DomainText.t("Tyres", "Llantas")
            SERVICE -> DomainText.t("Service", "Servicio")
            INSURANCE -> DomainText.t("Insurance", "Seguro")
            REGISTRATION -> DomainText.t("Registration", "Registro")
            OTHER -> DomainText.t("Other", "Otro")
        }
}

enum class Recurrence {
    ONE_TIME,
    DAILY,
    WEEKLY,
    BIWEEKLY,
    MONTHLY,
    /** Registration, insurance, an inspection: the bills that wreck a week once or twice a year. */
    QUARTERLY,
    YEARLY,
    SEMIMONTHLY,
    ;

    val label: String
        get() = when (this) {
            ONE_TIME -> DomainText.t("One time", "Una vez")
            DAILY -> DomainText.t("Daily", "Diario")
            WEEKLY -> DomainText.t("Weekly", "Semanal")
            BIWEEKLY -> DomainText.t("Every 2 weeks", "Cada 2 semanas")
            MONTHLY -> DomainText.t("Monthly", "Mensual")
            QUARTERLY -> DomainText.t("Every 3 months", "Cada 3 meses")
            YEARLY -> DomainText.t("Yearly", "Anual")
            SEMIMONTHLY -> DomainText.t("Twice a month", "Dos veces al mes")
        }
}

data class BudgetItem(
    val id: String,
    val name: String,
    val amountCents: Long,
    /** Payment date (yyyy-MM-dd). Null marks an open goal that does not affect the nightly target. */
    val dueDate: String? = null,
    val recurrence: Recurrence = Recurrence.ONE_TIME,
    /** Virtual envelope for the current occurrence. Never subtracted from real balances. */
    val setAsideCents: Long = 0L,
    /**
     * Money already handed over for the payment due now, in cents. A $450 rent paid $200 on the 1st
     * and the rest on the 3rd is one bill part paid, not two bills: what is left is what the nightly
     * number spreads and what the cash flow expects to leave, and the payment is finished when this
     * reaches [currentAmountCents].
     */
    val paidTowardCents: Long = 0L,
    val closed: Boolean = false,
    val lastPaidDate: String? = null,
    /** The whole amount is earned on this one night instead of spread. Null means spread. */
    val pinnedNight: String? = null,
    /** Days after [dueDate] the bill can still be paid before it counts as late. */
    val graceDays: Int = 0,
    /** The last date a repeat may land on (yyyy-MM-dd). Null means it never stops on a date. */
    val repeatUntil: String? = null,
    /** How many payments in total, counting the one that is due now. Null means no count limit. */
    val repeatCount: Int? = null,
    /** How many of [repeatCount] have already been paid, so a count limit knows when it is spent. */
    val repeatPaid: Int = 0,
    /**
     * The time of day the payment actually leaves (HH:mm). Null means the whole day is the due date,
     * which is how every bill behaved before times existed.
     */
    val dueTime: String? = null,
    /** Held back from the nightly target without being deleted, for a suspended service. */
    val paused: Boolean = false,
    /** A one-off amount for the payment due now; the run keeps [amountCents] after it is paid. */
    val onceAmountCents: Long? = null,
    /**
     * Starts funding tonight even when the payment is more than a week out. A big bill is otherwise
     * held back until its own week, so one night never has to carry it; this says the driver would
     * rather spread it from now on, and it then divides over every night until it is due.
     */
    val countNow: Boolean = false,
    /**
     * The account this bill is paid from. Null means it has not been said, so the money is read as a
     * single pot. Naming it is what lets the cash-flow reading warn before that account dips, which a
     * total across all four accounts cannot see.
     */
    val payingAccount: Account? = null,
    /**
     * True when the bill settled by skipping its last payment instead of paying it. A skipped final
     * payment closes the bill without money leaving, so the settled list must not call it paid.
     */
    val closedBySkip: Boolean = false,
) {
    /** The amount this particular payment asks for: the one-off amount, or the bill's own. */
    val currentAmountCents: Long get() = onceAmountCents?.coerceAtLeast(0L) ?: amountCents
    /** What is still owed on the payment due now, after anything already paid toward it. */
    val amountDueCents: Long get() = (currentAmountCents - paidTowardCents).coerceAtLeast(0L)
    /** True when part of the payment due now has already left an account. */
    val partPaid: Boolean get() = paidTowardCents > 0L
    val remainingCents: Long get() = (amountDueCents - setAsideCents).coerceAtLeast(0L)
    /**
     * Nothing left to reserve. A part-paid bill whose amount was edited down to what was paid has
     * nothing left owed and counts as covered, so it can still be settled instead of sticking.
     */
    val funded: Boolean get() = remainingCents == 0L && (amountDueCents > 0L || partPaid)
    val due: LocalDate? get() = Dates.parse(dueDate)
    val dueClock: LocalTime? get() = Dates.parseTime(dueTime)
    /** The exact moment the payment leaves, or null when only the day is known. */
    val dueAt: LocalDateTime? get() = due?.atTime(dueClock ?: LocalTime.MAX)
    val pinned: LocalDate? get() = Dates.parse(pinnedNight)
    /** The last day the bill can be paid once its grace period is counted. */
    val graceUntil: LocalDate? get() = due?.plusDays(graceDays.coerceAtLeast(0).toLong())
    val progress: Float get() = Money.percent(setAsideCents, amountDueCents)
    /** "Sat, Nov 22 at 9:30 PM", or just the day when no time was set. */
    val dueLabel: String
        get() {
            val day = due?.let { Dates.short(it) }
                ?: DomainText.t("no due date", "sin fecha de vencimiento")
            val clock = dueClock ?: return day
            val time = Dates.clockLabel(clock)
            return DomainText.t("$day at $time", "$day a las $time")
        }

    /**
     * When this payment became late. A 9:30 PM car payment is not late at one in the morning, which is
     * what a date-only due date would claim.
     */
    fun lateSince(now: LocalDateTime): LocalDateTime? {
        val at = dueAt ?: return null
        return if (at.isBefore(now)) at else null
    }
}

/**
 * One fare typed by hand, with the clock time it was earned. A night is still stored as totals — this
 * is the detail behind them, and it is what lets the app say which hours of the night actually paid.
 * [atMinute] is minutes after midnight, or -1 when the driver did not record a time.
 */
data class FareEntry(
    val id: String,
    val atMinute: Int = -1,
    val platform: Account = Account.UBER,
    val cents: Long = 0L,
    val tipCents: Long = 0L,
    /** True when this tip was handed over in cash rather than paid through the platform. */
    val tipInCash: Boolean = false,
) {
    val time: LocalTime? get() = if (atMinute in 0..1439) LocalTime.of(atMinute / 60, atMinute % 60) else null
    val totalCents: Long get() = cents + tipCents
}

/** One labelled cost on a night: a toll, parking, a car wash — or a meal logged on its own. */
data class NightCost(
    val label: String,
    val cents: Long,
    /**
     * The account the money came out of. Null is the night's one other account, which is how a cost
     * typed into the shift dialog is charged; a spend logged as it happened names its own, so a toll
     * paid in cash and a phone top-up from the bank never get charged to each other's account.
     */
    val account: Account? = null,
)

/**
 * A ride the passenger paid in cash.
 *
 * Uber never moves this money into the platform balance: the passenger hands it over, and Uber's cut
 * comes out of the balance instead — which is why a cash ride can leave the Uber balance negative
 * until card trips pay it back.
 *
 * Three figures, because the phone shows three: [fareCents] is what Uber charged the passenger,
 * [cashCents] is what was handed over (the fare plus any tip), and [uberCents] is what Uber says the
 * trip earned. A $12.95 fare paid with $13.00 and credited at $7.07 is a $0.05 tip in the hand and a
 * $5.88 cut out of the balance — the tip is not commissionable, so it is not part of the cut.
 */
data class CashRide(
    val id: String,
    /** What Uber charged the passenger, before any tip. */
    val fareCents: Long = 0L,
    /** What the passenger actually handed over, tip included. */
    val cashCents: Long,
    /**
     * What Uber says the trip earned the driver, after its cut — or 0 when only the money in the
     * hand was logged. Uber takes its cut out of the next payout instead, so nothing is owed here.
     */
    val uberCents: Long = 0L,
) {
    /** Logged as the cash alone: the hand was recorded and Uber's side is left to the payout. */
    val cashOnly: Boolean get() = uberCents <= 0L

    /** The fare, or the cash on a ride logged before fares were kept separate. */
    val passengerFareCents: Long get() = if (fareCents > 0L) fareCents else cashCents

    /** What the hand held beyond the fare. A passenger who pays short is no tip, not a negative one. */
    val tipCents: Long get() = if (cashOnly) 0L else (cashCents - passengerFareCents).coerceAtLeast(0L)

    /**
     * What Uber takes out of the platform balance: its own cut of the fare, and never the tip. A
     * cash-only ride takes nothing — Uber subtracts it from a later payout, which is why logging
     * just the cash in the hand keeps the balances balanced on its own.
     */
    val feeCents: Long get() = if (cashOnly) 0L else (passengerFareCents - uberCents).coerceAtLeast(0L)

    /** What the ride paid the driver: the earnings Uber shows plus the tip, or simply the hand. */
    val earnedCents: Long get() = if (cashOnly) cashCents else uberCents + tipCents
}

/**
 * Something the driver is building toward rather than something owed. A goal never goes late and
 * never joins the nightly target: it is read from the nights worked since it was started, so the
 * progress is what actually happened rather than what was hoped for.
 */
data class Goal(
    val id: String,
    val name: String,
    val targetCents: Long,
    /** The day it should be reached (yyyy-MM-dd). Null means no date in mind. */
    val byDate: String? = null,
    /** The night the count starts from (yyyy-MM-dd), so progress is only the work since then. */
    val startedOn: String = "",
    /**
     * Spread the rest of this goal over the nights before its date and add it to the nightly number,
     * like a bill that can never be late. Off by default: a goal is a want, not an obligation.
     */
    val countInTarget: Boolean = false,
    /** The day it was finished or used up (yyyy-MM-dd). Null while it is still being built. */
    val closedOn: String? = null,
) {
    val due: LocalDate? get() = Dates.parse(byDate)
    val closed: Boolean get() = closedOn != null
}

data class Shift(
    val id: String,
    /** The night the shift started, which may differ from the calendar day it ended. */
    val date: String,
    val uberCents: Long = 0L,
    val lyftCents: Long = 0L,
    /** Tips from each platform, kept apart so the split and the tip total both stay exact. */
    val uberTipsCents: Long = 0L,
    val lyftTipsCents: Long = 0L,
    /**
     * Earnings and tips for the apps beyond Uber and Lyft, keyed by their account. Those two keep
     * their own fields because every saved night already has them; this map is what lets DoorDash,
     * Walmart Spark and Amazon Flex join a night without a new field for every app.
     */
    val gigCents: Map<Account, Long> = emptyMap(),
    val gigTipsCents: Map<Account, Long> = emptyMap(),
    val gasCents: Long = 0L,
    val foodCents: Long = 0L,
    /**
     * Tolls, parking and anything else the night cost that is neither fuel nor food. One field rather
     * than three: a driver types it once from the receipt and it lands on the night it belongs to.
     */
    val otherCents: Long = 0L,
    val gasAccount: Account = Account.LYFT,
    val foodAccount: Account = Account.BANK,
    /**
     * Meals logged one at a time, each with the account it was paid from. A dinner off the bank and
     * a coffee from cash used to share one account field, so the second meal left the first one's
     * balance while the screen named the account the driver picked.
     */
    val foodItems: List<NightCost> = emptyList(),
    val otherAccount: Account = Account.BANK,
    val note: String = "",
    /** Miles driven on the night, in tenths of a mile. 0 when the driver did not record it. */
    val milesTenths: Int = 0,
    /**
     * Minutes actually worked, as the shift timer counted them (breaks already removed). 0 when the
     * driver did not record it, which is how every night saved before this field existed reads.
     */
    val minutes: Int = 0,
    /**
     * Minutes after midnight the night started, or -1 when the driver did not record it. With
     * [minutes] this gives the window the night ran in, which is what makes "which hours pay" a
     * reading rather than a guess.
     */
    val startMinute: Int = -1,
    /** Fares typed one at a time, each with the time it was earned. Detail behind the totals. */
    val fares: List<FareEntry> = emptyList(),
    /** The other costs itemised, when the driver listed them instead of typing one figure. */
    val otherItems: List<NightCost> = emptyList(),
    /** Rides the passenger paid in cash: the money went into a pocket, Uber's cut into a hole. */
    val cashRides: List<CashRide> = emptyList(),
    /**
     * The odometer the night ended on, in tenths of a mile. 0 when the driver did not read the dash.
     * With the previous reading it is the only honest way to know how far the night actually went;
     * [milesTenths] is what was measured (or typed) and stays the figure every reading uses.
     */
    val odometerTenths: Int = 0,
    /** Tips handed over in person, which never reach a platform balance. */
    val cashTipsCents: Long = 0L,
    /** A correction to what a platform paid, positive or negative, kept on the night it was made. */
    val adjustmentCents: Long = 0L,
    /** What the adjustment was for, so a negative number is never a mystery later. */
    val adjustmentNote: String = "",
    /** The part of each platform's earnings from this shift that is still awaiting payout. */
    val pendingEarnings: Map<Account, Long>? = null,
) {
    /** What one app put on the night, whichever app it is. */
    fun earningsFor(platform: Account): Long = when (platform) {
        Account.UBER -> uberCents
        Account.LYFT -> lyftCents
        else -> gigCents[platform] ?: 0L
    }

    /** What one app's tips came to, kept apart from its fares. */
    fun tipsFor(platform: Account): Long = when (platform) {
        Account.UBER -> uberTipsCents
        Account.LYFT -> lyftTipsCents
        else -> gigTipsCents[platform] ?: 0L
    }

    /** Every app with fares or tips on this night, the built-ins first, then any added app. */
    val gigAccountsOn: List<Account>
        get() = (Account.GIGS + gigCents.keys + gigTipsCents.keys).distinct()

    /**
     * Uber and Lyft keep their own fields; every other app, built-in or added by the driver, sits
     * in the gig maps. Summing those maps is what lets an added app count without naming it here.
     */
    val tipsCents: Long
        get() = uberTipsCents + lyftTipsCents + gigTipsCents.values.sum() + cashTipsCents
    /**
     * Everything the night brought in. Cash tips never reach a platform balance, and an adjustment can
     * be negative, so both are part of what the night paid rather than a separate running total.
     */
    val earningsCents: Long
        get() = uberCents + lyftCents + gigCents.values.sum() +
            uberTipsCents + lyftTipsCents + gigTipsCents.values.sum() +
            cashTipsCents + cashRideCents + adjustmentCents
    val expensesCents: Long get() = gasCents + foodCents + otherCents

    /** Earnings from this shift that already contributed to balances spendable by the target. */
    fun availableEarningsCents(state: AppState): Long {
        val platformEarnings = uberCents + lyftCents + gigCents.values.sum() +
            uberTipsCents + lyftTipsCents + gigTipsCents.values.sum()
        val pending = pendingEarnings?.values?.sum() ?: state.gigAccounts().sumOf { platform ->
            if (state.payoutTiming(platform) == PayoutTiming.WEEKLY) {
                earningsFor(platform) + tipsFor(platform)
            } else {
                0L
            }
        }
        return platformEarnings - pending.coerceIn(0L, platformEarnings) +
            cashTipsCents + cashRideCents + adjustmentCents
    }

    /**
     * The night's food money split by the account it came out of. Each meal logged on its own names
     * its own account; a figure typed into the shift dialog is the single [foodAccount]. Whatever
     * the itemised meals do not account for still comes from [foodAccount], so an older night, or
     * one edited with the whole figure in the form, charges exactly once.
     */
    val foodCharges: List<Pair<Account, Long>>
        get() {
            val claimed = foodItems
                .filter { it.cents > 0L }
                .map { (it.account ?: foodAccount) to it.cents }
            val rest = (foodCents - claimed.sumOf { it.second }).coerceAtLeast(0L)
            return if (rest > 0L) claimed + (foodAccount to rest) else claimed
        }

    /** What the cash rides earned the driver, which counts toward the night like any other fare. */
    val cashRideCents: Long get() = cashRides.sumOf { it.earnedCents }

    /** Tips handed over with those rides, which are cash and never a platform balance. */
    val cashRideTipCents: Long get() = cashRides.sumOf { it.tipCents }

    /** What the passengers handed over, which never touched a platform balance. */
    val cashCollectedCents: Long get() = cashRides.sumOf { it.cashCents }

    /** What Uber takes out of the balance for those rides — the reason it can read negative. */
    val cashRideFeeCents: Long get() = cashRides.sumOf { it.feeCents }

    /**
     * A row that holds costs and nothing driven: a meal logged on its own, before that night's
     * earnings were written. Every night count in the app reads takings, so a row like this is
     * never a night worked — but its cost is still real, and stays on the week.
     */
    val costOnly: Boolean
        get() = earningsCents == 0L && minutes == 0 && milesTenths == 0 && fares.isEmpty()

    /** What the night actually paid per worked hour, or 0 when no hours were recorded. */
    val perHourCents: Long get() = if (minutes <= 0) 0L else earningsCents * 60L / minutes

    /** The clock time the night started, or null when it was not recorded. */
    val startClock: LocalTime?
        get() = if (startMinute in 0..1439) LocalTime.of(startMinute / 60, startMinute % 60) else null

    /** Minutes after midnight the night ended, or -1 when either end of the window is unknown. */
    val endMinute: Int
        get() = if (startMinute !in 0..1439 || minutes <= 0) -1 else (startMinute + minutes) % 1_440

    /** "9:10 PM – 2:40 AM", or null when the night has no window. */
    val windowLabel: String?
        get() {
            val start = startClock ?: return null
            if (minutes <= 0) return Dates.clockLabel(start)
            val end = LocalTime.of(endMinute / 60, endMinute % 60)
            return "${Dates.clockLabel(start)} – ${Dates.clockLabel(end)}"
        }

    /**
     * The other costs as rows. A night logged before costs were itemised still shows its one figure,
     * labelled the way the dialog labels it, so nothing is hidden behind an empty list.
     */
    val otherDetail: List<NightCost>
        get() = when {
            otherItems.isNotEmpty() -> otherItems
            otherCents > 0L -> listOf(
                NightCost(DomainText.t("Tolls & parking", "Peajes y estacionamiento"), otherCents),
            )
            else -> emptyList()
        }

    /** Fares that carry a clock time, which is what the hour-of-night reading needs. */
    val timedFares: List<FareEntry> get() = fares.filter { it.atMinute in 0..1439 }
}

/**
 * One trip to the pump: what went in, what it cost and, if the driver wrote it down, the odometer.
 * This is a plain log. The app never assumes the tank was filled to the top, so it derives no
 * miles-per-gallon or cost-per-mile: only the receipt's own numbers are kept.
 */
data class FillUp(
    val id: String,
    val date: String,
    /** Odometer after filling, in tenths of a mile. 0 when the driver did not record it. */
    val odometerTenths: Int = 0,
    /** Gallons that went in, in thousandths, so 8.312 gal is 8312. */
    val gallonsThousandths: Int,
    val costCents: Long,
    val account: Account = Account.BANK,
    /**
     * The driver filled the tank to the top. Only two of these, with odometers, make a real
     * miles-per-gallon reading: anything else would be a guess, which is why it is off by default.
     */
    val fullTank: Boolean = false,
) {
    val pricePerGallonCents: Long
        get() = if (gallonsThousandths <= 0) 0L else costCents * 1000 / gallonsThousandths
}

/**
 * One thing the car needed: a repair, a set of tyres, the insurance renewal. Kept as a dated row
 * rather than folded into one yearly estimate, so the per-mile cost of the car can be measured
 * instead of assumed.
 */
data class CarCost(
    val id: String,
    val date: String,
    val label: String,
    val cents: Long,
    val kind: CarCostKind = CarCostKind.OTHER,
) {
    val day: LocalDate? get() = Dates.parse(date)
}

/**
 * One platform payout as it actually landed in an account. Fares are what the app recorded; this is
 * what the platform sent, which is the only way the two can be checked against each other.
 */
data class Payout(
    val id: String,
    val date: String,
    val platform: Account = Account.UBER,
    val cents: Long = 0L,
) {
    val day: LocalDate? get() = Dates.parse(date)
    val valid: Boolean get() = cents > 0L && platform.gig
}

/**
 * A backup-fund repayment kept by the provider out of a platform payout. It clears debt and
 * pending earnings instead of arriving as cash, so Payout history counts it beside the transfer.
 */
data class BackupRepayment(
    val id: String,
    val date: String,
    val platform: Account = Account.UBER,
    val cents: Long = 0L,
) {
    val day: LocalDate? get() = Dates.parse(date)
    val valid: Boolean get() = cents > 0L && platform.gig
}

/**
 * One offer as it appeared on the phone: money, distance, the time it eats and the pickup leg.
 * Whether it was taken or declined is the training data behind the offer floor.
 */
data class Offer(
    val id: String,
    val date: String,
    /** The platform that sent it. Offers only ever come from Uber or Lyft. */
    val platform: Account = Account.UBER,
    val payoutCents: Long = 0L,
    /** Trip distance in tenths of a mile (7.4 mi is 74), so nothing is stored as a float. */
    val milesTenths: Int = 0,
    /** Accept-to-drop-off minutes, with the pickup leg included. */
    val minutes: Int = 0,
    val pickupMinutes: Int = 0,
    val accepted: Boolean = false,
    /**
     * Miles driven back empty after the drop-off, in tenths. A long trip that ends far from where the
     * driver works is only worth what it pays over this leg too, and the ping never shows it.
     */
    val returnMilesTenths: Int = 0,
    /** Minutes that empty drive back cost. 0 when the driver did not record it. */
    val returnMinutes: Int = 0,
) {
    val perMileCents: Long get() = if (milesTenths <= 0) 0L else payoutCents * 10L / milesTenths
    val perHourCents: Long get() = if (minutes <= 0) 0L else payoutCents * 60L / minutes

    /** True when the driver recorded a drive back that no fare covers. */
    val hasReturnLeg: Boolean get() = returnMilesTenths > 0 || returnMinutes > 0

    /** Every mile the offer really costs: the trip and the empty leg after it. */
    val totalMilesTenths: Int get() = milesTenths + returnMilesTenths

    /** What the payout came to over every mile driven, which is what the trip actually paid. */
    val realPerMileCents: Long
        get() = if (totalMilesTenths <= 0) 0L else payoutCents * 10L / totalMilesTenths

    /** What the payout came to over every minute spent, the drive back included. */
    val realPerHourCents: Long
        get() = if (minutes + returnMinutes <= 0) 0L else payoutCents * 60L / (minutes + returnMinutes)

    val valid: Boolean
        get() = payoutCents > 0L && milesTenths > 0 && minutes > 0 && pickupMinutes in 0..minutes &&
            returnMilesTenths >= 0 && returnMinutes >= 0
}

/**
 * One Spark or Flex block as it was offered and as it actually went.
 *
 * A delivery block is not a ride: the app quotes a pay figure and a time before the driver takes it,
 * and both can be wrong by the end — the store takes longer than it said, or the pay comes in above
 * the original offer. [estimatedMinutes] is the app's own estimate, [actualMinutes] is what the block
 * really took, and [originalOfferCents] is what the offer was before any adjustment. Keeping all
 * four is the only way to read the rate the driver actually earned instead of the one the screen
 * promised.
 */
data class GigBlock(
    val id: String,
    val date: String,
    val platform: Account = Account.SPARK,
    /** The pay on the first offer, before Walmart or Amazon raised it. 0 when it was not recorded. */
    val originalOfferCents: Long = 0L,
    /** What the block is going to pay — the figure the driver accepted. */
    val payoutCents: Long = 0L,
    /** The time the offer said the block would take. */
    val estimatedMinutes: Int = 0,
    /** The time it actually took. 0 until the driver comes back and enters it. */
    val actualMinutes: Int = 0,
) {
    val day: java.time.LocalDate? get() = Dates.parse(date)

    val valid: Boolean
        get() = payoutCents > 0L && estimatedMinutes in 1..1_440 &&
            actualMinutes in 0..1_440 && originalOfferCents >= 0L &&
            supports(platform)

    /** True once the real time is in, which is when the actual rate means anything. */
    val completed: Boolean get() = actualMinutes > 0

    /** What the offer's estimate came to per hour. */
    val quotedPerHourCents: Long
        get() = if (estimatedMinutes <= 0) 0L else payoutCents * 60L / estimatedMinutes

    /** What the original offer would have paid per hour on the same estimate. */
    val originalPerHourCents: Long
        get() = if (estimatedMinutes <= 0 || originalOfferCents <= 0L) 0L
        else originalOfferCents * 60L / estimatedMinutes

    /** What the block really paid per hour, and 0 until the real time is entered. */
    val actualPerHourCents: Long
        get() = if (!completed) 0L else payoutCents * 60L / actualMinutes

    /** Actual minus quoted: negative is the part the estimate overstated. */
    val gapPerHourCents: Long
        get() = if (!completed) 0L else actualPerHourCents - quotedPerHourCents

    /** How much pay came on top of the original offer. */
    val raisedCents: Long
        get() = if (originalOfferCents <= 0L) 0L else payoutCents - originalOfferCents

    /** Minutes the block ran past the app's estimate; negative when it finished early. */
    val minutesOverEstimate: Int
        get() = if (!completed) 0 else actualMinutes - estimatedMinutes

    companion object {
        /** Apps whose delivery blocks can be logged: Walmart Spark, Amazon Flex, and added gig apps. */
        fun supports(platform: Account): Boolean =
            platform == Account.SPARK || platform == Account.FLEX || (platform.gig && !platform.builtIn)
    }
}

/** Which palette the app paints with. SYSTEM follows the phone; the other two override it. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Whether one platform's earnings are spendable at once or held for its weekly payout. */
enum class PayoutTiming { INSTANT, WEEKLY }

/** The most an instant cash-out fee may be set to, in cents: a guard against a typo. */
const val MAX_INSTANT_PAYOUT_FEE_CENTS = 5_000L

data class Settings(
    val gasAllowanceCents: Long = 3000L,
    val foodAllowanceCents: Long = 3000L,
    /** How long a typical night runs. The coach reads a nightly target as an hourly floor. */
    val shiftMinutes: Int = 300,
    /** The hour a typical shift starts, used for the live pace through the shift. */
    val shiftStartHour: Int = 18,
    /**
     * Minutes after midnight the usual shift starts. -1 means the older whole-hour [shiftStartHour]
     * is still the answer, so a budget saved before minute-precision existed reads the same. The UI
     * writes this for any time of day, including a shift that starts after noon or before dawn.
     */
    val shiftStartMinuteOfDay: Int = -1,
    /** Explicit clock time the shift should end. -1 migrates older duration-only settings. */
    val shiftEndTimeMinuteOfDay: Int = -1,
    /** Optional weekly overrides. Missing weekdays keep using the usual start and end above. */
    val nightShiftWindows: Map<DayOfWeek, ShiftWindow> = emptyMap(),
    val drivingDays: Set<DayOfWeek> = setOf(
        DayOfWeek.MONDAY,
        DayOfWeek.TUESDAY,
        DayOfWeek.WEDNESDAY,
        DayOfWeek.THURSDAY,
        DayOfWeek.FRIDAY,
        DayOfWeek.SATURDAY,
    ),
    /** A shift logged before this hour belongs to the previous day. */
    val nightCutoffHour: Int = 4,
    /** Minute precision cutoff. -1 keeps the older whole-hour setting. */
    val nightCutoffMinuteOfDay: Int = -1,
    /** When enabled, the budget-day boundary follows the configured shift end. */
    val nightCutoffFollowsShiftEnd: Boolean = false,
    /**
     * The weekday each platform pays out, which is also when a driver's week starts. The weekly
     * summary and the history charts are aligned to this day, not to Monday.
     */
    val payoutDay: DayOfWeek = DayOfWeek.MONDAY,
    /**
     * A payout weekday chosen for one weekly app. Missing apps use [payoutDay], which also stays
     * the day the budget week starts. Apps that pay on different days then show the right next
     * payout, reminder and check window without moving the week.
     */
    val payoutDays: Map<Account, DayOfWeek> = emptyMap(),
    /** Nightly reminder notification. */
    val remindersEnabled: Boolean = true,
    /** False until first-run setup has been completed on this device. */
    val onboarded: Boolean = false,
    /**
     * The offer floor: the numbers an offer has to clear before it is worth taking. The coach
     * recommends them, the driver applies them, and every logged offer is checked against them.
     */
    val autoAcceptEnabled: Boolean = false,
    val minPerMileCents: Long = 120L,
    val minPerHourCents: Long = 2200L,
    val maxPickupMinutes: Int = 8,
    /** The lowest share of offers the coach may accept when it searches for a better floor. */
    val minAcceptancePercent: Int = 60,
    /**
     * A second notification inside the shift, sent only when the night is behind pace. The evening
     * reminder says what to earn; this one says what is left and what the rest of the night needs.
     */
    val paceAlertEnabled: Boolean = false,
    val paceAlertHour: Int = 21,
    /** The ongoing "tonight's floor" notification, more reliable than a widget while driving. */
    val liveNotificationEnabled: Boolean = true,
    /** The last time balances were checked against reality, in epoch millis. 0 means never. */
    val lastReconciledMillis: Long = 0L,
    /** The last manual balance edit, kept separate from a full reconciliation. */
    val lastBalancesEditedMillis: Long = 0L,
    /** Require the phone's own lock before the budget is shown. */
    val securityLockEnabled: Boolean = false,
    /**
     * Envelope bookkeeping: reserving money for a bill before it is paid, and holding Mark paid
     * until the bill is fully funded. Off by default, because the nightly number works without it;
     * the reserved amounts stay in the document, so turning it on later brings them back.
     */
    val setAsideEnabled: Boolean = false,
    /** Legacy default for saved budgets that predate per-platform payout timing. */
    val pendingEnabled: Boolean = false,
    /** Per-platform payout timing. Empty entries inherit [pendingEnabled] for old saved budgets. */
    val payoutTimings: Map<Account, PayoutTiming> = emptyMap(),
    /**
     * What one instant cash-out costs on each app, in cents, as the driver enters it. 0 means no
     * fee is set. It only pre-fills the fee in Move money; logging a night never charges it.
     */
    val instantPayoutFeeCents: Map<Account, Long> = emptyMap(),
    /** Driver-entered Uber Backup Balance / Lyft Balance Protection limits, in cents. */
    val backupBalanceLimits: Map<Account, Long> = emptyMap(),
    /**
     * Minutes the app may sit in the background before the lock gate comes back. 0 locks the moment
     * the app is left, which is what the gate did before this setting existed.
     */
    val autoLockMinutes: Int = 0,
    /**
     * The car is electric, so a mile is priced from the charger rather than the pump. Off by default:
     * every night logged before this setting existed was a gas night.
     */
    val electricVehicle: Boolean = false,
    /** What a kilowatt-hour costs at the charger, in cents. 0 leaves the per-mile figure blank. */
    val kwhRateCents: Long = 0L,
    /** Efficiency in tenths of a mile per kWh, so 3.4 mi/kWh is 34. */
    val milesPerKwhTenths: Int = 30,
    /**
     * A rental car's included miles for one pay week, in tenths of a mile. 0 means no rental, which
     * is why nothing is shown until the driver enters it.
     */
    val rentalMilesTenths: Int = 0,
    /** What each mile beyond the allowance costs, in cents. 0 means the overage is not priced. */
    val rentalOverageCents: Long = 0L,
    /**
     * What the car costs in a year beyond fuel — maintenance, tyres, insurance, washes — and the miles
     * it covers in that year. Together they price a mile of wear, which is what a night really costs.
     */
    val carYearlyCents: Long = 0L,
    val carYearlyMilesTenths: Int = 0,
    /**
     * What an hour of the night is worth to the driver, in cents. 0 leaves the night ungraded. It is
     * kept apart from [minPerHourCents], which is the floor for taking an offer: this one grades a
     * night already worked, so a week with small bills cannot read as a good week at any rate.
     */
    val nightFloorCents: Long = 0L,
    /**
     * The share of earnings held back for tax, as a percentage. 0 leaves the envelope off, which is
     * how the app reads until the driver says otherwise; it is the driver's own rate, never a bracket
     * the app guessed at.
     */
    val taxPercent: Int = 0,
    /**
     * The last day a recorded tax payment covers, as yyyy-MM-dd. Empty means no payment has been
     * recorded, so the envelope still starts at the day after the last deadline above.
     */
    val taxPaidThrough: String = "",
    /**
     * The driver's own cents per mile for a standard-rate mileage deduction. 0 leaves the deduction
     * off; the app never guesses a rate.
     */
    val mileageRateCents: Long = 0L,
    /**
     * Service tracking: how many whole miles between services, the odometer reading at the last
     * one and its date. A zero interval leaves the tracker off.
     */
    val serviceIntervalMiles: Int = 0,
    val lastServiceMiles: Int = 0,
    val lastServiceDate: String = "",
    /**
     * When on, a reminder reaches the phone after a scheduled shift ends and no shift is logged
     * for that date. Off by default: it is a new notification the driver chooses to get.
     */
    val logNudgeEnabled: Boolean = false,
    /** One reminder on each weekly app's payout day when money is waiting. Off by default. */
    val payoutReminderEnabled: Boolean = false,
    /** One reminder seven days before each estimated tax deadline while a tax rate is set. */
    val taxReminderEnabled: Boolean = false,
    /** One reminder at 9:00, three days before an open bill is due and only once per payment. */
    val billReminderEnabled: Boolean = false,
    /** One summary at 10:00 on the payout day adding up the pay week that just ended. */
    val weeklyRecapEnabled: Boolean = false,
    /**
     * The gig apps this driver actually works. Every app starts on, so a budget saved before
     * this setting existed keeps reading the same; cash and the bank are always shown because
     * they are where the money sits, not jobs. Switching an app off hides it from the pickers
     * without touching a night already logged on it.
     */
    val enabledPlatforms: Set<Account> = Account.GIGS.toSet(),
    /**
     * Bank, cash and gig accounts the driver added. The built-in accounts are always there; these
     * sit beside them in every picker and balance list until the driver removes them.
     */
    val customAccounts: List<Account> = emptyList(),
    /**
     * Added accounts the driver removed after emptying. Kept only so saved history and nights that
     * still name them keep their label; they never appear in a picker or count toward a total.
     */
    val retiredAccounts: List<Account> = emptyList(),
    /**
     * Optional standing rules: when a payout of [AutoTransfer.from] lands, move its share into
     * [AutoTransfer.to] in the same step. Empty leaves every payout where it landed. The shares for
     * one app add up to no more than 100%.
     */
    val autoTransfers: List<AutoTransfer> = emptyList(),
    /** Light, dark, or whatever the phone is doing. */
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    /**
     * The paid tier. Stored here until billing is wired: the switch in Settings writes it, and the
     * entitlement read below is the only place any screen asks whether an option is available.
     */
    val tier: Tier = Tier.FREE,
    /** Features unlocked outright by a promo or a lifetime purchase, independent of [tier]. */
    val unlockedFeatures: Set<ProFeature> = emptySet(),
    /** When a trial ends, in epoch millis. 0 means there is no trial running. */
    val trialEndsAtMillis: Long = 0L,
    /** Use Android wallpaper colors in the app when available. */
    val wallpaperColors: Boolean = false,
    /** Keep app bars opaque even on devices that support backdrop blur. */
    val reduceTransparency: Boolean = false,
) {
    /** The scheduled start as minutes after midnight, whichever field is carrying it. */
    val startMinuteOfDay: Int
        get() = if (shiftStartMinuteOfDay in 0..1_439) shiftStartMinuteOfDay
        else shiftStartHour.coerceIn(0, 23) * 60

    val shiftStartTime: LocalTime
        get() = LocalTime.of(startMinuteOfDay / 60, startMinuteOfDay % 60)

    /** The scheduled end, wrapping past midnight for an evening shift. */
    val shiftEndMinuteOfDay: Int
        get() = shiftEndTimeMinuteOfDay.takeIf { it in 0..1_439 }
            ?: (startMinuteOfDay + shiftMinutes.coerceIn(60, 720)) % 1_440

    val shiftEndTime: LocalTime
        get() = LocalTime.of(shiftEndMinuteOfDay / 60, shiftEndMinuteOfDay % 60)

    val shiftWindowMinutes: Int
        get() = (shiftEndMinuteOfDay - startMinuteOfDay + 1_440) % 1_440

    /** The saved shift window for the night labelled with this date. */
    fun shiftWindowFor(date: LocalDate): ShiftWindow = nightShiftWindows[date.dayOfWeek]
        ?.takeIf { it.durationMinutes in 60..720 }
        ?: ShiftWindow(startMinuteOfDay, shiftEndMinuteOfDay)

    fun shiftMinutesFor(date: LocalDate): Int = shiftWindowFor(date).durationMinutes

    fun shiftStartMinuteFor(date: LocalDate): Int = shiftWindowFor(date).startMinuteOfDay

    fun shiftEndMinuteFor(date: LocalDate): Int = shiftWindowFor(date).endMinuteOfDay

    fun cutoffMinuteForBudgetDate(date: LocalDate): Int = if (nightCutoffFollowsShiftEnd) {
        shiftEndMinuteFor(date.minusDays(1))
    } else {
        cutoffMinuteOfDay
    }

    val cutoffMinuteOfDay: Int
        get() = nightCutoffMinuteOfDay.takeIf { it in 0..1_439 }
            ?: nightCutoffHour.coerceIn(0, 23) * 60

    val cutoffTime: LocalTime
        get() = LocalTime.of(cutoffMinuteOfDay / 60, cutoffMinuteOfDay % 60)

    /** "6:00 PM – 11:00 PM", with the end on the next calendar day when it wraps. */
    val shiftWindowLabel: String
        get() = "${Dates.clockLabel(shiftStartTime)} – ${Dates.clockLabel(shiftEndTime)}"

    /** The weekday [account] pays out on: its own choice when set, else the shared [payoutDay]. */
    fun payoutDayFor(account: Account): DayOfWeek = payoutDays[account] ?: payoutDay

    /** Rules whose source is [platform], in saved order. */
    fun autoTransferRulesFor(platform: Account): List<AutoTransfer> =
        autoTransfers.filter { it.valid && it.from.id == platform.id }

    /** What every gated surface reads instead of asking about purchases itself. */
    val entitlements: Entitlements
        get() = Entitlements(tier, unlockedFeatures, trialEndsAtMillis)
}

/** A recurring weekday shift. An end earlier than its start falls on the following date. */
data class ShiftWindow(
    val startMinuteOfDay: Int,
    val endMinuteOfDay: Int,
) {
    val durationMinutes: Int
        get() = (endMinuteOfDay - startMinuteOfDay + 1_440) % 1_440

    val valid: Boolean
        get() = startMinuteOfDay in 0..1_439 && endMinuteOfDay in 0..1_439 &&
            durationMinutes in 60..720
}

/**
 * A platform quest or bonus: a number of rides for a fixed bonus. It is tracked, not guessed at —
 * the driver enters the offer as the app shows it, and the bonus per remaining ride is what makes
 * an otherwise thin offer worth taking.
 */
data class Quest(
    val id: String,
    val title: String,
    val platform: Account = Account.UBER,
    val ridesTarget: Int,
    val ridesDone: Int = 0,
    val bonusCents: Long = 0L,
    val expires: String? = null,
) {
    val remainingRides: Int get() = (ridesTarget - ridesDone).coerceAtLeast(0)
    val done: Boolean get() = remainingRides == 0 && ridesTarget > 0
    val perRideBonusCents: Long get() = if (remainingRides > 0) bonusCents / remainingRides else 0L
    val due: LocalDate? get() = Dates.parse(expires)
}

/** One recorded money movement or debt event. Positive values are credits, negative values debits. */
data class MoneyActivity(
    val id: String,
    val recordedAtMillis: Long,
    val description: String,
    val changes: Map<Account, Long>,
    /** The bill this movement belongs to, so a bill can show its own payment history. */
    val itemId: String? = null,
    /** Keeps debt-only repayments in history when the bank balance already reflects the payment. */
    val recordWithoutBalanceChanges: Boolean = false,
    /**
     * A balance edit (setup, saved balances or a reconciliation) rather than money earned or spent.
     * The six-week kept figure leaves these out so an opening balance cannot read as income.
     */
    val adjustment: Boolean = false,
)

data class AppState(
    val balances: Map<Account, Long> = emptyMap(),
    val items: List<BudgetItem> = emptyList(),
    val shifts: List<Shift> = emptyList(),
    val offers: List<Offer> = emptyList(),
    /** Spark and Flex blocks, with the app's quote and the time the block really took. */
    val blocks: List<GigBlock> = emptyList(),
    val fillUps: List<FillUp> = emptyList(),
    val skipped: Set<String> = emptySet(),
    val settings: Settings = Settings(),
    val activity: List<MoneyActivity> = emptyList(),
    val quests: List<Quest> = emptyList(),
    /** What the driver is building toward, kept apart from the bills that are owed. */
    val goals: List<Goal> = emptyList(),
    /** What the car has actually cost: repairs, tyres, insurance, the items a yearly figure hides. */
    val carCosts: List<CarCost> = emptyList(),
    /** Platform payouts as they landed, so the nights can be checked against what was sent. */
    val payouts: List<Payout> = emptyList(),
    /** Backup-fund repayments withheld from a platform payout; counted by the payout check. */
    val backupRepayments: List<BackupRepayment> = emptyList(),
    /**
     * Platform money earned but not paid out yet, per account. Only counted when pending money is
     * switched on, and only ever cleared by marking a payout as landed.
     */
    val pending: Map<Account, Long> = emptyMap(),
    /** Cash advances already used and still owed to Uber or Lyft, in cents. */
    val backupBalanceOwed: Map<Account, Long> = emptyMap(),
    /** Epoch millis the current shift started at, or null when no shift is running. */
    val activeShiftStartedAt: Long? = null,
    /** Stable id and resolved local end instant for this timer. */
    val activeShiftSessionId: String? = null,
    val activeShiftEndAtMillis: Long = 0L,
    /**
     * How long the running shift was started for, in minutes. 0 falls back to the Settings figure, so
     * a night the clock has not started keeps reading the plan. It is the timer's own length: a
     * driver who starts a six-hour night is not promised twelve hours of earning.
     */
    val activeShiftMinutes: Int = 0,
    /** Epoch millis the break in progress began at, or null when the clock is running. */
    val activeBreakStartedAt: Long? = null,
    /** Break time already banked during this shift, so paused minutes never count as hours. */
    val activeBreakMillis: Long = 0L,
    /**
     * Minutes the last finished shift ran, kept until the night is logged. Ending the clock used to
     * throw the hours away, so "End shift" then "Log shift" arrived with no hours to prefill.
     */
    val lastShiftMinutes: Int = 0,
    /** When the last finished shift started, so its window survives "End shift" too. */
    val lastShiftStartedAtMillis: Long = 0L,
    /** Actual instant the last shift stopped, retained so close-out can split at a budget cutoff. */
    val lastShiftEndedAtMillis: Long = 0L,
    /** An automatically or manually ended timer still needs its earnings close-out logged. */
    val pendingShiftCloseOut: Boolean = false,
    /**
     * Dates the driver chose to drive even though they are not usual nights. The weekly pattern is
     * the plan; this is the week as it actually happened, one date at a time.
     */
    val drivenAnyway: Set<String> = emptySet(),
    /**
     * Dates the driver planned off in advance. They are not nights, and unlike a bad night they are
     * not a debt: a week that was meant to be off carries nothing into the one after it.
     */
    val timeOff: Set<String> = emptySet(),
    /** Original per-bill shares, keyed by the local earning night. Missing on older data. */
    val nightTargets: Map<String, List<NightTargetShare>> = emptyMap(),
    /** A real timed shift ended; it can roll even before its earnings row is logged. */
    val completedNightTargets: Set<String> = emptySet(),
    /**
     * Goes up each time an added account is renamed. Account equality is id-only, so the rest of
     * the state looks unchanged after a rename; this makes the state flow take the new name.
     */
    val accountNamesRevision: Long = 0L,
) {
    fun balance(account: Account): Long = balances[account] ?: 0L

    /** Every earning app in the budget: the built-ins, then the gig apps the driver added. */
    fun gigAccounts(): List<Account> = Account.GIGS + settings.customAccounts.filter { it.gig }

    /** Every active account in the budget, built-in apps switched off included. */
    fun allAccounts(): List<Account> = Account.BUILT_INS + settings.customAccounts

    /** Active accounts plus removed ones kept for history, for reading a saved account name. */
    fun knownAccounts(): List<Account> = allAccounts() + settings.retiredAccounts

    /** The saved account with [id], active or removed, or null when neither has it. */
    fun accountById(id: String): Account? = knownAccounts().firstOrNull { it.id == id }

    fun totalBalance(): Long = allAccounts().sumOf { balance(it) }

    /** The earning apps turned on: built-in apps kept on, then the gig apps the driver added. */
    fun platforms(): List<Account> =
        gigAccounts().filter { !it.builtIn || it in settings.enabledPlatforms }

    /**
     * The enabled apps with the one used most recently first, for the short lists that only have
     * room for one or two apps (the live card buttons and the floating fare pad). Apps with no
     * logged earnings yet keep their picker order after the used ones.
     */
    fun platformsByRecentUse(): List<Account> {
        val active = platforms()
        val used = shifts.sortedByDescending { it.date }
            .flatMap { shift ->
                // Fares are kept in the order they were logged, so the last fare on a night is the
                // app used most recently; a saved night with no fare rows falls back to its totals.
                val inNightOrder = shift.fares.asReversed().map { it.platform }
                    .ifEmpty { shift.gigAccountsOn }
                inNightOrder.filter { shift.earningsFor(it) + shift.tipsFor(it) > 0L }
            }
            .filter { it in active }
            .distinct()
        return (used + active).distinct()
    }

    /** Cash and the bank plus any bank or cash accounts the driver added, in picker order. */
    fun moneyAccounts(): List<Account> =
        listOf(Account.CASH, Account.BANK) + settings.customAccounts.filter { !it.gig }

    /** Cash and bank first, then each gig app the driver uses, in the order every picker shows them. */
    fun visibleAccounts(): List<Account> = moneyAccounts() + platforms()

    /**
     * Why [account] cannot be removed right now, or null when it can be. Built-in gig apps are
     * switched off instead of removed, and an added account has to be empty and free of open bills
     * before it leaves the pickers; its history keeps its label through [Settings.retiredAccounts].
     */
    fun accountRemovalBlocker(account: Account, ignoreBalance: Boolean = false): String? {
        if (account.builtIn) return if (account.gig) {
            DomainText.t(
                "${account.label} is a built-in app. Switch it off to hide it; its history stays.",
                "${account.label} es una app integrada. Desactívala para ocultarla; su historial se conserva.",
            )
        } else {
            DomainText.t(
                "${account.label} is part of Gig Budget and cannot be removed.",
                "${account.label} es parte de Gig Budget y no se puede quitar.",
            )
        }
        if (settings.customAccounts.none { it.id == account.id }) {
            return DomainText.t("That account is not saved.", "Esa cuenta no está guardada.")
        }
        val held = balance(account)
        if (held != 0L && !ignoreBalance) {
            return DomainText.t(
                "Set the ${account.label} balance to $0.00 first. It holds ${Money.format(held)}.",
                "Primero pon el saldo de ${account.label} en $0.00. Tiene ${Money.format(held)}.",
            )
        }
        if (pendingBalance(account) > 0L) {
            return DomainText.t(
                "${account.label} still has a pending payout. Record the payout first.",
                "${account.label} todavía tiene un pago pendiente. Registra el pago primero.",
            )
        }
        if (backupBalanceOwed(account) > 0L) {
            return DomainText.t(
                "${account.label} still owes ${Money.format(backupBalanceOwed(account))} in backup funds. " +
                    "Record the repayment first.",
                "${account.label} todavía debe ${Money.format(backupBalanceOwed(account))} en fondos de reserva. " +
                    "Registra el pago primero.",
            )
        }
        val bill = items.firstOrNull { !it.closed && it.payingAccount?.id == account.id }
        if (bill != null) {
            return DomainText.t(
                "${account.label} pays ${bill.name}. Pick another account for that bill first.",
                "${account.label} paga ${bill.name}. Elige otra cuenta para esa factura primero.",
            )
        }
        return null
    }
    fun pendingBalance(account: Account): Long = pending[account] ?: 0L

    /** Pending earnings cannot be spent until payout. Advances remain usable in their account. */
    fun availableIn(account: Account): Long {
        val held = if (payoutTiming(account) == PayoutTiming.WEEKLY) pendingBalance(account) else 0L
        return (balance(account) - held.coerceAtLeast(0L)).coerceAtLeast(0L)
    }
    fun backupBalanceLimit(account: Account): Long =
        if (BackupBalancePrograms.supports(account)) settings.backupBalanceLimits[account] ?: 0L else 0L
    fun backupBalanceOwed(account: Account): Long =
        if (BackupBalancePrograms.supports(account)) backupBalanceOwed[account] ?: 0L else 0L
    fun backupBalanceAvailable(account: Account): Long =
        (backupBalanceLimit(account) - backupBalanceOwed(account)).coerceAtLeast(0L)
    fun totalBackupBalanceOwed(): Long =
        gigAccounts().sumOf(::backupBalanceOwed)
    fun payoutTiming(account: Account): PayoutTiming =
        settings.payoutTimings[account]
            ?: if (settings.pendingEnabled) PayoutTiming.WEEKLY else PayoutTiming.INSTANT

    /** The saved fee for one instant cash-out on [account], or 0 when none is set. */
    fun instantPayoutFee(account: Account): Long =
        if (account.gig) settings.instantPayoutFeeCents[account]?.coerceAtLeast(0L) ?: 0L else 0L

    /** Platform money that has been earned but not paid out, across weekly platforms only. */
    fun pendingTotal(): Long =
        gigAccounts().sumOf { account ->
            if (payoutTiming(account) == PayoutTiming.WEEKLY) pendingBalance(account) else 0L
        }
    /** Envelopes only count while set-aside is on; off, they are inert bookkeeping. */
    fun reservedForItems(): Long =
        if (!settings.setAsideEnabled) 0L
        else items.filter { !it.closed && !it.paused }.sumOf { it.setAsideCents }

    fun unassigned(): Long =
        (totalBalance() - pendingTotal() - reservedForItems() - totalBackupBalanceOwed()).coerceAtLeast(0L)

    /**
     * What a bill still has to earn: what is owed on the payment due now, less anything reserved for
     * it. Off, an old envelope never shrinks the bill — but money already paid toward it always does.
     */
    fun remainingFor(item: BudgetItem): Long =
        if (!settings.setAsideEnabled) item.amountDueCents else item.remainingCents

    /**
     * Everything the week still has to earn: what is owed on every open payment, after whatever has
     * been paid toward it and any money reserved for it. It is the figure the balances screen shows
     * beside the money, so a cost that has already been paid is not still being asked for.
     */
    fun neededForEverything(today: LocalDate = Dates.nightDateAt(settings)): Long = items
        .filter { !it.closed && !it.paused }
        .sumOf { item ->
            val end = today.plusDays(TargetEngine.SOON_DAYS.toLong() - 1)
            val renewals = BillOccurrences.through(item, end).drop(1)
            remainingFor(item) + renewals.sumOf { it.cents }
        }

    /** Gas and food that still need protecting across scheduled nights in the visible week. */
    fun scheduledAllowanceNeed(target: TargetResult): Long = target.week
        .filter { it.isNight }
        .sumOf { it.allowanceCents }

    /** Money left after open bills and near-term gas and food have been protected. */
    fun safeToSpend(target: TargetResult): Long =
        (unassigned() - neededForEverything(target.today) - scheduledAllowanceNeed(target)).coerceAtLeast(0L)

    /**
     * Gas money spent on one day. A day with a pump receipt is described by the receipt, so a rough
     * gas figure typed into a shift is not added on top of it — that would spend the same money twice.
     */
    fun spentGasOn(date: String): Long {
        val receipts = fillUps.filter { it.date == date }.sumOf { it.costCents }
        if (receipts > 0L) return receipts
        return shifts.filter { it.date == date }.sumOf { it.gasCents }
    }

    /** The same rule as [spentGasOn], summed over a range of days. */
    fun spentGasBetween(start: LocalDate, end: LocalDate): Long {
        val days = LinkedHashSet<String>()
        shifts.forEach { shift ->
            val date = Dates.parse(shift.date) ?: return@forEach
            if (!date.isBefore(start) && !date.isAfter(end)) days += shift.date
        }
        fillUps.forEach { fill ->
            val date = Dates.parse(fill.date) ?: return@forEach
            if (!date.isBefore(start) && !date.isAfter(end)) days += fill.date
        }
        return days.sumOf { spentGasOn(it) }
    }
    fun spentFoodOn(date: String): Long = shifts.filter { it.date == date }.sumOf { it.foodCents }

    /** Tolls, parking and other night costs dated on one day. */
    fun spentOtherOn(date: String): Long = shifts.filter { it.date == date }.sumOf { it.otherCents }

    /** The same for a range of days, both ends included. */
    fun spentOtherBetween(start: LocalDate, end: LocalDate): Long = shifts.sumOf { shift ->
        val date = Dates.parse(shift.date) ?: return@sumOf 0L
        if (date.isBefore(start) || date.isAfter(end)) 0L else shift.otherCents
    }
}

/**
 * A fresh install holds nothing but defaults: no balances, no bills, no shifts, no fill-ups. The
 * onboarding steps ask for the driver's own numbers, so a copy of the app handed to someone else
 * never starts with another driver's finances in it.
 */
object Blank {
    fun state(): AppState = AppState()
}
