package com.steven.nightlybudget.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import com.steven.nightlybudget.ui.icons.AppIcons as Icons
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.steven.nightlybudget.data.ScreenshotTextReader
import com.steven.nightlybudget.data.ShadeStamp
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.BalanceNudge
import com.steven.nightlybudget.domain.BudgetItem
import com.steven.nightlybudget.domain.Nudges
import com.steven.nightlybudget.domain.Coach
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.EarningsSources
import com.steven.nightlybudget.domain.FundedShare
import com.steven.nightlybudget.domain.ItemPressure
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.TonightNumber
import com.steven.nightlybudget.domain.NightPace
import com.steven.nightlybudget.domain.Pace
import com.steven.nightlybudget.domain.PaceStage
import com.steven.nightlybudget.domain.Repeat
import com.steven.nightlybudget.domain.Quest
import com.steven.nightlybudget.domain.ScannedShift
import com.steven.nightlybudget.domain.Shift
import com.steven.nightlybudget.data.BudgetStore
import com.steven.nightlybudget.domain.ShiftClock
import com.steven.nightlybudget.domain.ShiftSchedule
import com.steven.nightlybudget.domain.Settings
import com.steven.nightlybudget.domain.ShiftScanner
import com.steven.nightlybudget.domain.TargetResult
import com.steven.nightlybudget.domain.Tonight
import com.steven.nightlybudget.domain.TimeToTarget
import com.steven.nightlybudget.domain.TimeToTargetReading
import com.steven.nightlybudget.domain.toShift
import com.steven.nightlybudget.ui.theme.HeroColors
import com.steven.nightlybudget.ui.theme.LocalHeroColors
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import com.steven.nightlybudget.R

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TonightScreen(
    state: AppState,
    target: TargetResult,
    actions: AppActions,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** What the chrome (app bar above, nav capsule below) covers, so the list can run under it. */
    chromePadding: PaddingValues = PaddingValues(),
    /** Reports a delete with an Undo action instead of stopping to confirm it. */
    onUndo: (String, () -> Unit) -> Unit = { text, _ -> onMessage(text) },
    /** Opens the Money tab, where a balance can be checked against reality. */
    onOpenBalances: () -> Unit = {},
    /** Opens Money with the pending payouts panel expanded, where a payout is recorded. */
    onReviewPayouts: () -> Unit = onOpenBalances,
    /** Re-reads the clock and works tonight out again, for a figure left over from the night before. */
    onRefreshNight: () -> Unit = {},
    /** The time the target was worked out, printed so an old figure cannot look current. */
    computedAt: LocalTime = LocalTime.now(),
    nowOverride: LocalTime? = null,
    targetNowMillis: Long = System.currentTimeMillis(),
    /** Opens the mounted screen: one big figure, screen kept on, fare pad in reach. */
    onOpenMount: () -> Unit = {},
    /** Opens the seven-night plan without making it a second hero on Tonight. */
    onOpenPlan: () -> Unit = {},
    /** Set when the app was opened from a "Log shift" notification action. */
    openShiftOnLaunch: Boolean = false,
    openStartShiftOnLaunch: Boolean = false,
    onStartShiftLaunchHandled: () -> Unit = {},
    closeOutDraftFromMount: CloseOutDraft? = null,
    onShiftLaunchHandled: () -> Unit = {},
    /** Owned by BudgetApp so "Not now" survives leaving and re-entering this tab. */
    closeOutDismissed: Boolean = false,
    onCloseOutDismissed: () -> Unit = {},
    /** Set when the app was opened from the notification's Tip action. */
    openTipOnLaunch: Boolean = false,
    onTipLaunchHandled: () -> Unit = {},
    /** A copy of the document that could not be read, offered here instead of buried in Settings. */
    recovery: BudgetStore.Recovery? = null,
    onRecover: () -> Unit = {},
    onDiscardRecovery: () -> Unit = {},
) {
    val today = target.today
    val next = target.nextShift
    var loggingShift by rememberSaveable { mutableStateOf(false) }
    /** A night the driver worked but never logged, opened straight into the shift dialog. */
    var loggingFor by remember { mutableStateOf<LocalDate?>(null) }
    var tipping by rememberSaveable { mutableStateOf(false) }
    /** Food logged on its own, which must not need a second shift row for the same night. */
    var loggingFood by rememberSaveable { mutableStateOf(false) }
    /** Anything that is not gas or food: a toll, parking, a car wash, a top-up. */
    var loggingSpend by rememberSaveable { mutableStateOf(false) }
    var loggingCashRide by rememberSaveable { mutableStateOf(false) }
    var closingOut by rememberSaveable { mutableStateOf(false) }
    var quickActionsOpen by rememberSaveable { mutableStateOf(false) }
    var upcomingExpanded by rememberSaveable { mutableStateOf(false) }
    var recentExpanded by rememberSaveable { mutableStateOf(false) }
    var editingShift by remember { mutableStateOf<Shift?>(null) }
    var reserving by remember { mutableStateOf<BudgetItem?>(null) }
    var shiftDraft by remember { mutableStateOf<Shift?>(null) }
    var mountedShiftDraft by remember { mutableStateOf<CloseOutDraft?>(null) }
    var startShiftDialogRequested by remember { mutableStateOf(false) }
    var scanningEarnings by remember { mutableStateOf(false) }
    var skippingNight by remember { mutableStateOf(false) }
    var importingEarnings by remember { mutableStateOf(false) }
    var earningsText by remember { mutableStateOf("") }
    var earningsPlatform by remember { mutableStateOf(Account.UBER) }

    // The pace card follows the clock, but only while the screen is open.
    var clock by remember { mutableStateOf(nowOverride ?: LocalTime.now()) }
    // The per-hour figure is about the time left, so it has to be asked for again as the night runs,
    // not only when the document changes.
    var minuteTick by remember { mutableStateOf(System.currentTimeMillis() / 60_000) }
    LaunchedEffect(nowOverride) {
        if (nowOverride == null) {
            while (true) {
                delay(30_000)
                clock = LocalTime.now()
                minuteTick = System.currentTimeMillis() / 60_000
            }
        }
    }

    LaunchedEffect(openShiftOnLaunch, closeOutDraftFromMount) {
        if (openShiftOnLaunch) {
            mountedShiftDraft = closeOutDraftFromMount
            loggingShift = true
            onShiftLaunchHandled()
        }
    }
    LaunchedEffect(openStartShiftOnLaunch, state.pendingShiftCloseOut, state.activeShiftStartedAt) {
        if (openStartShiftOnLaunch && state.activeShiftStartedAt == null && !state.pendingShiftCloseOut) {
            startShiftDialogRequested = true
        }
        if (openStartShiftOnLaunch) onStartShiftLaunchHandled()
    }

    // "Not now" dismisses the close-out until the night is logged. The flag lives in BudgetApp
    // because this screen leaves composition on a tab switch, and the pending flag in the saved
    // document used to reopen the dialog every time the driver came back.
    LaunchedEffect(state.pendingShiftCloseOut, closeOutDismissed) {
        if (state.pendingShiftCloseOut && !closeOutDismissed) closingOut = true
    }

    LaunchedEffect(openTipOnLaunch) {
        if (openTipOnLaunch) {
            tipping = true
            onTipLaunchHandled()
        }
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    suspend fun scanEarnings(uri: Uri) {
        scanningEarnings = true
        val text = ScreenshotTextReader.read(context, uri)
        scanningEarnings = false
        if (text.isNullOrBlank()) {
            onMessage("Could not read that screenshot — paste the text instead")
            return
        }
        // The brand on the screen only preselects a chip: the platform stays the driver's to confirm,
        // because a screenshot cropped to the figures often has no brand on it at all.
        earningsPlatform = ShiftScanner.parse(text, today).firstOrNull()?.platform ?: Account.UBER
        earningsText = text
        importingEarnings = true
    }
    val earningsPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) scope.launch { scanEarnings(uri) }
    }

    // Paused bills take no part in the target, so they must not show up here as upcoming either.
    val upcoming = remember(state.items) {
        state.items.filter { !it.closed && !it.paused && it.due != null }.sortedBy { it.dueDate }
    }
    // Summarize the actual next payment moment, including its exact time when set. The visible list
    // keeps its existing order and content; this is only the folded header's short preview.
    val nextDue = remember(upcoming) {
        upcoming.minByOrNull { it.dueAt ?: LocalDateTime.MAX }
    }
    // A night with only costs logged is not a shift: counting it as one showed "$0.00 earned" and a
    // fake Uber row. Money and Weeks still hold the costs themselves.
    val loggedShifts = remember(state.shifts) { state.shifts.filterNot { it.costOnly } }
    val recentShifts = remember(loggedShifts) { loggedShifts.take(4) }
    val skipsToUndo = remember(state.skipped, today) {
        state.skipped.mapNotNull { Dates.parse(it) }.filter { !it.isBefore(today) }.sorted()
    }
    val todayPlan = target.week.firstOrNull { it.date == today }
    // The hero and live shade share this forward-looking number; pace hides when it moves past tonight.
    val tonight = remember(state, target, today, state.activeBreakStartedAt, targetNowMillis) {
        Tonight.display(
            state,
            today,
            onBreak = state.activeBreakStartedAt != null,
            now = targetNowMillis,
            calculatedTarget = target,
        )
    }
    val missedNight = remember(state, today) { Nudges.missedNight(state, today) }
    val balanceNudge = remember(state, today) { Nudges.balanceCheck(state, today) }
    val shadeHours = remember(state, computedAt) { ShadeStamp.hoursAgo(context) }

    // Logging a night pre-fills from the last one on the same weekday, because most nights run the
    // same route. The date stays today's: it is a copy of the numbers, never of the night.
    val logDate = defaultShiftDate(state)
    /** Tonight is already a row: the dialog edits that night instead of starting a second one. */
    val logExisting = remember(state.shifts, logDate) {
        state.shifts.firstOrNull { it.date == Dates.key(logDate) }
    }
    val weekday = logDate.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }
    val repeatShift = remember(state.shifts, logDate) {
        state.shifts.firstOrNull { shift ->
            shift.date != Dates.key(logDate) && Dates.parse(shift.date)?.dayOfWeek == logDate.dayOfWeek
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            // The page runs under the glass chrome, so the bars' height is content padding here
            // rather than a band the list cannot reach: items scroll beneath the blur instead of
            // stopping short of it.
            top = 4.dp + chromePadding.calculateTopPadding(),
            // Clear the Quick log button at the end of the list so it never covers the last
            // card's Edit and Delete actions.
            bottom = 80.dp + chromePadding.calculateBottomPadding(),
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (recovery != null) {
            item(key = "recovery") {
                PanelCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text(
                            "Your budget could not be read",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "The document on this phone could not be opened, so this is an empty " +
                                "week. A copy was kept: ${recovery.bills} open " +
                                "bill${if (recovery.bills == 1) "" else "s"} and " +
                                "${recovery.nights} night${if (recovery.nights == 1) "" else "s"}.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onRecover, modifier = Modifier.weight(1f)) {
                                Text(stringResource(R.string.ui_tonightscreen_open_the_copy))
                            }
                            OutlinedButton(onClick = onDiscardRecovery, modifier = Modifier.weight(1f)) {
                                Text("Discard", maxLines = 1)
                            }
                        }
                    }
                }
            }
        }

        item(key = "hero") {
            TargetHero(
                target = target,
                today = today,
                night = tonight,
                pendingCents = tonight.pendingCents,
                computedAt = computedAt,
                settings = state.settings,
                onOpenPlan = onOpenPlan,
                onRefresh = onRefreshNight,
            )
        }

        // Put the stateful shift control directly below the target so starting or ending work is
        // the next clear action, before the planning and history cards.
        item(key = "timer") {
            ShiftTimer(
                state = state,
                actions = actions,
                onMessage = onMessage,
                openStartPrompt = startShiftDialogRequested,
                onStartPromptHandled = { startShiftDialogRequested = false },
                onEndShift = {
                    actions.stopShift()
                    closingOut = true
                },
            )
        }

        item(key = "math") {
            ShowTheMath(
                state = state,
                target = target,
                night = tonight,
                settings = state.settings,
            )
        }

        if (balanceNudge != null) {
            item(key = "balance-nudge") {
                BalanceNudgeCard(
                    nudge = balanceNudge,
                    onCheck = onOpenBalances,
                    onManagePayouts = onReviewPayouts,
                )
            }
        }

        // A shade that has not posted in hours is the failure the driver blames on the app being
        // wrong. Say it, and give the one tap that re-posts everything.
        if (state.settings.liveNotificationEnabled && shadeHours != null && shadeHours >= 6L) {
            item(key = "stale-shade") {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "The shade has not updated in $shadeHours hours. Posting it again " +
                                "re-reads the clock and rewrites every surface.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onRefreshNight) { Text(stringResource(R.string.ui_tonightscreen_repair)) }
                    }
                }
            }
        }

        if (missedNight != null) {
            item(key = "missed-night") {
                MissedNightCard(
                    date = missedNight,
                    onLog = { loggingFor = missedNight },
                    onSkip = {
                        actions.setSkipped(missedNight, true)
                        onMessage("Marked ${Dates.short(missedNight)} as skipped")
                    },
                )
            }
        }

        if (state.quests.any { !it.done }) {
            item(key = "quest-line") { QuestLine(state.quests.filter { !it.done }) }
        }

        item(key = "actions") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val skipPress = remember { MutableInteractionSource() }
                OutlinedButton(
                    onClick = { if (next != null) skippingNight = true },
                    enabled = next != null && state.activeShiftStartedAt == null,
                    interactionSource = skipPress,
                    modifier = Modifier.fillMaxWidth().pressScale(skipPress),
                ) { Text(stringResource(R.string.ui_explanations_skip_night)) }
                Text(
                    "Use the + button (Quick log) for food, spends, cash rides or a shift without " +
                        "starting the timer. Gas is logged on Money.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val mountPress = remember { MutableInteractionSource() }
                OutlinedButton(
                    onClick = onOpenMount,
                    interactionSource = mountPress,
                    modifier = Modifier.fillMaxWidth().pressScale(mountPress),
                ) { Text(stringResource(R.string.ui_tonightscreen_mount_mode_big_numbers_screen)) }
                val scanPress = remember { MutableInteractionSource() }
                OutlinedButton(
                    onClick = {
                        earningsPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    },
                    enabled = !scanningEarnings,
                    interactionSource = scanPress,
                    modifier = Modifier.fillMaxWidth().pressScale(scanPress),
                ) {
                    if (scanningEarnings) {
                        LoadingIndicator(
                            modifier = Modifier.size(16.dp),
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(if (scanningEarnings) "Reading screenshot…" else "Scan earnings screenshot")
                }
                TextButton(
                    onClick = { importingEarnings = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.ui_tonightscreen_import_earnings_from_uber_or))
                }
                if (skipsToUndo.isNotEmpty()) {
                    TextButton(
                        onClick = {
                            val date = skipsToUndo.first()
                            actions.setSkipped(date, false)
                            onMessage("Restored ${Dates.short(date)}")
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Undo skip on ${Dates.short(skipsToUndo.first())}")
                    }
                }
            }
        }

        item(key = "pace") {
            val plan = target.week.firstOrNull { it.date == today }
            if (
                plan != null && plan.isNight && plan.totalCents > 0L &&
                tonight.targetDate == today
            ) {
                // The pace is measured on the same money the shade prints: what is covered so far
                // against where a flat pace would be. "Still to earn" then cannot disagree with it.
                // A running clock beats the plan: the card reads what the night has actually been.
                val measuredAtMillis = System.currentTimeMillis()
                val worked = if (state.activeShiftStartedAt != null) {
                    ShiftClock.workingMinutes(state, measuredAtMillis)
                } else {
                    0L
                }
                val timeToTarget = remember(
                    state.activity,
                    state.activeShiftStartedAt,
                    state.activeShiftEndAtMillis,
                    state.activeBreakStartedAt,
                    state.activeBreakMillis,
                    state.pending,
                    state.settings.payoutTimings,
                    state.settings.pendingEnabled,
                    tonight.remainingCents,
                    minuteTick,
                ) {
                    TimeToTarget.read(state, tonight.remainingCents, measuredAtMillis)
                }
                // What recent nights actually paid, so the card can say where this one is heading
                // instead of only what it needs to make.
                val measured = remember(state.shifts, today) {
                    Coach.observedPerHour(state, today).second
                }
                PaceCard(
                    state = state,
                    nightDate = tonight.date,
                    pace = if (worked > 0L) {
                        Pace.fromClock(
                            targetCents = tonight.targetCents,
                            earnedCents = tonight.coveredCents,
                            workedMinutes = worked,
                            // The length the clock was started with, not the plan's figure.
                            plannedMinutes = ShiftClock.plannedMinutes(state),
                            measuredPerHourCents = measured,
                        )
                    } else {
                        Pace.compute(
                            targetCents = tonight.targetCents,
                            earnedCents = tonight.coveredCents,
                            startHour = state.settings.shiftStartMinuteFor(tonight.date) / 60,
                            shiftMinutes = ShiftClock.plannedMinutes(state, tonight.date),
                            now = clock,
                            earlyHourCutoff = state.settings.nightCutoffHour,
                            measuredPerHourCents = measured,
                            startMinuteOfDay = state.settings.shiftStartMinuteFor(tonight.date),
                            earlyCutoffMinuteOfDay = state.settings.cutoffMinuteForBudgetDate(tonight.date),
                        )
                    },
                    startHour = state.settings.shiftStartMinuteFor(tonight.date) / 60,
                    startMinuteOfDay = state.settings.shiftStartMinuteFor(tonight.date),
                    loggedCents = tonight.earnedCents,
                    timeToTarget = timeToTarget,
                )
            }
        }

        item(key = "funding") {
            val night = tonight.plan
            if (night != null && night.funded.isNotEmpty()) {
                PanelCard(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text(
                            text = if (night.date == today) "Tonight is funding" else "${Dates.relative(night.date, today)} is funding",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.height(8.dp))
                        // In due-date order, soonest first, and each line says when it leaves and
                        // whether the money on hand has already paid for it: the night is about the
                        // bill that leaves first, not the biggest one.
                        night.funded.forEachIndexed { index, share ->
                            if (index > 0) Spacer(Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = share.itemName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (index == 0) FontWeight.SemiBold else null,
                                        color = if (index == 0) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                    )
                                    duePhrase(share, today)?.let { phrase ->
                                        Text(
                                            text = phrase,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (share.rolledCents > 0L) {
                                        Text(
                                            text = "Includes ${Money.format(share.rolledCents)} carried forward",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = Money.format(share.cents),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    if (share.coveredCents > 0L) {
                                        val left = share.cents - share.coveredCents
                                        Text(
                                            text = if (left <= 0L) "covered" else "${Money.format(left)} to go",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Each bill is split evenly over the nights before its due date, except the ones you pin to a single night. The money you already have pays the soonest due date first.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        if (todayPlan != null && todayPlan.isSkipped) {
            item(key = "skipped-today") {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Tonight is marked skipped. Its share has been moved to your other nights.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { actions.setSkipped(today, false) }) { Text(stringResource(R.string.ui_balancesscreen_undo)) }
                    }
                }
            }
        }

        if (target.atRisk) {
            item(key = "risk") { RiskCard(target) }
        }

        item(key = "upcoming-header") {
            Column {
                SectionHeader(text = "Upcoming", trailing = "${upcoming.size} open")
                if (nextDue != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${nextDue.name} · ${nextDue.dueLabel} · " +
                                Money.format(nextDue.amountDueCents),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = { upcomingExpanded = !upcomingExpanded },
                            modifier = Modifier.semantics {
                                contentDescription = if (upcomingExpanded) {
                                    "Hide upcoming bills"
                                } else {
                                    "Show upcoming bills"
                                }
                                stateDescription = if (upcomingExpanded) "Expanded" else "Collapsed"
                            },
                        ) {
                            Text(if (upcomingExpanded) "Hide bills" else "Show bills")
                        }
                    }
                }
            }
        }

        if (upcoming.isEmpty()) {
            item(key = "upcoming-empty") {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text("No dated bills yet", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Add a due date to a bill or goal on the Bills tab and it will be spread across your driving nights.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        if (upcomingExpanded) {
            items(items = upcoming, key = { it.id }) { item ->
                val pressure = target.items.firstOrNull { it.item.id == item.id }
                UpcomingCard(
                    item = item,
                    pressure = pressure,
                    today = today,
                    setAsideEnabled = state.settings.setAsideEnabled,
                    onReserve = { reserving = item },
                )
            }
        }

        item(key = "recent-header") {
            Column {
                SectionHeader(
                    text = "Recent nights",
                    trailing = if (loggedShifts.isEmpty()) "none" else "${loggedShifts.size} logged",
                )
                recentShifts.firstOrNull()?.let { latest ->
                    val latestDate = Dates.parse(latest.date)?.let(Dates::short) ?: latest.date
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "$latestDate · ${Money.format(latest.earningsCents)} earned",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = { recentExpanded = !recentExpanded },
                            modifier = Modifier.semantics {
                                contentDescription = if (recentExpanded) {
                                    "Hide recent shifts"
                                } else {
                                    "Show the latest ${recentShifts.size} shifts"
                                }
                                stateDescription = if (recentExpanded) "Expanded" else "Collapsed"
                            },
                        ) {
                            Text(if (recentExpanded) "Hide shifts" else "Show shifts")
                        }
                    }
                }
            }
        }

        if (recentShifts.isEmpty()) {
            item(key = "recent-empty") {
                Column {
                    Text(
                        "No shifts logged yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = { loggingShift = true }) { Text(stringResource(R.string.ui_tonightscreen_log_your_first_shift)) }
                }
            }
        }

        if (recentExpanded) {
            items(items = recentShifts, key = { it.id }) { shift ->
                ShiftCard(
                    shift = shift,
                    onEdit = { editingShift = shift },
                    onDelete = {
                        actions.deleteShift(shift.id)
                        onUndo("Shift deleted", { actions.logShift(shift) })
                    },
                )
            }
        }
    }

    // A Material menu, not a hand-drawn overlay: it opens in its own focus window, so a screen
    // reader reads only the items, Back closes it, and a tap outside dismisses it.
    Box(
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(end = 16.dp, bottom = chromePadding.calculateBottomPadding() + 16.dp),
    ) {
        SmallFloatingActionButton(onClick = { quickActionsOpen = true }) {
            Icon(Icons.Filled.Add, contentDescription = "Quick log")
        }
        DropdownMenu(
            expanded = quickActionsOpen,
            onDismissRequest = { quickActionsOpen = false },
        ) {
            Text(
                "Quick log",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
            if (state.activeShiftStartedAt == null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.ui_tonightscreen_log_shift)) },
                    onClick = { quickActionsOpen = false; loggingShift = true },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.ui_dialogs_log_food)) },
                onClick = { quickActionsOpen = false; loggingFood = true },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.ui_balancesscreen_log_a_spend)) },
                onClick = { quickActionsOpen = false; loggingSpend = true },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.ui_tonightscreen_log_cash_ride)) },
                onClick = { quickActionsOpen = false; loggingCashRide = true },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.ui_dialogs_add_a_tip)) },
                onClick = { quickActionsOpen = false; tipping = true },
            )
        }
    }
    }

    if (importingEarnings) {
        ImportEarningsDialog(
            today = today,
            platforms = state.platforms(),
            initialText = earningsText,
            initialPlatform = earningsPlatform,
            existing = state.shifts,
            onDismiss = {
                importingEarnings = false
                earningsText = ""
            },
            onImport = { plan ->
                plan.amends.forEach(actions::updateShift)
                if (plan.additions.isNotEmpty()) {
                    actions.logShifts(plan.additions.map { it.toShift(newShiftId()) })
                }
                importingEarnings = false
                earningsText = ""
                onMessage(
                    "Imported ${plan.nights} night${if (plan.nights == 1) "" else "s"}" +
                        if (plan.amends.isEmpty()) "" else " · ${plan.amends.size} replaced",
                )
            },
        )
    }

    if (skippingNight && next != null) {
        SkipNightDialog(
            state = state,
            target = target,
            onDismiss = { skippingNight = false },
            onConfirm = {
                actions.setSkipped(next.date, true)
                skippingNight = false
                onMessage("Marked ${Dates.short(next.date)} as skipped")
            },
        )
    }

    if (tipping) {
        TipDialog(
            state = state,
            onDismiss = { tipping = false },
            onSubmit = { platform, cents ->
                actions.addTip(platform, cents)
                onMessage("${Money.format(cents)} tip added to ${platform.label}")
            },
        )
    }

    if (loggingFood) {
        FoodDialog(
            state = state,
            onDismiss = { loggingFood = false },
            onSubmit = { cents, account ->
                actions.logFood(cents, account)
                onMessage("${Money.format(cents)} food · ${account.label}")
            },
        )
    }

    if (loggingSpend) {
        SpendDialog(
            state = state,
            onDismiss = { loggingSpend = false },
            onSubmit = { what, cents, account ->
                val move = actions.logSpend(what, cents, account)
                if (move != null) {
                    onUndo("${Money.format(cents)} · $what · ${account.label}") {
                        actions.undoMoneyMove(move)
                    }
                }
            },
        )
    }

    if (loggingCashRide) {
        CashRideDialog(
            onDismiss = { loggingCashRide = false },
            onSubmit = { cash, fare, uber ->
                actions.logCashRide(cash, fare, uber)
                onMessage(
                    if (uber > 0L) {
                        "Cash ride · ${Money.format(cash)} cash · " +
                            "${Money.format((fare - uber).coerceAtLeast(0L))} out of Uber"
                    } else {
                        "Cash ride · ${Money.format(cash)} cash"
                    },
                )
            },
        )
    }

    if (loggingShift || shiftDraft != null || loggingFor != null) {
        ShiftDialog(
            initial = null,
            draft = shiftDraft,
            quickDraft = mountedShiftDraft,
            prefill = if (shiftDraft == null && mountedShiftDraft == null) logExisting ?: repeatShift else null,
            prefillNote = when {
                shiftDraft != null -> null
                mountedShiftDraft != null -> "Your close-out entries are carried into this form."
                logExisting != null ->
                    "This night is already logged, so saving replaces it rather than adding a second row."
                repeatShift != null -> "Copied from your last $weekday shift. Change anything that differs."
                else -> null
            },
            defaultDate = mountedShiftDraft?.date ?: loggingFor ?: shiftDraft?.let { Dates.parse(it.date) }
                ?: timerStartDate(state) ?: logDate,
            state = state,
            onDismiss = {
                loggingShift = false
                shiftDraft = null
                mountedShiftDraft = null
                loggingFor = null
            },
            onSubmit = { shift ->
                val closeOutDraft = mountedShiftDraft
                val splitRows = closeOutDraft?.let { closeOutAdditionalShifts(state, it) }.orEmpty()
                val rows = (listOf(shift) + splitRows).distinctBy { it.date }
                actions.logShifts(rows)
                loggingShift = false
                shiftDraft = null
                mountedShiftDraft = null
                loggingFor = null
                onMessage(
                    if (rows.size > 1) "${rows.size} budget nights saved · ${Money.format(rows.sumOf { it.earningsCents })}"
                    else if (logExisting != null) "Shift replaced for ${Dates.short(Dates.parse(shift.date) ?: today)}"
                    else "Shift saved for ${Dates.short(Dates.parse(shift.date) ?: today)}",
                )
            },
        )
    }

    if (closingOut) {
        CloseOutDialog(
            state = state,
            onDismiss = {
                closingOut = false
                onCloseOutDismissed()
            },
            onSubmit = { shifts ->
                actions.logShifts(shifts)
                closingOut = false
                onMessage("${shifts.size} budget night${if (shifts.size == 1) "" else "s"} logged · " +
                    Money.format(shifts.sumOf { it.earningsCents }))
            },
            onOpenFull = { draft ->
                mountedShiftDraft = draft
                closingOut = false
                onCloseOutDismissed()
                loggingShift = true
            },
        )
    }

    editingShift?.let { shift ->
        ShiftDialog(
            initial = shift,
            defaultDate = Dates.parse(shift.date) ?: today,
            state = state,
            onDismiss = { editingShift = null },
            onSubmit = { updated ->
                actions.updateShift(updated)
                editingShift = null
                onMessage("Shift updated")
            },
        )
    }

    reserving?.let { item ->
        ReserveDialog(
            item = item,
            state = state,
            onDismiss = { reserving = null },
            onHold = { cents ->
                actions.reserve(item.id, cents)
                reserving = null
                onMessage("Held ${Money.format(cents)} for ${item.name}")
            },
            onRelease = { cents ->
                actions.releaseReservation(item.id, cents)
                reserving = null
                onMessage("Released ${Money.format(cents)} from ${item.name}")
            },
        )
    }
}

/** One target amount, its budget date, and a single progress track. */
@Composable
private fun TargetHero(
    target: TargetResult,
    today: LocalDate,
    night: TonightNumber,
    pendingCents: Long,
    computedAt: LocalTime = LocalTime.now(),
    settings: Settings,
    onOpenPlan: () -> Unit,
    onRefresh: () -> Unit = {},
) {
    val hero = LocalHeroColors.current
    val total = night.targetCents
    val covered = night.coveredCents.coerceIn(0L, total.coerceAtLeast(0L))
    val remaining = night.remainingCents
    val share = if (total > 0L) (covered.toFloat() / total).coerceIn(0f, 1f) else 0f
    val lookingAhead = night.targetDate.isAfter(today)
    val activeNight = target.week.firstOrNull { it.date == today }
    val activeNightCovered = activeNight?.let {
        it.isNight && it.totalCents > 0L && it.shortfallCents == 0L
    } == true
    val nightEnds = budgetNightEndLabel(settings, today)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = hero.container,
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = when {
                            lookingAhead && activeNightCovered -> "${Dates.short(today)} covered"
                            lookingAhead -> "Next target · ${Dates.short(night.targetDate)}"
                            total <= 0L -> "Nothing due · ${Dates.short(today)}"
                            else -> "Tonight · ${Dates.short(today)}"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = hero.content,
                    )
                    Text(
                        text = "Budget night: ${Dates.short(today)} · ends $nightEnds",
                        style = MaterialTheme.typography.bodySmall,
                        color = hero.muted,
                    )
                }
                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier.size(44.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = "Refresh nightly target",
                        modifier = Modifier.size(20.dp),
                        tint = hero.muted,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            MoneyFigure(cents = remaining, color = hero.accent)
            Text(
                text = when {
                    total <= 0L -> "No amount is due for this target."
                    remaining <= 0L -> "Covered by the money available now."
                    lookingAhead -> "Left to earn for ${Dates.short(night.targetDate)}."
                    else -> "Left to earn tonight."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = hero.muted,
            )
            if (total > 0L) {
                Spacer(Modifier.height(12.dp))
                CoverageTrack(share = share, hero = hero)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "${Money.format(covered)} of ${Money.format(total)} covered · " +
                        "${Money.format(night.earnedCents)} earned " +
                        (if (lookingAhead) "on ${Dates.short(today)}" else "tonight") +
                        " · updated ${Dates.clockLabel(computedAt)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = hero.muted,
                )
            }
            val carriedCents = night.plan?.rolledCents ?: 0L
            if (carriedCents > 0L) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Includes ${Money.format(carriedCents)} carried forward from earlier nights.",
                    style = MaterialTheme.typography.bodySmall,
                    color = hero.muted,
                )
            }
            if (total > 0L && pendingCents > 0L) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "${Money.format(pendingCents)} is still pending and cannot cover " +
                        "${if (lookingAhead) Dates.short(night.targetDate) else "tonight"} until the payout lands.",
                    style = MaterialTheme.typography.bodySmall,
                    color = hero.muted,
                )
            }
            Spacer(Modifier.height(4.dp))
            TextButton(
                onClick = onOpenPlan,
                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
            ) { Text("See the seven-night plan", color = hero.accent) }
        }
    }
}

/** A single coverage track for the target amount. */
@Composable
private fun CoverageTrack(share: Float, hero: HeroColors, modifier: Modifier = Modifier) {
    val filled by animateFloatAsState(
        targetValue = share.coerceIn(0f, 1f),
        animationSpec = MaterialTheme.motionScheme.slowSpatialSpec(),
        label = "coverageTrack",
    )
    Box(
        modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(CircleShape)
            .background(hero.content.copy(alpha = 0.10f)),
    ) {
        if (filled > 0f) {
            Box(
                Modifier
                    .fillMaxWidth(filled)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(Brush.horizontalGradient(listOf(hero.accentSoft, hero.accent))),
            )
        }
    }
}

@Composable
private fun PaceCard(
    state: AppState,
    nightDate: LocalDate,
    pace: NightPace,
    startHour: Int,
    startMinuteOfDay: Int,
    loggedCents: Long,
    timeToTarget: TimeToTargetReading?,
) {
    val earningSources = remember(state.shifts, nightDate) {
        EarningsSources.forNight(state.shifts, Dates.key(nightDate))
    }
    val sourceSegments = sourceGaugeSegments(earningSources)
    PanelCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                text = "Tonight's pace",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile("Logged", Money.format(loggedCents), Modifier.weight(1f))
                StatTile("Still to earn", Money.format(pace.remainingCents), Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
            SourceGaugeBar(
                progress = pace.progress,
                sources = sourceSegments,
                label = "Tonight's progress by earning source",
            )
            Spacer(Modifier.height(6.dp))
            SourceGaugeLegend(sourceSegments)
            Spacer(Modifier.height(8.dp))
            val finishedShort = pace.stage == PaceStage.AFTER && pace.remainingCents > 0L
            Text(
                text = when (pace.stage) {
                    PaceStage.BEFORE ->
                        "Shift starts at ${if (startMinuteOfDay in 0..1_439) {
                            Dates.clockLabel(LocalTime.of(startMinuteOfDay / 60, startMinuteOfDay % 60))
                        } else {
                            hourLabel(startHour)
                        }} · ${Money.format(pace.remainingCents)} " +
                            "to make in ${Coach.shiftHoursLabel(pace.minutesLeft)} hours"
                    PaceStage.DURING ->
                        "${minutesLeftLabel(pace.minutesLeft)} · need " +
                            "${Money.format(pace.neededPerHourCents)}/hr · " +
                            if (pace.onPace) {
                                "${Money.format(pace.aheadCents)} ahead of pace"
                            } else {
                                "${Money.format(-pace.aheadCents)} behind pace"
                            }
                    PaceStage.AFTER ->
                        if (finishedShort) {
                            "Shift over · ${Money.format(pace.remainingCents)} short of tonight"
                        } else {
                            "Shift over · ${Money.format((pace.earnedCents - pace.targetCents).coerceAtLeast(0L))} over"
                        }
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (finishedShort) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            if (timeToTarget != null) {
                Spacer(Modifier.height(6.dp))
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text(
                    "Time to target · estimate",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = if (timeToTarget.minutesToTarget <= timeToTarget.minutesUntilShiftEnd) {
                        val estimatedAt = java.time.Instant.ofEpochMilli(timeToTarget.estimatedAtMillis)
                            .atZone(java.time.ZoneId.systemDefault())
                        "About ${Coach.shiftHoursLabel(timeToTarget.minutesToTarget)} at the " +
                            "observed ${Money.format(timeToTarget.observedPerHourCents)}/hr pace · " +
                            "around ${Dates.short(estimatedAt.toLocalDate())} at " +
                            Dates.clockLabel(estimatedAt.toLocalTime())
                        } else {
                        "At the observed ${Money.format(timeToTarget.observedPerHourCents)}/hr pace, " +
                            "about ${Money.format(timeToTarget.estimatedShortfallAtShiftEndCents)} " +
                            "may remain when this shift ends."
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun BalanceNudgeCard(
    nudge: BalanceNudge,
    onCheck: () -> Unit,
    onManagePayouts: () -> Unit,
) {
    PanelCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                text = "Check your balances",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = buildString {
                    when (val days = nudge.daysSince) {
                        null -> append("The balances have never been checked against what the accounts really hold.")
                        0L -> append("The balances were checked today.")
                        else -> append("The balances were last checked $days days ago.")
                    }
                    if (nudge.pendingCents > 0L) {
                        append(" ${Money.format(nudge.pendingCents)} of platform money is pending")
                        nudge.arrivesOn?.let { append(" and lands ${Dates.short(it)}") }
                        append(".")
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onCheck, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.ui_tonightscreen_check_now)) }
                if (nudge.pendingCents > 0L) {
                    Button(onClick = onManagePayouts, modifier = Modifier.weight(1f)) {
                        Text("Review payouts", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun MissedNightCard(date: LocalDate, onLog: () -> Unit, onSkip: () -> Unit) {
    PanelCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("Did you drive ${Dates.short(date)}?", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text(
                text = "No shift is logged for that night, so the week is short by a night you may " +
                    "have worked — and that gap follows you into the next week.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onLog, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.ui_dialogs_log_it)) }
                OutlinedButton(onClick = onSkip, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.ui_tonightscreen_didn_t_drive)) }
            }
        }
    }
}

private fun minutesLeftLabel(minutes: Int): String {
    val hours = minutes / 60
    val rest = minutes % 60
    return when {
        minutes <= 0 -> "No time left"
        hours == 0 -> "$rest min left"
        rest == 0 -> "$hours h left"
        else -> "$hours h $rest m left"
    }
}

private fun hourLabel(hour: Int): String {
    val h = ((hour % 24) + 24) % 24
    val display = when {
        h == 0 -> 12
        h > 12 -> h - 12
        else -> h
    }
    return "$display ${if (h < 12) "am" else "pm"}"
}

@Composable
private fun RiskCard(target: TargetResult) {
    PanelCard(
        container = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                "Deadline at risk",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Spacer(Modifier.height(4.dp))
            if (target.riskItems.isEmpty()) {
                Text(
                    "Nothing is planned before some due dates, so the nightly target cannot be met.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            } else {
                target.riskItems.forEach { pressure ->
                    val item = pressure.item
                    Text(
                        text = buildString {
                            if (pressure.pinnedDate != null) {
                                append(item.name)
                                append(" was pinned to ")
                                append(item.pinned?.let { Dates.short(it) } ?: Dates.short(pressure.pinnedDate))
                                append(" and is still short ${Money.format(pressure.remainingCents)}. ")
                                append("It is carried on ${Dates.short(pressure.pinnedDate)}.")
                            } else if (pressure.catchUp) {
                                append(item.name)
                                append(" was due ")
                                append(item.due?.let { Dates.short(it) } ?: "recently")
                                append(" and is still short ${Money.format(pressure.remainingCents)}. ")
                                append("It is caught up over your next ${pressure.nightsBeforeDue} night")
                                append(if (pressure.nightsBeforeDue == 1) "." else "s.")
                                if (item.graceDays > 0) {
                                    append(" Grace ran out ")
                                    append(item.graceUntil?.let { Dates.short(it) } ?: "recently")
                                    append(".")
                                }
                            } else {
                                append(item.name)
                                append(" is due ")
                                append(item.due?.let { Dates.short(it) } ?: "soon")
                                append(" with no scheduled night before it. ")
                                if (pressure.assignedDate != null) {
                                    append("${Money.format(pressure.remainingCents)} moved to ")
                                    append(Dates.short(pressure.assignedDate))
                                    append(".")
                                } else {
                                    append("Add a driving night in Plan.")
                                }
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(vertical = 2.dp),
                    )
                }
            }
        }
    }
}

/**
 * When a share's payment leaves, in the fewest words that still say it: "due tonight at 9:30 PM",
 * "due tomorrow at 5:00 PM", "due Tue, Dec 1 at 5:00 PM". Null for a share with no date.
 */
private fun duePhrase(share: FundedShare, today: LocalDate): String? {
    val date = share.dueDate ?: return null
    val day = when {
        date == today -> "tonight"
        date == today.plusDays(1) -> "tomorrow"
        else -> Dates.short(date)
    }
    val clock = share.dueTime?.let { " at ${Dates.clockLabel(it)}" } ?: ""
    return "due $day$clock"
}

@Composable
private fun UpcomingCard(
    item: BudgetItem,
    pressure: ItemPressure?,
    today: LocalDate,
    setAsideEnabled: Boolean,
    onReserve: () -> Unit,
) {
    val due = item.due
    PanelCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(item.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = buildString {
                            if (due != null) {
                                append("Due ${item.dueLabel}")
                                val days = java.time.temporal.ChronoUnit.DAYS.between(today, due)
                                val graceUntil = item.graceUntil
                                when {
                                    days > 0L -> append(" · in $days day${if (days == 1L) "" else "s"}")
                                    // On the due day itself the due time decides: a bill due tonight at
                                    // 9:30 PM is not overdue at nine in the morning.
                                    days == 0L && item.lateSince(java.time.LocalDateTime.now()) != null ->
                                        append(" · overdue")
                                    days == 0L -> append(" · today")
                                    item.graceDays > 0 && graceUntil != null && !graceUntil.isBefore(today) ->
                                        append(" · grace to ${Dates.short(graceUntil)}")
                                    else -> append(" · overdue")
                                }
                            } else {
                                append("Open goal · no due date")
                            }
                            append(" · ")
                            append(item.recurrence.label)
                            // Part of this payment has already gone out, so tonight's list says so
                            // instead of asking for the whole bill again.
                            if (item.partPaid) {
                                append(" · ")
                                append(Money.format(item.paidTowardCents))
                                append(" paid")
                            }
                            Repeat.remaining(item)?.let { left ->
                                append(" · ")
                                append(if (left <= 1) "last one" else "$left left")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = Money.format(item.amountDueCents),
                    style = MaterialTheme.typography.titleMedium,
                )
            }

            if (setAsideEnabled) {
                Spacer(Modifier.height(10.dp))
                GaugeBar(item.progress, label = "${item.name} set aside")
                Spacer(Modifier.height(6.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (setAsideEnabled) {
                    Text(
                        text = "${Money.format(item.setAsideCents)} of " +
                            "${Money.format(item.amountDueCents)} set aside",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                if (pressure != null && pressure.remainingCents > 0L) {
                    if (pressure.pinnedDate != null) {
                        Text(
                            text = "one night · ${Dates.short(pressure.pinnedDate)}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    } else if (pressure.perNightCents > 0L) {
                        // How many nights it is spread over, said out loud: "$400/night" on a bill
                        // with two nights in front of it read as if one night had to carry it all.
                        Text(
                            text = if (pressure.nightsBeforeDue == 1) {
                                "1 night · ${Money.format(pressure.perNightCents)}"
                            } else {
                                "${pressure.nightsBeforeDue} nights · " +
                                    "${Money.format(pressure.perNightCents)}/night"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    } else if (pressure.startsOn != null) {
                        Text(
                            text = "from ${Dates.short(pressure.startsOn)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (setAsideEnabled && item.remainingCents > 0L) {
                TextButton(onClick = onReserve, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.ui_tonightscreen_reserve_money_toward_this))
                }
            }
        }
    }
}

@Composable
private fun ShiftCard(shift: Shift, onEdit: () -> Unit, onDelete: () -> Unit) {
    val date = Dates.parse(shift.date)
    PanelCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = date?.let { Dates.short(it) } ?: shift.date,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = buildString {
                            val split = shift.gigAccountsOn.mapNotNull { platform ->
                                shift.earningsFor(platform).takeIf { it > 0L }
                                    ?.let { "${platform.label} ${Money.format(it)}" }
                            }
                            append(
                                split.ifEmpty {
                                    listOf("Uber ${Money.format(shift.uberCents)}")
                                }.joinToString(" · "),
                            )
                            if (shift.tipsCents > 0L) append(" · tips ${Money.format(shift.tipsCents)}")
                            if (shift.gasCents > 0) append(" · gas ${Money.format(shift.gasCents)}")
                            if (shift.foodCents > 0) append(" · food ${Money.format(shift.foodCents)}")
                            if (shift.otherCents > 0) {
                                append(" · other costs ${Money.format(shift.otherCents)}")
                            }
                            if (shift.milesTenths > 0) append(" · ${Coach.tenthsToMiles(shift.milesTenths)} mi")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (shift.minutes > 0) {
                        Text(
                            text = "${ShiftClock.short(shift.minutes.toLong())} on the clock · " +
                                "${Money.format(shift.perHourCents)}/hr",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (shift.note.isNotBlank()) {
                        Text(
                            text = shift.note,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, contentDescription = "Edit shift") }
                IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, contentDescription = "Delete shift") }
            }
        }
    }
}

/** The night a shift logged now belongs to: the cut-off hour decides, not midnight. */
fun defaultShiftDate(state: AppState): LocalDate =
    Dates.nightDateAt(state.settings)

/**
 * The night a running clock belongs to: the calendar day the timer was started. A shift begun at 6pm
 * and ended at 2am is last night's, not the one the cut-off has already rolled over to.
 */
fun timerStartDate(state: AppState): LocalDate? = state.activeShiftStartedAt?.let { millis ->
    Dates.nightDateAt(state.settings, millis)
}

/** A clock that has run this long is far more likely forgotten than still driving. */
private const val LONG_SHIFT_MINUTES = 480L

fun newShiftId(): String = UUID.randomUUID().toString()

/** Start/stop the night and read the running hourly rate from what has been logged so far. */
@Composable
private fun ShiftTimer(
    state: AppState,
    actions: AppActions,
    onMessage: (String) -> Unit,
    openStartPrompt: Boolean,
    onStartPromptHandled: () -> Unit,
    onEndShift: () -> Unit,
) {
    val started = state.activeShiftStartedAt
    val onBreak = state.activeBreakStartedAt
    val deadline = state.activeShiftEndAtMillis
    val taps = rememberTaps()
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var choosing by remember { mutableStateOf(false) }
    val scheduledNight = Dates.nightDateAt(
        state.settings,
        if (started != null) now else System.currentTimeMillis(),
    )
    LaunchedEffect(openStartPrompt, started, state.pendingShiftCloseOut) {
        if (openStartPrompt && started == null && !state.pendingShiftCloseOut) choosing = true
        if (openStartPrompt) onStartPromptHandled()
    }
    LaunchedEffect(started, onBreak, deadline) {
        while (started != null) {
            val current = System.currentTimeMillis()
            now = current
            if (deadline > 0L && current >= deadline) {
                onEndShift()
                break
            }
            val untilEnd = if (deadline > 0L) (deadline - current).coerceAtLeast(1_000L) else 30_000L
            delay(minOf(if (onBreak != null) 1_000L else 30_000L, untilEnd))
        }
    }

    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("Shift timer", style = MaterialTheme.typography.titleMedium)
            if (started == null) {
                Text(
                    "Start the clock when you pull out. Tonight's earnings become an hourly rate as the night runs.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                if (state.pendingShiftCloseOut) {
                    Text(
                        "Finish logging your previous shift before starting another.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    OutlinedButton(onClick = onEndShift, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.ui_mountedscreen_finish_previous_shift))
                    }
                } else {
                    Button(
                        onClick = { choosing = true },
                        enabled = state.settings.shiftMinutesFor(scheduledNight) in 60..720,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.ui_dialogs_start_shift)) }
                }
                if (choosing) {
                    val scheduledEndAtMillis = ShiftSchedule.nextEndAtMillis(
                        System.currentTimeMillis(),
                        state.settings,
                    )
                    StartShiftDialog(
                        plannedMinutes = state.settings.shiftMinutesFor(scheduledNight),
                        scheduledEndAtMillis = scheduledEndAtMillis,
                        onDismiss = { choosing = false },
                        onStart = { minutes ->
                            taps.on()
                            actions.startShift(minutes)
                            onMessage(
                                if (minutes == null) "Shift timer started · ends ${settingsDateTime(scheduledEndAtMillis)}"
                                else "Shift timer started · ${Coach.shiftHoursLabel(minutes)}"
                            )
                            choosing = false
                        },
                    )
                }
            } else {
                val minutes = ShiftClock.workingMinutes(state, now)
                val bankedBreak = state.activeBreakMillis + ShiftClock.breakMillis(state, now)
                val tonight = state.shifts.filter {
                    it.date == Dates.key(Dates.nightDateAt(state.settings))
                }
                val earned = tonight.sumOf { it.earningsCents }
                val tips = tonight.sumOf { it.tipsCents }
                val hours = (minutes / 60.0).coerceAtLeast(1.0 / 60.0)
                Text(
                    "${ShiftClock.short(minutes)} on the clock · ${Money.format(earned)} logged" +
                        if (tips > 0L) " · ${Money.format(tips)} in tips" else "",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "${Money.format((earned / hours).toLong())} per hour so far",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (deadline > 0L) {
                    val endLabel = java.time.Instant.ofEpochMilli(deadline)
                        .atZone(java.time.ZoneId.systemDefault())
                    Text(
                        "Ends ${Dates.short(endLabel.toLocalDate())} at ${Dates.clockLabel(endLabel.toLocalTime())} · " +
                            "${ShiftClock.ticking((deadline - now).coerceAtLeast(0L))} left",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (minutes >= LONG_SHIFT_MINUTES) {
                    // The clock is honest about a forgotten End shift too, so it says so before the
                    // whole day is written into tonight's hours.
                    Text(
                        "The clock has been running ${ShiftClock.short(minutes)}. If you stopped " +
                            "driving, end the shift so tonight is not logged as one long night.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (bankedBreak > 0L) {
                    Text(
                        "${ShiftClock.short(bankedBreak / 60_000L)} on break, kept out of your hours",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (onBreak != null) {
                    Text(
                        "On break · ${ShiftClock.ticking(ShiftClock.breakMillis(state, now))}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            if (onBreak == null) {
                                taps.off()
                                actions.startBreak()
                                onMessage("Break started · clock paused")
                            } else {
                                taps.on()
                                actions.endBreak()
                                onMessage("Back on the road")
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text(if (onBreak == null) "Take a break" else "Resume") }
                    OutlinedButton(
                        onClick = {
                            taps.off()
                            onEndShift()
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text(stringResource(R.string.ui_mountedscreen_end_shift)) }
                }
            }
        }
    }
}

/** The one line about quests that changes tonight's decision. */
@Composable
private fun QuestLine(quests: List<Quest>) {
    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("Quest bonuses in reach", style = MaterialTheme.typography.titleSmall)
            quests.forEach { quest ->
                Text(
                    "${quest.title}: ${quest.remainingRides} more " +
                        (if (quest.remainingRides == 1) "ride" else "rides") +
                        " · ${Money.format(quest.perRideBonusCents)}/ride",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
