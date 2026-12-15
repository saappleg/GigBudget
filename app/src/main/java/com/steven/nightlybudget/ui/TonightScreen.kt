package com.steven.nightlybudget.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import kotlin.math.roundToInt
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.steven.nightlybudget.ui.icons.AppIcons as Icons
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import com.steven.nightlybudget.domain.FundedShare
import com.steven.nightlybudget.domain.ItemPressure
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.NightPlan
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
import com.steven.nightlybudget.domain.ShiftScanner
import com.steven.nightlybudget.domain.TargetResult
import com.steven.nightlybudget.domain.Tonight
import com.steven.nightlybudget.domain.toShift
import com.steven.nightlybudget.ui.theme.HeroColors
import com.steven.nightlybudget.ui.theme.LocalHeroColors
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
    /** Re-reads the clock and works tonight out again, for a figure left over from the night before. */
    onRefreshNight: () -> Unit = {},
    /** The time the target was worked out, printed so an old figure cannot look current. */
    computedAt: LocalTime = LocalTime.now(),
    nowOverride: LocalTime? = null,
    /** Opens the mounted screen: one big figure, screen kept on, fare pad in reach. */
    onOpenMount: () -> Unit = {},
    /** Set when the app was opened from a "Log shift" notification action. */
    openShiftOnLaunch: Boolean = false,
    closeOutDraftFromMount: CloseOutDraft? = null,
    onShiftLaunchHandled: () -> Unit = {},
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
    var editingShift by remember { mutableStateOf<Shift?>(null) }
    var reserving by remember { mutableStateOf<BudgetItem?>(null) }
    var shiftDraft by remember { mutableStateOf<Shift?>(null) }
    var mountedShiftDraft by remember { mutableStateOf<CloseOutDraft?>(null) }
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

    val upcoming = remember(state.items) {
        state.items.filter { !it.closed && it.due != null }.sortedBy { it.dueDate }
    }
    val recentShifts = remember(state.shifts) { state.shifts.take(4) }
    val skipsToUndo = remember(state.skipped, today) {
        state.skipped.mapNotNull { Dates.parse(it) }.filter { !it.isBefore(today) }.sorted()
    }
    val todayPlan = target.week.firstOrNull { it.date == today }
    // The hero and live shade share this forward-looking number; pace hides when it moves past tonight.
    val tonight = remember(state, today, state.activeBreakStartedAt, minuteTick) {
        Tonight.display(
            state,
            today,
            onBreak = state.activeBreakStartedAt != null,
            now = minuteTick * 60_000,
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
            bottom = 28.dp + chromePadding.calculateBottomPadding(),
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
                                Text("Open the copy")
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
                onEndShift = {
                    actions.stopShift()
                    closingOut = true
                },
            )
        }

        // The hero says what is left of tonight; this answers the question that follows it — what
        // the nights after tonight ask for, and what each one still needs with the money in hand.
        if (target.week.any { it.isNight && it.totalCents > 0L }) {
            item(key = "night-ahead") {
                NightAheadCard(target = target, today = today)
            }
        }

        if (balanceNudge != null) {
            item(key = "balance-nudge") {
                BalanceNudgeCard(
                    nudge = balanceNudge,
                    onCheck = onOpenBalances,
                    onManagePayouts = onOpenBalances,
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
                        TextButton(onClick = onRefreshNight) { Text("Repair") }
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
                ) { Text("Skip night") }
                Text(
                    "Use Log for food, spends, cash rides or a shift without starting the timer. " +
                        "Gas is logged on Balances.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val mountPress = remember { MutableInteractionSource() }
                OutlinedButton(
                    onClick = onOpenMount,
                    interactionSource = mountPress,
                    modifier = Modifier.fillMaxWidth().pressScale(mountPress),
                ) { Text("Mount mode · big numbers, screen stays on") }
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
                    Text("Import earnings from Uber or Lyft")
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
                val worked = if (state.activeShiftStartedAt != null) {
                    ShiftClock.workingMinutes(state, System.currentTimeMillis())
                } else {
                    0L
                }
                // What recent nights actually paid, so the card can say where this one is heading
                // instead of only what it needs to make.
                val measured = remember(state.shifts, today) {
                    Coach.observedPerHour(state, today).second
                }
                PaceCard(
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
                            startHour = state.settings.shiftStartHour,
                            shiftMinutes = ShiftClock.plannedMinutes(state),
                            now = clock,
                            earlyHourCutoff = state.settings.nightCutoffHour,
                            measuredPerHourCents = measured,
                            startMinuteOfDay = state.settings.startMinuteOfDay,
                        )
                    },
                    startHour = state.settings.shiftStartHour,
                    startMinuteOfDay = state.settings.startMinuteOfDay,
                    loggedCents = tonight.earnedCents,
                )
            }
        }

        item(key = "math") {
            ShowTheMath(target = target, night = tonight)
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
                        TextButton(onClick = { actions.setSkipped(today, false) }) { Text("Undo") }
                    }
                }
            }
        }

        if (target.atRisk) {
            item(key = "risk") { RiskCard(target) }
        }

        item(key = "upcoming-header") {
            SectionHeader(text = "Upcoming", trailing = "${upcoming.size} open")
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
                            "Add a due date to a bill or goal on the Items tab and it will be spread across your driving nights.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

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

        item(key = "recent-header") {
            SectionHeader(text = "Recent nights", trailing = "tap to edit")
        }

        if (recentShifts.isEmpty()) {
            item(key = "recent-empty") {
                Text(
                    "No shifts logged yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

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

    if (quickActionsOpen) {
        BackHandler { quickActionsOpen = false }
        Box(
            Modifier
                .fillMaxSize()
                .clickable(role = Role.Button, onClick = { quickActionsOpen = false })
                .semantics { contentDescription = "Dismiss quick log menu" },
        )
        Surface(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = chromePadding.calculateBottomPadding() + 16.dp),
            shape = MaterialTheme.shapes.large,
            tonalElevation = 4.dp,
        ) {
            Column(
                Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("Quick log", style = MaterialTheme.typography.titleSmall)
                if (state.activeShiftStartedAt == null) {
                    TextButton(onClick = { quickActionsOpen = false; loggingShift = true }) {
                        Text("Log shift")
                    }
                }
                TextButton(onClick = { quickActionsOpen = false; loggingFood = true }) {
                    Text("Log food")
                }
                TextButton(onClick = { quickActionsOpen = false; loggingSpend = true }) {
                    Text("Log a spend")
                }
                TextButton(onClick = { quickActionsOpen = false; loggingCashRide = true }) {
                    Text("Log cash ride")
                }
                OutlinedButton(onClick = { quickActionsOpen = false }) { Text("Close") }
            }
        }
    } else {
        FloatingActionButton(
            onClick = { quickActionsOpen = true },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = chromePadding.calculateBottomPadding() + 16.dp),
        ) {
            Text("Log")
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
                actions.logSpend(what, cents, account)
                onMessage("${Money.format(cents)} · $what · ${account.label}")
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
                actions.logShift(shift)
                loggingShift = false
                shiftDraft = null
                mountedShiftDraft = null
                loggingFor = null
                onMessage(
                    if (logExisting != null) "Shift replaced for ${Dates.short(Dates.parse(shift.date) ?: today)}"
                    else "Shift saved for ${Dates.short(Dates.parse(shift.date) ?: today)}",
                )
            },
        )
    }

    if (closingOut) {
        CloseOutDialog(
            state = state,
            onDismiss = { closingOut = false },
            onSubmit = { shift ->
                actions.logShift(shift)
                closingOut = false
                onMessage("Night logged · ${Money.format(shift.earningsCents)}")
            },
            onOpenFull = { draft ->
                mountedShiftDraft = draft
                closingOut = false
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

/**
 * The night's one number, drawn as an instrument rather than a paragraph.
 *
 * The card used to be a flat ink rectangle with lines of type on it. The figure is still the point,
 * but around it the panel now carries the night as things that read from a cradle: a graduated dial
 * filled to the share of the target the money on hand already covers, a coverage track under the
 * number, and the two halves of the target on a frosted strip with their own colours. The ink is
 * lit by two soft colour fields — marigold where the night is being earned, teal where the bills
 * are — so the surface has depth instead of one flat tone.
 *
 * The hero and live shade use the same figure. Nothing exists for the look alone, and every sentence
 * the card used to print is still on it.
 */
@Composable
private fun TargetHero(
    target: TargetResult,
    today: LocalDate,
    /** The one number, so the hero's rate and the shade's cannot describe different nights. */
    night: TonightNumber,
    pendingCents: Long,
    computedAt: LocalTime = LocalTime.now(),
    onRefresh: () -> Unit = {},
) {
    val hero = LocalHeroColors.current
    val plan = night.plan
    val focusLabel = plan?.let { Dates.relative(it.date, today) } ?: "tonight"
    val lookingAhead = night.targetDate.isAfter(today)
    // One plan's numbers, worked out the same way the shade works them out. The hero used to print
    // the night's target while the shade printed what was left, so the two disagreed whenever the
    // money on hand already covered part of the night.
    val total = night.targetCents
    val covered = night.coveredCents.coerceIn(0L, total.coerceAtLeast(0L))
    val remaining = night.remainingCents
    // The hero's one measurement: how much of the night the accounts already cover. It is drawn as
    // a dial and a track, so the card is not a column of sentences about a number.
    val share = if (total > 0L) (covered.toFloat() / total).coerceIn(0f, 1f) else 0f

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.extraLarge)
            .background(hero.container),
    ) {
        HeroAurora(hero = hero, share = share)
        Column(Modifier.fillMaxWidth().padding(22.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(hero.accent))
                Spacer(Modifier.width(9.dp))
                Text(
                    text = when {
                        plan == null -> "No night planned"
                        // The big figure is what is left, so the label says which of the two it is:
                        // "minimum" when nothing is covered yet, "left to earn" once some is.
                        lookingAhead -> "$focusLabel · next target"
                        covered > 0L -> "Tonight · left to earn"
                        else -> "Tonight's minimum"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = hero.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (total > 0L) {
                    CoverDial(
                        share = share,
                        hero = hero,
                        modifier = Modifier.size(38.dp).padding(end = 2.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                }
                FilledIconButton(
                    onClick = onRefresh,
                    modifier = Modifier.size(44.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = hero.content.copy(alpha = 0.10f),
                        contentColor = hero.accent,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = "Refresh nightly target",
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            MoneyFigure(cents = remaining, color = hero.accent)
            Spacer(Modifier.height(4.dp))
            Text(
                text = when {
                    total <= 0L -> "nothing due on this night"
                    remaining <= 0L -> "covered by the money you already have"
                    lookingAhead -> "still to earn for $focusLabel"
                    else -> "still to earn across Uber + Lyft"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = hero.muted,
            )
            if (remaining > 0L) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = when {
                        !night.running ->
                            "≈ ${Money.format(night.perHourCents)}/hr over a " +
                                "${Coach.shiftHoursLabel(night.shiftMinutes)}-hour shift"
                        night.leftMinutes <= 0 -> "past the planned ${night.hoursLabel} shift"
                        else ->
                            "≈ ${Money.format(night.perHourCents)}/hr for the ${night.leftLabel}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = hero.muted,
                )
            }

            if (total > 0L) {
                Spacer(Modifier.height(14.dp))
                CoverageTrack(share = share, hero = hero)
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Earned tonight ${Money.format(night.earnedCents)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = hero.muted,
                )
                if (lookingAhead) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "$focusLabel: ${Money.format(covered)} of ${Money.format(total)} already covered",
                        style = MaterialTheme.typography.bodySmall,
                        color = hero.muted,
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Target ${Money.format(total)} · covered ${Money.format(covered)} · " +
                        "as of ${Dates.clockLabel(computedAt)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = hero.muted,
                )
            }

            Spacer(Modifier.height(16.dp))
            // Frosted glass over the card's own colour field: the strip has its own tint, a hairline
            // and a sheen, so the two halves of the target sit on a surface instead of in a line.
            FrostedPanel(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HeroStat(
                        label = "Gas & food",
                        value = Money.format(plan?.allowanceCents ?: 0L),
                        swatch = hero.accent,
                        hero = hero,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        Modifier
                            .width(1.dp)
                            .height(32.dp)
                            .background(hero.content.copy(alpha = 0.14f)),
                    )
                    Spacer(Modifier.width(14.dp))
                    HeroStat(
                        label = "Bills & goals",
                        value = Money.format((plan?.dueCents ?: 0L) + (plan?.goalCents ?: 0L)),
                        swatch = hero.accentAlt,
                        hero = hero,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (total > 0L && pendingCents > 0L) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "${Money.format(pendingCents)} is still pending and cannot cover " +
                        "${if (lookingAhead) focusLabel else "tonight"} until the payout lands",
                    style = MaterialTheme.typography.bodySmall,
                    color = hero.muted,
                )
            }

            if (night.laterCents > 0L) {
                Spacer(Modifier.height(10.dp))
                val count = night.laterItemCount
                val one = count == 1
                val windowEnd = night.windowEnd ?: target.windowEnd
                Text(
                    text = "$count bill${if (one) "" else "s"} worth ${Money.format(night.laterCents)} " +
                        "${if (one) "is" else "are"} due after ${Dates.short(windowEnd)} and " +
                        "${if (one) "joins" else "join"} the nightly number a week out.",
                    style = MaterialTheme.typography.bodySmall,
                    color = hero.muted,
                )
            }

            // The same rolling seven nights the plan lists, so a pay week that ends tonight cannot
            // hide the six nights and the bill waiting in them.
            val week = target.nextSeven
            if (week.nightsLeft > 0 && week.targetCents > 0L) {
                Spacer(Modifier.height(16.dp))
                HorizontalDivider(color = hero.content.copy(alpha = 0.12f))
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f)) {
                        Text("Next seven nights", style = MaterialTheme.typography.labelSmall, color = hero.muted)
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = "${week.nightsLeft} night${if (week.nightsLeft == 1) "" else "s"} left",
                            style = MaterialTheme.typography.bodyMedium,
                            color = hero.content,
                        )
                        Text(
                            text = "to ${Dates.short(week.end)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = hero.muted,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "${Money.format(week.targetCents)} to make",
                            style = MaterialTheme.typography.bodyMedium,
                            color = hero.content,
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = "≈ ${Money.format(week.targetCents / week.nightsLeft)} a night",
                            style = MaterialTheme.typography.bodySmall,
                            color = hero.accent,
                        )
                    }
                }
            }
        }
    }
}

/**
 * The nights after tonight, one at a time.
 *
 * The hero follows tonight until it is covered, then shows the next target. This card answers what
 * the remaining nights ask for. Every figure here is a plan the engine
 * already worked out, with the money on hand spent against the earliest night first, so a night
 * further out shows what it needs once the nights in front of it are made.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NightAheadCard(target: TargetResult, today: LocalDate) {
    val days = target.week
    if (days.isEmpty()) return
    // Open on the first night that actually asks for something: a planned-off today should not be
    // the first thing the card shows.
    val firstNight = days.indexOfFirst { it.isNight && it.totalCents > 0L }.coerceAtLeast(0)
    var selected by rememberSaveable { mutableStateOf(firstNight) }
    val index = selected.coerceIn(0, days.lastIndex)
    val plan = days[index]
    val needed = plan.shortfallCents

    ExpandablePanel(
        title = "Night by night",
        summary = "What each night still needs with the money you have now",
        initiallyExpanded = true,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilledIconButton(
                onClick = { selected = index - 1 },
                enabled = index > 0,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = "Previous night",
                )
            }
            Column(
                modifier = Modifier.weight(1f).padding(horizontal = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = nightAheadLabel(plan.date, today),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                when {
                    // A date is only off when the schedule says so. A working night that happens to
                    // have nothing due still reads as a night, so a rest day is never inferred from
                    // a zero.
                    !plan.isNight -> Text(
                        text = when {
                            plan.isOff -> "Planned off"
                            plan.isSkipped -> "Skipped"
                            else -> "Off night"
                        },
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    plan.totalCents <= 0L -> Text(
                        text = "Nothing due",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    needed <= 0L -> Text(
                        text = "Covered",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    else -> {
                        MoneyFigure(
                            cents = needed,
                            color = MaterialTheme.colorScheme.onSurface,
                            dollarsStyle = MaterialTheme.typography.headlineMedium,
                            centsStyle = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = "still to make",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            FilledIconButton(
                onClick = { selected = index + 1 },
                enabled = index < days.lastIndex,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "Next night",
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = nightAheadDetail(plan),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            days.forEachIndexed { dayIndex, day ->
                DayAmountCell(
                    plan = day,
                    today = today,
                    isSelected = dayIndex == index,
                    onClick = { selected = dayIndex },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = "Bills are split over the nights before they are due, and the money you have " +
                "now counts against the earliest night first. A date reads off only when Plan → " +
                "Driving days has it switched off.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** "Tonight", then "Tomorrow", then the date, each with the day it falls on. */
private fun nightAheadLabel(date: LocalDate, today: LocalDate): String = when {
    date == today -> "Tonight · ${Dates.short(date)}"
    date == today.plusDays(1) -> "Tomorrow · ${Dates.short(date)}"
    else -> Dates.short(date)
}

/** What the selected night asks for, and how much of it the balances already cover. */
private fun nightAheadDetail(plan: NightPlan): String = when {
    plan.isOff -> "Planned off — nothing is due."
    plan.isSkipped -> "Skipped — nothing is due."
    plan.totalCents <= 0L ->
        if (plan.isNight) "No bills or allowance land on this night."
        else "A night off — nothing is due."
    plan.shortfallCents <= 0L ->
        "${Money.format(plan.totalCents)} target, covered by the money you already have."
    else -> "${Money.format(plan.totalCents)} target · " +
        "${Money.format(plan.coveredCents)} covered by the money you have"
}

/**
 * One day of the strip: the weekday, the date and what that night still needs. A night off shows a
 * dash rather than a zero, so an empty square never reads as "make nothing".
 */
@Composable
private fun DayAmountCell(
    plan: NightPlan,
    today: LocalDate,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = MaterialTheme.shapes.small
    // Only the schedule can switch a date off. A working night with no bills and a zero allowance
    // still says $0 rather than a dash: the dash used to make a scheduled Sunday look taken off.
    val amount = when {
        !plan.isNight -> "off"
        plan.totalCents <= 0L -> "\$0"
        plan.shortfallCents <= 0L -> "covered"
        else -> compactCellMoney(plan.shortfallCents)
    }
    Column(
        modifier = modifier
            .clip(shape)
            .background(
                if (isSelected) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f),
            )
            .then(
                if (plan.date == today && !isSelected) {
                    Modifier.border(1.dp, MaterialTheme.colorScheme.primary, shape)
                } else {
                    Modifier
                },
            )
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { selected = isSelected }
            .padding(vertical = 8.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = if (plan.date == today) "Today" else Dates.weekdayInitial(plan.date.dayOfWeek),
            style = MaterialTheme.typography.labelSmall,
            color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer
            else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Text(
            text = "${plan.date.dayOfMonth}",
            style = MaterialTheme.typography.titleMedium,
            color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer
            else MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = amount,
            style = MaterialTheme.typography.labelSmall,
            color = when {
                amount == "covered" -> MaterialTheme.colorScheme.primary
                amount == "off" -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                isSelected -> MaterialTheme.colorScheme.onPrimaryContainer
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            overflow = TextOverflow.Clip,
        )
    }
}

/**
 * A strip cell is a fifth of the width of a panel, so cents would push it out. Under $100 the cents
 * still fit; above that the dollars are enough to compare nights at a glance.
 */
private fun compactCellMoney(cents: Long): String = when {
    cents >= 100_000L -> Money.compact(cents)
    cents >= 10_000L -> "$${cents / 100L}"
    else -> Money.compact(cents)
}

/**
 * The two colour fields the ink sits on: a marigold bloom in the top corner that brightens as the
 * night fills up, and a teal one under the bills. Both are drawn as soft radial washes and then
 * diffused with the platform's progressive blur, so there is no visible edge to either of them —
 * the card is lit, not decorated.
 */
@Composable
private fun HeroAurora(hero: HeroColors, share: Float) {
    Box(Modifier.fillMaxSize()) {
        val bloom = 0.20f + 0.16f * share
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .offset(x = 64.dp, y = (-84).dp)
                .size(232.dp)
                .background(
                    Brush.radialGradient(
                        colors = listOf(hero.accent.copy(alpha = bloom), Color.Transparent),
                    ),
                )
                .frosted(radius = 44.dp),
        )
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .offset(x = (-88).dp, y = 84.dp)
                .size(224.dp)
                .background(
                    Brush.radialGradient(
                        colors = listOf(hero.accentAlt.copy(alpha = 0.30f), Color.Transparent),
                    ),
                )
                .frosted(radius = 38.dp),
        )
    }
}

/**
 * The dial: the share of the night the accounts already cover, filled clockwise from twelve. It is
 * the same measurement as the coverage track, drawn where the label can carry it — a gauge beside
 * the night's name instead of another percentage in a sentence. The sweep is a marigold gradient
 * with a soft glow under it, so the filled arc reads as lit glass at arm's length.
 */
@Composable
private fun CoverDial(share: Float, hero: HeroColors, modifier: Modifier = Modifier) {
    val filled by animateFloatAsState(
        targetValue = share.coerceIn(0f, 1f),
        animationSpec = MaterialTheme.motionScheme.slowSpatialSpec(),
        label = "coverDial",
    )
    val percent = (filled * 100f).roundToInt()
    Canvas(
        modifier = modifier.semantics {
            contentDescription = "$percent% of tonight's target is covered"
        },
    ) {
        val stroke = size.minDimension * 0.13f
        val inset = stroke / 2f + stroke * 0.25f
        val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
        val topLeft = Offset(inset, inset)
        drawArc(
            color = hero.content.copy(alpha = 0.13f),
            startAngle = -90f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
        if (filled > 0f) {
            drawArc(
                color = hero.accent.copy(alpha = 0.28f),
                startAngle = -90f,
                sweepAngle = 360f * filled,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke * 2.4f, cap = StrokeCap.Round),
            )
            drawArc(
                brush = Brush.sweepGradient(
                    listOf(hero.accentSoft, hero.accent, hero.accentSoft),
                ),
                startAngle = -90f,
                sweepAngle = 360f * filled,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
        }
    }
}

/**
 * The coverage track under the figure: the part of the night already paid for, in the accent's own
 * gradient, over a track that is the card's own colour at low alpha. It fills with the theme's
 * spatial motion rather than jumping when the accounts change.
 */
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
private fun HeroStat(
    label: String,
    value: String,
    swatch: Color,
    hero: HeroColors,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        // Each half of the target keeps the colour it is drawn with everywhere else on the card, so
        // the strip is read by colour before the label is read at all.
        Box(
            Modifier
                .width(4.dp)
                .height(28.dp)
                .clip(CircleShape)
                .background(swatch),
        )
        Spacer(Modifier.width(10.dp))
        Column {
            Text(label, style = MaterialTheme.typography.labelSmall, color = hero.muted)
            Spacer(Modifier.height(3.dp))
            Text(value, style = MaterialTheme.typography.titleMedium, color = hero.content)
        }
    }
}

@Composable
private fun PaceCard(
    pace: NightPace,
    startHour: Int,
    startMinuteOfDay: Int,
    loggedCents: Long,
) {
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
            GaugeBar(pace.progress, label = "Tonight's pace")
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
            if (pace.canProject) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "At your measured ${Money.format(pace.measuredPerHourCents)}/hr the rest of " +
                        "the shift lands at ${Money.format(pace.projectedFinishCents)}" +
                        if (pace.shortfallCents > 0L) {
                            " · ${Money.format(pace.shortfallCents)} short"
                        } else {
                            " · on or over tonight's number"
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
                OutlinedButton(onClick = onCheck, modifier = Modifier.weight(1f)) { Text("Check now") }
                if (nudge.pendingCents > 0L) {
                    Button(onClick = onManagePayouts, modifier = Modifier.weight(1f)) {
                        Text("Review payouts", maxLines = 1)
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
                Button(onClick = onLog, modifier = Modifier.weight(1f)) { Text("Log it") }
                OutlinedButton(onClick = onSkip, modifier = Modifier.weight(1f)) { Text("Didn't drive") }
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
                    Text("Reserve money toward this")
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
                            val split = Account.GIGS.mapNotNull { platform ->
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
                                append(" · tolls ${Money.format(shift.otherCents)}")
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
    Dates.nightDate(state.settings.nightCutoffHour)

/**
 * The night a running clock belongs to: the calendar day the timer was started. A shift begun at 6pm
 * and ended at 2am is last night's, not the one the cut-off has already rolled over to.
 */
fun timerStartDate(state: AppState): LocalDate? = state.activeShiftStartedAt?.let { millis ->
    java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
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
    onEndShift: () -> Unit,
) {
    val started = state.activeShiftStartedAt
    val onBreak = state.activeBreakStartedAt
    val taps = rememberTaps()
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(started, onBreak) {
        while (started != null) {
            // A running break needs a visible tick; the working clock only has to stay honest.
            delay(if (onBreak != null) 1_000 else 30_000)
            now = System.currentTimeMillis()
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
                // The length is chosen here because it is the timer's, not a setting the night has to
                // live up to: a six-hour night must not be divided as if twelve hours were left.
                var choosing by remember { mutableStateOf(false) }
                Button(
                    onClick = { choosing = true },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Start shift") }
                if (choosing) {
                    StartShiftDialog(
                        plannedMinutes = state.settings.shiftMinutes,
                        onDismiss = { choosing = false },
                        onStart = { minutes ->
                            taps.on()
                            actions.startShift(minutes)
                            onMessage("Shift timer started · ${minutes / 60}h")
                        },
                    )
                }
            } else {
                val minutes = ShiftClock.workingMinutes(state, now)
                val bankedBreak = state.activeBreakMillis + ShiftClock.breakMillis(state, now)
                val tonight = state.shifts.filter {
                    it.date == Dates.key(Dates.nightDate(state.settings.nightCutoffHour))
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
                    ) { Text("End shift") }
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
