package com.steven.nightlybudget.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.steven.nightlybudget.R
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AccountKind
import com.steven.nightlybudget.domain.AutoTransfer
import com.steven.nightlybudget.domain.Money
import androidx.compose.ui.res.stringResource

/** Common gig apps offered as one-tap name fills when adding a gig app. */
val GIG_APP_SUGGESTIONS = listOf("Instacart", "Shipt", "Grubhub", "Uber Eats")

/** The common gig app names not already in use, in the order the add dialog offers them. */
fun gigSuggestions(existingLabels: List<String>): List<String> =
    GIG_APP_SUGGESTIONS.filter { name -> existingLabels.none { it.equals(name, ignoreCase = true) } }

/**
 * Asks for a name and what the account is for, then hands the tidied name to [onAdd]. The dialog
 * stays open with a reason when the name is taken or the add is refused, so nothing typed is lost.
 * [initialName] starts the field filled in (a Plaid row suggests a name); [suggestions] are common
 * gig apps that fill the field with one tap while the name is still empty.
 */
@Composable
fun AddAccountDialog(
    existingLabels: List<String>,
    onDismiss: () -> Unit,
    onAdd: (String, AccountKind) -> Boolean,
    initialName: String = "",
    suggestions: List<String> = emptyList(),
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    var kind by remember { mutableStateOf(AccountKind.BANK) }
    var error by remember { mutableStateOf<String?>(null) }
    val clean = Account.cleanLabel(name)
    val duplicate = clean != null && existingLabels.any { it.equals(clean, ignoreCase = true) }
    val offeredSuggestions = suggestions.filter { suggestion ->
        existingLabels.none { it.equals(suggestion, ignoreCase = true) }
    }
    val addFailed = stringResource(R.string.ui_accountmanager_add_failed)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_accountmanager_add_account)) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    stringResource(R.string.ui_accountmanager_add_intro),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it.take(Account.MAX_LABEL_LENGTH)
                        error = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.ui_accountmanager_account_name)) },
                    singleLine = true,
                    isError = duplicate || error != null,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Words,
                        imeAction = ImeAction.Done,
                    ),
                    supportingText = {
                        Text(
                            if (duplicate) stringResource(R.string.ui_accountmanager_name_taken)
                            else stringResource(
                                R.string.ui_accountmanager_max_chars,
                                Account.MAX_LABEL_LENGTH,
                            ),
                        )
                    },
                )
                Text(
                    stringResource(R.string.ui_accountmanager_what_for),
                    style = MaterialTheme.typography.labelLarge,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AccountKind.entries.forEach { option ->
                        FilterChip(
                            selected = kind == option,
                            onClick = {
                                kind = option
                                error = null
                            },
                            label = { Text(stringResource(accountKindRes(option))) },
                        )
                    }
                }
                Text(
                    when (kind) {
                        AccountKind.BANK -> stringResource(R.string.ui_accountmanager_kind_bank_note)
                        AccountKind.CASH -> stringResource(R.string.ui_accountmanager_kind_cash_note)
                        AccountKind.GIG -> stringResource(R.string.ui_accountmanager_kind_gig_note)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (kind == AccountKind.GIG && offeredSuggestions.isNotEmpty() && name.isBlank()) {
                    Text(
                        stringResource(R.string.ui_accountmanager_common_apps),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        offeredSuggestions.forEach { suggestion ->
                            SuggestionChip(
                                onClick = {
                                    name = suggestion
                                    error = null
                                },
                                label = { Text(suggestion) },
                            )
                        }
                    }
                }
                error?.let { message ->
                    Text(
                        message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = clean != null && !duplicate,
                onClick = {
                    val tidy = clean ?: return@TextButton
                    if (onAdd(tidy, kind)) {
                        onDismiss()
                    } else {
                        error = addFailed
                    }
                },
            ) { Text(stringResource(R.string.ui_accountmanager_add)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) }
        },
    )
}

/** Asks for a new name for an added account. The account keeps its balances and history. */
@Composable
fun RenameAccountDialog(
    account: Account,
    existingLabels: List<String>,
    onDismiss: () -> Unit,
    onRename: (String) -> Boolean,
) {
    var name by remember(account.id) { mutableStateOf(account.label) }
    var error by remember { mutableStateOf<String?>(null) }
    val clean = Account.cleanLabel(name)
    val otherLabels = existingLabels.filterNot { it.equals(account.label, ignoreCase = true) }
    val duplicate = clean != null && otherLabels.any { it.equals(clean, ignoreCase = true) }
    val unchanged = clean == account.label
    val renameFailed = stringResource(R.string.ui_accountmanager_rename_failed)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_accountmanager_rename_title, account.label)) },
        text = {
            Column(
                modifier = Modifier.scrollDialogContent(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    stringResource(R.string.ui_accountmanager_rename_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it.take(Account.MAX_LABEL_LENGTH)
                        error = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.ui_accountmanager_account_name)) },
                    singleLine = true,
                    isError = duplicate || error != null,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Words,
                        imeAction = ImeAction.Done,
                    ),
                    supportingText = {
                        Text(
                            if (duplicate) stringResource(R.string.ui_accountmanager_name_taken)
                            else stringResource(
                                R.string.ui_accountmanager_max_chars,
                                Account.MAX_LABEL_LENGTH,
                            ),
                        )
                    },
                )
                error?.let { message ->
                    Text(
                        message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = clean != null && !duplicate && !unchanged,
                onClick = {
                    val tidy = clean ?: return@TextButton
                    if (onRename(tidy)) onDismiss() else error = renameFailed
                },
            ) { Text(stringResource(R.string.ui_accountmanager_save_name)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) }
        },
    )
}

/**
 * Removes an added account that still holds money: the driver picks the account that receives the
 * whole balance, and both happen in one step.
 */
@Composable
fun CloseAccountDialog(
    account: Account,
    balanceCents: Long,
    destinations: List<Account>,
    onDismiss: () -> Unit,
    onConfirm: (Account) -> Unit,
) {
    var destination by remember(account.id) { mutableStateOf(destinations.firstOrNull()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_accountmanager_remove_title, account.label)) },
        text = {
            Column(
                modifier = Modifier.scrollDialogContent(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    stringResource(
                        R.string.ui_accountmanager_remove_body,
                        account.label,
                        Money.format(balanceCents),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    stringResource(R.string.ui_accountmanager_move_balance_to),
                    style = MaterialTheme.typography.labelLarge,
                )
                if (destinations.isEmpty()) {
                    Text(
                        stringResource(R.string.ui_accountmanager_no_other_account),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        destinations.forEach { option ->
                            FilterChip(
                                selected = destination?.id == option.id,
                                onClick = { destination = option },
                                label = { Text(option.displayLabel) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = destination != null,
                onClick = { destination?.let(onConfirm) },
            ) { Text(stringResource(R.string.ui_accountmanager_move_and_remove, Money.format(balanceCents))) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) }
        },
    )
}

/**
 * Sets the standing payout rule: after [AutoTransfer.from] pays out, [AutoTransfer.percent] of that
 * payout moves to [AutoTransfer.to]. One rule at a time; the fields only offer valid choices.
 */
@Composable
fun AutoTransferDialog(
    accounts: List<Account>,
    rule: AutoTransfer?,
    onDismiss: () -> Unit,
    onSave: (Account, Account, Int) -> Boolean,
) {
    val gigs = accounts.filter { it.gig }
    var from by remember(rule) { mutableStateOf(rule?.from ?: gigs.firstOrNull()) }
    val destinations = accounts.filter { it.id != from?.id }
    var to by remember(rule, from) {
        mutableStateOf(rule?.to?.takeIf { option -> option.id != from?.id } ?: destinations.firstOrNull())
    }
    var percent by remember(rule) { mutableStateOf(rule?.percent ?: 50) }
    var error by remember { mutableStateOf<String?>(null) }
    val shares = listOf(10, 20, 25, 50, 75, 100)
    val saveRuleFailed = stringResource(R.string.ui_accountmanager_save_rule_failed)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_settingsscreen_auto_transfer_payouts)) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    stringResource(R.string.ui_accountmanager_auto_transfer_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    stringResource(R.string.ui_accountmanager_when_pays_out),
                    style = MaterialTheme.typography.labelLarge,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    gigs.forEach { option ->
                        FilterChip(
                            selected = from?.id == option.id,
                            onClick = {
                                from = option
                                error = null
                            },
                            label = { Text(option.displayLabel) },
                        )
                    }
                }
                Text(
                    stringResource(R.string.ui_accountmanager_move_share_to),
                    style = MaterialTheme.typography.labelLarge,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    destinations.forEach { option ->
                        FilterChip(
                            selected = to?.id == option.id,
                            onClick = {
                                to = option
                                error = null
                            },
                            label = { Text(option.displayLabel) },
                        )
                    }
                }
                Text(
                    stringResource(R.string.ui_accountmanager_share_of_payout),
                    style = MaterialTheme.typography.labelLarge,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    shares.forEach { option ->
                        FilterChip(
                            selected = percent == option,
                            onClick = {
                                percent = option
                                error = null
                            },
                            label = { Text(stringResource(R.string.ui_accountmanager_percent, option)) },
                        )
                    }
                }
                error?.let { message ->
                    Text(
                        message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = from != null && to != null && destinations.isNotEmpty(),
                onClick = {
                    val source = from ?: return@TextButton
                    val target = to ?: return@TextButton
                    if (onSave(source, target, percent)) onDismiss() else error = saveRuleFailed
                },
            ) { Text(stringResource(R.string.ui_accountmanager_save_rule)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) }
        },
    )
}

private fun accountKindRes(kind: AccountKind): Int = when (kind) {
    AccountKind.BANK -> R.string.ui_accountmanager_kind_bank
    AccountKind.CASH -> R.string.ui_accountmanager_kind_cash
    AccountKind.GIG -> R.string.ui_accountmanager_kind_gig
}

/** What a row in the account manager says the account is for. */
@Composable
fun accountKindNote(account: Account): String = when {
    !account.builtIn && account.kind == AccountKind.BANK ->
        stringResource(R.string.ui_accountmanager_note_added_bank)
    !account.builtIn && account.kind == AccountKind.CASH ->
        stringResource(R.string.ui_accountmanager_note_added_cash)
    !account.builtIn -> stringResource(R.string.ui_accountmanager_note_added_gig)
    account.id == Account.CASH.id -> stringResource(R.string.ui_accountmanager_note_cash_in_hand)
    account.id == Account.BANK.id -> stringResource(R.string.ui_accountmanager_note_main_bank)
    account.id == Account.UBER.id || account.id == Account.LYFT.id ->
        stringResource(R.string.ui_accountmanager_note_rides)
    account.id == Account.DOORDASH.id ->
        stringResource(R.string.ui_accountmanager_note_food_delivery)
    account.id == Account.SPARK.id -> stringResource(R.string.ui_accountmanager_note_walmart)
    account.id == Account.FLEX.id -> stringResource(R.string.ui_accountmanager_note_amazon)
    else -> stringResource(accountKindRes(account.kind))
}

/** The row under an account name: its kind note, plus the Plaid bank hint when it has one. */
@Composable
fun accountDetailText(account: Account): String {
    val note = accountKindNote(account)
    val hint = account.hint
    return if (hint == null) note else stringResource(R.string.ui_accountmanager_detail_hint, note, hint)
}
