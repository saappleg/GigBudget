package com.steven.nightlybudget.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.plaid.link.OpenPlaidLink
import com.plaid.link.Plaid
import com.plaid.link.configuration.linkTokenConfiguration
import com.plaid.link.result.LinkExit
import com.plaid.link.result.LinkSuccess
import com.steven.nightlybudget.data.PlaidBalanceState
import com.steven.nightlybudget.data.PlaidBankAccountSnapshot
import com.steven.nightlybudget.data.PlaidBankSync
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.Money
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun PlaidBankBalancesCard(
    state: AppState,
    actions: AppActions,
    onMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val controller = remember(context.applicationContext) {
        PlaidBankSync(context.applicationContext)
    }
    val linked by controller.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var editingConnection by remember { mutableStateOf(false) }
    var disconnecting by remember { mutableStateOf<String?>(null) }
    var applyingBankTotal by remember { mutableStateOf(false) }

    val linkLauncher = rememberLauncherForActivityResult(OpenPlaidLink()) { result ->
        when (result) {
            is LinkSuccess -> scope.launch {
                val institution = result.metadata.institution?.name ?: "Bank account"
                runCatching { controller.finishLink(result.publicToken, institution) }
                    .onSuccess { onMessage("Bank connected and balances refreshed.") }
                    .onFailure { onMessage(it.message ?: "Could not finish connecting this bank.") }
            }
            is LinkExit -> result.error?.displayMessage?.let(onMessage)
        }
    }

    val eligibleAccounts = linked.items.flatMap { it.accounts }
        .filter { it.type.equals("depository", ignoreCase = true) && it.currencyCode.equals("USD", true) }
    val bankTotal = eligibleAccounts.takeIf { candidates ->
        candidates.isNotEmpty() && candidates.all { it.availableCents != null }
    }?.sumOf { it.availableCents ?: 0L }

    PanelCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Bank balances", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (linked.items.isEmpty()) "Connect a bank for an on-demand live balance"
                        else "${linked.items.size} bank connection${if (linked.items.size == 1) "" else "s"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                    TextButton(
                        enabled = !linked.isLoading,
                        onClick = { editingConnection = true },
                    ) {
                    Text(if (linked.hasGateToken) "Manage" else "Set up")
                }
            }

            Text(
                "Plaid Link handles sign-in and consent. Plaid requires its Transactions product " +
                    "alongside Balance for this personal-finance use; Plaid shows the data scope " +
                    "before you connect. Gig Budget imports balances only and does not save " +
                    "transaction history. Refreshes happen only when you connect or tap Refresh. " +
                    "The app's Bank budget figure stays separate until you copy a total.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            linked.errorMessage?.let { errorMessage ->
                Text(
                    errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            if (linked.items.isEmpty()) {
                Text(
                    "Plaid Sandbox uses test accounts. Eligible US/Canada developers can use the " +
                        "free Trial with up to 10 live Items. Deploy your private Worker using the " +
                        "setup guide in the Gig Budget repository.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    "Plaid's Trial is free for eligible accounts. On paid access, Transactions may " +
                        "bill monthly per bank connection and live balance requests may each be " +
                        "billable. Check Plaid's Dashboard pricing before changing plans.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                linked.items.forEach { item ->
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(item.institutionName, style = MaterialTheme.typography.titleSmall)
                        if (item.accounts.isEmpty()) {
                            Text(
                                "Connected · refresh to load account balances",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        item.accounts.forEach { account ->
                            PlaidAccountRow(account)
                        }
                        Text(
                            if (item.refreshedAtMillis > 0L) {
                                "Updated ${plaidTime(item.refreshedAtMillis)}"
                            } else {
                                "Not refreshed yet"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(
                            enabled = !linked.isLoading,
                            onClick = { disconnecting = item.itemId },
                        ) { Text("Disconnect ${item.institutionName}") }
                    }
                }
                if (eligibleAccounts.isNotEmpty() && eligibleAccounts.size != linked.items.sumOf { it.accounts.size }) {
                    Text(
                        "Only USD cash accounts are included in the available total. Credit, " +
                            "investment and non-USD accounts remain visible above.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (bankTotal == null && linked.items.any { it.accounts.isNotEmpty() }) {
                    Text(
                        "A total is unavailable until at least one USD cash account reports an " +
                            "available balance.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        scope.launch {
                            try {
                                val token = controller.createLinkToken()
                                val activity = context.findActivity()
                                    ?: error("Could not open the bank connection screen.")
                                val configuration = linkTokenConfiguration { this.token = token }
                                val session = Plaid.createPlaidLinkSession(activity, configuration)
                                linkLauncher.launch(session)
                            } catch (error: Exception) {
                                onMessage(error.message ?: "Could not start Plaid Link.")
                            }
                        }
                    },
                    enabled = linked.hasGateToken && !linked.isLoading && !linked.isLocked,
                    modifier = Modifier.weight(1f),
                ) { Text(if (linked.isLoading) "Working…" else "Connect bank") }
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            runCatching { controller.refreshBalances() }
                                .onSuccess { (updated, _) ->
                                    onMessage("Refreshed $updated bank connection${if (updated == 1) "" else "s"}.")
                                }
                                .onFailure { onMessage(it.message ?: "Could not refresh bank balances.") }
                        }
                    },
                    enabled = linked.items.isNotEmpty() && !linked.isLoading && !linked.isLocked,
                    modifier = Modifier.weight(1f),
                ) { Text(if (linked.isLoading) "Refreshing…" else "Refresh balances") }
            }

            if (bankTotal != null) {
                Text(
                    "Available across USD cash accounts · ${Money.format(bankTotal)}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedButton(
                    onClick = { applyingBankTotal = true },
                    enabled = bankTotal != state.balance(Account.BANK),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Use available total as Bank balance") }
            }
        }
    }

    if (editingConnection) {
        PlaidConnectionDialog(
            linked = linked,
            onDismiss = { editingConnection = false },
            onSave = { url, key ->
                val error = controller.configure(url, key)
                if (error == null) {
                    editingConnection = false
                    onMessage("Private Plaid Worker saved on this device.")
                } else {
                    onMessage(error)
                }
            },
        )
    }

    val disconnectTarget = linked.items.firstOrNull { it.itemId == disconnecting }
    if (disconnectTarget != null) {
        AlertDialog(
            onDismissRequest = { disconnecting = null },
            title = { Text("Disconnect ${disconnectTarget.institutionName}?") },
            text = {
                Text(
                    "Gig Budget will ask Plaid to revoke this connection, then erase its encrypted " +
                        "access token and saved balances from this phone.",
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !linked.isLoading,
                    onClick = {
                        val itemId = disconnectTarget.itemId
                        disconnecting = null
                        scope.launch {
                            runCatching { controller.disconnect(itemId) }
                                .onSuccess { onMessage("Bank disconnected and local data removed.") }
                                .onFailure { onMessage(it.message ?: "Could not disconnect this bank.") }
                        }
                    },
                ) { Text("Disconnect") }
            },
            dismissButton = { TextButton(onClick = { disconnecting = null }) { Text("Cancel") } },
        )
    }

    if (applyingBankTotal && bankTotal != null) {
        AlertDialog(
            onDismissRequest = { applyingBankTotal = false },
            title = { Text("Use the bank total in your budget?") },
            text = {
                Text(
                    "This replaces the app's Bank balance with the available total of your connected " +
                        "USD cash accounts. A lower amount can reduce money set aside for bills. " +
                        "The change is recorded in Money history and can be undone.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    actions.setBalances(mapOf(Account.BANK to bankTotal))
                    applyingBankTotal = false
                    onMessage("Budget Bank balance updated from Plaid.")
                }) { Text("Update Bank balance") }
            },
            dismissButton = {
                TextButton(onClick = { applyingBankTotal = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun PlaidAccountRow(account: PlaidBankAccountSnapshot) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(start = 10.dp, top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        val suffix = account.mask?.let { " · •• $it" }.orEmpty()
        Text("${account.name}$suffix", style = MaterialTheme.typography.bodyMedium)
        val available = account.availableCents?.let { plaidAmount(it, account.currencyCode) } ?: "Unavailable"
        val current = account.currentCents?.let { plaidAmount(it, account.currencyCode) } ?: "Unavailable"
        Text(
            "Available $available · Current $current",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PlaidConnectionDialog(
    linked: PlaidBalanceState,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
) {
    var url by remember(linked.workerUrl) { mutableStateOf(linked.workerUrl) }
    var gateKey by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Private Plaid connection") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Enter your Cloudflare Worker URL and its APP_GATE_TOKEN. The Plaid API " +
                        "client ID and secret stay in Cloudflare and must never be entered here.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Worker HTTPS URL") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                OutlinedTextField(
                    value = gateKey,
                    onValueChange = { gateKey = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Worker access key") },
                    placeholder = { Text(if (linked.hasGateToken) "Saved · leave blank to keep" else "Paste the private key") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(url, gateKey) }) { Text("Save securely") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun plaidTime(millis: Long): String = runCatching {
    DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.US)
        .withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochMilli(millis))
}.getOrDefault("recently")

private fun plaidAmount(cents: Long, currencyCode: String?): String =
    if (currencyCode.equals("USD", ignoreCase = true)) Money.format(cents)
    else "${currencyCode ?: "Currency"} ${Money.plain(cents)}"
