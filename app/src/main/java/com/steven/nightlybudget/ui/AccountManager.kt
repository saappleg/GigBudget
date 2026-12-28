package com.steven.nightlybudget.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.res.stringResource

/**
 * Asks for a name and what the account is for, then hands the tidied name to [onAdd]. The dialog
 * stays open with a reason when the name is taken or the add is refused, so nothing typed is lost.
 */
@Composable
fun AddAccountDialog(
    existingLabels: List<String>,
    onDismiss: () -> Unit,
    onAdd: (String, AccountKind) -> Boolean,
) {
    var name by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(AccountKind.BANK) }
    var error by remember { mutableStateOf<String?>(null) }
    val clean = Account.cleanLabel(name)
    val duplicate = clean != null && existingLabels.any { it.equals(clean, ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_accountmanager_add_account)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Give it the name you know it by, such as a bank's nickname or an app you drive for. " +
                        "It then shows up in every account picker, balances and bank connections.",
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
                        Text(if (duplicate) "That name is already used." else "Up to ${Account.MAX_LABEL_LENGTH} characters.")
                    },
                )
                Text("What it is for", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AccountKind.entries.forEach { option ->
                        FilterChip(
                            selected = kind == option,
                            onClick = {
                                kind = option
                                error = null
                            },
                            label = { Text(option.label) },
                        )
                    }
                }
                Text(
                    when (kind) {
                        AccountKind.BANK -> "A checking or savings account. Bank connections from Plaid can sync to it."
                        AccountKind.CASH -> "Money you hold in hand. It works like cash: no payout timing or fees."
                        AccountKind.GIG -> "An app that pays you. It joins income, tips, offers and payout timing."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                enabled = clean != null && !duplicate,
                onClick = {
                    val tidy = clean ?: return@TextButton
                    if (onAdd(tidy, kind)) {
                        onDismiss()
                    } else {
                        error = "Could not add that account. Check the name, or remove an unused account first."
                    }
                },
            ) { Text(stringResource(R.string.ui_accountmanager_add)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) }
        },
    )
}

/** What a row in the account manager says the account is for. */
fun accountKindNote(account: Account): String = when {
    !account.builtIn && account.kind == AccountKind.BANK -> "Added bank account"
    !account.builtIn && account.kind == AccountKind.CASH -> "Added cash account"
    !account.builtIn -> "Added gig app"
    account.id == Account.CASH.id -> "Cash in hand"
    account.id == Account.BANK.id -> "Your main bank account"
    account.id == Account.UBER.id || account.id == Account.LYFT.id -> "Rides"
    account.id == Account.DOORDASH.id -> "Food and grocery delivery"
    account.id == Account.SPARK.id -> "Walmart delivery shifts"
    account.id == Account.FLEX.id -> "Amazon delivery blocks"
    else -> account.kind.label
}
