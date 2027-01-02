package com.steven.nightlybudget.data

import android.content.Context
import com.steven.nightlybudget.reminders.BillReminderAlarm
import com.steven.nightlybudget.reminders.Reminders
import com.steven.nightlybudget.reminders.WeeklyRecapAlarm
import com.steven.nightlybudget.reminders.ShiftEndAlarm
import com.steven.nightlybudget.reminders.TargetBoundaryAlarm
import com.steven.nightlybudget.reminders.TonightTileService
import com.steven.nightlybudget.widget.QuickShortcuts
import com.steven.nightlybudget.widget.WidgetUpdater
import com.steven.nightlybudget.domain.AutoTransfer
import com.steven.nightlybudget.domain.AutoTransfers
import com.steven.nightlybudget.domain.MoneyActivity
import com.steven.nightlybudget.domain.Quest
import com.steven.nightlybudget.reminders.LiveTonight
import java.util.UUID
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AccountKind
import com.steven.nightlybudget.domain.BackupBalancePrograms
import com.steven.nightlybudget.domain.BackupRepayment
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.withDeviceAccessFrom
import com.steven.nightlybudget.domain.Blank
import com.steven.nightlybudget.domain.BudgetItem
import com.steven.nightlybudget.domain.CarCost
import com.steven.nightlybudget.domain.CashRide
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.DomainText
import com.steven.nightlybudget.domain.Demo
import com.steven.nightlybudget.domain.FareEntry
import com.steven.nightlybudget.domain.FillUp
import com.steven.nightlybudget.domain.Goal
import com.steven.nightlybudget.domain.Offer
import com.steven.nightlybudget.domain.Payout
import com.steven.nightlybudget.domain.PayoutTiming
import com.steven.nightlybudget.domain.MAX_INSTANT_PAYOUT_FEE_CENTS
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.NightCost
import com.steven.nightlybudget.domain.NightRollover
import com.steven.nightlybudget.domain.Policy
import com.steven.nightlybudget.domain.QuickLog
import com.steven.nightlybudget.domain.Recurrence
import com.steven.nightlybudget.domain.SetAside
import com.steven.nightlybudget.domain.Repeat
import com.steven.nightlybudget.domain.Shift
import com.steven.nightlybudget.domain.ShiftClock
import com.steven.nightlybudget.domain.ShiftSchedule
import com.steven.nightlybudget.domain.ShiftProjection
import com.steven.nightlybudget.domain.ShiftWindow
import com.steven.nightlybudget.domain.ThemeMode
import com.steven.nightlybudget.domain.Tier
import com.steven.nightlybudget.domain.Shifts
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

class BudgetRepository internal constructor(private val context: Context) {

    // Set-aside claims are read against the money that is really in the accounts, including a
    // document written before that rule existed.
    private val _state = MutableStateFlow(SetAside.fit(BudgetStore.load(context)))
    val state: StateFlow<AppState> = _state.asStateFlow()
    private val _saveError = MutableStateFlow<String?>(null)
    val saveError: StateFlow<String?> = _saveError.asStateFlow()
    fun clearSaveError() { _saveError.value = null }

    /** Runs one synchronous write and reports whether it reached the saved document. */
    @Synchronized
    fun saveAction(action: () -> Unit): Boolean {
        val before = _state.value
        action()
        if (_state.value !== before) return true
        if (_saveError.value == null) {
            _saveError.value = DomainText.t(
                "No change was saved. Check the details and try again.",
                "No se guardó ningún cambio. Revisa los datos e inténtalo de nuevo.",
            )
        }
        return false
    }

    init {
        migrateActiveShiftClock()
        reconcileExpiredShift()
        com.steven.nightlybudget.reminders.ShiftEndAlarm.sync(context, _state.value)
        TargetBoundaryAlarm.sync(context, _state.value)
        NightlyMathCheck.run(context, _state.value)
        // Added gig apps get launcher long-press shortcuts even on the first open after upgrade.
        runCatching { QuickShortcuts.sync(context, _state.value) }
    }

    /** An alarm can be delayed by Android or lost during a force-stop; reconcile from disk on open. */
    fun reconcileExpiredShift(): Boolean {
        val state = _state.value
        val deadline = state.activeShiftEndAtMillis
        if (state.activeShiftStartedAt != null && deadline > 0L && System.currentTimeMillis() >= deadline) {
            stopShift(state.activeShiftSessionId, deadline)
            return true
        }
        com.steven.nightlybudget.reminders.ShiftEndAlarm.sync(context, state)
        TargetBoundaryAlarm.sync(context, state)
        return false
    }

    /** Reload the saved document before rebuilding system surfaces after a clock or boot event. */
    fun reloadFromDisk(): AppState {
        _state.value = SetAside.fit(BudgetStore.load(context))
        migrateActiveShiftClock()
        return _state.value
    }

    /** Older builds saved only a duration. Preserve that timer's original end on its first upgrade. */
    private fun migrateActiveShiftClock() {
        val state = _state.value
        val startedAt = state.activeShiftStartedAt ?: return
        if (state.activeShiftEndAtMillis > 0L && !state.activeShiftSessionId.isNullOrBlank()) return
        val duration = (state.activeShiftMinutes.takeIf { it > 0 } ?: state.settings.shiftMinutes)
            .coerceIn(1, 1_440)
        val migrated = state.copy(
            activeShiftSessionId = state.activeShiftSessionId ?: UUID.randomUUID().toString(),
            activeShiftEndAtMillis = state.activeShiftEndAtMillis.takeIf { it > 0L }
                ?: startedAt + duration * 60_000L,
        )
        if (BudgetStore.save(context, migrated)) _state.value = migrated
    }

    /**
     * The one-step undo behind the money moves. Marking a bill paid, landing a payout, reconciling
     * or saving balances all change real accounts in one gesture; the document from just before the
     * gesture is kept here so a mis-tap can be put back without opening a restore point.
     */
    private data class MoneyMove(val id: String, val label: String, val before: AppState)

    @Volatile
    private var lastMoneyMove: MoneyMove? = null

    /** What an Undo would reverse, or null when there is nothing to put back. */
    fun moneyUndoLabel(): String? = lastMoneyMove?.label

    fun moneyUndoToken(): String? = lastMoneyMove?.id

    /**
     * Puts the document back the way it was before the last money move. Any other write drops the
     * step first, so this can never quietly roll back a night that was logged afterwards.
     *
     * [expected] binds a snackbar's Undo to the move it was shown for: when another money move has
     * replaced it since, this leaves the newer move alone for the Money card's own Undo.
     */
    @Synchronized
    fun undoMoneyMove(expected: String? = null): String? {
        val move = lastMoneyMove ?: return null
        if (expected != null && move.id != expected && move.label != expected) return null
        lastMoneyMove = null
        if (!commit(move.before)) {
            lastMoneyMove = move
            return null
        }
        return move.label
    }

    private fun rememberMoneyMove(label: String, before: AppState) {
        lastMoneyMove = MoneyMove(UUID.randomUUID().toString(), label, before)
    }

    @Synchronized
    fun update(
        description: String = DomainText.t("Balance adjustment", "Ajuste de saldo"),
        recordActivity: Boolean = true,
        /** Set when the movement belongs to one bill, so that bill can show its own history. */
        itemId: String? = null,
        recordActivityWithoutBalanceChanges: Boolean = false,
        /** Shared instant for the timer start and the budget-night snapshot. */
        atMillis: Long? = null,
        /** Marks a balance edit, not money earned or spent, so the kept total leaves it out. */
        adjustment: Boolean = false,
        transform: (AppState) -> AppState,
    ) {
        // Anything else that writes makes the last money move no longer the last thing that happened.
        lastMoneyMove = null
        val previous = _state.value
        // Money that leaves an account has to leave the envelopes with it, or a bill reads as
        // funded by money that is gone and the week comes up short. Every write goes through here,
        // so a withdrawal, a spend the app did not see and a balance typed down all trim in one
        // place.
        val nowMillis = atMillis ?: System.currentTimeMillis()
        val at = java.time.Instant.ofEpochMilli(nowMillis)
            .atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
        val transformed = NightRollover.record(previous, transform(previous), at, nowMillis)
        var next = SetAside.fit(transformed)
        // Account equality is id-only, so a rename leaves the two states equal by data class;
        // compare the saved labels too, or the new name would never be written.
        val renamed = next.settings.customAccounts.map { it.id to it.label } !=
            previous.settings.customAccounts.map { it.id to it.label }
        if (next == previous && !renamed) return
        val changes = (previous.allAccounts() + next.allAccounts()).distinct()
            .associateWith { next.balance(it) - previous.balance(it) }
            .filterValues { it != 0L }
        // The fit above can take money out of a bill's envelope without an account moving at all.
        // That used to be silent: the bill simply stopped being funded. Every trim now gets its own
        // line, named after the bill, so the plan never changes behind the driver's back.
        val trimmed = if (next === transformed) emptyList() else next.items.mapNotNull { item ->
            val held = transformed.items.firstOrNull { it.id == item.id }?.setAsideCents ?: 0L
            val cut = held - item.setAsideCents
            if (cut > 0L) item to cut else null
        }
        val events = buildList {
            if (recordActivity && (changes.isNotEmpty() || recordActivityWithoutBalanceChanges)) {
                add(MoneyActivity(
                    id = UUID.randomUUID().toString(),
                    recordedAtMillis = System.currentTimeMillis(),
                    description = description,
                    changes = changes,
                    itemId = itemId,
                    recordWithoutBalanceChanges = changes.isEmpty(),
                    adjustment = adjustment,
                ))
            }
            trimmed.forEach { (item, cut) ->
                add(MoneyActivity(
                    id = UUID.randomUUID().toString(),
                    recordedAtMillis = System.currentTimeMillis(),
                    description = DomainText.t(
                        "${Money.format(cut)} came out of ${item.name}: the accounts no " +
                            "longer cover what was held for it",
                        "${Money.format(cut)} salió de ${item.name}: las cuentas ya no " +
                            "cubren lo que estaba reservado para eso",
                    ),
                    changes = emptyMap(),
                    itemId = item.id,
                ))
            }
        }
        if (events.isNotEmpty()) next = next.copy(activity = events + previous.activity)
        if (!BudgetStore.save(context, next)) {
            _saveError.value = DomainText.t(
            "Could not save this change. Your previous budget is safe. Free some storage and try again.",
            "No se pudo guardar este cambio. Tu presupuesto anterior está a salvo. Libera espacio e inténtalo de nuevo.",
        )
            AppLog.record(context, "save", "write refused; previous document kept")
            return
        }
        _saveError.value = null
        _state.value = next
        ShiftEndAlarm.sync(context, next)
        TargetBoundaryAlarm.sync(context, next)
        // A trim is a change to the plan even though no balance moved, so it is put back with the
        // same one-step undo as a mis-tapped payment.
        if (trimmed.isNotEmpty()) rememberMoneyMove(DomainText.t("Set-aside trimmed to the money on hand", "Reserva reducida al dinero disponible"), previous)
        WidgetUpdater.request(context)
        TonightTileService.refresh(context)
        LiveTonight.sync(context, next)
        val gigShortcutKey = { s: AppState -> s.settings.customAccounts.filter { it.gig }.map { it.id to it.label } }
        if (gigShortcutKey(next) != gigShortcutKey(previous)) {
            runCatching { QuickShortcuts.sync(context, next) }
        }
        if (next.settings.remindersEnabled != previous.settings.remindersEnabled ||
            next.settings.startMinuteOfDay != previous.settings.startMinuteOfDay ||
            next.settings.nightShiftWindows != previous.settings.nightShiftWindows ||
            next.settings.drivingDays != previous.settings.drivingDays ||
            next.settings.logNudgeEnabled != previous.settings.logNudgeEnabled ||
            next.settings.payoutReminderEnabled != previous.settings.payoutReminderEnabled ||
            next.settings.taxReminderEnabled != previous.settings.taxReminderEnabled ||
            next.settings.payoutDay != previous.settings.payoutDay ||
            next.settings.payoutDays != previous.settings.payoutDays ||
            next.settings.payoutTimings != previous.settings.payoutTimings ||
            next.settings.pendingEnabled != previous.settings.pendingEnabled ||
            next.settings.enabledPlatforms != previous.settings.enabledPlatforms ||
            next.settings.customAccounts != previous.settings.customAccounts ||
            next.settings.taxPercent != previous.settings.taxPercent) {
            Reminders.sync(
                context,
                next.settings.remindersEnabled,
                next.settings,
            )
        }
        if (next.settings.billReminderEnabled != previous.settings.billReminderEnabled ||
            next.items != previous.items) {
            runCatching { BillReminderAlarm.sync(context, next) }
                .onFailure { AppLog.record(context, "bill reminder alarm", it) }
        }
        if (next.settings.weeklyRecapEnabled != previous.settings.weeklyRecapEnabled ||
            next.settings.payoutDay != previous.settings.payoutDay) {
            runCatching { WeeklyRecapAlarm.sync(context, next.settings) }
                .onFailure { AppLog.record(context, "weekly summary alarm", it) }
        }
        val entitlementKey = { s: AppState ->
            listOf(s.settings.tier, s.settings.unlockedFeatures, s.settings.trialEndsAtMillis)
        }
        if (entitlementKey(next) != entitlementKey(previous)) {
            runCatching { BackupScheduler.sync(context) }
        }
        if (next.settings.paceAlertEnabled != previous.settings.paceAlertEnabled ||
            next.settings.paceAlertHour != previous.settings.paceAlertHour ||
            next.settings.remindersEnabled != previous.settings.remindersEnabled) {
            Reminders.syncPace(
                context,
                next.settings.paceAlertEnabled,
                next.settings.paceAlertHour,
            )
        }
        if (next.settings.remindersEnabled != previous.settings.remindersEnabled ||
            next.settings.cutoffMinuteOfDay != previous.settings.cutoffMinuteOfDay ||
            next.settings.nightCutoffFollowsShiftEnd != previous.settings.nightCutoffFollowsShiftEnd ||
            next.settings.nightShiftWindows != previous.settings.nightShiftWindows) {
            Reminders.syncRollover(
                context,
                next.settings.remindersEnabled,
                next.settings,
            )
        }
    }

    /**
     * Re-posts the shade and asks the launcher for a fresh widget. Nothing is written: every figure
     * is derived from the document, so the only thing that can be stale is when it was last worked
     * out. The caller re-reads the date; this makes the other surfaces follow it.
     */
    fun refreshNight() {
        val state = _state.value
        val night = Dates.nightDateAt(state.settings)
        // A manual refresh is rare enough to belong in the problem log: a repeat of a stale figure
        // can then be read off the phone instead of guessed at.
        AppLog.record(
            context,
            "refresh",
            "manual · night ${Dates.key(night)} · ${Dates.timeKey(LocalTime.now())}",
        )
        WidgetUpdater.request(context)
        TonightTileService.refresh(context)
        LiveTonight.sync(context, state)
        Reminders.syncPace(context, state.settings.paceAlertEnabled, state.settings.paceAlertHour)
    }

    fun setBalance(account: Account, cents: Long) = update(adjustment = true) { state ->
        state.copy(
            balances = state.balances + (account to cents),
            settings = state.settings.copy(lastBalancesEditedMillis = System.currentTimeMillis()),
        )
    }

    @Synchronized
    fun setBalances(values: Map<Account, Long>): Boolean {
        val before = _state.value
        if (values.all { (account, cents) -> before.balance(account) == cents }) return true
        update(adjustment = true) { state ->
            val updated = state.balances.toMutableMap()
            values.forEach { (account, cents) -> updated[account] = cents }
            state.copy(
                balances = updated,
                settings = state.settings.copy(lastBalancesEditedMillis = System.currentTimeMillis()),
            )
        }
        val saved = _state.value !== before
        if (saved) rememberMoneyMove(DomainText.t("Balances saved", "Saldos guardados"), before)
        return saved
    }

    /**
     * The car's own costs: what a mile of energy costs and what a rental week's included miles are.
     * Both are the driver's own numbers; nothing here is inferred from the fuel log.
     */
    fun setVehicle(
        electric: Boolean,
        kwhRateCents: Long,
        milesPerKwhTenths: Int,
        rentalMilesTenths: Int,
        rentalOverageCents: Long,
        carYearlyCents: Long = 0L,
        carYearlyMilesTenths: Int = 0,
    ) = update(recordActivity = false) { state ->
        state.copy(
            settings = state.settings.copy(
                electricVehicle = electric,
                kwhRateCents = kwhRateCents.coerceIn(0L, 10_000L),
                milesPerKwhTenths = milesPerKwhTenths.coerceIn(1, 200),
                rentalMilesTenths = rentalMilesTenths.coerceIn(0, 200_000),
                rentalOverageCents = rentalOverageCents.coerceIn(0L, 10_000L),
                carYearlyCents = carYearlyCents.coerceIn(0L, 10_000_000L),
                carYearlyMilesTenths = carYearlyMilesTenths.coerceIn(0, 2_000_000),
            ),
        )
    }

    /**
     * What an hour of the night is worth to the driver. Kept apart from the offer floor: this one
     * grades a night already worked, so a week with small bills cannot read as a good week at any rate.
     */
    fun setNightFloor(cents: Long) = update(recordActivity = false) { state ->
        state.copy(settings = state.settings.copy(nightFloorCents = cents.coerceIn(0L, 50_000L)))
    }

    /** The share of earnings held back for tax. 0 turns the envelope off. */
    fun setTaxPercent(percent: Int) = update(recordActivity = false) { state ->
        state.copy(settings = state.settings.copy(taxPercent = percent.coerceIn(0, 40)))
    }

    /**
     * Records a tax payment that covers earnings through [paidThrough]. The envelope then starts the
     * next day instead of at the last calendar deadline, so an early payment stops the ask.
     */
    fun recordTaxPayment(paidThrough: LocalDate) = update(recordActivity = false) { state ->
        val previous = Dates.parse(state.settings.taxPaidThrough)
        if (previous != null && paidThrough.isBefore(previous)) return@update state
        state.copy(settings = state.settings.copy(taxPaidThrough = Dates.key(paidThrough)))
    }

    /**
     * Service tracking: whole miles between services, the odometer at the last one and its date.
     * A zero interval turns the tracker off while keeping the last readings.
     */
    fun setServiceTracking(
        intervalMiles: Int,
        lastServiceMiles: Int,
        lastServiceDate: LocalDate?,
    ) = update(recordActivity = false) { state ->
        state.copy(
            settings = state.settings.copy(
                serviceIntervalMiles = intervalMiles.coerceIn(0, 100_000),
                lastServiceMiles = lastServiceMiles.coerceIn(0, 2_000_000),
                lastServiceDate = lastServiceDate?.let { Dates.key(it) }.orEmpty(),
            ),
        )
    }

    /** Turns the end-of-shift reminder for a missing log on or off. */
    fun setLogNudgeEnabled(enabled: Boolean) = update(recordActivity = false) { state ->
        state.copy(settings = state.settings.copy(logNudgeEnabled = enabled))
    }

    /** Turns the payout-day reminder on or off. */
    fun setPayoutReminderEnabled(enabled: Boolean) = update(recordActivity = false) { state ->
        if (state.settings.payoutReminderEnabled == enabled) return@update state
        state.copy(settings = state.settings.copy(payoutReminderEnabled = enabled))
    }

    /** Turns the tax-deadline reminder on or off. */
    fun setTaxReminderEnabled(enabled: Boolean) = update(recordActivity = false) { state ->
        if (state.settings.taxReminderEnabled == enabled) return@update state
        state.copy(settings = state.settings.copy(taxReminderEnabled = enabled))
    }

    /** Turns the bill-due reminder on or off. */
    fun setBillReminderEnabled(enabled: Boolean) = update(recordActivity = false) { state ->
        if (state.settings.billReminderEnabled == enabled) return@update state
        state.copy(settings = state.settings.copy(billReminderEnabled = enabled))
    }

    /** Turns the weekly summary notification on or off. */
    fun setWeeklyRecapEnabled(enabled: Boolean) = update(recordActivity = false) { state ->
        if (state.settings.weeklyRecapEnabled == enabled) return@update state
        state.copy(settings = state.settings.copy(weeklyRecapEnabled = enabled))
    }

    /** The driver's own cents per mile for the mileage deduction; 0 turns it off. */
    fun setMileageRate(cents: Long) = update(recordActivity = false) { state ->
        val value = cents.coerceIn(0L, 500L)
        if (state.settings.mileageRateCents == value) return@update state
        state.copy(settings = state.settings.copy(mileageRateCents = value))
    }

    /** One thing the car needed, kept as a dated row so the upkeep becomes a measurement. */
    fun addCarCost(cost: CarCost) = update(recordActivity = false) { state ->
        if (cost.cents <= 0L || Dates.parse(cost.date) == null) return@update state
        state.copy(
            carCosts = (state.carCosts + cost.copy(
                label = cost.label.trim().ifBlank { cost.kind.label },
            )).sortedByDescending { it.date },
        )
    }

    fun deleteCarCost(id: String) = update(recordActivity = false) { state ->
        state.copy(carCosts = state.carCosts.filterNot { it.id == id })
    }

    /**
     * A payout as it landed. This is a record of transfer, not a balance change: the platform money
     * already moved when the night was logged, so recording the payout twice would invent money.
     */
    fun addPayout(payout: Payout) = update(recordActivity = false) { state ->
        if (!payout.valid || Dates.parse(payout.date) == null) return@update state
        state.copy(payouts = (state.payouts + payout).sortedByDescending { it.date })
    }

    fun deletePayout(id: String) = update(recordActivity = false) { state ->
        state.copy(payouts = state.payouts.filterNot { it.id == id })
    }

    /**
     * Makes a bill's standing amount the price it has actually been paid at. The payment history is
     * the evidence; the amount is what every target downstream divides.
     */
    fun adoptPaidAmount(itemId: String, cents: Long) = update(recordActivity = false) { state ->
        if (cents <= 0L) return@update state
        state.copy(
            items = state.items.map { item ->
                if (item.id != itemId) item
                else item.copy(
                    amountCents = cents,
                    setAsideCents = item.setAsideCents.coerceAtMost(cents),
                )
            },
        )
    }

    /** A goal is a reading of the nights since it started, so nothing is reserved when it is added. */
    fun addGoal(goal: Goal) = update(recordActivity = false) { state ->
        state.copy(
            goals = state.goals + goal.copy(
                name = goal.name.trim().ifBlank { DomainText.t("Goal", "Meta") },
                targetCents = goal.targetCents.coerceAtLeast(0L),
                startedOn = goal.startedOn.ifBlank { Dates.key(LocalDate.now()) },
            ),
        )
    }

    fun updateGoal(goal: Goal) = update(recordActivity = false) { state ->
        state.copy(
            goals = state.goals.map { existing ->
                if (existing.id != goal.id) existing
                else goal.copy(
                    name = goal.name.trim().ifBlank { existing.name },
                    targetCents = goal.targetCents.coerceAtLeast(0L),
                    startedOn = goal.startedOn.ifBlank { existing.startedOn },
                )
            },
        )
    }

    fun deleteGoal(id: String) = update(recordActivity = false) { state ->
        state.copy(goals = state.goals.filterNot { it.id == id })
    }

    /**
     * Finishes a goal or reopens it. A closed goal stops asking for money but keeps its history, so
     * the plan stays about what is still being built instead of filling up with things already bought.
     */
    fun closeGoal(id: String, closed: Boolean = true) = update(recordActivity = false) { state ->
        state.copy(
            goals = state.goals.map { goal ->
                if (goal.id != id) goal
                else goal.copy(
                    closedOn = if (closed) Dates.key(LocalDate.now()) else null,
                )
            },
        )
    }

    /** Records a payout or cash movement without changing total money or earned income. */
    @Synchronized
    fun transfer(from: Account, to: Account, cents: Long): Boolean = transfer(from, to, cents, 0L)

    /**
     * Moves money and, when [feeCents] is above zero, takes an instant-payout fee on the way.
     *
     * The source account loses the full [cents], the destination gains [cents] minus the fee, and
     * the fee is written as a cost on the budget night so the week's spending, the net and the
     * statement include it. A zero fee is the plain transfer it has always been.
     */
    @Synchronized
    fun transfer(from: Account, to: Account, cents: Long, feeCents: Long): Boolean {
        if (feeCents < 0L || feeCents >= cents.coerceAtLeast(0L)) return false
        val before = _state.value
        var applied = false
        val label = if (feeCents > 0L) {
            DomainText.t(
                "Transfer · ${from.label} → ${to.label} · ${Money.format(feeCents)} fee",
                "Transferencia · ${from.label} → ${to.label} · comisión de ${Money.format(feeCents)}",
            )
        } else {
            DomainText.t(
                "Transfer · ${from.label} → ${to.label}",
                "Transferencia · ${from.label} → ${to.label}",
            )
        }
        update(label) { state ->
            if (from == to || cents <= 0L || cents > state.availableIn(from)) return@update state
            val destination = runCatching { Math.addExact(state.balance(to), cents - feeCents) }.getOrNull()
                ?: return@update state
            applied = true
            val moved = state.balances + mapOf(
                from to (state.balance(from) - cents),
                to to destination,
            )
            if (feeCents == 0L) return@update state.copy(balances = moved)
            val date = Dates.key(Dates.nightDateAt(state.settings))
            val existing = state.shifts.firstOrNull { it.date == date }
            val cost = NightCost(DomainText.t("${from.label} instant payout fee", "comisión de pago instantáneo de ${from.label}"), feeCents, from)
            val row = existing?.copy(
                otherCents = existing.otherCents + feeCents,
                otherItems = existing.otherItems + cost,
            ) ?: Shift(
                id = UUID.randomUUID().toString(),
                date = date,
                otherCents = feeCents,
                otherItems = listOf(cost),
            )
            state.copy(
                balances = moved,
                shifts = if (existing == null) {
                    (state.shifts + row).sortedByDescending { it.date }
                } else {
                    state.shifts.map { if (it.id == existing.id) row else it }
                },
            )
        }
        val saved = applied && _saveError.value == null
        // The fee is a real cost, so the whole move can be put back in one step.
        if (saved && feeCents > 0L && _state.value !== before) rememberMoneyMove(label, before)
        return saved
    }

    /** Saves what one instant cash-out costs on [platform]. 0 clears it. */
    fun setInstantPayoutFee(platform: Account, cents: Long) = update(recordActivity = false) { state ->
        if (!platform.gig) return@update state
        val safe = cents.coerceIn(0L, MAX_INSTANT_PAYOUT_FEE_CENTS)
        val fees = state.settings.instantPayoutFeeCents.toMutableMap()
        if (safe == 0L) fees.remove(platform) else fees[platform] = safe
        state.copy(settings = state.settings.copy(instantPayoutFeeCents = fees))
    }

    fun setAllowances(gasCents: Long, foodCents: Long) = update { state ->
        state.copy(
            settings = state.settings.copy(
                gasAllowanceCents = gasCents.coerceAtLeast(0L),
                foodAllowanceCents = foodCents.coerceAtLeast(0L),
            ),
        )
    }

    fun setCutoffHour(hour: Int) = setCutoffTime(hour.coerceIn(0, 23) * 60)

    fun setCutoffTime(minuteOfDay: Int) = update { state ->
        val minute = minuteOfDay.coerceIn(0, 1_439)
        state.copy(settings = state.settings.copy(
            nightCutoffHour = minute / 60,
            nightCutoffMinuteOfDay = minute,
            nightCutoffFollowsShiftEnd = false,
        ))
    }

    fun setCutoffFollowsShiftEnd(follows: Boolean) = update { state ->
        val minute = if (follows) state.settings.shiftEndMinuteOfDay else state.settings.cutoffMinuteOfDay
        state.copy(settings = state.settings.copy(
            nightCutoffHour = minute / 60,
            nightCutoffMinuteOfDay = minute,
            nightCutoffFollowsShiftEnd = follows,
        ))
    }

    fun setThemeMode(mode: ThemeMode) = update { state ->
        state.copy(settings = state.settings.copy(themeMode = mode))
    }

    fun setAppearanceOptions(wallpaperColors: Boolean, reduceTransparency: Boolean) = update { state ->
        state.copy(settings = state.settings.copy(
            wallpaperColors = wallpaperColors,
            reduceTransparency = reduceTransparency,
        ))
    }

    /**
     * The paid tier, until billing replaces it. Writing it here keeps every entitlement read
     * pointing at one field, so the purchase flow later has one thing to set.
     */
    fun setTier(tier: Tier) = update { state ->
        state.copy(settings = state.settings.copy(tier = tier))
    }

    /**
     * Writes the whole entitlement answer after a Play Billing query or purchase: the tier, the
     * features bought outright and when a trial ends. It is the one place billing writes to, so
     * every gated screen keeps reading [com.steven.nightlybudget.domain.Settings.entitlements].
     */
    fun applyEntitlements(
        tier: Tier,
        permanent: Set<com.steven.nightlybudget.domain.ProFeature>,
        trialEndsAtMillis: Long,
    ) = update(recordActivity = false) { state ->
        val settings = state.settings
        if (settings.tier == tier && settings.unlockedFeatures == permanent &&
            settings.trialEndsAtMillis == trialEndsAtMillis.coerceAtLeast(0L)
        ) return@update state
        state.copy(
            settings = settings.copy(
                tier = tier,
                unlockedFeatures = permanent,
                trialEndsAtMillis = trialEndsAtMillis.coerceAtLeast(0L),
            ),
        )
    }

    fun setShiftMinutes(minutes: Int) = update { state ->
        val safe = minutes.coerceIn(60, 720)
        // Once a clock time has been confirmed, length is derived from that endpoint. A stray
        // duration update must not move an end time the driver explicitly selected.
        if (state.settings.shiftEndTimeMinuteOfDay in 0..1_439) return@update state
        val end = (state.settings.startMinuteOfDay + safe) % 1_440
        state.copy(settings = state.settings.copy(
            shiftMinutes = safe,
            shiftEndTimeMinuteOfDay = end,
            nightCutoffHour = if (state.settings.nightCutoffFollowsShiftEnd) end / 60 else state.settings.nightCutoffHour,
            nightCutoffMinuteOfDay = if (state.settings.nightCutoffFollowsShiftEnd) end else state.settings.cutoffMinuteOfDay,
        ))
    }

    fun setShiftStartHour(hour: Int) = update { state ->
        val safe = hour.coerceIn(0, 23)
        state.copy(
            settings = state.settings.copy(
                shiftStartHour = safe,
                shiftStartMinuteOfDay = safe * 60,
            ),
        )
    }

    /** The scheduled start, at any hour and minute of the day. */
    fun setShiftStartTime(minuteOfDay: Int) = update { state ->
        if (minuteOfDay !in 0..1_439) return@update state
        val safe = minuteOfDay
        val duration = (state.settings.shiftEndMinuteOfDay - safe + 1_440) % 1_440
        if (duration !in 60..720) return@update state
        state.copy(
            settings = state.settings.copy(
                shiftStartHour = safe / 60,
                shiftStartMinuteOfDay = safe,
                shiftMinutes = duration,
            ),
        )
    }

    /** The saved clock end. Invalid windows are rejected instead of being silently changed. */
    fun setShiftEndTime(minuteOfDay: Int) = update { state ->
        val end = minuteOfDay.coerceIn(0, 1_439)
        val start = state.settings.startMinuteOfDay
        val crossed = (end - start + 1_440) % 1_440
        if (crossed !in 60..720) return@update state
        state.copy(settings = state.settings.copy(
            shiftMinutes = crossed,
            shiftEndTimeMinuteOfDay = end,
            nightCutoffHour = if (state.settings.nightCutoffFollowsShiftEnd) end / 60 else state.settings.nightCutoffHour,
            nightCutoffMinuteOfDay = if (state.settings.nightCutoffFollowsShiftEnd) end else state.settings.cutoffMinuteOfDay,
        ))
    }

    /** Saves a recurring start and end for one weekday without changing any other night. */
    fun setNightShiftWindow(day: DayOfWeek, startMinuteOfDay: Int, endMinuteOfDay: Int) = update { state ->
        val window = ShiftWindow(startMinuteOfDay, endMinuteOfDay)
        if (!window.valid) return@update state
        state.copy(settings = state.settings.copy(
            nightShiftWindows = state.settings.nightShiftWindows + (day to window),
        ))
    }

    /** Applies the saved end to the running session after Settings has shown its actual date. */
    fun applyShiftEndToActiveShift(minuteOfDay: Int): Boolean {
        val before = _state.value
        val startedAt = before.activeShiftStartedAt ?: return false
        val end = minuteOfDay.coerceIn(0, 1_439)
        val activeNight = Dates.nightDateAt(before.settings, startedAt)
        val windowStart = before.settings.shiftStartMinuteFor(activeNight)
        val windowMinutes = (end - windowStart + 1_440) % 1_440
        if (windowMinutes !in 60..720) return false
        val settings = before.settings.copy(
            shiftEndTimeMinuteOfDay = end,
            shiftMinutes = windowMinutes,
            nightCutoffHour = if (before.settings.nightCutoffFollowsShiftEnd) end / 60
                else before.settings.nightCutoffHour,
            nightCutoffMinuteOfDay = if (before.settings.nightCutoffFollowsShiftEnd) end
                else before.settings.cutoffMinuteOfDay,
        )
        val currentDeadline = before.activeShiftEndAtMillis
        if (currentDeadline <= 0L) return false
        val deadline = ShiftSchedule.editedEndForCurrentWindowAtMillis(
            startedAtMillis = startedAt,
            currentEndAtMillis = currentDeadline,
            settings = before.settings,
            newEndMinuteOfDay = end,
        )
        if (deadline <= System.currentTimeMillis()) return false
        val duration = ShiftSchedule.minutesUntilEnd(startedAt, deadline)
        update(recordActivity = false) { state ->
            if (state.activeShiftStartedAt != startedAt) state
            else state.copy(
                settings = settings,
                activeShiftEndAtMillis = deadline,
                activeShiftMinutes = duration,
            )
        }
        val updated = _state.value
        return updated.activeShiftStartedAt == startedAt &&
            updated.activeShiftEndAtMillis == deadline &&
            updated.settings.shiftEndMinuteOfDay == end
    }

    fun toggleDrivingDay(day: DayOfWeek) = update { state ->
        val days = state.settings.drivingDays
        // At least one night must stay scheduled or every target has nowhere to land.
        val updated = if (day in days) (days - day).ifEmpty { days } else days + day
        state.copy(settings = state.settings.copy(drivingDays = updated))
    }

    fun setDrivingDays(days: Set<DayOfWeek>) = update { state ->
        // At least one night must stay scheduled or every target has nowhere to land.
        val updated = if (days.isEmpty()) state.settings.drivingDays else days
        state.copy(settings = state.settings.copy(drivingDays = updated))
    }

    fun setPayoutDay(day: DayOfWeek) = update { state ->
        state.copy(settings = state.settings.copy(payoutDay = day))
    }

    /**
     * Chooses one weekly app's payout weekday. A null [day] (or the shared pay-week day) puts the
     * app back on the shared [Settings.payoutDay]; the budget week itself never moves.
     */
    fun setPayoutDayFor(platform: Account, day: DayOfWeek?) = update(recordActivity = false) { state ->
        if (!platform.gig) return@update state
        val updated = state.settings.payoutDays.toMutableMap()
        if (day == null || day == state.settings.payoutDay) updated.remove(platform)
        else updated[platform] = day
        if (updated == state.settings.payoutDays) return@update state
        state.copy(settings = state.settings.copy(payoutDays = updated))
    }

    fun setRemindersEnabled(enabled: Boolean) = update { state ->
        state.copy(settings = state.settings.copy(remindersEnabled = enabled))
    }

    /** Save setup in one document so a failed write leaves every draft intact. */
    @Synchronized
    fun completeSetup(
        days: Set<DayOfWeek>, gas: Long, food: Long, payoutDay: DayOfWeek, balances: Map<Account, Long>,
        firstBill: BudgetItem? = null,
    ): Boolean {
        if (days.isEmpty() || gas < 0L || food < 0L || balances.values.any { it < 0L }) return false
        if (firstBill != null && (firstBill.name.isBlank() || firstBill.amountCents <= 0L ||
                Dates.parse(firstBill.dueDate) == null || _state.value.items.any { it.id == firstBill.id })) return false
        val before = _state.value
        if (before.settings.onboarded) return false
        update(adjustment = true) { state ->
            state.copy(
                balances = state.balances + balances,
                items = state.items + listOfNotNull(firstBill),
                settings = state.settings.copy(
                    drivingDays = days, gasAllowanceCents = gas, foodAllowanceCents = food,
                    payoutDay = payoutDay, onboarded = true,
                    lastBalancesEditedMillis = System.currentTimeMillis(),
                ),
            )
        }
        val saved = _state.value !== before && _saveError.value == null
        if (saved) runCatching { SelfCheck.repair(context, _state.value, requestedByUser = false) }
        return saved
    }

    fun markOnboarded() {
        update { state -> state.copy(settings = state.settings.copy(onboarded = true)) }
        // Setup finishes with the same repair pass the health check offers, so a fresh install has its
        // widget, shade, tile and alarms wired from the first night rather than from the first bug.
        runCatching { SelfCheck.repair(context, _state.value, requestedByUser = false) }
    }

    fun logOffer(offer: Offer) = update { state ->
        state.copy(offers = (state.offers + offer).sortedByDescending { it.date })
    }

    fun deleteOffer(id: String) = update { state ->
        state.copy(offers = state.offers.filterNot { it.id == id })
    }

    /** A Spark or Flex block as offered, and later as it actually went. */
    fun logBlock(block: com.steven.nightlybudget.domain.GigBlock) = update { state ->
        if (!block.valid) return@update state
        // Newest first even when several blocks share a date: the card shows the most recent four,
        // and appending then sorting stably would put the newest one after the older blocks of the
        // same day.
        state.copy(blocks = (listOf(block) + state.blocks).sortedByDescending { it.date })
    }

    fun updateBlock(block: com.steven.nightlybudget.domain.GigBlock) = update { state ->
        if (!block.valid || state.blocks.none { it.id == block.id }) return@update state
        state.copy(
            blocks = state.blocks.map { if (it.id == block.id) block else it }
                .sortedByDescending { it.date },
        )
    }

    fun deleteBlock(id: String) = update { state ->
        state.copy(blocks = state.blocks.filterNot { it.id == id })
    }

    /**
     * Records a tank of gas. The cost leaves the chosen account like any other expense and counts as
     * that night's gas spend, so the nightly allowance reflects what was actually paid at the pump.
     *
     * No floor: a tank paid from an account that did not hold it is a real overdraft, and clamping it
     * at zero made the difference vanish from the money while the pump log still counted the whole
     * cost — which is the one thing that stops the two sides reconciling.
     *
     * The document from just before it is kept as the last money move, so a mistyped fill-up can be
     * put back with the same one-step Undo as a payment. Returns that move's undo label, or null
     * when nothing was saved, so a snackbar's Undo can name the exact move it offers to put back.
     */
    @Synchronized
    fun logFillUp(fillUp: FillUp): String? {
        if (!canRecordCost(_state.value, fillUp.account, fillUp.costCents)) return null
        val before = _state.value
        update(DomainText.t("Fill-up logged · ${fillUp.date}", "Gasolina registrada · ${fillUp.date}")) { state ->
            state.copy(
                balances = state.balances + (fillUp.account to
                    (state.balance(fillUp.account) - fillUp.costCents)),
                fillUps = (state.fillUps + fillUp).sortedByDescending { it.date },
            )
        }
        if (_state.value === before) return null
        val label = DomainText.t("Fill-up · ${Money.format(fillUp.costCents)}", "Gasolina · ${Money.format(fillUp.costCents)}")
        rememberMoneyMove(label, before)
        return label
    }

    fun deleteFillUp(id: String) = update(DomainText.t("Fill-up removed", "Gasolina eliminada")) { state ->
        val removed = state.fillUps.firstOrNull { it.id == id } ?: return@update state
        state.copy(
            balances = state.balances + (removed.account to
                (state.balance(removed.account) + removed.costCents)),
            fillUps = state.fillUps.filterNot { it.id == id },
        )
    }

    /** Writes a recommended offer floor into the settings the app checks offers against. */
    fun applyOfferPolicy(policy: Policy) = update { state ->
        state.copy(
            settings = state.settings.copy(
                minPerMileCents = policy.minPerMileCents.coerceIn(0L, 1_000L),
                minPerHourCents = policy.minPerHourCents.coerceIn(0L, 20_000L),
                maxPickupMinutes = policy.maxPickupMinutes.coerceIn(0, 60),
            ),
        )
    }

    fun setAutoAcceptEnabled(enabled: Boolean) = update { state ->
        state.copy(settings = state.settings.copy(autoAcceptEnabled = enabled))
    }

    fun setMinAcceptancePercent(percent: Int) = update { state ->
        state.copy(settings = state.settings.copy(minAcceptancePercent = percent.coerceIn(10, 100)))
    }

    /** Writes a named restore point from the current document, for a deliberate checkpoint. */
    fun saveRestorePoint(reason: String): Boolean {
        val name = BudgetStore.snapshot(context, _state.value, reason)
        return name != null
    }

    /** Restores a whole document from a backup. Refuses empty or unreadable payloads. */
    fun setPaceAlertEnabled(enabled: Boolean) = update { state ->
        state.copy(settings = state.settings.copy(paceAlertEnabled = enabled))
    }

    fun setPaceAlertHour(hour: Int) = update { state ->
        state.copy(settings = state.settings.copy(paceAlertHour = hour.coerceIn(0, 23)))
    }

    fun replaceAll(incoming: AppState): Boolean {
        if (incoming.balances.isEmpty() && incoming.items.isEmpty()) return false
        val before = _state.value
        val safe = incoming.copy(settings = incoming.settings.copy(onboarded = true)).withDeviceAccessFrom(before)
        update(recordActivity = false) { safe }
        return _saveError.value == null && (_state.value !== before || safe == before)
    }

    /** Accepts what the driver actually sees, and records the difference as one money move. */
    @Synchronized
    fun reconcile(actual: Map<Account, Long>) {
        val before = _state.value
        update(DomainText.t("Reconciled to real balances", "Conciliado con los saldos reales"), adjustment = true) { state ->
            state.copy(
                balances = state.allAccounts().associateWith { actual[it] ?: state.balance(it) },
                settings = state.settings.copy(lastReconciledMillis = System.currentTimeMillis()),
            )
        }
        if (_state.value !== before) rememberMoneyMove(DomainText.t("Reconciled to real balances", "Conciliado con los saldos reales"), before)
    }

    /**
     * Starts the clock. [minutes] is how long tonight runs, and it is what the hourly figures divide
     * while the clock is going; null takes the Settings figure as the default.
     */
    fun startShift(minutes: Int? = null) {
        val startedAt = System.currentTimeMillis()
        update(recordActivity = false, atMillis = startedAt) { state ->
            val night = Dates.nightDateAt(state.settings, startedAt)
            if (state.activeShiftStartedAt != null || state.pendingShiftCloseOut ||
                state.settings.shiftMinutesFor(night) !in 60..720
            ) state
            else {
                val deadline = if (minutes == null) {
                    ShiftSchedule.nextEndAtMillis(startedAt, state.settings)
                } else {
                    startedAt + minutes.coerceIn(1, 720) * 60_000L
                }
                val duration = ShiftSchedule.minutesUntilEnd(startedAt, deadline)
                state.copy(
                    activeShiftStartedAt = startedAt,
                    activeShiftSessionId = UUID.randomUUID().toString(),
                    activeShiftEndAtMillis = deadline,
                    activeShiftMinutes = duration,
                    activeBreakStartedAt = null,
                    activeBreakMillis = 0L,
                    // A fresh clock replaces whatever the last night left behind.
                    lastShiftMinutes = 0,
                    lastShiftStartedAtMillis = 0L,
                    lastShiftEndedAtMillis = 0L,
                )
            }
        }
    }

    /**
     * Stops the clock and keeps its minutes. Ending a shift used to throw the hours away, so the
     * night logged straight afterwards arrived with nothing to prefill.
     */
    fun stopShift(expectedSessionId: String? = null, endedAtMillis: Long? = null) = update(recordActivity = false) { state ->
        val activeSession = state.activeShiftSessionId
        if (state.activeShiftStartedAt == null ||
            (expectedSessionId != null && expectedSessionId != activeSession)
        ) return@update state
        val now = System.currentTimeMillis()
        val selectedEnd = state.activeShiftEndAtMillis.takeIf { it > 0L }
        val scheduledStop = endedAtMillis ?: selectedEnd?.takeIf { it <= now }
        val stoppedAt = scheduledStop ?: now
        val worked = ShiftClock.workingMinutes(state, stoppedAt).toInt()
        val savedMinutes = if (scheduledStop != null) worked.coerceIn(0, 1_440)
            else ShiftClock.settledMinutes(worked)
        state.copy(
            activeShiftStartedAt = null,
            activeShiftSessionId = null,
            activeShiftEndAtMillis = 0L,
            activeBreakStartedAt = null,
            activeBreakMillis = 0L,
            lastShiftMinutes = savedMinutes,
            // The window is kept too: "End shift" then "Log shift" should arrive with the start
            // time the clock actually saw, not a blank the driver has to remember.
            lastShiftStartedAtMillis = state.activeShiftStartedAt ?: 0L,
            lastShiftEndedAtMillis = stoppedAt,
            pendingShiftCloseOut = true,
        )
    }

    /** Pauses the shift clock. The break keeps ticking until [endBreak] so the timer can show it. */
    fun startBreak() = update(recordActivity = false) { state ->
        if (state.activeShiftStartedAt == null || state.activeBreakStartedAt != null) state
        else state.copy(activeBreakStartedAt = System.currentTimeMillis())
    }

    /** Hands the paused minutes to the shift's break total and starts the clock again. */
    fun endBreak() = update(recordActivity = false) { state ->
        val began = state.activeBreakStartedAt ?: return@update state
        val spent = (System.currentTimeMillis() - began).coerceAtLeast(0L)
        state.copy(
            activeBreakStartedAt = null,
            activeBreakMillis = state.activeBreakMillis + spent,
        )
    }

    fun addQuest(quest: Quest) = update(recordActivity = false) { state ->
        state.copy(quests = state.quests + quest.copy(title = quest.title.trim().ifBlank { DomainText.t("Quest", "Misión") }))
    }

    fun updateQuest(quest: Quest) = update(recordActivity = false) { state ->
        state.copy(
            quests = state.quests.map { existing ->
                if (existing.id != quest.id) existing
                else quest.copy(ridesDone = quest.ridesDone.coerceIn(0, quest.ridesTarget))
            },
        )
    }

    fun deleteQuest(id: String) = update(recordActivity = false) { state ->
        state.copy(quests = state.quests.filterNot { it.id == id })
    }

    fun setLiveNotificationEnabled(enabled: Boolean) = update(recordActivity = false) { state ->
        state.copy(settings = state.settings.copy(liveNotificationEnabled = enabled))
    }

    fun setSecurityLockEnabled(enabled: Boolean) {
        val before = _state.value
        update(recordActivity = false) { state ->
            state.copy(settings = state.settings.copy(securityLockEnabled = enabled))
        }
        if (enabled && _state.value !== before && _state.value.settings.securityLockEnabled) {
            runCatching { androidx.core.app.NotificationManagerCompat.from(context).cancelAll() }
            LiveTonight.sync(context, _state.value)
        }
    }

    /** How long the app may sit in the background before the lock gate returns. 0 is immediately. */
    fun setAutoLockMinutes(minutes: Int) = update(recordActivity = false) { state ->
        state.copy(settings = state.settings.copy(autoLockMinutes = minutes.coerceIn(0, 60)))
    }

    /**
     * Turns the virtual envelopes on or off. Reserved amounts are kept either way, so this is a
     * preference, not a reset: off, the nightly number asks for the whole bill from the balances.
     */
    fun setSetAsideEnabled(enabled: Boolean) = update(recordActivity = false) { state ->
        state.copy(settings = state.settings.copy(setAsideEnabled = enabled))
    }

    fun setPendingEnabled(enabled: Boolean) = update(recordActivity = false) { state ->
        val shifts = state.shifts.map { shift ->
            if (!enabled) {
                shift.copy(pendingEarnings = emptyMap())
            } else {
                shift.copy(
                    pendingEarnings = state.gigAccounts().mapNotNull { platform ->
                        val cents = (shift.earningsFor(platform) + shift.tipsFor(platform)).coerceAtLeast(0L)
                        if (cents > 0L) platform to cents else null
                    }.toMap(),
                )
            }
        }
        val pending = if (!enabled) emptyMap() else state.gigAccounts().mapNotNull { platform ->
            val cents = shifts.sumOf { it.pendingEarnings?.get(platform) ?: 0L }
            if (cents > 0L) platform to cents else null
        }.toMap()
        state.copy(
            pending = pending,
            shifts = shifts,
            settings = state.settings.copy(pendingEnabled = enabled, payoutTimings = emptyMap()),
        )
    }

    /** Sets one app's payout timing without changing the week boundary used by reports. */
    fun setPayoutTiming(platform: Account, timing: PayoutTiming) = update(recordActivity = false) { state ->
        if (!platform.gig) return@update state
        if (state.payoutTiming(platform) == timing) return@update state
        // Never release money the driver has not confirmed as received. They can switch this app
        // to Instant after recording every outstanding weekly payout.
        if (timing == PayoutTiming.INSTANT && state.pendingBalance(platform) > 0L) return@update state
        val shifts = state.shifts.map { shift ->
            shift.copy(pendingEarnings = shift.pendingEarnings.orEmpty() - platform)
        }
        state.copy(
            // Older builds kept a shadow copy of all earnings even while pending mode was off.
            // Starting weekly tracking clears that inactive history so only future earnings wait.
            pending = if (timing == PayoutTiming.WEEKLY) state.pending - platform else state.pending,
            shifts = shifts,
            settings = state.settings.copy(
                payoutTimings = state.settings.payoutTimings + (platform to timing),
            ),
        )
    }

    /** Keeps the driver's manually confirmed backup-fund limit separate from earnings. */
    fun setBackupBalanceLimit(platform: Account, cents: Long) = update(recordActivity = false) { state ->
        if (!BackupBalancePrograms.validLimit(platform, cents)) return@update state
        val limits = state.settings.backupBalanceLimits.toMutableMap()
        if (cents == 0L) limits.remove(platform) else limits[platform] = cents
        state.copy(settings = state.settings.copy(backupBalanceLimits = limits))
    }

    /** Records debt, adding cash only when it is not already reflected in Money. */
    @Synchronized
    fun recordBackupAdvance(platform: Account, depositedTo: Account?, cents: Long): Boolean {
        if (!BackupBalancePrograms.supports(platform) || cents <= 0L) return false
        val before = _state.value
        // Reject invalid input before entering the write path, which consumes the pending Undo.
        if (cents > before.backupBalanceAvailable(platform)) return false
        if (depositedTo != null && before.balance(depositedTo) > Long.MAX_VALUE - cents) return false
        var recorded = false
        update(
            description = DomainText.t(
                    "${platform.label} backup advance · ${Money.format(cents)}",
                    "adelanto de reserva de ${platform.label} · ${Money.format(cents)}",
                ),
            recordActivityWithoutBalanceChanges = depositedTo == null,
        ) { state ->
            if (cents > state.backupBalanceAvailable(platform)) return@update state
            val balances = if (depositedTo == null) state.balances else {
                val newBalance = runCatching { Math.addExact(state.balance(depositedTo), cents) }
                    .getOrNull() ?: return@update state
                state.balances + (depositedTo to newBalance)
            }
            val newOwed = runCatching { Math.addExact(state.backupBalanceOwed(platform), cents) }.getOrNull()
                ?: return@update state
            recorded = true
            state.copy(
                balances = balances,
                backupBalanceOwed = state.backupBalanceOwed + (platform to newOwed),
                settings = if (depositedTo == null) state.settings else {
                    state.settings.copy(lastBalancesEditedMillis = System.currentTimeMillis())
                },
            )
        }
        val saved = recorded && _state.value !== before
        if (saved) rememberMoneyMove(DomainText.t("${platform.label} backup advance", "adelanto de reserva de ${platform.label}"), before)
        return saved
    }

    /** Records a repayment, optionally reducing a Money balance when the payment is not reflected yet. */
    @Synchronized
    fun recordBackupRepayment(platform: Account, paidFrom: Account?, cents: Long): Boolean {
        if (!BackupBalancePrograms.supports(platform) || cents <= 0L) return false
        val before = _state.value
        var recorded = false
        update(
            description = DomainText.t(
                    "${platform.label} backup repayment · ${Money.format(cents)}",
                    "pago de reserva de ${platform.label} · ${Money.format(cents)}",
                ),
            recordActivityWithoutBalanceChanges = paidFrom == null,
        ) { state ->
            val owed = state.backupBalanceOwed(platform)
            if (cents > owed || (paidFrom != null && cents > state.balance(paidFrom))) return@update state
            val remaining = owed - cents
            val debts = state.backupBalanceOwed.toMutableMap()
            if (remaining == 0L) debts.remove(platform) else debts[platform] = remaining
            recorded = true
            state.copy(
                balances = if (paidFrom == null) state.balances else {
                    state.balances + (paidFrom to state.balance(paidFrom) - cents)
                },
                backupBalanceOwed = debts,
                settings = if (paidFrom == null) state.settings else {
                    state.settings.copy(lastBalancesEditedMillis = System.currentTimeMillis())
                },
            )
        }
        val saved = recorded && _state.value !== before
        if (saved) rememberMoneyMove(DomainText.t("${platform.label} backup repayment", "pago de reserva de ${platform.label}"), before)
        return saved
    }

    /**
     * Records a repayment the provider kept from [platform]'s pending payout. The debt and the
     * pending payout both drop by [cents]; the platform balance drops with the earnings that paid
     * it, never below zero, and the amount is saved so Payout history reconciles the smaller
     * transfer that lands.
     */
    @Synchronized
    fun recordBackupRepaymentFromPayout(platform: Account, cents: Long): Boolean {
        if (!BackupBalancePrograms.supports(platform) || cents <= 0L) return false
        val before = _state.value
        // Reject invalid input before entering the write path, which consumes the pending Undo.
        if (cents > before.backupBalanceOwed(platform) || cents > before.pendingBalance(platform)) {
            return false
        }
        var recorded = false
        update(
            description = DomainText.t(
                    "${platform.label} backup repayment · ${Money.format(cents)}",
                    "pago de reserva de ${platform.label} · ${Money.format(cents)}",
                ),
            recordActivityWithoutBalanceChanges = true,
        ) { state ->
            val owed = state.backupBalanceOwed(platform)
            val pending = state.pendingBalance(platform)
            if (cents > owed || cents > pending) return@update state
            val remaining = owed - cents
            val debts = state.backupBalanceOwed.toMutableMap()
            if (remaining == 0L) debts.remove(platform) else debts[platform] = remaining
            val settled = consumePending(state, platform, cents)
            // Pending earnings sit inside the platform balance. The earnings that paid the debt
            // leave with it, capped at what the balance holds so a reconciled balance never goes
            // below zero.
            val debited = minOf(cents, settled.balance(platform).coerceAtLeast(0L))
            recorded = true
            settled.copy(
                balances = if (debited == 0L) settled.balances else {
                    settled.balances + (platform to settled.balance(platform) - debited)
                },
                backupBalanceOwed = debts,
                backupRepayments = settled.backupRepayments + BackupRepayment(
                    id = UUID.randomUUID().toString(),
                    date = Dates.key(LocalDate.now()),
                    platform = platform,
                    cents = cents,
                ),
                settings = if (debited == 0L) settled.settings else {
                    settled.settings.copy(lastBalancesEditedMillis = System.currentTimeMillis())
                },
            )
        }
        val saved = recorded && _state.value !== before
        if (saved) rememberMoneyMove(DomainText.t("${platform.label} backup repayment", "pago de reserva de ${platform.label}"), before)
        return saved
    }

    /**
     * Shows or hides one gig app. The nights already logged on it are kept, and its balance stays in
     * the document; this only decides which apps the driver is offered from now on.
     */
    fun setPlatformEnabled(platform: Account, enabled: Boolean) = update(recordActivity = false) { state ->
        if (!platform.gig || !platform.builtIn) return@update state
        val platforms = if (enabled) {
            state.settings.enabledPlatforms + platform
        } else {
            state.settings.enabledPlatforms - platform
        }
        state.copy(settings = state.settings.copy(enabledPlatforms = platforms))
    }

    /**
     * Adds a bank, cash or gig account of the driver's own. Returns false when the name is blank,
     * already taken or the limit of added accounts is reached; nothing changes in that case.
     */
    fun addAccount(
        label: String,
        kind: AccountKind,
        /** Bank name from Plaid when the account is created from a bank connection; otherwise null. */
        institution: String? = null,
        /** Last digits from Plaid, shown as a hint beside the name. */
        mask: String? = null,
    ): Boolean {
        val clean = Account.cleanLabel(label) ?: return false
        val bankName = Account.cleanInstitution(institution)
        val last4 = Account.cleanMask(mask)
        var added = false
        update(recordActivity = false) { state ->
            added = false
            val active = state.settings.customAccounts
            if (active.size >= Account.MAX_CUSTOM_ACCOUNTS) return@update state
            val taken = (active + state.settings.retiredAccounts + Account.BUILT_INS)
                .any { it.label.equals(clean, ignoreCase = true) }
            if (taken) return@update state
            val account = Account(
                id = Account.nextCustomId(active + state.settings.retiredAccounts),
                label = clean,
                kind = kind,
                institution = bankName,
                mask = last4,
            )
            added = true
            state.copy(
                balances = state.balances + (account to 0L),
                settings = state.settings.copy(customAccounts = active + account),
            )
        }
        return added
    }

    /**
     * Renames an added account. Balances, nights, history and Plaid assignments point at the
     * account's id, so only the name changes. A blank name, or one another account already uses,
     * is refused; changing only the letter case of its own name is allowed.
     */
    fun renameAccount(account: Account, label: String): Boolean {
        val clean = Account.cleanLabel(label) ?: return false
        var renamed = false
        update(recordActivity = false) { state ->
            renamed = false
            val existing = state.settings.customAccounts.firstOrNull { it.id == account.id }
                ?: return@update state
            if (existing.label == clean) return@update state
            val taken = (state.settings.customAccounts + state.settings.retiredAccounts + Account.BUILT_INS)
                .any { it.id != existing.id && it.label.equals(clean, ignoreCase = true) }
            if (taken) return@update state
            renamed = true
            val target = existing.copy(label = clean)
            // Account equality is id-only, so the maps and rows below keep matching without help;
            // this swaps the stored copies too, so every screen reads the new name straight away
            // instead of showing the old one until the next load.
            fun fix(account: Account): Account = if (account.id == existing.id) target else account
            fun fixMap(map: Map<Account, Long>): Map<Account, Long> =
                map.entries.associate { (key, value) -> fix(key) to value }
            fun fixShift(shift: Shift): Shift = shift.copy(
                gigCents = fixMap(shift.gigCents),
                gigTipsCents = fixMap(shift.gigTipsCents),
                pendingEarnings = shift.pendingEarnings?.let(::fixMap),
                gasAccount = fix(shift.gasAccount),
                foodAccount = fix(shift.foodAccount),
                otherAccount = fix(shift.otherAccount),
                fares = shift.fares.map { if (it.platform.id == existing.id) it.copy(platform = target) else it },
                otherItems = shift.otherItems.map {
                    if (it.account?.id == existing.id) it.copy(account = target) else it
                },
                foodItems = shift.foodItems.map {
                    if (it.account?.id == existing.id) it.copy(account = target) else it
                },
            )
            state.copy(
                balances = fixMap(state.balances),
                pending = fixMap(state.pending),
                backupBalanceOwed = fixMap(state.backupBalanceOwed),
                activity = state.activity.map { entry ->
                    if (entry.changes.keys.any { it.id == existing.id }) {
                        entry.copy(changes = fixMap(entry.changes))
                    } else {
                        entry
                    }
                },
                shifts = state.shifts.map(::fixShift),
                offers = state.offers.map { if (it.platform.id == existing.id) it.copy(platform = target) else it },
                blocks = state.blocks.map { if (it.platform.id == existing.id) it.copy(platform = target) else it },
                fillUps = state.fillUps.map { if (it.account.id == existing.id) it.copy(account = target) else it },
                payouts = state.payouts.map { if (it.platform.id == existing.id) it.copy(platform = target) else it },
                backupRepayments = state.backupRepayments.map {
                    if (it.platform.id == existing.id) it.copy(platform = target) else it
                },
                accountNamesRevision = state.accountNamesRevision + 1L,
                settings = state.settings.copy(
                    customAccounts = state.settings.customAccounts.map {
                        if (it.id == existing.id) target else it
                    },
                    payoutTimings = state.settings.payoutTimings.mapKeys { (key, _) -> fix(key) },
                    payoutDays = state.settings.payoutDays.mapKeys { (key, _) -> fix(key) },
                    instantPayoutFeeCents = fixMap(state.settings.instantPayoutFeeCents),
                    backupBalanceLimits = fixMap(state.settings.backupBalanceLimits),
                    enabledPlatforms = state.settings.enabledPlatforms.map(::fix).toSet(),
                    autoTransfers = state.settings.autoTransfers.map { rule ->
                        rule.copy(from = fix(rule.from), to = fix(rule.to))
                    },
                ),
            )
        }
        return renamed
    }

    /**
     * Removes an added account once it pays no open bill and has no pending payout or advance.
     * When it still holds money, [moveTo] receives the whole balance in the same step; without a
     * destination a non-zero balance refuses the removal. Its rows in saved nights, payouts and
     * history stay readable under the same label through the retired list. Built-in accounts are
     * switched off instead of removed. The move is saved as the last money move, so Undo puts the
     * account and its balance back.
     */
    @Synchronized
    fun removeAccount(account: Account, moveTo: Account? = null): Boolean {
        val before = _state.value
        if (account.builtIn) return false
        if (before.balance(account) == 0L) {
            if (before.accountRemovalBlocker(account) != null) return false
        } else {
            if (moveTo == null || moveTo == account) return false
            if (moveTo !in before.allAccounts()) return false
            if (before.accountRemovalBlocker(account, ignoreBalance = true) != null) return false
        }
        val destination = moveTo?.takeIf { before.balance(account) != 0L }
        val label = if (destination != null) {
            DomainText.t(
                "Removed ${account.label} · ${Money.format(before.balance(account))} → ${destination.label}",
                "Se quitó ${account.label} · ${Money.format(before.balance(account))} → ${destination.label}",
            )
        } else {
            DomainText.t("Removed ${account.label}", "Se quitó ${account.label}")
        }
        var removed = false
        update(
            description = label,
            recordActivity = destination != null,
            recordActivityWithoutBalanceChanges = false,
        ) { state ->
            removed = false
            val held = state.balance(account)
            if (held == 0L) {
                if (state.accountRemovalBlocker(account) != null) return@update state
            } else {
                if (destination == null || destination !in state.allAccounts()) return@update state
                if (state.accountRemovalBlocker(account, ignoreBalance = true) != null) return@update state
            }
            var movedBalances = state.balances - account
            if (destination != null && held != 0L) {
                val credited = runCatching { Math.addExact(state.balance(destination), held) }.getOrNull()
                    ?: return@update state
                movedBalances = movedBalances + (destination to credited)
            }
            removed = true
            state.copy(
                balances = movedBalances,
                backupBalanceOwed = state.backupBalanceOwed - account,
                settings = state.settings.copy(
                    customAccounts = state.settings.customAccounts.filterNot { it.id == account.id },
                    retiredAccounts = (state.settings.retiredAccounts.filterNot { it.id == account.id } + account)
                        .take(Account.MAX_CUSTOM_ACCOUNTS + 20),
                    payoutTimings = state.settings.payoutTimings - account,
                    payoutDays = state.settings.payoutDays - account,
                    instantPayoutFeeCents = state.settings.instantPayoutFeeCents - account,
                    backupBalanceLimits = state.settings.backupBalanceLimits - account,
                    enabledPlatforms = state.settings.enabledPlatforms - account,
                    autoTransfers = state.settings.autoTransfers.filterNot {
                        it.from.id == account.id || it.to.id == account.id
                    },
                ),
            )
        }
        if (removed && _state.value !== before) rememberMoneyMove(label, before)
        return removed
    }

    /**
     * Sets or clears a single standing payout rule: after [from] pays out, [percent] of that payout
     * moves to [to]. Pass a null [from] to clear every rule. Kept for older call sites and tests;
     * the settings screen saves the whole list through [setAutoTransfers].
     */
    fun setAutoTransfer(from: Account?, to: Account?, percent: Int): Boolean =
        setAutoTransfers(if (from == null || to == null) emptyList() else listOf(AutoTransfer(from, to, percent)))

    /**
     * Replaces the standing payout rules as a set. Every rule must name real accounts, one app's
     * shares must add up to 100% or less, and repeated source/destination pairs are refused.
     */
    fun setAutoTransfers(rules: List<AutoTransfer>): Boolean {
        var saved = false
        update(recordActivity = false) { state ->
            saved = false
            if (!AutoTransfers.valid(rules, state.allAccounts())) return@update state
            if (rules == state.settings.autoTransfers) return@update state
            saved = true
            state.copy(settings = state.settings.copy(autoTransfers = rules))
        }
        return saved
    }

    /**
     * Moves every auto-transfer share of a settled payout out of [platform], in saved order. Each
     * share never takes the app balance below zero: it moves only what the app actually holds.
     */
    private fun applyAutoTransfer(state: AppState, platform: Account, landedCents: Long): Pair<AppState, Long> {
        val rules = state.settings.autoTransferRulesFor(platform)
            .filter { it.to in state.allAccounts() && it.to.id != platform.id }
        if (rules.isEmpty()) return state to 0L
        var current = state
        var movedTotal = 0L
        for (rule in rules) {
            val movable = minOf(rule.shareCents(landedCents), current.balance(platform).coerceAtLeast(0L))
            if (movable <= 0L) continue
            val credited = runCatching { Math.addExact(current.balance(rule.to), movable) }.getOrNull()
                ?: continue
            current = current.copy(
                balances = current.balances + mapOf(
                    platform to current.balance(platform) - movable,
                    rule.to to credited,
                ),
            )
            movedTotal += movable
        }
        return current to movedTotal
    }

    /**
     * The payout arrived. Platform money that was waiting stops being pending, which is the only
     * thing that releases it back into the unassigned balance.
     */
    @Synchronized
    fun markPayoutLanded() {
        val before = _state.value
        val rules = before.gigAccounts().flatMap { platform ->
            if (before.payoutTiming(platform) != PayoutTiming.WEEKLY || before.pendingBalance(platform) <= 0L) {
                emptyList()
            } else {
                before.settings.autoTransferRulesFor(platform).filter {
                    it.to in before.allAccounts() && it.to.id != platform.id
                }
            }
        }
        val label = if (rules.isNotEmpty()) {
            DomainText.t(
                "Payout landed · " + rules.joinToString(", ") { "${it.percent}% → ${it.to.label}" },
                "Pago recibido · " + rules.joinToString(", ") { "${it.percent}% → ${it.to.label}" },
            )
        } else {
            DomainText.t("Payout landed", "Pago recibido")
        }
        update(label) { state ->
            val landed = state.gigAccounts().mapNotNull { platform ->
                state.pendingBalance(platform).takeIf {
                    it > 0L && state.payoutTiming(platform) == PayoutTiming.WEEKLY
                }?.let { platform to it }
            }
            if (landed.isEmpty()) return@update state
            val date = Dates.key(LocalDate.now())
            val settled = landed.fold(state) { current, (platform, cents) ->
                consumePending(current, platform, cents)
            }
            val withPayouts = settled.copy(
                payouts = (settled.payouts + landed.map { (platform, cents) ->
                    Payout(UUID.randomUUID().toString(), date, platform, cents)
                }).sortedByDescending { it.date },
            )
            landed.fold(withPayouts to 0L) { (current, moved), (platform, cents) ->
                val (next, share) = applyAutoTransfer(current, platform, cents)
                next to moved + share
            }.first
        }
        if (_state.value !== before) rememberMoneyMove(label, before)
    }

    /** Records all or part of one weekly platform payout as it actually arrived. */
    @Synchronized
    fun markPayoutLanded(platform: Account, cents: Long) {
        if (!platform.gig || cents <= 0L) return
        val before = _state.value
        val rules = before.settings.autoTransferRulesFor(platform)
            .filter { it.to in before.allAccounts() && it.to.id != platform.id }
        val label = if (rules.isNotEmpty()) {
                            DomainText.t(
                    "${platform.label} payout landed · " +
                        rules.joinToString(", ") { "${it.percent}% → ${it.to.label}" },
                    "pago de ${platform.label} recibido · " +
                        rules.joinToString(", ") { "${it.percent}% → ${it.to.label}" },
                )
        } else {
                            DomainText.t("${platform.label} payout landed", "pago de ${platform.label} recibido")
        }
        update(label) { state ->
            if (state.payoutTiming(platform) != PayoutTiming.WEEKLY) return@update state
            val pending = state.pendingBalance(platform)
            if (pending <= 0L) return@update state
            val settledAmount = minOf(cents, pending)
            val settled = consumePending(state, platform, cents)
            val withPayout = settled.copy(
                payouts = (settled.payouts + Payout(
                    id = UUID.randomUUID().toString(),
                    date = Dates.key(LocalDate.now()),
                    platform = platform,
                    cents = cents,
                )).sortedByDescending { it.date },
            )
            applyAutoTransfer(withPayout, platform, settledAmount).first
        }
        if (_state.value !== before) rememberMoneyMove(label, before)
    }

    /**
     * Holds a bill out of the nightly number. Pausing gives its envelope back first: a bill that is
     * out of the picture must not keep a claim on money the rest of the budget needs, and a hold
     * left behind would be invisible to the reserved total while still blocking the accounts.
     */
    @Synchronized
    fun setPaused(itemId: String, paused: Boolean) {
        val before = _state.value
        update(recordActivity = false) { state ->
            state.copy(items = state.items.map {
                if (it.id != itemId) it
                else if (paused) it.copy(paused = true, setAsideCents = 0L)
                else it.copy(paused = false)
            })
        }
        val held = before.items.firstOrNull { it.id == itemId }?.setAsideCents ?: 0L
        val released = if (paused) held else 0L
        if (released > 0L) {
            val name = before.items.firstOrNull { it.id == itemId }?.name
            ?: DomainText.t("a bill", "una factura")
            rememberMoneyMove(
            DomainText.t(
                "Paused $name · ${Money.format(released)} released",
                "$name en pausa · se liberaron ${Money.format(released)}",
            ),
            before,
        )
        }
    }

    /**
     * Moves a repeat past the payment due now without taking or spending anything. A skipped payment
     * still counts against the bill's own limit, so a 12-payment run never turns into 13.
     */
    @Synchronized
    fun skipOccurrence(itemId: String) {
        val before = _state.value
        var released = 0L
        update(recordActivity = false) { state ->
            state.copy(
                items = state.items.map { item ->
                    // A payment already part made cannot be skipped: the money that went over would
                    // have nowhere to land, so the bill stays until it is covered or edited.
                    if (item.id != itemId || item.recurrence == Recurrence.ONE_TIME || item.partPaid) {
                        item
                    } else {
                        val due = item.due ?: return@map item
                        val next = Dates.advance(due, item.recurrence) ?: return@map item
                        val paidCount = item.repeatPaid + 1
                        val end = Repeat.endsOn(item)
                        val total = Repeat.total(item)
                        val spent = (end != null && next.isAfter(end)) ||
                            (total != null && paidCount >= total)
                        if (spent) {
                            // Skipping the last payment settles the bill, so its envelope has to go
                            // back with it: a closed bill's hold is not counted as reserved, and
                            // leaving it there would hide money that is still in the accounts — the
                            // same hole pausing a bill had.
                            released = item.setAsideCents
                            item.copy(
                                closed = true,
                                closedBySkip = true,
                                paused = false,
                                onceAmountCents = null,
                                setAsideCents = 0L,
                            )
                        } else {
                            item.copy(
                                dueDate = Dates.key(next),
                                repeatPaid = paidCount,
                                onceAmountCents = null,
                            )
                        }
                    }
                },
            )
        }
        val name = before.items.firstOrNull { it.id == itemId }?.name
        if (released > 0L && name != null) {
            rememberMoneyMove(
            DomainText.t(
                "Skipped $name · ${Money.format(released)} released",
                "$name omitida · se liberaron ${Money.format(released)}",
            ),
            before,
        )
        }
    }

    /** A one-off amount for the payment due now; the rest of the run keeps its own amount. */
    fun setOnceAmount(itemId: String, cents: Long?) = update(recordActivity = false) { state ->
        state.copy(
            items = state.items.map { item ->
                if (item.id != itemId) item
                else {
                    val amount = cents?.takeIf { value -> value > 0L }
                    item.copy(
                        onceAmountCents = amount,
                        // The amount must never be smaller than what has already been paid toward
                        // it, or the bill would owe a negative amount and could never settle.
                        paidTowardCents = item.paidTowardCents.coerceAtMost(amount ?: item.amountCents),
                    )
                }
            },
        )
    }

    /** Replaces the document with sample figures. The previous one is snapshotted first. */
    fun loadDemo(): Boolean {
        val before = _state.value
        if (BudgetStore.snapshot(context, before, "before-demo") == null) return false
        return commit(Demo.state().withDeviceAccessFrom(before))
    }

    /** Returns the app to an empty install, keeping a restore point of what was there. */
    fun clearAll(): Boolean {
        val before = _state.value
        if (BudgetStore.snapshot(context, before, "before-clear") == null) {
            _saveError.value = DomainText.t(
                "Could not make a restore point. Nothing was reset. Free storage and try again.",
                "No se pudo crear un punto de restauración. No se reinició nada. Libera espacio e inténtalo de nuevo.",
            )
            return false
        }
        return commit(Blank.state().withDeviceAccessFrom(before))
    }

    fun restoreSnapshot(name: String): Boolean {
        val restored = BudgetStore.readSnapshot(context, name) ?: return false
        val safety = BudgetStore.snapshot(context, _state.value, "before-restore")
        if (safety == null) {
            _saveError.value = DomainText.t(
            "Could not make a restore point. Nothing was replaced. Free some storage and try again.",
            "No se pudo crear un punto de restauración. No se reemplazó nada. Libera espacio e inténtalo de nuevo.",
        )
            return false
        }
        if (!BudgetStore.rememberUndo(context, safety)) {
            _saveError.value = DomainText.t(
            "Could not register the restore point. Nothing was replaced. Try again.",
            "No se pudo registrar el punto de restauración. No se reemplazó nada. Inténtalo de nuevo.",
        )
            return false
        }
        val committed = commit(restored.copy(settings = restored.settings.copy(onboarded = true))
            .withDeviceAccessFrom(_state.value))
        if (!committed) BudgetStore.rememberUndo(context, null)
        return committed
    }

    /**
     * Imports a backup the way a restore works: the document on screen is kept first, and the driver
     * can put it back with one tap. Importing used to be the only destructive path with no undo.
     */
    fun importBackup(incoming: AppState): Boolean {
        val safety = BudgetStore.snapshot(context, _state.value, "before-import")
        if (safety == null) {
            _saveError.value = DomainText.t(
            "Could not make a restore point. Nothing was replaced. Free some storage and try again.",
            "No se pudo crear un punto de restauración. No se reemplazó nada. Libera espacio e inténtalo de nuevo.",
        )
            return false
        }
        if (!BudgetStore.rememberUndo(context, safety)) {
            _saveError.value = DomainText.t(
            "Could not register the restore point. Nothing was replaced. Try again.",
            "No se pudo registrar el punto de restauración. No se reemplazó nada. Inténtalo de nuevo.",
        )
            return false
        }
        val imported = replaceAll(incoming)
        if (!imported) BudgetStore.rememberUndo(context, null)
        return imported
    }

    /** Puts back the document that was there before the last restore or import. */
    fun undoLastRestore(): Boolean {
        val (name, _) = BudgetStore.undoPoint(context) ?: return false
        val previous = BudgetStore.readSnapshot(context, name) ?: return false
        val restored = commit(previous.copy(settings = previous.settings.copy(onboarded = true))
            .withDeviceAccessFrom(_state.value))
        if (restored) BudgetStore.rememberUndo(context, null)
        return restored
    }

    @Synchronized
    private fun commit(next: AppState): Boolean {
        lastMoneyMove = null
        val fitted = SetAside.fit(next)
        if (!BudgetStore.save(context, fitted)) {
            _saveError.value = DomainText.t(
            "Could not save this change. Your previous budget is safe.",
            "No se pudo guardar este cambio. Tu presupuesto anterior está a salvo.",
        )
            return false
        }
        _saveError.value = null
        _state.value = fitted
        WidgetUpdater.request(context)
        TonightTileService.refresh(context)
        LiveTonight.sync(context, fitted)
        ShiftEndAlarm.sync(context, fitted)
        TargetBoundaryAlarm.sync(context, fitted)
        Reminders.sync(
            context,
            fitted.settings.remindersEnabled,
            fitted.settings,
        )
        runCatching { BillReminderAlarm.sync(context, fitted) }
            .onFailure { AppLog.record(context, "bill reminder alarm", it) }
        runCatching { WeeklyRecapAlarm.sync(context, fitted.settings) }
            .onFailure { AppLog.record(context, "weekly summary alarm", it) }
        runCatching { BackupScheduler.sync(context) }
        Reminders.syncPace(context, fitted.settings.paceAlertEnabled, fitted.settings.paceAlertHour)
        Reminders.syncRollover(
            context,
            fitted.settings.remindersEnabled,
            fitted.settings,
        )
        return true
    }

    fun setSkipped(date: LocalDate, skipped: Boolean) = update { state ->
        val key = Dates.key(date)
        state.copy(skipped = if (skipped) state.skipped + key else state.skipped - key)
    }

    /**
     * Adds or removes one date from the week as it is actually driven, without touching the weekly
     * pattern. A rest day taken for one Sunday should not make every Sunday a driving night.
     */
    fun setDrivenAnyway(date: LocalDate, driven: Boolean) = update { state ->
        val key = Dates.key(date)
        state.copy(
            drivenAnyway = if (driven) state.drivenAnyway + key else state.drivenAnyway - key,
            // Adding a date back is a decision to drive it, so it also lifts a skip on that date.
            skipped = if (driven) state.skipped - key else state.skipped,
        )
    }

    /**
     * A range the driver has planned not to drive. Every date inside it stops being a night, and the
     * week it covers is not carried into the next one as a gap — a holiday is a decision, not a miss.
     * Capped at a year so a mistyped year cannot fill the document with dates.
     */
    fun setTimeOff(from: LocalDate, to: LocalDate, off: Boolean) = update(recordActivity = false) { state ->
        val start = if (to.isBefore(from)) to else from
        val end = if (to.isBefore(from)) from else to
        val keys = generateSequence(start) { it.plusDays(1) }
            .take(400)
            .takeWhile { !it.isAfter(end) }
            .map { Dates.key(it) }
            .toSet()
        state.copy(timeOff = if (off) state.timeOff + keys else state.timeOff - keys)
    }

    /**
     * An expense that is not a bill: a name and an amount, owed by [dueDate] rather than on a payment
     * date with its own repeat, grace period and envelope. An expense already paid is written as
     * settled in the same gesture, so the money leaves the account it came from and the week stops
     * asking for something that is gone — which is what a paid cost entered as a bill kept doing.
     */
    @Synchronized
    fun addExpense(
        name: String,
        cents: Long,
        dueDate: LocalDate,
        paidFrom: Account? = null,
        paidOn: LocalDate = LocalDate.now(),
    ) {
        if (cents <= 0L) return
        val label = name.trim().take(60).ifBlank { DomainText.t("Expense", "Gasto") }
        if (paidFrom == null) {
            addItem(
                BudgetItem(
                    id = UUID.randomUUID().toString(),
                    name = label,
                    amountCents = cents,
                    dueDate = Dates.key(dueDate),
                    recurrence = Recurrence.ONE_TIME,
                ),
            )
            return
        }
        val before = _state.value
        var applied = false
        update(DomainText.t("Expense paid · $label", "Gasto pagado · $label")) { state ->
            // A payment never records money that did not leave an account.
            if (state.availableIn(paidFrom) < cents) return@update state
            applied = true
            state.copy(
                balances = state.balances + (paidFrom to state.balance(paidFrom) - cents),
                items = state.items + BudgetItem(
                    id = UUID.randomUUID().toString(),
                    name = label,
                    amountCents = cents,
                    dueDate = Dates.key(dueDate),
                    recurrence = Recurrence.ONE_TIME,
                    paidTowardCents = cents,
                    closed = true,
                    lastPaidDate = Dates.key(paidOn),
                ),
            )
        }
        if (applied) rememberMoneyMove(DomainText.t("Expense paid · $label", "Gasto pagado · $label"), before)
    }

    fun addItem(item: BudgetItem) = update { state ->
        state.copy(items = state.items + item.copy(name = item.name.trim().ifBlank { DomainText.t("Untitled item", "Artículo sin título") }))
    }

    fun updateItem(item: BudgetItem) = update { state ->
        state.copy(
            items = state.items.map { existing ->
                if (existing.id != item.id) existing
                else item.copy(
                    name = item.name.trim().ifBlank { existing.name },
                    amountCents = item.amountCents.coerceAtLeast(0L),
                    setAsideCents = item.setAsideCents.coerceIn(0L, item.amountCents.coerceAtLeast(0L)),
                    // Same rule as the one-off amount: an edit never leaves more paid than the bill
                    // is worth.
                    paidTowardCents = item.paidTowardCents.coerceAtMost(
                        item.onceAmountCents?.coerceAtLeast(0L) ?: item.amountCents.coerceAtLeast(0L),
                    ),
                )
            },
        )
    }

    fun deleteItem(id: String) = update { state ->
        state.copy(items = state.items.filterNot { it.id == id })
    }

    /** Reserves unassigned money into an item's virtual envelope. Real balances are untouched. */
    @Synchronized
    fun reserve(itemId: String, cents: Long) {
        val before = _state.value
        update { state ->
            val available = state.unassigned()
            state.copy(
                items = state.items.map { item ->
                    // A paused or settled bill is out of the picture, so its envelope is not counted
                    // as reserved. Holding money in one would make it invisible and let it be held
                    // for a second bill, so the hold is refused rather than quietly lost.
                    if (item.id != itemId || item.closed || item.paused) item
                    else {
                        val add = cents.coerceAtLeast(0L).coerceAtMost(minOf(item.remainingCents, available))
                        item.copy(setAsideCents = item.setAsideCents + add)
                    }
                },
            )
        }
        val was = before.items.firstOrNull { it.id == itemId }?.setAsideCents ?: 0L
        val now = _state.value.items.firstOrNull { it.id == itemId }?.setAsideCents ?: 0L
        val name = before.items.firstOrNull { it.id == itemId }?.name
        if (now > was && name != null) {
            rememberMoneyMove(DomainText.t("Held ${Money.format(now - was)} for $name", "Reservados ${Money.format(now - was)} para $name"), before)
        }
    }

    /**
     * Lets money out of a bill's envelope and back to unassigned, so it can be held for something
     * else. [cents] is how much to give back, up to what is actually held — the whole envelope when
     * it is left out. Nothing in the accounts moves: a hold is a label on money that is already
     * there, and releasing it only takes the label back.
     */
    @Synchronized
    fun releaseReservation(itemId: String, cents: Long = Long.MAX_VALUE) {
        val before = _state.value
        update { state ->
            state.copy(
                items = state.items.map { item ->
                    if (item.id != itemId) item
                    else item.copy(
                        setAsideCents = (item.setAsideCents - cents.coerceAtLeast(0L)).coerceAtLeast(0L),
                    )
                },
            )
        }
        val was = before.items.firstOrNull { it.id == itemId }?.setAsideCents ?: 0L
        val now = _state.value.items.firstOrNull { it.id == itemId }?.setAsideCents ?: 0L
        val name = before.items.firstOrNull { it.id == itemId }?.name
        if (now < was && name != null) {
            rememberMoneyMove(DomainText.t("Released ${Money.format(was - now)} from $name", "Liberados ${Money.format(was - now)} de $name"), before)
        }
    }

    /**
     * Records a payment against the payment due now. The money may be any part of what is still
     * owed: a $450 rent paid in two halves is one bill part paid, not a second bill. Only what has
     * left an account is recorded, the bill keeps its due date until the whole amount is covered,
     * and the nightly number, the month ahead and the cash flow all read the remainder meanwhile.
     */
    @Synchronized
    fun markPaid(itemId: String, allocations: Map<Account, Long>, paidOn: LocalDate): Boolean {
        var applied = false
        val before = _state.value
        val itemName = _state.value.items.firstOrNull { it.id == itemId }?.name
            ?: DomainText.t("Bill", "Factura")
        update(DomainText.t("Payment · $itemName", "Pago · $itemName"), itemId = itemId) { state ->
            val item = state.items.firstOrNull { it.id == itemId } ?: return@update state
            val total = allocations.values.sum()
            // The one-off amount, less whatever has already been paid toward it. With set-aside on,
            // paying waits until the occurrence is fully reserved; with it off there is no envelope,
            // so the money leaves the accounts directly.
            val owed = item.amountDueCents
            // More than is owed, or from an account that does not hold it, is refused rather than
            // clamped: a bill never records money that did not leave. A bill whose price was edited
            // down to what was already paid owes nothing, and settles with an empty split.
            if (total > owed) return@update state
            if (total <= 0L && owed > 0L) return@update state
            // Set aside first is the rule while a payment is still ahead. On the day it is due (or
            // after) money that really left has to be recordable even when the envelope did not
            // cover the whole bill — refusing it made the app's own rule stronger than reality.
            val payableNow = item.funded || item.due?.let { !it.isAfter(paidOn) } == true
            if (state.settings.setAsideEnabled && !payableNow) return@update state
            if (allocations.any { (account, cents) -> cents < 0L || cents > state.availableIn(account) }) return@update state

            val balances = state.balances.toMutableMap()
            allocations.forEach { (account, cents) ->
                balances[account] = (balances[account] ?: 0L) - cents
            }

            // What was reserved for the money just paid goes with it; the rest of the envelope stays
            // reserved for whatever is still owed on the same bill.
            val paid = item.copy(setAsideCents = (item.setAsideCents - total).coerceAtLeast(0L))
            val advanced = if (total >= owed) {
                advanceAfterPayment(paid, paidOn)
            } else {
                paid.copy(paidTowardCents = item.paidTowardCents + total)
            }
            applied = true
            state.copy(
                balances = balances,
                items = state.items.map { if (it.id == itemId) advanced else it },
            )
        }
        if (applied && _saveError.value == null) rememberMoneyMove(DomainText.t("Payment · $itemName", "Pago · $itemName"), before)
        return applied && _saveError.value == null
    }

    /**
     * Moves a bill past the occurrence that has just been paid in full: a one-time bill settles, and
     * a repeat takes its next date — or settles when this was the last payment it allows. The
     * one-off amount belongs to the payment just made, so it is cleared either way.
     */
    private fun advanceAfterPayment(item: BudgetItem, paidOn: LocalDate): BudgetItem {
        val settled = item.copy(
            setAsideCents = 0L,
            paidTowardCents = 0L,
            lastPaidDate = Dates.key(paidOn),
            onceAmountCents = null,
            closedBySkip = false,
        )
        if (item.recurrence == Recurrence.ONE_TIME) return settled.copy(closed = true)
        val due = item.due ?: paidOn
        val paidCount = item.repeatPaid + 1
        val nextDue = Repeat.nextAfter(due, item, paidCount)
        // The payment just made was the last one the bill allows, by count or by date: it joins the
        // settled list instead of asking for a date the driver ruled out.
        return if (nextDue == null) {
            settled.copy(closed = true, repeatPaid = paidCount)
        } else {
            settled.copy(dueDate = Dates.key(nextDue), repeatPaid = paidCount)
        }
    }

    /**
     * Saves a night. A night that is already logged is replaced, not added beside itself: its old
     * figures are backed out of the balances first, so saving the dialog twice leaves one row for
     * the night and the right money in the accounts.
     */
    fun logShift(shift: Shift) {
        val replacing = _state.value.shifts.any { it.date == shift.date && it.id != shift.id }
        update(
            if (replacing) DomainText.t("Shift replaced · ${shift.date}", "Turno reemplazado · ${shift.date}")
            else DomainText.t("Shift logged · ${shift.date}", "Turno registrado · ${shift.date}"),
        ) {
            state -> ShiftProjection.log(state, shift)
        }
    }

    /** Logs several budget nights atomically, using the same replacement rules as a single close-out. */
    fun logShifts(shifts: List<Shift>) = update(
        DomainText.t(
            "Shifts logged · ${shifts.size} budget nights",
            if (shifts.size == 1) "1 turno registrado · 1 noche del presupuesto"
            else "${shifts.size} turnos registrados · ${shifts.size} noches del presupuesto",
        ),
    ) { state ->
        shifts.distinctBy { it.date }.fold(state) { current, shift ->
            ShiftProjection.log(current, shift)
        }
    }

    /**
     * A single fare logged from the notification. It is added to tonight's shift rather than
     * replacing it, so a night of rides builds up one fare at a time.
     */
    fun quickLog(
        platform: Account,
        cents: Long,
        tipCents: Long = 0L,
        /** The night the fare belongs to. Null means the night running now. */
        night: LocalDate? = null,
        /** Minutes after midnight the fare was earned, or -1 when the time is not recorded. */
        atMinute: Int = -1,
        tipInCash: Boolean = false,
    ): Boolean {
        if (cents < 0L || tipCents < 0L || (cents == 0L && tipCents == 0L)) return false
        val before = _state.value
        // Before the cut-off hour a fare still belongs to the night that started yesterday, unless
        // the driver picked a date on the pad.
        val nightDate = night ?: Dates.nightDateAt(_state.value.settings)
        val date = Dates.key(nightDate)
        val fare = FareEntry(
            id = UUID.randomUUID().toString(),
            atMinute = atMinute.coerceIn(-1, 1_439),
            platform = platform,
            cents = cents,
            tipCents = tipCents,
            tipInCash = tipInCash,
        )
        val label = buildString {
            if (cents > 0L) append(DomainText.t("${Money.format(cents)} fare", "tarifa de ${Money.format(cents)}"))
            if (tipCents > 0L) {
                if (isNotEmpty()) append(" + ")
                append(
                    if (tipInCash) DomainText.t("${Money.format(tipCents)} cash tip", "propina en efectivo de ${Money.format(tipCents)}")
                    else DomainText.t("${Money.format(tipCents)} tip", "propina de ${Money.format(tipCents)}"),
                )
            }
        }
        update("${platform.label} · $label") { state ->
            val addition = QuickLog.shiftFor(
                date = date,
                platform = platform,
                cents = cents,
                id = UUID.randomUUID().toString(),
                tipCents = tipCents,
                fare = fare,
                tipInCash = tipInCash,
            )
            val shifts = QuickLog.apply(
                state.shifts,
                date,
                platform,
                cents,
                addition.id,
                tipCents,
                fare,
                tipInCash = tipInCash,
            )
            if (shifts == state.shifts) return@update state
            val previous = state.shifts.firstOrNull { it.date == date }
            val updated = shifts.firstOrNull { it.date == date } ?: return@update state
            val classified = classifyPendingEarnings(state, previous, updated)
            val classifiedShifts = shifts.map { if (it.id == classified.id) classified else it }
            val pending = applyPending(
                state,
                if (previous == null) state.pending else applyPending(state, state.pending, previous, -1),
                classified,
                1,
            )
            state.copy(
                balances = applyShift(state.balances, addition, 1),
                pending = pending,
                shifts = classifiedShifts,
            )
        }
        return _state.value !== before && _saveError.value == null
    }

    /** An edit may move a night onto a date that already has a row, so it merges the same way. */
    fun updateShift(shift: Shift) = update(
        DomainText.t("Shift corrected · ${shift.date}", "Turno corregido · ${shift.date}"),
    ) { state -> correctShift(state, shift) }

    private fun correctShift(state: AppState, shift: Shift): AppState {
        val previous = state.shifts.firstOrNull { it.id == shift.id } ?: return state
        val classified = classifyPendingEarnings(state, previous, shift)
        val merged = Shifts.upsert(state.shifts.filterNot { it.id == shift.id }, classified)
        val sameDate = merged.replaced
        var balances = applyShift(state.balances, previous, -1)
        var pending = applyPending(state, state.pending, previous, -1)
        if (sameDate != null) {
            balances = applyShift(balances, sameDate, -1)
            pending = applyPending(state, pending, sameDate, -1)
        }
        return state.copy(
            balances = applyShift(balances, classified, 1),
            pending = applyPending(state, pending, classified, 1),
            shifts = merged.shifts,
        )
    }

    /** Save an import in one write. A failed write leaves every night and balance untouched. */
    @Synchronized
    fun importShifts(amends: List<Shift>, additions: List<Shift>): Boolean {
        val before = _state.value
        if (amends.isEmpty() && additions.isEmpty()) return false
        if (amends.map { it.id }.distinct().size != amends.size ||
            additions.map { it.date }.distinct().size != additions.size ||
            amends.any { change -> before.shifts.none { it.id == change.id } } ||
            additions.any { addition -> before.shifts.any { it.date == addition.date } }
        ) return false
        val corrected = amends.fold(before, ::correctShift)
        val next = additions.fold(corrected, ShiftProjection::log)
        if (next == before) return true
        update(DomainText.t("Earnings imported", "Ganancias importadas")) { next }
        return _state.value !== before
    }

    /**
     * A meal bought during the night, logged on its own.
     *
     * Food had no way in but the shift dialog, and that dialog replaces the night it is opened for:
     * a $12 dinner on a night already saved either wiped its earnings or, dated a day later, became
     * a second night that was never driven. This writes the cost onto the row that already holds the
     * night and leaves its takings, hours and fares untouched. A night with nothing logged yet gets a
     * row carrying the cost alone, which no night count reads as a night worked.
     */
    fun logFood(cents: Long, account: Account = Account.BANK, night: LocalDate? = null) {
        if (cents <= 0L) return
        // Before the cut-off hour a late dinner still belongs to the night that started yesterday.
        val date = Dates.key(night ?: Dates.nightDateAt(_state.value.settings))
        update(DomainText.t("Food · ${Money.format(cents)}", "Comida · ${Money.format(cents)}")) { state ->
            if (!canRecordCost(state, account, cents)) return@update state
            val existing = state.shifts.firstOrNull { it.date == date }
            val cost = NightCost(DomainText.t("Food", "Comida"), cents, account)
            val row = existing?.copy(
                foodCents = existing.foodCents + cents,
                // Each meal keeps the account it was paid from, so a dinner off the bank and a
                // coffee from cash both leave the balance the driver actually used.
                foodItems = existing.foodItems + cost,
                foodAccount = if (existing.foodCents > 0L) existing.foodAccount else account,
            ) ?: Shift(
                id = UUID.randomUUID().toString(),
                date = date,
                foodCents = cents,
                foodAccount = account,
                foodItems = listOf(cost),
            )
            state.copy(
                balances = applyShift(
                    if (existing == null) state.balances else applyShift(state.balances, existing, -1),
                    row,
                    1,
                ),
                shifts = if (existing == null) {
                    (state.shifts + row).sortedByDescending { it.date }
                } else {
                    state.shifts.map { if (it.id == existing.id) row else it }
                },
            )
        }
    }

    // Existing real overdrafts can be recorded. Pending payouts must never fund a cost.
    private fun canRecordCost(state: AppState, account: Account, cents: Long): Boolean =
        cents > 0L && (state.payoutTiming(account) != PayoutTiming.WEEKLY ||
            state.pendingBalance(account) <= 0L || cents <= state.availableIn(account))

    /**
     * Anything paid for that is neither fuel nor food: a toll, parking, a car wash, a phone top-up.
     * Fuel has its own receipt and food its own pad; without this the only way to record a spend was
     * to type a new balance, which left the money unexplained and, with set-aside on, quietly took it
     * out of a bill's envelope. This writes it onto the night it happened and charges it to the
     * account it came from, so the week's spending, the net and the balances all read it at once.
     *
     * The document from just before it is kept as the last money move, so a mistyped spend can be
     * put back with the same one-step Undo as a payment. Returns that move's undo label, or null
     * when nothing was saved, so a snackbar's Undo can name the exact move it offers to put back.
     */
    @Synchronized
    fun logSpend(
        label: String,
        cents: Long,
        account: Account = Account.BANK,
        /** The night the money left. Null means tonight. */
        night: LocalDate? = null,
    ): String? {
        if (cents <= 0L) return null
        val before = _state.value
        val what = label.trim().take(40).ifBlank { DomainText.t("Spend", "Gasto") }
        val date = Dates.key(night ?: Dates.nightDateAt(_state.value.settings))
        update("$what · ${Money.format(cents)}") { state ->
            if (!canRecordCost(state, account, cents)) return@update state
            val existing = state.shifts.firstOrNull { it.date == date }
            val cost = NightCost(what, cents, account)
            val row = existing?.copy(
                otherCents = existing.otherCents + cents,
                otherItems = existing.otherItems + cost,
            ) ?: Shift(
                id = UUID.randomUUID().toString(),
                date = date,
                otherCents = cents,
                otherItems = listOf(cost),
            )
            state.copy(
                balances = applyShift(
                    if (existing == null) state.balances else applyShift(state.balances, existing, -1),
                    row,
                    1,
                ),
                shifts = if (existing == null) {
                    (state.shifts + row).sortedByDescending { it.date }
                } else {
                    state.shifts.map { if (it.id == existing.id) row else it }
                },
            )
        }
        if (_state.value === before) return null
        val move = DomainText.t("Spend · $what · ${Money.format(cents)}", "Gasto · $what · ${Money.format(cents)}")
        rememberMoneyMove(move, before)
        return move
    }

    /**
     * A ride the passenger paid in cash.
     *
     * [cashCents] is the money in the hand, which is all this needs. [fareCents] and [uberCents]
     * are optional and only describe Uber's side: with [uberCents] left at 0 nothing comes out of the
     * Uber balance, because Uber takes its cut out of the next payout instead — the driver's own way
     * of keeping the two sides balanced, and the balance they reconcile with their bank shows it.
     */
    fun logCashRide(
        cashCents: Long,
        fareCents: Long = 0L,
        uberCents: Long = 0L,
        night: LocalDate? = null,
    ) {
        if (cashCents <= 0L) return
        val fare = if (fareCents > 0L) fareCents else cashCents
        val date = Dates.key(night ?: Dates.nightDateAt(_state.value.settings))
        val ride = CashRide(
            id = UUID.randomUUID().toString(),
            fareCents = fare,
            cashCents = cashCents,
            uberCents = uberCents,
        )
        update(DomainText.t("Cash ride · ${Money.format(cashCents)}", "Viaje en efectivo · ${Money.format(cashCents)}")) { state ->
            val existing = state.shifts.firstOrNull { it.date == date }
            val row = existing?.copy(cashRides = existing.cashRides + ride) ?: Shift(
                id = UUID.randomUUID().toString(),
                date = date,
                cashRides = listOf(ride),
            )
            state.copy(
                balances = applyShift(
                    if (existing == null) state.balances else applyShift(state.balances, existing, -1),
                    row,
                    1,
                ),
                shifts = if (existing == null) {
                    (state.shifts + row).sortedByDescending { it.date }
                } else {
                    state.shifts.map { if (it.id == existing.id) row else it }
                },
            )
        }
    }

    fun deleteShift(id: String) = update(DomainText.t("Shift removed", "Turno eliminado")) { state ->
        val previous = state.shifts.firstOrNull { it.id == id } ?: return@update state
        state.copy(
            balances = applyShift(state.balances, previous, -1),
            pending = applyPending(state, state.pending, previous, -1),
            shifts = state.shifts.filterNot { it.id == id },
        )
    }

    /** Preserves historical payout mode while assigning any increase to the current preference. */
    private fun classifyPendingEarnings(
        state: AppState,
        previous: Shift?,
        incoming: Shift,
    ): Shift {
        if (previous == null && incoming.pendingEarnings != null) return incoming
        val pending = state.gigAccounts().mapNotNull { platform ->
            val currentTotal = (incoming.earningsFor(platform) + incoming.tipsFor(platform)).coerceAtLeast(0L)
            val previousTotal = previous?.let {
                (it.earningsFor(platform) + it.tipsFor(platform)).coerceAtLeast(0L)
            } ?: 0L
            val previousPending = when {
                previous == null -> 0L
                previous.pendingEarnings != null -> previous.pendingEarnings[platform] ?: 0L
                state.payoutTiming(platform) == PayoutTiming.WEEKLY -> previousTotal
                else -> 0L
            }.coerceIn(0L, previousTotal)
            val newPending = when {
                currentTotal < previousTotal ->
                    (previousPending - (previousTotal - currentTotal)).coerceAtLeast(0L)
                currentTotal > previousTotal && state.payoutTiming(platform) == PayoutTiming.WEEKLY ->
                    previousPending + (currentTotal - previousTotal)
                else -> previousPending
            }.coerceAtMost(currentTotal)
            if (newPending > 0L) platform to newPending else null
        }.toMap()
        return incoming.copy(pendingEarnings = pending)
    }

    /** Applies a real payout to the oldest outstanding shift amounts and the aggregate balance. */
    private fun consumePending(state: AppState, platform: Account, cents: Long): AppState {
        val toClear = cents.coerceAtMost(state.pendingBalance(platform)).coerceAtLeast(0L)
        if (toClear == 0L) return state
        var remaining = toClear
        val updatedShifts = state.shifts.toMutableList()
        val oldestFirst = state.shifts.indices.sortedBy { state.shifts[it].date }
        for (index in oldestFirst) {
            if (remaining == 0L) break
            val shift = updatedShifts[index]
            val markers = shift.pendingEarnings?.toMutableMap() ?: mutableMapOf()
            val outstanding = markers[platform] ?: 0L
            if (outstanding <= 0L) continue
            val consumed = minOf(outstanding, remaining)
            val left = outstanding - consumed
            if (left == 0L) markers.remove(platform) else markers[platform] = left
            updatedShifts[index] = shift.copy(pendingEarnings = markers)
            remaining -= consumed
        }
        val aggregateLeft = state.pendingBalance(platform) - toClear
        val pending = if (aggregateLeft == 0L) state.pending - platform
            else state.pending + (platform to aggregateLeft)
        return state.copy(shifts = updatedShifts, pending = pending)
    }

    /**
     * Platform earnings move in and out of pending with the shift they came from. Only the platform
     * sides are touched: gas and food leave the accounts immediately and were never pending.
     */
    private fun applyPending(
        state: AppState,
        pending: Map<Account, Long>,
        shift: Shift,
        sign: Int,
    ): Map<Account, Long> {
        val out = pending.toMutableMap()
        fun bump(account: Account, cents: Long) {
            if (cents <= 0L) return
            out[account] = ((out[account] ?: 0L) + sign * cents).coerceAtLeast(0L)
        }
        state.gigAccounts().forEach { platform ->
            val cents = if (shift.pendingEarnings != null) {
                shift.pendingEarnings[platform] ?: 0L
            } else if (state.payoutTiming(platform) == PayoutTiming.WEEKLY) {
                shift.earningsFor(platform) + shift.tipsFor(platform)
            } else {
                0L
            }
            bump(platform, cents)
        }
        return out.filterValues { it > 0L }
    }

    private fun applyShift(balances: Map<Account, Long>, shift: Shift, sign: Int): Map<Account, Long> {
        val out = balances.toMutableMap()
        fun bump(account: Account, cents: Long) {
            out[account] = (out[account] ?: 0L) + sign * cents
        }
        shift.gigAccountsOn.forEach { platform ->
            bump(platform, shift.earningsFor(platform) + shift.tipsFor(platform))
        }
        // Cash tips land in a pocket, not in a platform balance, and an adjustment is a correction
        // to money that already reached the bank.
        bump(Account.CASH, shift.cashTipsCents)
        bump(Account.BANK, shift.adjustmentCents)
        bump(shift.gasAccount, -shift.gasCents)
        // Food is charged per meal account, so the balance that paid is the one that shrinks.
        shift.foodCharges.forEach { (account, cents) -> bump(account, -cents) }
        // A spend logged as it happened carries its own account, so a toll paid in cash and a phone
        // top-up from the bank are not charged to the night's other account instead. Whatever is
        // left over — the flat figure a night saved before costs were itemised — still comes from it.
        val claimed = shift.otherItems.filter { it.account != null }
        claimed.forEach { cost -> bump(cost.account ?: shift.otherAccount, -cost.cents) }
        bump(shift.otherAccount, -(shift.otherCents - claimed.sumOf { it.cents }).coerceAtLeast(0L))
        // A cash ride: the passenger's money went into a pocket, and Uber's cut came out of the
        // platform balance. That balance is allowed to go negative for it — the Uber app shows the
        // same hole after a cash trip, and card trips fill it back in.
        shift.cashRides.forEach { ride ->
            bump(Account.CASH, ride.cashCents)
            bump(Account.UBER, -ride.feeCents)
        }
        // No floor: an account that went below zero is showing a real overdraft — a tank paid from a
        // bank that did not hold it, or Uber's cut on a cash ride — and clamping it at zero used to
        // make the money vanish, so a bill could read as funded by cash that was never there.
        return out
    }

    companion object {
        @Volatile
        private var instance: BudgetRepository? = null

        fun get(context: Context): BudgetRepository =
            instance ?: synchronized(this) {
                instance ?: BudgetRepository(context.applicationContext).also { instance = it }
            }
    }
}
