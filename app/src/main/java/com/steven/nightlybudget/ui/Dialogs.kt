package com.steven.nightlybudget.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.Backhaul
import com.steven.nightlybudget.domain.BudgetItem
import com.steven.nightlybudget.domain.Coach
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.FillUp
import com.steven.nightlybudget.domain.Fuel
import com.steven.nightlybudget.domain.GigBlock
import com.steven.nightlybudget.domain.FuelReceipt
import com.steven.nightlybudget.domain.Goal
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.NightCost
import com.steven.nightlybudget.domain.Odometer
import com.steven.nightlybudget.domain.Offer
import com.steven.nightlybudget.domain.PaySuggest
import com.steven.nightlybudget.domain.Policy
import com.steven.nightlybudget.domain.Recurrence
import com.steven.nightlybudget.domain.Shift
import com.steven.nightlybudget.domain.ShiftClock
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt
import androidx.compose.ui.res.stringResource
import com.steven.nightlybudget.R

/** 320 minutes as "5.33", 300 as "5", and a night with no hours recorded as blank. */
private fun hoursDraft(minutes: Int): String {
    if (minutes <= 0) return ""
    val hours = minutes / 60.0
    return if (hours == hours.toLong().toDouble()) hours.toLong().toString()
    else String.format(Locale.US, "%.2f", hours)
}

/** Reads "5", "5.5" or "5,5" hours as whole minutes; blank means none were recorded. */
private fun parseHours(text: String): Int? {
    val cleaned = text.trim().replace(',', '.')
    if (cleaned.isEmpty()) return 0
    val hours = cleaned.toDoubleOrNull() ?: return null
    if (hours < 0.0 || hours > 24.0) return null
    return (hours * 60.0).roundToInt()
}

/** An edit keeps its zero fields; a screenshot draft leaves anything it could not read blank. */
private fun moneyDraft(cents: Long?, editing: Boolean): String = when {
    cents == null -> ""
    editing || cents > 0L -> Money.plain(cents)
    else -> ""
}

@Composable
fun ConfirmDialog(
    title: String,
    body: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(confirmLabel, color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
    )
}

@Composable
fun DraftMoneyField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    supporting: String? = null,
) {
    val invalid = value.isNotBlank() && Money.parseToCents(value) == null
    BudgetField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        prefix = { Text("$") },
        placeholder = { Text(stringResource(R.string.ui_balancesscreen_0_00)) },
        singleLine = true,
        isError = invalid,
        // A figure, not a sentence: the same type the ledger uses, so $60.00 and $600.00 line up
        // digit for digit down a column of apps.
        textStyle = MaterialTheme.typography.titleMedium,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        supportingText = when {
            invalid -> {
                { Text(stringResource(R.string.ui_components_use_a_number_like_12)) }
            }
            supporting != null -> {
                { Text(supporting) }
            }
            else -> null
        },
        modifier = modifier.fillMaxWidth(),
    )
}

/**
 * A signed amount for an adjustment: "-12.50" is a deduction, "12.50" or "+12.50" is a credit.
 * An empty field is zero rather than invalid, because most nights have no adjustment at all.
 */
fun signedCentsOrZero(input: String): Long? {
    val trimmed = input.trim()
    if (trimmed.isEmpty()) return 0L
    val negative = trimmed.startsWith("-")
    val body = trimmed.removePrefix("-").removePrefix("+").trim()
    val cents = Money.parseToCents(body) ?: return null
    return if (negative) -cents else cents
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ShiftDialog(
    initial: Shift?,
    defaultDate: LocalDate,
    state: AppState,
    onDismiss: () -> Unit,
    onSubmit: (Shift) -> Unit,
    /** Earnings read from a screenshot; prefills a new shift without pretending it is an edit. */
    draft: Shift? = null,
    /**
     * A past shift offered as a starting point for a new one: the amounts come across, the date does
     * not, because the driver is logging a different night.
     */
    prefill: Shift? = null,
    /** One line explaining where the numbers came from, so a copy never looks like entered data. */
    prefillNote: String? = null,
    /** In-progress values from the mounted close-out, including entries that are not complete yet. */
    quickDraft: CloseOutDraft? = null,
) {
    val source = initial ?: quickDraft?.existing ?: draft
    val amounts = initial ?: prefill ?: quickDraft?.existing ?: draft
    val editing = initial != null
    val splitCloseOut = quickDraft?.additionalEarningsByDate?.isNotEmpty() == true
    var date by remember { mutableStateOf(source?.let { Dates.parse(it.date) } ?: quickDraft?.date ?: defaultDate) }
    // The apps to fill in: the ones switched on, plus any app an existing night already has money
    // on even if it has since been turned off — editing a night must never silently drop it.
    val platforms = remember(state.settings.enabledPlatforms, state.settings.customAccounts, amounts) {
        (state.platforms() + amounts?.gigAccountsOn.orEmpty().filter {
            (amounts?.earningsFor(it) ?: 0L) > 0L || (amounts?.tipsFor(it) ?: 0L) > 0L
        }).distinct()
    }
    var earningsDrafts by remember(platforms, quickDraft) {
        mutableStateOf(
            platforms.associateWith { account ->
                quickDraft?.earnings?.get(account) ?: moneyDraft(amounts?.earningsFor(account), editing)
            },
        )
    }
    var tipDrafts by remember(platforms) {
        mutableStateOf(
            platforms.associateWith { moneyDraft(amounts?.tipsFor(it), editing) },
        )
    }
    var cashTipText by remember { mutableStateOf(moneyDraft(amounts?.cashTipsCents, editing)) }
    var adjustmentText by remember {
        mutableStateOf(
            amounts?.adjustmentCents?.takeIf { it != 0L }?.let { Money.plain(it) } ?: "",
        )
    }
    var adjustmentNote by remember { mutableStateOf(amounts?.adjustmentNote ?: "") }
    var gasText by remember { mutableStateOf(moneyDraft(amounts?.gasCents, editing)) }
    var foodText by remember { mutableStateOf(moneyDraft(amounts?.foodCents, editing)) }
    // The other costs are rows when the driver lists them; a night logged before that existed shows
    // its one figure as a row, so nothing is lost by opening the dialog.
    // An immutable list, replaced on every change: mutating a list in place would leave Compose with
    // the same instance and no reason to redraw the row that was just added.
    var costs by remember { mutableStateOf(amounts?.otherDetail.orEmpty().toList()) }
    var costLabel by remember { mutableStateOf("") }
    var costText by remember { mutableStateOf("") }
    var start by remember {
        mutableStateOf(
            source?.startClock
                // A running clock knows when the night really began; the plan's usual hour does
                // not, so it is never written in as though the driver had said it.
                ?: (state.activeShiftStartedAt ?: state.lastShiftStartedAtMillis.takeIf { it > 0L })
                    ?.let { startedAt ->
                        java.time.Instant.ofEpochMilli(startedAt)
                            .atZone(java.time.ZoneId.systemDefault())
                            .toLocalTime()
                    },
        )
    }
    var startPicker by remember { mutableStateOf(false) }
    var gasAccount by remember { mutableStateOf(amounts?.gasAccount ?: Account.LYFT) }
    var foodAccount by remember { mutableStateOf(amounts?.foodAccount ?: Account.BANK) }
    var otherAccount by remember { mutableStateOf(amounts?.otherAccount ?: Account.BANK) }
    var milesText by remember(quickDraft) {
        mutableStateOf(
            quickDraft?.milesText
                ?: amounts?.milesTenths?.takeIf { it > 0 }?.let { Coach.tenthsToMiles(it) }.orEmpty(),
        )
    }
    // A past night offered as a starting point brings its amounts, never its odometer: the reading
    // belongs to the night it was taken on.
    var odometerText by remember(quickDraft) {
        mutableStateOf(
            quickDraft?.odometerText
                ?: source?.odometerTenths?.takeIf { it > 0 }?.let { Fuel.odometerText(it) }.orEmpty(),
        )
    }
    val miles = Coach.parseMilesToTenths(milesText)
    val odometer = Fuel.parseOdometer(odometerText)
    // The shift being edited is left out of the ledger so its own saved reading is not measured
    // against itself.
    val derived = odometer?.let { tenths -> Odometer.measure(state, date, tenths) }
    // A reading is measured, so it wins over a typed number whenever it can be used.
    val milesToSave = derived?.takeIf { it.measured }?.tenths ?: miles
    // Hours are what turn a night's takings into an hourly rate. A new shift starts from the timer
    // that is already running; an edit keeps whatever was saved before.
    var hoursText by remember {
        mutableStateOf(
            hoursDraft(
                amounts?.minutes?.takeIf { it > 0 }
                    ?: if (initial == null) {
                        // A running clock first, then the minutes the last clock left behind.
                        val running = ShiftClock.workingMinutes(state, System.currentTimeMillis()).toInt()
                        if (running > 0) running else state.lastShiftMinutes
                    } else {
                        0
                    },
            ),
        )
    }
    val hours = parseHours(hoursText)

    // Tips fold away inside the earnings section, so the state lives out here: closing the section
    // takes its fields out of composition, and a flag kept inside it would reset every time.
    var showTips by remember(platforms) {
        mutableStateOf(platforms.any { (amounts?.tipsFor(it) ?: 0L) > 0L })
    }

    val earnings = platforms.associateWith { earningsDrafts[it]?.toCentsOrZero() }
    val tips = platforms.associateWith { tipDrafts[it]?.toCentsOrZero() }
    val uber = earnings[Account.UBER]
    val lyft = earnings[Account.LYFT]
    val uberTip = tips[Account.UBER]
    val lyftTip = tips[Account.LYFT]
    val cashTip = cashTipText.toCentsOrZero()
    val adjustment = signedCentsOrZero(adjustmentText)
    val gas = gasText.toCentsOrZero()
    val food = foodText.toCentsOrZero()
    val other = costs.sumOf { it.cents }

    // Balances the shift will start from, with the edited shift backed out first.
    val baseBalances = remember(state.balances, initial) {
        val out = state.balances.toMutableMap()
        if (initial != null) {
            initial.gigAccountsOn.forEach { platform ->
                out[platform] = (out[platform] ?: 0L) -
                    initial.earningsFor(platform) - initial.tipsFor(platform)
            }
            out[Account.CASH] = (out[Account.CASH] ?: 0L) - initial.cashTipsCents
            out[Account.BANK] = (out[Account.BANK] ?: 0L) - initial.adjustmentCents
            out[initial.gasAccount] = (out[initial.gasAccount] ?: 0L) + initial.gasCents
            // Food may have been paid from more than one account, so each meal goes back where it
            // came from rather than all of it back to the night's one field.
            initial.foodCharges.forEach { (account, cents) ->
                out[account] = (out[account] ?: 0L) + cents
            }
            out[initial.otherAccount] = (out[initial.otherAccount] ?: 0L) + initial.otherCents
        }
        out
    }

    fun available(account: Account): Long {
        var value = (baseBalances[account] ?: 0L)
        if (account in platforms) value += (earnings[account] ?: 0L) + (tips[account] ?: 0L)
        return value.coerceAtLeast(0L)
    }

    val gasTooBig = gas != null && gas > available(gasAccount)
    // A pump receipt on the same day is already that night's gas money: both figures are subtracted
    // from the accounts, so saving the two together charged the tank twice and reported it once.
    val gasOnFillUpNight = gas != null && gas > 0L &&
        state.fillUps.any { it.date == Dates.key(date) }
    val foodTooBig = food != null && food > available(foodAccount)
    val otherTooBig = other > available(otherAccount)
    // Taking money back that the bank does not hold would leave a balance it never had: the
    // adjustment is refused rather than quietly clamped to zero.
    val adjustmentTooBig = adjustment != null && adjustment < 0L && -adjustment > available(Account.BANK)
    val quickDraftIncomplete = quickDraft != null && !earningsAreComplete(platforms, earningsDrafts)
    val valid = !quickDraftIncomplete && earnings.values.all { it != null } && tips.values.all { it != null } &&
        cashTip != null && adjustment != null &&
        gas != null && food != null && hours != null &&
        !gasTooBig && !gasOnFillUpNight && !foodTooBig && !otherTooBig && !adjustmentTooBig

    // A folded section still has to say what is in it, and has to open itself when something in it
    // needs fixing — otherwise Save would be disabled by a field nobody can see.
    val earnedCents = earnings.values.sumOf { it ?: 0L } + tips.values.sumOf { it ?: 0L } +
        (cashTip ?: 0L)
    val appsPaid = platforms.count { (earnings[it] ?: 0L) > 0L || (tips[it] ?: 0L) > 0L }
    val earnedSummary = when {
        earnedCents <= 0L -> "Nothing typed yet"
        appsPaid > 1 -> "${Money.format(earnedCents)} across $appsPaid apps"
        else -> Money.format(earnedCents)
    }
    val earnedError = quickDraftIncomplete || earnings.values.any { it == null } || tips.values.any { it == null } ||
        cashTip == null || adjustment == null || adjustmentTooBig
    val spentCents = (gas ?: 0L) + (food ?: 0L) + other
    val spentSummary = if (spentCents <= 0L) "Nothing spent" else "${Money.format(spentCents)} spent"
    val spentError = gasTooBig || gasOnFillUpNight || foodTooBig || otherTooBig ||
        gas == null || food == null
    val nightSummary = milesToSave?.let { "${Coach.tenthsToMiles(it)} mi" } ?: "Miles not entered"
    val nightError = (milesText.isNotBlank() && miles == null) || derived?.problem != null
    val ranSummary = if (hoursText.isBlank()) "Not entered" else "${hoursText.trim()} h"
    val ranError = hoursText.isNotBlank() && hours == null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Log a shift" else "Edit shift") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (draft != null && !editing) {
                    Text(
                        text = "Filled from your earnings screenshot on this phone. Add gas and food if you spent any.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else if (prefillNote != null && !editing) {
                    Text(
                        text = prefillNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (quickDraft != null) {
                    Text(
                        if (splitCloseOut) {
                            "This timer crossed the day cut-off. The first budget night is ${Dates.withYear(date)}; later earnings keep their own dates. Costs, miles and hours stay with the first night."
                        } else {
                            "Shift date · ${Dates.withYear(date)}. Keeping this date preserves the close-out night."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    DatePickerRow(
                        label = "Shift date",
                        date = date,
                        onDateSelected = { date = it },
                        supporting = "Use the date the shift began.",
                    )
                }
                FormSection(
                    title = "What you earned",
                    summary = earnedSummary,
                    note = "Each app's pay, then its tips. Leave an app at zero if it paid nothing.",
                    error = earnedError,
                ) {
                    val everyday = remember(platforms) { platforms.filter { account ->
                        account == Account.UBER || account == Account.LYFT ||
                            earningsDrafts[account].orEmpty().isNotBlank() ||
                            (tips[account] ?: 0L) != 0L
                    }.ifEmpty { platforms.take(2) } }
                    val additional = platforms.filterNot { it in everyday }
                    everyday.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { account ->
                                DraftMoneyField(
                                    "${account.label} earnings",
                                    earningsDrafts[account].orEmpty(),
                                    { value -> earningsDrafts = earningsDrafts + (account to value) },
                                    Modifier.weight(1f),
                                )
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                    if (additional.isNotEmpty()) {
                        FormSection(
                            title = "Other gig apps",
                            summary = additional.joinToString { it.label },
                            initiallyExpanded = false,
                            error = quickDraftIncomplete || additional.any { earnings[it] == null },
                        ) {
                            additional.chunked(2).forEach { pair ->
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    pair.forEach { account ->
                                        DraftMoneyField(
                                            "${account.label} earnings",
                                            earningsDrafts[account].orEmpty(),
                                            { value -> earningsDrafts = earningsDrafts + (account to value) },
                                            Modifier.weight(1f),
                                        )
                                    }
                                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Tips",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { showTips = !showTips }) {
                            Text(if (showTips) "Hide tips" else "Add tips")
                        }
                    }
                    if (showTips) {
                        platforms.chunked(2).forEach { pair ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                pair.forEach { account ->
                                    DraftMoneyField(
                                        "${account.label} tips",
                                        tipDrafts[account].orEmpty(),
                                        { value -> tipDrafts = tipDrafts + (account to value) },
                                        Modifier.weight(1f),
                                    )
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                    FormSection(
                        title = "Cash tips and adjustments",
                        summary = if ((cashTip ?: 0L) == 0L && (adjustment ?: 0L) == 0L) "None" else
                            "Cash tips ${Money.format(cashTip ?: 0L)} · correction ${Money.format(adjustment ?: 0L)}",
                        initiallyExpanded = (cashTip ?: 0L) != 0L || (adjustment ?: 0L) != 0L,
                        error = cashTip == null || adjustment == null || adjustmentTooBig,
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DraftMoneyField(
                                label = "Cash tips",
                                value = cashTipText,
                                onValueChange = { cashTipText = it },
                                modifier = Modifier.weight(1f),
                            )
                            BudgetField(
                                value = adjustmentText,
                                onValueChange = { adjustmentText = it },
                                label = { Text(stringResource(R.string.ui_dialogs_adjustment)) },
                                singleLine = true,
                                isError = adjustment == null || adjustmentTooBig,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                supportingText = {
                                    Text(
                                        when {
                                            adjustmentTooBig ->
                                                "More than the bank holds (${Money.format(available(Account.BANK))})."
                                            else -> "A platform correction. Type -12.50 to take money back."
                                        },
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        BudgetField(
                            value = adjustmentNote,
                            onValueChange = { adjustmentNote = it },
                            label = { Text(stringResource(R.string.ui_dialogs_what_the_adjustment_was_for)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                FormSection(
                    title = "What you spent",
                    summary = spentSummary,
                    note = "Taken out of the account you pick, so no balance is guessed.",
                    error = spentError,
                    initiallyExpanded = false,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DraftMoneyField("Gas spent", gasText, { gasText = it }, Modifier.weight(1f))
                        DraftMoneyField("Food spent", foodText, { foodText = it }, Modifier.weight(1f))
                    }
                    Column(Modifier.fillMaxWidth()) {
                        Text("Tolls & parking", style = MaterialTheme.typography.labelLarge)
                        if (costs.isEmpty()) {
                            Text(
                                "Optional. Add a toll, parking, a car wash — each on its own line.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        costs.forEachIndexed { index, cost ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = cost.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = Money.format(cost.cents),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                TextButton(
                                    onClick = {
                                        costs = costs.filterIndexed { position, _ -> position != index }
                                    },
                                ) { Text(stringResource(R.string.ui_dialogs_remove)) }
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            BudgetField(
                                value = costLabel,
                                onValueChange = { costLabel = it },
                                label = { Text(stringResource(R.string.ui_dialogs_what_for)) },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            DraftMoneyField(
                                label = "Amount",
                                value = costText,
                                onValueChange = { costText = it },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        val add = Money.parseToCents(costText)
                        TextButton(
                            enabled = costLabel.isNotBlank() && add != null && add > 0L,
                            onClick = {
                                val value = Money.parseToCents(costText) ?: return@TextButton
                                costs = costs + NightCost(costLabel.trim(), value)
                                costLabel = ""
                                costText = ""
                            },
                        ) { Text(stringResource(R.string.ui_dialogs_add_cost)) }
                        if (costs.isNotEmpty()) {
                            Text(
                                "${Money.format(other)} of other costs on this night.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    // The account a cost left belongs with the cost, so the pickers sit in this
                    // section rather than in the night's own.
                    AccountChips(
                        selected = gasAccount,
                        onSelect = { gasAccount = it },
                        label = "Gas paid from (${Money.format(available(gasAccount))} available)",
                        accounts = state.visibleAccounts(),
                    )
                    AccountChips(
                        selected = foodAccount,
                        onSelect = { foodAccount = it },
                        label = "Food paid from (${Money.format(available(foodAccount))} available)",
                        accounts = state.visibleAccounts(),
                    )
                    AccountChips(
                        selected = otherAccount,
                        onSelect = { otherAccount = it },
                        label = "Tolls & parking paid from (${Money.format(available(otherAccount))} available)",
                        accounts = state.visibleAccounts(),
                    )
                    if (gasTooBig) {
                        Text(
                            "${gasAccount.label} does not have enough for that gas amount.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (gasOnFillUpNight) {
                        Text(
                            "A fill-up is already logged for this night, and its cost has already left " +
                                "your balance. Leave Gas at 0 so the tank is not taken twice.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (foodTooBig) {
                        Text(
                            "${foodAccount.label} does not have enough for that food amount.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (otherTooBig) {
                        Text(
                            "${otherAccount.label} does not have enough for that tolls & parking amount.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                FormSection(
                    title = "The night",
                    summary = nightSummary,
                    initiallyExpanded = false,
                    note = "Miles and hours are what give the takings an hourly rate.",
                    error = nightError,
                ) {
                    BudgetField(
                        value = milesText,
                        onValueChange = { milesText = it },
                        label = { Text(stringResource(R.string.ui_closeoutdialog_miles_driven)) },
                        singleLine = true,
                        enabled = derived?.measured != true,
                        isError = milesText.isNotBlank() && miles == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        supportingText = if (milesText.isBlank()) {
                            {
                                Text(
                                    if (derived?.measured == true) "Measured from the odometer below."
                                    else "Optional. Adds up to the year's business mileage.",
                                )
                            }
                        } else {
                            null
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    BudgetField(
                        value = odometerText,
                        onValueChange = { text ->
                            odometerText = text.filter { it.isDigit() || it == '.' }
                        },
                        label = { Text(stringResource(R.string.ui_closeoutdialog_odometer_now)) },
                        singleLine = true,
                        isError = derived?.problem != null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        supportingText = {
                            val problem = derived?.problem
                            val measured = derived?.takeIf { it.measured }
                            val from = measured?.from
                            Text(
                                when {
                                    problem != null -> problem
                                    measured != null && from != null ->
                                        "${Coach.tenthsToMiles(measured.tenths)} mi since " +
                                            "${Dates.short(from.date)} — that is what gets logged."
                                    else -> Odometer.hint(state, date)
                                        ?: "Optional. No earlier reading yet, so type the miles above."
                                },
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                FormSection(
                    title = "How long it ran",
                    summary = (start?.let { Dates.clockLabel(it) } ?: "Start not recorded") + " · " + ranSummary,
                    initiallyExpanded = false,
                    error = ranError,
                ) {
                    val started = start
                    if (splitCloseOut) {
                        val endedAt = state.lastShiftEndedAtMillis.takeIf { it > 0L }
                            ?.let { java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()) }
                        Text(
                            "Started ${started?.let(Dates::clockLabel) ?: "not recorded"}" +
                                (endedAt?.let { " · stopped ${Dates.short(it.toLocalDate())} ${Dates.clockLabel(it.toLocalTime())}" } ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        FieldButton(
                            label = "Started",
                            value = started?.let { Dates.clockLabel(it) } ?: "Not recorded",
                            onClick = { startPicker = true },
                            onClear = if (started != null) ({ start = null }) else null,
                        )
                    }
                    if (started != null && hours != null && hours > 0) {
                        Text(
                            "Runs about ${Dates.clockLabel(started)} to " +
                                "${Dates.clockLabel(started.plusMinutes(hours.toLong()))}.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    BudgetField(
                        value = hoursText,
                        onValueChange = { hoursText = it },
                        label = { Text(stringResource(R.string.ui_dialogs_hours_on_the_clock)) },
                        singleLine = true,
                        enabled = !splitCloseOut,
                        isError = hoursText.isNotBlank() && hours == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        supportingText = if (hoursText.isBlank()) {
                            {
                                Text(if (splitCloseOut) {
                                    "Recorded hours stay on the first budget night."
                                } else {
                                    "Optional. Starts from the shift timer and gives the night an hourly rate."
                                })
                            }
                        } else {
                            null
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    val updatedShift = Shift(
                            id = initial?.id ?: quickDraft?.existing?.id ?: UUID.randomUUID().toString(),
                            date = Dates.key(date),
                            uberCents = uber ?: 0L,
                            lyftCents = lyft ?: 0L,
                            uberTipsCents = uberTip ?: 0L,
                            lyftTipsCents = lyftTip ?: 0L,
                            gigCents = platforms
                                .filter { it != Account.UBER && it != Account.LYFT }
                                .mapNotNull { account ->
                                    (earnings[account] ?: 0L).takeIf { it > 0L }?.let { account to it }
                                }
                                .toMap(),
                            gigTipsCents = platforms
                                .filter { it != Account.UBER && it != Account.LYFT }
                                .mapNotNull { account ->
                                    (tips[account] ?: 0L).takeIf { it > 0L }?.let { account to it }
                                }
                                .toMap(),
                            cashTipsCents = cashTip ?: 0L,
                            adjustmentCents = adjustment ?: 0L,
                            adjustmentNote = adjustmentNote.trim(),
                            gasCents = gas ?: 0L,
                            foodCents = food ?: 0L,
                            otherCents = other,
                            gasAccount = gasAccount,
                            foodAccount = foodAccount,
                            // The form holds one food figure for one account. Meals logged on their
                            // own keep their own accounts only while that figure is left alone.
                            foodItems = if (
                                initial != null && food == initial.foodCents &&
                                foodAccount == initial.foodAccount
                            ) {
                                initial.foodItems
                            } else {
                                emptyList()
                            },
                            otherAccount = otherAccount,
                            milesTenths = milesToSave ?: 0,
                            minutes = hours ?: 0,
                            startMinute = start?.let { it.hour * 60 + it.minute } ?: -1,
                            odometerTenths = odometer ?: source?.odometerTenths ?: 0,
                            fares = amounts?.fares.orEmpty(),
                            otherItems = costs.toList(),
                            cashRides = amounts?.cashRides.orEmpty(),
                        )
                    onSubmit(preserveShiftCashRides(updatedShift, amounts))
                },
            ) { Text(stringResource(R.string.ui_dialogs_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
    )

    if (startPicker) {
        val picker = rememberTimePickerState(
            initialHour = start?.hour ?: state.settings.shiftStartHour,
            initialMinute = start?.minute ?: (state.settings.startMinuteOfDay % 60),
        )
        AlertDialog(
            onDismissRequest = { startPicker = false },
            title = { Text(stringResource(R.string.ui_dialogs_shift_started)) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    TimePicker(state = picker)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Optional. With the hours on the clock this gives the night a window, which is " +
                            "what lets the app say which hours pay.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        start = LocalTime.of(picker.hour, picker.minute)
                        startPicker = false
                    },
                ) { Text(stringResource(R.string.ui_dialogs_set_time)) }
            },
            dismissButton = { TextButton(onClick = { startPicker = false }) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
        )
    }
}

/**
 * Logs one trip to the pump. Gallons and the total are all the log needs — the odometer is optional
 * because nothing is worked out per mile — and the dialog reads the receipt back as $/gal.
 */
@Composable
fun FillUpDialog(
    defaultDate: LocalDate,
    state: AppState,
    onDismiss: () -> Unit,
    onSubmit: (FillUp) -> Unit,
    /** Numbers read from a receipt photo; anything it could not read stays blank for the driver. */
    draft: FuelReceipt? = null,
) {
    val lastOdometer = state.fillUps.maxOfOrNull { it.odometerTenths }
    var date by remember { mutableStateOf(defaultDate) }
    var odometerText by remember {
        mutableStateOf(
            draft?.odometerTenths?.takeIf { it > 0 }?.let { Fuel.odometerText(it) } ?: "",
        )
    }
    var gallonsText by remember {
        mutableStateOf(
            draft?.gallonsThousandths?.takeIf { it > 0 }?.let { Fuel.gallonsText(it) } ?: "",
        )
    }
    var costText by remember {
        mutableStateOf(draft?.costCents?.takeIf { it > 0L }?.let { Money.plain(it) } ?: "")
    }
    var account by remember { mutableStateOf(Account.BANK) }
    var fullTank by remember { mutableStateOf(false) }

    val odometer = Fuel.parseOdometer(odometerText)
    val gallons = Fuel.parseGallons(gallonsText)
    val cost = costText.toCentsOrZero()
    val available = state.balance(account)

    val costTooBig = cost != null && cost > available
    // The odometer is optional: the log only needs what you pumped and what it cost.
    val filledIn = gallons != null && gallons > 0 && cost != null && cost > 0L
    val valid = filledIn && !costTooBig

    val preview = if (filledIn) {
        FillUp(
            id = "preview",
            date = Dates.key(date),
            odometerTenths = odometer ?: 0,
            gallonsThousandths = gallons,
            costCents = cost,
            account = account,
            fullTank = fullTank,
        )
    } else {
        null
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_dialogs_log_a_fill_up)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = if (draft != null && !draft.isEmpty) {
                        "Filled from the receipt photo on this phone. Check the gallons and the total " +
                            "before saving."
                    } else {
                        "The cost leaves the account you pick and counts as gas for that night."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (draft != null && !draft.isEmpty) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                DatePickerRow(
                    label = "Fill-up date",
                    date = date,
                    onDateSelected = { date = it },
                    supporting = "The night the money left, not the hour you log it.",
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BudgetField(
                        value = odometerText,
                        onValueChange = { odometerText = it },
                        label = { Text(stringResource(R.string.ui_dialogs_odometer)) },
                        suffix = { Text(stringResource(R.string.ui_dialogs_mi)) },
                        singleLine = true,
                        isError = odometerText.isNotBlank() && odometer == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    BudgetField(
                        value = gallonsText,
                        onValueChange = { gallonsText = it },
                        label = { Text(stringResource(R.string.ui_dialogs_gallons)) },
                        suffix = { Text(stringResource(R.string.ui_dialogs_gal)) },
                        singleLine = true,
                        isError = gallonsText.isNotBlank() && gallons == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    text = if (lastOdometer != null) {
                        "Odometer is optional · last fill-up read ${Fuel.odometerText(lastOdometer)} mi"
                    } else {
                        "Odometer is optional. Gallons take three decimals, so 8.312 is logged as 8.312."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                DraftMoneyField("Total cost", costText, { costText = it })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Filled to full", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Two full tanks with odometers give a real miles-per-gallon figure between them.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = fullTank, onCheckedChange = { fullTank = it })
                }
                AccountChips(
                    selected = account,
                    onSelect = { account = it },
                    label = "Paid from (${Money.format(available)} available)",
                    accounts = state.visibleAccounts(),
                )
                if (costTooBig) {
                    Text(
                        "${account.label} does not have enough for that fill-up.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (preview != null) {
                    Text(
                        text = "${Fuel.gallonsText(preview.gallonsThousandths)} gal at " +
                            "${Money.format(preview.pricePerGallonCents)}/gal",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    onSubmit(
                        FillUp(
                            id = UUID.randomUUID().toString(),
                            date = Dates.key(date),
                            odometerTenths = odometer ?: 0,
                            gallonsThousandths = gallons ?: 0,
                            costCents = cost ?: 0L,
                            account = account,
                            fullTank = fullTank,
                        ),
                    )
                },
            ) { Text(stringResource(R.string.ui_dialogs_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
    )
}

/** How far the due control has gone: no dialog, the calendar, or the clock. */
private enum class DueStep { CLOSED, DATE, TIME }

/**
 * The day and the time a payment leaves, picked one after the other. A car payment due at 9:30 PM
 * is late after 9:30 PM, not at midnight, so the time matters — but it used to be a second row that
 * only appeared once a date had been saved, below the fold. It read as though a bill could only
 * have a date. The clock now opens as soon as the day is confirmed, with "Any time" for a bill
 * that is due anywhere that day.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DueRow(
    date: LocalDate?,
    time: LocalTime?,
    onSet: (LocalDate?, LocalTime?) -> Unit,
    modifier: Modifier = Modifier,
    supporting: String? = null,
) {
    var step by remember { mutableStateOf(DueStep.CLOSED) }
    var pickedDate by remember { mutableStateOf<LocalDate?>(null) }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { step = DueStep.DATE }, modifier = Modifier.weight(1f)) {
                Text(
                    text = when {
                        date == null -> "Due date & time: not set"
                        time == null -> "Due ${Dates.withYear(date)} · any time"
                        else -> "Due ${Dates.withYear(date)} · ${Dates.clockLabel(time)}"
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (date != null) TextButton(onClick = { onSet(null, null) }) { Text(stringResource(R.string.ui_components_clear)) }
        }
        if (supporting != null) {
            Text(
                text = supporting,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp),
            )
        }
    }

    if (step == DueStep.DATE) {
        val picker = rememberDatePickerState(
            initialSelectedDateMillis = (date ?: LocalDate.now()).toUtcMillis(),
        )
        DatePickerDialog(
            onDismissRequest = { step = DueStep.CLOSED },
            confirmButton = {
                TextButton(
                    onClick = {
                        val day = picker.selectedDateMillis?.toLocalDateUtc() ?: date
                        if (day == null) {
                            step = DueStep.CLOSED
                        } else {
                            pickedDate = day
                            step = DueStep.TIME
                        }
                    },
                ) { Text(stringResource(R.string.ui_dialogs_next)) }
            },
            dismissButton = {
                TextButton(onClick = { step = DueStep.CLOSED }) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) }
            },
        ) {
            DatePicker(state = picker)
        }
    }

    val day = pickedDate
    if (step == DueStep.TIME && day != null) {
        DueTimeDialog(
            date = day,
            time = time,
            onSet = { clock ->
                onSet(day, clock)
                step = DueStep.CLOSED
            },
            onDismiss = { step = DueStep.CLOSED },
        )
    }
}

/**
 * The clock half of [DueRow]. The time stays optional on purpose: "Any time" keeps the whole day as
 * the due date, which is how every bill behaved before times existed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DueTimeDialog(
    date: LocalDate,
    time: LocalTime?,
    onSet: (LocalTime?) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val picker = rememberTimePickerState(
        initialHour = time?.hour ?: 21,
        initialMinute = time?.minute ?: 0,
    )
    AlertDialog(
        modifier = modifier,
        onDismissRequest = onDismiss,
        title = { Text("Due time · ${Dates.short(date)}") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                TimePicker(state = picker)
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Optional. The date still decides which nights can fund the bill; the time " +
                        "is when the payment starts reading as overdue.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSet(LocalTime.of(picker.hour, picker.minute)) }) {
                Text(stringResource(R.string.ui_dialogs_set_time))
            }
        },
        dismissButton = { TextButton(onClick = { onSet(null) }) { Text(stringResource(R.string.ui_dialogs_any_time)) } },
    )
}

/** How a repeat is told to end: never, after a number of payments, or on a date. */
private enum class Stops(val label: String) {
    NEVER("Never"),
    COUNT("After N times"),
    DATE("On a date"),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ItemDialog(
    initial: BudgetItem?,
    accounts: List<Account>,
    onDismiss: () -> Unit,
    onSubmit: (BudgetItem) -> Unit,
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var amountText by remember { mutableStateOf(initial?.let { Money.plain(it.amountCents) } ?: "") }
    var due by remember { mutableStateOf(initial?.due) }
    var dueTime by remember { mutableStateOf(initial?.dueClock) }
    var onceAmountText by remember {
        mutableStateOf(initial?.onceAmountCents?.let { Money.plain(it) } ?: "")
    }
    var recurrence by remember { mutableStateOf(initial?.recurrence ?: Recurrence.ONE_TIME) }
    var pinned by remember { mutableStateOf(initial?.pinned) }
    var graceDays by remember { mutableStateOf(initial?.graceDays ?: 0) }
    var countNow by remember { mutableStateOf(initial?.countNow ?: false) }
    var payingAccount by remember { mutableStateOf(initial?.payingAccount) }
    var stopMode by remember {
        mutableStateOf(
            when {
                initial?.repeatCount != null -> Stops.COUNT
                initial?.repeatUntil != null -> Stops.DATE
                else -> Stops.NEVER
            },
        )
    }
    var countText by remember { mutableStateOf((initial?.repeatCount ?: 12).toString()) }
    var repeatUntil by remember { mutableStateOf(initial?.repeatUntil?.let { Dates.parse(it) }) }
    val paidSoFar = initial?.repeatPaid ?: 0

    val amount = amountText.toCentsOrZero()
    val repeatCount = countText.toIntOrNull()
    // A repeat limit has to leave at least the payment that is due now, otherwise saving would
    // close a bill the driver is looking at.
    val repeatValid = recurrence == Recurrence.ONE_TIME || when (stopMode) {
        Stops.NEVER -> true
        Stops.COUNT -> repeatCount != null && repeatCount > paidSoFar
        Stops.DATE -> repeatUntil != null
    }
    val valid = name.isNotBlank() && amount != null && amount > 0L && repeatValid

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "New bill or goal" else "Edit bill or goal") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                BudgetField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.ui_dialogs_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                DraftMoneyField("Amount", amountText, { amountText = it })
                Column {
                    Text(
                        "Repeat",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Recurrence.entries.forEach { option ->
                            FilterChip(
                                selected = recurrence == option,
                                onClick = { recurrence = option },
                                label = { Text(option.label) },
                            )
                        }
                    }
                }
                if (recurrence != Recurrence.ONE_TIME) {
                    Column {
                        Text(
                            "Stops",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Stops.entries.forEach { option ->
                                FilterChip(
                                    selected = stopMode == option,
                                    onClick = { stopMode = option },
                                    label = { Text(option.label) },
                                )
                            }
                        }
                    }
                    when (stopMode) {
                        Stops.NEVER -> Text(
                            text = "This bill repeats with no end. Choose a count or a date to stop it.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Stops.COUNT -> BudgetField(
                            value = countText,
                            onValueChange = { text -> countText = text.filter(Char::isDigit).take(3) },
                            label = { Text(stringResource(R.string.ui_dialogs_payments_in_total)) },
                            singleLine = true,
                            isError = repeatCount == null || repeatCount <= paidSoFar,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            supportingText = {
                                Text(
                                    if (paidSoFar > 0) {
                                        "$paidSoFar already paid, so this many in all."
                                    } else {
                                        "How many times this bill pays in all."
                                    },
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Stops.DATE -> DatePickerRow(
                            label = "Last payment",
                            date = repeatUntil,
                            onDateSelected = { repeatUntil = it },
                            allowClear = true,
                            onClear = { repeatUntil = null },
                            supporting = "No payment lands after this date.",
                        )
                    }
                }
                DueRow(
                    date = due,
                    time = dueTime,
                    onSet = { day, clock ->
                        due = day
                        dueTime = clock
                    },
                    supporting = "Tap it to choose the day, then the time the money leaves. The date " +
                        "decides which nights can fund it; without one this stays an open goal and " +
                        "does not change the nightly target.",
                )
                Column {
                    Text(
                        "Paid from",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = payingAccount == null,
                            onClick = { payingAccount = null },
                            label = { Text(stringResource(R.string.ui_dialogs_any_account)) },
                        )
                        accounts.forEach { account ->
                            FilterChip(
                                selected = payingAccount == account,
                                onClick = { payingAccount = account },
                                label = { Text(account.displayLabel) },
                            )
                        }
                    }
                    Text(
                        text = "Optional. Naming the account lets the cash flow warn before that " +
                            "account dips, which a total across every account cannot see.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Count from tonight", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "A bill due more than a week out normally waits until its own " +
                                "week. Turn this on to start spreading it from tonight instead.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(checked = countNow, onCheckedChange = { countNow = it })
                }
                DraftMoneyField(
                    label = "This payment only",
                    value = onceAmountText,
                    onValueChange = { onceAmountText = it },
                    supporting = "Optional. A bill that changes once, such as a higher winter " +
                        "electric bill. Blank means every payment uses the amount above.",
                )
                DatePickerRow(
                    label = "Earn on one night",
                    date = pinned,
                    onDateSelected = { pinned = it },
                    allowClear = true,
                    onClear = { pinned = null },
                    supporting = "Optional. Pins the whole amount to that night instead of spreading it, " +
                        "which suits renewals and other single payments.",
                )
                Column {
                    Text(
                        "Grace period",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0, 1, 2, 3, 5, 7, 10).forEach { days ->
                            FilterChip(
                                selected = graceDays == days,
                                onClick = { graceDays = days },
                                label = {
                                    Text(
                                        when (days) {
                                            0 -> "None"
                                            1 -> "1 day"
                                            else -> "$days days"
                                        },
                                    )
                                },
                            )
                        }
                    }
                    Text(
                        text = "How long after the due date this can still be paid. Nights inside the " +
                            "grace period keep funding it, and it only counts as late once grace runs out.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    onSubmit(
                        BudgetItem(
                            id = initial?.id ?: UUID.randomUUID().toString(),
                            name = name.trim(),
                            amountCents = amount ?: 0L,
                            dueDate = due?.let { Dates.key(it) },
                            dueTime = due?.let { date -> dueTime?.let { Dates.timeKey(it) } },
                            recurrence = recurrence,
                            setAsideCents = (initial?.setAsideCents ?: 0L).coerceAtMost(amount ?: 0L),
                            closed = initial?.closed ?: false,
                            lastPaidDate = initial?.lastPaidDate,
                            // Editing a bill must not drop what was already paid toward it, how it
                            // closed, or quietly resume it after a pause.
                            paused = initial?.paused ?: false,
                            paidTowardCents = initial?.paidTowardCents ?: 0L,
                            closedBySkip = initial?.closedBySkip ?: false,
                            pinnedNight = pinned?.let { Dates.key(it) },
                            graceDays = graceDays,
                            repeatUntil = if (recurrence != Recurrence.ONE_TIME && stopMode == Stops.DATE) {
                                repeatUntil?.let { Dates.key(it) }
                            } else {
                                null
                            },
                            repeatCount = if (recurrence != Recurrence.ONE_TIME && stopMode == Stops.COUNT) {
                                countText.toIntOrNull()
                            } else {
                                null
                            },
                            repeatPaid = paidSoFar,
                            onceAmountCents = onceAmountText.toCentsOrZero()?.takeIf { it > 0L },
                            countNow = countNow,
                            payingAccount = payingAccount,
                        ),
                    )
                },
            ) { Text(stringResource(R.string.ui_dialogs_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
    )
}

/**
 * The money held for one bill, adjusted both ways.
 *
 * A hold is a label on money that is already in the accounts, so this never moves a balance: **Hold**
 * takes unassigned money and labels it, **Release** gives it back. Both directions live here because
 * a week changes — a bill paid early frees its envelope, and a night that came in short needs money
 * moved off one bill and onto another.
 */
@Composable
fun ReserveDialog(
    item: BudgetItem,
    state: AppState,
    onDismiss: () -> Unit,
    onHold: (Long) -> Unit,
    onRelease: (Long) -> Unit,
) {
    val held = item.setAsideCents
    val maxHold = minOf(item.remainingCents, state.unassigned())
    var amountText by remember { mutableStateOf("") }
    val amount = amountText.toCentsOrZero()
    val canHold = amount != null && amount > 0L && amount <= maxHold
    val canRelease = amount != null && amount > 0L && amount <= held

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Money for ${item.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Held ${Money.format(held)} of ${Money.format(item.amountCents)} · " +
                        "still needed ${Money.format(item.remainingCents)} · " +
                        "unassigned ${Money.format(state.unassigned())}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                DraftMoneyField(
                    label = "Amount to move",
                    value = amountText,
                    onValueChange = { amountText = it },
                    supporting = "Up to ${Money.format(maxHold)} can be held · " +
                        "up to ${Money.format(held)} can be released.",
                )
                if (amount != null && amount > 0L) {
                    Text(
                        buildString {
                            if (canHold) {
                                append("Holding leaves ${Money.format(held + amount)} on this bill ")
                                append("and ${Money.format(state.unassigned() - amount)} unassigned")
                            }
                            if (canHold && canRelease) append(" · ")
                            if (canRelease) {
                                append("releasing leaves ${Money.format(held - amount)} held ")
                                append("and ${Money.format(state.unassigned() + amount)} unassigned")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (held > 0L) {
                    TextButton(onClick = { onRelease(held) }) {
                        Text("Release all ${Money.format(held)}")
                    }
                }
                Text(
                    "Holding and releasing only label money you already have. Account balances stay " +
                        "exactly as they are.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) }
                TextButton(enabled = canRelease, onClick = { onRelease(amount ?: 0L) }) {
                    Text(stringResource(R.string.ui_dialogs_release))
                }
                TextButton(enabled = canHold, onClick = { onHold(amount ?: 0L) }) { Text(stringResource(R.string.ui_dialogs_hold)) }
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PaymentDialog(
    item: BudgetItem,
    state: AppState,
    onDismiss: () -> Unit,
    onSubmit: (Map<Account, Long>) -> Unit,
) {
    // Only the accounts the driver still uses: cash and the bank, plus each gig app switched on.
    // A balance from an app turned off stays in the document but is not offered for this payment.
    val accounts = state.visibleAccounts()
    var drafts by remember(accounts) {
        mutableStateOf(accounts.associateWith { "" })
    }

    // What is still owed on the payment due now: the one-off amount when this bill has one, less
    // anything already paid toward it. Using the bill's standing amount instead made the dialog ask
    // for the wrong total and the save silently refuse.
    val amountDue = item.amountDueCents
    val parsed = accounts.associateWith { drafts[it]?.toCentsOrZero() }
    val allocated = parsed.values.sumOf { it ?: 0L }
    val overBalance = parsed.any { (account, value) -> value != null && value > state.balance(account) }
    // Any part of what is still owed may be paid; the bill keeps asking for the rest.
    val valid = parsed.values.all { it != null } &&
        allocated <= amountDue &&
        (amountDue == 0L || allocated > 0L) &&
        !overBalance

    // Which account this bill should come from, worked out once for the dialog. It never spends
    // another bill's money unless there is no other way, and it says so when it does.
    val suggestion = remember(item, state, amountDue) {
        PaySuggest.forItem(state, item, LocalDate.now())
    }

    fun fill(values: Map<Account, Long>) {
        drafts = accounts.associateWith { account ->
            values[account]?.let { Money.plain(it) } ?: ""
        }
    }

    fun fillFromBalances() {
        var need = amountDue
        val values = mutableMapOf<Account, Long>()
        accounts.forEach { account ->
            val take = minOf(need, state.balance(account))
            if (take > 0L) values[account] = take
            need -= take
        }
        fill(values)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pay ${item.name}") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    when {
                        item.partPaid ->
                            "${Money.format(item.paidTowardCents)} of " +
                                "${Money.format(item.currentAmountCents)} paid · " +
                                "${Money.format(amountDue)} left"
                        state.settings.setAsideEnabled ->
                            "${Money.format(amountDue)} due · ${Money.format(item.setAsideCents)} already set aside"
                        else -> "${Money.format(amountDue)} due"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "Split the payment across your accounts. It can be all " +
                        "${Money.format(amountDue)} or part of it — whatever is unpaid stays on this bill.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // Most bills come out of one account, so that is one tap instead of four typos.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    accounts.forEach { account ->
                        val balance = state.balance(account)
                        FilterChip(
                            selected = parsed[account] == amountDue && allocated == amountDue,
                            enabled = balance >= amountDue,
                            onClick = {
                                drafts = accounts.associateWith { candidate ->
                                    if (candidate == account) Money.plain(amountDue) else ""
                                }
                            },
                            label = { Text("From ${account.displayLabel}") },
                        )
                    }
                }
                accounts.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { account ->
                            DraftMoneyField(
                                label = "${account.label} " +
                                    "(${Money.format(state.balance(account))})",
                                value = drafts[account].orEmpty(),
                                onValueChange = { drafts = drafts + (account to it) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                Text(
                    text = "Allocated ${Money.format(allocated)} of ${Money.format(amountDue)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (allocated == amountDue) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                if (allocated in 1 until amountDue) {
                    Text(
                        text = "Part payment · ${Money.format(amountDue - allocated)} stays owed on ${item.name}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (allocated > amountDue) {
                    Text(
                        text = "That is ${Money.format(allocated - amountDue)} more than owed. " +
                            "Lower an amount to continue.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (suggestion.hasSuggestion) {
                    Text(
                        text = "Suggested: ${suggestion.summary}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = suggestion.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (overBalance) {
                    Text(
                        "One account does not hold that much. Check the balances in the labels.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { fillFromBalances() },
                        modifier = Modifier.weight(1f),
                    ) { Text(stringResource(R.string.ui_dialogs_fill_from_balances)) }
                    if (suggestion.hasSuggestion) {
                        OutlinedButton(
                            onClick = { fill(suggestion.allocations) },
                            modifier = Modifier.weight(1f),
                        ) { Text(stringResource(R.string.ui_dialogs_use_suggestion)) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    onSubmit(
                        parsed.mapValues { (_, value) -> value ?: 0L }.filterValues { it > 0L },
                    )
                },
            ) {
                Text(
                    if (allocated in 1 until amountDue) {
                        "Pay ${Money.format(allocated)}"
                    } else {
                        "Mark paid"
                    },
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
    )
}

/**
 * Logs one offer in the handful of numbers the ping shows. The live preview reads it against the
 * saved floor, so the driver can see the verdict before saving.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OfferDialog(
    initial: Offer?,
    defaultDate: LocalDate,
    policy: Policy,
    platforms: List<Account>,
    onDismiss: () -> Unit,
    onSubmit: (Offer) -> Unit,
    /** Numbers read from a screenshot; prefills a new offer without pretending it is an edit. */
    draft: Offer? = null,
    /** Where the draft came from; null keeps the screenshot wording. */
    draftNote: String? = null,
) {
    val source = initial ?: draft
    var date by remember { mutableStateOf(source?.let { Dates.parse(it.date) } ?: defaultDate) }
    var platform by remember(platforms) {
        mutableStateOf(
            source?.platform?.takeIf { it in platforms }
                ?: platforms.firstOrNull()
                ?: Account.UBER,
        )
    }
    var payoutText by remember { mutableStateOf(source?.payoutCents?.takeIf { it > 0L }?.let { Money.plain(it) } ?: "") }
    var milesText by remember {
        mutableStateOf(source?.milesTenths?.takeIf { it > 0 }?.let { Coach.tenthsToMiles(it) } ?: "")
    }
    var minutesText by remember {
        mutableStateOf(source?.minutes?.takeIf { it > 0 }?.toString() ?: "")
    }
    var pickupText by remember { mutableStateOf(source?.pickupMinutes?.takeIf { it > 0 }?.toString() ?: "") }
    var returnMilesText by remember {
        mutableStateOf(source?.returnMilesTenths?.takeIf { it > 0 }?.let { Coach.tenthsToMiles(it) } ?: "")
    }
    var returnMinutesText by remember {
        mutableStateOf(source?.returnMinutes?.takeIf { it > 0 }?.toString() ?: "")
    }
    var accepted by remember { mutableStateOf(source?.accepted ?: true) }

    val payout = payoutText.toCentsOrZero()
    val miles = Coach.parseMilesToTenths(milesText)
    val minutes = minutesText.trim().toIntOrNull()?.takeIf { it in 1..600 }
    val pickup = pickupText.trim().toIntOrNull() ?: 0
    val pickupTooLong = minutes != null && pickup > minutes
    val returnMiles = if (returnMilesText.isBlank()) 0 else Coach.parseMilesToTenths(returnMilesText)
    val returnMinutes = returnMinutesText.trim().toIntOrNull() ?: 0
    val returnInvalid = (returnMilesText.isNotBlank() && returnMiles == null) || returnMinutes !in 0..600
    val valid = platforms.isNotEmpty() && payout != null && payout > 0L && miles != null &&
        minutes != null && !pickupTooLong && !returnInvalid

    val preview = if (
        payout != null && payout > 0L && miles != null && minutes != null &&
        !pickupTooLong && !returnInvalid
    ) {
        Offer(
            id = initial?.id ?: "preview",
            date = Dates.key(date),
            platform = platform,
            payoutCents = payout,
            milesTenths = miles,
            minutes = minutes,
            pickupMinutes = pickup,
            accepted = accepted,
            returnMilesTenths = returnMiles ?: 0,
            returnMinutes = returnMinutes,
        )
    } else {
        null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Log an offer" else "Edit offer") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (draft != null && initial == null) {
                    Text(
                        text = draftNote ?: "Filled from your screenshot on this phone. Check the payout, miles and time before saving.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                DatePickerRow(
                    label = "Night",
                    date = date,
                    onDateSelected = { date = it },
                    supporting = "The night the offer came in, not the hour you log it.",
                )
                Column {
                    Text(
                        "Platform",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        platforms.forEach { option ->
                            FilterChip(
                                selected = platform == option,
                                onClick = { platform = option },
                                label = { Text(option.label) },
                            )
                        }
                    }
                    if (platforms.isEmpty()) {
                        Text(
                            "No gig app is switched on. Turn one on in Settings → Gig apps.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DraftMoneyField(
                        label = "Payout",
                        value = payoutText,
                        onValueChange = { payoutText = it },
                        modifier = Modifier.weight(1f),
                    )
                    BudgetField(
                        value = milesText,
                        onValueChange = { milesText = it },
                        label = { Text(stringResource(R.string.ui_coachscreen_miles)) },
                        singleLine = true,
                        isError = milesText.isNotBlank() && miles == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BudgetField(
                        value = minutesText,
                        onValueChange = { minutesText = it },
                        label = { Text(stringResource(R.string.ui_coachscreen_total_minutes)) },
                        singleLine = true,
                        isError = minutesText.isNotBlank() && minutes == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    BudgetField(
                        value = pickupText,
                        onValueChange = { pickupText = it },
                        label = { Text(stringResource(R.string.ui_coachscreen_pickup_min)) },
                        singleLine = true,
                        isError = pickupTooLong,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                }
                if (pickupTooLong) {
                    Text(
                        "Pickup time cannot be longer than the whole offer.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BudgetField(
                        value = returnMilesText,
                        onValueChange = { returnMilesText = it },
                        label = { Text(stringResource(R.string.ui_dialogs_miles_home)) },
                        singleLine = true,
                        isError = returnMilesText.isNotBlank() && returnMiles == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    BudgetField(
                        value = returnMinutesText,
                        onValueChange = { returnMinutesText = it },
                        label = { Text(stringResource(R.string.ui_dialogs_min_home)) },
                        singleLine = true,
                        isError = returnMinutes !in 0..600,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    "Miles driven back empty after the drop-off, when the trip ends away from your " +
                        "patch. Leave it blank when you ended where you work — the offer is then " +
                        "priced exactly as the ping shows it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column {
                    Text(
                        "What you did",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = accepted,
                            onClick = { accepted = true },
                            label = { Text(stringResource(R.string.ui_dialogs_accepted)) },
                        )
                        FilterChip(
                            selected = !accepted,
                            onClick = { accepted = false },
                            label = { Text(stringResource(R.string.ui_dialogs_declined)) },
                        )
                    }
                }
                Text(
                    text = "Your floor: ${Money.format(policy.minPerMileCents)}/mi · " +
                        "${Money.format(policy.minPerHourCents)}/hr · pickup ≤ ${policy.maxPickupMinutes} min",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (preview != null) {
                    val clears = Backhaul.clears(policy, preview)
                    Text(
                        text = "${Money.format(preview.perMileCents)}/mi · " +
                            "${Money.format(preview.perHourCents)}/hr · " +
                            (if (clears) "clears the floor" else "below the floor"),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (clears) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                    )
                    if (preview.hasReturnLeg) {
                        Text(
                            text = "With the drive home: ${Money.format(preview.realPerMileCents)}/mi · " +
                                "${Money.format(preview.realPerHourCents)}/hr over every mile and minute",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (clears) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.error
                            },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    onSubmit(
                        Offer(
                            id = initial?.id ?: UUID.randomUUID().toString(),
                            date = Dates.key(date),
                            platform = platform,
                            payoutCents = payout ?: 0L,
                            milesTenths = miles ?: 0,
                            minutes = minutes ?: 0,
                            pickupMinutes = pickup,
                            accepted = accepted,
                            returnMilesTenths = returnMiles ?: 0,
                            returnMinutes = returnMinutes,
                        ),
                    )
                },
            ) { Text(stringResource(R.string.ui_dialogs_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
    )
}

/**
 * A Spark or Flex block, with both halves of the story: what the offer promised and estimated, and what
 * the block actually took. The real time is optional at first — a driver can log the block when it is
 * accepted and add the minutes when it is done — and until it is entered the card says so instead of
 * pretending the estimate was the shift.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BlockDialog(
    initial: GigBlock?,
    date: LocalDate,
    platforms: List<Account>,
    onDismiss: () -> Unit,
    onSubmit: (GigBlock) -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    var platform by remember(platforms) {
        mutableStateOf(
            initial?.platform?.takeIf { it in platforms }
                ?: platforms.firstOrNull()
                ?: Account.SPARK,
        )
    }
    var blockDate by remember {
        mutableStateOf(initial?.day ?: date)
    }
    var offerText by remember {
        mutableStateOf(initial?.originalOfferCents?.takeIf { it > 0L }?.let { Money.plain(it) } ?: "")
    }
    var payText by remember {
        mutableStateOf(initial?.payoutCents?.takeIf { it > 0L }?.let { Money.plain(it) } ?: "")
    }
    var estimateText by remember {
        mutableStateOf(initial?.estimatedMinutes?.takeIf { it > 0 }?.toString() ?: "")
    }
    var actualText by remember {
        mutableStateOf(initial?.actualMinutes?.takeIf { it > 0 }?.toString() ?: "")
    }

    val offer = offerText.toCentsOrZero()
    val pay = Money.parseToCents(payText)
    val estimate = estimateText.trim().toIntOrNull()?.takeIf { it in 1..1_440 }
    // Blank is 0, not invalid: a block logged on acceptance has no real time yet.
    val actual = if (actualText.isBlank()) 0 else actualText.trim().toIntOrNull()?.takeIf { it in 0..1_440 }
    val valid = platforms.isNotEmpty() && offer != null && pay != null && pay > 0L &&
        estimate != null && actual != null
    val preview = if (valid) {
        GigBlock(
            id = initial?.id ?: "preview",
            date = Dates.key(blockDate),
            platform = platform,
            originalOfferCents = offer,
            payoutCents = pay,
            estimatedMinutes = estimate,
            actualMinutes = actual,
        )
    } else {
        null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Log a delivery block" else "Edit block") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (platforms.isEmpty()) {
                    Text(
                        "No delivery app is switched on. Turn Spark, Flex or an added gig app on in Settings → Accounts & apps.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    platforms.forEach { option ->
                        FilterChip(
                            selected = platform == option,
                            onClick = { platform = option },
                            label = { Text(option.label) },
                        )
                    }
                }
                DatePickerRow(
                    label = "Block date",
                    date = blockDate,
                    onDateSelected = { blockDate = it },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DraftMoneyField(
                        label = "Original offer",
                        value = offerText,
                        onValueChange = { offerText = it },
                        modifier = Modifier.weight(1f),
                    )
                    DraftMoneyField(
                        label = "You'll make",
                        value = payText,
                        onValueChange = { payText = it },
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    "The original offer is what the app first showed; the second figure is the pay " +
                        "you accepted. Leave the original blank if you did not note it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BudgetField(
                        value = estimateText,
                        onValueChange = { estimateText = it.filter { char -> char.isDigit() } },
                        label = { Text(stringResource(R.string.ui_dialogs_est_time_min)) },
                        singleLine = true,
                        isError = estimateText.isNotBlank() && estimate == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    BudgetField(
                        value = actualText,
                        onValueChange = { actualText = it.filter { char -> char.isDigit() } },
                        label = { Text(stringResource(R.string.ui_dialogs_actual_time_min)) },
                        singleLine = true,
                        isError = actualText.isNotBlank() && actual == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    "The estimate is the time Walmart or Amazon put on the block. Leave the actual " +
                        "time blank until the block is done; come back and add it and the real hourly " +
                        "rate appears.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (preview != null) {
                    val quoted = preview.quotedPerHourCents
                    val actualRate = preview.actualPerHourCents
                    val text = buildString {
                        if (preview.originalOfferCents > 0L) {
                            append("Offer ${Money.format(preview.originalOfferCents)} → ")
                            append("${Money.format(preview.payoutCents)} (")
                            append(
                                (if (preview.raisedCents >= 0L) "+" else "") +
                                    Money.format(preview.raisedCents) + "). ",
                            )
                        }
                        append("${preview.estimatedMinutes} min quoted = ${Money.format(quoted)}/hr. ")
                        if (preview.completed) {
                            append("Actual ${preview.actualMinutes} min = ")
                            append("${Money.format(actualRate)}/hr, ")
                            append(
                                when {
                                    preview.gapPerHourCents == 0L -> "exactly the quote."
                                    preview.gapPerHourCents < 0L ->
                                        "${Money.format(-preview.gapPerHourCents)}/hr less than quoted."
                                    else ->
                                        "${Money.format(preview.gapPerHourCents)}/hr more than quoted."
                                },
                            )
                        } else {
                            append("Add the actual time to see what the block really paid.")
                        }
                    }
                    Text(
                        text,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (preview.completed && preview.gapPerHourCents < 0L) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    val block = preview ?: return@TextButton
                    onSubmit(
                        block.copy(id = initial?.id ?: UUID.randomUUID().toString()),
                    )
                },
            ) { Text(if (initial == null) "Save block" else "Save") }
        },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = onDelete) { Text(stringResource(R.string.ui_dialogs_delete)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) }
            }
        },
    )
}

/**
 * The tip pad behind the notification's Tip action. It stays open after each tip so a night's tips can
 * be entered one after another, and it always shows what each platform has collected so far.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TipDialog(
    state: AppState,
    onDismiss: () -> Unit,
    onSubmit: (Account, Long) -> Unit,
) {
    val platforms = state.platforms()
    var platform by remember(platforms) {
        mutableStateOf(platforms.firstOrNull() ?: Account.UBER)
    }
    var amountText by remember { mutableStateOf("") }
    var lastAdded by remember { mutableStateOf<String?>(null) }

    val cents = amountText.toCentsOrZero()
    val valid = cents != null && cents > 0L && platforms.isNotEmpty()
    val tonight = state.shifts.filter {
        it.date == Dates.key(Dates.nightDateAt(state.settings))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_dialogs_add_a_tip)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Tips count toward tonight and stay separate from the fares.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    platforms.forEach { account ->
                        FilterChip(
                            selected = platform == account,
                            onClick = { platform = account },
                            label = { Text(account.label) },
                        )
                    }
                }
                if (platforms.isEmpty()) {
                    Text(
                        "No gig app is switched on. Turn one on in Settings → Gig apps.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                DraftMoneyField(
                    label = "Tip amount",
                    value = amountText,
                    onValueChange = {
                        amountText = it
                        lastAdded = null
                    },
                )
                lastAdded?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (platforms.isNotEmpty()) {
                    Text(
                        "Tonight: " + platforms.joinToString(" · ") { account ->
                            "${account.label} tips " +
                                Money.format(tonight.sumOf { it.tipsFor(account) })
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    val amount = cents ?: return@TextButton
                    onSubmit(platform, amount)
                    lastAdded = "${platform.label} +${Money.format(amount)} tip"
                    amountText = ""
                },
            ) { Text(stringResource(R.string.ui_dialogs_add_tip)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_dialogs_done)) } },
    )
}

/**
 * A meal, on its own.
 *
 * The shift dialog is the only other way to record food, and it replaces the night it is opened for —
 * so a dinner on a night already logged either wiped its takings or was dated as a second night that
 * was never driven. This pad writes the cost onto tonight and touches nothing else.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FoodDialog(
    state: AppState,
    onDismiss: () -> Unit,
    onSubmit: (Long, Account) -> Unit,
) {
    var amountText by remember { mutableStateOf("") }
    var account by remember { mutableStateOf(Account.BANK) }
    val cents = amountText.toCentsOrZero()
    val tonight = Dates.nightDateAt(state.settings)
    val row = state.shifts.firstOrNull { it.date == Dates.key(tonight) }
    val available = state.balance(account)
    val tooBig = cents != null && cents > available
    val valid = cents != null && cents > 0L && !tooBig

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_dialogs_log_food)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    if (row != null) {
                        "Goes on ${Dates.short(tonight)}'s night, which keeps its earnings, hours and " +
                            "fares exactly as they are. That night already has " +
                            "${Money.format(row.foodCents)} of food."
                    } else {
                        "Nothing is logged for ${Dates.short(tonight)} yet, so this records the cost " +
                            "alone — it does not count as a night worked."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                DraftMoneyField(
                    label = "Food spent",
                    value = amountText,
                    onValueChange = { amountText = it },
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.visibleAccounts().forEach { candidate ->
                        FilterChip(
                            selected = account == candidate,
                            onClick = { account = candidate },
                            label = { Text(candidate.displayLabel) },
                        )
                    }
                }
                if (tooBig) {
                    Text(
                        "${account.label} holds ${Money.format(available)}.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    val amount = cents ?: return@TextButton
                    onSubmit(amount, account)
                    onDismiss()
                },
            ) { Text(stringResource(R.string.ui_dialogs_log_it)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
    )
}

/**
 * Anything spent that is not fuel or food. Fuel has its own receipt and food its own pad; without
 * this a toll, a car wash or a phone top-up had no way in but editing a balance by hand, which left
 * the money unexplained — and, with set-aside on, quietly took it out of a bill's envelope.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SpendDialog(
    state: AppState,
    onDismiss: () -> Unit,
    onSubmit: (String, Long, Account) -> Unit,
) {
    var what by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    var account by remember { mutableStateOf(Account.BANK) }
    val cents = amountText.toCentsOrZero()
    val available = state.balance(account)
    val tooBig = cents != null && cents > available
    val valid = cents != null && cents > 0L && what.isNotBlank() && !tooBig
    val tonight = Dates.nightDateAt(state.settings)
    val row = state.shifts.firstOrNull { it.date == Dates.key(tonight) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_balancesscreen_log_a_spend)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Everything that is not gas or food goes here — a toll, parking, a car wash, a " +
                        "phone top-up — and comes out of the account you name, so the balances and " +
                        "what is still to earn both stay true.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                BudgetField(
                    value = what,
                    onValueChange = { what = it.take(40) },
                    label = { Text(stringResource(R.string.ui_dialogs_what_for)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                DraftMoneyField(
                    label = "Amount",
                    value = amountText,
                    onValueChange = { amountText = it },
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.visibleAccounts().forEach { candidate ->
                        FilterChip(
                            selected = account == candidate,
                            onClick = { account = candidate },
                            label = { Text(candidate.label) },
                        )
                    }
                }
                Text(
                    if (row != null) {
                        "Goes on ${Dates.short(tonight)}'s night, which keeps its earnings, hours " +
                            "and fares exactly as they are."
                    } else {
                        "Nothing is logged for ${Dates.short(tonight)} yet, so this records the " +
                            "cost alone — it does not count as a night worked."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (tooBig) {
                    Text(
                        "${account.label} holds ${Money.format(available)}.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    val amount = cents ?: return@TextButton
                    onSubmit(what.trim(), amount, account)
                    onDismiss()
                },
            ) { Text(stringResource(R.string.ui_dialogs_log_it)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
    )
}

/**
 * An expense that is not a bill: a name and an amount, nothing else to fill in. It is owed by the end
 * of the pay week the driver is in, and one that has already been paid is written as settled in the
 * same gesture — a paid cost kept as an open bill goes on being asked for, as if the money had to be
 * earned back.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExpenseDialog(
    state: AppState,
    today: LocalDate,
    onDismiss: () -> Unit,
    onSubmit: (String, Long, LocalDate, Account?) -> Unit,
) {
    var what by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    var paidFrom by remember { mutableStateOf<Account?>(null) }
    val cents = amountText.toCentsOrZero()
    // No payment date to choose: an expense is owed out of the week the driver is in, and the item
    // can be given a date later from the plan if it turns out to be due beyond it.
    val due = Dates.payWeekStart(today, state.settings.payoutDay).plusDays(6)
    val account = paidFrom
    val tooBig = account != null && cents != null && cents > state.balance(account)
    val valid = cents != null && cents > 0L && what.isNotBlank() && !tooBig

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_dialogs_add_an_expense)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "A cost that is not a bill: no payment date and no repeat. It is owed out of " +
                        "this pay week (by ${Dates.short(due)}) and joins what you still have to earn.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                BudgetField(
                    value = what,
                    onValueChange = { what = it.take(60) },
                    label = { Text(stringResource(R.string.ui_dialogs_what_for)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                DraftMoneyField(
                    label = "Amount",
                    value = amountText,
                    onValueChange = { amountText = it },
                )
                Text(
                    "Already paid from",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = account == null,
                        onClick = { paidFrom = null },
                        label = { Text(stringResource(R.string.ui_dialogs_not_yet)) },
                    )
                    state.visibleAccounts().forEach { candidate ->
                        FilterChip(
                            selected = account == candidate,
                            onClick = { paidFrom = candidate },
                            label = { Text(candidate.label) },
                        )
                    }
                }
                Text(
                    if (account == null) {
                        "Counts towards what you still have to earn, spread over the nights before " +
                            "${Dates.short(due)}."
                    } else {
                        "${Money.format(cents ?: 0L)} leaves ${account.label} now, and nothing is " +
                            "added to what you have to earn: it is already paid."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (tooBig) {
                    Text(
                        "${account.label} holds ${Money.format(state.balance(account))}.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    val amount = cents ?: return@TextButton
                    onSubmit(what.trim(), amount, due, account)
                    onDismiss()
                },
            ) { Text(stringResource(R.string.ui_dialogs_add_it)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
    )
}

/**
 * How long tonight runs, asked once when the clock starts. The Settings figure is only the default:
 * the hourly numbers divide what is left by the time this length says is left, so a short night is
 * not read as a long one, and a long one is not cut short at the plan's hour.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StartShiftDialog(
    plannedMinutes: Int,
    scheduledEndAtMillis: Long,
    onDismiss: () -> Unit,
    onStart: (Int?) -> Unit,
) {
    val choices = listOf(240, 300, 360, 480, 600, 720)
    var customMinutes by remember { mutableStateOf<Int?>(null) }
    val label = customMinutes?.let {
        if (it % 60 == 0) "${it / 60}h" else "${it / 60}h ${it % 60}m"
    }
    val stopAt = java.time.Instant.ofEpochMilli(scheduledEndAtMillis)
        .atZone(java.time.ZoneId.systemDefault())
    val scheduledLabel = "${Dates.short(stopAt.toLocalDate())} at ${Dates.clockLabel(stopAt.toLocalTime())}"

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_dialogs_start_shift)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (customMinutes == null) {
                        "This shift will automatically stop at $scheduledLabel, using the end time in Settings."
                    } else {
                        "This shift will stop after $label. This one-time duration will not change the saved end time."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (customMinutes == null) {
                    TextButton(onClick = { customMinutes = plannedMinutes.coerceIn(60, 720) }) {
                        Text(stringResource(R.string.ui_dialogs_use_a_different_duration))
                    }
                } else {
                    TextButton(onClick = { customMinutes = null }) { Text(stringResource(R.string.ui_dialogs_use_scheduled_end)) }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        choices.forEach { option ->
                            FilterChip(
                                selected = customMinutes == option,
                                onClick = { customMinutes = option },
                                label = { Text("${option / 60}h") },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onStart(customMinutes) }) { Text(stringResource(R.string.ui_dialogs_start_the_clock)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
    )
}

/**
 * A ride the passenger paid in cash.
 *
 * Uber does not put this money in the platform balance: the passenger hands it over, and Uber's cut
 * comes out of the balance instead, so it can read negative until card trips pay it back. Both
 * numbers are typed — what the trip earned and what was handed over — and the difference between
 * them is the cut.
 */
@Composable
fun CashRideDialog(
    onDismiss: () -> Unit,
    onSubmit: (cashCents: Long, fareCents: Long, uberCents: Long) -> Unit,
) {
    var cashText by remember { mutableStateOf("") }
    var fareText by remember { mutableStateOf("") }
    var uberText by remember { mutableStateOf("") }
    val cash = cashText.toCentsOrZero()
    val fare = fareText.toCentsOrZero()
    val uber = uberText.toCentsOrZero()
    val tracked = uber != null && uber > 0L
    val tip = if (fare != null && cash != null) (cash - fare).coerceAtLeast(0L) else 0L
    val fee = if (fare != null && uber != null) (fare - uber).coerceAtLeast(0L) else 0L
    val earned = if (tracked) uber + tip else (cash ?: 0L)
    val valid = cash != null && cash > 0L

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_dialogs_cash_ride)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "The passenger pays you in the hand, so the money never reaches your Uber " +
                        "balance. Type what they handed over and this is done: Uber takes its cut out " +
                        "of a later payout rather than out of the balance, so nothing else needs " +
                        "logging for it to balance.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                DraftMoneyField(
                    label = "Cash you were handed",
                    value = cashText,
                    onValueChange = { cashText = it },
                )
                Text(
                    "Uber's side is optional — fill it in only if you want the cut taken out of the " +
                        "balance now instead of at the next payout.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                DraftMoneyField(
                    label = "Uber charged the passenger",
                    value = fareText,
                    onValueChange = { fareText = it },
                )
                DraftMoneyField(
                    label = "Uber says you earned",
                    value = uberText,
                    onValueChange = { uberText = it },
                )
                if (valid) {
                    Text(
                        buildString {
                            append("${Money.format(cash)} to cash")
                            append(" · ${Money.format(earned)} counts as earned")
                            if (tracked) {
                                if (tip > 0L) append(" · tip ${Money.format(tip)}")
                                append(" · ${Money.format(fee)} out of your Uber balance")
                            } else {
                                append(" · Uber's cut stays on the next payout")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    val handed = cash ?: return@TextButton
                    onSubmit(handed, fare ?: 0L, uber ?: 0L)
                    onDismiss()
                },
            ) { Text(stringResource(R.string.ui_dialogs_log_it)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
    )
}

/**
 * One night read as a receipt: every figure that was saved, in the order it happened, so a night can
 * be checked against a platform's own earnings page without opening the edit dialog first. Editing
 * and deleting are here because this is where the driver notices a wrong number.
 */
@Composable
fun NightReceiptDialog(
    shift: Shift,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    /** What a mile of wear costs, from the car settings. 0 hides the line. */
    wearPerMileCents: Long = 0L,
) {
    val date = Dates.parse(shift.date)
    val left = shift.earningsCents - shift.expensesCents
    // Fuel is already in the costs above, so only the wear is added here: the part of the car the
    // pump never shows.
    val wear = shift.milesTenths.toLong() * wearPerMileCents / 10L
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(date?.let { "Night of ${Dates.short(it)}" } ?: "Night of ${shift.date}")
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                // Only the apps that put something on this night. An app with no money on it is
                // not a line here, and one switched off since is still shown while its money is.
                shift.gigAccountsOn
                    .filter { shift.earningsFor(it) > 0L || shift.tipsFor(it) > 0L }
                    .ifEmpty { listOf(Account.UBER, Account.LYFT) }
                    .forEach { platform ->
                        KeyValueRow(
                            "${platform.label} fares",
                            Money.format(shift.earningsFor(platform)),
                        )
                        if (shift.tipsFor(platform) > 0L) {
                            KeyValueRow(
                                "${platform.label} tips",
                                Money.format(shift.tipsFor(platform)),
                            )
                        }
                    }
                if (shift.cashTipsCents > 0L) {
                    KeyValueRow("Cash tips", Money.format(shift.cashTipsCents))
                }
                // A cash ride is shown where its earnings are, with the two other figures beside
                // it: how much was handed over, what Uber took out of the balance, and the tip that
                // the cut never touches.
                shift.cashRides.forEach { ride ->
                    KeyValueRow(
                        buildString {
                            append("Cash ride · ${Money.format(ride.cashCents)} in the hand")
                            if (ride.cashOnly) {
                                append(" · Uber's cut on the payout")
                            } else {
                                if (ride.tipCents > 0L) append(" · tip ${Money.format(ride.tipCents)}")
                                append(" · Uber took ${Money.format(ride.feeCents)}")
                            }
                        },
                        Money.format(ride.earnedCents),
                    )
                }
                if (shift.adjustmentCents != 0L) {
                    KeyValueRow(
                        if (shift.adjustmentNote.isBlank()) "Adjustment"
                        else "Adjustment · ${shift.adjustmentNote}",
                        Money.signed(shift.adjustmentCents),
                    )
                }
                Spacer(Modifier.height(6.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                Spacer(Modifier.height(6.dp))
                KeyValueRow("Earned", Money.format(shift.earningsCents))
                if (shift.gasCents > 0L) {
                    KeyValueRow("Gas · ${shift.gasAccount.label}", "−${Money.format(shift.gasCents)}")
                }
                if (shift.foodCents > 0L) {
                    shift.foodCharges.forEach { (account, cents) ->
                        KeyValueRow("Food · ${account.label}", "−${Money.format(cents)}")
                    }
                }
                shift.otherDetail.forEach { cost ->
                    KeyValueRow(
                        "${cost.label} · ${(cost.account ?: shift.otherAccount).label}",
                        "−${Money.format(cost.cents)}",
                    )
                }
                KeyValueRow(
                    "Left after costs",
                    Money.format(left),
                    if (left < 0L) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
                if (wear > 0L && shift.milesTenths > 0) {
                    KeyValueRow(
                        "Car wear · ${Coach.tenthsToMiles(shift.milesTenths)} mi",
                        "−${Money.format(wear)}",
                    )
                    KeyValueRow(
                        "After the car",
                        Money.format(left - wear),
                        if (left - wear < 0L) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.primary,
                    )
                }
                if (shift.minutes > 0) {
                    Spacer(Modifier.height(6.dp))
                    KeyValueRow("On the clock", ShiftClock.short(shift.minutes.toLong()))
                    shift.windowLabel?.let { KeyValueRow("Window", it) }
                    KeyValueRow("Paid per hour", "${Money.format(shift.perHourCents)}/hr")
                }
                if (shift.fares.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text("Fares", style = MaterialTheme.typography.labelLarge)
                    shift.fares.sortedBy { it.atMinute }.forEach { fare ->
                        KeyValueRow(
                            label = (fare.time?.let { Dates.clockLabel(it) } ?: "No time") +
                                " · ${fare.platform.label}" +
                                (if (fare.tipCents > 0L) {
                                    " (incl. ${Money.format(fare.tipCents)} ${if (fare.tipInCash) "cash tip" else "tip"})"
                                } else {
                                    ""
                                }),
                            value = Money.format(fare.totalCents),
                        )
                    }
                }
                if (shift.milesTenths > 0) {
                    KeyValueRow("Miles driven", "${Coach.tenthsToMiles(shift.milesTenths)} mi")
                }
                if (shift.note.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        shift.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onEdit) { Text(stringResource(R.string.ui_balancesscreen_edit)) } },
        dismissButton = {
            Row {
                TextButton(onClick = onDelete) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_dialogs_close)) }
            }
        },
    )
}

/** Everything the car dialog saves, as one value rather than seven positional arguments. */
data class VehicleEdit(
    val electric: Boolean,
    val kwhRateCents: Long,
    val milesPerKwhTenths: Int,
    val rentalMilesTenths: Int,
    val rentalOverageCents: Long,
    val carYearlyCents: Long,
    val carYearlyMilesTenths: Int,
)

/**
 * The car's own costs. An electric car is priced from the charger — the rate and the car's miles per
 * kWh are both known numbers, so the per-mile figure is exact — while a rental week carries included
 * miles and a price for every mile beyond them. The year of upkeep beyond fuel is what makes the
 * per-mile figure the whole car rather than just the tank.
 */
@Composable
fun VehicleDialog(
    state: AppState,
    onDismiss: () -> Unit,
    onSubmit: (VehicleEdit) -> Unit,
) {
    var electric by remember { mutableStateOf(state.settings.electricVehicle) }
    var rateText by remember {
        mutableStateOf(
            state.settings.kwhRateCents.takeIf { it > 0L }?.let { Money.plain(it) } ?: "",
        )
    }
    var efficiencyText by remember {
        mutableStateOf(Coach.tenthsToMiles(state.settings.milesPerKwhTenths))
    }
    var allowanceText by remember {
        mutableStateOf(
            state.settings.rentalMilesTenths.takeIf { it > 0 }
                ?.let { Coach.tenthsToMiles(it) } ?: "",
        )
    }
    var overageText by remember {
        mutableStateOf(
            state.settings.rentalOverageCents.takeIf { it > 0L }?.let { Money.plain(it) } ?: "",
        )
    }
    // A year of upkeep is priced over a year of miles, so the miles input has to accept five figures
    // where the trip-mileage parser only takes a single trip.
    var yearlyCostText by remember {
        mutableStateOf(
            state.settings.carYearlyCents.takeIf { it > 0L }?.let { Money.plain(it) } ?: "",
        )
    }
    var yearlyMilesText by remember {
        mutableStateOf(
            state.settings.carYearlyMilesTenths.takeIf { it > 0 }
                ?.let { Fuel.odometerText(it) } ?: "",
        )
    }

    val rate = rateText.toCentsOrZero()
    val efficiency = Coach.parseMilesToTenths(efficiencyText) ?: 0
    val allowance = if (allowanceText.isBlank()) 0 else Coach.parseMilesToTenths(allowanceText)
    val overage = overageText.toCentsOrZero()
    val yearlyCost = yearlyCostText.toCentsOrZero()
    val yearlyMiles = if (yearlyMilesText.isBlank()) 0 else Fuel.parseOdometer(yearlyMilesText)
    val wear = if (yearlyCost != null && yearlyMiles != null && yearlyMiles > 0) {
        com.steven.nightlybudget.domain.Vehicle.wearPerMileCents(yearlyCost, yearlyMiles)
    } else {
        0L
    }
    val valid = rate != null && overage != null && allowance != null &&
        yearlyCost != null && yearlyMiles != null &&
        (!electric || efficiency > 0)
    val perMile = if (electric && rate != null && efficiency > 0) {
        com.steven.nightlybudget.domain.Vehicle.electricPerMileCents(rate, efficiency)
    } else {
        0L
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_dialogs_what_the_car_costs)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Electric car", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Price a mile from the charger instead of the pump.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(checked = electric, onCheckedChange = { electric = it })
                }
                if (electric) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DraftMoneyField(
                            label = "Per kWh",
                            value = rateText,
                            onValueChange = { rateText = it },
                            modifier = Modifier.weight(1f),
                        )
                        BudgetField(
                            value = efficiencyText,
                            onValueChange = { efficiencyText = it },
                            label = { Text(stringResource(R.string.ui_dialogs_miles_kwh)) },
                            singleLine = true,
                            isError = efficiencyText.isNotBlank() && efficiency <= 0,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Text(
                        text = if (perMile > 0L) {
                            "That is ${Money.format(perMile)} a mile of energy. Fuel money is still " +
                                "logged from the pump or the charger on the Money tab."
                        } else {
                            "Enter the rate and the car's efficiency to price a mile."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (perMile > 0L) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                Spacer(Modifier.height(2.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                Text("Beyond fuel", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DraftMoneyField(
                        label = "Upkeep a year",
                        value = yearlyCostText,
                        onValueChange = { yearlyCostText = it },
                        modifier = Modifier.weight(1f),
                    )
                    BudgetField(
                        value = yearlyMilesText,
                        onValueChange = { yearlyMilesText = it },
                        label = { Text(stringResource(R.string.ui_dialogs_miles_a_year)) },
                        suffix = { Text(stringResource(R.string.ui_dialogs_mi)) },
                        singleLine = true,
                        isError = yearlyMilesText.isNotBlank() && yearlyMiles == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    text = if (wear > 0L) {
                        "That is ${Money.format(wear)} a mile of wear — maintenance, tyres, insurance, " +
                            "washes. It is added to fuel, so a night is priced for the whole car."
                    } else {
                        "Optional. A year of maintenance, tyres and insurance over the miles it covers " +
                            "prices a mile of wear on top of fuel."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (wear > 0L) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                Spacer(Modifier.height(2.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                Text("Rental miles", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BudgetField(
                        value = allowanceText,
                        onValueChange = { allowanceText = it },
                        label = { Text(stringResource(R.string.ui_dialogs_included_week)) },
                        suffix = { Text(stringResource(R.string.ui_dialogs_mi)) },
                        singleLine = true,
                        isError = allowanceText.isNotBlank() && allowance == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    DraftMoneyField(
                        label = "Per extra mile",
                        value = overageText,
                        onValueChange = { overageText = it },
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    "Leave the allowance blank when the car is not a rental. It is measured over the " +
                        "same pay week the rest of the app uses.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    onSubmit(
                        VehicleEdit(
                            electric = electric,
                            kwhRateCents = rate ?: 0L,
                            milesPerKwhTenths = if (electric) {
                                efficiency
                            } else {
                                state.settings.milesPerKwhTenths
                            },
                            rentalMilesTenths = allowance ?: 0,
                            rentalOverageCents = overage ?: 0L,
                            carYearlyCents = yearlyCost ?: 0L,
                            carYearlyMilesTenths = yearlyMiles ?: 0,
                        ),
                    )
                },
            ) { Text(stringResource(R.string.ui_dialogs_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
    )
}

/**
 * A goal: what the driver is building toward, and by when. It never becomes a bill — no late state,
 * no share of the nightly target — because it is the one figure in the app that is a want rather
 * than something owed. Progress is read from the nights since it started, not typed in by hand.
 */
@Composable
fun GoalDialog(
    initial: Goal?,
    today: LocalDate,
    onDismiss: () -> Unit,
    onSubmit: (Goal) -> Unit,
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var amountText by remember {
        mutableStateOf(
            initial?.targetCents?.takeIf { it > 0L }?.let { Money.plain(it) } ?: "",
        )
    }
    var date by remember { mutableStateOf(initial?.due) }
    var countInTarget by remember { mutableStateOf(initial?.countInTarget ?: false) }
    val amount = Money.parseToCents(amountText)
    val valid = name.isNotBlank() && amount != null && amount > 0L

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "New goal" else "Edit goal") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    "Something you are building toward. Progress is what the nights since you started " +
                        "kept after gas, food and the night's own costs — nothing is reserved from " +
                        "your balances.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                BudgetField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.ui_dialogs_what_for)) },
                    placeholder = { Text(stringResource(R.string.ui_dialogs_transmission_deposit_a_week_off)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                DraftMoneyField(
                    label = "Amount",
                    value = amountText,
                    onValueChange = { amountText = it },
                )
                DatePickerRow(
                    label = "Reach it by",
                    date = date,
                    onDateSelected = { date = it },
                    supporting = "Optional. The date turns progress into nights left rather than a feeling.",
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Count it in the nightly number", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            if (date == null) {
                                "Give it a date and the rest is spread over the nights before it."
                            } else {
                                "Adds the rest of this goal to tonight's target, like a bill that " +
                                    "can never be late."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = countInTarget && date != null,
                        enabled = date != null,
                        onCheckedChange = { countInTarget = it },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    onSubmit(
                        Goal(
                            id = initial?.id ?: UUID.randomUUID().toString(),
                            name = name.trim(),
                            targetCents = amount ?: 0L,
                            byDate = date?.let { Dates.key(it) },
                            startedOn = initial?.startedOn ?: Dates.key(today),
                            countInTarget = countInTarget && date != null,
                            closedOn = initial?.closedOn,
                        ),
                    )
                },
            ) { Text(stringResource(R.string.ui_dialogs_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
    )
}
