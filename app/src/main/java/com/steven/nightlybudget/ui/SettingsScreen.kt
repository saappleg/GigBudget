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
import androidx.compose.foundation.gestures.scrollBy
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
import com.steven.nightlybudget.domain.Coach
import com.steven.nightlybudget.domain.CsvExport
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.PayoutTiming
import com.steven.nightlybudget.domain.ProFeature
import com.steven.nightlybudget.domain.ProPlan
import com.steven.nightlybudget.domain.SettingsSearch
import com.steven.nightlybudget.domain.ShiftAttribution
import com.steven.nightlybudget.domain.ShiftSchedule
import com.steven.nightlybudget.domain.ShiftWindow
import com.steven.nightlybudget.domain.TargetEngine
import com.steven.nightlybudget.domain.ThemeMode
import com.steven.nightlybudget.domain.Tier
import com.steven.nightlybudget.reminders.Reminders
import com.steven.nightlybudget.reminders.TonightTileService
import com.steven.nightlybudget.widget.WidgetUpdater
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.res.stringResource
import com.steven.nightlybudget.R

private enum class NotificationSetting { REMINDER, PACE, LIVE, NUDGE }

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
) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0] ?: Locale.ROOT
    val clipboard = LocalClipboard.current
    val clipboardScope = rememberCoroutineScope()
    var showWalkthrough by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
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

    // The budget night the cards read: the tax quarter, the service estimate and the cost per mile
    // all agree with what Tonight and Plan call today.
    val today = remember(state.settings) { Dates.nightDateAt(state.settings) }

    // Search over the fold-outs: a match opens its group instead of leaving the driver to scroll.
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val searchResults = remember(searchQuery) { SettingsSearch.find(searchQuery) }
    val listState = rememberLazyListState()

    // The weekly sealed copy's test and write run off the main thread and report back here.
    var backupBusy by remember { mutableStateOf(false) }
    var backupMessage by remember { mutableStateOf<String?>(null) }

    // Play Billing connects only when the options list is opened, and closes when Settings leaves.
    // Nothing is granted here: the gateway reports what Play owns, and that answer is written
    // through the one entitlement action.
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

    fun jumpToSection(key: String) {
        searchQuery = ""
        openSection = key
        clipboardScope.launch {
            listState.scrollToItem(0)
            val headerKey = "$key-header"
            var steps = 0
            while (steps++ < 80) {
                if (listState.layoutInfo.visibleItemsInfo.any { it.key == headerKey }) break
                if (listState.scrollBy(260f) == 0f) break
            }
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
                null -> Unit
            }
        } else if (setting != null) {
            onMessage(
                "Notifications are off for Gig Budget. Allow them in Android settings to turn this on.",
            )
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
            }
        } else {
            settingAfterPermission = setting
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun requestShiftEndChange(minuteOfDay: Int) {
        val minute = minuteOfDay.coerceIn(0, 1_439)
        val length = (minute - state.settings.startMinuteOfDay + 1_440) % 1_440
        if (length !in 60..720) {
            shiftWindowError = "That end creates a shift shorter than 1 hour or longer than 12 hours. The saved time was left unchanged."
            return
        }
        shiftWindowError = null
        if (state.activeShiftStartedAt != null) {
            pendingShiftEndMinute = minute
            confirmingShiftEndChange = true
        } else {
            actions.setShiftEndTime(minute)
            onMessage("Shift end saved · ${Dates.clockLabel(java.time.LocalTime.of(minute / 60, minute % 60))}")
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
        onMessage(if (ok) "CSV saved" else "Could not save that CSV")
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
        onMessage(if (ok) "Backup saved" else "Could not save that backup")
    }
    val restoreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull()
        if (text == null) {
            onMessage("That file could not be read")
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
            onMessage("That file is not a Gig Budget backup")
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
        onMessage(if (ok) "Sealed backup saved" else "Could not save that backup")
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
            item(key = "settings-search-results") {
                PanelCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        if (searchResults.isEmpty()) {
                            Text(
                                "No setting matches \"${searchQuery.trim()}\".",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            searchResults.forEach { result ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .clickable(role = Role.Button) {
                                            jumpToSection(result.sectionKey)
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

        item(key = "shift-header") {
            CollapsibleHeader(
                title = "Shift schedule",
                summary = if (state.settings.nightCutoffFollowsShiftEnd) {
                    "Cutoff follows each night's shift end · default ${state.settings.shiftWindowLabel}"
                } else {
                    "Budget night ends ${Dates.clockLabel(state.settings.cutoffTime)} · default ${state.settings.shiftWindowLabel}"
                },
                open = openSection == "shift",
                onToggle = { openSection = if (openSection == "shift") null else "shift" },
            )
        }
        // Shift schedule and cutoff
        if (openSection == "shift") {
        item(key = "shift") {
            PanelCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text("Default shift window", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "The shift stops automatically at Ends. Day cut-off decides which budget night " +
                            "receives earnings and bills. They can match or use separate times.",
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
                                Text("Starts", style = MaterialTheme.typography.labelSmall)
                                Text(Dates.clockLabel(state.settings.shiftStartTime))
                            }
                        }
                        OutlinedButton(
                            onClick = { pickingShiftEnd = true },
                            modifier = Modifier.weight(1f),
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("Ends", style = MaterialTheme.typography.labelSmall)
                                Text(Dates.clockLabel(state.settings.shiftEndTime))
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "${state.settings.shiftWindowLabel} · " +
                            "${Coach.shiftHoursLabel(state.settings.shiftWindowMinutes)} hours",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Day cut-off", style = MaterialTheme.typography.labelMedium)
                            Text(
                                "Next budget night starts " + settingsDateTime(
                                    ShiftSchedule.nextBudgetBoundaryAfterMillis(settings = state.settings),
                                ) + ".",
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
                        Text("Use shift end as day cut-off", modifier = Modifier.weight(1f))
                        Switch(
                            checked = state.settings.nightCutoffFollowsShiftEnd,
                            onCheckedChange = actions::setCutoffFollowsShiftEnd,
                        )
                    }
                    Text(
                        "The cutoff assigns this night’s earnings. It does not stop the timer unless it matches Ends.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    FormSection(
                        title = "Per-night hours",
                        summary = if (shiftWindowError != null) {
                            "Shift time needs to be 1–12 hours"
                        } else {
                            "Different start and end times for each weekday"
                        },
                        initiallyExpanded = false,
                    ) {
                        Text(
                            "Times repeat each week. Each day can have its own start and end; an earlier end is the next morning. Days without an override use the default above.",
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
                                Text("to", style = MaterialTheme.typography.bodySmall)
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
                        (if (state.activeShiftStartedAt != null) "This shift ends " else "Next shift ends ") +
                            settingsDateTime(shownEndAt),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val upcomingNight = Dates.nightDateAt(state.settings)
                    val windowMinutes = state.settings.shiftMinutesFor(upcomingNight)
                    if (windowMinutes !in 60..720) {
                        Text(
                            "Choose shift times for ${upcomingNight.dayOfWeek.getDisplayName(TextStyle.FULL, locale)} between 1 and 12 hours apart before starting a shift.",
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
                        Text(
                            "Android may delay automatic stopping while this app is closed until exact alarms are allowed.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(AndroidSettings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                                        .setData(android.net.Uri.parse("package:${context.packageName}")),
                                )
                            }.onFailure { onMessage("Open Android settings and allow alarms and reminders for Gig Budget.") }
                        }) { Text(stringResource(R.string.ui_settingsscreen_allow_exact_alarms)) }
                    }
                    FormSection(
                        title = "Quick shift length",
                        summary = "Adjusts the default shift end",
                        initiallyExpanded = false,
                    ) {
                        Text(
                            "Choosing a length changes Ends. The new time is confirmed before it is saved.",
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
                                    label = { Text("${Coach.shiftHoursLabel(minutes)} hr") },
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                }
            }
        }

        }

        item(key = "floor-header") {
            CollapsibleHeader(
                title = "Hourly earning floor",
                summary = if (state.settings.nightFloorCents > 0L) {
                    "${Money.format(state.settings.nightFloorCents)} per hour"
                } else {
                    "No hourly floor set"
                },
                open = openSection == "floor",
                onToggle = { openSection = if (openSection == "floor") null else "floor" },
            )
        }
        if (openSection == "floor") {
        item(key = "floor") {
            PanelCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("What an hour is worth", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "The nightly number comes from your bills, so a week with small bills can " +
                            "read as covered at any rate at all. Your own floor grades the night " +
                            "itself: the close-out and the night list say when an hour paid less than " +
                            "this, whatever the rent happened to be.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    EditableMoneyField(
                        label = "Your floor per hour",
                        cents = state.settings.nightFloorCents,
                        onCommit = { actions.setNightFloor(it) },
                    )
                    Text(
                        if (state.settings.nightFloorCents > 0L) {
                            "A thin night is named on the close-out and marked in the night list. " +
                                "Zero turns the grade off."
                        } else {
                            "No floor set, so nights are read only against their bills."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        }

        item(key = "alerts-header") {
            CollapsibleHeader(
                title = "Alerts & live display",
                summary = if (!notificationsAllowed) {
                    "Android notifications are blocked"
                } else {
                    listOfNotNull(
                        "Shift reminder".takeIf { state.settings.remindersEnabled },
                        "Pace warning".takeIf { state.settings.paceAlertEnabled },
                        "Live number".takeIf { state.settings.liveNotificationEnabled },
                    ).ifEmpty { listOf("All alerts off") }.joinToString(" · ")
                },
                open = openSection == "alerts",
                onToggle = { openSection = if (openSection == "alerts") null else "alerts" },
            )
        }
        if (openSection == "alerts") {
        if (!notificationsAllowed) {
            item(key = "notification-permission") {
                PanelCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text("Android notifications are off", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Reminders and live updates cannot appear until notifications are " +
                                "allowed for Gig Budget.",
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

        item(key = "reminder") {
            PanelCard(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Shift reminder", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "One hour before each scheduled shift, with that night's target and actions to " +
                                "log earnings or skip the night.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = state.settings.remindersEnabled,
                        modifier = Modifier.semantics { contentDescription = "Shift reminder" },
                        onCheckedChange = { enabled ->
                            if (enabled) enableNotification(NotificationSetting.REMINDER)
                            else actions.setRemindersEnabled(false)
                        },
                    )
                }
            }
        }

        item(key = "pace") {
            PanelCard(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Mid-shift warning", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "One notification, only when the night is behind pace.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = state.settings.paceAlertEnabled,
                        modifier = Modifier.semantics { contentDescription = "Mid-shift warning" },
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

        item(key = "live") {
            PanelCard(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Tonight's number, always visible", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "A silent ongoing notification with what is left and the hourly rate it means. More reliable than the widget while you drive.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = state.settings.liveNotificationEnabled,
                        modifier = Modifier.semantics { contentDescription = "Tonight's number notification" },
                        onCheckedChange = { enabled ->
                            if (enabled) enableNotification(NotificationSetting.LIVE)
                            else actions.setLiveNotificationEnabled(false)
                        },
                    )
                }
            }
        }

        item(key = "log-nudge") {
            PanelCard(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Remind me to log a missing night", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "One notification 30 minutes after a scheduled shift ends, only when no " +
                                "shift is saved for that date.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = state.settings.logNudgeEnabled,
                        modifier = Modifier.semantics {
                            contentDescription = "Remind me to log a missing night"
                        },
                        onCheckedChange = { enabled ->
                            if (enabled) enableNotification(NotificationSetting.NUDGE)
                            else actions.setLogNudgeEnabled(false)
                        },
                    )
                }
            }
        }

        if (state.settings.remindersEnabled || state.settings.logNudgeEnabled) {
            item(key = "battery-hint") {
                PanelCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text("Battery optimisation may delay reminders", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Some phones hold back alarms for apps they think are idle. Allow Gig " +
                                "Budget to run without restrictions if a reminder arrives late.",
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
                                    onMessage("Open Android settings and allow Gig Budget to run in the background.")
                                }
                            },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text(stringResource(R.string.ui_settingsscreen_open_battery_settings)) }
                    }
                }
            }
        }
        }

        item(key = "look-header") {
            CollapsibleHeader(
                title = "Appearance",
                summary = when (state.settings.themeMode) {
                    ThemeMode.SYSTEM -> "Follows the phone"
                    ThemeMode.LIGHT -> "Always light"
                    ThemeMode.DARK -> "Always dark"
                },
                open = openSection == "look",
                onToggle = { openSection = if (openSection == "look") null else "look" },
            )
        }
        if (openSection == "look") {
            item(key = "look") {
                PanelCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("Light or dark", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "The app follows the phone unless you choose one here. A fixed choice " +
                                "keeps the screen in the mode that suits the cab, whatever the " +
                                "phone switches to at sunset.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ThemeMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = state.settings.themeMode == mode,
                                    onClick = { actions.setThemeMode(mode) },
                                    label = {
                                        Text(
                                            when (mode) {
                                                ThemeMode.SYSTEM -> "Phone"
                                                ThemeMode.LIGHT -> "Light"
                                                ThemeMode.DARK -> "Dark"
                                            },
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "options-header") {
            CollapsibleHeader(
                title = "Plan & options",
                summary = when {
                    state.settings.tier == Tier.PRO -> "Pro · every option included"
                    state.settings.entitlements.trialEndsAtMillis > System.currentTimeMillis() ->
                        "Pro trial"
                    else -> "Free · ${ProFeature.entries.size} options to unlock"
                },
                open = openSection == "options",
                onToggle = { openSection = if (openSection == "options") null else "options" },
            )
        }
        // Play Billing shows the real plans and Play's own prices; debug builds keep the preview
        // switch, which writes the same tier field the purchase path writes.
        if (openSection == "options") {
            item(key = "options") {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ProStorefront(
                        state = billingState,
                        entitlements = state.settings.entitlements,
                        onBuy = { plan: ProPlan ->
                            val activity = context.findActivity()
                            if (activity == null) {
                                onMessage("Open Gig Budget on the phone to buy Pro.")
                            } else {
                                billingGateway.buy(activity, plan)
                            }
                        },
                        onRestore = { billingGateway.restore() },
                        onRetry = { billingGateway.start() },
                    )
                    if (BuildConfig.DEBUG) {
                        PanelCard(Modifier.fillMaxWidth()) {
                            Row(
                                Modifier.fillMaxWidth().padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("Preview Pro", style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        "Debug builds only: stands in for a purchase on this " +
                                            "device until a real Play purchase replaces it.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = state.settings.tier == Tier.PRO,
                                    modifier = Modifier.semantics {
                                        contentDescription = "Preview Pro"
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

        item(key = "gigs-header") {
            val added = state.settings.customAccounts.size
            CollapsibleHeader(
                title = "Accounts & apps",
                summary = buildString {
                    val apps = state.platforms()
                    append("${apps.size} gig app${if (apps.size == 1) "" else "s"} on")
                    if (added > 0) append(" · $added added account${if (added == 1) "" else "s"}")
                },
                open = openSection == "gigs",
                onToggle = { openSection = if (openSection == "gigs") null else "gigs" },
            )
        }
        // Accounts and gig apps
        if (openSection == "gigs") {

        item(key = "gigs") {
            var addingAccount by remember { mutableStateOf(false) }
            var renamingAccount by remember { mutableStateOf<Account?>(null) }
            var closingAccount by remember { mutableStateOf<Account?>(null) }
            var editingAutoTransfer by remember { mutableStateOf(false) }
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
                    actions.removeAccount(account) -> onUndo("${account.label} removed") {
                        actions.undoMoneyMove("Removed ${account.label}")
                    }
                    else -> onMessage("Could not remove ${account.label}.")
                }
            }
            PanelCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("Accounts", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Add a second bank account, a cash stash or an app you drive for. Added " +
                            "accounts show up in every picker, balance list and bank connection. An " +
                            "added account can be removed once it is empty and pays no open bill.",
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
                                TextButton(onClick = { renamingAccount = account }) { Text("Rename") }
                                TextButton(onClick = { removeAccount(account) }) { Text("Remove") }
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    OutlinedButton(
                        onClick = { addingAccount = true },
                        enabled = state.settings.customAccounts.size < Account.MAX_CUSTOM_ACCOUNTS,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Add account") }
                    if (state.settings.customAccounts.size >= Account.MAX_CUSTOM_ACCOUNTS) {
                        Text(
                            "This app holds ${Account.MAX_CUSTOM_ACCOUNTS} added accounts at most. " +
                                "Remove one to add another.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider()
                    Spacer(Modifier.height(10.dp))
                    Text("Which apps you work", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Only the apps switched on are offered when you log income, tips, offers " +
                            "or a payout. Switching one off hides it without touching the nights, " +
                            "balances or payouts already saved on it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    Account.GIGS.forEach { account ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(account.label, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    when (account) {
                                        Account.UBER, Account.LYFT -> "Rides"
                                        Account.DOORDASH -> "Food and grocery delivery"
                                        Account.SPARK -> "Walmart delivery shifts"
                                        Account.FLEX -> "Amazon delivery blocks"
                                        else -> ""
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = account in state.settings.enabledPlatforms,
                                modifier = Modifier.semantics {
                                    contentDescription = "${account.label} gig app"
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
                            TextButton(onClick = { renamingAccount = account }) { Text("Rename") }
                            TextButton(onClick = { removeAccount(account) }) { Text("Remove") }
                        }
                    }
                    if (state.settings.enabledPlatforms.isEmpty() &&
                        state.settings.customAccounts.none { it.gig }
                    ) {
                        Text(
                            "No gig app is on, so there is nothing to log income against. " +
                                "Switch one back on whenever you need it.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider()
                    Spacer(Modifier.height(10.dp))
                    Text("Auto-transfer payouts", style = MaterialTheme.typography.titleMedium)
                    val autoRule = state.settings.autoTransfer?.takeIf {
                        it.from in state.allAccounts() && it.to in state.allAccounts()
                    }
                    Text(
                        if (autoRule != null) {
                            "When ${autoRule.from.label} pays out, ${autoRule.percent}% moves to ${autoRule.to.label}."
                        } else {
                            "Off. Optionally move a share of each payout to another account in the same step when it lands."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(
                            onClick = { editingAutoTransfer = true },
                            enabled = state.gigAccounts().isNotEmpty(),
                        ) { Text(if (autoRule != null) "Edit rule" else "Set up auto-transfer") }
                        if (autoRule != null) {
                            TextButton(onClick = {
                                actions.setAutoTransfer(null, null, 0)
                                onUndo("Auto-transfer turned off") {
                                    actions.setAutoTransfer(autoRule.from, autoRule.to, autoRule.percent)
                                }
                            }) { Text("Turn off") }
                        }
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
                            if (added) onMessage("$label added")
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
                            if (renamed) onMessage("Renamed to $label")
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
                            onUndo("${account.label} removed · ${Money.format(held)} moved to ${destination.label}") {
                                actions.undoMoneyMove(
                                    "Removed ${account.label} · ${Money.format(held)} → ${destination.label}",
                                )
                            }
                        } else {
                            onMessage("Could not remove ${account.label}.")
                        }
                    },
                )
            }
            if (editingAutoTransfer) {
                AutoTransferDialog(
                    accounts = state.allAccounts(),
                    rule = state.settings.autoTransfer,
                    onDismiss = { editingAutoTransfer = false },
                    onSave = { from, to, percent ->
                        actions.setAutoTransfer(from, to, percent).also { saved ->
                            if (saved) onMessage("Auto-transfer saved · $percent% of ${from.label} → ${to.label}")
                        }
                    },
                )
            }
        }

        }
        item(key = "bills-header") {
            CollapsibleHeader(
                title = "Bills",
                summary = "Money set aside each night, and how each app pays",
                open = openSection == "bills",
                onToggle = { openSection = if (openSection == "bills") null else "bills" },
            )
        }
        // Bills
        if (openSection == "bills") {

        item(key = "set-aside") {
            PanelCard(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Set money aside first", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (state.settings.setAsideEnabled) {
                                "On: reserving money for a bill lowers what the night has to earn, " +
                                    "and Mark paid unlocks once the bill is fully set aside."
                            } else {
                                "Off: the nightly number asks for the whole bill and Mark paid pays it " +
                                    "straight from your balances. Anything already set aside is kept and " +
                                    "comes back if you turn this on."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = state.settings.setAsideEnabled,
                        modifier = Modifier.semantics { contentDescription = "Set money aside first" },
                        onCheckedChange = { actions.setSetAsideEnabled(it) },
                    )
                }
            }
        }

        item(key = "payout-timing") {
            PanelCard(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Payout timing by app", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Instant earnings are available in that app's balance as soon as you log " +
                            "them. Weekly earnings stay pending until you record each payout. " +
                            "Changing timing applies to new earnings; weekly apps use the pay-week " +
                            "start day set on Plan. When you cash out an instant app in Move money, " +
                            "enter its instant payout fee there so the fee counts as a cost.",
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
                            if (state.payoutTiming(platform) == PayoutTiming.WEEKLY &&
                                state.pendingBalance(platform) > 0L
                            ) {
                                Text(
                                    "Record ${Money.format(state.pendingBalance(platform))} as received " +
                                        "before switching to Instant.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (state.payoutTiming(platform) == PayoutTiming.INSTANT) {
                                val fee = state.instantPayoutFee(platform)
                                Text(
                                    if (fee > 0L) {
                                        "Instant cash-out fee ${Money.format(fee)} per payout, " +
                                            "pre-filled in Move money."
                                    } else {
                                        "No instant cash-out fee saved yet. Add it in Move money " +
                                            "when you cash out."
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
        item(key = "car-header") {
            CollapsibleHeader(
                title = "The car",
                summary = "Service due and measured cost per mile",
                open = openSection == "car",
                onToggle = { openSection = if (openSection == "car") null else "car" },
            )
        }
        if (openSection == "car") {
            item(key = "service-due") {
                ServiceDueCard(
                    state = state,
                    today = today,
                    onSave = actions::setServiceTracking,
                )
            }
            item(key = "cost-per-mile") {
                CostPerMileCard(state = state, today = today)
            }
        }

        item(key = "security-header") {
            CollapsibleHeader(
                title = "Privacy & security",
                summary = "App lock, the Gemini key and what leaves the phone",
                open = openSection == "security",
                onToggle = { openSection = if (openSection == "security") null else "security" },
            )
        }
        // Privacy & security
        if (openSection == "security") {

        item(key = "lock") {
            PanelCard(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Require phone unlock", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Ask for your PIN, pattern or fingerprint before showing balances.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = state.settings.securityLockEnabled,
                        modifier = Modifier.semantics { contentDescription = "Require phone unlock" },
                        onCheckedChange = { actions.setSecurityLockEnabled(it) },
                    )
                }
                if (state.settings.securityLockEnabled) {
                    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                        Text(
                            "Lock again after",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(4.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(0 to "Immediately", 1 to "1 min", 5 to "5 min", 15 to "15 min").forEach { (minutes, label) ->
                                FilterChip(
                                    selected = state.settings.autoLockMinutes == minutes,
                                    onClick = { actions.setAutoLockMinutes(minutes) },
                                    label = { Text(label) },
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "While the lock is on, the recent-apps preview is blanked so the " +
                                "balances do not show in the app switcher.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        item(key = "key") {
            PanelCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text("Gemini key", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (keyPresent) {
                            "Stored encrypted with a key held by Android Keystore. It is never part of a backup or a CSV."
                        } else {
                            "No key saved. The coach stays off until you add one from the Coach tab."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (keyPresent) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = {
                                GeminiKey.clear(context)
                                refresh++
                                onMessage("Gemini key removed")
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.ui_settingsscreen_remove_key)) }
                    }
                }
            }
        }

        item(key = "privacy") {
            PanelCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text("What leaves this phone", style = MaterialTheme.typography.titleMedium)
                    listOf(
                        "Budgets, bills, shifts and balances stay in this app's private storage.",
                        "Android backup is turned off, so the budget file is not copied to Google.",
                        "With a Gemini key, only the derived figures in the coach card are sent.",
                        "With Plaid set up on Money, account balances are fetched through your own Worker until you disconnect the bank link.",
                        "The CSV and backup files you export go wherever you save them.",
                    ).forEach { line ->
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
        item(key = "health-header") {
            CollapsibleHeader(
                title = "Health check",
                summary = "Every surface checked against this phone",
                open = openSection == "health",
                onToggle = { openSection = if (openSection == "health") null else "health" },
            )
        }
        // Health check
        if (openSection == "health") {

        item(key = "health") {
            SelfCheckCard(state = state, onMessage = onMessage)
        }

        }
        item(key = "reports-header") {
            CollapsibleHeader(
                title = "Reports",
                summary = "CSV export and the quarterly tax pack",
                open = openSection == "reports",
                onToggle = { openSection = if (openSection == "reports") null else "reports" },
            )
        }
        // Reports: the spreadsheet export and the quarterly pack for a preparer.
        if (openSection == "reports") {

        item(key = "export") {
            PanelCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text("CSV export", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "One spreadsheet of the logged data: shifts, fuel and money moves, with " +
                            "amounts in cents. It opens in any spreadsheet app.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { csvLauncher.launch("nightly-budget-${Dates.key(java.time.LocalDate.now())}.csv") },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Save CSV", maxLines = 1) }
                }
            }
        }

        item(key = "tax-pack") {
            TaxPackCard(
                state = state,
                today = today,
                onRecordTaxPayment = actions::recordTaxPayment,
            )
        }

        }

        item(key = "data-header") {
            CollapsibleHeader(
                title = "Data",
                summary = "Backups, restore points and demo data",
                open = openSection == "data",
                onToggle = { openSection = if (openSection == "data") null else "data" },
            )
        }
        // Data
        if (openSection == "data") {

        item(key = "backup-restore") {
            PanelCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text("Backup & restore", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "The JSON backup can be restored on this or another phone. A sealed backup " +
                            "is the same JSON, locked with a passphrase you choose. The plain backup " +
                            "and the CSV are readable by anyone who opens the file.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { backupLauncher.launch("nightly-budget-backup.json") },
                            modifier = Modifier.weight(1f),
                        ) { Text("Backup", maxLines = 1) }
                        OutlinedButton(
                            onClick = {
                                passphraseError = null
                                sealingExport = true
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("Sealed", maxLines = 1) }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { restoreLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Restore", maxLines = 1) }
                }
            }
        }

        item(key = "weekly-copy") {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PanelCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text("Backup folder", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Pick a folder — a cloud drive works, because the file is sealed. A sealed " +
                                "copy is written once a week, and the daily background check catches up " +
                                "if a week passes without opening the app. The passphrase is kept on this " +
                                "phone so it can write without asking; remember it, or the copy stays " +
                                "closed to everyone, including you.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val folder = remember(refresh, folderPassphrase) { BackupFolder.folder(context) }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = if (folder == null) "No folder chosen yet."
                            else "Folder chosen. The copy is sealed before it leaves the app.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { folderLauncher.launch(null) },
                                modifier = Modifier.weight(1f),
                            ) { Text(if (folder == null) "Choose folder" else "Change", maxLines = 1) }
                            OutlinedButton(
                                onClick = { folderPassphrase = true },
                                modifier = Modifier.weight(1f),
                            ) { Text("Passphrase", maxLines = 1) }
                        }
                    }
                }
                val backupStatus = remember(refresh, folderPassphrase) { BackupFolder.readStatus(context) }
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
                                    "New sealed copy written to the folder."
                                } else {
                                    "Could not write to that folder. Check the folder, then try again."
                                }
                                backupBusy = false
                                refresh++
                            }
                        }
                    },
                )
            }
        }

        item(key = "snapshots") {
            PanelCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text("Restore points", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "One automatic copy a day, plus one before a restore, a demo load or a wipe. " +
                            "The last fourteen are kept, sealed with a key only this phone holds.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val undo = undoPoint
                    if (undo != null) {
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "The last restore or import kept what was there before it.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = {
                                if (actions.undoLastRestore()) {
                                    undoPoint = BudgetStore.undoPoint(context)
                                    refresh++
                                    onMessage("Put back the budget from before")
                                } else {
                                    onMessage("That copy could not be read")
                                }
                            }) { Text(stringResource(R.string.ui_settingsscreen_put_it_back)) }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    if (snapshots.isEmpty()) {
                        Text(
                            "None yet.",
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
                                    text = BudgetStore.snapshotLabel(file.name) +
                                        if (pinned) " · kept" else "",
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = {
                                    BudgetStore.setPinned(context, file.name, !pinned)
                                    pinTick++
                                    onMessage(
                                        if (pinned) "That point can be pruned again"
                                        else "Kept: this point will not be pruned",
                                    )
                                }) { Text(if (pinned) "Unkeep" else "Keep") }
                                TextButton(onClick = {
                                    val preview = BudgetStore.previewSnapshot(context, file.name)
                                    if (preview == null) {
                                        onMessage("That restore point could not be read")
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
            item(key = "quarantine") {
                PanelCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text("Unreadable copies", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "A document that could not be read is kept here instead of being overwritten. " +
                                "Try to open it, or take a restore point from above.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        quarantined.forEach { file ->
                            val parsed = remember(file.name, refresh) {
                                BudgetStore.readQuarantined(file)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = file.name + if (parsed == null) " · cannot be read" else
                                        " · ${parsed.items.size} bills · ${parsed.shifts.size} nights",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                )
                                if (parsed != null) {
                                    TextButton(onClick = {
                                        if (actions.replaceAll(parsed)) {
                                            refresh++
                                            onMessage("Recovered ${file.name}")
                                        } else {
                                            onMessage("That copy could not be restored")
                                        }
                                    }) { Text(stringResource(R.string.ui_settingsscreen_recover)) }
                                }
                                TextButton(onClick = {
                                    BudgetStore.discardQuarantined(file)
                                    refresh++
                                    onMessage("Discarded ${file.name}")
                                }) { Text(stringResource(R.string.ui_settingsscreen_discard)) }
                            }
                        }
                    }
                }
            }
        }

        item(key = "demo") {
            PanelCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text("Demonstration data", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Fill the app with a made-up week to show someone how it works, then clear it. Your own budget is snapshotted first.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                if (actions.loadDemo()) {
                                    refresh++
                                    onMessage("Demo week loaded")
                                } else {
                                    onMessage("Could not load the demo")
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("Load demo", maxLines = 1) }
                        OutlinedButton(
                            onClick = { confirmClear = true },
                            modifier = Modifier.weight(1f),
                        ) { Text("Clear all", maxLines = 1) }
                    }
                }
            }
        }

        item(key = "walkthrough") {
            PanelCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text("Setup walkthrough", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "A short tour of the six steps from an empty install to tonight's number.",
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
        item(key = "widget-header") {
            CollapsibleHeader(
                title = "Home screen",
                summary = "Widget, diagnostics and the numbers on Tonight",
                open = openSection == "widget",
                onToggle = { openSection = if (openSection == "widget") null else "widget" },
            )
        }
        // Home screen
        if (openSection == "widget") {

        item(key = "widget") {
            val status = WidgetLog.last(context)
            PanelCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text("Widget", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = status?.let { "What it last did:\n$it" }
                            ?: "No attempt recorded yet. Add it from your launcher's widget picker.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                WidgetUpdater.request(context)
                                refresh++
                                onMessage("Asked the widget to redraw")
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text(stringResource(R.string.ui_settingsscreen_redraw)) }
                        OutlinedButton(
                            onClick = {
                                val history = WidgetLog.full(context)
                                if (history == null) onMessage("No widget log yet")
                                else {
                                    clipboardScope.launch {
                                        clipboard.setClipEntry(textEntry("Widget log", history))
                                        onMessage("Widget log copied")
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
                            onMessage("Android will ask before adding the tile")
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.ui_settingsscreen_add_quick_settings_tile)) }
                }
            }
        }

        item(key = "diagnostics") {
            PanelCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text("Problem log", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = logTail?.let { "Newest last:\n$it" }
                            ?: "Nothing recorded. Crashes, failed saves and refused API calls will appear here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                val full = AppLog.full(context)
                                if (full == null) onMessage("Nothing in the log")
                                else {
                                    clipboardScope.launch {
                                        clipboard.setClipEntry(textEntry("Problem log", full))
                                        onMessage("Problem log copied")
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("Copy", maxLines = 1) }
                        OutlinedButton(
                            onClick = {
                                AppLog.clear(context)
                                refresh++
                                onMessage("Problem log cleared")
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("Clear", maxLines = 1) }
                    }
                }
            }
        }

        item(key = "tonight-numbers") {
            PanelCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text("Tonight's numbers", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Copies the figures every surface shows — the shade line, the target, " +
                            "the balances, the bills and both logs — as text. A wrong number can then be " +
                            "pasted instead of photographed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            clipboardScope.launch {
                                clipboard.setClipEntry(
                                    textEntry("Tonight's numbers", Diagnostics.snapshot(context, state)),
                                )
                                onMessage("Tonight's numbers copied")
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Copy tonight's numbers", maxLines = 1) }
                }
            }
        }

        }
        item(key = "release-header") {
            CollapsibleHeader(
                title = "Release readiness",
                summary = "Version, build and what is installed",
                open = openSection == "release",
                onToggle = { openSection = if (openSection == "release") null else "release" },
            )
        }
        // Release readiness
        if (openSection == "release") {

        item(key = "release") {
            val targetSdk = context.applicationInfo.targetSdkVersion
            PanelCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    KeyValueRow("Version", "${BuildConfig.VERSION_NAME} · build ${BuildConfig.VERSION_CODE}")
                    KeyValueRow("Target SDK", targetSdk.toString())
                    KeyValueRow("Signed build", if (BuildConfig.DEBUG) "debug (not for sharing)" else "release")
                    KeyValueRow("Android backup", "off")
                    KeyValueRow("Accounts and sync", "none")
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Google Play requires a target SDK within one year of the latest Android release; " +
                            "check this number before any store upload. A privacy policy is needed because " +
                            "the coach can send figures to Google.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item(key = "version") {
            Text(
                "Gig Budget ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    }

    previewing?.let { preview ->
        AlertDialog(
            onDismissRequest = { previewing = null },
            title = { Text(stringResource(R.string.ui_settingsscreen_restore_this_point)) },
            text = {
                Text(
                    "${preview.savedAt}\n\n" +
                        "${Money.format(preview.balancesCents)} in hand · ${preview.bills} open " +
                        "bill${if (preview.bills == 1) "" else "s"} · ${preview.shifts} " +
                        "night${if (preview.shifts == 1) "" else "s"} · ${preview.fillUps} " +
                        "fill-up${if (preview.fillUps == 1) "" else "s"}\n\n" +
                        "Everything on this phone is replaced by that copy. A restore point of the " +
                        "current budget is kept first.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val ok = actions.restoreSnapshot(preview.name)
                    previewing = null
                    if (ok) refresh++
                    onMessage(
                        if (ok) "Restored ${preview.savedAt}"
                        else "Restore failed; your current budget was kept",
                    )
                }) { Text(stringResource(R.string.ui_ideacards_restore)) }
            },
            dismissButton = { TextButton(onClick = { previewing = null }) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
        )
    }

    if (folderPassphrase) {
        PassphraseDialog(
            title = "Passphrase for the weekly copy",
            confirmLabel = "Save passphrase",
            hint = "Every weekly copy is sealed with this one. It is kept on this phone so the copy " +
                "can be written without asking.",
            sealing = true,
            onDismiss = { folderPassphrase = false },
            onSubmit = { pass ->
                BackupFolder.setPassphrase(context, pass)
                folderPassphrase = false
                refresh++
                onMessage("Weekly copy set up")
            },
        )
    }

    importPreview?.let { incoming ->
        val diff = importDiff
        AlertDialog(
            onDismissRequest = { importPreview = null },
            title = { Text(stringResource(R.string.ui_settingsscreen_replace_this_budget_with_the)) },
            text = {
                Text(
                    buildString {
                        if (diff != null) {
                            appendLine(
                                "The file holds ${diff.billsAfter} " +
                                    "bill${if (diff.billsAfter == 1) "" else "s"} and " +
                                    "${diff.nightsAfter} night${if (diff.nightsAfter == 1) "" else "s"}.",
                            )
                            appendLine()
                            appendLine(
                                "Adds ${diff.billsAdded} bill${if (diff.billsAdded == 1) "" else "s"}, " +
                                    "removes ${diff.billsRemoved}.",
                            )
                            appendLine(
                                "Adds ${diff.nightsAdded} night${if (diff.nightsAdded == 1) "" else "s"}, " +
                                    "removes ${diff.nightsRemoved}.",
                            )
                            appendLine(
                                "Money on hand ${Money.format(diff.balancesBeforeCents)} → " +
                                    "${Money.format(diff.balancesAfterCents)}.",
                            )
                            if (diff.losesAnything) {
                                appendLine()
                                appendLine("This file takes something away.")
                            }
                            appendLine()
                        }
                        append(
                            "Everything on this phone is replaced. A restore point of what is there " +
                                "now is kept first, and Put it back undoes the import.",
                        )
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val ok = actions.importBackup(incoming)
                    importPreview = null
                    undoPoint = BudgetStore.undoPoint(context)
                    refresh++
                    onMessage(
                        if (ok) "Backup imported"
                        else "Import failed; your current budget was kept",
                    )
                }) { Text(stringResource(R.string.ui_settingsscreen_import)) }
            },
            dismissButton = { TextButton(onClick = { importPreview = null }) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
        )
    }

    if (sealingExport) {
        PassphraseDialog(
            title = "Seal this backup",
            confirmLabel = "Seal and save",
            hint = "The file stays a Gig Budget backup; opening it asks for this passphrase.",
            error = passphraseError,
            sealing = true,
            onDismiss = { sealingExport = false },
            onSubmit = { passphrase ->
                val sealed = BackupSeal.seal(BudgetStore.encode(state).toString(), passphrase)
                if (sealed == null) {
                    passphraseError = "Could not seal that file. Try a longer passphrase."
                } else {
                    sealedText = sealed
                    sealingExport = false
                    sealedLauncher.launch("nightly-budget-sealed.json")
                }
            },
        )
    }

    sealedImport?.let { text ->
        PassphraseDialog(
            title = "Open this backup",
            confirmLabel = "Open",
            hint = "This file is sealed. Enter the passphrase it was saved with.",
            error = passphraseError,
            sealing = false,
            onDismiss = { sealedImport = null },
            onSubmit = { passphrase ->
                val plain = BackupSeal.open(text, passphrase)
                if (plain == null) {
                    passphraseError = "That passphrase does not open this file."
                    return@PassphraseDialog
                }
                val restored = runCatching { BudgetStore.decodeBackup(JSONObject(plain)) }.getOrNull()
                if (restored == null) {
                    passphraseError = "The file opened but is not a Gig Budget backup."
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

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.ui_settingsscreen_clear_all_data)) },
            text = {
                Text(
                    "Bills, shifts, fuel and balances are removed and the app returns to setup. " +
                        "A restore point is kept: choose Restore a backup on the setup screen, or " +
                        "Restore points in Settings, to bring it back. " +
                        "Plaid bank links are stored separately; disconnect them from Money first " +
                        "or they will remain connected.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (actions.clearAll()) {
                        refresh++
                        confirmClear = false
                        onMessage("All data cleared")
                    } else {
                        confirmClear = false
                        onMessage("Could not clear the data")
                    }
                }) { Text(stringResource(R.string.ui_settingsscreen_clear_everything)) }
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
                Text(if (editingStart) {
                    if (day == null) "Shift starts" else "$day shift starts"
                } else {
                    if (day == null) "Shift ends" else "$day shift ends"
                })
            },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    TimePicker(state = picker)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (editingStart) {
                            "Any time of day. Keep this shift between 1 and 12 hours long."
                        } else {
                            "An end earlier than the start means the next morning."
                        },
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
                            shiftWindowError = "That time creates a shift shorter than 1 hour or longer than 12 hours. The saved time was left unchanged."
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
                ) { Text(if (editingNightDay != null) "Preview change" else "Set time") }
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
            text = { TimePicker(state = picker) },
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
        AlertDialog(
            onDismissRequest = {
                confirmingShiftEndChange = false
                pendingShiftEndMinute = null
            },
            title = { Text(stringResource(R.string.ui_settingsscreen_a_shift_is_running)) },
            text = {
                Text(
                    "This shift is set to end ${settingsDateTime(currentDeadline)}. The selected " +
                        "end would be ${proposedDeadline?.let(::settingsDateTime) ?: "unavailable"}. " +
                        "Choose whether to apply it to this shift or save it for future shifts.",
                )
            },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = {
                        actions.setShiftEndTime(pendingEnd)
                        confirmingShiftEndChange = false
                        pendingShiftEndMinute = null
                        onMessage("End time saved for future shifts")
                    }) { Text(stringResource(R.string.ui_settingsscreen_future_shifts_only)) }
                    TextButton(onClick = {
                        val deadline = proposedDeadline
                        if (deadline == null || deadline <= System.currentTimeMillis()) {
                            confirmingShiftEndChange = false
                            confirmingPassedShiftEnd = true
                        } else if (actions.applyShiftEndToActiveShift(pendingEnd)) {
                            confirmingShiftEndChange = false
                            pendingShiftEndMinute = null
                            onMessage("This shift will end ${settingsDateTime(deadline)}")
                        } else {
                            shiftWindowError = "Could not apply that end time. Check storage and try again."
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
        AlertDialog(
            onDismissRequest = { confirmingPassedShiftEnd = false },
            title = { Text(stringResource(R.string.ui_settingsscreen_that_time_has_passed)) },
            text = {
                Text(
                    "The selected end ${proposedDeadline?.let(::settingsDateTime) ?: ""} is already " +
                        "past for this shift. Close the shift now or edit the end time. It will not " +
                        "be moved to tomorrow automatically.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    actions.setShiftEndTime(pendingEnd)
                    actions.stopShift()
                    confirmingPassedShiftEnd = false
                    pendingShiftEndMinute = null
                    onMessage("Shift closed now · finish logging the night")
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
                    Text("$sourceName · $startLabel to $endLabel · select nights to replace")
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
                        "Only recurring hours change. Driving days and any running shift end stay the same.",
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
                        onMessage("Copied $startLabel–$endLabel to $days")
                    },
                ) { Text("Copy to ${copyShiftTo.size} ${if (copyShiftTo.size == 1) "night" else "nights"}") }
            },
            dismissButton = {
                TextButton(onClick = { copyingShiftTimes = false }) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) }
            },
        )
    }

    pendingNightShiftWindow?.let { (day, window) ->
        ShiftWindowChangePreviewDialog(
            state = state,
            day = day,
            window = window,
            locale = locale,
            onDismiss = { pendingNightShiftWindow = null },
            onConfirm = {
                actions.setNightShiftWindow(day, window.startMinuteOfDay, window.endMinuteOfDay)
                pendingNightShiftWindow = null
                onMessage("${day.getDisplayName(TextStyle.SHORT, locale)} shift saved")
            },
        )
    }

    pendingCutoffMinute?.let { minute ->
        CutoffChangePreviewDialog(
            state = state,
            minuteOfDay = minute,
            onDismiss = { pendingCutoffMinute = null },
            onConfirm = {
                actions.setCutoffTime(minute)
                pendingCutoffMinute = null
                onMessage("Budget day now closes at ${Dates.clockLabel(LocalTime.of(minute / 60, minute % 60))}")
            },
        )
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
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Review $dayName shift") },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("${Dates.short(night)} · ${Dates.clockLabel(start)} to ${Dates.clockLabel(end)}")
                Text(
                    "The shift ends ${settingsDateTime(endAt)}. Budget night closes ${settingsDateTime(cutoffAt)}.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (budgetDates.size > 1) {
                    Text(
                        "This shift crosses the budget cutoff. Close-out will ask for separate final totals for " +
                            budgetDates.joinToString(" and ") { Dates.short(it) } + ".",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else {
                    Text(
                        "Work in this window stays on ${Dates.short(night)}'s budget night.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (targetChanged && beforeNight != null && afterNight != null) {
                    Text(
                        "${Dates.short(night)} target · ${Money.format(beforeNight.totalCents)} → " +
                            "${Money.format(afterNight.totalCents)} " +
                            "(${Money.format(beforeNight.shortfallCents)} → ${Money.format(afterNight.shortfallCents)} left)",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                upcomingBill?.let { (item, dueAt, afterShift) ->
                    Text(
                        "Next bill deadline · ${item.name} at ${settingsDateTime(dueAt)}" +
                            if (afterShift) ". It falls after this shift." else ". Earnings after it cannot fund this bill.",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (afterShift) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.error,
                    )
                }
                Text(
                    "Only recurring hours change. Driving days stay the same, and a running shift keeps its saved end.",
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
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Before · ${Dates.short(beforeDate)} closes ${budgetNightEndLabel(state.settings, beforeDate)}",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    "${Money.format(beforeNight?.totalCents ?: 0L)} target · " +
                        "${Money.format(beforeNight?.shortfallCents ?: 0L)} left",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "After · ${Dates.short(afterDate)} closes ${budgetNightEndLabel(proposedSettings, afterDate)}",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    "${Money.format(afterNight?.totalCents ?: 0L)} target · " +
                        "${Money.format(afterNight?.shortfallCents ?: 0L)} left",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "A new cutoff can move due amounts between adjacent budget nights. New shift earnings " +
                        "use this boundary; saved shifts keep their recorded dates. Review Plan after saving.",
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
    return "${Dates.short(local.toLocalDate())} at ${Dates.clockLabel(local.toLocalTime())}"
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
            .semantics { stateDescription = if (open) "Expanded" else "Collapsed" }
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
