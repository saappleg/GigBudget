package com.steven.nightlybudget.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.Coach
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.GigBlock
import com.steven.nightlybudget.domain.LiveOfferFloor
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.Offer
import com.steven.nightlybudget.domain.Policy
import com.steven.nightlybudget.domain.QuickLog
import com.steven.nightlybudget.domain.ShiftClock
import com.steven.nightlybudget.domain.ShiftSchedule
import com.steven.nightlybudget.domain.TargetResult
import com.steven.nightlybudget.domain.Tonight
import com.steven.nightlybudget.domain.TonightNumber
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale
import java.util.UUID
import androidx.compose.ui.res.stringResource
import com.steven.nightlybudget.R

/**
 * The phone in its cradle: one screen, no tabs, no app bar, and the display not turning off. Every
 * figure is the same one the hero and the shade print, and the two things a driver does mid-shift —
 * add a fare, add a tip — are reachable without scrolling.
 *
 * Landscape gets two columns, portrait one, so the same screen works whichever way the mount holds
 * the phone. The pad itself is three folding panels rather than one long column: only one of them is
 * being used at a time, so the other two wait behind their headers instead of pushing the open one
 * off the screen.
 */
@Composable
fun MountedScreen(
    state: AppState,
    target: TargetResult,
    actions: AppActions,
    onMessage: (String) -> Unit,
    onExit: () -> Unit,
    onOpenShift: (CloseOutDraft) -> Unit,
    onLogShift: () -> Unit = {},
    /** Set by the shade's Uber or Lyft button, so the pad opens on the platform that was tapped. */
    initialFarePlatform: Account? = null,
    modifier: Modifier = Modifier,
) {
    // The point of this screen is being readable at a glance while driving, so it stays lit.
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    BackHandler(onBack = onExit)

    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    // Stopping the clock is the moment the night's numbers exist, so the close-out opens here
    // instead of waiting for the driver to remember it later.
    var closingOut by remember { mutableStateOf(false) }
    LaunchedEffect(state.activeShiftStartedAt, state.activeBreakStartedAt, state.activeShiftEndAtMillis) {
        while (state.activeShiftStartedAt != null) {
            val current = System.currentTimeMillis()
            now = current
            if (state.activeShiftEndAtMillis > 0L && current >= state.activeShiftEndAtMillis) {
                actions.stopShift()
                closingOut = true
                break
            }
            delay(1_000)
        }
    }
    LaunchedEffect(state.pendingShiftCloseOut) {
        if (state.pendingShiftCloseOut) closingOut = true
    }
    // The rate is for the time left, so it is re-read every minute the clock runs rather than only
    // when the document changes.
    val night = remember(state, target, now / 60_000) {
        Tonight.of(state, target.today, now = now)
    }
    // Tonight's target spread over the working time left, read as an hourly offer floor while
    // the clock runs. Null once the clock stops or the target is covered; the offer panel says
    // which of those it is, so no figure is ever left unexplained.
    val liveFloor = remember(state, night, now / 60_000) {
        LiveOfferFloor.read(state, night.remainingCents, now)
    }
    val liveFloorStartNote = stringResource(R.string.ui_mountedscreen_live_floor_start)
    val liveFloorCoveredNote = stringResource(R.string.ui_mountedscreen_live_floor_covered)
    val liveFloorNoTimeNote = stringResource(R.string.ui_mountedscreen_live_floor_no_time)
    val liveFloorNote = remember(
        state,
        night,
        liveFloor,
        liveFloorStartNote,
        liveFloorCoveredNote,
        liveFloorNoTimeNote,
    ) {
        when {
            liveFloor != null -> null
            state.activeShiftStartedAt == null -> liveFloorStartNote
            night.remainingCents <= 0L -> liveFloorCoveredNote
            else -> liveFloorNoTimeNote
        }
    }
    val budgetNightLoggedOneTemplate =
        stringResource(R.string.ui_mountedscreen_budget_night_logged_one)
    val budgetNightsLoggedManyTemplate =
        stringResource(R.string.ui_mountedscreen_budget_nights_logged_many)

    Surface(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing),
        color = MaterialTheme.colorScheme.background,
    ) {
        BoxWithConstraints {
            val wide = maxWidth > 620.dp
            // The floor the coach recommends is put in front of the driver while the numbers are
            // still being typed, which is the only moment it can change a decision.
            val offerPolicy = Policy(
                minPerMileCents = state.settings.minPerMileCents,
                minPerHourCents = state.settings.minPerHourCents,
                maxPickupMinutes = state.settings.maxPickupMinutes,
            )
            val figures: @Composable (Modifier) -> Unit = { blockModifier ->
                FigureBlock(
                    night = night,
                    state = state,
                    now = now,
                    actions = actions,
                    onMessage = onMessage,
                    onExit = onExit,
                    onOpenShift = onLogShift,
                    onEndShift = {
                        actions.stopShift()
                        closingOut = true
                    },
                    modifier = blockModifier,
                )
            }
            val pad: @Composable (Modifier) -> Unit = { blockModifier ->
                Column(
                    modifier = blockModifier,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    FareBlock(
                        today = target.today,
                        platforms = state.platforms(),
                        actions = actions,
                        onMessage = onMessage,
                        initialPlatform = initialFarePlatform,
                    )
                    OfferBlock(
                        today = target.today,
                        platforms = state.platforms(),
                        policy = offerPolicy,
                        liveFloor = liveFloor,
                        liveFloorNote = liveFloorNote,
                        actions = actions,
                        onMessage = onMessage,
                    )
                    if (state.platforms().any { GigBlock.supports(it) }) {
                        DeliveryBlockCard(
                            state = state,
                            today = target.today,
                            actions = actions,
                            onMessage = onMessage,
                        )
                    }
                    CostsBlock(
                        today = target.today,
                        state = state,
                        actions = actions,
                        onMessage = onMessage,
                    )
                }
            }
            // safeDrawing on the Surface already includes the keyboard inset, so the scroll
            // column can reach the offer fields with the keyboard open.
            val body = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .verticalScroll(rememberScrollState())
            if (wide) {
                Row(
                    modifier = body,
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) { figures(Modifier.fillMaxWidth()) }
                    Column(Modifier.weight(1f)) { pad(Modifier.fillMaxWidth()) }
                }
            } else {
                Column(modifier = body, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    figures(Modifier.fillMaxWidth())
                    pad(Modifier.fillMaxWidth())
                }
            }
        }
    }

    if (closingOut) {
        CloseOutDialog(
            state = state,
            onDismiss = { closingOut = false },
            onSubmit = { shifts ->
                if (!actions.saveAction { actions.logShifts(shifts) }) return@CloseOutDialog
                closingOut = false
                onMessage(
                    String.format(
                        Locale.getDefault(),
                        if (shifts.size == 1) budgetNightLoggedOneTemplate
                        else budgetNightsLoggedManyTemplate,
                        shifts.size,
                        Money.format(shifts.sumOf { it.earningsCents }),
                    ),
                )
            },
            onOpenFull = { draft ->
                closingOut = false
                onOpenShift(draft)
            },
        )
    }
}

@Composable
private fun FigureBlock(
    night: TonightNumber,
    state: AppState,
    now: Long,
    actions: AppActions,
    onMessage: (String) -> Unit,
    onExit: () -> Unit,
    onOpenShift: () -> Unit,
    onEndShift: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var choosingShift by remember { mutableStateOf(false) }
    val taps = rememberTaps()
    val timerStartedEndsTemplate =
        stringResource(R.string.ui_mountedscreen_timer_started_ends)
    val timerStartedTemplate = stringResource(R.string.ui_mountedscreen_timer_started)
    val breakStartedLabel = stringResource(R.string.ui_mountedscreen_break_started)
    val backOnRoadLabel = stringResource(R.string.ui_mountedscreen_back_on_road)
    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(
                        R.string.ui_mountedscreen_budget_night,
                        Dates.short(night.date),
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(
                        R.string.ui_mountedscreen_ends,
                        budgetNightEndLabel(state.settings, night.date),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedButton(onClick = onExit) { Text(stringResource(R.string.ui_mountedscreen_back_to_tonight)) }
        }
        Spacer(Modifier.height(6.dp))
        MoneyFigure(
            cents = night.remainingCents,
            color = MaterialTheme.colorScheme.primary,
            dollarsStyle = MaterialTheme.typography.displayLarge,
            centsStyle = MaterialTheme.typography.headlineMedium,
        )
        Text(
            text = when {
                night.targetCents <= 0L ->
                    stringResource(R.string.ui_mountedscreen_nothing_due)
                night.remainingCents <= 0L -> stringResource(
                    R.string.ui_mountedscreen_covered_target,
                    Money.format(night.targetCents),
                )
                !night.running -> stringResource(
                    R.string.ui_mountedscreen_per_hour_shift,
                    Money.format(night.perHourCents),
                )
                night.leftMinutes <= 0 -> stringResource(
                    R.string.ui_mountedscreen_past_planned,
                    night.hoursLabel,
                )
                else -> stringResource(
                    R.string.ui_mountedscreen_per_hour_left,
                    Money.format(night.perHourCents),
                    night.leftLabel,
                )
            },
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Column {
                Text(
                    stringResource(R.string.ui_mountedscreen_logged),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(Money.format(night.earnedCents), style = MaterialTheme.typography.headlineSmall)
            }
            Column {
                Text(
                    stringResource(R.string.ui_mountedscreen_on_clock),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = if (state.activeShiftStartedAt == null) {
                        stringResource(R.string.ui_mountedscreen_not_running)
                    } else {
                        ShiftClock.short(ShiftClock.workingMinutes(state, now))
                    },
                    style = MaterialTheme.typography.headlineSmall,
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        if (state.activeShiftStartedAt == null) {
            if (state.pendingShiftCloseOut) {
                OutlinedButton(onClick = onEndShift, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.ui_mountedscreen_finish_previous_shift))
                }
            } else {
                Button(
                    onClick = { choosingShift = true },
                    enabled = state.settings.shiftMinutesFor(night.date) in 60..720,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.ui_dialogs_start_shift)) }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = {
                        if (state.activeBreakStartedAt == null) {
                            taps.off()
                            actions.startBreak()
                            onMessage(breakStartedLabel)
                        } else {
                            taps.on()
                            actions.endBreak()
                            onMessage(backOnRoadLabel)
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        if (state.activeBreakStartedAt == null) {
                            stringResource(R.string.ui_mountedscreen_break)
                        } else {
                            stringResource(R.string.ui_mountedscreen_resume)
                        },
                    )
                }
                OutlinedButton(
                    onClick = onEndShift,
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.ui_mountedscreen_end_shift)) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Button(onClick = onOpenShift, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.ui_mountedscreen_log_the_night)) }
    }
    if (choosingShift) {
        val scheduledEndAtMillis = ShiftSchedule.nextEndAtMillis(now, state.settings)
        StartShiftDialog(
            plannedMinutes = state.settings.shiftMinutesFor(night.date),
            scheduledEndAtMillis = scheduledEndAtMillis,
            onDismiss = { choosingShift = false },
            onStart = { minutes ->
                taps.on()
                actions.startShift(minutes)
                onMessage(
                    if (minutes == null) {
                        String.format(
                            Locale.getDefault(),
                            timerStartedEndsTemplate,
                            settingsDateTime(scheduledEndAtMillis),
                        )
                    } else {
                        String.format(
                            Locale.getDefault(),
                            timerStartedTemplate,
                            Coach.shiftHoursLabel(minutes),
                        )
                    },
                )
                choosingShift = false
            },
        )
    }
}

/**
 * The offer pad. An offer is three numbers the driver already knows at the moment it appears, and
 * the coach's floor is only as good as the offers it has seen. Typing them here — instead of
 * screenshotting the phone — is what turns the floor from a rule of thumb into the driver's own
 * numbers.
 *
 * It folds away by default: an offer is logged a few times a night, while a fare is logged at every
 * drop-off.
 */
@Composable
private fun OfferBlock(
    today: LocalDate,
    platforms: List<Account>,
    policy: Policy,
    /** Tonight's live floor while the clock runs; null when there is nothing to divide. */
    liveFloor: LiveOfferFloor?,
    /** Why there is no live floor, for the one line shown in its place. */
    liveFloorNote: String?,
    actions: AppActions,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var payout by remember { mutableStateOf("") }
    var milesText by remember { mutableStateOf("") }
    var minutesText by remember { mutableStateOf("") }
    var pickupText by remember { mutableStateOf("") }
    var platform by remember(platforms) {
        mutableStateOf(platforms.firstOrNull() ?: Account.UBER)
    }
    val cents = QuickLog.parseCents(payout)
    val miles = Coach.parseMilesToTenths(milesText)
    val minutes = minutesText.trim().toIntOrNull()?.takeIf { it in 1..600 }
    val minutesInvalid = minutesText.isNotBlank() && minutes == null
    // The pickup leg sits inside the offer's minutes and is the one figure the coach's cap is about,
    // so it is asked for here rather than assumed to be nothing.
    // Zero is a real answer (curbside pickup), so the pickup range starts at zero.
    val pickupParsed = pickupText.trim().toIntOrNull()?.takeIf { it in 0..600 }
    val pickupInvalid = pickupText.isNotBlank() && pickupParsed == null
    val pickup = pickupParsed ?: 0
    val pickupTooLong = minutes != null && pickup > minutes
    val valid = cents != null && miles != null && minutes != null && !pickupInvalid && !pickupTooLong
    val preview = if (cents != null && miles != null && minutes != null && !pickupInvalid && !pickupTooLong) {
        Offer(
            id = "preview",
            date = Dates.key(today),
            platform = platform,
            payoutCents = cents,
            milesTenths = miles,
            minutes = minutes,
            pickupMinutes = pickup,
        )
    } else {
        null
    }
    val clears = preview?.let { policy.accepts(it) }
    val acceptedLabel = stringResource(R.string.ui_dialogs_accepted)
    val declinedLabel = stringResource(R.string.ui_dialogs_declined)
    val offerLoggedTemplate = stringResource(R.string.ui_mountedscreen_offer_logged)
    val pickupSuffixTemplate = stringResource(R.string.ui_mountedscreen_offer_pickup_suffix)

    fun log(accepted: Boolean) {
        val payoutCents = cents ?: return
        val tenths = miles ?: return
        val span = minutes ?: return
        if (!actions.saveAction { actions.logOffer(
            Offer(
                id = UUID.randomUUID().toString(),
                date = Dates.key(today),
                platform = platform,
                payoutCents = payoutCents,
                milesTenths = tenths,
                minutes = span,
                pickupMinutes = pickup,
                accepted = accepted,
            ),
        ) }) return
        val logged = String.format(
            Locale.getDefault(),
            offerLoggedTemplate,
            if (accepted) acceptedLabel else declinedLabel,
            Money.format(payoutCents),
            Coach.tenthsToMiles(tenths),
            span,
        )
        val pickupSuffix = if (pickup > 0) {
            " " + String.format(Locale.getDefault(), pickupSuffixTemplate, pickup)
        } else {
            ""
        }
        onMessage(logged + pickupSuffix)
        payout = ""
        milesText = ""
        minutesText = ""
        pickupText = ""
    }

    ExpandablePanel(
        title = stringResource(R.string.ui_coachscreen_log_an_offer),
        // While the clock runs the header carries the live floor, so the figure is readable with
        // the panel shut; otherwise it keeps describing what is behind the header.
        summary = liveFloor?.label
            ?: stringResource(R.string.ui_mountedscreen_offer_summary),
        modifier = modifier,
    ) {
        if (liveFloor != null) {
            LiveFloorBar(floor = liveFloor, policy = policy)
            Spacer(Modifier.height(10.dp))
        } else if (liveFloorNote != null) {
            Text(
                text = liveFloorNote,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
        }
        PlatformDropdown(
            selected = platform,
            onSelect = { platform = it },
            platforms = platforms,
            enabled = platforms.isNotEmpty(),
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BudgetField(
                value = payout,
                onValueChange = { payout = it },
                label = { Text(stringResource(R.string.ui_coachscreen_payout)) },
                placeholder = { Text(stringResource(R.string.ui_mountedscreen_12_40)) },
                singleLine = true,
                isError = payout.isNotBlank() && cents == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.weight(1f),
            )
            BudgetField(
                value = milesText,
                onValueChange = { milesText = it },
                label = { Text(stringResource(R.string.ui_coachscreen_miles)) },
                placeholder = { Text(stringResource(R.string.ui_mountedscreen_7_4)) },
                singleLine = true,
                isError = milesText.isNotBlank() && miles == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BudgetField(
                value = minutesText,
                onValueChange = { minutesText = it.filter { char -> char.isDigit() } },
                label = { Text(stringResource(R.string.ui_mountedscreen_min)) },
                placeholder = { Text(stringResource(R.string.ui_mountedscreen_18)) },
                singleLine = true,
                isError = minutesInvalid,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.weight(1f),
            )
            BudgetField(
                value = pickupText,
                onValueChange = { pickupText = it.filter { char -> char.isDigit() } },
                label = { Text(stringResource(R.string.ui_coachscreen_pickup_min)) },
                placeholder = { Text(stringResource(R.string.ui_mountedscreen_5)) },
                singleLine = true,
                isError = pickupInvalid || pickupTooLong,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(6.dp))
        val offerTimeInvalid = minutesInvalid || pickupInvalid || pickupTooLong
        Text(
            when {
                minutesInvalid -> stringResource(R.string.ui_mountedscreen_minutes_invalid)
                pickupInvalid -> stringResource(R.string.ui_mountedscreen_pickup_invalid)
                pickupTooLong -> stringResource(R.string.ui_mountedscreen_pickup_too_long)
                else -> stringResource(
                    R.string.ui_mountedscreen_pickup_hint,
                    policy.maxPickupMinutes,
                )
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (offerTimeInvalid) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (preview != null && clears != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(
                    R.string.ui_mountedscreen_floor_preview,
                    Money.format(preview.perMileCents),
                    Money.format(preview.perHourCents),
                    if (clears) stringResource(R.string.ui_mountedscreen_clears_floor)
                    else stringResource(R.string.ui_mountedscreen_under_floor),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = if (clears) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.error,
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                enabled = valid && platforms.isNotEmpty(),
                onClick = { log(true) },
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.ui_dialogs_accepted)) }
            OutlinedButton(
                enabled = valid && platforms.isNotEmpty(),
                onClick = { log(false) },
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.ui_dialogs_declined)) }
        }
        if (platforms.isEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.ui_mountedscreen_no_gig_app),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

/**
 * The live offer floor as a compact readout inside the offer panel: tonight's remaining target
 * over the working time left, set beside the saved offer limits. It states the arithmetic
 * (remaining ÷ hours left) and whether that sits above or below the driver's own per-hour floor;
 * it is a figure about the target, not advice about driving.
 */
@Composable
private fun LiveFloorBar(
    floor: LiveOfferFloor,
    policy: Policy,
    modifier: Modifier = Modifier,
) {
    val relation = floor.atOrAboveSavedFloor
    val below = relation == false
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Text(
                text = floor.label,
                style = MaterialTheme.typography.bodyMedium,
                color = when {
                    below -> MaterialTheme.colorScheme.error
                    relation == true -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurface
                },
            )
            floor.savedFloorLabel?.let { note ->
                Spacer(Modifier.height(2.dp))
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (below) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(
                        R.string.ui_mountedscreen_saved_limits,
                        Money.format(policy.minPerMileCents),
                        Money.format(policy.minPerHourCents),
                        policy.maxPickupMinutes,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * Fill-ups and the night's other costs, kept folded behind one header so the pad stays about
 * fares. Both actions open the same Money tab dialogs, so a fill-up logged at the pump follows
 * the same account and same-night gas rules as one logged anywhere else, and the pump receipt is
 * never charged a second time.
 */
@Composable
private fun CostsBlock(
    today: LocalDate,
    state: AppState,
    actions: AppActions,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var loggingFillUp by remember { mutableStateOf(false) }
    var loggingSpend by remember { mutableStateOf(false) }
    val fillUpSavedTemplate = stringResource(R.string.ui_mountedscreen_fillup_saved)
    val fillUpNotSavedLabel = stringResource(R.string.ui_mountedscreen_fillup_not_saved)
    val costLineTemplate = stringResource(R.string.ui_mountedscreen_cost_line)
    val costNotSavedLabel = stringResource(R.string.ui_mountedscreen_cost_not_saved)

    ExpandablePanel(
        title = stringResource(R.string.ui_mountedscreen_fillup_cost_title),
        summary = stringResource(R.string.ui_mountedscreen_fillup_cost_summary),
        modifier = modifier,
    ) {
        Text(
            stringResource(R.string.ui_mountedscreen_fillup_cost_detail),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { loggingFillUp = true },
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.ui_mountedscreen_fill_up)) }
            OutlinedButton(
                onClick = { loggingSpend = true },
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.ui_mountedscreen_log_a_cost)) }
        }
    }

    if (loggingFillUp) {
        FillUpDialog(
            // The budget night, the same date the screen is showing, so a 1 a.m. fill-up lands
            // on the night it was bought on.
            defaultDate = today,
            state = state,
            onDismiss = { loggingFillUp = false },
            onSubmit = { fillUp ->
                val move = actions.logFillUp(fillUp)
                if (move != null) loggingFillUp = false
                onMessage(
                    if (move != null) {
                        String.format(
                            Locale.getDefault(),
                            fillUpSavedTemplate,
                            Money.format(fillUp.costCents),
                            fillUp.account.label,
                        )
                    } else {
                        fillUpNotSavedLabel
                    },
                )
            },
        )
    }

    if (loggingSpend) {
        SpendDialog(
            state = state,
            onDismiss = { loggingSpend = false },
            onSubmit = { what, cents, account ->
                val move = actions.logSpend(what, cents, account)
                onMessage(
                    if (move != null) {
                        String.format(
                            Locale.getDefault(),
                            costLineTemplate,
                            Money.format(cents),
                            what,
                            account.label,
                        )
                    } else {
                        costNotSavedLabel
                    },
                )
                move != null
            },
        )
    }
}

@Composable
private fun DeliveryBlockCard(
    state: AppState,
    today: LocalDate,
    actions: AppActions,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val platforms = remember(state.settings.enabledPlatforms, state.settings.customAccounts) {
        state.platforms().filter { GigBlock.supports(it) }
    }
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<GigBlock?>(null) }
    val blocks = remember(state.blocks, platforms) {
        state.blocks.filter { it.platform in platforms }.take(4)
    }
    val blockLoggedTemplate = stringResource(R.string.ui_mountedscreen_block_logged)
    val blockUpdatedLabel = stringResource(R.string.ui_mountedscreen_block_updated)
    val blockRemovedLabel = stringResource(R.string.ui_mountedscreen_block_removed)

    ExpandablePanel(
        title = stringResource(R.string.ui_mountedscreen_delivery_blocks),
        summary = if (blocks.isEmpty()) {
            stringResource(R.string.ui_mountedscreen_blocks_none)
        } else {
            stringResource(R.string.ui_mountedscreen_blocks_count, blocks.size)
        },
        modifier = modifier,
    ) {
        blocks.forEachIndexed { index, block ->
            if (index > 0) {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "${block.platform.label} · ${Dates.short(block.day ?: today)}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    val offerPrefix = if (block.originalOfferCents > 0L) {
                        stringResource(
                            R.string.ui_mountedscreen_block_offer,
                            Money.format(block.originalOfferCents),
                        ) + " "
                    } else {
                        ""
                    }
                    Text(
                        offerPrefix + stringResource(
                            R.string.ui_mountedscreen_block_quoted,
                            Money.format(block.payoutCents),
                            block.estimatedMinutes,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (block.completed) {
                        val gap = block.gapPerHourCents
                        val gapText = when {
                            gap == 0L -> stringResource(R.string.ui_mountedscreen_block_matches_quote)
                            gap < 0L -> stringResource(
                                R.string.ui_mountedscreen_block_below_quote,
                                Money.format(-gap),
                            )
                            else -> stringResource(
                                R.string.ui_mountedscreen_block_above_quote,
                                Money.format(gap),
                            )
                        }
                        Text(
                            stringResource(
                                R.string.ui_mountedscreen_block_actual,
                                block.actualMinutes,
                                Money.format(block.actualPerHourCents),
                            ) + " " + gapText,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (gap < 0L) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.primary,
                        )
                    } else {
                        Text(
                            stringResource(R.string.ui_mountedscreen_block_add_actual),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                }
                TextButton(onClick = { editing = block }) {
                    Text(
                        if (block.completed) stringResource(R.string.ui_balancesscreen_edit)
                        else stringResource(R.string.ui_mountedscreen_add_time),
                    )
                }
            }
        }
        if (blocks.isNotEmpty()) Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = { adding = true },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.ui_mountedscreen_log_a_spark_or_flex)) }
    }

    if (adding || editing != null) {
        val current = editing
        BlockDialog(
            initial = current,
            date = today,
            platforms = platforms,
            onDismiss = {
                adding = false
                editing = null
            },
            onSubmit = { block ->
                if (current == null) {
                    actions.logBlock(block)
                    onMessage(
                        String.format(
                            Locale.getDefault(),
                            blockLoggedTemplate,
                            Money.format(block.payoutCents),
                        ),
                    )
                } else {
                    actions.updateBlock(block)
                    onMessage(blockUpdatedLabel)
                }
                adding = false
                editing = null
            },
            onDelete = current?.let { block ->
                {
                    actions.deleteBlock(block.id)
                    onMessage(blockRemovedLabel)
                    adding = false
                    editing = null
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FareBlock(
    today: LocalDate,
    platforms: List<Account>,
    actions: AppActions,
    onMessage: (String) -> Unit,
    initialPlatform: Account? = null,
    modifier: Modifier = Modifier,
) {
    var amount by remember { mutableStateOf("") }
    var platform by remember(platforms) {
        mutableStateOf(
            initialPlatform?.takeIf { it in platforms }
                ?: platforms.firstOrNull()
                ?: Account.UBER,
        )
    }
    // A fare is not always earned right now: a night typed up in the morning, or a late tip, still
    // needs its own date and clock time. The time is what lets the app read the night by the hour.
    // Follow the budget night when the cutoff moves it: mounted mode stays open across midnight.
    var fareDate by remember(today) { mutableStateOf(today) }
    var fareTime by remember { mutableStateOf(LocalTime.now()) }
    var pickingTime by remember { mutableStateOf(false) }
    var pickingDate by remember { mutableStateOf(false) }
    // The same one-field syntax as the notification: 6.50 is a fare, 6.50+2 is a fare and a tip,
    // +2 is a tip on its own. Two entries for one ride was the pad's only remaining friction.
    val entry = QuickLog.entry(amount)
    val fareTipLoggedTemplate = stringResource(R.string.ui_mountedscreen_fare_tip_logged)
    val fareLoggedTemplate = stringResource(R.string.ui_mountedscreen_fare_logged)
    val tipLoggedTemplate = stringResource(R.string.ui_mountedscreen_tip_logged)

    ExpandablePanel(
        title = stringResource(R.string.ui_mountedscreen_add_fare),
        summary = stringResource(R.string.ui_mountedscreen_add_fare_summary),
        initiallyExpanded = true,
        modifier = modifier,
    ) {
        BudgetField(
            value = amount,
            onValueChange = { amount = it },
            label = { Text(stringResource(R.string.ui_mountedscreen_fare_or_fare_tip)) },
            placeholder = { Text(stringResource(R.string.ui_mountedscreen_6_50_or_6_50)) },
            singleLine = true,
            isError = amount.isNotBlank() && entry == null,
            supportingText = {
                if (amount.isBlank()) Text(stringResource(R.string.ui_mountedscreen_6_50_adds_a_fare))
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            textStyle = MaterialTheme.typography.headlineSmall,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        PlatformDropdown(
            selected = platform,
            onSelect = { platform = it },
            platforms = platforms,
            enabled = platforms.isNotEmpty(),
        )
        if (platforms.isEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.ui_mountedscreen_no_gig_app_fare),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Spacer(Modifier.height(10.dp))
        // Date and time sit side by side: together they answer "when", and neither needs a full
        // row of its own on a screen that is read through a windscreen.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WhenButton(
                label = stringResource(R.string.ui_mountedscreen_date),
                value = Dates.short(fareDate),
                onClick = { pickingDate = true },
                modifier = Modifier.weight(1f),
            )
            WhenButton(
                label = stringResource(R.string.ui_mountedscreen_time),
                value = Dates.clockLabel(fareTime),
                onClick = { pickingTime = true },
                modifier = Modifier.weight(1f),
            )
        }
        if (fareDate != today) {
            Text(
                stringResource(
                    R.string.ui_mountedscreen_lands_on_not_tonight,
                    Dates.short(fareDate),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary,
            )
        }
        Spacer(Modifier.height(10.dp))
        Button(
            enabled = entry != null && platforms.isNotEmpty(),
            onClick = {
                val value = entry ?: return@Button
                val atMinute = fareTime.hour * 60 + fareTime.minute
                val whenLabel = "${Dates.short(fareDate)} ${Dates.clockLabel(fareTime)}"
                actions.quickLog(platform, value.fareCents, value.tipCents, fareDate, atMinute)
                onMessage(
                    when {
                        value.fareCents > 0L && value.tipCents > 0L -> String.format(
                            Locale.getDefault(),
                            fareTipLoggedTemplate,
                            Money.format(value.fareCents),
                            Money.format(value.tipCents),
                            platform.label,
                            whenLabel,
                        )
                        value.fareCents > 0L -> String.format(
                            Locale.getDefault(),
                            fareLoggedTemplate,
                            Money.format(value.fareCents),
                            platform.label,
                            whenLabel,
                        )
                        else -> String.format(
                            Locale.getDefault(),
                            tipLoggedTemplate,
                            Money.format(value.tipCents),
                            platform.label,
                            whenLabel,
                        )
                    },
                )
                amount = ""
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                when {
                    entry == null -> stringResource(R.string.ui_ideacards_add)
                    entry.fareCents > 0L && entry.tipCents > 0L -> stringResource(
                        R.string.ui_mountedscreen_add_fare_tip,
                        Money.format(entry.fareCents),
                        Money.format(entry.tipCents),
                    )
                    entry.fareCents > 0L -> stringResource(
                        R.string.ui_mountedscreen_add_to_platform,
                        Money.format(entry.fareCents),
                        platform.label,
                    )
                    else -> stringResource(
                        R.string.ui_mountedscreen_add_tip_amount,
                        Money.format(entry.tipCents),
                    )
                },
            )
        }
    }

    if (pickingDate) {
        val picker = rememberDatePickerState(
            initialSelectedDateMillis = fareDate.toUtcMillis(),
        )
        DatePickerDialog(
            onDismissRequest = { pickingDate = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        picker.selectedDateMillis?.let { fareDate = it.toLocalDateUtc() }
                        pickingDate = false
                    },
                ) { Text(stringResource(R.string.ui_components_ok)) }
            },
            dismissButton = { TextButton(onClick = { pickingDate = false }) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
        ) {
            DatePicker(state = picker)
        }
    }

    if (pickingTime) {
        val picker = rememberTimePickerState(
            initialHour = fareTime.hour,
            initialMinute = fareTime.minute,
        )
        AlertDialog(
            onDismissRequest = { pickingTime = false },
            title = { Text(stringResource(R.string.ui_mountedscreen_fare_time)) },
            text = { TimePicker(state = picker, modifier = Modifier.scrollDialogContent()) },
            confirmButton = {
                TextButton(
                    onClick = {
                        fareTime = LocalTime.of(picker.hour, picker.minute)
                        pickingTime = false
                    },
                ) { Text(stringResource(R.string.ui_mountedscreen_set)) }
            },
            dismissButton = { TextButton(onClick = { pickingTime = false }) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
        )
    }
}

/**
 * A date or time is a field that opens a picker, drawn by the same component as the typed fields, so
 * the pair reads as one "when" row inside the fare form rather than two loose buttons.
 */
@Composable
private fun WhenButton(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FieldButton(label = label, value = value, onClick = onClick, modifier = modifier)
}
