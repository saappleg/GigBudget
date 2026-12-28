package com.steven.nightlybudget.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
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
import com.steven.nightlybudget.data.PlaidMoneySyncReview
import com.steven.nightlybudget.data.moneySyncPreview
import com.steven.nightlybudget.data.moneySyncReview
import com.steven.nightlybudget.data.suggestedAccountLabel
import com.steven.nightlybudget.data.suggestedPlaidTarget
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AccountKind
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.Money
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import androidx.compose.ui.res.stringResource
import com.steven.nightlybudget.R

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
    var reviewedBalances by remember { mutableStateOf<PlaidMoneySyncReview?>(null) }
    var addingFor by remember { mutableStateOf<PlaidAddRequest?>(null) }

    val linkLauncher = rememberLauncherForActivityResult(OpenPlaidLink()) { result ->
        when (result) {
            is LinkSuccess -> scope.launch {
                val institution = result.metadata.institution?.name ?: "Bank account"
                runCatching { controller.finishLink(result.publicToken, institution) }
                    .onSuccess { onMessage("Bank connected. Refresh balances before syncing Money.") }
                    .onFailure { onMessage(it.message ?: "Could not finish connecting this bank.") }
            }
            is LinkExit -> result.error?.displayMessage?.let(onMessage)
        }
    }

    val eligibleAccounts = linked.items.flatMap { item ->
        item.accounts
            .filter { it.type.equals("depository", ignoreCase = true) && it.currencyCode.equals("USD", true) }
            .map { item.itemId to it }
    }
    val assignedAccounts = eligibleAccounts.filter { it.second.assignedBudgetAccount != null }
    val activeAccounts = state.visibleAccounts()
    val activeIds = activeAccounts.mapTo(mutableSetOf()) { it.id }
    // An assignment that points at an added account since removed from Money cannot sync; it is
    // named below so the driver picks a new balance instead of seeing stale cash vanish or stay.
    val staleAssignments = assignedAccounts.filter { (_, account) ->
        account.assignedBudgetAccount?.let { it.id !in activeIds } == true
    }
    val assignedBalanceMissing = assignedAccounts.any { it.second.availableCents == null }
    val balancesToApply = linked.moneySyncPreview().orEmpty()
    val review = linked.moneySyncReview(activeAccounts, state::balance)

    val sectionSummary = when {
        linked.errorMessage != null -> "Bank sync needs attention · expand to review"
        linked.items.isEmpty() -> "Not connected · on-demand bank sync"
        else -> "${linked.items.size} connection${if (linked.items.size == 1) "" else "s"} · " +
            "${assignedAccounts.size} of ${eligibleAccounts.size} USD accounts assigned"
    }
    ExpandablePanel(
        title = "Bank balances",
        summary = sectionSummary,
        initiallyExpanded = linked.errorMessage != null,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Manage bank connections and account assignments",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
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
                    "Assign USD cash accounts to a Money balance, or keep them Plaid-only. Budget " +
                    "balances change only when you choose to sync.",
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
                            PlaidAccountRow(
                                itemId = item.itemId,
                                institutionName = item.institutionName,
                                account = account,
                                budgetAccounts = activeAccounts,
                                existingLabels = (state.allAccounts() + state.settings.retiredAccounts).map { it.label },
                                assignmentsEnabled = !linked.isLoading && !linked.isLocked,
                                onAssignmentChange = { accountId, target ->
                                    controller.setAccountAssignment(item.itemId, accountId, target)
                                        ?.let(onMessage)
                                },
                                onAddAccount = { request -> addingFor = request },
                            )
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
                if (eligibleAccounts.size != linked.items.sumOf { it.accounts.size }) {
                    Text(
                        "Only USD cash accounts can be assigned to budget balances. Credit, " +
                            "investment and non-USD accounts remain visible in Plaid.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (staleAssignments.isNotEmpty()) {
                    Text(
                        "${staleAssignments.size} assigned Plaid account${if (staleAssignments.size == 1) "" else "s"} " +
                            "still points to a Money account you removed. Choose a new Money balance for it " +
                            "before syncing.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (assignedAccounts.isEmpty() && eligibleAccounts.isNotEmpty()) {
                    Text(
                        "Assign an account to a Money balance to sync it. Plaid-only accounts do not " +
                            "change budget totals or bill set-aside.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (assignedBalanceMissing) {
                    Text(
                        "Refresh balances before syncing: at least one assigned account has no " +
                            "available balance.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (assignedAccounts.isNotEmpty()) {
                    Text(
                        "Changing an assignment affects future syncs. If you remove the last " +
                            "account assigned to a Money balance, its existing amount stays there; " +
                            "edit that balance in Money if you want to change it.",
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

            if (assignedAccounts.isNotEmpty() && balancesToApply.isEmpty() && !assignedBalanceMissing && !linked.isLoading) {
                Text(
                    "Refresh all assigned bank connections before syncing. Saved balances may be from different times.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (review != null) {
                val count = review.changes.size
                Text(
                    if (count == 1) "1 Money balance will change."
                    else "$count Money balances will change.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedButton(
                    onClick = { reviewedBalances = review },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.ui_plaidbankbalancescard_review_balance_changes)) }
            } else if (balancesToApply.isNotEmpty() && staleAssignments.isEmpty()) {
                Text(
                    "Your assigned Money balances are up to date.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }

    addingFor?.let { target ->
        AddAccountDialog(
            existingLabels = (state.allAccounts() + state.settings.retiredAccounts).map { it.label },
            initialName = target.suggestedName,
            onDismiss = { addingFor = null },
            onAdd = { label, kind ->
                // The repository numbers added accounts in order, so the new account is known
                // before the state snapshot settles; it is linked to this Plaid row right away.
                val predictedId = Account.nextCustomId(state.settings.customAccounts + state.settings.retiredAccounts)
                val added = actions.addAccount(
                    label,
                    kind,
                    institution = target.institution,
                    mask = target.mask,
                )
                if (added) {
                    val clean = Account.cleanLabel(label) ?: label
                    val created = Account(
                        id = predictedId,
                        label = clean,
                        kind = kind,
                        institution = Account.cleanInstitution(target.institution),
                        mask = Account.cleanMask(target.mask),
                    )
                    val error = controller.setAccountAssignment(target.itemId, target.accountId, created)
                    onMessage(
                        if (error == null) "$clean added and linked to ${target.plaidName}."
                        else "$clean added. $error",
                    )
                    addingFor = null
                }
                added
            },
        )
    }

    if (editingConnection) {
        PlaidConnectionDialog(
            linked = linked,
            onDismiss = { editingConnection = false },
            // The error is returned to the dialog and shown inside it: a snackbar behind the
            // modal window is invisible, so the dialog used to just sit there doing nothing.
            onSave = { url, key ->
                val error = controller.configure(url, key)
                if (error == null) {
                    editingConnection = false
                    onMessage("Private Plaid Worker saved on this device.")
                }
                error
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
                        "access token and saved balances from this phone. Any Money balances you " +
                        "previously synced will stay as they are.",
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
                ) { Text(stringResource(R.string.ui_plaidbankbalancescard_disconnect)) }
            },
            dismissButton = { TextButton(onClick = { disconnecting = null }) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
        )
    }

    reviewedBalances?.let { reviewed ->
        AlertDialog(
            onDismissRequest = { reviewedBalances = null },
            title = { Text(stringResource(R.string.ui_plaidbankbalancescard_review_money_balance_changes)) },
            text = {
                Column(
                    Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        "Only the balances listed below will change. Plaid-only accounts stay out " +
                            "of Money. Bill set-aside may change, and you can undo this sync.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    reviewed.changes.forEach { change ->
                        HorizontalDivider()
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                change.account.label,
                                Modifier.semantics { heading() },
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text("In Money now: ${Money.format(change.previousCents)}")
                            Text("After sync: ${Money.format(change.newCents)}")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    reviewedBalances = null
                    if (controller.state.value.moneySyncReview(state.visibleAccounts(), state::balance) != reviewed) {
                        onMessage("Balances changed. Review the new amounts before syncing.")
                    } else if (actions.setBalances(reviewed.replacements)) {
                        onMessage("Assigned Plaid balances synced to Money.")
                    } else {
                        onMessage("Sync could not be saved. Your Money balances were not changed.")
                    }
                }) { Text(stringResource(R.string.ui_plaidbankbalancescard_apply_changes)) }
            },
            dismissButton = {
                TextButton(onClick = { reviewedBalances = null }) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) }
            },
        )
    }
}

/** A request to add an account from one Plaid row; the new account is linked to that row. */
private data class PlaidAddRequest(
    val itemId: String,
    val accountId: String,
    val institution: String,
    val mask: String?,
    val plaidName: String,
    val suggestedName: String,
)

@Composable
private fun PlaidAccountRow(
    itemId: String,
    institutionName: String,
    account: PlaidBankAccountSnapshot,
    budgetAccounts: List<Account>,
    existingLabels: List<String>,
    assignmentsEnabled: Boolean,
    onAssignmentChange: (String, Account?) -> Unit,
    onAddAccount: (PlaidAddRequest) -> Unit,
) {
    var expanded by remember(itemId, account.accountId) { mutableStateOf(false) }
    val eligible = account.type.equals("depository", ignoreCase = true) &&
        account.currencyCode.equals("USD", ignoreCase = true)
    // The vault keeps its own copy of the linked account; the live account has the current name.
    val assigned = account.assignedBudgetAccount
    val assignedLive = assigned?.let { saved -> budgetAccounts.firstOrNull { it.id == saved.id } ?: saved }
    val suggested = suggestedPlaidTarget(account, institutionName, budgetAccounts)
    Column(
        modifier = Modifier.fillMaxWidth().padding(start = 10.dp, top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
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
        if (eligible) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Money balance", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.weight(1f))
                Box {
                    OutlinedButton(enabled = assignmentsEnabled, onClick = { expanded = true }) {
                        Text(assignedLive?.displayLabel ?: "Plaid only")
                    }
                    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.ui_plaidbankbalancescard_plaid_only)) },
                            onClick = {
                                expanded = false
                                onAssignmentChange(account.accountId, null)
                            },
                        )
                        budgetAccounts.forEach { budgetAccount ->
                            DropdownMenuItem(
                                text = { Text(budgetAccount.displayLabel) },
                                onClick = {
                                    expanded = false
                                    onAssignmentChange(account.accountId, budgetAccount)
                                },
                            )
                        }
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.ui_accountmanager_add_money_account)) },
                            onClick = {
                                expanded = false
                                onAddAccount(
                                    PlaidAddRequest(
                                        itemId = itemId,
                                        accountId = account.accountId,
                                        institution = institutionName,
                                        mask = account.mask,
                                        plaidName = account.name,
                                        suggestedName = suggestedAccountLabel(
                                            institutionName,
                                            account.name,
                                            account.mask,
                                            existingLabels,
                                        ),
                                    ),
                                )
                            },
                        )
                    }
                }
            }
            if (suggested != null) {
                TextButton(
                    enabled = assignmentsEnabled,
                    onClick = { onAssignmentChange(account.accountId, suggested) },
                ) { Text("Link to ${suggested.displayLabel}") }
            }
        }
    }
}

@Composable
private fun PlaidConnectionDialog(
    linked: PlaidBalanceState,
    onDismiss: () -> Unit,
    onSave: (String, String) -> String?,
) {
    var url by remember(linked.workerUrl) { mutableStateOf(linked.workerUrl) }
    var error by remember { mutableStateOf<String?>(null) }
    val gateKey = rememberTextFieldState()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_plaidbankbalancescard_private_plaid_connection)) },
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
                    label = { Text(stringResource(R.string.ui_plaidbankbalancescard_worker_https_url)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                SecureBudgetField(
                    state = gateKey,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.ui_plaidbankbalancescard_worker_access_key)) },
                    supportingText = {
                        Text(if (linked.hasGateToken) "Leave blank to keep the saved key." else "Paste the private key.")
                    },
                )
                error?.let { message ->
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { error = onSave(url, gateKey.text.toString()) }) {
                Text(stringResource(R.string.ui_plaidbankbalancescard_save_securely))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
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
