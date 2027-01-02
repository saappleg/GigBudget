package com.steven.nightlybudget.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.steven.nightlybudget.ui.icons.AppIcons as Icons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.steven.nightlybudget.BuildConfig
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.DomainText
import com.steven.nightlybudget.domain.FillUp
import com.steven.nightlybudget.data.ScreenshotTextReader
import com.steven.nightlybudget.data.BackupFolder
import com.steven.nightlybudget.domain.Coach
import com.steven.nightlybudget.domain.Fuel
import com.steven.nightlybudget.domain.Horizon
import com.steven.nightlybudget.domain.Projection
import com.steven.nightlybudget.domain.FuelReceipt
import com.steven.nightlybudget.domain.FuelSummary
import com.steven.nightlybudget.domain.ReceiptScanner
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.PayoutForecast
import com.steven.nightlybudget.domain.PayoutTiming
import com.steven.nightlybudget.domain.Reconcile
import com.steven.nightlybudget.domain.SetAside
import com.steven.nightlybudget.domain.MoneyActivity
import com.steven.nightlybudget.domain.TargetResult
import com.steven.nightlybudget.domain.Vehicle
import com.steven.nightlybudget.domain.VehicleReading
import com.steven.nightlybudget.ui.theme.LocalHeroColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import androidx.compose.ui.res.stringResource
import com.steven.nightlybudget.R

@Composable
fun BalancesScreen(
    state: AppState,
    target: TargetResult,
    actions: AppActions,
    balanceDrafts: Map<Account, String>,
    onBalanceDraftsChange: (Map<Account, String>) -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** What the chrome (app bar above, nav capsule below) covers, so the list can run under it. */
    chromePadding: PaddingValues = PaddingValues(),
    /** Reports a delete with an Undo action instead of stopping to confirm it. */
    onUndo: (String, () -> Unit) -> Unit = { text, _ -> onMessage(text) },
    /** Open with the pending payouts panel expanded, when Tonight sent the driver here. */
    expandPendingPayouts: Boolean = false,
) {
    val accounts = state.visibleAccounts()
    val saved = remember(state.balances, accounts) {
        accounts.associateWith { Money.plain(state.balance(it)) }
    }
    val drafts = balanceDrafts
    var loggingFillUp by remember { mutableStateOf(false) }
    var addingAccount by remember { mutableStateOf(false) }
    var transferring by remember { mutableStateOf(false) }
    var loggingSpend by remember { mutableStateOf(false) }
    var editingVehicle by remember { mutableStateOf(false) }
    var fillDraft by remember { mutableStateOf<FuelReceipt?>(null) }
    var scanningReceipt by remember { mutableStateOf(false) }
    var importingPayout by remember { mutableStateOf(false) }

    val fuel = remember(state.fillUps) { Fuel.summary(state.fillUps) }
    // The car's own costs read the pump's measured figure when there is one, and the charger's rate
    // when the driver has told the app the car is electric.
    val vehicle = remember(state.settings, state.shifts, fuel.costPerMileCents, target.today) {
        Vehicle.reading(state, target.today, fuel.costPerMileCents)
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Templates read in composition; click handlers format them without touching resources from
    // LocalContext inside a composable.
    val receiptUnreadable = stringResource(R.string.ui_balancesscreen_receipt_unreadable)
    val noFillupFigures = stringResource(R.string.ui_balancesscreen_no_fillup_figures)
    val savedAmountTemplate = stringResource(R.string.ui_balancesscreen_saved_amount)
    val balancesSavedFreedTemplate = stringResource(R.string.ui_balancesscreen_balances_saved_freed)
    val balancesSaved = stringResource(R.string.ui_balancesscreen_balances_saved)
    val saveBalancesFailed = stringResource(R.string.ui_balancesscreen_save_failed)
    val putBackTemplate = stringResource(R.string.ui_balancesscreen_put_back)
    val nothingToPutBack = stringResource(R.string.ui_balancesscreen_nothing_to_put_back)
    val fillupDeleted = stringResource(R.string.ui_balancesscreen_fillup_deleted)
    val fillupSavedTemplate = stringResource(R.string.ui_balancesscreen_fillup_saved)
    val vehicleSaved = stringResource(R.string.ui_balancesscreen_vehicle_saved)
    val transferFailed = stringResource(R.string.ui_balancesscreen_transfer_failed)
    val transferMovedFeeTemplate = stringResource(R.string.ui_balancesscreen_transfer_moved_fee)
    val transferMovedTemplate = stringResource(R.string.ui_balancesscreen_transfer_moved)
    val noPayoutsAdded = stringResource(R.string.ui_balancesscreen_no_payouts_added)
    val onePayoutAdded = stringResource(R.string.ui_balancesscreen_one_payout_added)
    val payoutsAddedTemplate = stringResource(R.string.ui_balancesscreen_payouts_added)
    val accountAddedTemplate = stringResource(R.string.ui_balancesscreen_account_added)
    val receiptPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            scanningReceipt = true
            val text = ScreenshotTextReader.read(context, uri)
            scanningReceipt = false
            if (text.isNullOrBlank()) {
                onMessage(receiptUnreadable)
                return@launch
            }
            val parsed = ReceiptScanner.parse(text)
            if (parsed.isEmpty) {
                onMessage(noFillupFigures)
                return@launch
            }
            fillDraft = parsed
            loggingFillUp = true
        }
    }

    val parsed = accounts.associateWith { drafts[it]?.toCentsOrZero() }
    val invalid = parsed.values.any { it == null }
    val changed = !invalid && accounts.any { parsed[it] != state.balance(it) }

    fun supportingFor(account: Account): String? {
        val entered = drafts[account]?.toCentsOrZero() ?: return null
        val current = state.balance(account)
        val changed = if (entered == current) null else {
            String.format(Locale.getDefault(), savedAmountTemplate, Money.format(current))
        }
        return listOfNotNull(account.hint?.takeIf { !account.builtIn }, changed).joinToString(" · ")
            .ifBlank { null }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            // The page runs under the glass chrome, so the bars' height is content padding here
            // rather than a band the list cannot reach: items scroll beneath the blur instead of
            // stopping short of it.
            top = 4.dp + chromePadding.calculateTopPadding(),
            bottom = 28.dp + chromePadding.calculateBottomPadding(),
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "total") {
            val hero = LocalHeroColors.current
            Surface(
                color = hero.container,
                shape = MaterialTheme.shapes.extraLarge,
                border = BorderStroke(1.dp, hero.content.copy(alpha = 0.08f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.fillMaxWidth().padding(24.dp)) {
                    Text(
                        stringResource(R.string.ui_balancesscreen_available_for_bill_targets),
                        style = MaterialTheme.typography.labelSmall,
                        color = hero.muted,
                    )
                    Spacer(Modifier.height(10.dp))
                    MoneyFigure(cents = state.unassigned(), color = hero.accent)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(
                            R.string.ui_balancesscreen_total_from,
                            Money.format(state.totalBalance()),
                            Dates.short(target.today),
                            budgetNightEndLabel(state.settings, target.today),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = hero.muted,
                    )
                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(color = hero.content.copy(alpha = 0.12f))
                    Spacer(Modifier.height(12.dp))
                    if (state.settings.setAsideEnabled) {
                        Text(
                            stringResource(
                                R.string.ui_balancesscreen_reserved_for_bills,
                                Money.format(state.reservedForItems()),
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = hero.content,
                        )
                    }
                    Text(
                        stringResource(
                            R.string.ui_balancesscreen_still_to_earn,
                            Money.format(state.neededForEverything(target.today)),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = hero.content,
                    )
                    val upcomingAllowanceNeeds = state.scheduledAllowanceNeed(target)
                    Text(
                        stringResource(
                            R.string.ui_balancesscreen_gas_food_next_7,
                            Money.format(upcomingAllowanceNeeds),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = hero.muted,
                    )
                    if (state.pendingTotal() > 0L) {
                        Text(
                            stringResource(
                                R.string.ui_balancesscreen_pending_payouts_not_in_hand,
                                Money.format(state.pendingTotal()),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = hero.muted,
                        )
                    }
                    if (state.totalBackupBalanceOwed() > 0L) {
                        Text(
                            stringResource(
                                R.string.ui_balancesscreen_backup_advances_owed,
                                Money.format(state.totalBackupBalanceOwed()),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = hero.muted,
                        )
                    }
                    if (state.settings.setAsideEnabled) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            stringResource(R.string.ui_balancesscreen_set_aside_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = hero.muted,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Spacer(Modifier.height(6.dp))
                    val safeToSpend = state.safeToSpend(target)
                    Text(
                        stringResource(R.string.ui_balancesscreen_safe_to_spend, Money.format(safeToSpend)),
                        style = MaterialTheme.typography.titleSmall,
                        color = hero.accent,
                    )
                    Text(
                        stringResource(R.string.ui_balancesscreen_safe_to_spend_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = hero.muted,
                    )
                    // The part of a cash ride Uber has already taken out of the platform balance. It
                    // shows as a smaller payout later, so it is named here rather than looking like a
                    // bad night when the transfer lands short.
                    val cashCut = remember(state.shifts) { state.shifts.sumOf { it.cashRideFeeCents } }
                    if (cashCut > 0L) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            stringResource(
                                R.string.ui_balancesscreen_uber_cash_cut,
                                Money.format(cashCut),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = hero.muted,
                        )
                    }
                }
            }
        }

        item(key = "account-balances") {
            PanelCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.ui_balancesscreen_account_balances),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { addingAccount = true }) {
                            Text(stringResource(R.string.ui_accountmanager_add_account))
                        }
                    }
                    Text(
                        stringResource(R.string.ui_balancesscreen_account_balances_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    accounts.forEachIndexed { index, account ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(account.label, style = MaterialTheme.typography.bodyMedium)
                                val pending = state.pendingBalance(account).takeIf {
                                    account.gig && state.payoutTiming(account) == PayoutTiming.WEEKLY && it > 0L
                                }
                                if (pending != null) {
                                    Text(
                                        stringResource(
                                            R.string.ui_balancesscreen_pending_payout_line,
                                            Money.format(pending),
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Text(
                                Money.format(state.balance(account)),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        if (index < accounts.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                        }
                    }
                }
            }
        }

        item(key = "update") {
            ExpandablePanel(
                title = stringResource(R.string.ui_balancesscreen_edit_account_balances),
                summary = if (changed) {
                    stringResource(R.string.ui_balancesscreen_unsaved_balances)
                } else {
                    stringResource(R.string.ui_balancesscreen_saved_balances)
                },
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        stringResource(R.string.ui_balancesscreen_edit_balances_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DraftMoneyField(
                            label = stringResource(R.string.ui_balancesscreen_cash),
                            value = drafts[Account.CASH].orEmpty(),
                            onValueChange = { onBalanceDraftsChange(drafts + (Account.CASH to it)) },
                            modifier = Modifier.weight(1f),
                            supporting = supportingFor(Account.CASH),
                        )
                        DraftMoneyField(
                            label = stringResource(R.string.ui_balancesscreen_bank),
                            value = drafts[Account.BANK].orEmpty(),
                            onValueChange = { onBalanceDraftsChange(drafts + (Account.BANK to it)) },
                            modifier = Modifier.weight(1f),
                            supporting = supportingFor(Account.BANK),
                        )
                    }
                    state.moneyAccounts().drop(2).chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { account ->
                                DraftMoneyField(
                                    label = account.label,
                                    value = drafts[account].orEmpty(),
                                    onValueChange = { onBalanceDraftsChange(drafts + (account to it)) },
                                    modifier = Modifier.weight(1f),
                                    supporting = supportingFor(account),
                                )
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                    state.platforms().chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { account ->
                                DraftMoneyField(
                                    label = account.label,
                                    value = drafts[account].orEmpty(),
                                    onValueChange = { onBalanceDraftsChange(drafts + (account to it)) },
                                    modifier = Modifier.weight(1f),
                                    supporting = supportingFor(account),
                                )
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                    if (invalid) {
                        Text(
                            stringResource(R.string.ui_balancesscreen_invalid_balance),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                // Saving a lower total takes the same money out of the envelopes, so
                                // say so rather than letting the reserved figure change unexplained.
                                val freed = SetAside.overhangAt(
                                    state,
                                    parsed.values.filterNotNull().sum(),
                                )
                                val ok = actions.setBalances(parsed.mapValues { (_, cents) -> cents ?: 0L })
                                if (ok) {
                                    // Saved values are now the drafts, so later edits start clean.
                                    onBalanceDraftsChange(emptyMap())
                                    onMessage(
                                        if (freed > 0L) {
                                            String.format(
                                                Locale.getDefault(),
                                                balancesSavedFreedTemplate,
                                                Money.format(freed),
                                            )
                                        } else {
                                            balancesSaved
                                        },
                                    )
                                } else {
                                    onMessage(saveBalancesFailed)
                                }
                            },
                            enabled = changed,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                stringResource(R.string.ui_balancesscreen_save_balances),
                                maxLines = 1,
                            )
                        }
                        OutlinedButton(
                            onClick = { onBalanceDraftsChange(saved) },
                            enabled = changed,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                stringResource(R.string.ui_balancesscreen_reset),
                                maxLines = 1,
                            )
                        }
                    }
                    if (changed) {
                        val projectedTotal = parsed.values.filterNotNull().sum()
                        Text(
                            stringResource(
                                R.string.ui_balancesscreen_new_total,
                                Money.format(projectedTotal),
                                Money.format(
                                    (projectedTotal - state.reservedForItems() - state.pendingTotal())
                                        .coerceAtLeast(0L),
                                ),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        item(key = "plaid-bank-balances") {
            PlaidBankBalancesCard(
                state = state,
                actions = actions,
                onMessage = onMessage,
            )
        }

        item(key = "platform-backup-balances") {
            BackupBalanceCard(
                state = state,
                actions = actions,
                onMessage = onMessage,
            )
        }

        if (state.gigAccounts().any {
                state.payoutTiming(it) == PayoutTiming.WEEKLY && state.pendingBalance(it) > 0L
            }
        ) {
            item(key = "pending") {
                PendingCard(
                    state = state,
                    actions = actions,
                    onMessage = onMessage,
                    initiallyExpanded = expandPendingPayouts,
                )
            }
        }

        // The one-tap way back from a mis-tapped payment, payout or reconciliation. The label is in
        // the key so a new move brings its own row instead of leaving the old one on screen.
        val undoLabel = actions.moneyUndoLabel()
        val undoToken = actions.moneyUndoToken()
        if (undoLabel != null && undoToken != null) {
            item(key = "money-undo-$undoToken") {
                PanelCard(Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.ui_balancesscreen_last_money_move),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(undoLabel, style = MaterialTheme.typography.bodyMedium)
                        }
                        TextButton(onClick = {
                            val undone = actions.undoMoneyMove(undoToken)
                            onMessage(
                                if (undone != null) {
                                    String.format(Locale.getDefault(), putBackTemplate, undone)
                                } else {
                                    nothingToPutBack
                                },
                            )
                        }) { Text(stringResource(R.string.ui_balancesscreen_undo)) }
                    }
                }
            }
        }

        item(key = "flow-header") {
            SectionHeader(
                text = stringResource(R.string.ui_balancesscreen_cash_flow),
                trailing = stringResource(R.string.ui_balancesscreen_today),
            )
        }

        item(key = "projection") { ProjectionCard(state = state, today = target.today) }

        item(key = "off-device") { OffDeviceCard(state = state, onMessage = onMessage) }

        item(key = "reconcile") {
            ReconcileCard(state = state, actions = actions, onMessage = onMessage)
        }

        item(key = "payout-forecast") {
            val forecast = remember(state, target.today) { PayoutForecast.read(state, target.today) }
            PayoutForecastCard(
                forecast = forecast,
                onImport = { importingPayout = true },
            )
        }

        item(key = "payouts") {
            PayoutCard(state = state, today = target.today, actions = actions)
        }

        item(key = "transfer") {
            PanelCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(
                        stringResource(R.string.ui_balancesscreen_move_money),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        stringResource(R.string.ui_balancesscreen_transfer_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { transferring = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.ui_balancesscreen_transfer_between_accounts)) }
                }
            }
        }

        // The week's whole spending side in one place: a cost the app does not hold here is money
        // the week cannot account for, so the button that records one sits with the total.
        item(key = "spending") {
            val weekStart = target.weekSummary.start
            val weekEnd = target.weekSummary.end
            // Gas comes from the pump log and from the nights that typed a figure instead, the same
            // two places the balances are charged from — a fill-up-only total left money that had
            // already left the accounts out of the one screen that is supposed to explain them.
            val gas = state.spentGasBetween(weekStart, weekEnd)
            val food = state.shifts.filter { row ->
                val date = Dates.parse(row.date) ?: return@filter false
                !date.isBefore(weekStart) && !date.isAfter(weekEnd)
            }.sumOf { it.foodCents }
            val other = state.spentOtherBetween(weekStart, weekEnd)
            PanelCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(
                        stringResource(R.string.ui_balancesscreen_spending_this_week),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        stringResource(R.string.ui_balancesscreen_spending_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    KeyValueRow(
                        stringResource(R.string.ui_balancesscreen_gas_pump_nights),
                        Money.format(gas),
                    )
                    KeyValueRow(stringResource(R.string.ui_balancesscreen_food), Money.format(food))
                    KeyValueRow(
                        stringResource(R.string.ui_balancesscreen_everything_else),
                        Money.format(other),
                    )
                    Spacer(Modifier.height(4.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                    Spacer(Modifier.height(4.dp))
                    KeyValueRow(
                        stringResource(R.string.ui_balancesscreen_total_spent),
                        Money.format(gas + food + other),
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { loggingSpend = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.ui_balancesscreen_log_a_spend)) }
                }
            }
        }

        item(key = "fuel-header") {
            SectionHeader(
                text = stringResource(R.string.ui_balancesscreen_gas_miles),
                trailing = when (state.fillUps.size) {
                    0 -> stringResource(R.string.ui_balancesscreen_nothing_logged)
                    1 -> stringResource(R.string.ui_balancesscreen_one_fill_up)
                    else -> stringResource(
                        R.string.ui_balancesscreen_fill_ups_count,
                        state.fillUps.size,
                    )
                },
            )
        }

        item(key = "fuel") {
            FuelPanel(
                summary = fuel,
                weekSpendCents = Fuel.spentBetween(state.fillUps, target.weekSummary.start, target.weekSummary.end),
                onLog = { loggingFillUp = true },
                onScan = {
                    receiptPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
                scanning = scanningReceipt,
            )
        }

        item(key = "vehicle") {
            VehicleCard(
                reading = vehicle,
                electric = state.settings.electricVehicle,
                onEdit = { editingVehicle = true },
            )
        }

        item(key = "car-ledger") {
            CarLedgerCard(state = state, today = target.today, actions = actions)
        }

        if (state.fillUps.isNotEmpty()) item(key = "fill-up-history") {
            val latest = state.fillUps.maxByOrNull { it.date }
            val latestDate = latest?.let { Dates.short(Dates.parse(it.date) ?: target.today) }
            ExpandablePanel(
                title = stringResource(R.string.ui_balancesscreen_fillup_history),
                summary = if (latest != null) {
                    stringResource(
                        R.string.ui_balancesscreen_logged_latest,
                        state.fillUps.size,
                        latestDate.orEmpty(),
                        Money.format(latest.costCents),
                    )
                } else {
                    stringResource(
                        R.string.ui_balancesscreen_logged_count,
                        state.fillUps.size,
                    )
                },
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.fillUps.sortedByDescending { it.date }.forEach { fill ->
                        FillUpRow(
                            fill = fill,
                            onDelete = {
                                actions.deleteFillUp(fill.id)
                                onUndo(fillupDeleted, { actions.logFillUp(fill) })
                            },
                        )
                    }
                }
            }
        }

        if (state.activity.isNotEmpty()) {
            item(key = "activity") {
                val activity = state.activity.take(10)
                val latest = activity.firstOrNull()?.let {
                    Dates.short(Instant.ofEpochMilli(it.recordedAtMillis)
                        .atZone(ZoneId.systemDefault()).toLocalDate())
                }
                ExpandablePanel(
                    title = stringResource(R.string.ui_balancesscreen_recent_money_moves),
                    summary = if (latest != null) {
                        stringResource(
                            if (activity.size == 1) {
                                R.string.ui_balancesscreen_recent_entry_latest
                            } else {
                                R.string.ui_balancesscreen_recent_entries_latest
                            },
                            activity.size,
                            latest,
                        )
                    } else {
                        stringResource(
                            if (activity.size == 1) {
                                R.string.ui_balancesscreen_recent_entry
                            } else {
                                R.string.ui_balancesscreen_recent_entries
                            },
                            activity.size,
                        )
                    },
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        activity.forEach { event -> ActivityRow(event) }
                    }
                }
            }
        }

        if (state.settings.setAsideEnabled) item(key = "reserved") {
            val reserved = state.items.filter { !it.closed && it.setAsideCents > 0 }
            val reservedTotal = reserved.sumOf { it.setAsideCents }
            ExpandablePanel(
                title = stringResource(R.string.ui_balancesscreen_bill_envelopes),
                summary = if (reserved.isEmpty()) {
                    stringResource(R.string.ui_balancesscreen_no_money_reserved)
                } else {
                    stringResource(
                        if (reserved.size == 1) {
                            R.string.ui_balancesscreen_reserved_summary_one
                        } else {
                            R.string.ui_balancesscreen_reserved_summary_many
                        },
                        Money.format(reservedTotal),
                        reserved.size,
                    )
                },
            ) {
                    if (reserved.isEmpty()) {
                        Text(
                            stringResource(R.string.ui_balancesscreen_nothing_reserved_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        reserved.forEach { item ->
                            KeyValueRow(item.name, Money.format(item.setAsideCents))
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            stringResource(R.string.ui_balancesscreen_reservations_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
            }
        }

        item(key = "disclaimer") {
            Text(
                stringResource(R.string.ui_balancesscreen_disclaimer),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        item(key = "version") {
            Text(
                stringResource(
                    R.string.ui_balancesscreen_version,
                    BuildConfig.VERSION_NAME,
                    BuildConfig.VERSION_CODE,
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (loggingFillUp) {
        FillUpDialog(
            // The budget night, not the calendar day: a 1 a.m. fill-up belongs to the night it
            // was bought on, like every other spend.
            defaultDate = Dates.nightDateAt(state.settings),
            state = state,
            draft = fillDraft,
            onDismiss = {
                loggingFillUp = false
                fillDraft = null
            },
            onSubmit = { fillUp ->
                val move = actions.logFillUp(fillUp)
                if (move != null) {
                    loggingFillUp = false
                    fillDraft = null
                    val undo = actions.moneyUndoAction()
                    onUndo(
                        String.format(
                            Locale.getDefault(),
                            fillupSavedTemplate,
                            Money.format(fillUp.costCents),
                        ),
                    ) {
                        undo()
                    }
                }
            },
        )
    }

    if (loggingSpend) {
        SpendDialog(
            state = state,
            onDismiss = { loggingSpend = false },
            onSubmit = { what, cents, account ->
                val move = actions.logSpend(what, cents, account)
                if (move != null) {
                    val undo = actions.moneyUndoAction()
                    onUndo("${Money.format(cents)} · $what · ${account.label}") {
                        undo()
                    }
                }
                move != null
            },
        )
    }

    if (editingVehicle) {
        VehicleDialog(
            state = state,
            onDismiss = { editingVehicle = false },
            onSubmit = { edit ->
                actions.setVehicle(
                    electric = edit.electric,
                    kwhRateCents = edit.kwhRateCents,
                    milesPerKwhTenths = edit.milesPerKwhTenths,
                    rentalMilesTenths = edit.rentalMilesTenths,
                    rentalOverageCents = edit.rentalOverageCents,
                    carYearlyCents = edit.carYearlyCents,
                    carYearlyMilesTenths = edit.carYearlyMilesTenths,
                )
                editingVehicle = false
                onMessage(vehicleSaved)
            },
        )
    }

    if (transferring) {
        TransferDialog(
            state = state,
            onDismiss = { transferring = false },
            onSubmit = { from, to, cents, fee ->
                // Remember the fee first: saving a setting clears the one-step undo, and the
                // transfer below is the move Undo should put back.
                if (fee != state.instantPayoutFee(from)) actions.setInstantPayoutFee(from, fee)
                val ok = actions.transfer(from, to, cents, fee)
                transferring = false
                onMessage(
                    when {
                        !ok -> transferFailed
                        fee > 0L -> String.format(
                            Locale.getDefault(),
                            transferMovedFeeTemplate,
                            Money.format(cents - fee),
                            to.label,
                            Money.format(fee),
                        )
                        else -> String.format(
                            Locale.getDefault(),
                            transferMovedTemplate,
                            Money.format(cents),
                            from.label,
                            to.label,
                        )
                    },
                )
            },
        )
    }

    if (importingPayout) {
        PayoutImportDialog(
            fallbackPlatform = state.platforms().firstOrNull() ?: Account.UBER,
            platforms = state.platforms().ifEmpty { state.gigAccounts() },
            onDismiss = { importingPayout = false },
            onAdd = { payouts ->
                payouts.forEach { actions.addPayout(it) }
                importingPayout = false
                onMessage(
                    when (payouts.size) {
                        0 -> noPayoutsAdded
                        1 -> onePayoutAdded
                        else -> String.format(
                            Locale.getDefault(),
                            payoutsAddedTemplate,
                            payouts.size,
                        )
                    },
                )
            },
        )
    }

    if (addingAccount) {
        val labels = (state.allAccounts() + state.settings.retiredAccounts).map { it.label }
        AddAccountDialog(
            existingLabels = labels,
            suggestions = gigSuggestions(labels),
            onDismiss = { addingAccount = false },
            onAdd = { label, kind ->
                actions.addAccount(label, kind).also { added ->
                    if (added) {
                        onMessage(
                            String.format(Locale.getDefault(), accountAddedTemplate, label),
                        )
                    }
                }
            },
        )
    }

}

@Composable
private fun FuelPanel(
    summary: FuelSummary,
    weekSpendCents: Long,
    onLog: () -> Unit,
    onScan: () -> Unit,
    scanning: Boolean = false,
) {
    PanelCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            if (summary.fills == 0) {
                Text(
                    text = stringResource(R.string.ui_balancesscreen_no_fillups_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatTile(
                        label = stringResource(R.string.ui_dialogs_gallons),
                        value = if (summary.hasGallons) Fuel.gallonsText(summary.gallonsThousandths) else "—",
                        modifier = Modifier.weight(1f),
                    )
                    StatTile(
                        label = stringResource(R.string.ui_balancesscreen_per_gallon),
                        value = if (summary.pricePerGallonCents > 0L) {
                            Money.format(summary.pricePerGallonCents)
                        } else {
                            "—"
                        },
                        modifier = Modifier.weight(1f),
                    )
                    StatTile(
                        label = stringResource(R.string.ui_balancesscreen_fill_ups),
                        value = summary.fills.toString(),
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(12.dp))
                KeyValueRow(
                    stringResource(R.string.ui_balancesscreen_gas_this_pay_week),
                    Money.format(weekSpendCents),
                )
                KeyValueRow(
                    stringResource(R.string.ui_balancesscreen_gas_logged_total),
                    Money.format(summary.spentCents),
                )
                if (summary.hasMpg) {
                    KeyValueRow(
                        stringResource(R.string.ui_balancesscreen_miles_per_gallon),
                        stringResource(R.string.ui_balancesscreen_mpg_value, summary.mpg),
                    )
                    KeyValueRow(
                        stringResource(R.string.ui_balancesscreen_fuel_per_mile),
                        stringResource(
                            R.string.ui_balancesscreen_per_mile_value,
                            Money.format(summary.costPerMileCents),
                        ),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (summary.hasMpg) {
                        stringResource(R.string.ui_balancesscreen_mpg_note)
                    } else {
                        stringResource(R.string.ui_balancesscreen_no_mpg_note)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(12.dp))
            Button(onClick = onLog, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.ui_balancesscreen_log_fill_up)) }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onScan,
                enabled = !scanning,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    if (scanning) stringResource(R.string.ui_balancesscreen_reading_receipt)
                    else stringResource(R.string.ui_balancesscreen_scan_receipt),
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.ui_balancesscreen_fillup_allowance_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * What a mile of energy costs, and how much of a rental week's included miles has been used. Both
 * lines are the driver's own figures; when there is nothing to measure the card says what would make
 * it appear instead of printing a zero that looks like a fact.
 */
@Composable
private fun VehicleCard(reading: VehicleReading, electric: Boolean, onEdit: () -> Unit) {
    PanelCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.ui_dialogs_what_the_car_costs),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onEdit) { Text(stringResource(R.string.ui_balancesscreen_edit)) }
            }
            if (reading.hasEnergy) {
                KeyValueRow(
                    if (electric) stringResource(R.string.ui_balancesscreen_energy_per_mile)
                    else stringResource(R.string.ui_balancesscreen_fuel_per_mile),
                    stringResource(
                        R.string.ui_balancesscreen_per_mile_value,
                        Money.format(reading.energyPerMileCents),
                    ),
                )
                if (electric) {
                    Text(
                        stringResource(R.string.ui_balancesscreen_energy_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Text(
                    text = if (electric) {
                        stringResource(R.string.ui_balancesscreen_energy_missing)
                    } else {
                        stringResource(R.string.ui_balancesscreen_fuel_missing)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (reading.hasWear) {
                Spacer(Modifier.height(8.dp))
                KeyValueRow(
                    stringResource(R.string.ui_balancesscreen_wear_per_mile),
                    stringResource(
                        R.string.ui_balancesscreen_per_mile_value,
                        Money.format(reading.wearPerMileCents),
                    ),
                )
                KeyValueRow(
                    stringResource(R.string.ui_balancesscreen_all_in_per_mile),
                    stringResource(
                        R.string.ui_balancesscreen_per_mile_value,
                        Money.format(reading.allInPerMileCents),
                    ),
                    MaterialTheme.colorScheme.primary,
                )
                if (reading.rentalUsedTenths > 0) {
                    KeyValueRow(
                        stringResource(R.string.ui_balancesscreen_this_weeks_miles),
                        stringResource(
                            R.string.ui_balancesscreen_miles_and_cost,
                            Coach.tenthsToMiles(reading.rentalUsedTenths),
                            Money.format(reading.weekCostCents),
                        ),
                    )
                }
                Text(
                    stringResource(R.string.ui_balancesscreen_wear_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.ui_balancesscreen_wear_missing),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (reading.hasRental) {
                Spacer(Modifier.height(12.dp))
                GaugeBar(
                    reading.rentalUsedShare,
                    label = stringResource(R.string.ui_balancesscreen_rental_miles_used),
                )
                Spacer(Modifier.height(6.dp))
                KeyValueRow(
                    stringResource(R.string.ui_balancesscreen_included_this_week),
                    stringResource(
                        R.string.ui_balancesscreen_miles_value,
                        Coach.tenthsToMiles(reading.rentalAllowanceTenths),
                    ),
                )
                KeyValueRow(
                    stringResource(R.string.ui_balancesscreen_driven_this_week),
                    stringResource(
                        R.string.ui_balancesscreen_miles_value,
                        Coach.tenthsToMiles(reading.rentalUsedTenths),
                    ),
                )
                if (reading.rentalOverTenths > 0) {
                    KeyValueRow(
                        stringResource(R.string.ui_balancesscreen_over_allowance),
                        stringResource(
                            R.string.ui_balancesscreen_miles_and_cost,
                            Coach.tenthsToMiles(reading.rentalOverTenths),
                            Money.format(reading.rentalOverageCents),
                        ),
                        MaterialTheme.colorScheme.error,
                    )
                } else {
                    KeyValueRow(
                        stringResource(R.string.ui_balancesscreen_left_before_extra_miles),
                        stringResource(
                            R.string.ui_balancesscreen_miles_value,
                            Coach.tenthsToMiles(reading.rentalRemainingTenths),
                        ),
                    )
                }
                Text(
                    stringResource(R.string.ui_balancesscreen_rental_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun FillUpRow(fill: FillUp, onDelete: () -> Unit) {
    val date = Dates.parse(fill.date)
    val dateLabel = date?.let { Dates.short(it) } ?: fill.date
    val heading = if (fill.odometerTenths > 0) {
        stringResource(
            R.string.ui_balancesscreen_date_odometer,
            dateLabel,
            Fuel.odometerText(fill.odometerTenths),
        )
    } else {
        dateLabel
    }
    val gallonsLine = if (fill.pricePerGallonCents > 0L) {
        stringResource(
            R.string.ui_balancesscreen_gallons_price,
            Fuel.gallonsText(fill.gallonsThousandths),
            Money.format(fill.pricePerGallonCents),
        )
    } else {
        stringResource(
            R.string.ui_balancesscreen_gallons_only,
            Fuel.gallonsText(fill.gallonsThousandths),
        )
    }
    PanelCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = heading,
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = gallonsLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = Money.format(fill.costCents),
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.width(4.dp))
            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = stringResource(R.string.ui_balancesscreen_delete_fillup),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TransferDialog(
    state: AppState,
    onDismiss: () -> Unit,
    onSubmit: (Account, Account, Long, Long) -> Unit,
) {
    val accounts = state.visibleAccounts()
    var from by remember(accounts) {
        mutableStateOf(accounts.firstOrNull { it.gig } ?: Account.CASH)
    }
    var to by remember(accounts) { mutableStateOf(Account.BANK) }
    var amountText by remember { mutableStateOf("") }
    var feeText by remember { mutableStateOf(feeInput(state.instantPayoutFee(from))) }
    val amount = amountText.toCentsOrZero()
    val available = state.availableIn(from)
    // An instant-payout app can charge a fee on the way out; the field only appears then.
    val instantFrom = from.gig && state.payoutTiming(from) == PayoutTiming.INSTANT
    val fee = if (feeText.isBlank()) 0L else feeText.toCentsOrZero()
    val feeInvalid = instantFrom && fee == null
    val feeTooHigh = instantFrom && fee != null && amount != null && fee >= amount
    val valid = from != to && amount != null && amount > 0L && amount <= available &&
        (!instantFrom || (fee != null && !feeTooHigh))

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_balancesscreen_move_money)) },
        text = {
            Column(
                modifier = Modifier.scrollDialogContent(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    stringResource(R.string.ui_balancesscreen_from),
                    style = MaterialTheme.typography.labelMedium,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    accounts.forEach { account ->
                        FilterChip(
                            selected = from == account,
                            onClick = {
                                from = account
                                // The destination row hides the source account, so move the
                                // destination instead of leaving nothing selected.
                                if (to == account) {
                                    to = accounts.firstOrNull { it != account } ?: to
                                }
                                feeText = feeInput(state.instantPayoutFee(account))
                            },
                            label = {
                                Text("${account.label} · ${Money.format(state.balance(account))}")
                            },
                        )
                    }
                }
                Text(
                    stringResource(R.string.ui_balancesscreen_to),
                    style = MaterialTheme.typography.labelMedium,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    accounts.filter { it != from }.forEach { account ->
                        FilterChip(
                            selected = to == account,
                            onClick = { to = account },
                            label = { Text(account.displayLabel) },
                        )
                    }
                }
                DraftMoneyField(
                    label = stringResource(R.string.ui_payoutimportdialog_amount),
                    value = amountText,
                    onValueChange = { amountText = it },
                    supporting = stringResource(
                        R.string.ui_balancesscreen_available_in,
                        from.label,
                        Money.format(available),
                    ),
                )
                if (instantFrom) {
                    DraftMoneyField(
                        label = stringResource(R.string.ui_balancesscreen_instant_fee),
                        value = feeText,
                        onValueChange = { feeText = it },
                        supporting = stringResource(
                            R.string.ui_balancesscreen_instant_fee_note,
                            from.label,
                            to.label,
                        ),
                    )
                    if (feeTooHigh) {
                        Text(
                            stringResource(R.string.ui_balancesscreen_fee_too_high),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                if (from == to) {
                    Text(
                        stringResource(R.string.ui_balancesscreen_pick_two_accounts),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = { onSubmit(from, to, amount ?: 0L, if (instantFrom) fee ?: 0L else 0L) },
            ) { Text(stringResource(R.string.ui_balancesscreen_transfer)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
    )
}

/** A saved fee in the text form the money fields take; blank when there is no fee. */
private fun feeInput(cents: Long): String =
    if (cents <= 0L) "" else String.format(Locale.US, "%.2f", cents / 100.0)

@Composable
private fun ActivityRow(event: MoneyActivity) {
    val stamp = remember(event.recordedAtMillis) {
        runCatching {
            DomainText.formatter("MMM d · h:mm a")
                .format(Instant.ofEpochMilli(event.recordedAtMillis).atZone(ZoneId.systemDefault()))
        }.getOrDefault("")
    }
    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(event.description, style = MaterialTheme.typography.titleSmall)
            if (stamp.isNotBlank()) {
                Text(
                    stamp,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(6.dp))
            event.changes.forEach { (account, cents) ->
                KeyValueRow(
                    account.label,
                    (if (cents > 0L) "+" else "−") + Money.format(abs(cents)),
                )
            }
        }
    }
}

/**
 * Platform earnings that have not paid out yet. They sit inside the Uber and Lyft balances the
 * platform shows, so with this on they are held out of "unassigned" until the payout is marked as
 * landed — otherwise the app would happily spend money that is still on its way.
 */
@Composable
private fun PendingCard(
    state: AppState,
    actions: AppActions,
    onMessage: (String) -> Unit,
    initiallyExpanded: Boolean = false,
) {
    val waiting = state.gigAccounts().filter {
        state.payoutTiming(it) == PayoutTiming.WEEKLY && state.pendingBalance(it) > 0L
    }
    val waitingCents = waiting.sumOf { state.pendingBalance(it) }
    var partialPlatform by remember { mutableStateOf<Account?>(null) }
    var partialAmount by remember(partialPlatform) { mutableStateOf("") }
    val payoutRecordedTemplate = stringResource(R.string.ui_balancesscreen_payout_recorded)
    ExpandablePanel(
        title = stringResource(R.string.ui_balancesscreen_pending_title),
        summary = stringResource(
            R.string.ui_balancesscreen_pending_summary,
            Money.format(waitingCents),
        ),
        initiallyExpanded = initiallyExpanded,
        expandRequest = initiallyExpanded,
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.ui_balancesscreen_pending_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            waiting.forEach { platform ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(platform.label, style = MaterialTheme.typography.titleSmall)
                        Text(
                            stringResource(
                                R.string.ui_balancesscreen_pending_amount,
                                Money.format(state.pendingBalance(platform)),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { partialPlatform = platform }) { Text(stringResource(R.string.ui_balancesscreen_partial)) }
                    OutlinedButton(onClick = {
                        val amount = state.pendingBalance(platform)
                        if (!actions.saveAction { actions.markPayoutLanded(platform, amount) }) return@OutlinedButton
                        onMessage(
                            String.format(
                                Locale.getDefault(),
                                payoutRecordedTemplate,
                                platform.label,
                                Money.format(amount),
                            ),
                        )
                    }) { Text(stringResource(R.string.ui_balancesscreen_full)) }
                }
            }
        }
    }

    val platform = partialPlatform
    if (platform != null) {
        val amount = partialAmount.toCentsOrZero()
        val maximum = state.pendingBalance(platform)
        AlertDialog(
            onDismissRequest = { partialPlatform = null },
            title = {
                Text(
                    stringResource(R.string.ui_balancesscreen_record_platform_payout, platform.label),
                )
            },
            text = {
                Column(
                    modifier = Modifier.scrollDialogContent(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        stringResource(
                            R.string.ui_balancesscreen_partial_payout_note,
                            Money.format(maximum),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    BudgetField(
                        value = partialAmount,
                        onValueChange = { partialAmount = it },
                        label = { Text(stringResource(R.string.ui_balancesscreen_amount_received)) },
                        prefix = { Text("$") },
                        placeholder = { Text(stringResource(R.string.ui_balancesscreen_0_00)) },
                        singleLine = true,
                        isError = amount != null && amount <= 0L,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = amount != null && amount > 0L,
                    onClick = {
                        val cents = amount ?: return@TextButton
                        if (!actions.saveAction { actions.markPayoutLanded(platform, cents) }) return@TextButton
                        partialPlatform = null
                        onMessage(
                            String.format(
                                Locale.getDefault(),
                                payoutRecordedTemplate,
                                platform.label,
                                Money.format(cents),
                            ),
                        )
                    },
                ) { Text(stringResource(R.string.ui_balancesscreen_record_payout)) }
            },
            dismissButton = { TextButton(onClick = { partialPlatform = null }) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
        )
    }
}

/**
 * Balances are typed in by hand, so the app's belief and the driver's reality drift apart. This is
 * the check that catches a missed cash tip or a forgotten tank before it skews a week of targets.
 */
@Composable
private fun ReconcileCard(state: AppState, actions: AppActions, onMessage: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val last = state.settings.lastReconciledMillis
    val edited = state.settings.lastBalancesEditedMillis
    val summary = when {
        last <= 0L -> stringResource(R.string.ui_balancesscreen_no_full_check)
        edited > last -> stringResource(
            R.string.ui_balancesscreen_edited_since_check,
            checkedAgo(last),
        )
        else -> stringResource(R.string.ui_balancesscreen_last_full_check, checkedAgo(last))
    }

    ExpandablePanel(
        title = stringResource(R.string.ui_balancesscreen_reconcile_balances),
        summary = summary,
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = if (last <= 0L) {
                    stringResource(R.string.ui_balancesscreen_reconcile_never_note)
                } else {
                    stringResource(R.string.ui_balancesscreen_reconcile_last_note, checkedAgo(last))
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (edited > 0L) {
                Text(
                    stringResource(R.string.ui_balancesscreen_edited_note, checkedAgo(edited)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(4.dp))
            OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.ui_balancesscreen_refresh_balances))
            }
            Text(
                stringResource(R.string.ui_balancesscreen_refresh_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    val balancesReconciled = stringResource(R.string.ui_balancesscreen_balances_reconciled)
    if (open) {
        ReconcileDialog(
            state = state,
            onDismiss = { open = false },
            onSubmit = { actual ->
                if (!actions.saveAction { actions.reconcile(actual) }) return@ReconcileDialog
                open = false
                onMessage(balancesReconciled)
            },
        )
    }
}

@Composable
private fun ReconcileDialog(
    state: AppState,
    onDismiss: () -> Unit,
    onSubmit: (Map<Account, Long>) -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0] ?: Locale.ROOT
    val accounts = state.visibleAccounts()
    var drafts by remember(accounts) {
        mutableStateOf(accounts.associateWith { Money.plain(state.balance(it)) })
    }
    val parsed = accounts.associateWith { drafts[it]?.toCentsOrZero() }
    val valid = parsed.values.all { it != null }
    val drift = if (valid) {
        Reconcile.drift(state, parsed.mapValues { (_, cents) -> cents ?: 0L })
    } else {
        emptyList()
    }
    val total = drift.sumOf { it.deltaCents }
    val differenceTemplate = stringResource(R.string.ui_balancesscreen_difference)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_balancesscreen_compare_balances)) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    stringResource(R.string.ui_balancesscreen_compare_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                accounts.forEach { account ->
                    val driftSupporting = drift.firstOrNull { it.account == account }
                        ?.takeIf { it.moved }
                        ?.let {
                            String.format(
                                locale,
                                differenceTemplate,
                                Money.signed(it.deltaCents),
                            )
                        }
                    DraftMoneyField(
                        label = account.label,
                        value = drafts[account].orEmpty(),
                        onValueChange = { drafts = drafts + (account to it) },
                        supporting = driftSupporting,
                    )
                }
                Text(
                    text = if (total == 0L) {
                        stringResource(R.string.ui_balancesscreen_everything_matches)
                    } else {
                        stringResource(R.string.ui_balancesscreen_net_difference, Money.signed(total))
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (total == 0L) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid && total != 0L,
                onClick = { onSubmit(parsed.mapValues { (_, cents) -> cents ?: 0L }) },
            ) { Text(stringResource(R.string.ui_balancesscreen_save_log)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
    )
}

/**
 * The money on hand carried through the bills already on the books. Tonight's number says what has
 * to be earned; this says whether the money that exists survives what is already owed, which is the
 * question that decides a week.
 */
@Composable
private fun ProjectionCard(state: AppState, today: LocalDate) {
    val horizon = remember(state, today) { Horizon.read(state, today) }
    val projection = remember(state, horizon, today) {
        Projection.read(state, horizon, today)
    }
    val low = projection.low ?: return
    val short = projection.short
    val summary = if (short != null) {
        stringResource(
            R.string.ui_balancesscreen_short_on,
            Money.format((-short.balanceCents).coerceAtLeast(0L)),
            Dates.short(short.date),
        )
    } else {
        stringResource(
            R.string.ui_balancesscreen_low_point,
            Money.format(low.balanceCents),
            Dates.short(low.date),
        )
    }
    ExpandablePanel(
        title = stringResource(R.string.ui_balancesscreen_projection_title),
        summary = summary,
        initiallyExpanded = short != null,
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                stringResource(R.string.ui_balancesscreen_projection_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                stringResource(R.string.ui_balancesscreen_on_hand, Money.format(projection.startCents)),
                style = MaterialTheme.typography.bodyMedium,
            )
            val arrivals = projection.arrivals
            if (arrivals.isNotEmpty()) {
                val text = if (arrivals.size == 1) {
                    val arrival = arrivals.first()
                    stringResource(
                        R.string.ui_balancesscreen_arrival_single,
                        Money.format(arrival.cents),
                        arrival.account.label,
                        Dates.short(arrival.date),
                    )
                } else {
                    stringResource(
                        R.string.ui_balancesscreen_arrivals_list,
                        Money.format(projection.arrivalsCents),
                        arrivals.joinToString(" · ") {
                            "${it.account.label} ${Money.format(it.cents)} ${Dates.short(it.date)}"
                        },
                    )
                }
                Text(
                    text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                if (short != null) {
                    stringResource(
                        R.string.ui_balancesscreen_bills_past_zero,
                        Money.format((-short.balanceCents).coerceAtLeast(0L)),
                        Dates.short(short.date),
                    )
                } else {
                    stringResource(
                        R.string.ui_balancesscreen_low_point_detail,
                        Money.format(low.balanceCents),
                        Dates.short(low.date),
                        Money.format(low.billsCents),
                    )
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (short != null) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.primary,
            )
            // A bill that names its account is where a payment actually bounces: the total can be
            // covered while the account it leaves from is not.
            val dipped = projection.dipped
            val dipDay = projection.dipDay
            if (dipped != null && dipDay != null) {
                val cover = projection.dipCover
                val base = stringResource(
                    R.string.ui_balancesscreen_dipped_base,
                    dipped.account.label,
                    Money.format(dipDay.balanceCents),
                    Dates.short(dipDay.date),
                )
                val coverText = if (cover != null) {
                    " " + stringResource(
                        R.string.ui_balancesscreen_dipped_cover,
                        cover.account.label,
                        Money.format(cover.balanceOn(dipDay.date)),
                    )
                } else {
                    ""
                }
                Text(
                    base + coverText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            } else if (projection.accounts.isNotEmpty()) {
                Text(
                    stringResource(R.string.ui_balancesscreen_all_accounts_cover),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                stringResource(
                    if (projection.days.size == 1) {
                        R.string.ui_balancesscreen_days_ahead_one
                    } else {
                        R.string.ui_balancesscreen_days_ahead_many
                    },
                    projection.days.size,
                    Money.format(horizon.totalCents),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * The one backup that survives losing the phone. The weekly copy is opt-in and sealed, which is what
 * makes it worth having — and exactly why nothing should quietly stop writing it.
 */
@Composable
private fun OffDeviceCard(state: AppState, onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableStateOf(0) }
    val setUp = remember(tick) { BackupFolder.isSetUp(context) }
    if (!setUp) return
    val last = remember(tick) { BackupFolder.lastWritten(context) }
    val days = if (last <= 0L) {
        null
    } else {
        (System.currentTimeMillis() - last) / (24L * 60L * 60L * 1000L)
    }
    // Last week's copy is fine; anything older means the weekly write is not happening.
    if (days != null && days < 7L) return
    val sealedWritten = stringResource(R.string.ui_balancesscreen_sealed_written)
    val sealedFailed = stringResource(R.string.ui_balancesscreen_sealed_failed)

    PanelCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                stringResource(R.string.ui_balancesscreen_off_device_copy),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                if (days == null) {
                    stringResource(R.string.ui_balancesscreen_off_device_none)
                } else {
                    stringResource(R.string.ui_balancesscreen_off_device_days, days)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Button(onClick = {
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { BackupFolder.write(context, state) }
                    tick++
                    onMessage(if (ok) sealedWritten else sealedFailed)
                }
            }) { Text(stringResource(R.string.ui_balancesscreen_copy_now)) }
        }
    }
}

/** "2 days ago" without pulling in a date library. */
@Composable
private fun checkedAgo(millis: Long): String {
    val minutes = ((System.currentTimeMillis() - millis) / 60_000).coerceAtLeast(0)
    return when {
        minutes < 60 -> stringResource(R.string.ui_balancesscreen_just_now)
        minutes < 1_440 -> stringResource(R.string.ui_balancesscreen_hours_ago, minutes / 60)
        minutes < 2_880 -> stringResource(R.string.ui_balancesscreen_yesterday)
        else -> stringResource(R.string.ui_balancesscreen_days_ago, minutes / 1_440)
    }
}
