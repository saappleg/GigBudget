package com.steven.nightlybudget.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.steven.nightlybudget.data.BudgetRepository
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AutoTransfer
import com.steven.nightlybudget.domain.AccountKind
import com.steven.nightlybudget.domain.AppState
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
import kotlinx.coroutines.flow.StateFlow
import java.time.DayOfWeek
import java.time.LocalDate

class BudgetViewModel(private val repository: BudgetRepository) : ViewModel(), AppActions {

    val state: StateFlow<AppState> = repository.state
    val saveError: StateFlow<String?> = repository.saveError
    fun clearSaveError() = repository.clearSaveError()

    override fun setBalance(account: Account, cents: Long) = repository.setBalance(account, cents)

    override fun setBalances(balances: Map<Account, Long>) = repository.setBalances(balances)

    override fun completeSetup(
        days: Set<DayOfWeek>, gas: Long, food: Long, payoutDay: DayOfWeek, balances: Map<Account, Long>,
        firstBill: BudgetItem?,
    ) = repository.completeSetup(days, gas, food, payoutDay, balances, firstBill)

    override fun transfer(from: Account, to: Account, cents: Long, feeCents: Long): Boolean =
        repository.transfer(from, to, cents, feeCents)

    override fun setAllowances(gasCents: Long, foodCents: Long) = repository.setAllowances(gasCents, foodCents)

    override fun setCutoffHour(hour: Int) = repository.setCutoffHour(hour)
    override fun setCutoffTime(minuteOfDay: Int) = repository.setCutoffTime(minuteOfDay)
    override fun setCutoffFollowsShiftEnd(follows: Boolean) = repository.setCutoffFollowsShiftEnd(follows)

    override fun setThemeMode(mode: ThemeMode) = repository.setThemeMode(mode)
    override fun setAppearanceOptions(wallpaperColors: Boolean, reduceTransparency: Boolean) =
        repository.setAppearanceOptions(wallpaperColors, reduceTransparency)

    override fun setTier(tier: Tier) = repository.setTier(tier)

    override fun applyEntitlements(
        tier: Tier,
        permanent: Set<com.steven.nightlybudget.domain.ProFeature>,
        trialEndsAtMillis: Long,
    ) = repository.applyEntitlements(tier, permanent, trialEndsAtMillis)

    override fun setShiftMinutes(minutes: Int) = repository.setShiftMinutes(minutes)

    override fun setShiftStartHour(hour: Int) = repository.setShiftStartHour(hour)

    override fun setShiftStartTime(minuteOfDay: Int) = repository.setShiftStartTime(minuteOfDay)

    override fun setShiftEndTime(minuteOfDay: Int) = repository.setShiftEndTime(minuteOfDay)

    override fun setNightShiftWindow(day: DayOfWeek, startMinuteOfDay: Int, endMinuteOfDay: Int) =
        repository.setNightShiftWindow(day, startMinuteOfDay, endMinuteOfDay)

    override fun applyShiftEndToActiveShift(minuteOfDay: Int) =
        repository.applyShiftEndToActiveShift(minuteOfDay)

    override fun toggleDrivingDay(day: DayOfWeek) = repository.toggleDrivingDay(day)

    override fun setDrivingDays(days: Set<DayOfWeek>) = repository.setDrivingDays(days)

    override fun setPayoutDay(day: DayOfWeek) = repository.setPayoutDay(day)

    override fun setPayoutDayFor(platform: Account, day: DayOfWeek?) =
        repository.setPayoutDayFor(platform, day)

    override fun setBackupBalanceLimit(platform: Account, cents: Long) =
        repository.setBackupBalanceLimit(platform, cents)

    override fun recordBackupAdvance(platform: Account, depositedTo: Account?, cents: Long): Boolean =
        repository.recordBackupAdvance(platform, depositedTo, cents)

    override fun recordBackupRepayment(platform: Account, paidFrom: Account?, cents: Long): Boolean =
        repository.recordBackupRepayment(platform, paidFrom, cents)

    override fun recordBackupRepaymentFromPayout(platform: Account, cents: Long): Boolean =
        repository.recordBackupRepaymentFromPayout(platform, cents)

    override fun setRemindersEnabled(enabled: Boolean) = repository.setRemindersEnabled(enabled)

    override fun markOnboarded() = repository.markOnboarded()

    override fun setSkipped(date: LocalDate, skipped: Boolean) = repository.setSkipped(date, skipped)
    override fun setDrivenAnyway(date: LocalDate, driven: Boolean) =
        repository.setDrivenAnyway(date, driven)

    override fun setTimeOff(from: LocalDate, to: LocalDate, off: Boolean) =
        repository.setTimeOff(from, to, off)

    override fun addItem(item: BudgetItem) = repository.addItem(item)

    override fun updateItem(item: BudgetItem) = repository.updateItem(item)

    override fun deleteItem(id: String) = repository.deleteItem(id)

    override fun reserve(itemId: String, cents: Long) = repository.reserve(itemId, cents)

    override fun releaseReservation(itemId: String, cents: Long) =
        repository.releaseReservation(itemId, cents)

    override fun markPaid(itemId: String, allocations: Map<Account, Long>, paidOn: LocalDate): Boolean =
        repository.markPaid(itemId, allocations, paidOn)

    override fun saveAction(action: () -> Unit): Boolean = repository.saveAction(action)

    override fun logShift(shift: Shift) = repository.logShift(shift)

    override fun logShifts(shifts: List<Shift>) = repository.logShifts(shifts)

    override fun importShifts(amends: List<Shift>, additions: List<Shift>): Boolean =
        repository.importShifts(amends, additions)

    override fun updateShift(shift: Shift) = repository.updateShift(shift)

    override fun deleteShift(id: String) = repository.deleteShift(id)

    override fun logOffer(offer: Offer) = repository.logOffer(offer)

    override fun logBlock(block: com.steven.nightlybudget.domain.GigBlock) =
        repository.logBlock(block)

    override fun updateBlock(block: com.steven.nightlybudget.domain.GigBlock) =
        repository.updateBlock(block)

    override fun deleteBlock(id: String) = repository.deleteBlock(id)

    override fun deleteOffer(id: String) = repository.deleteOffer(id)

    override fun logFillUp(fillUp: FillUp) = repository.logFillUp(fillUp)

    override fun deleteFillUp(id: String) = repository.deleteFillUp(id)

    override fun applyOfferPolicy(policy: Policy) = repository.applyOfferPolicy(policy)

    override fun setAutoAcceptEnabled(enabled: Boolean) = repository.setAutoAcceptEnabled(enabled)

    override fun setMinAcceptancePercent(percent: Int) = repository.setMinAcceptancePercent(percent)

    override fun setPaceAlertEnabled(enabled: Boolean) = repository.setPaceAlertEnabled(enabled)

    override fun setPaceAlertHour(hour: Int) = repository.setPaceAlertHour(hour)

    override fun setLiveNotificationEnabled(enabled: Boolean) =
        repository.setLiveNotificationEnabled(enabled)

    override fun setSecurityLockEnabled(enabled: Boolean) = repository.setSecurityLockEnabled(enabled)

    override fun setSetAsideEnabled(enabled: Boolean) = repository.setSetAsideEnabled(enabled)

    override fun setPendingEnabled(enabled: Boolean) = repository.setPendingEnabled(enabled)

    override fun setPayoutTiming(platform: Account, timing: PayoutTiming) =
        repository.setPayoutTiming(platform, timing)

    override fun setInstantPayoutFee(platform: Account, cents: Long) =
        repository.setInstantPayoutFee(platform, cents)

    override fun setPlatformEnabled(platform: Account, enabled: Boolean) =
        repository.setPlatformEnabled(platform, enabled)

    override fun addAccount(label: String, kind: AccountKind, institution: String?, mask: String?): Boolean =
        repository.addAccount(label, kind, institution, mask)

    override fun renameAccount(account: Account, label: String): Boolean =
        repository.renameAccount(account, label)

    override fun removeAccount(account: Account, moveTo: Account?): Boolean =
        repository.removeAccount(account, moveTo)

    override fun setAutoTransfer(from: Account?, to: Account?, percent: Int): Boolean =
        repository.setAutoTransfer(from, to, percent)

    override fun setAutoTransfers(rules: List<AutoTransfer>): Boolean =
        repository.setAutoTransfers(rules)

    override fun markPayoutLanded() = repository.markPayoutLanded()

    override fun markPayoutLanded(platform: Account, cents: Long) =
        repository.markPayoutLanded(platform, cents)

    override fun setPaused(itemId: String, paused: Boolean) = repository.setPaused(itemId, paused)

    override fun skipOccurrence(itemId: String) = repository.skipOccurrence(itemId)

    override fun setOnceAmount(itemId: String, cents: Long?) = repository.setOnceAmount(itemId, cents)

    override fun reconcile(actual: Map<Account, Long>) = repository.reconcile(actual)

    override fun moneyUndoLabel(): String? = repository.moneyUndoLabel()

    override fun moneyUndoToken(): String? = repository.moneyUndoToken()

    override fun undoMoneyMove(expected: String?): String? = repository.undoMoneyMove(expected)

    override fun setVehicle(
        electric: Boolean,
        kwhRateCents: Long,
        milesPerKwhTenths: Int,
        rentalMilesTenths: Int,
        rentalOverageCents: Long,
        carYearlyCents: Long,
        carYearlyMilesTenths: Int,
    ) = repository.setVehicle(
        electric = electric,
        kwhRateCents = kwhRateCents,
        milesPerKwhTenths = milesPerKwhTenths,
        rentalMilesTenths = rentalMilesTenths,
        rentalOverageCents = rentalOverageCents,
        carYearlyCents = carYearlyCents,
        carYearlyMilesTenths = carYearlyMilesTenths,
    )

    override fun setNightFloor(cents: Long) = repository.setNightFloor(cents)

    override fun setTaxPercent(percent: Int) = repository.setTaxPercent(percent)

    override fun setMileageRate(cents: Long) = repository.setMileageRate(cents)

    override fun recordTaxPayment(paidThrough: LocalDate) = repository.recordTaxPayment(paidThrough)

    override fun setServiceTracking(
        intervalMiles: Int,
        lastServiceMiles: Int,
        lastServiceDate: LocalDate?,
    ) = repository.setServiceTracking(intervalMiles, lastServiceMiles, lastServiceDate)

    override fun setLogNudgeEnabled(enabled: Boolean) = repository.setLogNudgeEnabled(enabled)

    override fun setPayoutReminderEnabled(enabled: Boolean) =
        repository.setPayoutReminderEnabled(enabled)

    override fun setTaxReminderEnabled(enabled: Boolean) =
        repository.setTaxReminderEnabled(enabled)

    override fun setBillReminderEnabled(enabled: Boolean) =
        repository.setBillReminderEnabled(enabled)

    override fun setWeeklyRecapEnabled(enabled: Boolean) =
        repository.setWeeklyRecapEnabled(enabled)

    override fun addCarCost(cost: CarCost) = repository.addCarCost(cost)

    override fun deleteCarCost(id: String) = repository.deleteCarCost(id)

    override fun addPayout(payout: Payout) = repository.addPayout(payout)

    override fun deletePayout(id: String) = repository.deletePayout(id)

    override fun adoptPaidAmount(itemId: String, cents: Long) =
        repository.adoptPaidAmount(itemId, cents)

    override fun addGoal(goal: Goal) = repository.addGoal(goal)

    override fun updateGoal(goal: Goal) = repository.updateGoal(goal)

    override fun deleteGoal(id: String) = repository.deleteGoal(id)
    override fun closeGoal(id: String, closed: Boolean) = repository.closeGoal(id, closed)

    override fun startShift(minutes: Int?) = repository.startShift(minutes)

    override fun stopShift() = repository.stopShift()

    override fun startBreak() = repository.startBreak()

    override fun endBreak() = repository.endBreak()

    override fun addTip(platform: Account, cents: Long) { repository.quickLog(platform, 0L, cents) }

    override fun logFood(cents: Long, account: Account, night: LocalDate?) =
        repository.logFood(cents, account, night)

    override fun logSpend(label: String, cents: Long, account: Account, night: LocalDate?) =
        repository.logSpend(label, cents, account, night)

    override fun logCashRide(cashCents: Long, fareCents: Long, uberCents: Long, night: LocalDate?) =
        repository.logCashRide(cashCents, fareCents, uberCents, night)

    override fun addExpense(name: String, cents: Long, dueDate: LocalDate, paidFrom: Account?) =
        repository.addExpense(name, cents, dueDate, paidFrom)

    override fun quickLog(
        platform: Account,
        cents: Long,
        tipCents: Long,
        night: LocalDate?,
        atMinute: Int,
    ) { repository.quickLog(platform, cents, tipCents, night, atMinute) }

    override fun setAutoLockMinutes(minutes: Int) = repository.setAutoLockMinutes(minutes)

    override fun refreshNight() = repository.refreshNight()

    override fun addQuest(quest: Quest) = repository.addQuest(quest)

    override fun updateQuest(quest: Quest) = repository.updateQuest(quest)

    override fun deleteQuest(id: String) = repository.deleteQuest(id)

    override fun loadDemo(): Boolean = repository.loadDemo()

    override fun clearAll(): Boolean = repository.clearAll()

    override fun restoreSnapshot(name: String): Boolean = repository.restoreSnapshot(name)

    override fun saveRestorePoint(reason: String): Boolean = repository.saveRestorePoint(reason)

    override fun replaceAll(state: AppState): Boolean = repository.replaceAll(state)

    override fun importBackup(state: AppState): Boolean = repository.importBackup(state)

    override fun undoLastRestore(): Boolean = repository.undoLastRestore()

    companion object {
        fun factory(context: Context): ViewModelProvider.Factory = viewModelFactory {
            initializer { BudgetViewModel(BudgetRepository.get(context)) }
        }
    }
}
