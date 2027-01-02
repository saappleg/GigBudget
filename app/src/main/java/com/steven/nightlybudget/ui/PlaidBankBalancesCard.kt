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
import androidx.compose.ui.platform.LocalConfiguration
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
import com.steven.nightlybudget.BuildConfig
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
    // The bank link uses a private owner Worker, not a shared public service. Release builds show
    // it only to a driver who already saved that setup (or has connected banks); debug builds keep
    // it visible for testing.
    if (!BuildConfig.DEBUG && !linked.hasGateToken && linked.items.isEmpty()) return
    val scope = rememberCoroutineScope()
    var editingConnection by remember { mutableStateOf(false) }
    var disconnecting by remember { mutableStateOf<String?>(null) }
    var reviewedBalances by remember { mutableStateOf<PlaidMoneySyncReview?>(null) }
    var addingFor by remember { mutableStateOf<PlaidAddRequest?>(null) }
    val bankAccountFallback = stringResource(R.string.ui_plaidbankbalancescard_bank_account)
    val bankConnected = stringResource(R.string.ui_plaidbankbalancescard_bank_connected)
    val finishConnectFailed = stringResource(R.string.ui_plaidbankbalancescard_finish_connect_failed)

    val linkLauncher = rememberLauncherForActivityResult(OpenPlaidLink()) { result ->
        when (result) {
            is LinkSuccess -> scope.launch {
                val institution = result.metadata.institution?.name ?: bankAccountFallback
                runCatching { controller.finishLink(result.publicToken, institution) }
                    .onSuccess { onMessage(bankConnected) }
                    .onFailure { onMessage(it.message ?: finishConnectFailed) }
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
        linked.errorMessage != null -> stringResource(R.string.ui_plaidbankbalancescard_sync_attention)
        linked.items.isEmpty() -> stringResource(R.string.ui_plaidbankbalancescard_not_connected)
        else -> {
            val summaryId = if (linked.items.size == 1) {
                R.string.ui_plaidbankbalancescard_connections_one
            } else {
                R.string.ui_plaidbankbalancescard_connections_many
            }
            stringResource(
                summaryId,
                linked.items.size,
                assignedAccounts.size,
                eligibleAccounts.size,
            )
        }
    }
    ExpandablePanel(
        title = stringResource(R.string.ui_plaidbankbalancescard_title),
        summary = sectionSummary,
        initiallyExpanded = linked.errorMessage != null,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.ui_plaidbankbalancescard_manage_connections),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    enabled = !linked.isLoading,
                    onClick = { editingConnection = true },
                ) {
                    Text(
                        if (linked.hasGateToken) stringResource(R.string.ui_plaidbankbalancescard_manage)
                        else stringResource(R.string.ui_plaidbankbalancescard_set_up),
                    )
                }
            }

            Text(
                stringResource(R.string.ui_plaidbankbalancescard_plaid_scope_note),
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
                    stringResource(R.string.ui_plaidbankbalancescard_sandbox_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    stringResource(R.string.ui_plaidbankbalancescard_trial_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                linked.items.forEach { item ->
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(item.institutionName, style = MaterialTheme.typography.titleSmall)
                        if (item.accounts.isEmpty()) {
                            Text(
                                stringResource(R.string.ui_plaidbankbalancescard_connected_refresh),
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
                                stringResource(
                                    R.string.ui_plaidbankbalancescard_updated,
                                    plaidTime(item.refreshedAtMillis),
                                )
                            } else {
                                stringResource(R.string.ui_plaidbankbalancescard_not_refreshed)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(
                            enabled = !linked.isLoading,
                            onClick = { disconnecting = item.itemId },
                        ) {
                            Text(
                                stringResource(
                                    R.string.ui_plaidbankbalancescard_disconnect_named,
                                    item.institutionName,
                                ),
                            )
                        }
                    }
                }
                if (eligibleAccounts.size != linked.items.sumOf { it.accounts.size }) {
                    Text(
                        stringResource(R.string.ui_plaidbankbalancescard_eligible_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (staleAssignments.isNotEmpty()) {
                    Text(
                        stringResource(
                            if (staleAssignments.size == 1) {
                                R.string.ui_plaidbankbalancescard_stale_one
                            } else {
                                R.string.ui_plaidbankbalancescard_stale_many
                            },
                            staleAssignments.size,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (assignedAccounts.isEmpty() && eligibleAccounts.isNotEmpty()) {
                    Text(
                        stringResource(R.string.ui_plaidbankbalancescard_assign_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (assignedBalanceMissing) {
                    Text(
                        stringResource(R.string.ui_plaidbankbalancescard_missing_balance_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (assignedAccounts.isNotEmpty()) {
                    Text(
                        stringResource(R.string.ui_plaidbankbalancescard_assignment_change_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            val openConnectFailed = stringResource(R.string.ui_plaidbankbalancescard_open_connect_failed)
            val startLinkFailed = stringResource(R.string.ui_plaidbankbalancescard_start_link_failed)
            val refreshFailed = stringResource(R.string.ui_plaidbankbalancescard_refresh_failed)
            val refreshedOneTemplate = stringResource(R.string.ui_plaidbankbalancescard_refreshed_one)
            val refreshedManyTemplate = stringResource(R.string.ui_plaidbankbalancescard_refreshed_many)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        scope.launch {
                            try {
                                val token = controller.createLinkToken()
                                val activity = context.findActivity()
                                    ?: error(openConnectFailed)
                                val configuration = linkTokenConfiguration { this.token = token }
                                val session = Plaid.createPlaidLinkSession(activity, configuration)
                                linkLauncher.launch(session)
                            } catch (error: Exception) {
                                onMessage(error.message ?: startLinkFailed)
                            }
                        }
                    },
                    enabled = linked.hasGateToken && !linked.isLoading && !linked.isLocked,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        if (linked.isLoading) stringResource(R.string.ui_plaidbankbalancescard_working)
                        else stringResource(R.string.ui_plaidbankbalancescard_connect_bank),
                    )
                }
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            runCatching { controller.refreshBalances() }
                                .onSuccess { (updated, _) ->
                                    onMessage(
                                        String.format(
                                            Locale.getDefault(),
                                            if (updated == 1) refreshedOneTemplate else refreshedManyTemplate,
                                            updated,
                                        ),
                                    )
                                }
                                .onFailure { onMessage(it.message ?: refreshFailed) }
                        }
                    },
                    enabled = linked.items.isNotEmpty() && !linked.isLoading && !linked.isLocked,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        if (linked.isLoading) stringResource(R.string.ui_plaidbankbalancescard_refreshing)
                        else stringResource(R.string.ui_balancesscreen_refresh_balances),
                    )
                }
            }

            if (assignedAccounts.isNotEmpty() && balancesToApply.isEmpty() && !assignedBalanceMissing && !linked.isLoading) {
                Text(
                    stringResource(R.string.ui_plaidbankbalancescard_refresh_all_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (review != null) {
                val count = review.changes.size
                Text(
                    if (count == 1) {
                        stringResource(R.string.ui_plaidbankbalancescard_one_balance_will_change)
                    } else {
                        stringResource(R.string.ui_plaidbankbalancescard_many_balances_will_change, count)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedButton(
                    onClick = { reviewedBalances = review },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.ui_plaidbankbalancescard_review_balance_changes)) }
            } else if (balancesToApply.isNotEmpty() && staleAssignments.isEmpty()) {
                Text(
                    stringResource(R.string.ui_plaidbankbalancescard_up_to_date),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }

    val addedLinkedTemplate = stringResource(R.string.ui_plaidbankbalancescard_account_added_linked)
    val addedErrorTemplate = stringResource(R.string.ui_plaidbankbalancescard_account_added_error)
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
                        if (error == null) {
                            String.format(
                                Locale.getDefault(),
                                addedLinkedTemplate,
                                clean,
                                target.plaidName,
                            )
                        } else {
                            String.format(Locale.getDefault(), addedErrorTemplate, clean, error)
                        },
                    )
                    addingFor = null
                }
                added
            },
        )
    }

    val workerSaved = stringResource(R.string.ui_plaidbankbalancescard_worker_saved)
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
                    onMessage(workerSaved)
                }
                error
            },
        )
    }

    val disconnected = stringResource(R.string.ui_plaidbankbalancescard_disconnected)
    val disconnectFailed = stringResource(R.string.ui_plaidbankbalancescard_disconnect_failed)
    val disconnectTarget = linked.items.firstOrNull { it.itemId == disconnecting }
    if (disconnectTarget != null) {
        AlertDialog(
            onDismissRequest = { disconnecting = null },
            title = {
                Text(
                    stringResource(
                        R.string.ui_plaidbankbalancescard_disconnect_title,
                        disconnectTarget.institutionName,
                    ),
                )
            },
            text = {
                Text(stringResource(R.string.ui_plaidbankbalancescard_disconnect_note))
            },
            confirmButton = {
                TextButton(
                    enabled = !linked.isLoading,
                    onClick = {
                        val itemId = disconnectTarget.itemId
                        disconnecting = null
                        scope.launch {
                            runCatching { controller.disconnect(itemId) }
                                .onSuccess { onMessage(disconnected) }
                                .onFailure { onMessage(it.message ?: disconnectFailed) }
                        }
                    },
                ) { Text(stringResource(R.string.ui_plaidbankbalancescard_disconnect)) }
            },
            dismissButton = { TextButton(onClick = { disconnecting = null }) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
        )
    }

    val balancesChanged = stringResource(R.string.ui_plaidbankbalancescard_balances_changed)
    val synced = stringResource(R.string.ui_plaidbankbalancescard_synced)
    val syncFailed = stringResource(R.string.ui_plaidbankbalancescard_sync_failed)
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
                        stringResource(R.string.ui_plaidbankbalancescard_review_note),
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
                            Text(
                                stringResource(
                                    R.string.ui_plaidbankbalancescard_in_money_now,
                                    Money.format(change.previousCents),
                                ),
                            )
                            Text(
                                stringResource(
                                    R.string.ui_plaidbankbalancescard_after_sync,
                                    Money.format(change.newCents),
                                ),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    reviewedBalances = null
                    if (controller.state.value.moneySyncReview(state.visibleAccounts(), state::balance) != reviewed) {
                        onMessage(balancesChanged)
                    } else if (actions.setBalances(reviewed.replacements)) {
                        onMessage(synced)
                    } else {
                        onMessage(syncFailed)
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
        val unavailable = stringResource(R.string.ui_plaidbankbalancescard_unavailable)
        val available = account.availableCents?.let { plaidAmount(it, account.currencyCode) } ?: unavailable
        val current = account.currentCents?.let { plaidAmount(it, account.currencyCode) } ?: unavailable
        Text(
            stringResource(
                R.string.ui_plaidbankbalancescard_available_current,
                available,
                current,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (eligible) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.ui_plaidbankbalancescard_money_balance),
                    style = MaterialTheme.typography.labelMedium,
                )
                Spacer(Modifier.weight(1f))
                Box {
                    OutlinedButton(enabled = assignmentsEnabled, onClick = { expanded = true }) {
                        Text(
                            assignedLive?.displayLabel
                                ?: stringResource(R.string.ui_plaidbankbalancescard_plaid_only),
                        )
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
                ) {
                    Text(
                        stringResource(
                            R.string.ui_plaidbankbalancescard_link_to,
                            suggested.displayLabel,
                        ),
                    )
                }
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
            Column(
                modifier = Modifier.scrollDialogContent(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    stringResource(R.string.ui_plaidbankbalancescard_connection_note),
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
                        Text(
                            if (linked.hasGateToken) {
                                stringResource(R.string.ui_plaidbankbalancescard_keep_key_hint)
                            } else {
                                stringResource(R.string.ui_plaidbankbalancescard_paste_key_hint)
                            },
                        )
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

@Composable
private fun plaidTime(millis: Long): String {
    val locale = LocalConfiguration.current.locales[0] ?: Locale.ROOT
    val formatted = runCatching {
        DateTimeFormatter.ofPattern("MMM d, h:mm a", locale)
            .withZone(ZoneId.systemDefault())
            .format(Instant.ofEpochMilli(millis))
    }.getOrNull()
    return formatted ?: stringResource(R.string.ui_plaidbankbalancescard_recently)
}

@Composable
private fun plaidAmount(cents: Long, currencyCode: String?): String {
    if (currencyCode.equals("USD", ignoreCase = true)) return Money.format(cents)
    val currencyLabel = currencyCode ?: stringResource(R.string.ui_plaidbankbalancescard_currency)
    return stringResource(
        R.string.ui_plaidbankbalancescard_currency_amount,
        currencyLabel,
        Money.plain(cents),
    )
}
