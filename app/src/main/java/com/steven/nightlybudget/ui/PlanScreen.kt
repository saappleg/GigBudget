package com.steven.nightlybudget.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.remember
import androidx.compose.ui.text.input.KeyboardType
import com.steven.nightlybudget.domain.BudgetItem
import com.steven.nightlybudget.domain.Coach
import com.steven.nightlybudget.domain.Feasibility
import com.steven.nightlybudget.domain.ShiftClock
import com.steven.nightlybudget.domain.Goal
import com.steven.nightlybudget.domain.Goals
import com.steven.nightlybudget.domain.Horizon
import com.steven.nightlybudget.domain.HorizonReading
import com.steven.nightlybudget.domain.Quest
import com.steven.nightlybudget.domain.WeekPlan
import com.steven.nightlybudget.domain.TargetEngine
import java.util.UUID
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.NightPlan
import com.steven.nightlybudget.domain.TargetResult
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlanScreen(
    state: AppState,
    target: TargetResult,
    actions: AppActions,
    modifier: Modifier = Modifier,
    /** What the chrome (app bar above, nav capsule below) covers, so the list can run under it. */
    chromePadding: PaddingValues = PaddingValues(),
) {
    val today = target.today
    val weekPlan = remember(state, target) { Coach.weekPlan(state, target) }
    val horizon = remember(state, target.today) { Horizon.read(state, target.today) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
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
        item(key = "week-strip") {
            val nightMax = target.week.maxOfOrNull { it.totalCents } ?: 0L
            PanelCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text("The week at a glance", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Compare each night's target before choosing when to drive.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().height(72.dp),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        target.week.forEach { plan ->
                            val ratio = if (nightMax > 0L) plan.totalCents.toFloat() / nightMax else 0f
                            Column(
                                modifier = Modifier.weight(1f),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height((8 + 44 * ratio).dp)
                                        .clip(
                                            RoundedCornerShape(
                                                topStart = 12.dp,
                                                topEnd = 12.dp,
                                                bottomStart = 4.dp,
                                                bottomEnd = 4.dp,
                                            ),
                                        )
                                        .background(
                                            when {
                                                plan.date == today -> MaterialTheme.colorScheme.primary
                                                plan.isNight -> MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                                                else -> MaterialTheme.colorScheme.surfaceVariant
                                            },
                                        ),
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = plan.date.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.US),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (plan.date == today) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "which-nights") {
            WeekPlanCard(plan = weekPlan)
        }

        item(key = "days-header") {
            Column {
                // The count and the money come from the same rolling seven nights the list below
                // shows, not from the pay cycle: on a Sunday the pay week had ended, so this header
                // read "0 nights left" above six nights and a bill due on Tuesday.
                SectionHeader(
                    text = "Next seven days",
                    trailing = "${target.nextSeven.nightsLeft} nights left",
                )
                Text(
                    text = "${Money.format(target.nextSeven.targetCents)} still to make " +
                        "(${Money.format(target.nextSeven.dueCents)} dues" +
                        (if (target.nextSeven.goalCents > 0L) {
                            " + ${Money.format(target.nextSeven.goalCents)} goals"
                        } else {
                            ""
                        }) +
                        " + ${Money.format(target.nextSeven.allowanceCents)} gas & food)" +
                        if (target.nextSeven.carriedCents > 0L) {
                            " · ${Money.format(target.nextSeven.carriedCents)} carried over"
                        } else {
                            ""
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        target.week.forEachIndexed { index, plan ->
            item(key = "day-${plan.date}") {
                DayRow(
                    plan = plan,
                    today = today,
                    isLast = index == target.week.lastIndex,
                    onSkip = { actions.setSkipped(plan.date, true) },
                    onRestore = { actions.setSkipped(plan.date, false) },
                    onDrive = { actions.setDrivenAnyway(plan.date, true) },
                    onNotOff = { actions.setTimeOff(plan.date, plan.date, false) },
                )
            }
        }

        item(key = "ahead-header") {
            SectionHeader(text = "Looking ahead")
        }

        item(key = "goals") {
            GoalsCard(state = state, target = target, actions = actions)
        }

        item(key = "horizon") {
            HorizonCard(reading = horizon)
        }

        item(key = "tools-header") {
            SectionHeader(text = "Planning tools")
        }

        item(key = "what-if") {
            WhatIfCard(state = state, target = target)
        }

        item(key = "night-off") {
            NightOffCard(state = state, today = target.today, actions = actions)
        }

        item(key = "tax") {
            TaxCard(state = state, today = target.today, actions = actions)
        }

        item(key = "quests") {
            QuestCard(state = state, actions = actions)
        }

        item(key = "note") {
            Text(
                "Targets only count nights before a bill's due date, or before the end of its grace period. A payment due in the afternoon is not covered by that night's earnings.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item(key = "preferences-header") {
            SectionHeader(text = "Plan preferences")
        }

        item(key = "hours") {
            val feasibility = remember(state, target) { Feasibility.read(state, target) }
            if (feasibility != null) {
                PanelCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text("The week in hours", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "${Money.format(feasibility.needCents)} still to earn at your " +
                                "${Money.format(feasibility.hourlyCents)}/hr is " +
                                "${Feasibility.duration(feasibility.neededMinutes)} of driving.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(Modifier.height(6.dp))
                        val nights = if (feasibility.nightsLeft == 1) "night" else "nights"
                        val verdict = if (feasibility.short) {
                            "${Feasibility.duration(-feasibility.spareMinutes)} short"
                        } else {
                            "${Feasibility.duration(feasibility.spareMinutes)} spare"
                        }
                        Text(
                            "${feasibility.nightsLeft} $nights left at " +
                                Feasibility.duration(ShiftClock.plannedMinutes(state)) +
                                " is ${Feasibility.duration(feasibility.plannedMinutes)} · $verdict",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (feasibility.short) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        item(key = "weekdays") {
            PanelCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text("Driving days", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Usual days you drive. Skipping one moves its share onto your other days. " +
                            "The hours for each day are set in Settings → Shift & alerts.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DayOfWeek.entries.forEach { day ->
                            FilterChip(
                                selected = day in state.settings.drivingDays,
                                onClick = { actions.toggleDrivingDay(day) },
                                label = {
                                    Text(day.getDisplayName(TextStyle.SHORT, Locale.US).take(3))
                                },
                            )
                        }
                    }
                }
            }
        }

        item(key = "time-off") {
            TimeOffCard(state = state, actions = actions, today = today)
        }

        item(key = "payout") {
            PanelCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text("Pay-week starts", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "This is the first day used by weekly totals, history charts and the nightly " +
                            "countdown. Choose instant or weekly payouts for each app in Settings.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DayOfWeek.entries.forEach { day ->
                            FilterChip(
                                selected = state.settings.payoutDay == day,
                                onClick = { actions.setPayoutDay(day) },
                                label = { Text(day.getDisplayName(TextStyle.SHORT, Locale.US).take(3)) },
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "This pay week: ${Dates.short(target.weekSummary.start)} – ${Dates.short(target.weekSummary.end)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        item(key = "allowance") {
            PanelCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Per-shift allowance", style = MaterialTheme.typography.titleMedium)
                    EditableMoneyField(
                        label = "Gas per shift",
                        cents = state.settings.gasAllowanceCents,
                        onCommit = { actions.setAllowances(it, state.settings.foodAllowanceCents) },
                    )
                    EditableMoneyField(
                        label = "Food per shift",
                        cents = state.settings.foodAllowanceCents,
                        onCommit = { actions.setAllowances(state.settings.gasAllowanceCents, it) },
                    )
                    Text(
                        "Spending logged on a night reduces that night's remaining allowance.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

    }
}

@Composable
private fun DayRow(
    plan: NightPlan,
    today: LocalDate,
    isLast: Boolean,
    onSkip: () -> Unit,
    onRestore: () -> Unit,
    onDrive: () -> Unit,
    onNotOff: () -> Unit,
) {
    val isScheduled = plan.isScheduled
    val label = when {
        plan.date == today -> "Tonight · ${Dates.short(plan.date)}"
        plan.date == today.plusDays(1) -> "Tomorrow · ${Dates.short(plan.date)}"
        else -> Dates.short(plan.date)
    }
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (plan.isNight) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = when {
                        plan.isOff -> "Time off · planned"
                        plan.isSkipped -> "Skipped"
                        plan.isNight && !isScheduled -> "Added night · ${Money.format(plan.totalCents)}"
                        !isScheduled -> "Rest day"
                        plan.totalCents == 0L -> "No target"
                        else -> buildString {
                            append("${Money.format(plan.dueCents)} bills")
                            if (plan.goalCents > 0L) {
                                append(" · ${Money.format(plan.goalCents)} goals")
                            }
                            append(" · ${Money.format(plan.allowanceCents)} gas & food")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = when {
                        plan.isSkipped -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                if (plan.rolledCents > 0L) {
                    Text(
                        text = "Includes ${Money.format(plan.rolledCents)} carried forward",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (plan.isNight && plan.funded.isNotEmpty()) {
                    Text(
                        text = "Funds " + plan.funded.first().itemName +
                            if (plan.funded.size > 1) " +${plan.funded.size - 1} more" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
            }
            Text(
                text = if (plan.isNight) Money.format(plan.totalCents) else "—",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (plan.isNight) FontWeight.SemiBold else FontWeight.Normal,
                color = if (plan.isNight) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(8.dp))
            when {
                plan.isOff -> TextButton(onClick = onNotOff) { Text("Not off") }
                plan.isSkipped -> TextButton(onClick = onRestore) { Text("Restore") }
                plan.isNight -> TextButton(onClick = onSkip) { Text("Rest") }
                else -> TextButton(onClick = onDrive) { Text("Drive") }
            }
        }
        if (!isLast) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        }
    }
}

/**
 * A range the driver has already decided to take off. It is kept apart from a skip because the two
 * mean different things: a skip is a night missed, a planned week off is a decision, and only the
 * first should carry into the week after it.
 */
@Composable
private fun TimeOffCard(state: AppState, actions: AppActions, today: LocalDate) {
    var from by remember { mutableStateOf(today) }
    var to by remember { mutableStateOf(today.plusDays(2)) }
    val days = remember(state.timeOff) {
        state.timeOff.mapNotNull { Dates.parse(it) }.sorted()
    }
    PanelCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("Time off", style = MaterialTheme.typography.titleMedium)
            Text(
                "A range you have decided not to drive. A whole week planned off carries nothing " +
                    "into the week you come back, so a holiday stays a holiday.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            DatePickerRow(label = "From", date = from, onDateSelected = { from = it })
            Spacer(Modifier.height(6.dp))
            DatePickerRow(label = "To", date = to, onDateSelected = { to = it })
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { actions.setTimeOff(from, to, true) },
                    modifier = Modifier.weight(1f),
                ) { Text("Mark off") }
                if (days.isNotEmpty()) {
                    OutlinedButton(
                        onClick = { actions.setTimeOff(days.first(), days.last(), false) },
                        modifier = Modifier.weight(1f),
                    ) { Text("Clear") }
                }
            }
            if (days.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                // A range is only honest when every date between the ends is off; separate days are
                // counted rather than implied into one span.
                val contiguous = ChronoUnit.DAYS.between(days.first(), days.last()) == days.size - 1L
                Text(
                    "${days.size} day${if (days.size == 1) "" else "s"} off" +
                        if (contiguous) " · ${Dates.short(days.first())} – ${Dates.short(days.last())}" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

/**
 * A dry run: change one thing and read the consequence without touching the budget. Nothing here is
 * committed — the day rows above still own skipping.
 */
@Composable
private fun WhatIfCard(state: AppState, target: TargetResult) {
    val today = target.today
    var skip by remember { mutableStateOf(false) }
    var billText by remember { mutableStateOf("") }

    val skippedState = if (skip) state.copy(skipped = state.skipped + Dates.key(today)) else state
    val alt = remember(skippedState) { TargetEngine.compute(skippedState, today) }

    val billCents = Money.parseToCents(billText)
    val billState = if (billCents != null && billCents > 0L) {
        state.copy(
            items = state.items + BudgetItem(
                id = "what-if-bill",
                name = "What-if bill",
                amountCents = billCents,
                dueDate = Dates.key(today.plusDays(3)),
            ),
        )
    } else {
        state
    }
    val billTarget = remember(billState) { TargetEngine.compute(billState, today) }

    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("What if…", style = MaterialTheme.typography.titleMedium)
            Text(
                "Preview a change before you commit to it. Nothing here is saved.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            FilterChip(
                selected = skip,
                onClick = { skip = !skip },
                label = { Text(if (skip) "Tonight skipped" else "Skip tonight") },
            )
            Spacer(Modifier.height(8.dp))
            KeyValueRow("Tonight", "${Money.format(alt.totalCents)} (${Money.signed(alt.totalCents - target.totalCents)})")
            KeyValueRow(
                "This week",
                "${Money.format(alt.weekSummary.targetCents)} " +
                    "(${Money.signed(alt.weekSummary.targetCents - target.weekSummary.targetCents)})",
            )
            Spacer(Modifier.height(10.dp))
            DraftMoneyField(
                label = "Add a one-time bill due in 3 days",
                value = billText,
                onValueChange = { billText = it },
            )
            if (billCents != null && billCents > 0L) {
                Spacer(Modifier.height(6.dp))
                KeyValueRow(
                    "Tonight with it",
                    "${Money.format(billTarget.totalCents)} " +
                        "(${Money.signed(billTarget.totalCents - target.totalCents)})",
                    valueColor = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

/** Platform quests: the bonus per remaining ride is what makes a thin offer worth taking. */
@Composable
private fun QuestCard(state: AppState, actions: AppActions) {
    var adding by remember { mutableStateOf(false) }

    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("Quests & bonuses", style = MaterialTheme.typography.titleMedium)
            Text(
                "Track a platform quest by ride count. The bonus per remaining ride tells you what a " +
                    "cheap-looking trip is really worth.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            if (state.quests.isEmpty()) {
                Text(
                    "No quests tracked.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            state.quests.forEach { quest ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "${quest.title} · ${quest.platform.label}",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            if (quest.done) {
                                "Done · ${Money.format(quest.bonusCents)} bonus earned"
                            } else {
                                "${quest.ridesDone}/${quest.ridesTarget} rides · " +
                                    "${Money.format(quest.perRideBonusCents)} per ride left · " +
                                    "${Money.format(quest.bonusCents)} bonus"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!quest.done) {
                        TextButton(onClick = {
                            actions.updateQuest(quest.copy(ridesDone = quest.ridesDone + 1))
                        }) { Text("+1") }
                    }
                    TextButton(onClick = { actions.deleteQuest(quest.id) }) { Text("Remove") }
                }
            }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = { adding = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Add quest")
            }
        }
    }

    if (adding) {
        QuestDialog(
            platforms = state.platforms(),
            onDismiss = { adding = false },
            onSubmit = { quest ->
                actions.addQuest(quest)
                adding = false
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuestDialog(
    platforms: List<com.steven.nightlybudget.domain.Account>,
    onDismiss: () -> Unit,
    onSubmit: (Quest) -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var ridesText by remember { mutableStateOf("") }
    var bonusText by remember { mutableStateOf("") }
    var platform by remember(platforms) {
        mutableStateOf(platforms.firstOrNull() ?: com.steven.nightlybudget.domain.Account.UBER)
    }
    val rides = ridesText.trim().toIntOrNull()
    val bonus = Money.parseToCents(bonusText)
    val valid = platforms.isNotEmpty() && title.isNotBlank() && rides != null &&
        rides in 1..200 && bonus != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add quest") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                BudgetField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Quest name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                BudgetField(
                    value = ridesText,
                    onValueChange = { ridesText = it.filter { char -> char.isDigit() } },
                    label = { Text("Rides needed") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                DraftMoneyField(
                    label = "Bonus",
                    value = bonusText,
                    onValueChange = { bonusText = it },
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    platforms.forEach { account ->
                        FilterChip(
                            selected = platform == account,
                            onClick = { platform = account },
                            label = { Text(account.label) },
                        )
                    }
                }
                if (platforms.isEmpty()) {
                    Text(
                        "No gig app is switched on. Turn one on in Settings → Gig apps.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    onSubmit(
                        Quest(
                            id = UUID.randomUUID().toString(),
                            title = title.trim(),
                            platform = platform,
                            ridesTarget = rides ?: 1,
                            bonusCents = bonus ?: 0L,
                        ),
                    )
                },
            ) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** "Friday · Fri, Nov 28" — the weekday first, because that is what the rate is about. */
private fun dayLabel(date: LocalDate): String {
    val weekday = date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.US)
    return "${weekday.replaceFirstChar { it.uppercase() }} · ${Dates.short(date)}"
}

/**
 * The nights still ahead this week, ranked by what the driver's own weekdays usually pay, and the
 * best swap on the table. It is the forecast's own day means, so it cannot disagree with the
 * projection on the Coach tab.
 */
@Composable
private fun WeekPlanCard(plan: WeekPlan) {
    if (!plan.hasPlan) return
    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("Which nights pay", style = MaterialTheme.typography.titleMedium)
            Text(
                "Your weekdays ranked by what they usually bring in. Nothing here changes the plan.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            plan.nights.forEach { night ->
                val working = night.scheduled && !night.skipped
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = dayLabel(night.date),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (working) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (!working) {
                            Text(
                                text = when {
                                    night.off -> "Time off"
                                    night.skipped -> "Skipped"
                                    else -> "Rest day"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Text(
                        text = Money.format(night.expectedCents),
                        style = MaterialTheme.typography.titleSmall,
                        color = if (working) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "The nights you have scheduled are expected to bring " +
                    "${Money.format(plan.expectedCents)}.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (plan.hasSwap) {
                val weakest = plan.weakest
                val alternative = plan.alternative
                if (weakest != null && alternative != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Swap ${dayLabel(weakest.date)} for ${dayLabel(alternative.date)}: about " +
                            "+${Money.format(plan.gainCents)} on the week.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            if (plan.learning) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "Fewer than four nights logged, so this is a starting point rather than a pattern.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * Every bill already on the books for the month ahead, in date order with a running total. Tonight
 * and this pay week stop at the end of the week, which is how a large bill three weeks out arrives
 * as a surprise on one impossible Tuesday.
 */
@Composable
private fun HorizonCard(reading: HorizonReading) {
    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("The next ${reading.days} days", style = MaterialTheme.typography.titleMedium)
            Text(
                "Every payment already on the books, in the order it lands, with what has to be " +
                    "earned by then.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (reading.isEmpty) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Nothing due in the next ${reading.days} days.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }
            reading.weeks.forEach { week ->
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        week.label,
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                    Text(Money.format(week.cents), style = MaterialTheme.typography.titleSmall)
                }
                week.rows.forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = Dates.short(row.date),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(78.dp),
                        )
                        Text(
                            text = row.name + if (row.number > 1) " · #${row.number}" else "",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = Money.format(row.cents),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "${Money.format(reading.totalCents)} in all. By " +
                    "${Dates.short(reading.rows.last().date)} the month asks for " +
                    "${Money.format(reading.rows.last().runningCents)}.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
            if (reading.perNightCents > 0L) {
                Text(
                    "Over the ${reading.nightsLeft} driving " +
                        "night${if (reading.nightsLeft == 1) "" else "s"} before then, that " +
                        "is ${Money.format(reading.perNightCents)} a night before gas.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

/**
 * What the driver is building toward, read from the nights since each goal started. A goal is the
 * only figure in the app that is a want rather than an owe, so it never goes late and never joins
 * the nightly target.
 */
@Composable
private fun GoalsCard(state: AppState, target: TargetResult, actions: AppActions) {
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Goal?>(null) }
    // One reading of the goals, split into the ones still being built and the finished ones.
    val all = remember(state, target.today) { Goals.all(state, target.today) }
    val goals = all.filterNot { it.closed }
    val finished = all.filter { it.closed }

    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Goals",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { adding = true }) { Text("Add") }
            }
            Text(
                "What you are building toward, read from the nights since you started. Nothing is " +
                    "reserved from your balances.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (goals.isEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "No goals yet. A deposit, a repair, a week off — anything the driving is for.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            goals.forEach { progress ->
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        progress.goal.name,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    if (progress.done) {
                        TextButton(onClick = { actions.closeGoal(progress.goal.id, true) }) {
                            Text("Mark used")
                        }
                    }
                    TextButton(onClick = { editing = progress.goal }) { Text("Edit") }
                    TextButton(onClick = { actions.deleteGoal(progress.goal.id) }) {
                        Text("Remove")
                    }
                }
                GaugeBar(
                    progress = progress.progress,
                    label = "How much of ${Money.format(progress.targetCents)} is saved",
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "${Money.format(progress.savedCents)} of ${Money.format(progress.targetCents)} · " +
                        "${progress.nights} night${if (progress.nights == 1) "" else "s"} since " +
                        "you started",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                when {
                    progress.done -> Text(
                        "Reached. Anything past this is the next goal's.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )

                    progress.hasRate -> {
                        Text(
                            "${progress.nightsNeeded ?: 0} more night" +
                                "${if (progress.nightsNeeded == 1) "" else "s"} at " +
                                "${Money.format(progress.perNightCents)} a night.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        val days = progress.daysLeft
                        if (days != null) {
                            Text(
                                text = if (days < 0) {
                                    "The date has passed; the goal still counts."
                                } else {
                                    "$days day${if (days == 1L) "" else "s"} left" +
                                        (progress.nightsAvailable?.let {
                                            " · $it driving night${if (it == 1) "" else "s"} before then"
                                        } ?: "")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (progress.behind == true) {
                            Text(
                                "That is more nights than the schedule has before the date — add a " +
                                    "night or move the date.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }

                    else -> Text(
                        "Log a night and the progress starts from it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (progress.goal.countInTarget && !progress.done) {
                    Text(
                        if (progress.askPerNightCents > 0L) {
                            "In tonight's number: ${Money.format(progress.askPerNightCents)} " +
                                "a night until the date."
                        } else {
                            "Counted in the nightly number once there is a date and a night left before it."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            if (finished.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                Text(
                    "Finished",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 8.dp),
                )
                finished.forEach { progress ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            progress.goal.name,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { actions.closeGoal(progress.goal.id, false) }) {
                            Text("Reopen")
                        }
                    }
                }
            }
        }
    }

    if (adding || editing != null) {
        GoalDialog(
            initial = editing,
            today = target.today,
            onDismiss = {
                adding = false
                editing = null
            },
            onSubmit = { goal ->
                if (editing == null) actions.addGoal(goal) else actions.updateGoal(goal)
                adding = false
                editing = null
            },
        )
    }
}
