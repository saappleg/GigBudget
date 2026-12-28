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
import com.steven.nightlybudget.domain.ExtraHourReading
import com.steven.nightlybudget.domain.ExtraNightReading
import com.steven.nightlybudget.domain.TargetEngine
import com.steven.nightlybudget.domain.WhatIfEvidence
import com.steven.nightlybudget.domain.WhatIfExtra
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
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
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.NightPlan
import com.steven.nightlybudget.domain.TargetResult
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import androidx.compose.ui.res.stringResource
import com.steven.nightlybudget.R

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlanScreen(
    state: AppState,
    target: TargetResult,
    actions: AppActions,
    modifier: Modifier = Modifier,
    /** What the chrome (app bar above, nav capsule below) covers, so the list can run under it. */
    chromePadding: PaddingValues = PaddingValues(),
    /** Reports a delete with an Undo action instead of removing it for good. */
    onUndo: (String, () -> Unit) -> Unit = { _, _ -> },
) {
    val today = target.today
    val weekPlan = remember(state, target) { Coach.weekPlan(state, target) }
    val horizon = remember(state, target.today) { Horizon.read(state, target.today) }
    var previewSkipDate by remember { mutableStateOf<LocalDate?>(null) }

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
        item(key = "days-header") {
            Column {
                SectionHeader(
                    text = "Next seven days",
                    trailing = "${target.nextSeven.nightsLeft} nights left",
                )
                Text(
                    text = "Budget night: ${Dates.short(today)} · ends " +
                        budgetNightEndLabel(state.settings, today),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${Money.format(target.nextSeven.stillNeededCents)} left to earn " +
                        "across the next seven days" +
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
                    shiftWindow = nightWindowLabel(state, plan.date),
                    isLast = index == target.week.lastIndex,
                    onSkip = { previewSkipDate = plan.date },
                    onRestore = { actions.setSkipped(plan.date, false) },
                    onDrive = { actions.setDrivenAnyway(plan.date, true) },
                    onNotOff = { actions.setTimeOff(plan.date, plan.date, false) },
                )
            }
        }

        val upcomingBills = state.items
            .filter { !it.closed && !it.paused && it.due != null && state.remainingFor(it) > 0L }
            .sortedWith(compareBy({ it.due }, { it.dueTime.orEmpty() }))
        if (upcomingBills.isNotEmpty()) {
            item(key = "payment-calendar") {
                val firstBill = upcomingBills.first()
                val firstDueTime = firstBill.dueTime?.let { raw ->
                    runCatching { LocalTime.parse(raw) }.getOrNull()
                }
                val paymentSummary = buildString {
                    append(Money.format(state.remainingFor(firstBill)))
                    append(" · ")
                    append(firstBill.name)
                    append(" · Due ")
                    append(Dates.short(firstBill.due!!))
                    firstDueTime?.let { append(" at ${Dates.clockLabel(it)}") }
                    if (upcomingBills.size > 1) append(" · +${upcomingBills.size - 1} more")
                }
                ExpandablePanel(
                    title = "Payment calendar",
                    summary = paymentSummary,
                    initiallyExpanded = false,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "Amount still due and the shifts available before payment.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(6.dp))
                        upcomingBills.take(8).forEachIndexed { index, bill ->
                            val pressure = target.items.firstOrNull { it.item.id == bill.id }
                            val due = bill.due!!
                            val time = bill.dueTime?.let { raw ->
                                runCatching { LocalTime.parse(raw) }.getOrNull()
                            }
                            Column(
                                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(bill.name, style = MaterialTheme.typography.bodyLarge)
                                        Text(
                                            "Due ${Dates.short(due)}" + (time?.let { " at ${Dates.clockLabel(it)}" } ?: ""),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Text(
                                        Money.format(state.remainingFor(bill)),
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                when {
                                    pressure?.urgent == true -> Text(
                                        "No scheduled shift can finish before this deadline.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                    pressure != null && pressure.fundingNights.isNotEmpty() -> Text(
                                        "Funded over ${pressure.fundingNights.size} shifts · up to ${Money.format(pressure.perNightCents)} per shift",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (bill.graceUntil != null) {
                                    Text(
                                        "Grace through ${Dates.short(bill.graceUntil!!)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (pressure != null && pressure.fundingNights.isNotEmpty()) {
                                    Text(
                                        "Funding shifts · ${pressure.fundingNights.joinToString(" · ") { Dates.short(it) }}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (index < minOf(8, upcomingBills.size) - 1) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                                )
                            }
                        }
                        if (upcomingBills.size > 8) {
                            Text(
                                "Showing the next 8 of ${upcomingBills.size} unpaid bills. See Bills for the full list.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        item(key = "week-plan") {
            WeekPlanCard(plan = weekPlan)
        }

        item(key = "ahead") {
            ExpandablePanel(
                title = "Looking ahead",
                summary = "Goals and progress beyond this week",
                initiallyExpanded = false,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    GoalsCard(state = state, target = target, actions = actions, onUndo = onUndo)
                    HorizonCard(reading = horizon)
                }
            }
        }

        item(key = "planning-tools") {
            ExpandablePanel(
                title = "Planning tools",
                summary = "What-if bill, night or hour, nights off, taxes and quests",
                initiallyExpanded = false,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    WhatIfCard(state = state, target = target)
                    NightsOffCard(state = state, today = target.today, actions = actions)
                    TaxCard(state = state, today = target.today, actions = actions)
                    QuestCard(state = state, actions = actions, onUndo = onUndo)
                }
            }
        }

        item(key = "deadline-note") {
            Text(
                "Targets only count nights before a bill's due date, or before the end of its grace period. A payment due in the afternoon is not covered by that night's earnings.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        item(key = "plan-preferences") {
            val drivingNights = state.settings.drivingDays.size
            val drivingLabel = if (drivingNights == 1) "1 driving night" else "$drivingNights driving nights"
            ExpandablePanel(
                title = "Plan preferences",
                summary = "$drivingLabel · gas ${Money.format(state.settings.gasAllowanceCents)} · " +
                    "food ${Money.format(state.settings.foodAllowanceCents)} · week starts " +
                    state.settings.payoutDay.getDisplayName(TextStyle.SHORT, Locale.US),
                initiallyExpanded = false,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                                    "${feasibility.nightsLeft} $nights · scheduled shifts total " +
                                        "${Feasibility.duration(feasibility.plannedMinutes)} · $verdict",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (feasibility.short) MaterialTheme.colorScheme.error
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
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



    }

    previewSkipDate?.let { date ->
        SkipNightPreviewDialog(
            state = state,
            target = target,
            date = date,
            onDismiss = { previewSkipDate = null },
            onConfirm = {
                actions.setSkipped(date, true)
                previewSkipDate = null
            },
        )
    }
}

@Composable
private fun SkipNightPreviewDialog(
    state: AppState,
    target: TargetResult,
    date: LocalDate,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val actualNow = LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES)
    val after = remember(state, target, date) {
        TargetEngine.compute(
            state.copy(skipped = state.skipped + Dates.key(date)),
            target.today,
            actualNow.toLocalTime(),
            actualNow,
        )
    }
    val beforeByDate = remember(target) { target.week.associateBy { it.date } }
    val changes = after.week.mapNotNull { next ->
        val before = beforeByDate[next.date] ?: return@mapNotNull null
        if (before.totalCents == next.totalCents && before.isSkipped == next.isSkipped) null
        else next.date to (before.totalCents to next.totalCents)
    }
    val removedAllowance = target.week.firstOrNull { it.date == date }?.allowanceCents ?: 0L
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Skip ${Dates.short(date)}?") },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "The unpaid bill share moves across the scheduled shifts left before each deadline. Gas and food for this night are removed.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (removedAllowance > 0L) {
                    Text("Allowance removed · ${Money.format(removedAllowance)}")
                }
                changes.forEach { (night, amounts) ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(Dates.short(night), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("${Money.format(amounts.first)} → ${Money.format(amounts.second)}")
                    }
                }
                if (changes.isEmpty()) {
                    Text(
                        "No other scheduled shift appears in this week. The unpaid share remains attached to its payment deadline.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = onConfirm) { Text(stringResource(R.string.ui_planscreen_skip_and_recalculate)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_planscreen_keep_this_night)) }
        },
    )
}

@Composable
private fun DayRow(
    plan: NightPlan,
    today: LocalDate,
    shiftWindow: String,
    isLast: Boolean,
    onSkip: () -> Unit,
    onRestore: () -> Unit,
    onDrive: () -> Unit,
    onNotOff: () -> Unit,
) {
    var expanded by rememberSaveable(plan.date.toString()) { mutableStateOf(false) }
    val label = when {
        plan.date == today -> "Tonight · ${Dates.short(plan.date)}"
        plan.date == today.plusDays(1) -> "Tomorrow · ${Dates.short(plan.date)}"
        else -> Dates.short(plan.date)
    }
    val state = when {
        plan.isOff -> "Off"
        plan.isSkipped -> "Skipped"
        !plan.isNight -> "Rest day"
        plan.totalCents > 0L && plan.shortfallCents == 0L -> "Covered"
        plan.totalCents == 0L -> "No target"
        plan.dueCents + plan.goalCents == 0L -> "Gas & food"
        plan.allowanceCents == 0L -> "Bills and goals"
        else -> "Bills and gas & food"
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
                    text = state,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (plan.isSkipped) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (plan.isNight) {
                    Text(
                        "Shift $shiftWindow",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (plan.rolledCents > 0L) {
                    Text(
                        text = "Includes ${Money.format(plan.rolledCents)} carried forward",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Column(
                horizontalAlignment = Alignment.End,
                modifier = Modifier.semantics {
                    contentDescription = if (plan.isNight) {
                        "${Money.format(plan.shortfallCents)} left for $label"
                    } else state
                },
            ) {
                Text(
                    text = if (plan.isNight) Money.format(plan.shortfallCents) else "—",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (plan.isNight) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (plan.isNight) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (plan.isNight) {
                    Text("left", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                onClick = { expanded = !expanded },
                modifier = Modifier.semantics {
                    contentDescription = if (expanded) "Hide details for $label" else "Details for $label"
                    stateDescription = if (expanded) "Expanded" else "Collapsed"
                },
            ) {
                Text(if (expanded) "Hide details" else "Details")
            }
            Spacer(Modifier.weight(1f))
            when {
                plan.isOff -> TextButton(onClick = onNotOff) { Text(stringResource(R.string.ui_planscreen_not_off)) }
                plan.isSkipped -> TextButton(onClick = onRestore) { Text(stringResource(R.string.ui_ideacards_restore)) }
                plan.isNight -> TextButton(onClick = onSkip) { Text(stringResource(R.string.ui_planscreen_skip)) }
                else -> TextButton(onClick = onDrive) { Text(stringResource(R.string.ui_planscreen_drive)) }
            }
        }
        if (expanded) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(start = 12.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (!plan.isNight) {
                    Text(state, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    if (plan.funded.isEmpty()) {
                        Text("No bill shares assigned to this night.",
                            style = MaterialTheme.typography.bodySmall)
                    } else {
                        plan.funded.forEach { share ->
                            val due = share.dueDate?.let { day ->
                                if (share.dueTime != null) "due ${Dates.short(day)} at ${Dates.clockLabel(share.dueTime)}"
                                else "due ${Dates.short(day)}"
                            } ?: "no due date"
                            Text(
                                "${share.itemName} · ${Money.format((share.cents - share.coveredCents).coerceAtLeast(0L))} left · $due",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    if (plan.allowanceCents > 0L) {
                        Text("Gas & food · ${Money.format(plan.allowanceCents)}",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    if (plan.goalCents > 0L) {
                        Text("Goal · ${Money.format(plan.goalCents)}",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    if (plan.coveredCents > 0L) {
                        Text("Covered by available balances · ${Money.format(plan.coveredCents)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (!isLast) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        }
    }
}

private fun nightWindowLabel(state: AppState, date: LocalDate): String {
    val window = state.settings.shiftWindowFor(date)
    val start = LocalTime.of(window.startMinuteOfDay / 60, window.startMinuteOfDay % 60)
    val end = LocalTime.of(window.endMinuteOfDay / 60, window.endMinuteOfDay % 60)
    return "${Dates.clockLabel(start)}–${Dates.clockLabel(end)}" +
        if (end.isBefore(start)) " next day" else ""
}

/**
 * A dry run: add one bill, one extra night or an extra hour each night, and read the consequence
 * without touching the budget. Nothing here is saved. Pricing a night off lives in the Nights off
 * card, so there is one such tool, not two.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WhatIfCard(state: AppState, target: TargetResult) {
    val today = target.today
    val actualNow = java.time.LocalDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.MINUTES)
    var billText by remember { mutableStateOf("") }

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
    val billTarget = remember(billState, today, actualNow) {
        TargetEngine.compute(billState, today, actualNow.toLocalTime(), actualNow)
    }

    val eligibleNights = remember(state, today) { WhatIfExtra.eligibleNights(state, today) }
    var pickedNightKey by rememberSaveable { mutableStateOf<String?>(null) }
    val pickedNight = eligibleNights.firstOrNull { Dates.key(it) == pickedNightKey }
        ?: eligibleNights.firstOrNull()
    val nightReading = remember(state, today, pickedNight, actualNow) {
        pickedNight?.let { date ->
            WhatIfExtra.extraNight(state, today, date, actualNow.toLocalTime(), actualNow)
        }
    }
    var previewHour by rememberSaveable { mutableStateOf(false) }
    val hourReading = remember(state, today, actualNow, previewHour) {
        if (previewHour) WhatIfExtra.extraHour(state, today, actualNow.toLocalTime(), actualNow) else null
    }

    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("What if…", style = MaterialTheme.typography.titleMedium)
            Text(
                "Preview a one-time bill, an extra night or an extra hour each night before you " +
                    "commit to it. Nothing here is saved.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            DraftMoneyField(
                label = "One-time bill due in 3 days",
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
                KeyValueRow(
                    "This week",
                    "${Money.format(billTarget.weekSummary.targetCents)} " +
                        "(${Money.signed(billTarget.weekSummary.targetCents - target.weekSummary.targetCents)})",
                )
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 12.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
            )
            Text("Add a night", style = MaterialTheme.typography.titleSmall)
            Text(
                "Pick a rest day in the next seven days to see what working it does to the target " +
                    "and the driving hours. A night already on the plan, skipped or planned off is " +
                    "not offered.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            if (eligibleNights.isEmpty()) {
                Text(
                    "No rest day left in the next seven days: every night is already a driving " +
                        "night or planned off.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    eligibleNights.forEach { date ->
                        FilterChip(
                            selected = pickedNight == date,
                            onClick = { pickedNightKey = Dates.key(date) },
                            label = { Text(if (date == today) "Tonight" else Dates.short(date)) },
                        )
                    }
                }
                nightReading?.let { reading ->
                    Spacer(Modifier.height(6.dp))
                    WhatIfNightPreview(reading)
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 12.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Add an hour each night", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Every scheduled shift in the next seven days runs an hour longer.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = previewHour,
                    onCheckedChange = { previewHour = it },
                    modifier = Modifier.semantics {
                        contentDescription = "Preview an extra hour on each scheduled shift"
                    },
                )
            }
            hourReading?.let { reading ->
                Spacer(Modifier.height(6.dp))
                WhatIfHourPreview(reading)
            }
        }
    }
}

/** Target and hours before and after one extra night, plus what the driver's own rate says it pays. */
@Composable
private fun WhatIfNightPreview(reading: ExtraNightReading) {
    KeyValueRow(
        "Next seven days",
        "${Money.format(reading.baselineWeekTargetCents)} → " +
            "${Money.format(reading.withNightWeekTargetCents)} " +
            "(${Money.signed(reading.weekTargetDeltaCents)})",
        valueColor = MaterialTheme.colorScheme.primary,
    )
    KeyValueRow(
        "Driving hours",
        "${Feasibility.duration(reading.baselineWeekMinutes)} → " +
            "${Feasibility.duration(reading.withNightWeekMinutes)} " +
            "(${signedDuration(reading.weekMinutesDelta)})",
    )
    val addedNights = reading.withNightNightsLeft - reading.baselineNightsLeft
    if (addedNights > 0) {
        Text(
            "One more night · ${Feasibility.duration(reading.extraMinutes)} on the clock.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    WhatIfEvidenceLine(reading.evidence, reading.expectedExtraCents, reading.extraMinutes)
}

/** Target and hours before and after one more hour on every scheduled night. */
@Composable
private fun WhatIfHourPreview(reading: ExtraHourReading) {
    if (reading.nightsExtended == 0) {
        Text(
            "No scheduled shift in the next seven days can grow: none is left, or each is " +
                "already at the 12-hour cap.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    KeyValueRow(
        "Next seven days",
        "${Money.format(reading.baselineWeekTargetCents)} → " +
            "${Money.format(reading.withHourWeekTargetCents)} " +
            "(${Money.signed(reading.weekTargetDeltaCents)})",
        valueColor = MaterialTheme.colorScheme.primary,
    )
    KeyValueRow(
        "Driving hours",
        "${Feasibility.duration(reading.baselineWeekMinutes)} → " +
            "${Feasibility.duration(reading.withHourWeekMinutes)} " +
            "(${signedDuration(reading.weekMinutesDelta)})",
    )
    Text(
        "One more hour on ${reading.nightsExtended} night" +
            "${if (reading.nightsExtended == 1) "" else "s"}.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    WhatIfEvidenceLine(reading.evidence, reading.expectedExtraCents, reading.extraMinutes)
}

/**
 * The evidence line under a preview. With too few logged hours it says so instead of naming a
 * rate the driver never earned; otherwise it names the nights, the rate and what the time adds.
 */
@Composable
private fun WhatIfEvidenceLine(evidence: WhatIfEvidence, expectedExtraCents: Long, extraMinutes: Int) {
    if (evidence.learning) {
        Text(
            "Not enough history yet. Log a few nights with their hours and this will be priced at " +
                "your own hourly rate.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    val nights = "${evidence.nights} night${if (evidence.nights == 1) "" else "s"}"
    Text(
        "Based on your last $nights at ${Money.format(evidence.ratePerHourCents)}/hr: about " +
            "${Money.format(expectedExtraCents)} more for ${Feasibility.duration(extraMinutes)} " +
            "on the clock.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

/** "+5h", "+1h 30m", or "0m" — a duration shown as a change beside its before and after values. */
private fun signedDuration(minutes: Int): String =
    if (minutes > 0) "+${Feasibility.duration(minutes)}" else Feasibility.duration(minutes)

/** Platform quests: the bonus per remaining ride is what makes a thin offer worth taking. */
@Composable
private fun QuestCard(
    state: AppState,
    actions: AppActions,
    onUndo: (String, () -> Unit) -> Unit = { _, _ -> },
) {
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
                        if (quest.ridesDone > 0) {
                            TextButton(onClick = {
                                actions.updateQuest(quest.copy(ridesDone = quest.ridesDone - 1))
                            }) { Text(stringResource(R.string.ui_planscreen_1)) }
                        }
                        TextButton(onClick = {
                            actions.updateQuest(quest.copy(ridesDone = quest.ridesDone + 1))
                        }) { Text(stringResource(R.string.ui_planscreen_1_2)) }
                    }
                    TextButton(onClick = {
                        actions.deleteQuest(quest.id)
                        onUndo("Deleted ${quest.title}", { actions.addQuest(quest) })
                    }) { Text(stringResource(R.string.ui_dialogs_remove)) }
                }
            }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = { adding = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.ui_planscreen_add_quest))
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
        rides in 1..200 && bonus != null && bonus > 0L

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_planscreen_add_quest)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                BudgetField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(R.string.ui_planscreen_quest_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                BudgetField(
                    value = ridesText,
                    onValueChange = { ridesText = it.filter { char -> char.isDigit() } },
                    label = { Text(stringResource(R.string.ui_planscreen_rides_needed)) },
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
            ) { Text(stringResource(R.string.ui_ideacards_add)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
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
private fun GoalsCard(
    state: AppState,
    target: TargetResult,
    actions: AppActions,
    onUndo: (String, () -> Unit) -> Unit = { _, _ -> },
) {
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
                TextButton(onClick = { adding = true }) { Text(stringResource(R.string.ui_ideacards_add)) }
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
                            Text(stringResource(R.string.ui_planscreen_mark_used))
                        }
                    }
                    TextButton(onClick = { editing = progress.goal }) { Text(stringResource(R.string.ui_balancesscreen_edit)) }
                    TextButton(onClick = {
                        actions.deleteGoal(progress.goal.id)
                        onUndo("Deleted ${progress.goal.name}") { actions.addGoal(progress.goal) }
                    }) {
                        Text(stringResource(R.string.ui_dialogs_remove))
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
                            Text(stringResource(R.string.ui_planscreen_reopen))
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
