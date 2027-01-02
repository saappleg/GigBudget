package com.steven.nightlybudget.ui

import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AutoTransfer
import com.steven.nightlybudget.domain.AccountKind
import com.steven.nightlybudget.domain.BudgetItem
import com.steven.nightlybudget.domain.CarCost
import com.steven.nightlybudget.domain.FillUp
import com.steven.nightlybudget.domain.Goal
import com.steven.nightlybudget.domain.Offer
import com.steven.nightlybudget.domain.Payout
import com.steven.nightlybudget.domain.PayoutTiming
import com.steven.nightlybudget.domain.Policy
import com.steven.nightlybudget.domain.Quest
import com.steven.nightlybudget.domain.Shift
import com.steven.nightlybudget.domain.ThemeMode
import com.steven.nightlybudget.domain.Tier
import java.time.DayOfWeek
import java.time.LocalDate

interface AppActions {
    fun saveAction(action: () -> Unit): Boolean
    fun setBalance(account: Account, cents: Long)

    /** Applies all four account balances at once so every tracker recomputes in one step. */
    fun setBalances(balances: Map<Account, Long>): Boolean
    fun completeSetup(
        days: Set<DayOfWeek>, gas: Long, food: Long, payoutDay: DayOfWeek, balances: Map<Account, Long>,
        firstBill: BudgetItem? = null,
    ): Boolean
    fun transfer(from: Account, to: Account, cents: Long, feeCents: Long = 0L): Boolean
    fun setAllowances(gasCents: Long, foodCents: Long)
    fun setCutoffHour(hour: Int)
    fun setCutoffTime(minuteOfDay: Int)
    fun setCutoffFollowsShiftEnd(follows: Boolean)

    /** Light, dark, or follow the phone. */
    fun setThemeMode(mode: ThemeMode)
    fun setAppearanceOptions(wallpaperColors: Boolean, reduceTransparency: Boolean)

    /** The paid tier; until billing is connected the Settings switch writes it. */
    fun setTier(tier: Tier)

    /** Writes the whole entitlement answer from Play Billing: tier, permanent features, trial end. */
    fun applyEntitlements(
        tier: Tier,
        permanent: Set<com.steven.nightlybudget.domain.ProFeature>,
        trialEndsAtMillis: Long,
    )

    fun setShiftMinutes(minutes: Int)
    fun setShiftStartHour(hour: Int)

    /** The usual shift start, at any time of day, as minutes after midnight. */
    fun setShiftStartTime(minuteOfDay: Int)

    /** The usual shift end, at any time of day, as minutes after midnight. */
    fun setShiftEndTime(minuteOfDay: Int)
    /** A recurring shift window for one weekday, independent of every other day's times. */
    fun setNightShiftWindow(day: DayOfWeek, startMinuteOfDay: Int, endMinuteOfDay: Int)
    /** Applies a newly chosen end time to the running session as well as future settings. */
    fun applyShiftEndToActiveShift(minuteOfDay: Int): Boolean
    fun toggleDrivingDay(day: DayOfWeek)
    fun setDrivingDays(days: Set<DayOfWeek>)
    fun setPayoutDay(day: DayOfWeek)

    /** Chooses one weekly app's payout weekday; null puts it back on the shared pay-week day. */
    fun setPayoutDayFor(platform: Account, day: DayOfWeek?)
    fun setBackupBalanceLimit(platform: Account, cents: Long)
    fun recordBackupAdvance(platform: Account, depositedTo: Account?, cents: Long): Boolean
    fun recordBackupRepayment(platform: Account, paidFrom: Account?, cents: Long): Boolean

    /** Records a repayment kept from [platform]'s pending payout; counts in Payout history. */
    fun recordBackupRepaymentFromPayout(platform: Account, cents: Long): Boolean
    fun setRemindersEnabled(enabled: Boolean)
    fun markOnboarded()
    fun setSkipped(date: LocalDate, skipped: Boolean)

    /** Adds or removes one date from the week without changing the weekly pattern. */
    fun setDrivenAnyway(date: LocalDate, driven: Boolean)

    /** Marks a range as planned time off, which carries nothing into the week after it. */
    fun setTimeOff(from: LocalDate, to: LocalDate, off: Boolean)

    fun addItem(item: BudgetItem)
    fun updateItem(item: BudgetItem)
    fun deleteItem(id: String)
    fun reserve(itemId: String, cents: Long)

    /** Gives part of a bill's envelope back to unassigned; the whole of it when [cents] is omitted. */
    fun releaseReservation(itemId: String, cents: Long = Long.MAX_VALUE)
    fun markPaid(itemId: String, allocations: Map<Account, Long>, paidOn: LocalDate): Boolean

    fun logShift(shift: Shift)
    fun logShifts(shifts: List<Shift>)
    fun importShifts(amends: List<Shift>, additions: List<Shift>): Boolean
    fun updateShift(shift: Shift)
    fun deleteShift(id: String)

    fun logOffer(offer: Offer)
    fun deleteOffer(id: String)

    /** A Spark or Flex block, with the app's own pay and time quote and what really happened. */
    fun logBlock(block: com.steven.nightlybudget.domain.GigBlock)
    fun updateBlock(block: com.steven.nightlybudget.domain.GigBlock)
    fun deleteBlock(id: String)

    /** Records a tank of gas; returns the undo label kept for it, or null when nothing was saved. */
    fun logFillUp(fillUp: FillUp): String?
    fun deleteFillUp(id: String)

    /** Saves a recommended offer floor: minimum $/mile, minimum $/hour and pickup cap. */
    fun applyOfferPolicy(policy: Policy)
    fun setAutoAcceptEnabled(enabled: Boolean)
    fun setMinAcceptancePercent(percent: Int)
    fun setPaceAlertEnabled(enabled: Boolean)
    fun setPaceAlertHour(hour: Int)
    fun setLiveNotificationEnabled(enabled: Boolean)
    fun setSecurityLockEnabled(enabled: Boolean)
    fun setSetAsideEnabled(enabled: Boolean)

    /** Hold platform money back until a payout actually lands. */
    fun setPendingEnabled(enabled: Boolean)

    /** Choose instant or weekly availability for one gig platform. */
    fun setPayoutTiming(platform: Account, timing: PayoutTiming)

    /** Saves what one instant cash-out costs on [platform]. 0 clears it. */
    fun setInstantPayoutFee(platform: Account, cents: Long)

    /** Show or hide one gig app in every picker; logged nights and balances are kept. */
    fun setPlatformEnabled(platform: Account, enabled: Boolean)

    /**
     * Adds a bank, cash or gig account of the driver's own. False when the name is blank or taken.
     * [institution] and [mask] are the optional bank name and last digits a Plaid link knows.
     */
    fun addAccount(
        label: String,
        kind: AccountKind,
        institution: String? = null,
        mask: String? = null,
    ): Boolean

    /** Renames an added account. False when the name is blank, taken, or unchanged. */
    fun renameAccount(account: Account, label: String): Boolean

    /**
     * Removes an added account once it pays no open bill and has no pending payout or advance.
     * When it still holds money, [moveTo] receives the whole balance in the same step.
     */
    fun removeAccount(account: Account, moveTo: Account? = null): Boolean

    /** Sets or clears the standing payout rule. A null [from] turns the rule off. */
    fun setAutoTransfer(from: Account?, to: Account?, percent: Int): Boolean

    /** Replaces all standing payout rules as one set. */
    fun setAutoTransfers(rules: List<AutoTransfer>): Boolean

    /** The payout arrived: pending platform money becomes spendable. */
    fun markPayoutLanded()

    /** Records all or part of one platform's weekly payout as landed. */
    fun markPayoutLanded(platform: Account, cents: Long)

    /** Holds a bill out of the nightly number without deleting it. */
    fun setPaused(itemId: String, paused: Boolean)

    /** Moves a repeat past the payment due now, counting it against the bill's own limit. */
    fun skipOccurrence(itemId: String)

    /** A one-off amount for the payment due now, cleared once it is paid. */
    fun setOnceAmount(itemId: String, cents: Long?)

    /** Accepts real balances after a reconciliation check and records the difference. */
    fun reconcile(actual: Map<Account, Long>)

    /** What the one-step money undo would put back, or null when there is nothing to undo. */
    fun moneyUndoLabel(): String?
    fun moneyUndoToken(): String?

    /**
     * Puts the accounts back before the last money move. Pass its token to bind the action to
     * that move. A null token puts back the current move.
     */
    fun undoMoneyMove(expected: String? = null): String?

    /** The car's own numbers: charger rate and efficiency, or a rental week's included miles. */
    fun setVehicle(
        electric: Boolean,
        kwhRateCents: Long,
        milesPerKwhTenths: Int,
        rentalMilesTenths: Int,
        rentalOverageCents: Long,
        carYearlyCents: Long,
        carYearlyMilesTenths: Int,
    )

    /** What an hour of the night is worth to the driver; 0 turns the grade off. */
    fun setNightFloor(cents: Long)

    /** The share of earnings held back for tax; 0 turns the envelope off. */
    fun setTaxPercent(percent: Int)

    /** The driver's own cents per mile for a mileage deduction; 0 turns it off. */
    fun setMileageRate(cents: Long)

    /** Records a tax payment that covers earnings through [paidThrough]. */
    fun recordTaxPayment(paidThrough: LocalDate)

    /** Whole miles between services, the odometer at the last one and its date. 0 turns it off. */
    fun setServiceTracking(intervalMiles: Int, lastServiceMiles: Int, lastServiceDate: LocalDate?)

    /** Reminder after a scheduled shift when no shift is logged for that date. */
    fun setLogNudgeEnabled(enabled: Boolean)

    /** Reminder on each weekly payout day when money is waiting. */
    fun setPayoutReminderEnabled(enabled: Boolean)

    /** Reminder seven days before each estimated tax deadline. */
    fun setTaxReminderEnabled(enabled: Boolean)

    /** Reminder three days before each open bill is due, naming what is still owed. */
    fun setBillReminderEnabled(enabled: Boolean)

    /** Weekly summary at 10:00 on the payout day with the finished pay week's totals. */
    fun setWeeklyRecapEnabled(enabled: Boolean)

    /** One dated cost the car needed: a repair, tyres, the insurance renewal. */
    fun addCarCost(cost: CarCost)
    fun deleteCarCost(id: String)

    /** A platform payout as it landed, so the logged nights can be checked against it. */
    fun addPayout(payout: Payout)
    fun deletePayout(id: String)

    /** Makes a bill's standing amount the price its last payments actually came to. */
    fun adoptPaidAmount(itemId: String, cents: Long)

    /** A goal is read from the nights since it started; adding one reserves nothing. */
    fun addGoal(goal: Goal)
    fun updateGoal(goal: Goal)
    fun deleteGoal(id: String)

    /** Marks a goal finished (or reopens it), so the plan stays about what is still being built. */
    fun closeGoal(id: String, closed: Boolean = true)
    /** Starts the clock. [minutes] is how long tonight runs; null takes the Settings figure. */
    fun startShift(minutes: Int? = null)
    fun stopShift()

    /** Pauses the shift timer for a break so the paused minutes never count as hours driven. */
    fun startBreak()
    fun endBreak()

    /** Adds a tip to tonight's shift for one platform, keeping it separate from the fares. */
    fun addTip(platform: Account, cents: Long)

    /**
     * Food bought on a night, written onto the row that already holds the night instead of going
     * through the shift dialog, which replaces it. With no night logged yet the cost stands alone,
     * which no night count reads as a night worked.
     */
    fun logFood(cents: Long, account: Account, night: LocalDate? = null)

    /**
     * Anything spent that is neither fuel nor food, charged to the account it came from. It is what
     * keeps the week's spending complete instead of a hand-edited balance hiding the money. Returns
     * the undo label kept for it, or null when nothing was saved.
     */
    fun logSpend(label: String, cents: Long, account: Account, night: LocalDate? = null): String?

    /**
     * A ride the passenger paid in cash. [cashCents] is the money in the hand; [fareCents] and
     * [uberCents] describe Uber's side and are optional — with them left out, Uber's cut stays on the
     * next payout instead of coming out of the balance here.
     */
    fun logCashRide(
        cashCents: Long,
        fareCents: Long = 0L,
        uberCents: Long = 0L,
        night: LocalDate? = null,
    )

    /**
     * An expense that is not a bill: a name, an amount and the night it is needed by. Passing an
     * account records one already paid instead, taking the money out of that account.
     */
    fun addExpense(
        name: String,
        cents: Long,
        dueDate: LocalDate,
        paidFrom: Account? = null,
    )

    /**
     * One fare (and its tip) typed straight into tonight, adding to the night already logged instead
     * of starting a second row. This is what the mounted screen and the shade both use.
     */
    fun quickLog(
        platform: Account,
        cents: Long,
        tipCents: Long = 0L,
        night: LocalDate? = null,
        atMinute: Int = -1,
    )

    /** Minutes the app may sit in the background before it asks for the phone lock again. */
    fun setAutoLockMinutes(minutes: Int)

    /**
     * Re-posts the number everywhere it is shown, without touching money. A phone left open or frozen
     * overnight can still be holding the previous night's figure; this is the way out of that.
     */
    fun refreshNight()

    fun addQuest(quest: Quest)
    fun updateQuest(quest: Quest)
    fun deleteQuest(id: String)

    fun loadDemo(): Boolean
    fun clearAll(): Boolean
    fun restoreSnapshot(name: String): Boolean

    /** Writes a named restore point from the current document. */
    fun saveRestorePoint(reason: String): Boolean

    /** Replaces the whole document, used when restoring a backup. Returns false if invalid. */
    fun replaceAll(state: com.steven.nightlybudget.domain.AppState): Boolean

    /** Replaces the document from a backup, keeping the old one as an undo point. */
    fun importBackup(state: com.steven.nightlybudget.domain.AppState): Boolean

    /** Puts back what was there before the last restore or import. */
    fun undoLastRestore(): Boolean
}

object NoopActions : AppActions {
    override fun completeSetup(
        days: Set<DayOfWeek>, gas: Long, food: Long, payoutDay: DayOfWeek, balances: Map<Account, Long>,
        firstBill: BudgetItem?,
    ): Boolean = true
    override fun setBalance(account: Account, cents: Long) = Unit
    override fun setBalances(balances: Map<Account, Long>) = true
    override fun transfer(from: Account, to: Account, cents: Long, feeCents: Long): Boolean = false
    override fun setAllowances(gasCents: Long, foodCents: Long) = Unit
    override fun setCutoffHour(hour: Int) = Unit
    override fun setCutoffTime(minuteOfDay: Int) = Unit
    override fun setCutoffFollowsShiftEnd(follows: Boolean) = Unit
    override fun setThemeMode(mode: ThemeMode) = Unit
    override fun setAppearanceOptions(wallpaperColors: Boolean, reduceTransparency: Boolean) = Unit
    override fun setTier(tier: Tier) = Unit
    override fun applyEntitlements(
        tier: Tier,
        permanent: Set<com.steven.nightlybudget.domain.ProFeature>,
        trialEndsAtMillis: Long,
    ) = Unit
    override fun setShiftMinutes(minutes: Int) = Unit
    override fun setShiftStartHour(hour: Int) = Unit
    override fun setShiftStartTime(minuteOfDay: Int) = Unit
    override fun setShiftEndTime(minuteOfDay: Int) = Unit
    override fun setNightShiftWindow(day: DayOfWeek, startMinuteOfDay: Int, endMinuteOfDay: Int) = Unit
    override fun applyShiftEndToActiveShift(minuteOfDay: Int) = false
    override fun toggleDrivingDay(day: DayOfWeek) = Unit
    override fun setDrivingDays(days: Set<DayOfWeek>) = Unit
    override fun setPayoutDay(day: DayOfWeek) = Unit
    override fun setPayoutDayFor(platform: Account, day: DayOfWeek?) = Unit
    override fun setBackupBalanceLimit(platform: Account, cents: Long) = Unit
    override fun recordBackupAdvance(platform: Account, depositedTo: Account?, cents: Long): Boolean = false
    override fun recordBackupRepayment(platform: Account, paidFrom: Account?, cents: Long): Boolean = false
    override fun recordBackupRepaymentFromPayout(platform: Account, cents: Long): Boolean = false
    override fun setRemindersEnabled(enabled: Boolean) = Unit
    override fun markOnboarded() = Unit
    override fun setSkipped(date: LocalDate, skipped: Boolean) = Unit
    override fun setDrivenAnyway(date: LocalDate, driven: Boolean) = Unit
    override fun setTimeOff(from: LocalDate, to: LocalDate, off: Boolean) = Unit
    override fun addItem(item: BudgetItem) = Unit
    override fun updateItem(item: BudgetItem) = Unit
    override fun deleteItem(id: String) = Unit
    override fun reserve(itemId: String, cents: Long) = Unit
    override fun releaseReservation(itemId: String, cents: Long) = Unit
    override fun markPaid(itemId: String, allocations: Map<Account, Long>, paidOn: LocalDate): Boolean = true
    override fun saveAction(action: () -> Unit) = false
    override fun logShift(shift: Shift) = Unit
    override fun logShifts(shifts: List<Shift>) = Unit
    override fun importShifts(amends: List<Shift>, additions: List<Shift>) = false
    override fun updateShift(shift: Shift) = Unit
    override fun deleteShift(id: String) = Unit
    override fun logOffer(offer: Offer) = Unit
    override fun deleteOffer(id: String) = Unit
    override fun logBlock(block: com.steven.nightlybudget.domain.GigBlock) = Unit
    override fun updateBlock(block: com.steven.nightlybudget.domain.GigBlock) = Unit
    override fun deleteBlock(id: String) = Unit
    override fun logFillUp(fillUp: FillUp): String? = null
    override fun deleteFillUp(id: String) = Unit
    override fun applyOfferPolicy(policy: Policy) = Unit
    override fun setAutoAcceptEnabled(enabled: Boolean) = Unit
    override fun setMinAcceptancePercent(percent: Int) = Unit
    override fun setPaceAlertEnabled(enabled: Boolean) = Unit
    override fun setPaceAlertHour(hour: Int) = Unit
    override fun setLiveNotificationEnabled(enabled: Boolean) = Unit
    override fun setSecurityLockEnabled(enabled: Boolean) = Unit
    override fun setSetAsideEnabled(enabled: Boolean) = Unit
    override fun setPendingEnabled(enabled: Boolean) = Unit
    override fun setPayoutTiming(platform: Account, timing: PayoutTiming) = Unit
    override fun setInstantPayoutFee(platform: Account, cents: Long) = Unit
    override fun setPlatformEnabled(platform: Account, enabled: Boolean) = Unit
    override fun addAccount(label: String, kind: AccountKind, institution: String?, mask: String?): Boolean = false
    override fun renameAccount(account: Account, label: String): Boolean = false
    override fun removeAccount(account: Account, moveTo: Account?): Boolean = false
    override fun setAutoTransfer(from: Account?, to: Account?, percent: Int): Boolean = false
    override fun setAutoTransfers(rules: List<AutoTransfer>): Boolean = false
    override fun markPayoutLanded() = Unit
    override fun markPayoutLanded(platform: Account, cents: Long) = Unit
    override fun setPaused(itemId: String, paused: Boolean) = Unit
    override fun skipOccurrence(itemId: String) = Unit
    override fun setOnceAmount(itemId: String, cents: Long?) = Unit
    override fun reconcile(actual: Map<Account, Long>) = Unit
    override fun moneyUndoLabel(): String? = null
    override fun moneyUndoToken(): String? = null
    override fun undoMoneyMove(expected: String?): String? = null
    override fun setVehicle(
        electric: Boolean,
        kwhRateCents: Long,
        milesPerKwhTenths: Int,
        rentalMilesTenths: Int,
        rentalOverageCents: Long,
        carYearlyCents: Long,
        carYearlyMilesTenths: Int,
    ) = Unit
    override fun setNightFloor(cents: Long) = Unit
    override fun setTaxPercent(percent: Int) = Unit
    override fun setMileageRate(cents: Long) = Unit
    override fun recordTaxPayment(paidThrough: LocalDate) = Unit
    override fun setServiceTracking(intervalMiles: Int, lastServiceMiles: Int, lastServiceDate: LocalDate?) = Unit
    override fun setLogNudgeEnabled(enabled: Boolean) = Unit
    override fun setPayoutReminderEnabled(enabled: Boolean) = Unit
    override fun setTaxReminderEnabled(enabled: Boolean) = Unit
    override fun setBillReminderEnabled(enabled: Boolean) = Unit
    override fun setWeeklyRecapEnabled(enabled: Boolean) = Unit
    override fun addCarCost(cost: CarCost) = Unit
    override fun deleteCarCost(id: String) = Unit
    override fun addPayout(payout: Payout) = Unit
    override fun deletePayout(id: String) = Unit
    override fun adoptPaidAmount(itemId: String, cents: Long) = Unit
    override fun addGoal(goal: Goal) = Unit
    override fun updateGoal(goal: Goal) = Unit
    override fun deleteGoal(id: String) = Unit
    override fun closeGoal(id: String, closed: Boolean) = Unit
    override fun startShift(minutes: Int?) = Unit
    override fun stopShift() = Unit
    override fun startBreak() = Unit
    override fun endBreak() = Unit
    override fun addTip(platform: Account, cents: Long) = Unit
    override fun logFood(cents: Long, account: Account, night: LocalDate?) = Unit
    override fun logSpend(label: String, cents: Long, account: Account, night: LocalDate?): String? = null
    override fun logCashRide(cashCents: Long, fareCents: Long, uberCents: Long, night: LocalDate?) = Unit
    override fun addExpense(name: String, cents: Long, dueDate: LocalDate, paidFrom: Account?) = Unit
    override fun quickLog(
        platform: Account,
        cents: Long,
        tipCents: Long,
        night: LocalDate?,
        atMinute: Int,
    ) = Unit
    override fun setAutoLockMinutes(minutes: Int) = Unit
    override fun refreshNight() = Unit
    override fun addQuest(quest: Quest) = Unit
    override fun updateQuest(quest: Quest) = Unit
    override fun deleteQuest(id: String) = Unit
    override fun loadDemo(): Boolean = true
    override fun clearAll(): Boolean = true
    override fun restoreSnapshot(name: String): Boolean = true
    override fun saveRestorePoint(reason: String): Boolean = true
    override fun replaceAll(state: com.steven.nightlybudget.domain.AppState): Boolean = true
    override fun importBackup(state: com.steven.nightlybudget.domain.AppState): Boolean = true
    override fun undoLastRestore(): Boolean = true
}

/** Capture the current move before showing an Undo action. */
fun AppActions.moneyUndoAction(): () -> Unit {
    val token = moneyUndoToken()
    return { if (token != null) undoMoneyMove(token); Unit }
}
