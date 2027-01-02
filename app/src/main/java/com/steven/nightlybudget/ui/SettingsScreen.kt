package com.steven.nightlybudget.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import com.steven.nightlybudget.ui.icons.AppIcons as Icons
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.content.ContextCompat
import androidx.core.app.NotificationManagerCompat
import android.provider.Settings as AndroidSettings
import com.steven.nightlybudget.BuildConfig
import com.steven.nightlybudget.data.AppLog
import com.steven.nightlybudget.data.Diagnostics
import com.steven.nightlybudget.data.BackupSeal
import com.steven.nightlybudget.data.BackupFolder
import com.steven.nightlybudget.data.BudgetStore
import com.steven.nightlybudget.domain.BackupDiff
import com.steven.nightlybudget.domain.BackupHealth
import com.steven.nightlybudget.domain.BillingUiState
import com.steven.nightlybudget.data.GeminiKey
import com.steven.nightlybudget.data.PlayBillingGateway
import com.steven.nightlybudget.data.WidgetLog
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.AutoTransfer
import com.steven.nightlybudget.domain.AutoTransfers
import com.steven.nightlybudget.domain.Coach
import com.steven.nightlybudget.domain.CsvExport
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.PayoutTiming
import com.steven.nightlybudget.domain.ProFeature
import com.steven.nightlybudget.domain.ProPlan
import com.steven.nightlybudget.domain.SettingsSearch
import com.steven.nightlybudget.domain.SettingsDestination
import com.steven.nightlybudget.domain.SettingsNavigation
import com.steven.nightlybudget.domain.ShiftAttribution
import com.steven.nightlybudget.domain.ShiftSchedule
import com.steven.nightlybudget.domain.ShiftWindow
import com.steven.nightlybudget.domain.TargetEngine
import com.steven.nightlybudget.domain.ThemeMode
import com.steven.nightlybudget.domain.Tier
import com.steven.nightlybudget.reminders.Reminders
import java.time.format.TextStyle
import com.steven.nightlybudget.reminders.TonightTileService
import com.steven.nightlybudget.widget.WidgetUpdater
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.DayOfWeek
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.res.stringResource
import com.steven.nightlybudget.R

private enum class NotificationSetting { REMINDER, PACE, LIVE, NUDGE, PAYOUT, TAX, BILL, WEEKLY }

@Composable
private fun AppearanceSwitch(
    title: String,
    description: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

/**
 * Everything that used to stretch Plan, Money and the walkthrough into long pages: shift timing,
 * alerts, privacy, restore points, exports and diagnostics. Daily screens stay about the night.
 */
@OptIn(ExperimentalLayoutApi::class)

@Composable
fun SettingsScreen(
    state: AppState,
    actions: AppActions,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** What the chrome (app bar above, nav capsule below) covers, so the list can run under it. */
    chromePadding: PaddingValues = PaddingValues(),
    /** Reports an account change with an Undo action instead of a plain message. */
    onUndo: (String, () -> Unit) -> Unit = { text, _ -> onMessage(text) },
    /** Bumped by the app when a locked option asks to open Plan & options. */
    optionsRequest: Int = 0,
    onOptionsRequestHandled: () -> Unit = {},
    today: java.time.LocalDate = Dates.nightDateAt(state.settings),
) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0] ?: Locale.ROOT
    val clipboard = LocalClipboard.current
    val clipboardScope = rememberCoroutineScope()
    val notificationsOffMessage = stringResource(R.string.ui_settingsscreen_notifications_off_message)
    val csvSavedMessage = stringResource(R.string.ui_settingsscreen_csv_saved)
    val csvSaveFailedMessage = stringResource(R.string.ui_settingsscreen_could_not_save_csv)
    val backupSavedMessage = stringResource(R.string.ui_settingsscreen_backup_saved)
    val backupSaveFailedMessage = stringResource(R.string.ui_settingsscreen_could_not_save_backup)
    val fileReadFailedMessage = stringResource(R.string.ui_settingsscreen_file_could_not_be_read)
    val notBackupMessage = stringResource(R.string.ui_settingsscreen_file_not_gig_budget_backup)
    val sealedBackupSavedMessage = stringResource(R.string.ui_settingsscreen_sealed_backup_saved)
    var showWalkthrough by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var confirmErase by remember { mutableStateOf(false) }
    var refresh by remember { mutableStateOf(0) }
    val snapshots = remember(refresh) { BudgetStore.snapshots(context) }
    val logTail = remember(refresh) { AppLog.tail(context, 6) }
    val keyPresent = remember(refresh) { GeminiKey.read(context) != null }
    // Restoring is a decision: the summary is shown first, and a sealed file asks for its passphrase.
    var previewing by remember { mutableStateOf<BudgetStore.SnapshotInfo?>(null) }
    var sealingExport by remember { mutableStateOf(false) }
    var sealedText by remember { mutableStateOf<String?>(null) }
    var sealedImport by remember { mutableStateOf<String?>(null) }
    var passphraseError by remember { mutableStateOf<String?>(null) }
    val quarantined = remember(refresh) { BudgetStore.quarantined(context) }
    // An import is a decision too: the file's own counts are shown before anything is replaced.
    var importPreview by remember { mutableStateOf<AppState?>(null) }
    var importDiff by remember { mutableStateOf<BackupDiff?>(null) }
    var undoPoint by remember { mutableStateOf(BudgetStore.undoPoint(context)) }
    var pinTick by remember { mutableStateOf(0) }
    var folderPassphrase by remember { mutableStateOf(false) }
    var pickingShiftStart by remember { mutableStateOf(false) }
    var pickingShiftEnd by remember { mutableStateOf(false) }
    var editingNightDay by remember { mutableStateOf<DayOfWeek?>(null) }
    var copyingShiftTimes by remember { mutableStateOf(false) }
    var copyShiftFrom by remember { mutableStateOf(DayOfWeek.MONDAY) }
    var copyShiftTo by remember { mutableStateOf<Set<DayOfWeek>>(emptySet()) }
    var pickingCutoffTime by remember { mutableStateOf(false) }
    var pendingShiftEndMinute by remember { mutableStateOf<Int?>(null) }
    var pendingNightShiftWindow by remember { mutableStateOf<Pair<DayOfWeek, ShiftWindow>?>(null) }
    var pendingCutoffMinute by remember { mutableStateOf<Int?>(null) }
    var confirmingShiftEndChange by remember { mutableStateOf(false) }
    var confirmingPassedShiftEnd by remember { mutableStateOf(false) }
    var shiftWindowError by remember { mutableStateOf<String?>(null) }
    val backupFolderSet = remember(refresh, folderPassphrase) { BackupFolder.isSetUp(context) }

    // Keep the long settings page folded on entry; the first row still shows the cutoff and default shift.
    var openSection by rememberSaveable { mutableStateOf<String?>(null) }
    var destination by rememberSaveable { mutableStateOf<String?>(null) }
    val itemIndices = remember { mutableMapOf<String, Int>() }

    // The budget night the cards read: the tax quarter, the service estimate and the cost per mile
    // all agree with what Tonight and Plan call today.

    // Search over the fold-outs: a match opens its group instead of leaving the driver to scroll.
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val searchResults = remember(searchQuery) { SettingsSearch.find(searchQuery) }
    val listState = rememberLazyListState()
    BackHandler(enabled = destination != null) {
        destination = null
        openSection = null
        clipboardScope.launch { listState.scrollToItem(0) }
    }

    // The weekly sealed copy's test and write run off the main thread and report back here.
    var backupBusy by remember { mutableStateOf(false) }
    var backupMessage by remember { mutableStateOf<String?>(null) }

    // The storefront loads offers when opened. Foreground ownership is checked separately in
    // BudgetApp, so access stays current even if Settings is never opened.
    var billingState by remember { mutableStateOf<BillingUiState>(BillingUiState.Loading) }
    val latestState by rememberUpdatedState(state)
    val billingGateway = remember {
        PlayBillingGateway(
            context = context,
            currentEntitlements = { latestState.settings.entitlements },
            onState = { billingState = it },
            onGrant = { grant ->
                actions.applyEntitlements(grant.tier, grant.permanent, grant.trialEndsAtMillis)
            },
        )
    }
    LaunchedEffect(openSection == "options") {
        if (openSection == "options") billingGateway.start()
    }
    DisposableEffect(Unit) { onDispose { billingGateway.close() } }

    fun jumpToSection(key: String, itemKey: String = "$key-header") {
        searchQuery = ""
        destination = SettingsDestination.forSection(key)?.name
        openSection = key
        clipboardScope.launch {
            // Wait for the selected destination and its controls to enter the list.
            withFrameNanos { }
            withFrameNanos { }
            val index = itemIndices[itemKey] ?: itemIndices["$key-header"] ?: 0
            listState.scrollToItem(index)
        }
    }

    // A locked option elsewhere in the app sends the driver straight to the plans.
    LaunchedEffect(optionsRequest) {
        if (optionsRequest > 0) {
            jumpToSection("options")
            onOptionsRequestHandled()
        }
    }

    // Turning an alert on is the moment the driver expects it to work. The permission used to be
    // asked for only at launch, and only if a setting was already on — so switching the reminder on
    // later armed the alarm and then posted nothing at all, because Android drops a notification
    // from an app it has not allowed rather than raising an error.
    fun hasNotificationPermission(): Boolean =
        (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    var notificationsAllowed by remember { mutableStateOf(hasNotificationPermission()) }
    var settingAfterPermission by remember { mutableStateOf<NotificationSetting?>(null) }
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        // The prompt can return "granted" while Android still blocks this app's notifications in
        // system settings. Check the real state before turning a switch on.
        val allowed = granted && hasNotificationPermission()
        notificationsAllowed = allowed
        val setting = settingAfterPermission
        settingAfterPermission = null
        if (allowed) {
            when (setting) {
                NotificationSetting.REMINDER -> actions.setRemindersEnabled(true)
                NotificationSetting.PACE -> actions.setPaceAlertEnabled(true)
                NotificationSetting.LIVE -> actions.setLiveNotificationEnabled(true)
                NotificationSetting.NUDGE -> actions.setLogNudgeEnabled(true)
                NotificationSetting.PAYOUT -> actions.setPayoutReminderEnabled(true)
                NotificationSetting.TAX -> actions.setTaxReminderEnabled(true)
                NotificationSetting.BILL -> actions.setBillReminderEnabled(true)
                NotificationSetting.WEEKLY -> actions.setWeeklyRecapEnabled(true)
                null -> Unit
            }
        } else if (setting != null) {
            onMessage(notificationsOffMessage)
        }
    }
    val notificationSettings = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        notificationsAllowed = hasNotificationPermission()
    }
    fun enableNotification(setting: NotificationSetting) {
        if (hasNotificationPermission()) {
            notificationsAllowed = true
            when (setting) {
                NotificationSetting.REMINDER -> actions.setRemindersEnabled(true)
                NotificationSetting.PACE -> actions.setPaceAlertEnabled(true)
                NotificationSetting.LIVE -> actions.setLiveNotificationEnabled(true)
                NotificationSetting.NUDGE -> actions.setLogNudgeEnabled(true)
                NotificationSetting.PAYOUT -> actions.setPayoutReminderEnabled(true)
                NotificationSetting.TAX -> actions.setTaxReminderEnabled(true)
                NotificationSetting.BILL -> actions.setBillReminderEnabled(true)
                NotificationSetting.WEEKLY -> actions.setWeeklyRecapEnabled(true)
            }
        } else {
            settingAfterPermission = setting
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val shiftEndInvalidLengthMessage = stringResource(
        R.string.ui_settingsscreen_shift_end_invalid_length,
    )
    val shiftEndSavedTemplate = stringResource(R.string.ui_settingsscreen_shift_end_saved)
    fun requestShiftEndChange(minuteOfDay: Int) {
        val minute = minuteOfDay.coerceIn(0, 1_439)
        val length = (minute - state.settings.startMinuteOfDay + 1_440) % 1_440
        if (length !in 60..720) {
            shiftWindowError = shiftEndInvalidLengthMessage
            return
        }
        shiftWindowError = null
        if (state.activeShiftStartedAt != null) {
            pendingShiftEndMinute = minute
            confirmingShiftEndChange = true
        } else {
            actions.setShiftEndTime(minute)
            onMessage(
                String.format(
                    Locale.getDefault(),
                    shiftEndSavedTemplate,
                    Dates.clockLabel(java.time.LocalTime.of(minute / 60, minute % 60)),
                ),
            )
        }
    }

    val folderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        BackupFolder.setFolder(context, uri)
        folderPassphrase = true
        refresh++
    }

    val csvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val ok = runCatching {
            context.contentResolver.openOutputStream(uri)?.use {
                it.write(CsvExport.all(state).toByteArray())
            } ?: error("no stream")
        }.isSuccess
        onMessage(if (ok) csvSavedMessage else csvSaveFailedMessage)
    }
    val backupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val ok = runCatching {
            context.contentResolver.openOutputStream(uri)?.use {
                it.write(BudgetStore.encode(state).toString().toByteArray())
            } ?: error("no stream")
        }.isSuccess
        onMessage(if (ok) backupSavedMessage else backupSaveFailedMessage)
    }
    val restoreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull()
        if (text == null) {
            onMessage(fileReadFailedMessage)
            return@rememberLauncherForActivityResult
        }
        // A sealed export is still a JSON file, so Restore opens it and asks for the passphrase.
        if (BackupSeal.isSealed(text)) {
            passphraseError = null
            sealedImport = text
            return@rememberLauncherForActivityResult
        }
        val restored = runCatching { BudgetStore.decodeBackup(JSONObject(text)) }.getOrNull()
        if (restored == null) {
            onMessage(notBackupMessage)
            return@rememberLauncherForActivityResult
        }
        importDiff = BackupDiff.between(state, restored)
        importPreview = restored
    }
    val sealedLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val text = sealedText
        sealedText = null
        if (uri == null || text == null) return@rememberLauncherForActivityResult
        val ok = runCatching {
            context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
                ?: error("no stream")
        }.isSuccess
        onMessage(if (ok) sealedBackupSavedMessage else backupSaveFailedMessage)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        state = listState,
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
        itemIndices.clear()
        var nextIndex = 0
        fun settingItem(key: String, content: @Composable LazyItemScope.() -> Unit) {
            val section = SettingsNavigation.sectionForItem(key)
            val group = section?.let { SettingsDestination.forSection(it) }
            if (key !in SettingsNavigation.globalItems && group?.name != destination) return
            itemIndices[key] = nextIndex++
            item(key = key) {
                Box(Modifier.fillMaxWidth().testTag("settings-control-$key"), propagateMinConstraints = true) {
                    content()
                }
            }
        }
        itemIndices["settings-search"] = nextIndex++
        item(key = "settings-search") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BudgetField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text(stringResource(R.string.ui_settingsscreen_find_a_setting)) },
                    placeholder = { Text(stringResource(R.string.ui_settingsscreen_cutoff_backup_tax_service)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    fieldModifier = Modifier.testTag("settings-search"),
                )
                if (searchQuery.isNotBlank()) {
                    TextButton(
                        onClick = { searchQuery = "" },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text(stringResource(R.string.ui_components_clear)) }
                }
            }
        }
        if (searchQuery.isNotBlank()) {
            settingItem(key = "settings-search-results") {
                val noSettingMatchesTemplate = stringResource(
                    R.string.ui_settingsscreen_no_setting_matches,
                )
                PanelCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        if (searchResults.isEmpty()) {
                            Text(
                                String.format(
                                    locale,
                                    noSettingMatchesTemplate,
                                    searchQuery.trim(),
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            searchResults.forEach { result ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("settings-result-${result.title}")
                                        .clickable(role = Role.Button) {
                                            jumpToSection(result.sectionKey, result.itemKey)
                                        }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(result.title, style = MaterialTheme.typography.bodyLarge)
                                        Text(
                                            result.sectionTitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        settingItem(key = "settings-destination") {
            if (destination == null) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SettingsDestination.entries.forEach { group ->
                        OutlinedButton(
                            onClick = {
                                destination = group.name
                                openSection = if (group == SettingsDestination.PRO) "options" else null
                                clipboardScope.launch { listState.scrollToItem(0) }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(group.label, modifier = Modifier.fillMaxWidth()) }
                    }
                }
            } else {
                TextButton(onClick = {
                    destination = null
                    openSection = null
                    clipboardScope.launch { listState.scrollToItem(0) }
                }) { Text(com.steven.nightlybudget.domain.DomainText.t("All settings", "Todos los ajustes")) }
            }
        }

        settingItem(key = "shift-header") {
            CollapsibleHeader(
                title = stringResource(R.string.ui_settingsscreen_shift_schedule_title),
                summary = if (state.settings.nightCutoffFollowsShiftEnd) {
                    stringResource(
                        R.string.ui_settingsscreen_cutoff_follows_shift_end_summary,
                        state.settings.shiftWindowLabel,
                    )
                } else {
                    stringResource(
                        R.string.ui_settingsscreen_budget_night_ends_summary,
                        Dates.clockLabel(state.settings.cutoffTime),
                        state.settings.shiftWindowLabel,
                    )
                },
                open = openSection == "shift",
                onToggle = { openSection = if (openSection == "shift") null else "shift" },
            )
        }
        // Shift schedule and cutoff
        if (openSection == "shift") {
        settingItem(key = "shift") {
            PanelCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(
                        stringResource(R.string.ui_settingsscreen_default_shift_window),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        stringResource(R.string.ui_settingsscreen_shift_window_help),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { pickingShiftStart = true },
                            modifier = Modifier.weight(1f),
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    stringResource(R.string.ui_settingsscreen_starts),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                                Text(Dates.clockLabel(state.settings.shiftStartTime))
                            }
                        }
                        OutlinedButton(
                            onClick = { pickingShiftEnd = true },
                            modifier = Modifier.weight(1f),
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    stringResource(R.string.ui_settingsscreen_ends),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                                Text(Dates.clockLabel(state.settings.shiftEndTime))
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(
                            R.string.ui_settingsscreen_shift_window_summary,
                            state.settings.shiftWindowLabel,
                            Coach.shiftHoursLabel(state.settings.shiftWindowMinutes),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.ui_settingsscreen_day_cutoff),
                                style = MaterialTheme.typography.labelMedium,
                            )
                            Text(
                                stringResource(
                                    R.string.ui_settingsscreen_next_budget_night_starts,
                                    settingsDateTime(
                                        ShiftSchedule.nextBudgetBoundaryAfterMillis(settings = state.settings),
                                    ),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        OutlinedButton(
                            onClick = { pickingCutoffTime = true },
                            enabled = !state.settings.nightCutoffFollowsShiftEnd,
                        ) { Text(Dates.clockLabel(state.settings.cutoffTime)) }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.ui_settingsscreen_use_shift_end_as_cutoff),
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = state.settings.nightCutoffFollowsShiftEnd,
                            onCheckedChange = actions::setCutoffFollowsShiftEnd,
                        )
                    }
                    Text(
                        stringResource(R.string.ui_settingsscreen_cutoff_assigns_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.ui_planscreen_driving_days), style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DayOfWeek.entries.forEach { day ->
                            FilterChip(
                                selected = day in state.settings.drivingDays,
                                onClick = { actions.toggleDrivingDay(day) },
                                label = { Text(day.getDisplayName(TextStyle.SHORT, locale).take(3)) },
                            )
                        }
                    }
                    EditableMoneyField(
                        label = stringResource(R.string.ui_planscreen_gas_per_shift),
                        cents = state.settings.gasAllowanceCents,
                        onCommit = { actions.setAllowances(it, state.settings.foodAllowanceCents) },
                    )
                    EditableMoneyField(
                        label = stringResource(R.string.ui_planscreen_food_per_shift),
                        cents = state.settings.foodAllowanceCents,
                        onCommit = { actions.setAllowances(state.settings.gasAllowanceCents, it) },
                    )
                    Spacer(Modifier.height(12.dp))
                    FormSection(
                        title = stringResource(R.string.ui_settingsscreen_per_night_hours),
                        summary = if (shiftWindowError != null) {
                            stringResource(R.string.ui_settingsscreen_shift_time_range_summary)
                        } else {
                            stringResource(R.string.ui_settingsscreen_per_night_hours_summary)
                        },
                        initiallyExpanded = false,
                    ) {
                        Text(
                            stringResource(R.string.ui_settingsscreen_per_night_hours_help),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(onClick = {
                            copyShiftFrom = Dates.nightDateAt(state.settings).dayOfWeek
                            copyShiftTo = emptySet()
                            copyingShiftTimes = true
                        }) { Text(stringResource(R.string.ui_settingsscreen_copy_times_to_other_nights)) }
                        DayOfWeek.entries.forEach { day ->
                            val window = state.settings.shiftWindowFor(
                                java.time.LocalDate.now().with(java.time.temporal.TemporalAdjusters.nextOrSame(day)),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    day.getDisplayName(TextStyle.SHORT, locale),
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                                OutlinedButton(
                                    onClick = {
                                        pendingShiftEndMinute = null
                                        editingNightDay = day
                                        pickingShiftStart = true
                                    },
                                    modifier = Modifier.weight(1.35f),
                                ) { Text(Dates.clockLabel(LocalTime.of(window.startMinuteOfDay / 60, window.startMinuteOfDay % 60))) }
                                Text(
                                    stringResource(R.string.ui_settingsscreen_to),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                OutlinedButton(
                                    onClick = {
                                        pendingShiftEndMinute = null
                                        editingNightDay = day
                                        pickingShiftEnd = true
                                    },
                                    modifier = Modifier.weight(1.35f),
                                ) { Text(Dates.clockLabel(LocalTime.of(window.endMinuteOfDay / 60, window.endMinuteOfDay % 60))) }
                            }
                        }
                    }
                    val shownEndAt = state.activeShiftEndAtMillis.takeIf {
                        state.activeShiftStartedAt != null && it > 0L
                    } ?: ShiftSchedule.nextEndAtMillis(System.currentTimeMillis(), state.settings)
                    Text(
                        stringResource(
                            if (state.activeShiftStartedAt != null) {
                                R.string.ui_settingsscreen_shift_ends_now
                            } else {
                                R.string.ui_settingsscreen_next_shift_ends
                            },
                            settingsDateTime(shownEndAt),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val upcomingNight = Dates.nightDateAt(state.settings)
                    val windowMinutes = state.settings.shiftMinutesFor(upcomingNight)
                    if (windowMinutes !in 60..720) {
                        Text(
                            stringResource(
                                R.string.ui_settingsscreen_choose_shift_times_for_day,
                                upcomingNight.dayOfWeek.getDisplayName(TextStyle.FULL, locale),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    shiftWindowError?.let { error ->
                        Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    val exactAlarmsAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                        context.getSystemService(android.app.AlarmManager::class.java)?.canScheduleExactAlarms() == true
                    if (!exactAlarmsAllowed) {
                        val openAlarmSettingsMessage = stringResource(
                            R.string.ui_settingsscreen_open_alarm_settings_message,
                        )
                        Text(
                            stringResource(R.string.ui_settingsscreen_exact_alarm_delay_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(AndroidSettings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                                        .setData(android.net.Uri.parse("package:${context.packageName}")),
                                )
                            }.onFailure { onMessage(openAlarmSettingsMessage) }
                        }) { Text(stringResource(R.string.ui_settingsscreen_allow_exact_alarms)) }
                    }
                    FormSection(
                        title = stringResource(R.string.ui_settingsscreen_quick_shift_length),
                        summary = stringResource(R.string.ui_settingsscreen_quick_shift_length_summary),
                        initiallyExpanded = false,
                    ) {
                        Text(
                            stringResource(R.string.ui_settingsscreen_quick_shift_length_help),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(4.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(240, 300, 360, 420, 480, 600, 720).forEach { minutes ->
                                val suggestedEnd = (state.settings.startMinuteOfDay + minutes) % 1_440
                                FilterChip(
                                    selected = state.settings.shiftMinutes == minutes,
                                    onClick = { requestShiftEndChange(suggestedEnd) },
                                    label = {
                                        Text(
                                            stringResource(
                                                R.string.ui_settingsscreen_hours_short,
                                                Coach.shiftHoursLabel(minutes),
                                            ),
                                        )
                                    },
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                }
            }
        }

        }

        settingItem(key = "floor-header") {
            CollapsibleHeader(
                title = stringResource(R.string.ui_settingsscreen_hourly_earning_floor),
                summary = if (state.settings.nightFloorCents > 0L) {
                    stringResource(
                        R.string.ui_settingsscreen_per_hour,
                        Money.format(state.settings.nightFloorCents),
                    )
                } else {
                    stringResource(R.string.ui_settingsscreen_no_hourly_floor)
                },
                open = openSection == "floor",
                onToggle = { openSection = if (openSection == "floor") null else "floor" },
            )
        }
        if (openSection == "floor") {
        settingItem(key = "floor") {
            PanelCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        stringResource(R.string.ui_settingsscreen_what_an_hour_is_worth),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        stringResource(R.string.ui_settingsscreen_floor_help),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    EditableMoneyField(
                        label = stringResource(R.string.ui_settingsscreen_your_floor_per_hour),
                        cents = state.settings.nightFloorCents,
                        onCommit = { actions.setNightFloor(it) },
                    )
                    Text(
                        stringResource(
                            if (state.settings.nightFloorCents > 0L) {
                                R.string.ui_settingsscreen_floor_on_note
                            } else {
                                R.string.ui_settingsscreen_floor_off_note
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        }

        settingItem(key = "alerts-header") {
            val payoutDayAlert = stringResource(R.string.ui_settingsscreen_payout_day)
            val taxDeadlineAlert = stringResource(R.string.ui_settingsscreen_tax_deadline)
            val billDueAlert = stringResource(R.string.ui_settingsscreen_bill_due)
            val weeklySummaryAlert = stringResource(R.string.ui_settingsscreen_weekly_summary)
            val shiftReminderAlert = stringResource(R.string.ui_settingsscreen_shift_reminder)
            val paceWarningAlert = stringResource(R.string.ui_settingsscreen_pace_warning)
            val liveNumberAlert = stringResource(R.string.ui_settingsscreen_live_number)
            val allAlertsOff = stringResource(R.string.ui_settingsscreen_all_alerts_off)
            CollapsibleHeader(
                title = stringResource(R.string.ui_settingsscreen_alerts_live_title),
                summary = if (!notificationsAllowed) {
                    stringResource(R.string.ui_settingsscreen_notifications_blocked)
                } else {
                    listOfNotNull(
                        shiftReminderAlert.takeIf { state.settings.remindersEnabled },
                        paceWarningAlert.takeIf { state.settings.paceAlertEnabled },
                        liveNumberAlert.takeIf { state.settings.liveNotificationEnabled },
                        payoutDayAlert.takeIf { state.settings.payoutReminderEnabled },
                        taxDeadlineAlert.takeIf { state.settings.taxReminderEnabled },
                        billDueAlert.takeIf { state.settings.billReminderEnabled },
                        weeklySummaryAlert.takeIf { state.settings.weeklyRecapEnabled },
                    ).ifEmpty { listOf(allAlertsOff) }.joinToString(" · ")
                },
                open = openSection == "alerts",
                onToggle = { openSection = if (openSection == "alerts") null else "alerts" },
            )
        }
        if (openSection == "alerts") {
        if (!notificationsAllowed) {
            settingItem(key = "notification-permission") {
                PanelCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text(
                            stringResource(R.string.ui_settingsscreen_notifications_off_title),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            stringResource(R.string.ui_settingsscreen_notifications_off_help),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(onClick = {
                            notificationSettings.launch(
                                Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName),
                            )
                        }) { Text(stringResource(R.string.ui_settingsscreen_open_notification_settings)) }
                    }
                }
            }
        }

        settingItem(key = "reminder") {
            val shiftReminderLabel = stringResource(R.string.ui_settingsscreen_shift_reminder)
            PanelCard(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(shiftReminderLabel, style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(R.string.ui_settingsscreen_shift_reminder_help),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = state.settings.remindersEnabled,
                        modifier = Modifier.semantics { contentDescription = shiftReminderLabel },
                        onCheckedChange = { enabled ->
                            if (enabled) enableNotification(NotificationSetting.REMINDER)
                            else actions.setRemindersEnabled(false)
                        },
                    )
                }
            }
        }

        settingItem(key = "pace") {
            val midShiftWarningLabel = stringResource(R.string.ui_settingsscreen_mid_shift_warning)
            PanelCard(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(midShiftWarningLabel, style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(R.string.ui_settingsscreen_mid_shift_warning_help),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = state.settings.paceAlertEnabled,
                        modifier = Modifier.semantics { contentDescription = midShiftWarningLabel },
                        onCheckedChange = { enabled ->
                            if (enabled) enableNotification(NotificationSetting.PACE)
                            else actions.setPaceAlertEnabled(false)
                        },
                    )
                }
                if (state.settings.paceAlertEnabled) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        (0..23).forEach { hour ->
                            FilterChip(
                                selected = state.settings.paceAlertHour == hour,
                                onClick = { actions.setPaceAlertHour(hour) },
                                label = { Text(settingsClock(hour)) },
                            )
                        }
                    }
                }
            }
        }

        settingItem(key = "live") {
            val liveNumberTitle = stringResource(R.string.ui_settingsscreen_live_number_title)
            val liveNumberNotification = stringResource(
                R.string.ui_settingsscreen_live_number_notification,
            )
            PanelCard(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(liveNumberTitle, style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(R.string.ui_settingsscreen_live_number_help),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = state.settings.liveNotificationEnabled,
                        modifier = Modifier.semantics { contentDescription = liveNumberNotification },
                        onCheckedChange = { enabled ->
                            if (enabled) enableNotification(NotificationSetting.LIVE)
                            else actions.setLiveNotificationEnabled(false)
                        },
                    )
                }
            }
        }

        settingItem(key = "log-nudge") {
            val logMissingNightLabel = stringResource(R.string.ui_settingsscreen_log_missing_night)
            PanelCard(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(logMissingNightLabel, style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(R.string.ui_settingsscreen_log_missing_night_help),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = state.settings.logNudgeEnabled,
                        modifier = Modifier.semantics {
                            contentDescription = logMissingNightLabel
                        },
                        onCheckedChange = { enabled ->
                            if (enabled) enableNotification(NotificationSetting.NUDGE)
                            else actions.setLogNudgeEnabled(false)
                        },
                    )
                }
            }
        }

        settingItem(key = "payout-reminder") {
            val reminderLabel = stringResource(R.string.ui_settingsscreen_payout_day_reminder)
            PanelCard(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(reminderLabel, style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(R.string.ui_settingsscreen_payout_day_reminder_detail),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = state.settings.payoutReminderEnabled,
                        modifier = Modifier.semantics {
                            contentDescription = reminderLabel
                        },
                        onCheckedChange = { enabled ->
                            if (enabled) enableNotification(NotificationSetting.PAYOUT)
                            else actions.setPayoutReminderEnabled(false)
                        },
                    )
                }
            }
        }

        settingItem(key = "tax-reminder") {
            val reminderLabel = stringResource(R.string.ui_settingsscreen_tax_deadline_reminder)
            PanelCard(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(reminderLabel, style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (state.settings.taxPercent > 0) {
                                stringResource(R.string.ui_settingsscreen_tax_deadline_reminder_detail)
                            } else {
                                stringResource(
                                    R.string.ui_settingsscreen_tax_deadline_reminder_needs_rate,
                                )
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = state.settings.taxReminderEnabled,
                        enabled = state.settings.taxPercent > 0,
                        modifier = Modifier.semantics {
                            contentDescription = reminderLabel
                        },
                        onCheckedChange = { enabled ->
                            if (enabled) enableNotification(NotificationSetting.TAX)
                            else actions.setTaxReminderEnabled(false)
                        },
                    )
                }
            }
        }

        settingItem(key = "bill-reminder") {
            val reminderLabel = stringResource(R.string.ui_settingsscreen_bill_due_reminder)
            PanelCard(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(reminderLabel, style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(R.string.ui_settingsscreen_bill_due_reminder_detail),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = state.settings.billReminderEnabled,
                        modifier = Modifier.semantics {
                            contentDescription = reminderLabel
                        },
                        onCheckedChange = { enabled ->
                            if (enabled) enableNotification(NotificationSetting.BILL)
                            else actions.setBillReminderEnabled(false)
                        },
                    )
                }
            }
        }

        settingItem(key = "weekly-recap") {
            val reminderLabel = stringResource(R.string.ui_settingsscreen_weekly_summary)
            PanelCard(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(reminderLabel, style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(R.string.ui_settingsscreen_weekly_summary_detail),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = state.settings.weeklyRecapEnabled,
                        modifier = Modifier.semantics {
                            contentDescription = reminderLabel
                        },
                        onCheckedChange = { enabled ->
                            if (enabled) enableNotification(NotificationSetting.WEEKLY)
                            else actions.setWeeklyRecapEnabled(false)
                        },
                    )
                }
            }
        }

        if (state.settings.remindersEnabled || state.settings.logNudgeEnabled ||
            state.settings.payoutReminderEnabled || state.settings.taxReminderEnabled ||
            state.settings.billReminderEnabled || state.settings.weeklyRecapEnabled
        ) {
            settingItem(key = "battery-hint") {
                val openBatterySettingsMessage = stringResource(
                    R.string.ui_settingsscreen_open_battery_settings_message,
                )
                PanelCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text(
                            stringResource(R.string.ui_settingsscreen_battery_optimisation_title),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            stringResource(R.string.ui_settingsscreen_battery_optimisation_help),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }.onFailure {
                                    onMessage(openBatterySettingsMessage)
                                }
                            },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text(stringResource(R.string.ui_settingsscreen_open_battery_settings)) }
                    }
                }
            }
        }
        }

        settingItem(key = "look-header") {
            CollapsibleHeader(
                title = stringResource(R.string.ui_settingsscreen_appearance),
                summary = when (state.settings.themeMode) {
                    ThemeMode.SYSTEM -> stringResource(R.string.ui_settingsscreen_follows_phone)
                    ThemeMode.LIGHT -> stringResource(R.string.ui_settingsscreen_always_light)
                    ThemeMode.DARK -> stringResource(R.string.ui_settingsscreen_always_dark)
                },
                open = openSection == "look",
                onToggle = { openSection = if (openSection == "look") null else "look" },
            )
        }
        if (openSection == "look") {
            settingItem(key = "look") {
                PanelCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            stringResource(R.string.ui_settingsscreen_light_or_dark),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            stringResource(R.string.ui_settingsscreen_appearance_help),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            ThemeMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = state.settings.themeMode == mode,
                                    onClick = { actions.setThemeMode(mode) },
                                    label = {
                                        Text(
                                            when (mode) {
                                                ThemeMode.SYSTEM -> stringResource(
                                                    R.string.ui_settingsscreen_theme_phone,
                                                )
                                                ThemeMode.LIGHT -> stringResource(
                                                    R.string.ui_settingsscreen_theme_light,
                                                )
                                                ThemeMode.DARK -> stringResource(
                                                    R.string.ui_settingsscreen_theme_dark,
                                                )
                                            },
                                        )
                                    },
                                )
                            }
                        }
                        val wallpaperSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                        AppearanceSwitch(
                            title = stringResource(R.string.ui_settings_wallpaper_colors),
                            description = stringResource(
                                if (wallpaperSupported) R.string.ui_settings_wallpaper_colors_help
                                else R.string.ui_settings_wallpaper_colors_unavailable,
                            ),
                            checked = state.settings.wallpaperColors && wallpaperSupported,
                            enabled = wallpaperSupported,
                            onCheckedChange = {
                                actions.setAppearanceOptions(it, state.settings.reduceTransparency)
                            },
                        )
                        AppearanceSwitch(
                            title = stringResource(R.string.ui_settings_reduce_transparency),
                            description = stringResource(R.string.ui_settings_reduce_transparency_help),
                            checked = state.settings.reduceTransparency,
                            onCheckedChange = {
                                actions.setAppearanceOptions(state.settings.wallpaperColors, it)
                            },
                        )
                    }
                }
            }
        }

        settingItem(key = "options-header") {
            val freeOptionsSummary = stringResource(
                R.string.ui_settingsscreen_free_options_to_unlock,
                ProFeature.entries.size,
            )
            CollapsibleHeader(
                title = stringResource(R.string.ui_settingsscreen_plan_and_options),
                summary = when {
                    state.settings.tier == Tier.PRO -> stringResource(
                        R.string.ui_settingsscreen_pro_every_option_included,
                    )
                    state.settings.entitlements.trialEndsAtMillis > System.currentTimeMillis() ->
                        stringResource(R.string.ui_settingsscreen_pro_trial)
                    else -> freeOptionsSummary
                },
                open = openSection == "options",
                onToggle = { openSection = if (openSection == "options") null else "options" },
            )
        }
        // Play Billing shows the real plans and Play's own prices; debug builds keep the preview
        // switch, which writes the same tier field the purchase path writes.
        if (openSection == "options") {
            settingItem(key = "options") {
                val buyProOnPhoneMessage = stringResource(
                    R.string.ui_settingsscreen_open_phone_to_buy_pro,
                )
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ProStorefront(
                        state = billingState,
                        entitlements = state.settings.entitlements,
                        onBuy = { offer ->
                            val activity = context.findActivity()
                            if (activity == null) {
                                onMessage(buyProOnPhoneMessage)
                            } else {
                                billingGateway.buy(activity, offer)
                            }
                        },
                        onRestore = { billingGateway.restore() },
                        onRetry = { billingGateway.start() },
                    )
                    if (BuildConfig.DEBUG) {
                        val previewProLabel = stringResource(R.string.ui_settingsscreen_preview_pro)
                        PanelCard(Modifier.fillMaxWidth()) {
                            Row(
                                Modifier.fillMaxWidth().padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(previewProLabel, style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        stringResource(R.string.ui_settingsscreen_preview_pro_help),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = state.settings.tier == Tier.PRO,
                                    modifier = Modifier.semantics {
                                        contentDescription = previewProLabel
                                    },
                                    onCheckedChange = { pro ->
                                        actions.setTier(if (pro) Tier.PRO else Tier.FREE)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        settingItem(key = "gigs-header") {
            val added = state.settings.customAccounts.size
            val apps = state.platforms()
            val appsSummary = stringResource(
                if (apps.size == 1) {
                    R.string.ui_settingsscreen_gig_apps_on_one
                } else {
                    R.string.ui_settingsscreen_gig_apps_on_many
                },
                apps.size,
            )
            val addedSummary = if (added > 0) {
                " · " + stringResource(
                    if (added == 1) {
                        R.string.ui_settingsscreen_added_account_one
                    } else {
                        R.string.ui_settingsscreen_added_account_many
                    },
                    added,
                )
            } else {
                ""
            }
            CollapsibleHeader(
                title = stringResource(R.string.ui_settingsscreen_accounts_and_apps),
                summary = appsSummary + addedSummary,
                open = openSection == "gigs",
                onToggle = { openSection = if (openSection == "gigs") null else "gigs" },
            )
        }
        // Accounts and gig apps
        if (openSection == "gigs") {

        settingItem(key = "gigs") {
            val accountRemovedTemplate = stringResource(R.string.ui_settingsscreen_account_removed)
            val couldNotRemoveTemplate = stringResource(
                R.string.ui_settingsscreen_could_not_remove_account,
            )
            val accountAddedTemplate = stringResource(R.string.ui_settingsscreen_account_added)
            val accountRenamedTemplate = stringResource(R.string.ui_settingsscreen_account_renamed)
            val accountRemovedMovedTemplate = stringResource(
                R.string.ui_settingsscreen_account_removed_moved,
            )
            var addingAccount by remember { mutableStateOf(false) }
            var renamingAccount by remember { mutableStateOf<Account?>(null) }
            var closingAccount by remember { mutableStateOf<Account?>(null) }
            var autoRuleBeingEdited by remember { mutableStateOf<AutoTransfer?>(null) }
            var addingAutoTransfer by remember { mutableStateOf(false) }
            fun removeAccount(account: Account) {
                val blocker = state.accountRemovalBlocker(account)
                val held = state.balance(account)
                if (blocker != null && held != 0L &&
                    state.accountRemovalBlocker(account, ignoreBalance = true) == null
                ) {
                    closingAccount = account
                    return
                }
                when {
                    blocker != null -> onMessage(blocker)
                    actions.removeAccount(account) -> onUndo(
                        String.format(Locale.getDefault(), accountRemovedTemplate, account.label),
                        actions.moneyUndoAction(),
                    )
                    else -> onMessage(
                        String.format(Locale.getDefault(), couldNotRemoveTemplate, account.label),
                    )
                }
            }
            PanelCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        stringResource(R.string.ui_settingsscreen_accounts_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        stringResource(R.string.ui_settingsscreen_accounts_help),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    state.moneyAccounts().forEach { account ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(account.label, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    accountDetailText(account),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (!account.builtIn) {
                                TextButton(onClick = { renamingAccount = account }) {
                                    Text(stringResource(R.string.ui_settingsscreen_rename))
                                }
                                TextButton(onClick = { removeAccount(account) }) {
                                    Text(stringResource(R.string.ui_dialogs_remove))
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    OutlinedButton(
                        onClick = { addingAccount = true },
                        enabled = state.settings.customAccounts.size < Account.MAX_CUSTOM_ACCOUNTS,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.ui_accountmanager_add_account)) }
                    if (state.settings.customAccounts.size >= Account.MAX_CUSTOM_ACCOUNTS) {
                        Text(
                            stringResource(
                                R.string.ui_settingsscreen_add_accounts_at_most,
                                Account.MAX_CUSTOM_ACCOUNTS,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider()
                    Spacer(Modifier.height(10.dp))
                    Text(
                        stringResource(R.string.ui_settingsscreen_which_apps_you_work),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        stringResource(R.string.ui_settingsscreen_which_apps_help),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    Account.GIGS.forEach { account ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val gigAppContentDescription = stringResource(
                                R.string.ui_settingsscreen_gig_app_content_desc,
                                account.label,
                            )
                            Column(Modifier.weight(1f)) {
                                Text(account.label, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    when (account) {
                                        Account.UBER, Account.LYFT -> stringResource(
                                            R.string.ui_settingsscreen_rides,
                                        )
                                        Account.DOORDASH -> stringResource(
                                            R.string.ui_settingsscreen_food_and_grocery_delivery,
                                        )
                                        Account.SPARK -> stringResource(
                                            R.string.ui_settingsscreen_walmart_delivery_shifts,
                                        )
                                        Account.FLEX -> stringResource(
                                            R.string.ui_settingsscreen_amazon_delivery_blocks,
                                        )
                                        else -> ""
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = account in state.settings.enabledPlatforms,
                                modifier = Modifier.semantics {
                                    contentDescription = gigAppContentDescription
                                },
                                onCheckedChange = { enabled ->
                                    actions.setPlatformEnabled(account, enabled)
                                },
                            )
                        }
                    }
                    state.settings.customAccounts.filter { it.gig }.forEach { account ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(account.label, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    accountDetailText(account),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(onClick = { renamingAccount = account }) {
                                Text(stringResource(R.string.ui_settingsscreen_rename))
                            }
                            TextButton(onClick = { removeAccount(account) }) {
                                Text(stringResource(R.string.ui_dialogs_remove))
                            }
                        }
                    }
                    if (state.settings.enabledPlatforms.isEmpty() &&
                        state.settings.customAccounts.none { it.gig }
                    ) {
                        Text(
                            stringResource(R.string.ui_settingsscreen_no_gig_app_on),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider()
                    Spacer(Modifier.height(10.dp))
                    Text(
                        stringResource(R.string.ui_settingsscreen_auto_transfer_payouts),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    val autoRules = state.settings.autoTransfers.filter {
                        it.from in state.allAccounts() && it.to in state.allAccounts()
                    }
                    // Read the templates once in composition; the click handlers format them so a
                    // locale change while Settings is open still uses the current resources.
                    val autoTransferRemovedTemplate = stringResource(
                        R.string.ui_settingsscreen_auto_transfer_removed,
                    )
                    val autoTransferTurnedOff = stringResource(
                        R.string.ui_settingsscreen_auto_transfer_turned_off,
                    )
                    Text(
                        if (autoRules.isNotEmpty()) {
                            if (autoRules.size == 1) {
                                stringResource(R.string.ui_settingsscreen_auto_transfer_rules_one)
                            } else {
                                stringResource(
                                    R.string.ui_settingsscreen_auto_transfer_rules_many,
                                    autoRules.size,
                                )
                            }
                        } else {
                            stringResource(R.string.ui_settingsscreen_auto_transfer_off)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    autoRules.forEach { rule ->
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    stringResource(
                                        R.string.ui_settingsscreen_auto_transfer_arrow,
                                        rule.from.label,
                                        rule.to.label,
                                    ),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                Text(
                                    stringResource(
                                        R.string.ui_settingsscreen_auto_transfer_percent,
                                        rule.percent,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(onClick = { autoRuleBeingEdited = rule }) {
                                Text(stringResource(R.string.ui_settingsscreen_edit))
                            }
                            TextButton(onClick = {
                                val before = state.settings.autoTransfers
                                actions.setAutoTransfers(before.filterNot { it == rule })
                                onUndo(
                                    String.format(
                                        Locale.getDefault(),
                                        autoTransferRemovedTemplate,
                                        rule.from.label,
                                        rule.to.label,
                                    ),
                                ) {
                                    actions.setAutoTransfers(before)
                                }
                            }) { Text(stringResource(R.string.ui_dialogs_remove)) }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(
                            onClick = { addingAutoTransfer = true },
                            enabled = state.gigAccounts().isNotEmpty() &&
                                autoRules.size < AutoTransfers.MAX_RULES,
                        ) {
                            Text(
                                if (autoRules.isEmpty()) {
                                    stringResource(R.string.ui_settingsscreen_auto_transfer_set_up)
                                } else {
                                    stringResource(R.string.ui_settingsscreen_auto_transfer_add_rule)
                                },
                            )
                        }
                        if (autoRules.isNotEmpty()) {
                            TextButton(onClick = {
                                val before = state.settings.autoTransfers
                                actions.setAutoTransfers(emptyList())
                                onUndo(autoTransferTurnedOff) {
                                    actions.setAutoTransfers(before)
                                }
                            }) { Text(stringResource(R.string.ui_settingsscreen_auto_transfer_turn_off)) }
                        }
                    }
                    if (autoRules.size >= AutoTransfers.MAX_RULES) {
                        Text(
                            stringResource(
                                R.string.ui_settingsscreen_auto_transfer_limit,
                                AutoTransfers.MAX_RULES,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            val accountLabels = (state.allAccounts() + state.settings.retiredAccounts).map { it.label }
            if (addingAccount) {
                AddAccountDialog(
                    existingLabels = accountLabels,
                    suggestions = gigSuggestions(accountLabels),
                    onDismiss = { addingAccount = false },
                    onAdd = { label, kind ->
                        actions.addAccount(label, kind).also { added ->
                            if (added) {
                                onMessage(
                                    String.format(
                                        Locale.getDefault(),
                                        accountAddedTemplate,
                                        label,
                                    ),
                                )
                            }
                        }
                    },
                )
            }
            renamingAccount?.let { account ->
                RenameAccountDialog(
                    account = account,
                    existingLabels = accountLabels,
                    onDismiss = { renamingAccount = null },
                    onRename = { label ->
                        actions.renameAccount(account, label).also { renamed ->
                            if (renamed) {
                                onMessage(
                                    String.format(
                                        Locale.getDefault(),
                                        accountRenamedTemplate,
                                        label,
                                    ),
                                )
                            }
                        }
                    },
                )
            }
            closingAccount?.let { account ->
                CloseAccountDialog(
                    account = account,
                    balanceCents = state.balance(account),
                    destinations = state.allAccounts().filter { it.id != account.id },
                    onDismiss = { closingAccount = null },
                    onConfirm = { destination ->
                        val held = state.balance(account)
                        closingAccount = null
                        if (actions.removeAccount(account, destination)) {
                            onUndo(
                                String.format(
                                    Locale.getDefault(),
                                    accountRemovedMovedTemplate,
                                    account.label,
                                    Money.format(held),
                                    destination.label,
                                ),
                                actions.moneyUndoAction(),
                            )
                        } else {
                            onMessage(
                                String.format(
                                    Locale.getDefault(),
                                    couldNotRemoveTemplate,
                                    account.label,
                                ),
                            )
                        }
                    },
                )
            }
            val editingRule = autoRuleBeingEdited
            if (addingAutoTransfer || editingRule != null) {
                val autoTransferOver100Template = stringResource(
                    R.string.ui_settingsscreen_auto_transfer_over_100,
                )
                val autoTransferSavedTemplate = stringResource(
                    R.string.ui_settingsscreen_auto_transfer_saved,
                )
                val autoTransferUpdatedTemplate = stringResource(
                    R.string.ui_settingsscreen_auto_transfer_updated,
                )
                AutoTransferDialog(
                    accounts = state.allAccounts(),
                    rule = editingRule,
                    onDismiss = {
                        addingAutoTransfer = false
                        autoRuleBeingEdited = null
                    },
                    onSave = { from, to, percent ->
                        val next = if (editingRule == null) {
                            state.settings.autoTransfers + AutoTransfer(from, to, percent)
                        } else {
                            state.settings.autoTransfers.map {
                                if (it == editingRule) AutoTransfer(from, to, percent) else it
                            }
                        }
                        // Six rules may now add to more than 100% for one app; say why instead of
                        // silently dropping the new share.
                        val exceeds = next.filter { it.from.id == from.id }.sumOf { it.percent } > 100
                        if (exceeds) {
                            onMessage(
                                String.format(
                                    Locale.getDefault(),
                                    autoTransferOver100Template,
                                    from.label,
                                ),
                            )
                            false
                        } else {
                            actions.setAutoTransfers(next).also { saved ->
                                if (saved) {
                                    onMessage(
                                        if (editingRule == null) {
                                            String.format(
                                                Locale.getDefault(),
                                                autoTransferSavedTemplate,
                                                percent,
                                                from.label,
                                                to.label,
                                            )
                                        } else {
                                            String.format(
                                                Locale.getDefault(),
                                                autoTransferUpdatedTemplate,
                                                percent,
                                                from.label,
                                                to.label,
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    },
                )
            }
        }

        }
        settingItem(key = "bills-header") {
            CollapsibleHeader(
                title = stringResource(R.string.ui_settingsscreen_bills_title),
                summary = stringResource(R.string.ui_settingsscreen_bills_summary),
                open = openSection == "bills",
                onToggle = { openSection = if (openSection == "bills") null else "bills" },
            )
        }
        // Bills
        if (openSection == "bills") {

        settingItem(key = "set-aside") {
            val setAsideLabel = stringResource(R.string.ui_settingsscreen_set_aside_first)
            PanelCard(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(setAsideLabel, style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(
                                if (state.settings.setAsideEnabled) {
                                    R.string.ui_settingsscreen_set_aside_on
                                } else {
                                    R.string.ui_settingsscreen_set_aside_off
                                },
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = state.settings.setAsideEnabled,
                        modifier = Modifier.semantics { contentDescription = setAsideLabel },
                        onCheckedChange = { actions.setSetAsideEnabled(it) },
                    )
                }
            }
        }

        settingItem(key = "payout-timing") {
            PanelCard(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        stringResource(R.string.ui_settingsscreen_payout_timing_by_app),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        stringResource(R.string.ui_settingsscreen_payout_timing_help),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    state.gigAccounts().forEach { platform ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(platform.label, style = MaterialTheme.typography.bodyLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = state.payoutTiming(platform) == PayoutTiming.INSTANT,
                                    // A weekly app with money still pending cannot switch: record the
                                    // payout first, so the chip says so instead of doing nothing.
                                    enabled = state.pendingBalance(platform) <= 0L,
                                    onClick = { actions.setPayoutTiming(platform, PayoutTiming.INSTANT) },
                                    label = { Text(stringResource(R.string.ui_settingsscreen_instant)) },
                                )
                                FilterChip(
                                    selected = state.payoutTiming(platform) == PayoutTiming.WEEKLY,
                                    onClick = { actions.setPayoutTiming(platform, PayoutTiming.WEEKLY) },
                                    label = { Text(stringResource(R.string.ui_settingsscreen_weekly)) },
                                )
                            }
                            if (state.payoutTiming(platform) == PayoutTiming.WEEKLY) {
                                val ownDay = state.settings.payoutDays[platform]
                                val effectiveDay = state.settings.payoutDayFor(platform)
                                val dayName = effectiveDay.getDisplayName(TextStyle.FULL, locale)
                                val followsBudget = stringResource(
                                    R.string.ui_settingsscreen_payout_day_follows_budget,
                                    platform.label,
                                )
                                Text(
                                    if (ownDay == null) {
                                        stringResource(
                                            R.string.ui_settingsscreen_payout_day_budget,
                                            dayName,
                                        )
                                    } else {
                                        stringResource(
                                            R.string.ui_settingsscreen_payout_day_value,
                                            dayName,
                                        )
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    FilterChip(
                                        selected = ownDay == null,
                                        onClick = { actions.setPayoutDayFor(platform, null) },
                                        label = {
                                            Text(
                                                stringResource(R.string.ui_settingsscreen_budget_day),
                                            )
                                        },
                                        modifier = Modifier.semantics {
                                            contentDescription = followsBudget
                                        },
                                    )
                                    DayOfWeek.entries.forEach { option ->
                                        val full = option.getDisplayName(TextStyle.FULL, locale)
                                        val paysOn = stringResource(
                                            R.string.ui_settingsscreen_payout_day_pays_on,
                                            platform.label,
                                            full,
                                        )
                                        FilterChip(
                                            selected = ownDay == option,
                                            onClick = { actions.setPayoutDayFor(platform, option) },
                                            label = { Text(option.getDisplayName(TextStyle.SHORT, locale)) },
                                            modifier = Modifier.semantics {
                                                contentDescription = paysOn
                                            },
                                        )
                                    }
                                }
                            }
                            if (state.payoutTiming(platform) == PayoutTiming.WEEKLY &&
                                state.pendingBalance(platform) > 0L
                            ) {
                                Text(
                                    stringResource(
                                        R.string.ui_settingsscreen_record_pending_before_instant,
                                        Money.format(state.pendingBalance(platform)),
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (state.payoutTiming(platform) == PayoutTiming.INSTANT) {
                                val fee = state.instantPayoutFee(platform)
                                Text(
                                    if (fee > 0L) {
                                        stringResource(
                                            R.string.ui_settingsscreen_instant_fee_saved,
                                            Money.format(fee),
                                        )
                                    } else {
                                        stringResource(R.string.ui_settingsscreen_instant_fee_none)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        }
        settingItem(key = "car-header") {
            CollapsibleHeader(
                title = stringResource(R.string.ui_settingsscreen_the_car),
                summary = stringResource(R.string.ui_settingsscreen_the_car_summary),
                open = openSection == "car",
                onToggle = { openSection = if (openSection == "car") null else "car" },
            )
        }
        if (openSection == "car") {
            settingItem(key = "service-due") {
                ServiceDueCard(
                    state = state,
                    today = today,
                    onSave = actions::setServiceTracking,
                )
            }
            settingItem(key = "cost-per-mile") {
                CostPerMileCard(state = state, today = today)
            }
        }

        settingItem(key = "security-header") {
            CollapsibleHeader(
                title = stringResource(R.string.ui_settingsscreen_privacy_security),
                summary = stringResource(R.string.ui_settingsscreen_privacy_security_summary),
                open = openSection == "security",
                onToggle = { openSection = if (openSection == "security") null else "security" },
            )
        }
        // Privacy & security
        if (openSection == "security") {

        settingItem(key = "lock") {
            val requireUnlockLabel = stringResource(R.string.ui_settingsscreen_require_phone_unlock)
            val lockOptions = listOf(
                0 to stringResource(R.string.ui_settingsscreen_lock_immediately),
                1 to stringResource(R.string.ui_settingsscreen_lock_1_min),
                5 to stringResource(R.string.ui_settingsscreen_lock_5_min),
                15 to stringResource(R.string.ui_settingsscreen_lock_15_min),
            )
            PanelCard(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(requireUnlockLabel, style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(R.string.ui_settingsscreen_require_unlock_help),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = state.settings.securityLockEnabled,
                        modifier = Modifier.semantics { contentDescription = requireUnlockLabel },
                        onCheckedChange = { actions.setSecurityLockEnabled(it) },
                    )
                }
                if (state.settings.securityLockEnabled) {
                    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                        Text(
                            stringResource(R.string.ui_settingsscreen_lock_again_after),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(4.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            lockOptions.forEach { (minutes, label) ->
                                FilterChip(
                                    selected = state.settings.autoLockMinutes == minutes,
                                    onClick = { actions.setAutoLockMinutes(minutes) },
                                    label = { Text(label) },
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            stringResource(R.string.ui_settingsscreen_lock_preview_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        settingItem(key = "key") {
            val geminiKeyRemovedMessage = stringResource(R.string.ui_settingsscreen_gemini_key_removed)
            PanelCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(
                        stringResource(R.string.ui_settingsscreen_gemini_key),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        stringResource(
                            if (keyPresent) {
                                R.string.ui_settingsscreen_gemini_key_present
                            } else {
                                R.string.ui_settingsscreen_gemini_key_absent
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (keyPresent) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = {
                                GeminiKey.clear(context)
                                refresh++
                                onMessage(geminiKeyRemovedMessage)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.ui_settingsscreen_remove_key)) }
                    }
                }
            }
        }

        settingItem(key = "privacy") {
            val privacyLines = listOf(
                stringResource(R.string.ui_settingsscreen_privacy_line_storage),
                stringResource(R.string.ui_settingsscreen_privacy_line_backup),
                stringResource(R.string.ui_settingsscreen_privacy_line_gemini),
                stringResource(R.string.ui_settingsscreen_privacy_line_plaid),
                stringResource(R.string.ui_settingsscreen_privacy_line_exports),
            )
            PanelCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(
                        stringResource(R.string.ui_settingsscreen_what_leaves_phone),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    privacyLines.forEach { line ->
                        Text(
                            "· $line",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        }
        settingItem(key = "health-header") {
            CollapsibleHeader(
                title = stringResource(R.string.ui_settingsscreen_health_check),
                summary = stringResource(R.string.ui_settingsscreen_health_check_summary),
                open = openSection == "health",
                onToggle = { openSection = if (openSection == "health") null else "health" },
            )
        }
        // Health check
        if (openSection == "health") {

        settingItem(key = "health") {
            SelfCheckCard(state = state, onMessage = onMessage)
        }

        }
        settingItem(key = "reports-header") {
            CollapsibleHeader(
                title = stringResource(R.string.ui_settingsscreen_reports),
                summary = stringResource(R.string.ui_settingsscreen_reports_summary),
                open = openSection == "reports",
                onToggle = { openSection = if (openSection == "reports") null else "reports" },
            )
        }
        // Reports: the spreadsheet export and the quarterly pack for a preparer.
        if (openSection == "reports") {

        settingItem(key = "export") {
            PanelCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(
                        stringResource(R.string.ui_settingsscreen_csv_export),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        stringResource(R.string.ui_settingsscreen_csv_export_help),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { csvLauncher.launch("nightly-budget-${Dates.key(java.time.LocalDate.now())}.csv") },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.ui_settingsscreen_save_csv), maxLines = 1) }
                }
            }
        }

        settingItem(key = "tax-pack") {
            TaxPackCard(
                state = state,
                today = today,
                onRecordTaxPayment = actions::recordTaxPayment,
                entitlements = state.settings.entitlements,
                onUpgrade = { jumpToSection("options") },
            )
        }

        }

        settingItem(key = "data-header") {
            CollapsibleHeader(
                title = stringResource(R.string.ui_settingsscreen_data_title),
                summary = stringResource(R.string.ui_settingsscreen_data_summary),
                open = openSection == "data",
                onToggle = { openSection = if (openSection == "data") null else "data" },
            )
        }
        // Data
        if (openSection == "data") {

        settingItem(key = "backup-restore") {
            PanelCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(
                        stringResource(R.string.ui_settingsscreen_backup_restore),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        stringResource(R.string.ui_settingsscreen_backup_restore_help),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { backupLauncher.launch("nightly-budget-backup.json") },
                            modifier = Modifier.weight(1f),
                        ) { Text(stringResource(R.string.ui_settingsscreen_backup), maxLines = 1) }
                        OutlinedButton(
                            onClick = {
                                passphraseError = null
                                sealingExport = true
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text(stringResource(R.string.ui_settingsscreen_sealed), maxLines = 1) }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { restoreLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.ui_ideacards_restore), maxLines = 1) }
                }
            }
        }

        settingItem(key = "weekly-copy") {
            ProGate(
                entitlements = state.settings.entitlements,
                feature = ProFeature.ENCRYPTED_SYNC,
                onUpgrade = { jumpToSection("options") },
            ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PanelCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text(
                            stringResource(R.string.ui_settingsscreen_backup_folder),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            stringResource(R.string.ui_settingsscreen_backup_folder_help),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val folder = remember(refresh, folderPassphrase) { BackupFolder.folder(context) }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = if (folder == null) {
                                stringResource(R.string.ui_settingsscreen_no_folder_yet)
                            } else {
                                stringResource(R.string.ui_settingsscreen_folder_chosen)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { folderLauncher.launch(null) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(
                                    stringResource(
                                        if (folder == null) {
                                            R.string.ui_settingsscreen_choose_folder
                                        } else {
                                            R.string.ui_settingsscreen_change
                                        },
                                    ),
                                    maxLines = 1,
                                )
                            }
                            OutlinedButton(
                                onClick = { folderPassphrase = true },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(
                                    stringResource(R.string.ui_passphrasedialog_passphrase),
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
                val backupStatus = remember(refresh, folderPassphrase) { BackupFolder.readStatus(context) }
                val newSealedCopyMessage = stringResource(
                    R.string.ui_settingsscreen_new_sealed_copy_written,
                )
                val folderWriteFailedMessage = stringResource(
                    R.string.ui_settingsscreen_could_not_write_folder,
                )
                NightshiftSettings()
                BackupHealthCard(
                    status = backupStatus,
                    lastWrittenLabel = remember(refresh, folderPassphrase) {
                        BackupFolder.lastWrittenLabel(context)
                    },
                    lastCheckLabel = remember(refresh, folderPassphrase) {
                        BackupFolder.lastCheckLabel(context)
                    },
                    busy = backupBusy,
                    message = backupMessage,
                    onCheckNow = {
                        if (!backupBusy) {
                            backupBusy = true
                            backupMessage = null
                            clipboardScope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    BackupFolder.verifyLatest(context)
                                }
                                backupMessage = BackupHealth.verifyLabel(result)
                                backupBusy = false
                                refresh++
                            }
                        }
                    },
                    onWriteNow = {
                        if (!backupBusy) {
                            backupBusy = true
                            backupMessage = null
                            clipboardScope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    BackupFolder.write(context, state)
                                }
                                backupMessage = if (ok) {
                                    newSealedCopyMessage
                                } else {
                                    folderWriteFailedMessage
                                }
                                backupBusy = false
                                refresh++
                            }
                        }
                    },
                )
            }
            }
        }

        settingItem(key = "snapshots") {
            val budgetPutBackMessage = stringResource(R.string.ui_settingsscreen_budget_put_back)
            val copyReadFailedMessage = stringResource(
                R.string.ui_settingsscreen_copy_could_not_be_read,
            )
            val pruneAgainMessage = stringResource(R.string.ui_settingsscreen_prune_again)
            val keptNoPruneMessage = stringResource(R.string.ui_settingsscreen_kept_no_prune)
            val restorePointUnreadableMessage = stringResource(
                R.string.ui_settingsscreen_restore_point_unreadable,
            )
            PanelCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(
                        stringResource(R.string.ui_settingsscreen_restore_points),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        stringResource(R.string.ui_settingsscreen_restore_points_help),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val undo = undoPoint
                    if (undo != null) {
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(R.string.ui_settingsscreen_last_restore_kept),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = {
                                if (actions.undoLastRestore()) {
                                    undoPoint = BudgetStore.undoPoint(context)
                                    refresh++
                                    onMessage(budgetPutBackMessage)
                                } else {
                                    onMessage(copyReadFailedMessage)
                                }
                            }) { Text(stringResource(R.string.ui_settingsscreen_put_it_back)) }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    if (snapshots.isEmpty()) {
                        Text(
                            stringResource(R.string.ui_settingsscreen_none_yet),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        snapshots.forEach { file ->
                            val pinned = remember(file.name, pinTick) {
                                BudgetStore.isPinned(context, file.name)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = if (pinned) {
                                        stringResource(
                                            R.string.ui_settingsscreen_snapshot_kept,
                                            BudgetStore.snapshotLabel(file.name),
                                        )
                                    } else {
                                        BudgetStore.snapshotLabel(file.name)
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = {
                                    BudgetStore.setPinned(context, file.name, !pinned)
                                    pinTick++
                                    onMessage(
                                        if (pinned) pruneAgainMessage else keptNoPruneMessage,
                                    )
                                }) {
                                    Text(
                                        stringResource(
                                            if (pinned) {
                                                R.string.ui_settingsscreen_unkeep
                                            } else {
                                                R.string.ui_settingsscreen_keep
                                            },
                                        ),
                                    )
                                }
                                TextButton(onClick = {
                                    val preview = BudgetStore.previewSnapshot(context, file.name)
                                    if (preview == null) {
                                        onMessage(restorePointUnreadableMessage)
                                    } else {
                                        previewing = preview
                                    }
                                }) { Text(stringResource(R.string.ui_settingsscreen_review)) }
                            }
                        }
                    }
                }
            }
        }

        if (quarantined.isNotEmpty()) {
            settingItem(key = "quarantine") {
                val quarantineUnreadableTemplate = stringResource(
                    R.string.ui_settingsscreen_quarantine_unreadable,
                )
                val quarantineCountsTemplate = stringResource(
                    R.string.ui_settingsscreen_quarantine_counts,
                )
                val recoveredFileTemplate = stringResource(R.string.ui_settingsscreen_recovered_file)
                val copyNotRestoredMessage = stringResource(
                    R.string.ui_settingsscreen_copy_could_not_be_restored,
                )
                val discardedFileTemplate = stringResource(
                    R.string.ui_settingsscreen_discarded_file,
                )
                PanelCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text(
                            stringResource(R.string.ui_settingsscreen_unreadable_copies),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            stringResource(R.string.ui_settingsscreen_unreadable_copies_help),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        quarantined.forEach { file ->
                            val parsed = remember(file.name, refresh) {
                                BudgetStore.readQuarantined(file)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = if (parsed == null) {
                                        String.format(
                                            locale,
                                            quarantineUnreadableTemplate,
                                            file.name,
                                        )
                                    } else {
                                        String.format(
                                            locale,
                                            quarantineCountsTemplate,
                                            file.name,
                                            parsed.items.size,
                                            parsed.shifts.size,
                                        )
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                )
                                if (parsed != null) {
                                    TextButton(onClick = {
                                        if (actions.replaceAll(parsed)) {
                                            refresh++
                                            onMessage(
                                                String.format(
                                                    Locale.getDefault(),
                                                    recoveredFileTemplate,
                                                    file.name,
                                                ),
                                            )
                                        } else {
                                            onMessage(copyNotRestoredMessage)
                                        }
                                    }) { Text(stringResource(R.string.ui_settingsscreen_recover)) }
                                }
                                TextButton(onClick = {
                                    BudgetStore.discardQuarantined(file)
                                    refresh++
                                    onMessage(
                                        String.format(
                                            Locale.getDefault(),
                                            discardedFileTemplate,
                                            file.name,
                                        ),
                                    )
                                }) { Text(stringResource(R.string.ui_settingsscreen_discard)) }
                            }
                        }
                    }
                }
            }
        }

        settingItem(key = "demo") {
            val demoLoadedMessage = stringResource(R.string.ui_settingsscreen_demo_week_loaded)
            val demoFailedMessage = stringResource(R.string.ui_settingsscreen_demo_load_failed)
            PanelCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(
                        stringResource(R.string.ui_settingsscreen_demonstration_data),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        stringResource(R.string.ui_settingsscreen_demonstration_help),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                if (actions.loadDemo()) {
                                    refresh++
                                    onMessage(demoLoadedMessage)
                                } else {
                                    onMessage(demoFailedMessage)
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                stringResource(R.string.ui_settingsscreen_load_demo),
                                maxLines = 1,
                            )
                        }
                        OutlinedButton(
                            onClick = { confirmClear = true },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                stringResource(R.string.ui_settingsscreen_clear_all),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        settingItem(key = "erase") {
            PanelCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(stringResource(R.string.gigbudget_erase_title), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.gigbudget_erase_help), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { confirmErase = true }) {
                        Text(stringResource(R.string.gigbudget_erase_title), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        settingItem(key = "walkthrough") {
            PanelCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(
                        stringResource(R.string.ui_settingsscreen_setup_walkthrough),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        stringResource(R.string.ui_settingsscreen_setup_walkthrough_help),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { showWalkthrough = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.ui_settingsscreen_open_walkthrough)) }
                }
            }
        }

        }
        settingItem(key = "widget-header") {
            CollapsibleHeader(
                title = stringResource(R.string.ui_settingsscreen_home_screen),
                summary = stringResource(R.string.ui_settingsscreen_home_screen_summary),
                open = openSection == "widget",
                onToggle = { openSection = if (openSection == "widget") null else "widget" },
            )
        }
        // Home screen
        if (openSection == "widget") {

        settingItem(key = "widget") {
            val widgetLogLabel = stringResource(R.string.ui_settingsscreen_widget_log)
            val widgetLastDidTemplate = stringResource(R.string.ui_settingsscreen_widget_last_did)
            val widgetNoAttemptMessage = stringResource(R.string.ui_settingsscreen_widget_no_attempt)
            val widgetRedrawMessage = stringResource(
                R.string.ui_settingsscreen_widget_redraw_requested,
            )
            val noWidgetLogMessage = stringResource(R.string.ui_settingsscreen_no_widget_log)
            val widgetLogCopiedMessage = stringResource(
                R.string.ui_settingsscreen_widget_log_copied,
            )
            val tileAddPromptMessage = stringResource(R.string.ui_settingsscreen_tile_add_prompt)
            val status = WidgetLog.last(context)
            PanelCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(
                        stringResource(R.string.ui_settingsscreen_widget),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = status?.let {
                            String.format(Locale.getDefault(), widgetLastDidTemplate, it)
                        } ?: widgetNoAttemptMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                WidgetUpdater.request(context)
                                refresh++
                                onMessage(widgetRedrawMessage)
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text(stringResource(R.string.ui_settingsscreen_redraw)) }
                        OutlinedButton(
                            onClick = {
                                val history = WidgetLog.full(context)
                                if (history == null) onMessage(noWidgetLogMessage)
                                else {
                                    clipboardScope.launch {
                                        clipboard.setClipEntry(textEntry(widgetLogLabel, history))
                                        onMessage(widgetLogCopiedMessage)
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text(stringResource(R.string.ui_settingsscreen_copy_log)) }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            TonightTileService.requestAdd(context)
                            onMessage(tileAddPromptMessage)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.ui_settingsscreen_add_quick_settings_tile)) }
                }
            }
        }

        settingItem(key = "diagnostics") {
            val problemLogLabel = stringResource(R.string.ui_settingsscreen_problem_log)
            val problemLogNewestTemplate = stringResource(
                R.string.ui_settingsscreen_problem_log_newest_last,
            )
            val problemLogEmptyMessage = stringResource(
                R.string.ui_settingsscreen_problem_log_empty,
            )
            val nothingInLogMessage = stringResource(R.string.ui_settingsscreen_nothing_in_log)
            val problemLogCopiedMessage = stringResource(
                R.string.ui_settingsscreen_problem_log_copied,
            )
            val problemLogClearedMessage = stringResource(
                R.string.ui_settingsscreen_problem_log_cleared,
            )
            PanelCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(
                        problemLogLabel,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = logTail?.let {
                            String.format(Locale.getDefault(), problemLogNewestTemplate, it)
                        } ?: problemLogEmptyMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                val full = AppLog.full(context)
                                if (full == null) onMessage(nothingInLogMessage)
                                else {
                                    clipboardScope.launch {
                                        clipboard.setClipEntry(textEntry(problemLogLabel, full))
                                        onMessage(problemLogCopiedMessage)
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text(stringResource(R.string.ui_settingsscreen_copy), maxLines = 1) }
                        OutlinedButton(
                            onClick = {
                                AppLog.clear(context)
                                refresh++
                                onMessage(problemLogClearedMessage)
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text(stringResource(R.string.ui_components_clear), maxLines = 1) }
                    }
                }
            }
        }

        settingItem(key = "tonight-numbers") {
            val tonightsNumbersLabel = stringResource(R.string.ui_settingsscreen_tonights_numbers)
            val tonightsNumbersCopiedMessage = stringResource(
                R.string.ui_settingsscreen_tonights_numbers_copied,
            )
            PanelCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(
                        tonightsNumbersLabel,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        stringResource(R.string.ui_settingsscreen_tonights_numbers_help),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = {
                        clipboardScope.launch {
                            clipboard.setClipEntry(textEntry("Gig Budget", Diagnostics.redacted(state)))
                            onMessage(com.steven.nightlybudget.domain.DomainText.t("Redacted diagnostics copied.", "Diagnóstico sin datos privados copiado."))
                        }
                    }) { Text(stringResource(R.string.gigbudget_copy_redacted)) }
                    OutlinedButton(
                        onClick = {
                            clipboardScope.launch {
                                clipboard.setClipEntry(
                                    textEntry(
                                        tonightsNumbersLabel,
                                        Diagnostics.snapshot(context, state),
                                    ),
                                )
                                onMessage(tonightsNumbersCopiedMessage)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            stringResource(R.string.ui_settingsscreen_copy_tonights_numbers),
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        }
        if (BuildConfig.DEBUG) {
        settingItem(key = "release-header") {
            CollapsibleHeader(
                title = stringResource(R.string.ui_settingsscreen_release_readiness),
                summary = stringResource(R.string.ui_settingsscreen_release_readiness_summary),
                open = openSection == "release",
                onToggle = { openSection = if (openSection == "release") null else "release" },
            )
        }
        // Release readiness
        if (openSection == "release") {

        settingItem(key = "release") {
            val targetSdk = context.applicationInfo.targetSdkVersion
            PanelCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    KeyValueRow(
                        stringResource(R.string.ui_settingsscreen_version),
                        stringResource(
                            R.string.ui_settingsscreen_version_build,
                            BuildConfig.VERSION_NAME,
                            BuildConfig.VERSION_CODE,
                        ),
                    )
                    KeyValueRow(
                        stringResource(R.string.ui_settingsscreen_target_sdk),
                        targetSdk.toString(),
                    )
                    KeyValueRow(
                        stringResource(R.string.ui_settingsscreen_signed_build),
                        stringResource(
                            if (BuildConfig.DEBUG) {
                                R.string.ui_settingsscreen_debug_not_for_sharing
                            } else {
                                R.string.ui_settingsscreen_release
                            },
                        ),
                    )
                    KeyValueRow(
                        stringResource(R.string.ui_settingsscreen_android_backup),
                        stringResource(R.string.ui_settingsscreen_backup_off),
                    )
                    KeyValueRow(
                        stringResource(R.string.ui_settingsscreen_accounts_and_sync),
                        stringResource(R.string.ui_settingsscreen_sync_none),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.ui_settingsscreen_release_readiness_help),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        }

        settingItem(key = "version") {
            Text(
                stringResource(R.string.ui_settingsscreen_version_footer, BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    }

    previewing?.let { preview ->
        val restoredTemplate = stringResource(R.string.ui_settingsscreen_restored_at)
        val restoredMessage = String.format(locale, restoredTemplate, preview.savedAt)
        val restoreFailedMessage = stringResource(R.string.ui_settingsscreen_restore_failed)
        AlertDialog(
            onDismissRequest = { previewing = null },
            title = { Text(stringResource(R.string.ui_settingsscreen_restore_this_point)) },
            text = { Text(restorePreviewText(preview)) },
            confirmButton = {
                TextButton(onClick = {
                    val ok = actions.restoreSnapshot(preview.name)
                    previewing = null
                    if (ok) refresh++
                    onMessage(if (ok) restoredMessage else restoreFailedMessage)
                }) { Text(stringResource(R.string.ui_ideacards_restore)) }
            },
            dismissButton = { TextButton(onClick = { previewing = null }) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
        )
    }

    if (folderPassphrase) {
        val weeklyCopySetUpMessage = stringResource(R.string.ui_settingsscreen_weekly_copy_set_up)
        PassphraseDialog(
            title = stringResource(R.string.ui_settingsscreen_passphrase_weekly_copy_title),
            confirmLabel = stringResource(R.string.ui_settingsscreen_save_passphrase),
            hint = stringResource(R.string.ui_settingsscreen_passphrase_weekly_copy_hint),
            sealing = true,
            onDismiss = { folderPassphrase = false },
            onSubmit = { pass ->
                BackupFolder.setPassphrase(context, pass)
                folderPassphrase = false
                refresh++
                onMessage(weeklyCopySetUpMessage)
            },
        )
    }

    importPreview?.let { incoming ->
        val diff = importDiff
        val backupImportedMessage = stringResource(R.string.ui_settingsscreen_backup_imported)
        val importFailedMessage = stringResource(R.string.ui_settingsscreen_import_failed)
        AlertDialog(
            onDismissRequest = { importPreview = null },
            title = { Text(stringResource(R.string.ui_settingsscreen_replace_this_budget_with_the)) },
            text = { Text(importPreviewText(diff)) },
            confirmButton = {
                TextButton(onClick = {
                    val ok = actions.importBackup(incoming)
                    importPreview = null
                    undoPoint = BudgetStore.undoPoint(context)
                    refresh++
                    onMessage(if (ok) backupImportedMessage else importFailedMessage)
                }) { Text(stringResource(R.string.ui_settingsscreen_import)) }
            },
            dismissButton = { TextButton(onClick = { importPreview = null }) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
        )
    }

    if (sealingExport) {
        val couldNotSealMessage = stringResource(R.string.ui_settingsscreen_could_not_seal_file)
        PassphraseDialog(
            title = stringResource(R.string.ui_settingsscreen_seal_this_backup),
            confirmLabel = stringResource(R.string.ui_settingsscreen_seal_and_save),
            hint = stringResource(R.string.ui_settingsscreen_seal_backup_hint),
            error = passphraseError,
            sealing = true,
            onDismiss = { sealingExport = false },
            onSubmit = { passphrase ->
                val sealed = BackupSeal.seal(BudgetStore.encode(state).toString(), passphrase)
                if (sealed == null) {
                    passphraseError = couldNotSealMessage
                } else {
                    sealedText = sealed
                    sealingExport = false
                    sealedLauncher.launch("nightly-budget-sealed.json")
                }
            },
        )
    }

    sealedImport?.let { text ->
        val passphraseDoesNotOpenMessage = stringResource(
            R.string.ui_settingsscreen_passphrase_does_not_open,
        )
        val openedNotBackupMessage = stringResource(
            R.string.ui_settingsscreen_file_opened_not_backup,
        )
        PassphraseDialog(
            title = stringResource(R.string.ui_settingsscreen_open_this_backup),
            confirmLabel = stringResource(R.string.ui_settingsscreen_open),
            hint = stringResource(R.string.ui_settingsscreen_open_backup_hint),
            error = passphraseError,
            sealing = false,
            onDismiss = { sealedImport = null },
            onSubmit = { passphrase ->
                val plain = BackupSeal.open(text, passphrase)
                if (plain == null) {
                    passphraseError = passphraseDoesNotOpenMessage
                    return@PassphraseDialog
                }
                val restored = runCatching { BudgetStore.decodeBackup(JSONObject(plain)) }.getOrNull()
                if (restored == null) {
                    passphraseError = openedNotBackupMessage
                } else {
                    sealedImport = null
                    importDiff = BackupDiff.between(state, restored)
                    importPreview = restored
                }
            },
        )
    }

    if (showWalkthrough) {
        WalkthroughDialog(onDismiss = { showWalkthrough = false })
    }

    if (confirmErase) {
        var confirmation by remember { mutableStateOf("") }
        val word = stringResource(R.string.gigbudget_erase_word)
        val failed = stringResource(R.string.gigbudget_erase_failed)
        AlertDialog(
            onDismissRequest = { confirmErase = false },
            title = { Text(stringResource(R.string.gigbudget_erase_title)) },
            text = {
                Column(
                    modifier = Modifier.scrollDialogContent(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(stringResource(R.string.gigbudget_erase_help))
                    Text(stringResource(R.string.gigbudget_erase_confirm, word))
                    OutlinedTextField(value = confirmation, onValueChange = { confirmation = it }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = confirmation.trim().equals(word, ignoreCase = true),
                    onClick = {
                        val cleared = runCatching {
                            context.getSystemService(android.app.ActivityManager::class.java)?.clearApplicationUserData() == true
                        }.getOrDefault(false)
                        if (!cleared) onMessage(failed)
                        confirmErase = false
                    },
                ) { Text(stringResource(R.string.gigbudget_erase_title), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmErase = false }) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
        )
    }

    if (confirmClear) {
        val allDataClearedMessage = stringResource(R.string.ui_settingsscreen_all_data_cleared)
        val couldNotClearDataMessage = stringResource(R.string.ui_settingsscreen_could_not_clear_data)
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.ui_settingsscreen_clear_all_data)) },
            text = { Text(stringResource(R.string.ui_settingsscreen_clear_all_data_help)) },
            confirmButton = {
                TextButton(onClick = {
                    if (actions.clearAll()) {
                        refresh++
                        confirmClear = false
                        onMessage(allDataClearedMessage)
                    } else {
                        confirmClear = false
                        onMessage(couldNotClearDataMessage)
                    }
                }) { Text(stringResource(R.string.ui_settingsscreen_clear_all)) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
        )
    }

    if (pickingShiftStart || pickingShiftEnd) {
        val editingStart = pickingShiftStart
        val nightWindow = editingNightDay?.let { day ->
            state.settings.shiftWindowFor(
                java.time.LocalDate.now().with(java.time.temporal.TemporalAdjusters.nextOrSame(day)),
            )
        }
        val initial = if (editingStart) {
            nightWindow?.let { LocalTime.of(it.startMinuteOfDay / 60, it.startMinuteOfDay % 60) }
                ?: state.settings.shiftStartTime
        } else {
            pendingShiftEndMinute?.let { java.time.LocalTime.of(it / 60, it % 60) }
                ?: nightWindow?.let { LocalTime.of(it.endMinuteOfDay / 60, it.endMinuteOfDay % 60) }
                ?: state.settings.shiftEndTime
        }
        val picker = rememberTimePickerState(
            initialHour = initial.hour,
            initialMinute = initial.minute,
        )
        val shiftTimeInvalidMessage = stringResource(
            R.string.ui_settingsscreen_shift_time_invalid_time,
        )
        AlertDialog(
            onDismissRequest = {
                pickingShiftStart = false
                pickingShiftEnd = false
                editingNightDay = null
                if (pendingShiftEndMinute != null && !confirmingPassedShiftEnd) {
                    pendingShiftEndMinute = null
                }
            },
            title = {
                val day = editingNightDay?.getDisplayName(TextStyle.FULL, locale)
                Text(
                    when {
                        editingStart && day == null -> stringResource(
                            R.string.ui_settingsscreen_shift_starts,
                        )
                        editingStart -> stringResource(
                            R.string.ui_settingsscreen_day_shift_starts,
                            day ?: "",
                        )
                        day == null -> stringResource(R.string.ui_settingsscreen_shift_ends)
                        else -> stringResource(R.string.ui_settingsscreen_day_shift_ends, day)
                    },
                )
            },
            text = {
                Column(
                    modifier = Modifier.scrollDialogContent(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    TimePicker(state = picker)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(
                            if (editingStart) {
                                R.string.ui_settingsscreen_time_picker_start_help
                            } else {
                                R.string.ui_settingsscreen_time_picker_end_help
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val minute = picker.hour * 60 + picker.minute
                        val currentWindow = nightWindow
                        val candidateStart = if (editingStart) minute
                            else currentWindow?.startMinuteOfDay ?: state.settings.startMinuteOfDay
                        val candidateEnd = if (editingStart) currentWindow?.endMinuteOfDay
                            ?: state.settings.shiftEndMinuteOfDay else minute
                        val candidateLength = (candidateEnd - candidateStart + 1_440) % 1_440
                        if (candidateLength !in 60..720) {
                            shiftWindowError = shiftTimeInvalidMessage
                            return@TextButton
                        }
                        shiftWindowError = null
                        val day = editingNightDay
                        if (day != null) {
                            pendingNightShiftWindow = day to ShiftWindow(candidateStart, candidateEnd)
                            editingNightDay = null
                        } else if (editingStart) {
                            actions.setShiftStartTime(minute)
                        } else {
                            requestShiftEndChange(minute)
                        }
                        pickingShiftStart = false
                        pickingShiftEnd = false
                        // Keep the pending end when it was just routed to the running-shift
                        // confirmation; clearing it here is what made that dialog never show.
                        if (day == null && !confirmingShiftEndChange &&
                            pendingShiftEndMinute != null && !confirmingPassedShiftEnd
                        ) {
                            pendingShiftEndMinute = null
                        }
                    },
                ) {
                    Text(
                        stringResource(
                            if (editingNightDay != null) {
                                R.string.ui_settingsscreen_preview_change
                            } else {
                                R.string.ui_dialogs_set_time
                            },
                        ),
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pickingShiftStart = false
                        pickingShiftEnd = false
                        editingNightDay = null
                        pendingShiftEndMinute = null
                    },
                ) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) }
            },
        )
    }

    if (pickingCutoffTime) {
        val picker = rememberTimePickerState(
            initialHour = state.settings.cutoffTime.hour,
            initialMinute = state.settings.cutoffTime.minute,
        )
        AlertDialog(
            onDismissRequest = { pickingCutoffTime = false },
            title = { Text(stringResource(R.string.ui_settingsscreen_budget_day_changes)) },
            text = { TimePicker(state = picker, modifier = Modifier.scrollDialogContent()) },
            confirmButton = {
                TextButton(onClick = {
                    pendingCutoffMinute = picker.hour * 60 + picker.minute
                    pickingCutoffTime = false
                }) { Text(stringResource(R.string.ui_settingsscreen_preview_change)) }
            },
            dismissButton = { TextButton(onClick = { pickingCutoffTime = false }) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
        )
    }

    val pendingEnd = pendingShiftEndMinute
    if (confirmingShiftEndChange && pendingEnd != null) {
        val currentDeadline = state.activeShiftEndAtMillis
        val proposedDeadline = state.activeShiftStartedAt?.let { startedAt ->
            ShiftSchedule.editedEndForCurrentWindowAtMillis(
                startedAtMillis = startedAt,
                currentEndAtMillis = currentDeadline,
                settings = state.settings,
                newEndMinuteOfDay = pendingEnd,
            )
        }
        val unavailableText = stringResource(R.string.ui_settingsscreen_unavailable)
        val endSavedFutureMessage = stringResource(
            R.string.ui_settingsscreen_end_saved_future_shifts,
        )
        val thisShiftWillEndTemplate = stringResource(R.string.ui_settingsscreen_this_shift_will_end)
        val applyEndFailedMessage = stringResource(
            R.string.ui_settingsscreen_could_not_apply_end_time,
        )
        AlertDialog(
            onDismissRequest = {
                confirmingShiftEndChange = false
                pendingShiftEndMinute = null
            },
            title = { Text(stringResource(R.string.ui_settingsscreen_a_shift_is_running)) },
            text = {
                Text(
                    stringResource(
                        R.string.ui_settingsscreen_running_shift_end_help,
                        settingsDateTime(currentDeadline),
                        proposedDeadline?.let(::settingsDateTime) ?: unavailableText,
                    ),
                )
            },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = {
                        actions.setShiftEndTime(pendingEnd)
                        confirmingShiftEndChange = false
                        pendingShiftEndMinute = null
                        onMessage(endSavedFutureMessage)
                    }) { Text(stringResource(R.string.ui_settingsscreen_future_shifts_only)) }
                    TextButton(onClick = {
                        val deadline = proposedDeadline
                        if (deadline == null || deadline <= System.currentTimeMillis()) {
                            confirmingShiftEndChange = false
                            confirmingPassedShiftEnd = true
                        } else if (actions.applyShiftEndToActiveShift(pendingEnd)) {
                            confirmingShiftEndChange = false
                            pendingShiftEndMinute = null
                            onMessage(
                                String.format(
                                    Locale.getDefault(),
                                    thisShiftWillEndTemplate,
                                    settingsDateTime(deadline),
                                ),
                            )
                        } else {
                            shiftWindowError = applyEndFailedMessage
                            confirmingShiftEndChange = false
                        }
                    }) { Text(stringResource(R.string.ui_settingsscreen_apply_to_current_shift)) }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    confirmingShiftEndChange = false
                    pendingShiftEndMinute = null
                }) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) }
            },
        )
    }

    if (confirmingPassedShiftEnd && pendingEnd != null) {
        val proposedDeadline = state.activeShiftStartedAt?.let { startedAt ->
            ShiftSchedule.editedEndForCurrentWindowAtMillis(
                startedAtMillis = startedAt,
                currentEndAtMillis = state.activeShiftEndAtMillis,
                settings = state.settings,
                newEndMinuteOfDay = pendingEnd,
            )
        }
        val shiftClosedNowMessage = stringResource(R.string.ui_settingsscreen_shift_closed_now)
        AlertDialog(
            onDismissRequest = { confirmingPassedShiftEnd = false },
            title = { Text(stringResource(R.string.ui_settingsscreen_that_time_has_passed)) },
            text = {
                Text(
                    stringResource(
                        R.string.ui_settingsscreen_passed_shift_end_help,
                        proposedDeadline?.let(::settingsDateTime) ?: "",
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    actions.setShiftEndTime(pendingEnd)
                    actions.stopShift()
                    confirmingPassedShiftEnd = false
                    pendingShiftEndMinute = null
                    onMessage(shiftClosedNowMessage)
                }) { Text(stringResource(R.string.ui_settingsscreen_close_shift_now)) }
            },
            dismissButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = {
                        confirmingPassedShiftEnd = false
                        pickingShiftEnd = true
                    }) { Text(stringResource(R.string.ui_settingsscreen_edit_time)) }
                    TextButton(onClick = {
                        confirmingPassedShiftEnd = false
                        pendingShiftEndMinute = null
                    }) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) }
                }
            },
        )
    }

    if (copyingShiftTimes) {
        val date = Dates.nightDateAt(state.settings)
            .with(java.time.temporal.TemporalAdjusters.nextOrSame(copyShiftFrom))
        val sourceWindow = state.settings.shiftWindowFor(date)
        val startLabel = Dates.clockLabel(
            LocalTime.of(sourceWindow.startMinuteOfDay / 60, sourceWindow.startMinuteOfDay % 60),
        )
        val endLabel = Dates.clockLabel(
            LocalTime.of(sourceWindow.endMinuteOfDay / 60, sourceWindow.endMinuteOfDay % 60),
        )
        val sourceName = copyShiftFrom.getDisplayName(TextStyle.FULL, locale)
        val copyLineTemplate = stringResource(R.string.ui_settingsscreen_copy_shift_times_line)
        val copiedTimesTemplate = stringResource(R.string.ui_settingsscreen_copied_times_to_days)
        AlertDialog(
            onDismissRequest = { copyingShiftTimes = false },
            title = { Text(stringResource(R.string.ui_settingsscreen_copy_shift_times)) },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(stringResource(R.string.ui_settingsscreen_copy_hours_from))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        DayOfWeek.entries.forEach { day ->
                            FilterChip(
                                selected = copyShiftFrom == day,
                                onClick = { copyShiftFrom = day },
                                label = { Text(day.getDisplayName(TextStyle.SHORT, locale)) },
                            )
                        }
                    }
                    Text(
                        String.format(
                            locale,
                            copyLineTemplate,
                            sourceName,
                            startLabel,
                            endLabel,
                        ),
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        DayOfWeek.entries.filter { it != copyShiftFrom }.forEach { day ->
                            FilterChip(
                                selected = day in copyShiftTo,
                                onClick = {
                                    copyShiftTo = if (day in copyShiftTo) copyShiftTo - day
                                    else copyShiftTo + day
                                },
                                label = { Text(day.getDisplayName(TextStyle.SHORT, locale)) },
                            )
                        }
                    }
                    Text(
                        stringResource(R.string.ui_settingsscreen_copy_shift_times_help),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = copyShiftTo.isNotEmpty(),
                    onClick = {
                        copyShiftTo.forEach { day ->
                            actions.setNightShiftWindow(
                                day,
                                sourceWindow.startMinuteOfDay,
                                sourceWindow.endMinuteOfDay,
                            )
                        }
                        val days = copyShiftTo.sortedBy { it.value }
                            .joinToString { it.getDisplayName(TextStyle.SHORT, locale) }
                        copyingShiftTimes = false
                        onMessage(
                            String.format(
                                Locale.getDefault(),
                                copiedTimesTemplate,
                                startLabel,
                                endLabel,
                                days,
                            ),
                        )
                    },
                ) {
                    Text(
                        stringResource(
                            if (copyShiftTo.size == 1) {
                                R.string.ui_settingsscreen_copy_to_night_one
                            } else {
                                R.string.ui_settingsscreen_copy_to_night_many
                            },
                            copyShiftTo.size,
                        ),
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { copyingShiftTimes = false }) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) }
            },
        )
    }

    pendingNightShiftWindow?.let { (day, window) ->
        val dayShiftSavedTemplate = stringResource(R.string.ui_settingsscreen_day_shift_saved)
        ShiftWindowChangePreviewDialog(
            state = state,
            day = day,
            window = window,
            locale = locale,
            onDismiss = { pendingNightShiftWindow = null },
            onConfirm = {
                actions.setNightShiftWindow(day, window.startMinuteOfDay, window.endMinuteOfDay)
                pendingNightShiftWindow = null
                onMessage(
                    String.format(
                        Locale.getDefault(),
                        dayShiftSavedTemplate,
                        day.getDisplayName(TextStyle.SHORT, locale),
                    ),
                )
            },
        )
    }

    pendingCutoffMinute?.let { minute ->
        val budgetDayClosesTemplate = stringResource(
            R.string.ui_settingsscreen_budget_day_now_closes,
        )
        CutoffChangePreviewDialog(
            state = state,
            minuteOfDay = minute,
            onDismiss = { pendingCutoffMinute = null },
            onConfirm = {
                actions.setCutoffTime(minute)
                pendingCutoffMinute = null
                onMessage(
                    String.format(
                        Locale.getDefault(),
                        budgetDayClosesTemplate,
                        Dates.clockLabel(LocalTime.of(minute / 60, minute % 60)),
                    ),
                )
            },
        )
    }
}

@Composable
private fun restorePreviewText(preview: BudgetStore.SnapshotInfo): String {
    val bills = if (preview.bills == 1) {
        stringResource(R.string.ui_settingsscreen_open_bill_one, preview.bills)
    } else {
        stringResource(R.string.ui_settingsscreen_open_bill_many, preview.bills)
    }
    val nights = if (preview.shifts == 1) {
        stringResource(R.string.ui_settingsscreen_night_one, preview.shifts)
    } else {
        stringResource(R.string.ui_settingsscreen_night_many, preview.shifts)
    }
    val fillUps = if (preview.fillUps == 1) {
        stringResource(R.string.ui_settingsscreen_fillup_one, preview.fillUps)
    } else {
        stringResource(R.string.ui_settingsscreen_fillup_many, preview.fillUps)
    }
    return stringResource(
        R.string.ui_settingsscreen_restore_preview_summary,
        preview.savedAt,
        Money.format(preview.balancesCents),
        bills,
        nights,
        fillUps,
    )
}

@Composable
internal fun importPreviewText(diff: BackupDiff?): String {
    val finalNote = stringResource(R.string.ui_settingsscreen_import_final_note)
    if (diff == null) return finalNote
    val billsAfter = if (diff.billsAfter == 1) {
        stringResource(R.string.ui_settingsscreen_bill_one, diff.billsAfter)
    } else {
        stringResource(R.string.ui_settingsscreen_bill_many, diff.billsAfter)
    }
    val nightsAfter = if (diff.nightsAfter == 1) {
        stringResource(R.string.ui_settingsscreen_night_one, diff.nightsAfter)
    } else {
        stringResource(R.string.ui_settingsscreen_night_many, diff.nightsAfter)
    }
    val billsAdded = if (diff.billsAdded == 1) {
        stringResource(R.string.ui_settingsscreen_bill_one, diff.billsAdded)
    } else {
        stringResource(R.string.ui_settingsscreen_bill_many, diff.billsAdded)
    }
    val nightsAdded = if (diff.nightsAdded == 1) {
        stringResource(R.string.ui_settingsscreen_night_one, diff.nightsAdded)
    } else {
        stringResource(R.string.ui_settingsscreen_night_many, diff.nightsAdded)
    }
    val fileHolds = stringResource(
        R.string.ui_settingsscreen_import_file_holds,
        billsAfter,
        nightsAfter,
    )
    val addsBills = stringResource(
        R.string.ui_settingsscreen_import_adds_removes,
        billsAdded,
        diff.billsRemoved,
    )
    val addsNights = stringResource(
        R.string.ui_settingsscreen_import_adds_removes,
        nightsAdded,
        diff.nightsRemoved,
    )
    val moneyOnHand = stringResource(
        R.string.ui_settingsscreen_import_money_on_hand,
        Money.format(diff.balancesBeforeCents),
        Money.format(diff.balancesAfterCents),
    )
    val takesAway = stringResource(R.string.ui_settingsscreen_import_takes_away)
    return buildString {
        appendLine(fileHolds)
        appendLine()
        appendLine(addsBills)
        appendLine(addsNights)
        appendLine(moneyOnHand)
        if (diff.losesAnything) {
            appendLine()
            appendLine(takesAway)
        }
        appendLine()
        append(finalNote)
    }
}

@Composable
private fun ShiftWindowChangePreviewDialog(
    state: AppState,
    day: DayOfWeek,
    window: ShiftWindow,
    locale: Locale,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val zone = ZoneId.systemDefault()
    val nowMillis = remember(day, window) { System.currentTimeMillis() }
    val now = remember(nowMillis) { LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), zone) }
    val start = LocalTime.of(window.startMinuteOfDay / 60, window.startMinuteOfDay % 60)
    val end = LocalTime.of(window.endMinuteOfDay / 60, window.endMinuteOfDay % 60)
    val date = now.toLocalDate().with(java.time.temporal.TemporalAdjusters.nextOrSame(day))
    val night = if (LocalDateTime.of(date, start).isAfter(now)) date else date.plusWeeks(1)
    val nextSettings = remember(state.settings, day, window) {
        state.settings.copy(
            nightShiftWindows = state.settings.nightShiftWindows + (day to window),
        )
    }
    val startAt = ShiftSchedule.localDateTimeAtMillis(night, start, zone)
    val endAt = ShiftSchedule.nightEndAtMillis(night, nextSettings, zone)
    val cutoffAt = ShiftSchedule.budgetBoundaryAtMillis(night.plusDays(1), nextSettings, zone)
    val budgetDates = ShiftAttribution.dates(startAt, endAt, nextSettings, zone)
    val currentBudgetDate = Dates.nightDateAt(state.settings, nowMillis, zone)
    val beforeTarget = remember(state, currentBudgetDate, nowMillis) {
        TargetEngine.compute(state, currentBudgetDate, now.toLocalTime(), now)
    }
    val afterTarget = remember(state, nextSettings, currentBudgetDate, nowMillis) {
        TargetEngine.compute(state.copy(settings = nextSettings), currentBudgetDate, now.toLocalTime(), now)
    }
    val beforeNight = beforeTarget.week.firstOrNull { it.date == night }
    val afterNight = afterTarget.week.firstOrNull { it.date == night }
    val targetChanged = beforeNight?.totalCents != afterNight?.totalCents ||
        beforeNight?.shortfallCents != afterNight?.shortfallCents
    val upcomingBill = remember(state.items, startAt, endAt) {
        state.items.asSequence()
            .filter { !it.closed && !it.paused && it.due != null && state.remainingFor(it) > 0L }
            .mapNotNull { item ->
                val due = item.due ?: return@mapNotNull null
                val dueAt = ShiftSchedule.localDateTimeAtMillis(due, item.dueClock ?: LocalTime.MAX, zone)
                Triple(item, dueAt, dueAt.let { it > endAt })
            }
            .filter { (_, dueAt, _) -> dueAt >= startAt }
            .minByOrNull { it.second }
    }
    val dayName = day.getDisplayName(TextStyle.FULL, locale)
    val listAnd = stringResource(R.string.ui_settingsscreen_list_and)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_settingsscreen_review_day_shift, dayName)) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    stringResource(
                        R.string.ui_settingsscreen_night_window_line,
                        Dates.short(night),
                        Dates.clockLabel(start),
                        Dates.clockLabel(end),
                    ),
                )
                Text(
                    stringResource(
                        R.string.ui_settingsscreen_shift_ends_budget_closes,
                        settingsDateTime(endAt),
                        settingsDateTime(cutoffAt),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (budgetDates.size > 1) {
                    Text(
                        stringResource(
                            R.string.ui_settingsscreen_crosses_cutoff,
                            budgetDates.joinToString(listAnd) { Dates.short(it) },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else {
                    Text(
                        stringResource(
                            R.string.ui_settingsscreen_stays_on_budget_night,
                            Dates.short(night),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (targetChanged && beforeNight != null && afterNight != null) {
                    Text(
                        stringResource(
                            R.string.ui_settingsscreen_target_change_line,
                            Dates.short(night),
                            Money.format(beforeNight.totalCents),
                            Money.format(afterNight.totalCents),
                            Money.format(beforeNight.shortfallCents),
                            Money.format(afterNight.shortfallCents),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                upcomingBill?.let { (item, dueAt, afterShift) ->
                    Text(
                        stringResource(
                            if (afterShift) {
                                R.string.ui_settingsscreen_next_bill_deadline_after
                            } else {
                                R.string.ui_settingsscreen_next_bill_deadline_cannot_fund
                            },
                            item.name,
                            settingsDateTime(dueAt),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (afterShift) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.error,
                    )
                }
                Text(
                    stringResource(R.string.ui_settingsscreen_shift_window_review_help),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { Button(onClick = onConfirm) { Text(stringResource(R.string.ui_settingsscreen_save_shift_times)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_settingsscreen_keep_current_times)) } },
    )
}

@Composable
private fun CutoffChangePreviewDialog(
    state: AppState,
    minuteOfDay: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val zone = ZoneId.systemDefault()
    val nowMillis = remember(minuteOfDay) { System.currentTimeMillis() }
    val now = remember(nowMillis) { LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), zone) }
    val proposedSettings = remember(state.settings, minuteOfDay) {
        state.settings.copy(
            nightCutoffHour = minuteOfDay / 60,
            nightCutoffMinuteOfDay = minuteOfDay,
            nightCutoffFollowsShiftEnd = false,
        )
    }
    val beforeDate = Dates.nightDateAt(state.settings, nowMillis, zone)
    val afterDate = Dates.nightDateAt(proposedSettings, nowMillis, zone)
    val before = remember(state, beforeDate, nowMillis) {
        TargetEngine.compute(state, beforeDate, now.toLocalTime(), now)
    }
    val after = remember(state, proposedSettings, afterDate, nowMillis) {
        TargetEngine.compute(state.copy(settings = proposedSettings), afterDate, now.toLocalTime(), now)
    }
    val beforeNight = before.week.firstOrNull { it.date == beforeDate }
    val afterNight = after.week.firstOrNull { it.date == afterDate }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_settingsscreen_review_budget_cutoff)) },
        text = {
            Column(
                modifier = Modifier.scrollDialogContent(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    stringResource(
                        R.string.ui_settingsscreen_before_closes,
                        Dates.short(beforeDate),
                        budgetNightEndLabel(state.settings, beforeDate),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    stringResource(
                        R.string.ui_settingsscreen_target_left_line,
                        Money.format(beforeNight?.totalCents ?: 0L),
                        Money.format(beforeNight?.shortfallCents ?: 0L),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    stringResource(
                        R.string.ui_settingsscreen_after_closes,
                        Dates.short(afterDate),
                        budgetNightEndLabel(proposedSettings, afterDate),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    stringResource(
                        R.string.ui_settingsscreen_target_left_line,
                        Money.format(afterNight?.totalCents ?: 0L),
                        Money.format(afterNight?.shortfallCents ?: 0L),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    stringResource(R.string.ui_settingsscreen_cutoff_change_help),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { Button(onClick = onConfirm) { Text(stringResource(R.string.ui_settingsscreen_apply_cutoff)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_settingsscreen_keep_current_cutoff)) } },
    )
}

/** The live Activity behind a Compose context, needed by Play's purchase sheet. */
private fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun settingsClock(hour: Int): String = when {
    hour == 0 -> "12a"
    hour < 12 -> "${hour}a"
    hour == 12 -> "12p"
    else -> "${hour - 12}p"
}

internal fun settingsDateTime(epochMillis: Long): String {
    val local = java.time.Instant.ofEpochMilli(epochMillis)
        .atZone(java.time.ZoneId.systemDefault())
    val date = Dates.short(local.toLocalDate())
    val time = Dates.clockLabel(local.toLocalTime())
    return com.steven.nightlybudget.domain.DomainText.t("$date at $time", "$date a las $time")
}

/**
 * A settings group that is opened rather than scrolled past. The screen drew every card at once, so
 * finding the Gemini key or a restore point meant hunting through the shift timer, the widget tools
 * and the exports; each group now says what it holds and opens on a tap, one at a time, so the page
 * stays short enough to see what is in it.
 */
@Composable
private fun CollapsibleHeader(
    title: String,
    summary: String,
    open: Boolean,
    onToggle: () -> Unit,
) {
    // The chevron turns to point at what the tap did, so the row reads as open or shut even when the
    // card beneath it has scrolled out of view.
    val stateText = stringResource(
        if (open) R.string.ui_settingsscreen_expanded else R.string.ui_settingsscreen_collapsed,
    )
    val rotation by animateFloatAsState(
        targetValue = if (open) 180f else 0f,
        animationSpec = spring(stiffness = 700f),
        label = "sectionChevron",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .clickable(role = Role.Button, onClick = onToggle)
            .semantics { stateDescription = stateText }
            .padding(start = 12.dp, end = 10.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = summary,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            imageVector = Icons.Filled.KeyboardArrowDown,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp).rotate(rotation),
        )
    }
}
