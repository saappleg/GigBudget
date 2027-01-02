package com.steven.nightlybudget.ui

import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.Role
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.BackupBalancePrograms
import com.steven.nightlybudget.domain.Money
import androidx.compose.ui.res.stringResource
import com.steven.nightlybudget.R
import java.util.Locale

@Composable
fun BackupBalanceCard(
    state: AppState,
    actions: AppActions,
    onMessage: (String) -> Unit,
) {
    var advancePlatform by remember { mutableStateOf<Account?>(null) }
    var repaymentPlatform by remember { mutableStateOf<Account?>(null) }
    val programs = remember(state.settings.customAccounts) {
        state.gigAccounts().filter { BackupBalancePrograms.supports(it) }
    }
    val owed = programs.sumOf { state.backupBalanceOwed(it) }
    val available = programs.sumOf { state.backupBalanceAvailable(it) }
    // Read the message templates in composition so the click handlers below can format them
    // without reading resources from LocalContext inside a composable.
    val advanceDebtRecorded = stringResource(R.string.ui_backupbalancecard_advance_debt_recorded)
    val advanceRecordedTemplate = stringResource(R.string.ui_backupbalancecard_advance_recorded)
    val advanceInvalid = stringResource(R.string.ui_backupbalancecard_advance_invalid)
    val repaymentWithheldTemplate = stringResource(R.string.ui_backupbalancecard_repayment_withheld)
    val repaymentUnchangedTemplate = stringResource(
        R.string.ui_backupbalancecard_repayment_recorded_unchanged,
    )
    val repaymentRecordedTemplate = stringResource(R.string.ui_backupbalancecard_repayment_recorded)
    val repaymentInvalid = stringResource(R.string.ui_backupbalancecard_repayment_invalid)

    ExpandablePanel(
        title = stringResource(R.string.ui_backupbalancecard_title),
        summary = if (owed == 0L && available == 0L) {
            stringResource(R.string.ui_backupbalancecard_manual_summary)
        } else {
            stringResource(
                R.string.ui_backupbalancecard_available_owed_summary,
                Money.format(available),
                Money.format(owed),
            )
        },
    ) {
        Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                stringResource(R.string.ui_backupbalancecard_intro_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            programs.forEachIndexed { index, platform ->
                if (index > 0) androidx.compose.material3.HorizontalDivider()
                BackupProgramRow(
                    state = state,
                    platform = platform,
                    actions = actions,
                    onAdvance = { advancePlatform = platform },
                    onRepayment = { repaymentPlatform = platform },
                )
            }
            Text(
                stringResource(R.string.ui_backupbalancecard_manual_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    advancePlatform?.let { platform ->
        BackupAdvanceDialog(
            state = state,
            platform = platform,
            onDismiss = { advancePlatform = null },
            onSubmit = { depositedTo, cents ->
                val recorded = actions.recordBackupAdvance(platform, depositedTo, cents)
                if (recorded) {
                    onMessage(
                        if (depositedTo == null) advanceDebtRecorded
                        else String.format(
                            Locale.getDefault(),
                            advanceRecordedTemplate,
                            platform.label,
                        ),
                    )
                    advancePlatform = null
                } else {
                    onMessage(advanceInvalid)
                }
            },
        )
    }

    repaymentPlatform?.let { platform ->
        BackupRepaymentDialog(
            state = state,
            platform = platform,
            onDismiss = { repaymentPlatform = null },
            onSubmit = { paidFrom, cents, withheld ->
                val recorded = if (withheld) {
                    actions.recordBackupRepaymentFromPayout(platform, cents)
                } else {
                    actions.recordBackupRepayment(platform, paidFrom, cents)
                }
                if (recorded) {
                    onMessage(
                        when {
                            withheld -> String.format(
                                Locale.getDefault(),
                                repaymentWithheldTemplate,
                                platform.label,
                            )
                            paidFrom == null -> String.format(
                                Locale.getDefault(),
                                repaymentUnchangedTemplate,
                                platform.label,
                            )
                            else -> String.format(
                                Locale.getDefault(),
                                repaymentRecordedTemplate,
                                platform.label,
                            )
                        },
                    )
                    repaymentPlatform = null
                } else {
                    onMessage(repaymentInvalid)
                }
            },
        )
    }
}

@Composable
private fun BackupProgramRow(
    state: AppState,
    platform: Account,
    actions: AppActions,
    onAdvance: () -> Unit,
    onRepayment: () -> Unit,
) {
    val limit = state.backupBalanceLimit(platform)
    val owed = state.backupBalanceOwed(platform)
    val available = state.backupBalanceAvailable(platform)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(backupProgramName(platform), style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(
                        R.string.ui_backupbalancecard_available_owed,
                        Money.format(available),
                        Money.format(owed),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            BackupLimitSelector(
                platform = platform,
                selectedCents = limit,
                onSelect = { actions.setBackupBalanceLimit(platform, it) },
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onAdvance, enabled = available > 0L) {
                Text(stringResource(R.string.ui_backupbalancecard_record_advance))
            }
            TextButton(onClick = onRepayment, enabled = owed > 0L) {
                Text(stringResource(R.string.ui_backupbalancecard_record_repayment))
            }
        }
    }
}

@Composable
private fun BackupLimitSelector(
    platform: Account,
    selectedCents: Long,
    onSelect: (Long) -> Unit,
) {
    var expanded by rememberSaveable(platform) { mutableStateOf(false) }
    var customLimitOpen by rememberSaveable(platform) { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }) {
            Text(
                if (selectedCents == 0L) stringResource(R.string.ui_backupbalancecard_set_limit)
                else Money.format(selectedCents),
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            BackupBalancePrograms.commonLimits(platform).forEach { cents ->
                DropdownMenuItem(
                    text = {
                        Text(
                            if (cents == 0L) stringResource(R.string.ui_backupbalancecard_unavailable)
                            else Money.format(cents),
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelect(cents)
                    },
                )
            }
            if (platform == Account.LYFT) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.ui_backupbalancecard_other_amount)) },
                    onClick = {
                        expanded = false
                        customLimitOpen = true
                    },
                )
            }
        }
    }
    if (customLimitOpen) {
        var amountText by rememberSaveable(platform) {
            mutableStateOf(if (selectedCents > 0L) Money.plain(selectedCents) else "")
        }
        val amount = Money.parseToCents(amountText)
        AlertDialog(
            onDismissRequest = { customLimitOpen = false },
            title = { Text(stringResource(R.string.ui_backupbalancecard_set_lyft_balance_protection_limit)) },
            text = {
                Column(
                    modifier = Modifier.scrollDialogContent(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(stringResource(R.string.ui_backupbalancecard_custom_limit_note))
                    DraftMoneyField(
                        stringResource(R.string.ui_backupbalancecard_available_limit),
                        amountText,
                        { amountText = it },
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = amount != null && amount in 5_000L..BackupBalancePrograms.maximumLimit(platform),
                    onClick = {
                        amount?.let(onSelect)
                        customLimitOpen = false
                    },
                ) { Text(stringResource(R.string.ui_backupbalancecard_save_limit)) }
            },
            dismissButton = { TextButton(onClick = { customLimitOpen = false }) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
        )
    }
}

@Composable
fun BackupAdvanceDialog(
    state: AppState,
    platform: Account,
    onDismiss: () -> Unit,
    onSubmit: (Account?, Long) -> Unit,
) {
    var amountText by rememberSaveable(platform) { mutableStateOf("") }
    // Saved as an id: an Account holds fields Android's saved state cannot store.
    var depositedToId by rememberSaveable(platform) { mutableStateOf(platform.id) }
    var alreadyReflected by rememberSaveable(platform) { mutableStateOf<Boolean?>(null) }
    val amount = Money.parseToCents(amountText)
    val choices = (state.visibleAccounts() + platform).distinct()
    val depositedTo = choices.firstOrNull { it.id == depositedToId } ?: platform
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(R.string.ui_backupbalancecard_record_advance_title, platform.label))
        },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(R.string.ui_backupbalancecard_does_the_money_balance_already))
                Column(Modifier.selectableGroup()) {
                    listOf(
                        true to stringResource(R.string.ui_backupbalancecard_yes_debt_only),
                        false to stringResource(R.string.ui_backupbalancecard_no_add_cash),
                    ).forEach { (choice, label) ->
                        Row(
                            Modifier.fillMaxWidth().selectable(
                                selected = alreadyReflected == choice,
                                onClick = { alreadyReflected = choice },
                                role = Role.RadioButton,
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = alreadyReflected == choice, onClick = null)
                            Text(label, Modifier.padding(start = 8.dp))
                        }
                    }
                }
                if (alreadyReflected == false) {
                    AccountChoice(
                        stringResource(R.string.ui_backupbalancecard_deposit_to),
                        depositedTo,
                        choices,
                    ) { depositedToId = it.id }
                } else if (alreadyReflected == true) {
                    Text(stringResource(R.string.ui_backupbalancecard_choose_this_if_plaid_or))
                }
                DraftMoneyField(
                    stringResource(
                        R.string.ui_backupbalancecard_advance_amount,
                        Money.format(state.backupBalanceAvailable(platform)),
                    ),
                    amountText,
                    { amountText = it },
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = alreadyReflected != null && amount != null &&
                    amount > 0L && amount <= state.backupBalanceAvailable(platform),
                onClick = {
                    val reflected = alreadyReflected
                    if (reflected != null && amount != null) {
                        onSubmit(if (reflected) null else depositedTo, amount)
                    }
                },
            ) { Text(stringResource(R.string.ui_backupbalancecard_record_advance)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
    )
}

@Composable
fun BackupRepaymentDialog(
    state: AppState,
    platform: Account,
    onDismiss: () -> Unit,
    onSubmit: (Account?, Long, Boolean) -> Unit,
) {
    val owed = state.backupBalanceOwed(platform)
    val pending = state.pendingBalance(platform)
    var amountText by rememberSaveable(platform) { mutableStateOf("") }
    // Saved as an id: an Account holds fields Android's saved state cannot store.
    var paidFromId by rememberSaveable(platform) { mutableStateOf(platform.id) }
    var alreadyReflected by rememberSaveable(platform) { mutableStateOf(false) }
    // The provider normally keeps a repayment from the weekly payout. When one is waiting, that is
    // the default: it clears the pending amount and lets Payout history count the shortfall.
    var withheld by rememberSaveable(platform) { mutableStateOf(pending > 0L) }
    val amount = Money.parseToCents(amountText)
    val choices = (state.visibleAccounts() + platform).distinct()
    val paidFrom = choices.firstOrNull { it.id == paidFromId } ?: platform
    val maximum = when {
        withheld -> minOf(owed, pending)
        alreadyReflected -> owed
        else -> minOf(owed, state.balance(paidFrom).coerceAtLeast(0L))
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(R.string.ui_backupbalancecard_record_repayment_title, platform.label),
            )
        },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(R.string.ui_backupbalancecard_record_the_amount_the_provider))
                if (pending > 0L) {
                    Row(
                        Modifier.toggleable(
                            value = withheld,
                            role = Role.Checkbox,
                            onValueChange = { withheld = it },
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = withheld, onCheckedChange = null)
                        Text(
                            stringResource(R.string.ui_backupbalancecard_withheld_from_payout, platform.label),
                            Modifier.padding(start = 4.dp),
                        )
                    }
                }
                if (withheld) {
                    Text(
                        stringResource(R.string.ui_backupbalancecard_uses_the_pending_payout, platform.label),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Row(
                        Modifier.toggleable(
                            value = alreadyReflected,
                            role = Role.Checkbox,
                            onValueChange = { alreadyReflected = it },
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = alreadyReflected, onCheckedChange = null)
                        Text(
                            stringResource(R.string.ui_backupbalancecard_already_reflected_in_money),
                            Modifier.padding(start = 4.dp),
                        )
                    }
                    if (alreadyReflected) {
                        Text(stringResource(R.string.ui_backupbalancecard_only_the_debt_will_decrease))
                    } else {
                        AccountChoice(
                            stringResource(R.string.ui_backupbalancecard_paid_from),
                            paidFrom,
                            choices,
                        ) { paidFromId = it.id }
                    }
                }
                DraftMoneyField(
                    stringResource(
                        R.string.ui_backupbalancecard_repayment_amount,
                        Money.format(maximum),
                    ),
                    amountText,
                    { amountText = it },
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = amount != null && amount > 0L && amount <= maximum,
                onClick = {
                    val cents = amount ?: return@TextButton
                    onSubmit(
                        if (withheld || alreadyReflected) null else paidFrom,
                        cents,
                        withheld,
                    )
                },
            ) { Text(stringResource(R.string.ui_backupbalancecard_record_repayment)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
    )
}

@Composable
private fun AccountChoice(
    label: String,
    selected: Account,
    choices: List<Account>,
    onSelect: (Account) -> Unit,
) {
    var expanded by rememberSaveable(label, selected) { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.weight(1f))
        Box {
            OutlinedButton(onClick = { expanded = true }) { Text(selected.label) }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                choices.forEach { account ->
                    DropdownMenuItem(
                        text = { Text(account.label) },
                        onClick = {
                            expanded = false
                            onSelect(account)
                        },
                    )
                }
            }
        }
    }
}

private fun backupProgramName(platform: Account): String = when (platform) {
    Account.UBER -> "Uber Backup Balance"
    Account.LYFT -> "Lyft Balance Protection"
    else -> platform.label
}
