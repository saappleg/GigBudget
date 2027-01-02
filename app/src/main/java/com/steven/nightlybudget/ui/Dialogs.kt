package com.steven.nightlybudget.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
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
import androidx.compose.runtime.rememberCoroutineScope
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
import com.steven.nightlybudget.domain.OdometerScanner
import com.steven.nightlybudget.domain.Offer
import com.steven.nightlybudget.domain.PaySuggest
import com.steven.nightlybudget.domain.Policy
import com.steven.nightlybudget.domain.Recurrence
import com.steven.nightlybudget.domain.Shift
import com.steven.nightlybudget.domain.ShiftClock
import com.steven.nightlybudget.data.ScreenshotTextReader
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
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
        text = { Text(body, modifier = Modifier.scrollDialogContent()) },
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
        earnedCents <= 0L -> stringResource(R.string.ui_dialogs_nothing_typed_yet)
        appsPaid > 1 -> stringResource(
            R.string.ui_dialogs_amount_across_apps,
            Money.format(earnedCents),
            appsPaid,
        )
        else -> Money.format(earnedCents)
    }
    val earnedError = quickDraftIncomplete || earnings.values.any { it == null } || tips.values.any { it == null } ||
        cashTip == null || adjustment == null || adjustmentTooBig
    val spentCents = (gas ?: 0L) + (food ?: 0L) + other
    val spentSummary = if (spentCents <= 0L) {
        stringResource(R.string.ui_dialogs_nothing_spent)
    } else {
        stringResource(R.string.ui_dialogs_amount_spent, Money.format(spentCents))
    }
    val spentError = gasTooBig || gasOnFillUpNight || foodTooBig || otherTooBig ||
        gas == null || food == null
    val nightSummary = milesToSave?.let {
        stringResource(R.string.ui_dialogs_miles_value, Coach.tenthsToMiles(it))
    } ?: stringResource(R.string.ui_dialogs_miles_not_entered)
    val nightError = (milesText.isNotBlank() && miles == null) || derived?.problem != null
    val ranSummary = if (hoursText.isBlank()) {
        stringResource(R.string.ui_dialogs_not_entered)
    } else {
        stringResource(R.string.ui_dialogs_hours_value, hoursText.trim())
    }
    val ranError = hoursText.isNotBlank() && hours == null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (initial == null) stringResource(R.string.ui_dialogs_log_a_shift)
                else stringResource(R.string.ui_dialogs_edit_shift),
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (draft != null && !editing) {
                    Text(
                        text = stringResource(R.string.ui_dialogs_filled_from_screenshot),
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
                            stringResource(
                                R.string.ui_dialogs_split_closeout_note,
                                Dates.withYear(date),
                            )
                        } else {
                            stringResource(R.string.ui_dialogs_kept_closeout_date, Dates.withYear(date))
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    DatePickerRow(
                        label = stringResource(R.string.ui_dialogs_shift_date),
                        date = date,
                        onDateSelected = { date = it },
                        supporting = stringResource(R.string.ui_dialogs_shift_date_supporting),
                    )
                }
                FormSection(
                    title = stringResource(R.string.ui_dialogs_what_you_earned),
                    summary = earnedSummary,
                    note = stringResource(R.string.ui_dialogs_what_you_earned_note),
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
                                    stringResource(R.string.ui_dialogs_account_earnings, account.label),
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
                            title = stringResource(R.string.ui_dialogs_other_gig_apps),
                            summary = additional.joinToString { it.label },
                            initiallyExpanded = false,
                            error = quickDraftIncomplete || additional.any { earnings[it] == null },
                        ) {
                            additional.chunked(2).forEach { pair ->
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    pair.forEach { account ->
                                        DraftMoneyField(
                                            stringResource(R.string.ui_dialogs_account_earnings, account.label),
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
                            text = stringResource(R.string.ui_dialogs_tips),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { showTips = !showTips }) {
                            Text(
                                if (showTips) stringResource(R.string.ui_dialogs_hide_tips)
                                else stringResource(R.string.ui_dialogs_add_tips),
                            )
                        }
                    }
                    if (showTips) {
                        platforms.chunked(2).forEach { pair ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                pair.forEach { account ->
                                    DraftMoneyField(
                                        stringResource(R.string.ui_dialogs_account_tips, account.label),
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
                        title = stringResource(R.string.ui_dialogs_cash_tips_and_adjustments),
                        summary = if ((cashTip ?: 0L) == 0L && (adjustment ?: 0L) == 0L) {
                            stringResource(R.string.ui_dialogs_none)
                        } else {
                            stringResource(
                                R.string.ui_dialogs_cash_tips_summary,
                                Money.format(cashTip ?: 0L),
                                Money.format(adjustment ?: 0L),
                            )
                        },
                        initiallyExpanded = (cashTip ?: 0L) != 0L || (adjustment ?: 0L) != 0L,
                        error = cashTip == null || adjustment == null || adjustmentTooBig,
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DraftMoneyField(
                                label = stringResource(R.string.ui_dialogs_cash_tips),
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
                                            adjustmentTooBig -> stringResource(
                                                R.string.ui_dialogs_more_than_bank_holds,
                                                Money.format(available(Account.BANK)),
                                            )
                                            else -> stringResource(R.string.ui_dialogs_platform_correction_hint)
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
                    title = stringResource(R.string.ui_dialogs_what_you_spent),
                    summary = spentSummary,
                    note = stringResource(R.string.ui_dialogs_what_you_spent_note),
                    error = spentError,
                    initiallyExpanded = false,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DraftMoneyField(
                            stringResource(R.string.ui_dialogs_gas_spent),
                            gasText,
                            { gasText = it },
                            Modifier.weight(1f),
                        )
                        DraftMoneyField(
                            stringResource(R.string.ui_dialogs_food_spent),
                            foodText,
                            { foodText = it },
                            Modifier.weight(1f),
                        )
                    }
                    Column(Modifier.fillMaxWidth()) {
                        Text(
                            stringResource(R.string.ui_dialogs_tolls_parking),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        if (costs.isEmpty()) {
                            Text(
                                stringResource(R.string.ui_dialogs_tolls_parking_note),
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
                                label = stringResource(R.string.ui_payoutimportdialog_amount),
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
                                stringResource(R.string.ui_dialogs_other_costs_summary, Money.format(other)),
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
                        label = stringResource(
                            R.string.ui_dialogs_gas_paid_from,
                            Money.format(available(gasAccount)),
                        ),
                        accounts = state.visibleAccounts(),
                    )
                    AccountChips(
                        selected = foodAccount,
                        onSelect = { foodAccount = it },
                        label = stringResource(
                            R.string.ui_dialogs_food_paid_from,
                            Money.format(available(foodAccount)),
                        ),
                        accounts = state.visibleAccounts(),
                    )
                    AccountChips(
                        selected = otherAccount,
                        onSelect = { otherAccount = it },
                        label = stringResource(
                            R.string.ui_dialogs_tolls_paid_from,
                            Money.format(available(otherAccount)),
                        ),
                        accounts = state.visibleAccounts(),
                    )
                    if (gasTooBig) {
                        Text(
                            stringResource(R.string.ui_dialogs_not_enough_gas, gasAccount.label),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (gasOnFillUpNight) {
                        Text(
                            stringResource(R.string.ui_dialogs_fillup_gas_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (foodTooBig) {
                        Text(
                            stringResource(R.string.ui_dialogs_not_enough_food, foodAccount.label),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (otherTooBig) {
                        Text(
                            stringResource(R.string.ui_dialogs_not_enough_tolls, otherAccount.label),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                FormSection(
                    title = stringResource(R.string.ui_dialogs_the_night),
                    summary = nightSummary,
                    initiallyExpanded = false,
                    note = stringResource(R.string.ui_dialogs_the_night_note),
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
                                    if (derived?.measured == true) {
                                        stringResource(
                                            R.string.ui_closeoutdialog_measured_from_the_odometer_below,
                                        )
                                    } else {
                                        stringResource(R.string.ui_dialogs_optional_business_mileage)
                                    },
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
                                    measured != null && from != null -> stringResource(
                                        R.string.ui_dialogs_mi_since,
                                        Coach.tenthsToMiles(measured.tenths),
                                        Dates.short(from.date),
                                    )
                                    else -> Odometer.hint(state, date)
                                        ?: stringResource(R.string.ui_dialogs_optional_no_earlier_reading)
                                },
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                FormSection(
                    title = stringResource(R.string.ui_dialogs_how_long_it_ran),
                    summary = (start?.let { Dates.clockLabel(it) }
                        ?: stringResource(R.string.ui_dialogs_start_not_recorded)) + " · " + ranSummary,
                    initiallyExpanded = false,
                    error = ranError,
                ) {
                    val started = start
                    if (splitCloseOut) {
                        val endedAt = state.lastShiftEndedAtMillis.takeIf { it > 0L }
                            ?.let { java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()) }
                        val startedLabel = started?.let(Dates::clockLabel)
                            ?: stringResource(R.string.ui_dialogs_not_recorded_lower)
                        Text(
                            if (endedAt != null) {
                                stringResource(
                                    R.string.ui_dialogs_started_stopped,
                                    startedLabel,
                                    Dates.short(endedAt.toLocalDate()),
                                    Dates.clockLabel(endedAt.toLocalTime()),
                                )
                            } else {
                                stringResource(R.string.ui_dialogs_started_value, startedLabel)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        FieldButton(
                            label = stringResource(R.string.ui_dialogs_started),
                            value = started?.let { Dates.clockLabel(it) }
                                ?: stringResource(R.string.ui_dialogs_not_recorded),
                            onClick = { startPicker = true },
                            onClear = if (started != null) ({ start = null }) else null,
                        )
                    }
                    if (started != null && hours != null && hours > 0) {
                        Text(
                            stringResource(
                                R.string.ui_dialogs_runs_about,
                                Dates.clockLabel(started),
                                Dates.clockLabel(started.plusMinutes(hours.toLong())),
                            ),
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
                                Text(
                                    if (splitCloseOut) {
                                        stringResource(R.string.ui_dialogs_hours_split_note)
                                    } else {
                                        stringResource(R.string.ui_dialogs_hours_optional_note)
                                    },
                                )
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
                Column(
                    modifier = Modifier.scrollDialogContent(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    TimePicker(state = picker)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.ui_dialogs_start_picker_note),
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
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var scanningOdometer by remember { mutableStateOf(false) }
    var odometerPhotoMessage by remember { mutableStateOf<String?>(null) }
    val odometerPhotoUnreadable = stringResource(R.string.ui_dialogs_odometer_photo_unreadable)
    val odometerPhotoNoReading = stringResource(R.string.ui_dialogs_odometer_photo_no_reading)
    val odometerPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            scanningOdometer = true
            odometerPhotoMessage = null
            val text = ScreenshotTextReader.read(context, uri)
            scanningOdometer = false
            if (text.isNullOrBlank()) {
                odometerPhotoMessage = odometerPhotoUnreadable
                return@launch
            }
            val tenths = OdometerScanner.tenths(text)
            if (tenths == null) {
                odometerPhotoMessage = odometerPhotoNoReading
                return@launch
            }
            odometerText = Fuel.odometerText(tenths)
        }
    }

    val odometer = Fuel.parseOdometer(odometerText)
    val gallons = Fuel.parseGallons(gallonsText)
    val cost = costText.toCentsOrZero()
    val available = state.availableIn(account)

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
                        stringResource(R.string.ui_dialogs_fillup_photo_note)
                    } else {
                        stringResource(R.string.ui_dialogs_fillup_cost_note)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (draft != null && !draft.isEmpty) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                DatePickerRow(
                    label = stringResource(R.string.ui_dialogs_fillup_date),
                    date = date,
                    onDateSelected = { date = it },
                    supporting = stringResource(R.string.ui_dialogs_fillup_date_supporting),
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
                        stringResource(
                            R.string.ui_dialogs_odometer_last_read,
                            Fuel.odometerText(lastOdometer),
                        )
                    } else {
                        stringResource(R.string.ui_dialogs_odometer_optional_gallons)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(
                    onClick = {
                        odometerPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    },
                    enabled = !scanningOdometer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        stringResource(
                            if (scanningOdometer) R.string.ui_dialogs_odometer_photo_reading
                            else R.string.ui_dialogs_odometer_photo_scan,
                        ),
                    )
                }
                Text(
                    stringResource(R.string.ui_dialogs_odometer_photo_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                odometerPhotoMessage?.let { message ->
                    Text(
                        message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                DraftMoneyField(
                    stringResource(R.string.ui_dialogs_total_cost),
                    costText,
                    { costText = it },
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.ui_dialogs_filled_to_full),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            stringResource(R.string.ui_dialogs_filled_to_full_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = fullTank, onCheckedChange = { fullTank = it })
                }
                AccountChips(
                    selected = account,
                    onSelect = { account = it },
                    label = stringResource(
                        R.string.ui_dialogs_paid_from,
                        Money.format(available),
                    ),
                    accounts = state.visibleAccounts(),
                )
                if (costTooBig) {
                    Text(
                        stringResource(R.string.ui_dialogs_not_enough_fillup, account.label),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (preview != null) {
                    Text(
                        text = stringResource(
                            R.string.ui_dialogs_gal_at,
                            Fuel.gallonsText(preview.gallonsThousandths),
                            Money.format(preview.pricePerGallonCents),
                        ),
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
                        date == null -> stringResource(R.string.ui_dialogs_due_not_set)
                        time == null -> stringResource(
                            R.string.ui_dialogs_due_any_time,
                            Dates.withYear(date),
                        )
                        else -> stringResource(
                            R.string.ui_dialogs_due_at,
                            Dates.withYear(date),
                            Dates.clockLabel(time),
                        )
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
        title = { Text(stringResource(R.string.ui_dialogs_due_time_title, Dates.short(date))) },
        text = {
            Column(
                modifier = Modifier.scrollDialogContent(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                TimePicker(state = picker)
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.ui_dialogs_due_time_note),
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
private enum class Stops(@StringRes val labelRes: Int) {
    NEVER(R.string.ui_dialogs_stops_never),
    COUNT(R.string.ui_dialogs_stops_count),
    DATE(R.string.ui_dialogs_stops_date),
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
    val templateLabel = stringResource(R.string.ui_dialogs_template_label)
    val templates = listOf(
        stringResource(R.string.ui_dialogs_template_car_insurance) to Recurrence.MONTHLY,
        stringResource(R.string.ui_dialogs_template_phone) to Recurrence.MONTHLY,
        stringResource(R.string.ui_dialogs_template_car_payment) to Recurrence.MONTHLY,
        stringResource(R.string.ui_dialogs_template_rent) to Recurrence.MONTHLY,
    )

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
        title = {
            Text(
                if (initial == null) stringResource(R.string.ui_dialogs_new_bill_goal)
                else stringResource(R.string.ui_dialogs_edit_bill_goal),
            )
        },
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
                if (initial == null) {
                    Column {
                        Text(
                            templateLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            templates.forEach { (label, repeat) ->
                                FilterChip(
                                    selected = name == label,
                                    onClick = {
                                        name = label
                                        recurrence = repeat
                                    },
                                    label = { Text(label) },
                                )
                            }
                        }
                    }
                }
                DraftMoneyField(
                    stringResource(R.string.ui_payoutimportdialog_amount),
                    amountText,
                    { amountText = it },
                )
                Column {
                    Text(
                        stringResource(R.string.ui_dialogs_repeat),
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
                            stringResource(R.string.ui_dialogs_stops),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Stops.entries.forEach { option ->
                                FilterChip(
                                    selected = stopMode == option,
                                    onClick = { stopMode = option },
                                    label = { Text(stringResource(option.labelRes)) },
                                )
                            }
                        }
                    }
                    when (stopMode) {
                        Stops.NEVER -> Text(
                            text = stringResource(R.string.ui_dialogs_stops_never_note),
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
                                        stringResource(
                                            R.string.ui_dialogs_already_paid_count,
                                            paidSoFar,
                                        )
                                    } else {
                                        stringResource(R.string.ui_dialogs_payment_count_hint)
                                    },
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Stops.DATE -> DatePickerRow(
                            label = stringResource(R.string.ui_dialogs_last_payment),
                            date = repeatUntil,
                            onDateSelected = { repeatUntil = it },
                            allowClear = true,
                            onClear = { repeatUntil = null },
                            supporting = stringResource(R.string.ui_dialogs_last_payment_supporting),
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
                    supporting = stringResource(R.string.ui_dialogs_due_pick_note),
                )
                Column {
                    Text(
                        stringResource(R.string.ui_dialogs_paid_from_label),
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
                        text = stringResource(R.string.ui_dialogs_paid_from_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.ui_dialogs_count_from_tonight),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = stringResource(R.string.ui_dialogs_count_from_tonight_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(checked = countNow, onCheckedChange = { countNow = it })
                }
                DraftMoneyField(
                    label = stringResource(R.string.ui_dialogs_this_payment_only),
                    value = onceAmountText,
                    onValueChange = { onceAmountText = it },
                    supporting = stringResource(R.string.ui_dialogs_this_payment_only_note),
                )
                DatePickerRow(
                    label = stringResource(R.string.ui_dialogs_earn_on_one_night),
                    date = pinned,
                    onDateSelected = { pinned = it },
                    allowClear = true,
                    onClear = { pinned = null },
                    supporting = stringResource(R.string.ui_dialogs_earn_on_one_night_note),
                )
                Column {
                    Text(
                        stringResource(R.string.ui_dialogs_grace_period),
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
                                            0 -> stringResource(R.string.ui_dialogs_none)
                                            1 -> stringResource(R.string.ui_dialogs_grace_one_day)
                                            else -> stringResource(R.string.ui_dialogs_grace_days, days)
                                        },
                                    )
                                },
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.ui_dialogs_grace_note),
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
    val locale = LocalConfiguration.current.locales[0] ?: Locale.ROOT
    val held = item.setAsideCents
    val maxHold = minOf(item.remainingCents, state.unassigned())
    var amountText by remember { mutableStateOf("") }
    val amount = amountText.toCentsOrZero()
    val canHold = amount != null && amount > 0L && amount <= maxHold
    val canRelease = amount != null && amount > 0L && amount <= held
    val holdingLeaves = stringResource(R.string.ui_dialogs_holding_leaves)
    val releasingLeaves = stringResource(R.string.ui_dialogs_releasing_leaves)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_dialogs_money_for, item.name)) },
        text = {
            Column(
                modifier = Modifier.scrollDialogContent(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    stringResource(
                        R.string.ui_dialogs_held_summary,
                        Money.format(held),
                        Money.format(item.amountCents),
                        Money.format(item.remainingCents),
                        Money.format(state.unassigned()),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                DraftMoneyField(
                    label = stringResource(R.string.ui_dialogs_amount_to_move),
                    value = amountText,
                    onValueChange = { amountText = it },
                    supporting = stringResource(
                        R.string.ui_dialogs_reserve_supporting,
                        Money.format(maxHold),
                        Money.format(held),
                    ),
                )
                if (amount != null && amount > 0L) {
                    Text(
                        buildString {
                            if (canHold) {
                                append(
                                    String.format(
                                        locale,
                                        holdingLeaves,
                                        Money.format(held + amount),
                                        Money.format(state.unassigned() - amount),
                                    ),
                                )
                            }
                            if (canHold && canRelease) append(" · ")
                            if (canRelease) {
                                append(
                                    String.format(
                                        locale,
                                        releasingLeaves,
                                        Money.format(held - amount),
                                        Money.format(state.unassigned() + amount),
                                    ),
                                )
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (held > 0L) {
                    TextButton(onClick = { onRelease(held) }) {
                        Text(stringResource(R.string.ui_dialogs_release_all, Money.format(held)))
                    }
                }
                Text(
                    stringResource(R.string.ui_dialogs_hold_release_note),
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
    val overBalance = parsed.any { (account, value) -> value != null && value > state.availableIn(account) }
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
            val take = minOf(need, state.availableIn(account))
            if (take > 0L) values[account] = take
            need -= take
        }
        fill(values)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_dialogs_pay_item, item.name)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    when {
                        item.partPaid -> stringResource(
                            R.string.ui_dialogs_pay_partial_summary,
                            Money.format(item.paidTowardCents),
                            Money.format(item.currentAmountCents),
                            Money.format(amountDue),
                        )
                        state.settings.setAsideEnabled -> stringResource(
                            R.string.ui_dialogs_pay_due_set_aside,
                            Money.format(amountDue),
                            Money.format(item.setAsideCents),
                        )
                        else -> stringResource(R.string.ui_dialogs_pay_due, Money.format(amountDue))
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    stringResource(R.string.ui_dialogs_pay_split_intro, Money.format(amountDue)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // Most bills come out of one account, so that is one tap instead of four typos.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    accounts.forEach { account ->
                        val balance = state.availableIn(account)
                        FilterChip(
                            selected = parsed[account] == amountDue && allocated == amountDue,
                            enabled = balance >= amountDue,
                            onClick = {
                                drafts = accounts.associateWith { candidate ->
                                    if (candidate == account) Money.plain(amountDue) else ""
                                }
                            },
                            label = {
                                Text(stringResource(R.string.ui_dialogs_from_account, account.displayLabel))
                            },
                        )
                    }
                }
                accounts.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { account ->
                            DraftMoneyField(
                                label = stringResource(
                                    R.string.ui_dialogs_account_balance_label,
                                    account.label,
                                    Money.format(state.availableIn(account)),
                                ),
                                value = drafts[account].orEmpty(),
                                onValueChange = { drafts = drafts + (account to it) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                Text(
                    text = stringResource(
                        R.string.ui_dialogs_allocated,
                        Money.format(allocated),
                        Money.format(amountDue),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (allocated == amountDue) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                if (allocated in 1 until amountDue) {
                    Text(
                        text = stringResource(
                            R.string.ui_dialogs_part_payment_left,
                            Money.format(amountDue - allocated),
                            item.name,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (allocated > amountDue) {
                    Text(
                        text = stringResource(
                            R.string.ui_dialogs_more_than_owed,
                            Money.format(allocated - amountDue),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (suggestion.hasSuggestion) {
                    Text(
                        text = stringResource(R.string.ui_dialogs_suggested, suggestion.summary),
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
                        stringResource(R.string.ui_dialogs_over_balance),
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
                        stringResource(R.string.ui_dialogs_pay_amount, Money.format(allocated))
                    } else {
                        stringResource(R.string.ui_dialogs_mark_paid)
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
        title = {
            Text(
                if (initial == null) stringResource(R.string.ui_coachscreen_log_an_offer)
                else stringResource(R.string.ui_dialogs_edit_offer),
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (draft != null && initial == null) {
                    Text(
                        text = draftNote ?: stringResource(R.string.ui_dialogs_offer_screenshot_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                DatePickerRow(
                    label = stringResource(R.string.ui_dialogs_offer_night),
                    date = date,
                    onDateSelected = { date = it },
                    supporting = stringResource(R.string.ui_dialogs_offer_night_supporting),
                )
                Column {
                    Text(
                        stringResource(R.string.ui_dialogs_platform),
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
                            stringResource(R.string.ui_dialogs_no_gig_app_on),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DraftMoneyField(
                        label = stringResource(R.string.ui_coachscreen_payout),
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
                        stringResource(R.string.ui_dialogs_pickup_too_long),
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
                    stringResource(R.string.ui_dialogs_return_leg_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column {
                    Text(
                        stringResource(R.string.ui_dialogs_what_you_did),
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
                    text = stringResource(
                        R.string.ui_dialogs_floor_line,
                        Money.format(policy.minPerMileCents),
                        Money.format(policy.minPerHourCents),
                        policy.maxPickupMinutes,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (preview != null) {
                    val clears = Backhaul.clears(policy, preview)
                    Text(
                        text = stringResource(
                            if (clears) R.string.ui_dialogs_offer_clears_floor
                            else R.string.ui_dialogs_offer_below_floor,
                            Money.format(preview.perMileCents),
                            Money.format(preview.perHourCents),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (clears) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                    )
                    if (preview.hasReturnLeg) {
                        Text(
                            text = stringResource(
                                R.string.ui_dialogs_offer_with_return,
                                Money.format(preview.realPerMileCents),
                                Money.format(preview.realPerHourCents),
                            ),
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
    val locale = LocalConfiguration.current.locales[0] ?: Locale.ROOT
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
    val offerLine = stringResource(R.string.ui_dialogs_block_offer_line)
    val quotedLine = stringResource(R.string.ui_dialogs_block_quoted_line)
    val actualLine = stringResource(R.string.ui_dialogs_block_actual_line)
    val exactQuote = stringResource(R.string.ui_dialogs_block_exact_quote)
    val lessThanQuote = stringResource(R.string.ui_dialogs_block_less_than_quote)
    val moreThanQuote = stringResource(R.string.ui_dialogs_block_more_than_quote)
    val addActual = stringResource(R.string.ui_dialogs_block_add_actual)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (initial == null) stringResource(R.string.ui_dialogs_log_block)
                else stringResource(R.string.ui_dialogs_edit_block),
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (platforms.isEmpty()) {
                    Text(
                        stringResource(R.string.ui_dialogs_no_delivery_app),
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
                    label = stringResource(R.string.ui_dialogs_block_date),
                    date = blockDate,
                    onDateSelected = { blockDate = it },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DraftMoneyField(
                        label = stringResource(R.string.ui_dialogs_original_offer),
                        value = offerText,
                        onValueChange = { offerText = it },
                        modifier = Modifier.weight(1f),
                    )
                    DraftMoneyField(
                        label = stringResource(R.string.ui_dialogs_youll_make),
                        value = payText,
                        onValueChange = { payText = it },
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    stringResource(R.string.ui_dialogs_block_offer_note),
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
                    stringResource(R.string.ui_dialogs_block_estimate_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (preview != null) {
                    val quoted = preview.quotedPerHourCents
                    val actualRate = preview.actualPerHourCents
                    val text = buildString {
                        if (preview.originalOfferCents > 0L) {
                            append(
                                String.format(
                                    locale,
                                    offerLine,
                                    Money.format(preview.originalOfferCents),
                                    Money.format(preview.payoutCents),
                                    if (preview.raisedCents >= 0L) "+" else "",
                                    Money.format(preview.raisedCents),
                                ),
                            )
                            append(" ")
                        }
                        append(
                            String.format(
                                locale,
                                quotedLine,
                                preview.estimatedMinutes,
                                Money.format(quoted),
                            ),
                        )
                        append(" ")
                        if (preview.completed) {
                            val gap = when {
                                preview.gapPerHourCents == 0L -> exactQuote
                                preview.gapPerHourCents < 0L -> String.format(
                                    locale,
                                    lessThanQuote,
                                    Money.format(-preview.gapPerHourCents),
                                )
                                else -> String.format(
                                    locale,
                                    moreThanQuote,
                                    Money.format(preview.gapPerHourCents),
                                )
                            }
                            append(
                                String.format(
                                    locale,
                                    actualLine,
                                    preview.actualMinutes,
                                    Money.format(actualRate),
                                    gap,
                                ),
                            )
                        } else {
                            append(addActual)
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
            ) {
                Text(
                    if (initial == null) stringResource(R.string.ui_dialogs_save_block)
                    else stringResource(R.string.ui_dialogs_save),
                )
            }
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
    onSubmit: (Account, Long) -> Boolean,
) {
    val locale = LocalConfiguration.current.locales[0] ?: Locale.ROOT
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
    val tipAddedTemplate = stringResource(R.string.ui_dialogs_tip_added)
    val tipsTonightTemplate = stringResource(R.string.ui_dialogs_tips_tonight)
    val tipSegmentTemplate = stringResource(R.string.ui_dialogs_account_tips_amount)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_dialogs_add_a_tip)) },
        text = {
            Column(
                modifier = Modifier.scrollDialogContent(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    stringResource(R.string.ui_dialogs_tips_intro),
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
                        stringResource(R.string.ui_dialogs_no_gig_app_on),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                DraftMoneyField(
                    label = stringResource(R.string.ui_dialogs_tip_amount),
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
                        String.format(
                            locale,
                            tipsTonightTemplate,
                            platforms.joinToString(" · ") { account ->
                                String.format(
                                    locale,
                                    tipSegmentTemplate,
                                    account.label,
                                    Money.format(tonight.sumOf { it.tipsFor(account) }),
                                )
                            },
                        ),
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
                    if (onSubmit(platform, amount)) {
                        lastAdded = String.format(
                            locale,
                            tipAddedTemplate,
                            platform.label,
                            Money.format(amount),
                        )
                        amountText = ""
                    }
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
    onSubmit: (Long, Account) -> Boolean,
) {
    var amountText by remember { mutableStateOf("") }
    var account by remember { mutableStateOf(Account.BANK) }
    val cents = amountText.toCentsOrZero()
    val tonight = Dates.nightDateAt(state.settings)
    val row = state.shifts.firstOrNull { it.date == Dates.key(tonight) }
    val available = state.availableIn(account)
    val tooBig = cents != null && cents > available
    val valid = cents != null && cents > 0L && !tooBig

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_dialogs_log_food)) },
        text = {
            Column(
                modifier = Modifier.scrollDialogContent(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    if (row != null) {
                        stringResource(
                            R.string.ui_dialogs_food_on_night,
                            Dates.short(tonight),
                            Money.format(row.foodCents),
                        )
                    } else {
                        stringResource(R.string.ui_dialogs_nothing_logged_cost, Dates.short(tonight))
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                DraftMoneyField(
                    label = stringResource(R.string.ui_dialogs_food_spent),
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
                        stringResource(R.string.ui_dialogs_account_holds, account.label, Money.format(available)),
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
                    if (onSubmit(amount, account)) onDismiss()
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
    onSubmit: (String, Long, Account) -> Boolean,
) {
    var what by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    var account by remember { mutableStateOf(Account.BANK) }
    val cents = amountText.toCentsOrZero()
    val available = state.availableIn(account)
    val tooBig = cents != null && cents > available
    val valid = cents != null && cents > 0L && what.isNotBlank() && !tooBig
    val tonight = Dates.nightDateAt(state.settings)
    val row = state.shifts.firstOrNull { it.date == Dates.key(tonight) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_balancesscreen_log_a_spend)) },
        text = {
            Column(
                modifier = Modifier.scrollDialogContent(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    stringResource(R.string.ui_dialogs_spend_intro),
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
                                            label = stringResource(R.string.ui_payoutimportdialog_amount),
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
                        stringResource(R.string.ui_dialogs_spend_on_night, Dates.short(tonight))
                    } else {
                        stringResource(R.string.ui_dialogs_nothing_logged_cost, Dates.short(tonight))
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (tooBig) {
                    Text(
                        stringResource(R.string.ui_dialogs_account_holds, account.label, Money.format(available)),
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
                    if (onSubmit(what.trim(), amount, account)) onDismiss()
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
    onSubmit: (String, Long, LocalDate, Account?) -> Boolean,
) {
    var what by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    var paidFrom by remember { mutableStateOf<Account?>(null) }
    val cents = amountText.toCentsOrZero()
    // No payment date to choose: an expense is owed out of the week the driver is in, and the item
    // can be given a date later from the plan if it turns out to be due beyond it.
    val due = Dates.payWeekStart(today, state.settings.payoutDay).plusDays(6)
    val account = paidFrom
    val tooBig = account != null && cents != null && cents > state.availableIn(account)
    val valid = cents != null && cents > 0L && what.isNotBlank() && !tooBig

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_dialogs_add_an_expense)) },
        text = {
            Column(
                modifier = Modifier.scrollDialogContent(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    stringResource(R.string.ui_dialogs_expense_intro, Dates.short(due)),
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
                                            label = stringResource(R.string.ui_payoutimportdialog_amount),
                    value = amountText,
                    onValueChange = { amountText = it },
                )
                Text(
                    stringResource(R.string.ui_dialogs_already_paid_from),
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
                        stringResource(R.string.ui_dialogs_expense_unpaid_note, Dates.short(due))
                    } else {
                        stringResource(
                            R.string.ui_dialogs_expense_paid_note,
                            Money.format(cents ?: 0L),
                            account.label,
                        )
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (tooBig) {
                    Text(
                        stringResource(
                            R.string.ui_dialogs_account_holds,
                            account.label,
                            Money.format(state.availableIn(account)),
                        ),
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
                    if (onSubmit(what.trim(), amount, due, account)) onDismiss()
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
    val scheduledLabel = stringResource(
        R.string.ui_dialogs_date_at_time,
        Dates.short(stopAt.toLocalDate()),
        Dates.clockLabel(stopAt.toLocalTime()),
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_dialogs_start_shift)) },
        text = {
            Column(
                modifier = Modifier.scrollDialogContent(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    if (customMinutes == null) {
                        stringResource(R.string.ui_dialogs_start_auto_stop, scheduledLabel)
                    } else {
                        stringResource(R.string.ui_dialogs_start_custom_stop, label.orEmpty())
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
    onSubmit: (cashCents: Long, fareCents: Long, uberCents: Long) -> Boolean,
) {
    val locale = LocalConfiguration.current.locales[0] ?: Locale.ROOT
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
    val cashToCash = stringResource(R.string.ui_dialogs_cash_to_cash)
    val countsAsEarned = stringResource(R.string.ui_dialogs_counts_as_earned)
    val tipPart = stringResource(R.string.ui_dialogs_tip_dash_amount)
    val uberBalanceCut = stringResource(R.string.ui_dialogs_uber_balance_cut)
    val uberCutStays = stringResource(R.string.ui_dialogs_uber_cut_next_payout)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_dialogs_cash_ride)) },
        text = {
            Column(
                modifier = Modifier.scrollDialogContent(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    stringResource(R.string.ui_dialogs_cash_ride_intro),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                DraftMoneyField(
                    label = stringResource(R.string.ui_dialogs_cash_handed),
                    value = cashText,
                    onValueChange = { cashText = it },
                )
                Text(
                    stringResource(R.string.ui_dialogs_uber_side_optional),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                DraftMoneyField(
                    label = stringResource(R.string.ui_dialogs_uber_charged_passenger),
                    value = fareText,
                    onValueChange = { fareText = it },
                )
                DraftMoneyField(
                    label = stringResource(R.string.ui_dialogs_uber_says_earned),
                    value = uberText,
                    onValueChange = { uberText = it },
                )
                if (valid) {
                    Text(
                        listOfNotNull(
                            String.format(locale, cashToCash, Money.format(cash)),
                            String.format(locale, countsAsEarned, Money.format(earned)),
                            if (tracked) {
                                if (tip > 0L) {
                                    String.format(locale, tipPart, Money.format(tip))
                                } else {
                                    null
                                }
                            } else {
                                uberCutStays
                            },
                            if (tracked) {
                                String.format(locale, uberBalanceCut, Money.format(fee))
                            } else {
                                null
                            },
                        ).joinToString(" · "),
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
                    if (onSubmit(handed, fare ?: 0L, uber ?: 0L)) onDismiss()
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
    val locale = LocalConfiguration.current.locales[0] ?: Locale.ROOT
    val date = Dates.parse(shift.date)
    val left = shift.earningsCents - shift.expensesCents
    // Fuel is already in the costs above, so only the wear is added here: the part of the car the
    // pump never shows.
    val wear = shift.milesTenths.toLong() * wearPerMileCents / 10L
    val cashRideHand = stringResource(R.string.ui_dialogs_cash_ride_hand)
    val uberCutPayout = stringResource(R.string.ui_dialogs_uber_cut_payout)
    val tipDashAmount = stringResource(R.string.ui_dialogs_tip_dash_amount)
    val uberTook = stringResource(R.string.ui_dialogs_uber_took)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    R.string.ui_dialogs_night_of,
                    date?.let { Dates.short(it) } ?: shift.date,
                ),
            )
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
                            stringResource(R.string.ui_dialogs_platform_fares, platform.label),
                            Money.format(shift.earningsFor(platform)),
                        )
                        if (shift.tipsFor(platform) > 0L) {
                            KeyValueRow(
                                stringResource(R.string.ui_dialogs_account_tips, platform.label),
                                Money.format(shift.tipsFor(platform)),
                            )
                        }
                    }
                if (shift.cashTipsCents > 0L) {
                    KeyValueRow(
                        stringResource(R.string.ui_dialogs_cash_tips),
                        Money.format(shift.cashTipsCents),
                    )
                }
                // A cash ride is shown where its earnings are, with the two other figures beside
                // it: how much was handed over, what Uber took out of the balance, and the tip that
                // the cut never touches.
                shift.cashRides.forEach { ride ->
                    KeyValueRow(
                        listOfNotNull(
                            String.format(
                                locale,
                                cashRideHand,
                                Money.format(ride.cashCents),
                            ),
                            if (ride.cashOnly) {
                                uberCutPayout
                            } else if (ride.tipCents > 0L) {
                                String.format(
                                    locale,
                                    tipDashAmount,
                                    Money.format(ride.tipCents),
                                )
                            } else {
                                null
                            },
                            if (ride.cashOnly) {
                                null
                            } else {
                                String.format(locale, uberTook, Money.format(ride.feeCents))
                            },
                        ).joinToString(" · "),
                        Money.format(ride.earnedCents),
                    )
                }
                if (shift.adjustmentCents != 0L) {
                    KeyValueRow(
                        if (shift.adjustmentNote.isBlank()) {
                            stringResource(R.string.ui_dialogs_adjustment_label)
                        } else {
                            stringResource(R.string.ui_dialogs_adjustment_with_note, shift.adjustmentNote)
                        },
                        Money.signed(shift.adjustmentCents),
                    )
                }
                Spacer(Modifier.height(6.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                Spacer(Modifier.height(6.dp))
                KeyValueRow(
                    stringResource(R.string.ui_dialogs_earned),
                    Money.format(shift.earningsCents),
                )
                if (shift.gasCents > 0L) {
                    KeyValueRow(
                        stringResource(R.string.ui_dialogs_gas_account, shift.gasAccount.label),
                        "−${Money.format(shift.gasCents)}",
                    )
                }
                if (shift.foodCents > 0L) {
                    shift.foodCharges.forEach { (account, cents) ->
                        KeyValueRow(
                            stringResource(R.string.ui_dialogs_food_account, account.label),
                            "−${Money.format(cents)}",
                        )
                    }
                }
                shift.otherDetail.forEach { cost ->
                    KeyValueRow(
                        stringResource(
                            R.string.ui_dialogs_label_account,
                            cost.label,
                            (cost.account ?: shift.otherAccount).label,
                        ),
                        "−${Money.format(cost.cents)}",
                    )
                }
                KeyValueRow(
                    stringResource(R.string.ui_dialogs_left_after_costs),
                    Money.format(left),
                    if (left < 0L) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
                if (wear > 0L && shift.milesTenths > 0) {
                    KeyValueRow(
                        stringResource(
                            R.string.ui_dialogs_car_wear,
                            Coach.tenthsToMiles(shift.milesTenths),
                        ),
                        "−${Money.format(wear)}",
                    )
                    KeyValueRow(
                        stringResource(R.string.ui_dialogs_after_car),
                        Money.format(left - wear),
                        if (left - wear < 0L) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.primary,
                    )
                }
                if (shift.minutes > 0) {
                    Spacer(Modifier.height(6.dp))
                    KeyValueRow(
                        stringResource(R.string.ui_dialogs_on_the_clock),
                        ShiftClock.short(shift.minutes.toLong()),
                    )
                    shift.windowLabel?.let {
                        KeyValueRow(stringResource(R.string.ui_dialogs_window), it)
                    }
                    KeyValueRow(
                        stringResource(R.string.ui_dialogs_paid_per_hour),
                        stringResource(
                            R.string.ui_dialogs_per_hour_value,
                            Money.format(shift.perHourCents),
                        ),
                    )
                }
                if (shift.fares.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.ui_dialogs_fares),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    shift.fares.sortedBy { it.atMinute }.forEach { fare ->
                        val timeLabel = fare.time?.let { Dates.clockLabel(it) }
                            ?: stringResource(R.string.ui_dialogs_no_time)
                        val tipKind = if (fare.tipInCash) {
                            stringResource(R.string.ui_dialogs_cash_tip)
                        } else {
                            stringResource(R.string.ui_dialogs_tip_word)
                        }
                        val label = if (fare.tipCents > 0L) {
                            "$timeLabel · ${fare.platform.label} (" +
                                stringResource(
                                    R.string.ui_dialogs_fare_tip_incl,
                                    Money.format(fare.tipCents),
                                    tipKind,
                                ) + ")"
                        } else {
                            "$timeLabel · ${fare.platform.label}"
                        }
                        KeyValueRow(
                            label = label,
                            value = Money.format(fare.totalCents),
                        )
                    }
                }
                if (shift.milesTenths > 0) {
                    KeyValueRow(
                        stringResource(R.string.ui_closeoutdialog_miles_driven),
                        stringResource(
                            R.string.ui_dialogs_miles_value,
                            Coach.tenthsToMiles(shift.milesTenths),
                        ),
                    )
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
                    Text(stringResource(R.string.ui_dialogs_delete), color = MaterialTheme.colorScheme.error)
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
                        Text(
                            stringResource(R.string.ui_dialogs_electric_car),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            stringResource(R.string.ui_dialogs_electric_car_note),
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
                            label = stringResource(R.string.ui_dialogs_per_kwh),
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
                            stringResource(
                                R.string.ui_dialogs_energy_per_mile,
                                Money.format(perMile),
                            )
                        } else {
                            stringResource(R.string.ui_dialogs_energy_per_mile_hint)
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
                Text(
                    stringResource(R.string.ui_dialogs_beyond_fuel),
                    style = MaterialTheme.typography.titleSmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DraftMoneyField(
                        label = stringResource(R.string.ui_dialogs_upkeep_year),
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
                        stringResource(R.string.ui_dialogs_wear_per_mile, Money.format(wear))
                    } else {
                        stringResource(R.string.ui_dialogs_wear_per_mile_hint)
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
                Text(
                    stringResource(R.string.ui_dialogs_rental_miles),
                    style = MaterialTheme.typography.titleSmall,
                )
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
                        label = stringResource(R.string.ui_dialogs_per_extra_mile),
                        value = overageText,
                        onValueChange = { overageText = it },
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    stringResource(R.string.ui_dialogs_rental_note),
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
        title = {
            Text(
                if (initial == null) stringResource(R.string.ui_dialogs_new_goal)
                else stringResource(R.string.ui_dialogs_edit_goal),
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    stringResource(R.string.ui_dialogs_goal_intro),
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
                                            label = stringResource(R.string.ui_payoutimportdialog_amount),
                    value = amountText,
                    onValueChange = { amountText = it },
                )
                DatePickerRow(
                    label = stringResource(R.string.ui_dialogs_reach_it_by),
                    date = date,
                    onDateSelected = { date = it },
                    supporting = stringResource(R.string.ui_dialogs_reach_it_by_note),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.ui_dialogs_count_in_nightly),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            if (date == null) {
                                stringResource(R.string.ui_dialogs_count_in_nightly_no_date)
                            } else {
                                stringResource(R.string.ui_dialogs_count_in_nightly_note)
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
