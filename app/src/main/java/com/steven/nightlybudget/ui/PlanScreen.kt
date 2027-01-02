package com.steven.nightlybudget.ui

import android.content.ClipData
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.remember
import androidx.compose.ui.text.input.KeyboardType
import com.steven.nightlybudget.domain.AffordCheck
import com.steven.nightlybudget.domain.BillCalendar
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
import java.io.File
import java.util.Locale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.FileProvider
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
    val locale = LocalConfiguration.current.locales[0] ?: Locale.ROOT
    val context = LocalContext.current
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
                    text = stringResource(R.string.ui_planscreen_next_seven_days),
                    trailing = stringResource(
                        R.string.ui_planscreen_nights_left,
                        target.nextSeven.nightsLeft,
                    ),
                )
                Text(
                    text = stringResource(
                        R.string.ui_planscreen_budget_night_line,
                        Dates.short(today),
                        budgetNightEndLabel(state.settings, today),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(
                        R.string.ui_planscreen_left_to_earn,
                        Money.format(target.nextSeven.stillNeededCents),
                    ) + if (target.nextSeven.carriedCents > 0L) {
                        stringResource(
                            R.string.ui_planscreen_carried_over_suffix,
                            Money.format(target.nextSeven.carriedCents),
                        )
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
                val nextDaySuffix = stringResource(R.string.ui_planscreen_next_day_suffix)
                DayRow(
                    plan = plan,
                    today = today,
                    shiftWindow = nightWindowLabel(state, plan.date, nextDaySuffix),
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
                val dueSeparator = stringResource(R.string.ui_planscreen_due_separator)
                val firstDueSuffix = if (firstDueTime != null) {
                    stringResource(R.string.ui_planscreen_at_time, Dates.clockLabel(firstDueTime))
                } else {
                    ""
                }
                val moreBillsSuffix = if (upcomingBills.size > 1) {
                    stringResource(R.string.ui_planscreen_more_bills, upcomingBills.size - 1)
                } else {
                    ""
                }
                val paymentSummary = buildString {
                    append(Money.format(state.remainingFor(firstBill)))
                    append(" · ")
                    append(firstBill.name)
                    append(dueSeparator)
                    append(Dates.short(firstBill.due!!))
                    append(firstDueSuffix)
                    append(moreBillsSuffix)
                }
                ExpandablePanel(
                    title = stringResource(R.string.ui_planscreen_payment_calendar),
                    summary = paymentSummary,
                    initiallyExpanded = false,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            stringResource(R.string.ui_planscreen_payment_calendar_intro),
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
                                        val dueSuffix = if (time != null) {
                                            stringResource(
                                                R.string.ui_planscreen_at_time,
                                                Dates.clockLabel(time),
                                            )
                                        } else {
                                            ""
                                        }
                                        Text(
                                            stringResource(
                                                R.string.ui_planscreen_due,
                                                Dates.short(due),
                                            ) + dueSuffix,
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
                                        stringResource(R.string.ui_planscreen_no_shift_before_deadline),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                    pressure != null && pressure.fundingNights.isNotEmpty() -> Text(
                                        stringResource(
                                            R.string.ui_planscreen_funded_over,
                                            pressure.fundingNights.size,
                                            Money.format(pressure.perNightCents),
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (bill.graceUntil != null) {
                                    Text(
                                        stringResource(
                                            R.string.ui_planscreen_grace_through,
                                            Dates.short(bill.graceUntil!!),
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (pressure != null && pressure.fundingNights.isNotEmpty()) {
                                    Text(
                                        stringResource(
                                            R.string.ui_planscreen_funding_shifts,
                                            pressure.fundingNights.joinToString(" · ") { Dates.short(it) },
                                        ),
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
                                stringResource(
                                    R.string.ui_planscreen_showing_next_eight,
                                    upcomingBills.size,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        val calendarShareTitle = stringResource(
                            R.string.ui_planscreen_calendar_share_title,
                        )
                        OutlinedButton(
                            onClick = {
                                val ics = BillCalendar.ics(state, today)
                                runCatching {
                                    val dir = File(context.cacheDir, "share").apply { mkdirs() }
                                    val file = File(dir, "gig-budget-bills.ics")
                                    file.writeText(ics)
                                    val uri = FileProvider.getUriForFile(
                                        context,
                                        "${context.packageName}.files",
                                        file,
                                    )
                                    val send = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/calendar"
                                        putExtra(Intent.EXTRA_SUBJECT, calendarShareTitle)
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        clipData = ClipData.newRawUri("gig-budget-bills.ics", uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(
                                        Intent.createChooser(send, calendarShareTitle),
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(R.string.ui_planscreen_calendar_export))
                        }
                        Text(
                            stringResource(R.string.ui_planscreen_calendar_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        item(key = "week-plan") {
            WeekPlanCard(plan = weekPlan)
        }

        item(key = "ahead") {
            ExpandablePanel(
                title = stringResource(R.string.ui_planscreen_looking_ahead),
                summary = stringResource(R.string.ui_planscreen_looking_ahead_summary),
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
                title = stringResource(R.string.ui_planscreen_planning_tools),
                summary = stringResource(R.string.ui_planscreen_planning_tools_summary),
                initiallyExpanded = false,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AffordCheckCard(state = state, target = target)
                    WhatIfCard(state = state, target = target)
                    NightsOffCard(state = state, today = target.today, actions = actions)
                    TaxCard(state = state, today = target.today, actions = actions)
                    QuestCard(state = state, actions = actions, onUndo = onUndo)
                }
            }
        }

        item(key = "deadline-note") {
            Text(
                stringResource(R.string.ui_planscreen_deadline_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        item(key = "plan-preferences") {
            val drivingNights = state.settings.drivingDays.size
            val drivingLabel = if (drivingNights == 1) {
                stringResource(R.string.ui_planscreen_one_driving_night)
            } else {
                stringResource(R.string.ui_planscreen_driving_nights, drivingNights)
            }
            ExpandablePanel(
                title = stringResource(R.string.ui_planscreen_plan_preferences),
                summary = stringResource(
                    R.string.ui_planscreen_plan_preferences_summary,
                    drivingLabel,
                    Money.format(state.settings.gasAllowanceCents),
                    Money.format(state.settings.foodAllowanceCents),
                    state.settings.payoutDay.getDisplayName(TextStyle.SHORT, locale),
                ),
                initiallyExpanded = false,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val feasibility = remember(state, target) { Feasibility.read(state, target) }
                    if (feasibility != null) {
                        PanelCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                                Text(
                                    stringResource(R.string.ui_planscreen_week_in_hours),
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    stringResource(
                                        R.string.ui_planscreen_week_hours_line,
                                        Money.format(feasibility.needCents),
                                        Money.format(feasibility.hourlyCents),
                                        Feasibility.duration(feasibility.neededMinutes),
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Spacer(Modifier.height(6.dp))
                                val nights = if (feasibility.nightsLeft == 1) {
                                    stringResource(R.string.ui_planscreen_night_one)
                                } else {
                                    stringResource(R.string.ui_planscreen_night_many)
                                }
                                val verdict = if (feasibility.short) {
                                    stringResource(
                                        R.string.ui_planscreen_short_by,
                                        Feasibility.duration(-feasibility.spareMinutes),
                                    )
                                } else {
                                    stringResource(
                                        R.string.ui_planscreen_spare,
                                        Feasibility.duration(feasibility.spareMinutes),
                                    )
                                }
                                Text(
                                    stringResource(
                                        R.string.ui_planscreen_feasibility_summary,
                                        feasibility.nightsLeft,
                                        nights,
                                        Feasibility.duration(feasibility.plannedMinutes),
                                        verdict,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (feasibility.short) MaterialTheme.colorScheme.error
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    PanelCard(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(16.dp)) {
                            Text(
                                stringResource(R.string.ui_planscreen_driving_days),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                stringResource(R.string.ui_planscreen_driving_days_intro),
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
                                            Text(
                                                day.getDisplayName(TextStyle.SHORT, locale).take(3),
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }
                    PanelCard(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(16.dp)) {
                            Text(
                                stringResource(R.string.ui_planscreen_pay_week_starts),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                stringResource(R.string.ui_planscreen_pay_week_starts_intro),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(10.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                DayOfWeek.entries.forEach { day ->
                                    FilterChip(
                                        selected = state.settings.payoutDay == day,
                                        onClick = { actions.setPayoutDay(day) },
                                        label = {
                                            Text(
                                                day.getDisplayName(TextStyle.SHORT, locale).take(3),
                                            )
                                        },
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                stringResource(
                                    R.string.ui_planscreen_this_pay_week,
                                    Dates.short(target.weekSummary.start),
                                    Dates.short(target.weekSummary.end),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    PanelCard(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                stringResource(R.string.ui_planscreen_per_shift_allowance),
                                style = MaterialTheme.typography.titleMedium,
                            )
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
                            Text(
                                stringResource(R.string.ui_planscreen_allowance_note),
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
        title = { Text(stringResource(R.string.ui_planscreen_skip_date, Dates.short(date))) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    stringResource(R.string.ui_planscreen_skip_dialog_intro),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (removedAllowance > 0L) {
                    Text(
                        stringResource(
                            R.string.ui_planscreen_allowance_removed,
                            Money.format(removedAllowance),
                        ),
                    )
                }
                changes.forEach { (night, amounts) ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(Dates.short(night), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("${Money.format(amounts.first)} → ${Money.format(amounts.second)}")
                    }
                }
                if (changes.isEmpty()) {
                    Text(
                        stringResource(R.string.ui_planscreen_skip_dialog_no_other_shift),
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
        plan.date == today -> stringResource(
            R.string.ui_planscreen_tonight_date,
            Dates.short(plan.date),
        )
        plan.date == today.plusDays(1) -> stringResource(
            R.string.ui_planscreen_tomorrow_date,
            Dates.short(plan.date),
        )
        else -> Dates.short(plan.date)
    }
    val state = when {
        plan.isOff -> stringResource(R.string.ui_planscreen_off)
        plan.isSkipped -> stringResource(R.string.ui_planscreen_skipped)
        !plan.isNight -> stringResource(R.string.ui_planscreen_rest_day)
        plan.totalCents > 0L && plan.shortfallCents == 0L ->
            stringResource(R.string.ui_planscreen_covered)
        plan.totalCents == 0L -> stringResource(R.string.ui_planscreen_no_target)
        plan.dueCents + plan.goalCents == 0L ->
            stringResource(R.string.ui_planscreen_gas_food)
        plan.allowanceCents == 0L ->
            stringResource(R.string.ui_planscreen_bills_and_goals)
        else -> stringResource(R.string.ui_planscreen_bills_and_gas_food)
    }
    val shortfallDescription = if (plan.isNight) {
        stringResource(
            R.string.ui_planscreen_left_for,
            Money.format(plan.shortfallCents),
            label,
        )
    } else {
        state
    }
    val detailsDescription = stringResource(
        if (expanded) R.string.ui_planscreen_hide_details_for
        else R.string.ui_planscreen_details_for,
        label,
    )
    val expandedState = stringResource(
        if (expanded) R.string.ui_planscreen_expanded
        else R.string.ui_planscreen_collapsed,
    )
    val detailsLabel = stringResource(
        if (expanded) R.string.ui_planscreen_hide_details
        else R.string.ui_planscreen_details,
    )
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
                        stringResource(R.string.ui_planscreen_shift_window, shiftWindow),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (plan.rolledCents > 0L) {
                    Text(
                        text = stringResource(
                            R.string.ui_planscreen_includes_carried,
                            Money.format(plan.rolledCents),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Column(
                horizontalAlignment = Alignment.End,
                modifier = Modifier.semantics {
                    contentDescription = shortfallDescription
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
                    Text(
                        stringResource(R.string.ui_planscreen_left),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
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
                    contentDescription = detailsDescription
                    stateDescription = expandedState
                },
            ) {
                Text(detailsLabel)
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
                        Text(
                            stringResource(R.string.ui_planscreen_no_bill_shares),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    } else {
                        plan.funded.forEach { share ->
                            val due = share.dueDate?.let { day ->
                                if (share.dueTime != null) {
                                    stringResource(
                                        R.string.ui_planscreen_due_at_lower,
                                        Dates.short(day),
                                        Dates.clockLabel(share.dueTime),
                                    )
                                } else {
                                    stringResource(R.string.ui_planscreen_due_lower, Dates.short(day))
                                }
                            } ?: stringResource(R.string.ui_planscreen_no_due_date)
                            Text(
                                stringResource(
                                    R.string.ui_planscreen_share_left,
                                    share.itemName,
                                    Money.format((share.cents - share.coveredCents).coerceAtLeast(0L)),
                                    due,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    if (plan.allowanceCents > 0L) {
                        Text(
                            stringResource(
                                R.string.ui_planscreen_gas_food_amount,
                                Money.format(plan.allowanceCents),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (plan.goalCents > 0L) {
                        Text(
                            stringResource(
                                R.string.ui_planscreen_goal_amount,
                                Money.format(plan.goalCents),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (plan.coveredCents > 0L) {
                        Text(
                            stringResource(
                                R.string.ui_planscreen_covered_by_balances,
                                Money.format(plan.coveredCents),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        if (!isLast) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        }
    }
}

private fun nightWindowLabel(state: AppState, date: LocalDate, nextDaySuffix: String): String {
    val window = state.settings.shiftWindowFor(date)
    val start = LocalTime.of(window.startMinuteOfDay / 60, window.startMinuteOfDay % 60)
    val end = LocalTime.of(window.endMinuteOfDay / 60, window.endMinuteOfDay % 60)
    return "${Dates.clockLabel(start)}–${Dates.clockLabel(end)}" +
        if (end.isBefore(start)) nextDaySuffix else ""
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
    val whatIfBillName = stringResource(R.string.ui_planscreen_what_if_bill_name)
    val billState = if (billCents != null && billCents > 0L) {
        state.copy(
            items = state.items + BudgetItem(
                id = "what-if-bill",
                name = whatIfBillName,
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
            Text(
                stringResource(R.string.ui_planscreen_what_if),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(R.string.ui_planscreen_what_if_intro),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            DraftMoneyField(
                label = stringResource(R.string.ui_planscreen_one_time_bill),
                value = billText,
                onValueChange = { billText = it },
            )
            if (billCents != null && billCents > 0L) {
                Spacer(Modifier.height(6.dp))
                KeyValueRow(
                    stringResource(R.string.ui_planscreen_tonight_with_it),
                    "${Money.format(billTarget.totalCents)} " +
                        "(${Money.signed(billTarget.totalCents - target.totalCents)})",
                    valueColor = MaterialTheme.colorScheme.primary,
                )
                KeyValueRow(
                    stringResource(R.string.ui_planscreen_this_week),
                    "${Money.format(billTarget.weekSummary.targetCents)} " +
                        "(${Money.signed(billTarget.weekSummary.targetCents - target.weekSummary.targetCents)})",
                )
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 12.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
            )
            Text(
                stringResource(R.string.ui_planscreen_add_a_night),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                stringResource(R.string.ui_planscreen_add_night_intro),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            if (eligibleNights.isEmpty()) {
                Text(
                    stringResource(R.string.ui_planscreen_no_rest_day),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    eligibleNights.forEach { date ->
                        FilterChip(
                            selected = pickedNight == date,
                            onClick = { pickedNightKey = Dates.key(date) },
                            label = {
                                Text(
                                    if (date == today) stringResource(R.string.ui_planscreen_tonight)
                                    else Dates.short(date),
                                )
                            },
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
                    Text(
                        stringResource(R.string.ui_planscreen_add_an_hour),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        stringResource(R.string.ui_planscreen_add_an_hour_intro),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val extraHourDescription = stringResource(
                    R.string.ui_planscreen_preview_extra_hour_description,
                )
                Switch(
                    checked = previewHour,
                    onCheckedChange = { previewHour = it },
                    modifier = Modifier.semantics {
                        contentDescription = extraHourDescription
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

/**
 * A quick price check: type what something costs and read what it asks of this week without
 * touching the budget. Hours come only from the driver's own logged shifts; nothing is saved.
 */
@Composable
private fun AffordCheckCard(state: AppState, target: TargetResult) {
    var amountText by rememberSaveable { mutableStateOf("") }
    val amountCents = Money.parseToCents(amountText)
    val actualNow = remember {
        java.time.LocalDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.MINUTES)
    }
    val evidence = remember(state, target.today) { WhatIfExtra.evidence(state, target.today) }
    val reading = remember(state, target, amountCents, actualNow) {
        amountCents?.takeIf { it > 0L }?.let { amount ->
            AffordCheck.read(state, target, amount, actualNow.toLocalTime(), actualNow)
        }
    }
    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                stringResource(R.string.ui_planscreen_afford_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(R.string.ui_planscreen_afford_intro),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            DraftMoneyField(
                label = stringResource(R.string.ui_planscreen_afford_amount),
                value = amountText,
                onValueChange = { amountText = it },
            )
            if (reading != null) {
                Spacer(Modifier.height(6.dp))
                val minutes = reading.minutesAtLoggedRate
                if (minutes != null) {
                    KeyValueRow(
                        stringResource(R.string.ui_planscreen_afford_minutes),
                        stringResource(
                            R.string.ui_planscreen_afford_minutes_value,
                            Feasibility.duration(minutes),
                            Money.format(evidence.ratePerHourCents),
                        ),
                    )
                } else {
                    Text(
                        stringResource(R.string.ui_planscreen_afford_learning),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (reading.nightsAhead > 0) {
                    KeyValueRow(
                        stringResource(R.string.ui_planscreen_afford_nights),
                        if (reading.nightsAhead == 1) {
                            stringResource(
                                R.string.ui_planscreen_afford_nights_one,
                                Money.format(reading.perNightCents),
                            )
                        } else {
                            stringResource(
                                R.string.ui_planscreen_afford_nights_value,
                                reading.nightsAhead,
                                Money.format(reading.perNightCents),
                            )
                        },
                    )
                } else {
                    Text(
                        stringResource(R.string.ui_planscreen_afford_no_nights),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                KeyValueRow(
                    stringResource(R.string.ui_planscreen_afford_week),
                    "${Money.format(reading.weekTargetBeforeCents)} → " +
                        "${Money.format(reading.weekTargetAfterCents)} " +
                        "(${Money.signed(reading.weekTargetDeltaCents)})",
                    valueColor = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

/** Target and hours before and after one extra night, plus what the driver's own rate says it pays. */
@Composable
private fun WhatIfNightPreview(reading: ExtraNightReading) {
    KeyValueRow(
        stringResource(R.string.ui_planscreen_next_seven_days),
        "${Money.format(reading.baselineWeekTargetCents)} → " +
            "${Money.format(reading.withNightWeekTargetCents)} " +
            "(${Money.signed(reading.weekTargetDeltaCents)})",
        valueColor = MaterialTheme.colorScheme.primary,
    )
    KeyValueRow(
        stringResource(R.string.ui_planscreen_driving_hours),
        "${Feasibility.duration(reading.baselineWeekMinutes)} → " +
            "${Feasibility.duration(reading.withNightWeekMinutes)} " +
            "(${signedDuration(reading.weekMinutesDelta)})",
    )
    val addedNights = reading.withNightNightsLeft - reading.baselineNightsLeft
    if (addedNights > 0) {
        Text(
            stringResource(
                R.string.ui_planscreen_one_more_night,
                Feasibility.duration(reading.extraMinutes),
            ),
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
            stringResource(R.string.ui_planscreen_no_shift_can_grow),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    KeyValueRow(
        stringResource(R.string.ui_planscreen_next_seven_days),
        "${Money.format(reading.baselineWeekTargetCents)} → " +
            "${Money.format(reading.withHourWeekTargetCents)} " +
            "(${Money.signed(reading.weekTargetDeltaCents)})",
        valueColor = MaterialTheme.colorScheme.primary,
    )
    KeyValueRow(
        stringResource(R.string.ui_planscreen_driving_hours),
        "${Feasibility.duration(reading.baselineWeekMinutes)} → " +
            "${Feasibility.duration(reading.withHourWeekMinutes)} " +
            "(${signedDuration(reading.weekMinutesDelta)})",
    )
    Text(
        stringResource(
            R.string.ui_planscreen_one_more_hour,
            reading.nightsExtended,
            if (reading.nightsExtended == 1) "" else "s",
        ),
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
            stringResource(R.string.ui_planscreen_not_enough_history),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    val nights = stringResource(
        R.string.ui_planscreen_nights_count,
        evidence.nights,
        if (evidence.nights == 1) "" else "s",
    )
    Text(
        stringResource(
            R.string.ui_planscreen_evidence_line,
            nights,
            Money.format(evidence.ratePerHourCents),
            Money.format(expectedExtraCents),
            Feasibility.duration(extraMinutes),
        ),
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
    val deletedQuestTemplate = stringResource(R.string.ui_planscreen_deleted_quest)

    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                stringResource(R.string.ui_planscreen_quests_bonuses),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(R.string.ui_planscreen_quests_intro),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            if (state.quests.isEmpty()) {
                Text(
                    stringResource(R.string.ui_planscreen_no_quests),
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
                                stringResource(
                                    R.string.ui_planscreen_quest_done,
                                    Money.format(quest.bonusCents),
                                )
                            } else {
                                stringResource(
                                    R.string.ui_planscreen_quest_progress,
                                    quest.ridesDone,
                                    quest.ridesTarget,
                                    Money.format(quest.perRideBonusCents),
                                    Money.format(quest.bonusCents),
                                )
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
                        onUndo(
                            String.format(Locale.getDefault(), deletedQuestTemplate, quest.title),
                            { actions.addQuest(quest) },
                        )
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
            Column(
                modifier = Modifier.scrollDialogContent(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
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
                    label = stringResource(R.string.ui_planscreen_bonus),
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
                        stringResource(R.string.ui_planscreen_no_gig_app),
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
    val weekday = date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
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
            Text(
                stringResource(R.string.ui_planscreen_which_nights_pay),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(R.string.ui_planscreen_week_plan_intro),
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
                                    night.off -> stringResource(R.string.ui_planscreen_time_off)
                                    night.skipped -> stringResource(R.string.ui_planscreen_skipped)
                                    else -> stringResource(R.string.ui_planscreen_rest_day)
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
                stringResource(
                    R.string.ui_planscreen_scheduled_expected,
                    Money.format(plan.expectedCents),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (plan.hasSwap) {
                val weakest = plan.weakest
                val alternative = plan.alternative
                if (weakest != null && alternative != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(
                            R.string.ui_planscreen_swap_nights,
                            dayLabel(weakest.date),
                            dayLabel(alternative.date),
                            Money.format(plan.gainCents),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            if (plan.learning) {
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.ui_planscreen_fewer_than_four),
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
            Text(
                stringResource(R.string.ui_planscreen_next_days, reading.days),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(R.string.ui_planscreen_horizon_intro),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (reading.isEmpty) {
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.ui_planscreen_nothing_due, reading.days),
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
                stringResource(
                    R.string.ui_planscreen_horizon_total,
                    Money.format(reading.totalCents),
                    Dates.short(reading.rows.last().date),
                    Money.format(reading.rows.last().runningCents),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
            if (reading.perNightCents > 0L) {
                Text(
                    stringResource(
                        R.string.ui_planscreen_horizon_per_night,
                        reading.nightsLeft,
                        if (reading.nightsLeft == 1) "" else "s",
                        Money.format(reading.perNightCents),
                    ),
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
    val deletedGoalTemplate = stringResource(R.string.ui_planscreen_deleted_goal)
    // One reading of the goals, split into the ones still being built and the finished ones.
    val all = remember(state, target.today) { Goals.all(state, target.today) }
    val goals = all.filterNot { it.closed }
    val finished = all.filter { it.closed }

    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.ui_planscreen_goals),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { adding = true }) { Text(stringResource(R.string.ui_ideacards_add)) }
            }
            Text(
                stringResource(R.string.ui_planscreen_goals_intro),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (goals.isEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.ui_planscreen_no_goals),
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
                        onUndo(
                            String.format(Locale.getDefault(), deletedGoalTemplate, progress.goal.name),
                        ) { actions.addGoal(progress.goal) }
                    }) {
                        Text(stringResource(R.string.ui_dialogs_remove))
                    }
                }
                GaugeBar(
                    progress = progress.progress,
                    label = stringResource(
                        R.string.ui_planscreen_goal_saved,
                        Money.format(progress.targetCents),
                    ),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(
                        R.string.ui_planscreen_goal_progress,
                        Money.format(progress.savedCents),
                        Money.format(progress.targetCents),
                        progress.nights,
                        if (progress.nights == 1) "" else "s",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                when {
                    progress.done -> Text(
                        stringResource(R.string.ui_planscreen_goal_reached),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )

                    progress.hasRate -> {
                        Text(
                            stringResource(
                                R.string.ui_planscreen_goal_nights_needed,
                                progress.nightsNeeded ?: 0,
                                if (progress.nightsNeeded == 1) "" else "s",
                                Money.format(progress.perNightCents),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        val days = progress.daysLeft
                        if (days != null) {
                            Text(
                                text = if (days < 0) {
                                    stringResource(R.string.ui_planscreen_goal_date_passed)
                                } else {
                                    stringResource(
                                        R.string.ui_planscreen_goal_days_left,
                                        days,
                                        if (days == 1L) "" else "s",
                                    ) + (progress.nightsAvailable?.let {
                                        stringResource(
                                            R.string.ui_planscreen_goal_days_left_nights,
                                            it,
                                            if (it == 1) "" else "s",
                                        )
                                    } ?: "")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (progress.behind == true) {
                            Text(
                                stringResource(R.string.ui_planscreen_goal_behind),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }

                    else -> Text(
                        stringResource(R.string.ui_planscreen_goal_no_history),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (progress.goal.countInTarget && !progress.done) {
                    Text(
                        if (progress.askPerNightCents > 0L) {
                            stringResource(
                                R.string.ui_planscreen_goal_in_tonight,
                                Money.format(progress.askPerNightCents),
                            )
                        } else {
                            stringResource(R.string.ui_planscreen_goal_counted_when_ready)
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
                    stringResource(R.string.ui_planscreen_finished),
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
