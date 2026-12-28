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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.steven.nightlybudget.BuildConfig
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.Dates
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
import java.time.format.DateTimeFormatter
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
    val receiptPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            scanningReceipt = true
            val text = ScreenshotTextReader.read(context, uri)
            scanningReceipt = false
            if (text.isNullOrBlank()) {
                onMessage("Could not read that receipt — type the figures instead")
                return@launch
            }
            val parsed = ReceiptScanner.parse(text)
            if (parsed.isEmpty) {
                onMessage("No fill-up figures on that photo — type them instead")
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
        val changed = if (entered == current) null else "saved ${Money.format(current)}"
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
                        "Available for bill targets",
                        style = MaterialTheme.typography.labelSmall,
                        color = hero.muted,
                    )
                    Spacer(Modifier.height(10.dp))
                    MoneyFigure(cents = state.unassigned(), color = hero.accent)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "From ${Money.format(state.totalBalance())} in accounts · budget night " +
                            "${Dates.short(target.today)} · closes " +
                            budgetNightEndLabel(state.settings, target.today),
                        style = MaterialTheme.typography.bodySmall,
                        color = hero.muted,
                    )
                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(color = hero.content.copy(alpha = 0.12f))
                    Spacer(Modifier.height(12.dp))
                    if (state.settings.setAsideEnabled) {
                        Text(
                            "Reserved for bills · ${Money.format(state.reservedForItems())}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = hero.content,
                        )
                    }
                    Text(
                        "Still to earn for open bills · ${Money.format(state.neededForEverything())}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = hero.content,
                    )
                    val upcomingAllowanceNeeds = state.scheduledAllowanceNeed(target)
                    Text(
                        "Gas & food for the next 7 nights · ${Money.format(upcomingAllowanceNeeds)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = hero.muted,
                    )
                    if (state.pendingTotal() > 0L) {
                        Text(
                            "Pending payouts · ${Money.format(state.pendingTotal())} not in hand",
                            style = MaterialTheme.typography.bodySmall,
                            color = hero.muted,
                        )
                    }
                    if (state.totalBackupBalanceOwed() > 0L) {
                        Text(
                            "Backup advances owed · ${Money.format(state.totalBackupBalanceOwed())}",
                            style = MaterialTheme.typography.bodySmall,
                            color = hero.muted,
                        )
                    }
                    if (state.settings.setAsideEnabled) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "Set aside never claims more than the accounts hold: take money out of " +
                                "one and the reserved amount comes down with it, so what is still to " +
                                "earn goes back up.",
                            style = MaterialTheme.typography.bodySmall,
                            color = hero.muted,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Spacer(Modifier.height(6.dp))
                    val safeToSpend = state.safeToSpend(target)
                    Text(
                        "Safe to spend now · ${Money.format(safeToSpend)}",
                        style = MaterialTheme.typography.titleSmall,
                        color = hero.accent,
                    )
                    Text(
                        "After open bill targets, next week's gas and food, set-asides, pending payouts and backup advances.",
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
                            "Uber's cut on cash rides so far · ${Money.format(cashCut)}",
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
                            "Account balances",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { addingAccount = true }) { Text("Add account") }
                    }
                    Text(
                        "Pending payouts and backup advances are listed separately below; they are not added to this total.",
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
                                        "Pending payout · ${Money.format(pending)}",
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
                title = "Edit account balances",
                summary = if (changed) {
                    "Unsaved changes · save Cash, Bank and gig balances together"
                } else {
                    "Cash, Bank and gig accounts · saved together"
                },
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "Enter what each account holds right now, then save once. Tonight's target, the week's plan, your item gauges and the widget all read the same numbers.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DraftMoneyField(
                            label = "Cash",
                            value = drafts[Account.CASH].orEmpty(),
                            onValueChange = { onBalanceDraftsChange(drafts + (Account.CASH to it)) },
                            modifier = Modifier.weight(1f),
                            supporting = supportingFor(Account.CASH),
                        )
                        DraftMoneyField(
                            label = "Bank",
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
                            "Every account needs an amount, for example 24.59.",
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
                                            "Balances saved — ${Money.format(freed)} of what was set " +
                                                "aside came out with it, so it is back in what you need " +
                                                "to earn"
                                        } else {
                                            "Balances saved — targets and widget updated"
                                        },
                                    )
                                } else {
                                    onMessage("Could not save balances. Your previous amounts are kept.")
                                }
                            },
                            enabled = changed,
                            modifier = Modifier.weight(1f),
                        ) { Text("Save balances", maxLines = 1) }
                        OutlinedButton(
                            onClick = { onBalanceDraftsChange(saved) },
                            enabled = changed,
                            modifier = Modifier.weight(1f),
                        ) { Text("Reset", maxLines = 1) }
                    }
                    if (changed) {
                        val projectedTotal = parsed.values.filterNotNull().sum()
                        Text(
                            "New total: ${Money.format(projectedTotal)} · unassigned " +
                                Money.format(
                                    (projectedTotal - state.reservedForItems() - state.pendingTotal())
                                        .coerceAtLeast(0L),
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
        if (undoLabel != null) {
            item(key = "money-undo-$undoLabel") {
                PanelCard(Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Last money move",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(undoLabel, style = MaterialTheme.typography.bodyMedium)
                        }
                        TextButton(onClick = {
                            val undone = actions.undoMoneyMove()
                            onMessage(
                                if (undone != null) "Put back · $undone"
                                else "There is nothing to put back",
                            )
                        }) { Text(stringResource(R.string.ui_balancesscreen_undo)) }
                    }
                }
            }
        }

        item(key = "flow-header") { SectionHeader(text = "Cash flow", trailing = "today") }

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
                    Text("Move money", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "When Uber or Lyft pays out, move it from the platform balance to Bank or " +
                            "Cash. Your total stays the same and the move is listed below.",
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
                    Text("Spending this week", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Gas, food and everything else logged for this pay week. Anything spent " +
                            "that is not in here is money the numbers cannot see.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    KeyValueRow("Gas · pump & nights", Money.format(gas))
                    KeyValueRow("Food", Money.format(food))
                    KeyValueRow("Everything else", Money.format(other))
                    Spacer(Modifier.height(4.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                    Spacer(Modifier.height(4.dp))
                    KeyValueRow("Total spent", Money.format(gas + food + other))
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
                text = "Gas & miles",
                trailing = when (state.fillUps.size) {
                    0 -> "nothing logged"
                    1 -> "1 fill-up"
                    else -> "${state.fillUps.size} fill-ups"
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
                title = "Fill-up history",
                summary = buildString {
                    append("${state.fillUps.size} logged")
                    if (latest != null) {
                        append(" · latest ${latestDate} · ${Money.format(latest.costCents)}")
                    }
                },
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.fillUps.sortedByDescending { it.date }.forEach { fill ->
                        FillUpRow(
                            fill = fill,
                            onDelete = {
                                actions.deleteFillUp(fill.id)
                                onUndo("Fill-up deleted", { actions.logFillUp(fill) })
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
                    title = "Recent money moves",
                    summary = buildString {
                        append("${activity.size} recent entr")
                        append(if (activity.size == 1) "y" else "ies")
                        if (latest != null) append(" · latest ${latest}")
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
                title = "Bill envelopes",
                summary = if (reserved.isEmpty()) {
                    "No money reserved yet"
                } else {
                    "${Money.format(reservedTotal)} across ${reserved.size} open bill" +
                        if (reserved.size == 1) "" else "s"
                },
            ) {
                    if (reserved.isEmpty()) {
                        Text(
                            "Nothing reserved yet. Reserving labels money you already have and lowers the nightly target; it never moves money between accounts.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        reserved.forEach { item ->
                            KeyValueRow(item.name, Money.format(item.setAsideCents))
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Reservations are virtual envelopes. The account balances above are unchanged.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
            }
        }

        item(key = "disclaimer") {
            Text(
                "Cash and gig-platform balances are entered by hand. Assigned bank accounts can be " +
                    "reviewed and synced from Plaid. Gig Budget does not connect directly to Uber or Lyft.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        item(key = "version") {
            Text(
                "Version ${BuildConfig.VERSION_NAME} · build ${BuildConfig.VERSION_CODE}",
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
                loggingFillUp = false
                fillDraft = null
                val move = actions.logFillUp(fillUp)
                if (move != null) {
                    onUndo("Fill-up saved — ${Money.format(fillUp.costCents)} of gas") {
                        actions.undoMoneyMove(move)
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
                    onUndo("${Money.format(cents)} · $what · ${account.label}") {
                        actions.undoMoneyMove(move)
                    }
                }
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
                onMessage("Vehicle costs saved")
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
                        !ok -> "That transfer could not be applied"
                        fee > 0L -> "Moved ${Money.format(cents - fee)} to ${to.label} after a " +
                            "${Money.format(fee)} fee"
                        else -> "Moved ${Money.format(cents)} from ${from.label} to ${to.label}"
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
                        0 -> "No payouts added"
                        1 -> "1 payout added"
                        else -> "${payouts.size} payouts added"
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
                    if (added) onMessage("$label added")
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
                    text = "No fill-ups yet. Log the gallons and the total off the receipt — this is a " +
                        "spending log, so nothing is worked out from a full tank.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatTile(
                        label = "Gallons",
                        value = if (summary.hasGallons) Fuel.gallonsText(summary.gallonsThousandths) else "—",
                        modifier = Modifier.weight(1f),
                    )
                    StatTile(
                        label = "Per gallon",
                        value = if (summary.pricePerGallonCents > 0L) {
                            Money.format(summary.pricePerGallonCents)
                        } else {
                            "—"
                        },
                        modifier = Modifier.weight(1f),
                    )
                    StatTile(
                        label = "Fill-ups",
                        value = summary.fills.toString(),
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(12.dp))
                KeyValueRow("Gas this pay week", Money.format(weekSpendCents))
                KeyValueRow("Gas logged in total", Money.format(summary.spentCents))
                if (summary.hasMpg) {
                    KeyValueRow(
                        "Miles per gallon",
                        String.format(Locale.US, "%.1f mpg", summary.mpg),
                    )
                    KeyValueRow("Fuel per mile", "${Money.format(summary.costPerMileCents)}/mi")
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (summary.hasMpg) {
                        "Measured between the last two fills marked as full tanks, with an odometer at both " +
                            "ends and no partial fill in between."
                    } else {
                        "Gallons and the total come straight off the receipt. Mark two fills as full tanks " +
                            "and the app will measure your mileage between them; otherwise it does not guess."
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
                Text(if (scanning) "Reading receipt…" else "Scan a receipt")
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "A fill-up is gas money for that night too, which lowers that night's allowance.",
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
                    "What the car costs",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onEdit) { Text(stringResource(R.string.ui_balancesscreen_edit)) }
            }
            if (reading.hasEnergy) {
                KeyValueRow(
                    if (electric) "Energy per mile" else "Fuel per mile",
                    "${Money.format(reading.energyPerMileCents)}/mi",
                )
                if (electric) {
                    Text(
                        "From the charger's rate and the car's miles per kWh, not from the pump.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Text(
                    text = if (electric) {
                        "Add the charger rate and your car's miles per kWh and a mile of energy is " +
                            "priced here."
                    } else {
                        "Mark two fill-ups as full tanks and the pump's cost per mile appears here."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (reading.hasWear) {
                Spacer(Modifier.height(8.dp))
                KeyValueRow("Wear per mile", "${Money.format(reading.wearPerMileCents)}/mi")
                KeyValueRow(
                    "All in per mile",
                    "${Money.format(reading.allInPerMileCents)}/mi",
                    MaterialTheme.colorScheme.primary,
                )
                if (reading.rentalUsedTenths > 0) {
                    KeyValueRow(
                        "This week's miles",
                        "${Coach.tenthsToMiles(reading.rentalUsedTenths)} mi · " +
                            Money.format(reading.weekCostCents),
                    )
                }
                Text(
                    "Upkeep spread over the miles a year covers, added to fuel. A night that looks " +
                        "fine on takings still costs this much to drive.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Add a year of upkeep and the miles it covers and the car is priced whole, not " +
                        "just at the pump.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (reading.hasRental) {
                Spacer(Modifier.height(12.dp))
                GaugeBar(reading.rentalUsedShare, label = "Rental miles used this pay week")
                Spacer(Modifier.height(6.dp))
                KeyValueRow(
                    "Included this week",
                    "${Coach.tenthsToMiles(reading.rentalAllowanceTenths)} mi",
                )
                KeyValueRow(
                    "Driven this week",
                    "${Coach.tenthsToMiles(reading.rentalUsedTenths)} mi",
                )
                if (reading.rentalOverTenths > 0) {
                    KeyValueRow(
                        "Over the allowance",
                        "${Coach.tenthsToMiles(reading.rentalOverTenths)} mi · " +
                            Money.format(reading.rentalOverageCents),
                        MaterialTheme.colorScheme.error,
                    )
                } else {
                    KeyValueRow(
                        "Left before extra miles",
                        "${Coach.tenthsToMiles(reading.rentalRemainingTenths)} mi",
                    )
                }
                Text(
                    "The allowance follows your payout week, and the miles are the ones typed on " +
                        "each night.",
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
    PanelCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = (date?.let { Dates.short(it) } ?: fill.date) +
                        if (fill.odometerTenths > 0) " · ${Fuel.odometerText(fill.odometerTenths)} mi" else "",
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = buildString {
                        append(Fuel.gallonsText(fill.gallonsThousandths))
                        append(" gal")
                        if (fill.pricePerGallonCents > 0L) {
                            append(" · ")
                            append(Money.format(fill.pricePerGallonCents))
                            append("/gal")
                        }
                    },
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
                Icon(Icons.Filled.Delete, contentDescription = "Delete fill-up")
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
    val available = state.balance(from)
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
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("From", style = MaterialTheme.typography.labelMedium)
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
                Text("To", style = MaterialTheme.typography.labelMedium)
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
                    label = "Amount",
                    value = amountText,
                    onValueChange = { amountText = it },
                    supporting = "Available in ${from.label}: ${Money.format(available)}",
                )
                if (instantFrom) {
                    DraftMoneyField(
                        label = "Instant payout fee (optional)",
                        value = feeText,
                        onValueChange = { feeText = it },
                        supporting = "What ${from.label} charged for this instant cash-out. " +
                            "It comes off what reaches ${to.label} and counts as a cost.",
                    )
                    if (feeTooHigh) {
                        Text(
                            "The fee must be less than the amount.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                if (from == to) {
                    Text(
                        "Pick two different accounts.",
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
            DateTimeFormatter.ofPattern("MMM d · h:mm a", Locale.US)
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
    ExpandablePanel(
        title = "Weekly payouts still to arrive",
        summary = "${Money.format(waitingCents)} pending · record a full or partial transfer",
        initiallyExpanded = initiallyExpanded,
        expandRequest = initiallyExpanded,
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "These amounts stay out of unassigned money until each transfer arrives. " +
                    "Record a full or partial payout for the platform that paid you.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            waiting.forEach { platform ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(platform.label, style = MaterialTheme.typography.titleSmall)
                        Text(
                            "${Money.format(state.pendingBalance(platform))} pending",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { partialPlatform = platform }) { Text(stringResource(R.string.ui_balancesscreen_partial)) }
                    OutlinedButton(onClick = {
                        val amount = state.pendingBalance(platform)
                        actions.markPayoutLanded(platform, amount)
                        onMessage("${platform.label} payout recorded · ${Money.format(amount)}")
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
            title = { Text("Record ${platform.label} payout") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Enter what arrived. This clears up to ${Money.format(maximum)} from the " +
                            "pending amount; any difference stays visible in payout history.",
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
                        actions.markPayoutLanded(platform, cents)
                        partialPlatform = null
                        onMessage("${platform.label} payout recorded · ${Money.format(cents)}")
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
        last <= 0L -> "No full account check yet"
        edited > last -> "Edited since last full check · checked ${checkedAgo(last)}"
        else -> "Last full check ${checkedAgo(last)}"
    }

    ExpandablePanel(
        title = "Reconcile balances",
        summary = summary,
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = if (last <= 0L) {
                    "These balances have never had a full check against the real accounts. A quick " +
                        "check now keeps every target honest."
                } else {
                    "Last full check ${checkedAgo(last)}. Compare the accounts and log any " +
                        "difference as one money move."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (edited > 0L) {
                Text(
                    "Balances last edited ${checkedAgo(edited)}. A manual edit does not replace a " +
                        "full account check.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(4.dp))
            OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.ui_balancesscreen_refresh_balances))
            }
            Text(
                "The hero's refresh only re-reads the clock and the bills. This is the one that " +
                    "changes the money.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (open) {
        ReconcileDialog(
            state = state,
            onDismiss = { open = false },
            onSubmit = { actual ->
                actions.reconcile(actual)
                open = false
                onMessage("Balances reconciled")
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

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_balancesscreen_compare_balances)) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "Enter what each account actually holds. Anything different is shown as a " +
                        "difference and saved as one logged adjustment.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                accounts.forEach { account ->
                    DraftMoneyField(
                        label = account.label,
                        value = drafts[account].orEmpty(),
                        onValueChange = { drafts = drafts + (account to it) },
                        supporting = drift.firstOrNull { it.account == account }
                            ?.takeIf { it.moved }
                            ?.let { "${Money.signed(it.deltaCents)} difference" },
                    )
                }
                Text(
                    text = if (total == 0L) "Everything matches." else "Net difference ${Money.signed(total)}",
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
    val projection = remember(
        horizon,
        state.balances,
        state.items,
        state.pending,
        state.settings.pendingEnabled,
        state.settings.payoutTimings,
    ) {
        Projection.read(state, horizon, today)
    }
    val low = projection.low ?: return
    val short = projection.short
    val summary = if (short != null) {
        "Short ${Money.format((-short.balanceCents).coerceAtLeast(0L))} on " +
            Dates.short(short.date)
    } else {
        "Low point ${Money.format(low.balanceCents)} on ${Dates.short(low.date)}"
    }
    ExpandablePanel(
        title = "Bill cash-flow outlook",
        summary = summary,
        initiallyExpanded = short != null,
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "What you hold now, carried through every bill already on the books. Nothing is " +
                    "assumed about the nights still ahead, so this is the floor rather than a wish.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "On hand ${Money.format(projection.startCents)}",
                style = MaterialTheme.typography.bodyMedium,
            )
            projection.arrivalsOn?.let { day ->
                Text(
                    "Counting ${Money.format(projection.arrivalsCents)} landing " +
                        "${Dates.short(day)} — already earned, not paid out yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                if (short != null) {
                    "The bills take it ${Money.format((-short.balanceCents).coerceAtLeast(0L))} " +
                        "past zero on ${Dates.short(short.date)}."
                } else {
                    "The low point is ${Money.format(low.balanceCents)} on " +
                        "${Dates.short(low.date)}, after ${Money.format(low.billsCents)} of bills."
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
                Text(
                    "${dipped.account.label} reaches ${Money.format(dipDay.balanceCents)} on " +
                        "${Dates.short(dipDay.date)}, whatever the other accounts hold." +
                        if (cover != null) {
                            " ${cover.account.label} holds " +
                                "${Money.format(cover.balanceOn(dipDay.date))} that day."
                        } else {
                            ""
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            } else if (projection.accounts.isNotEmpty()) {
                Text(
                    "Every account covers the bills that name it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                "${projection.days.size} payment " +
                    "date${if (projection.days.size == 1) "" else "s"} ahead, " +
                    "${Money.format(horizon.totalCents)} in all.",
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

    PanelCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("Off-device copy", style = MaterialTheme.typography.titleMedium)
            Text(
                if (days == null) {
                    "The folder is set up but no sealed copy has landed in it yet. If this phone " +
                        "went missing, the budget would go with it."
                } else {
                    "The last sealed copy landed $days days ago. Nothing on this phone survives " +
                        "losing it, so the copy in your folder is the backup."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Button(onClick = {
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { BackupFolder.write(context, state) }
                    tick++
                    onMessage(if (ok) "Sealed copy written" else "Could not write that copy")
                }
            }) { Text(stringResource(R.string.ui_balancesscreen_copy_now)) }
        }
    }
}

/** "2 days ago" without pulling in a date library. */
private fun checkedAgo(millis: Long): String {
    val minutes = ((System.currentTimeMillis() - millis) / 60_000).coerceAtLeast(0)
    return when {
        minutes < 60 -> "just now"
        minutes < 1_440 -> "${minutes / 60}h ago"
        minutes < 2_880 -> "yesterday"
        else -> "${minutes / 1_440} days ago"
    }
}
