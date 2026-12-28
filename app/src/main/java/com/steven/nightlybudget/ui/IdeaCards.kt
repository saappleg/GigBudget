package com.steven.nightlybudget.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.BackhaulReading
import com.steven.nightlybudget.domain.BreakEven
import com.steven.nightlybudget.domain.BreakEvenReading
import com.steven.nightlybudget.domain.Coach
import com.steven.nightlybudget.domain.Fuel
import com.steven.nightlybudget.domain.IdleReading
import com.steven.nightlybudget.domain.Policy
import com.steven.nightlybudget.domain.RateTrendReading
import com.steven.nightlybudget.domain.TripMixReading
import com.steven.nightlybudget.domain.WeekdayReading
import com.steven.nightlybudget.domain.BudgetItem
import com.steven.nightlybudget.domain.CarCost
import com.steven.nightlybudget.domain.CarCostKind
import com.steven.nightlybudget.domain.CarLedger
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.NightCurveReading
import com.steven.nightlybudget.domain.NightOff
import com.steven.nightlybudget.domain.NightOffReading
import com.steven.nightlybudget.domain.PayoutCheck
import com.steven.nightlybudget.domain.Payout
import com.steven.nightlybudget.domain.Recurrence
import com.steven.nightlybudget.domain.Schedule
import com.steven.nightlybudget.domain.Tax
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import androidx.compose.ui.res.stringResource
import com.steven.nightlybudget.R

/**
 * The tax envelope. It is the driver's own percentage of what has landed since the last estimated
 * payment, and nothing here is advice: no bracket, no deduction, no state guessed at. The one tap
 * turns the figure into an ordinary bill, which is how a tax payment joins the nightly number.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TaxCard(state: AppState, today: LocalDate, actions: AppActions) {
    val reading = remember(state, today) { Tax.reading(state, today) }
    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("Tax envelope", style = MaterialTheme.typography.titleMedium)
            Text(
                "Hold back a share of what you have earned since the last estimated payment. " +
                    "Your own rate — the app does not guess a bracket.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0, 10, 15, 20, 25, 30).forEach { percent ->
                    FilterChip(
                        selected = reading.percent == percent,
                        onClick = { actions.setTaxPercent(percent) },
                        label = { Text(if (percent == 0) "Off" else "$percent%") },
                    )
                }
            }
            if (!reading.enabled) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Off. Pick a rate and the next deadline is worked out from the payments you already make.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }
            Spacer(Modifier.height(10.dp))
            KeyValueRow("Earned ${reading.periodLabel}", Money.format(reading.grossCents))
            KeyValueRow(
                "Hold back ${reading.percent}%",
                Money.format(reading.setAsideCents),
                MaterialTheme.colorScheme.primary,
            )
            KeyValueRow("Next payment", Dates.withYear(reading.dueDate))
            if (reading.setAsideCents > 0L) {
                Text(
                    text = if (reading.nightsUntilDue > 0) {
                        "That is ${Money.format(reading.perNightCents)} a night over the " +
                            "${reading.nightsUntilDue} driving night" +
                            "${if (reading.nightsUntilDue == 1) "" else "s"} before then."
                    } else {
                        "No driving nights left before it: this one has to come out of what is already in hand."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        actions.addItem(
                            BudgetItem(
                                id = UUID.randomUUID().toString(),
                                name = "Estimated tax",
                                amountCents = reading.setAsideCents,
                                dueDate = Dates.key(reading.dueDate),
                                recurrence = Recurrence.ONE_TIME,
                            ),
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Add a bill for ${Money.format(reading.setAsideCents)}") }
            } else {
                Text(
                    "Nothing earned in this window yet, so there is nothing to hold back.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * The one place to plan nights off, single night or a range, priced before they are taken. It asks
 * the same engine that builds the nightly number to build it again with those dates planned off, so
 * the answer cannot disagree with the plan.
 *
 * A planned night off is not a missed night: the bills spread over the nights left, and a whole week
 * off carries nothing into the next. A night already missed is a skip — the week strip above keeps
 * its own Skip and Restore for that.
 */
@Composable
fun NightsOffCard(state: AppState, today: LocalDate, actions: AppActions) {
    val suggested = remember(state.timeOff, today) {
        Schedule.nextNight(state, today.plusDays(1)) ?: today.plusDays(1)
    }
    var from by remember { mutableStateOf(suggested) }
    var to by remember { mutableStateOf(suggested) }
    val actualNow = java.time.LocalDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.MINUTES)
    val reading = remember(state, from, to, today, actualNow) {
        NightOff.readRange(state, today, from, to, actualNow.toLocalTime(), actualNow)
    }
    val range = from != to
    val days = remember(state.timeOff) {
        state.timeOff.mapNotNull { Dates.parse(it) }.sorted()
    }
    val fromKey = Dates.key(from)

    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("Nights off", style = MaterialTheme.typography.titleMedium)
            Text(
                "Price a night or a range before you take it off. A planned night off is not a missed " +
                    "night: the week's bills spread over the nights left, and a whole week off carries " +
                    "nothing into the next. A night you missed is a skip — use Skip on that day above.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            DatePickerRow(
                label = "From",
                date = from,
                onDateSelected = {
                    from = it
                    if (to.isBefore(it)) to = it
                },
            )
            Spacer(Modifier.height(6.dp))
            DatePickerRow(
                label = "To",
                date = to,
                supporting = if (range) null else "Same as From for one night.",
                onDateSelected = {
                    if (it.isBefore(from)) from = it
                    to = it
                },
            )
            Spacer(Modifier.height(10.dp))
            NightOffLines(reading, from, to)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { actions.setTimeOff(from, to, true) },
                    enabled = reading.isNight,
                    modifier = Modifier.weight(1f),
                ) { Text(if (range) "Take them off" else "Take it off") }
                when {
                    !range && fromKey in state.skipped -> OutlinedButton(
                        onClick = { actions.setSkipped(from, false) },
                        modifier = Modifier.weight(1f),
                    ) { Text(stringResource(R.string.ui_ideacards_restore)) }
                    !range && fromKey in state.timeOff -> OutlinedButton(
                        onClick = { actions.setTimeOff(from, from, false) },
                        modifier = Modifier.weight(1f),
                    ) { Text(stringResource(R.string.ui_ideacards_drive_it)) }
                    days.isNotEmpty() -> OutlinedButton(
                        onClick = { actions.setTimeOff(days.first(), days.last(), false) },
                        modifier = Modifier.weight(1f),
                    ) { Text(stringResource(R.string.ui_components_clear)) }
                }
            }
            if (days.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                // A range is only honest when every date between the ends is off; separate days are
                // counted rather than implied into one span.
                val contiguous = java.time.temporal.ChronoUnit.DAYS.between(days.first(), days.last()) ==
                    days.size - 1L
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

@Composable
private fun NightOffLines(reading: NightOffReading, from: LocalDate, to: LocalDate) {
    val range = from != to
    if (reading.alreadyOff) {
        Text(
            if (range) {
                "${Dates.short(from)} – ${Dates.short(to)} are already not nights, so the plan " +
                    "reads the same either way."
            } else {
                "${Dates.short(reading.date)} is already not a night, so the plan reads the same either way."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    KeyValueRow("Tonight", Money.format(reading.baselineTonightCents))
    KeyValueRow(
        if (range) "Tonight with them off" else "Tonight without it",
        Money.format(reading.withoutTonightCents),
        MaterialTheme.colorScheme.primary,
    )
    KeyValueRow(
        "This week",
        "${Money.format(reading.baselineWeekCents)} → ${Money.format(reading.withoutWeekCents)}",
    )
    KeyValueRow(
        if (range) "A night after" else "A night",
        "${Money.format(reading.baselinePerNightCents)} → " +
            "${Money.format(reading.withoutPerNightCents)} " +
            "(${Money.signed(reading.withoutPerNightCents - reading.baselinePerNightCents)})",
        MaterialTheme.colorScheme.primary,
    )
    Text(
        text = when {
            reading.costsNothing ->
                if (range) {
                    "The week already had enough nights: taking them off costs the plan nothing."
                } else {
                    "The week already had enough nights: taking it off costs the plan nothing."
                }
            reading.extraPerNightCents > 0L ->
                "The ${reading.withoutNightsLeft} nights left would each carry " +
                    "${Money.format(reading.extraPerNightCents)} more."
            else ->
                "The week still asks for ${Money.format(reading.withoutWeekCents)} over " +
                    "${reading.withoutNightsLeft} nights."
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

/** The car's own ledger: what it actually needed, when, and what that has come to per mile. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CarLedgerCard(state: AppState, today: LocalDate, actions: AppActions) {
    val reading = remember(state.carCosts, state.shifts, state.settings, today) {
        CarLedger.read(state, today)
    }
    var adding by remember { mutableStateOf(false) }
    val summary = when {
        !reading.hasReading -> "No costs logged in the last ${reading.months} months"
        reading.hasMiles -> "${Money.format(reading.totalCents)} in ${reading.months} months · " +
            "${Money.format(reading.perMileCents)}/mi" +
            if (reading.aboveEstimate) " · above plan" else ""
        else -> "${Money.format(reading.totalCents)} in ${reading.months} months · add miles for per-mile cost"
    }

    ExpandablePanel(
        title = "Car cost history",
        summary = summary,
        initiallyExpanded = reading.aboveEstimate,
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Repairs and other costs",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { adding = true }) { Text(stringResource(R.string.ui_dialogs_add_cost)) }
            }
            Text(
                "Repairs, tyres, insurance, the renewal that is never on time. Kept as rows so the " +
                    "cost of a mile is measured rather than assumed.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!reading.hasReading) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Nothing logged in the last ${reading.months} months.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(
                    "Last ${reading.months} mo",
                    Money.format(reading.totalCents),
                    Modifier.weight(1f),
                )
                StatTile("A month", Money.format(reading.perMonthCents), Modifier.weight(1f))
            }
            if (reading.hasMiles) {
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatTile(
                        "A mile",
                        "${Money.format(reading.perMileCents)}",
                        Modifier.weight(1f),
                    )
                    StatTile(
                        "A night",
                        Money.format(reading.perNightCents),
                        Modifier.weight(1f),
                    )
                }
                Text(
                    text = if (reading.estimatedPerMileCents <= 0L) {
                        "Add the yearly upkeep in Settings → The car to compare this with a plan."
                    } else if (reading.aboveEstimate) {
                        "Measured ${Money.format(reading.perMileCents)} a mile against a planned " +
                            "${Money.format(reading.estimatedPerMileCents)}: the car is costing more than the plan."
                    } else {
                        "Measured ${Money.format(reading.perMileCents)} a mile against a planned " +
                            "${Money.format(reading.estimatedPerMileCents)}: the plan is holding."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (reading.aboveEstimate) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
            reading.byKind.forEach { total ->
                KeyValueRow(total.label, Money.format(total.cents))
            }
            Spacer(Modifier.height(8.dp))
            reading.rows.forEach { cost ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            cost.label,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                        Text(
                            "${Dates.short(cost.day ?: today)} · ${cost.kind.label}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(Money.format(cost.cents), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = { actions.deleteCarCost(cost.id) }) { Text(stringResource(R.string.ui_dialogs_remove)) }
                }
            }
        }
    }

    if (adding) {
        CarCostDialog(
            today = today,
            onDismiss = { adding = false },
            onSubmit = { cost ->
                actions.addCarCost(cost)
                adding = false
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CarCostDialog(
    today: LocalDate,
    onDismiss: () -> Unit,
    onSubmit: (CarCost) -> Unit,
) {
    var label by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(CarCostKind.REPAIR) }
    var date by remember { mutableStateOf(today) }
    val cents = Money.parseToCents(amount)
    val valid = cents != null && cents > 0L

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_ideacards_add_a_car_cost)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                BudgetField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text(stringResource(R.string.ui_dialogs_what_for)) },
                    placeholder = { Text(stringResource(R.string.ui_ideacards_front_brakes)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CarCostKind.entries.forEach { option ->
                        FilterChip(
                            selected = kind == option,
                            onClick = { kind = option },
                            label = { Text(option.label) },
                        )
                    }
                }
                DraftMoneyField(
                    label = "Cost",
                    value = amount,
                    onValueChange = { amount = it },
                )
                DatePickerRow(label = "When", date = date, onDateSelected = { date = it })
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    onSubmit(
                        CarCost(
                            id = UUID.randomUUID().toString(),
                            date = Dates.key(date),
                            label = label.trim().ifBlank { kind.label },
                            cents = cents ?: 0L,
                            kind = kind,
                        ),
                    )
                },
            ) { Text(stringResource(R.string.ui_ideacards_add)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
    )
}

/**
 * What each platform said it paid, against what the nights recorded for it. A payout is a transfer,
 * not new money, so this never touches a balance: it is the check that the two numbers agree.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PayoutCard(state: AppState, today: LocalDate, actions: AppActions) {
    val reading = remember(state.shifts, state.payouts, state.backupRepayments, state.settings.payoutDay, today) {
        PayoutCheck.read(state, today)
    }
    // A payout row is a reading of an app this driver still works; one switched off keeps its
    // history in the document but no longer holds a row here.
    val platforms = state.platforms()
    var adding by remember { mutableStateOf(false) }
    val summary = when {
        !reading.hasReading -> "No landed payout data · add one when a transfer arrives"
        reading.hasMismatch -> "Difference ${Money.signed(reading.varianceCents)} · " +
            "${reading.weeks} pay weeks · ${reading.rangeLabel}"
        else -> if (reading.withheldCents > 0L) {
            "Earned, landed and withheld agree · ${reading.weeks} pay weeks · ${reading.rangeLabel}"
        } else {
            "Earned and landed totals agree · ${reading.weeks} pay weeks · ${reading.rangeLabel}"
        }
    }

    ExpandablePanel(
        title = "Payout history",
        summary = summary,
        initiallyExpanded = reading.hasMismatch,
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Compare night earnings with transfers",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { adding = true }) { Text(stringResource(R.string.ui_ideacards_add_payout)) }
            }
            Text(
                "One row per transfer that actually reached an account. Read against the nights, it " +
                    "shows a payout that came in light. A backup repayment withheld from a payout counts " +
                    "beside the transfer.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "The last ${reading.weeks} pay weeks · ${reading.rangeLabel}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!reading.hasReading) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "No platform nights or payouts in this window yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }
            Spacer(Modifier.height(10.dp))
            reading.rows.filter { it.platform in platforms }.forEach { row ->
                if (!row.hasReading) return@forEach
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(row.platform.label, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "${Money.format(row.earnedCents)} from ${row.nights} night" +
                                "${if (row.nights == 1) "" else "s"} · " +
                                "${Money.format(row.paidCents)} landed" +
                                (if (row.payouts > 0) " (${row.payouts} transfer${if (row.payouts == 1) "" else "s"})" else "") +
                                (if (row.withheldCents > 0L) " · ${Money.format(row.withheldCents)} withheld for backup" else ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = when {
                            row.settled -> "Agrees"
                            row.varianceCents > 0L -> "${Money.format(row.shortCents)} not landed"
                            else -> "${Money.format(row.overCents)} more than recorded"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (row.settled) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.End,
                    )
                }
                Spacer(Modifier.height(4.dp))
            }
            if (reading.payouts.isNotEmpty() || reading.withheldCents > 0L) {
                Spacer(Modifier.height(6.dp))
                if (reading.payouts.isNotEmpty()) {
                    KeyValueRow("Landed in all", Money.format(reading.paidCents))
                }
                if (reading.withheldCents > 0L) {
                    KeyValueRow("Backup repaid from payouts", Money.format(reading.withheldCents))
                }
                reading.payouts.filter { it.platform in platforms }.take(6).forEach { payout ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${Dates.short(payout.day ?: today)} · ${payout.platform.label}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Text(Money.format(payout.cents), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { actions.deletePayout(payout.id) }) { Text(stringResource(R.string.ui_dialogs_remove)) }
                    }
                }
            }
        }
    }

    if (adding) {
        PayoutDialog(
            today = today,
            platforms = platforms,
            onDismiss = { adding = false },
            onSubmit = { payout ->
                actions.addPayout(payout)
                adding = false
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PayoutDialog(
    today: LocalDate,
    platforms: List<Account>,
    onDismiss: () -> Unit,
    onSubmit: (Payout) -> Unit,
) {
    var amount by remember { mutableStateOf("") }
    var platform by remember(platforms) {
        mutableStateOf(platforms.firstOrNull() ?: Account.UBER)
    }
    var date by remember { mutableStateOf(today) }
    val cents = Money.parseToCents(amount)
    val valid = cents != null && cents > 0L && platforms.isNotEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_ideacards_payout_landed)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    platforms.forEach { option ->
                        FilterChip(
                            selected = platform == option,
                            onClick = { platform = option },
                            label = { Text(option.label) },
                        )
                    }
                }
                DraftMoneyField(
                    label = "Amount that landed",
                    value = amount,
                    onValueChange = { amount = it },
                    supporting = "What the transfer actually said, not what the app expected.",
                )
                DatePickerRow(label = "Landed", date = date, onDateSelected = { date = it })
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    onSubmit(
                        Payout(
                            id = UUID.randomUUID().toString(),
                            date = Dates.key(date),
                            platform = platform,
                            cents = cents ?: 0L,
                        ),
                    )
                },
            ) { Text(stringResource(R.string.ui_ideacards_add)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
    )
}

/**
 * How the night pays as it runs: each clock hour read across the nights that carried timed fares.
 * The hours card says when to start; this says when the money stops arriving.
 */
@Composable
fun NightCurveCard(reading: NightCurveReading) {
    if (!reading.hasReading) return
    val shown = reading.points.filter { it.hasMoney }
    val peak = shown.maxOfOrNull { it.perNightCents } ?: 0L
    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("When the night pays", style = MaterialTheme.typography.titleMedium)
            Text(
                "The same timed fares read hour by hour from your usual start, so the last hour that " +
                    "still earns its keep is a measurement rather than a habit.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            shown.forEach { point ->
                val fraction = if (peak <= 0L) 0f else point.perNightCents.toFloat() / peak
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        hourLabel(point.hour),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(62.dp),
                    )
                    Box(
                        Modifier
                            .weight(1f)
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                                .fillMaxHeight()
                                .background(
                                    if (point.hour == reading.bestHour) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                                ),
                        )
                    }
                    Text(
                        Money.format(point.perNightCents),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.width(74.dp),
                        textAlign = TextAlign.End,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            reading.bestHour?.let { hour ->
                KeyValueRow("Best hour", "${hourLabel(hour)} · ${Money.format(reading.peakCents)} a night")
            }
            reading.lastPayingHour?.let { hour ->
                KeyValueRow("Still pays until", hourLabel(hour))
            }
            Text(
                text = when {
                    reading.lastPayingHour == null ->
                        "No hour clears ${Money.format(reading.thresholdCents)} a night: every hour is below the floor."
                    reading.afterLastPayingCents <= 0L ->
                        "Nothing arrives after ${hourLabel(reading.lastPayingHour)} in the nights logged."
                    else ->
                        "${Money.format(reading.afterLastPayingCents)} arrived after " +
                            "${hourLabel(reading.lastPayingHour)} — " +
                            "${(reading.lateShare * 100).toInt()}% of the night's money."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                "Floor: ${Money.format(reading.thresholdCents)} an hour · " +
                    "${reading.timedNights} night${if (reading.timedNights == 1) "" else "s"} with timed fares",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * The empty drive home. The ping prices the miles it shows; a trip that ends far from the patch the
 * driver works is only worth what it pays over the leg back, and this counts the offers that looked
 * fine until that leg was in the arithmetic.
 */
@Composable
fun BackhaulCard(reading: BackhaulReading) {
    if (!reading.hasReading) return
    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("The drive home", style = MaterialTheme.typography.titleMedium)
            Text(
                "A trip that ends far from where you work leaves an empty car to bring back. These " +
                    "are the offers that recorded that leg.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(
                    "On the ping",
                    "${Money.format(reading.paidPerMileCents)}/mi",
                    Modifier.weight(1f),
                )
                StatTile(
                    "Really paid",
                    "${Money.format(reading.realPerMileCents)}/mi",
                    Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(
                    "Empty miles",
                    "${Coach.tenthsToMiles(reading.returnMilesTenths)} mi",
                    Modifier.weight(1f),
                )
                StatTile(
                    "Of the miles",
                    "${(reading.emptyShare * 100).toInt()}%",
                    Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(8.dp))
            KeyValueRow("Offers with a way back", "${reading.count}")
            KeyValueRow(
                "Cleared the floor only on the ping",
                "${reading.fallenBelow}",
                if (reading.fallenBelow > 0) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                reading.headline,
                style = MaterialTheme.typography.bodySmall,
                color = if (reading.fallenBelow > 0) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.primary,
            )
            Text(
                "Floor: ${Money.format(reading.floor.minPerMileCents)}/mi · " +
                    "${Money.format(reading.floor.minPerHourCents)}/hr · pickup ≤ " +
                    "${reading.floor.maxPickupMinutes} min",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Time on the clock that no trip paid for. The waiting between pings is the one cost a driver can
 * change by choosing when and where to sit, and it is invisible in a night's gross.
 */
@Composable
fun IdleCard(reading: IdleReading) {
    if (!reading.hasReading) return
    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("The waiting between pings", style = MaterialTheme.typography.titleMedium)
            Text(
                "The clock against the trips, from the nights whose offers were logged. The waiting " +
                    "between pings is real time in the car, and it is what turns a trip rate into a " +
                    "night rate.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(
                    "On the clock",
                    minutesLabel(reading.onlineMinutes),
                    Modifier.weight(1f),
                )
                StatTile(
                    "On a trip",
                    minutesLabel(reading.tripMinutes),
                    Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(
                    "Engaged",
                    "${(reading.engagedShare * 100).toInt()}%",
                    Modifier.weight(1f),
                )
                StatTile(
                    "Waiting costs",
                    "${Money.format(reading.waitingPerHourCents)}/hr",
                    Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(8.dp))
            KeyValueRow("Paid an hour on the clock", Money.format(reading.onlinePerHourCents))
            KeyValueRow(
                "Paid an hour on a trip",
                Money.format(reading.tripPerHourCents),
                MaterialTheme.colorScheme.primary,
            )
            reading.idleLabel?.let { idle ->
                Text(
                    "$idle of the last ${reading.weeks} pay weeks paid nothing at all — " +
                        "${(100 - (reading.engagedShare * 100).toInt())}% of the time on the clock.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                "${reading.measurableNights} night" +
                    "${if (reading.measurableNights == 1) "" else "s"} with both hours and offers" +
                    (if (reading.unmeasurableNights > 0) {
                        " · ${reading.unmeasurableNights} left out because the offers outran the clock"
                    } else {
                        ""
                    }),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Whether a mile is paying less than it used to. A rate that slides a few cents a week is invisible
 * one week at a time and obvious over six, which is the whole reason to read it.
 */
@Composable
fun RateTrendCard(reading: RateTrendReading) {
    if (!reading.hasReading) return
    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("What a mile pays now", style = MaterialTheme.typography.titleMedium)
            Text(
                "Each pay week's takings over its own miles. The same effort earning less is a rate " +
                    "slide, and it shows here before it shows in the week's total.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            reading.weeks.forEach { week ->
                if (week.isEmpty) return@forEach
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        week.label,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        if (week.hasMiles) "${Money.format(week.perMileCents)}/mi" else "—",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.width(82.dp),
                        textAlign = TextAlign.End,
                    )
                    Text(
                        if (week.hasHours) "${Money.format(week.perHourCents)}/hr" else "—",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(82.dp),
                        textAlign = TextAlign.End,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            val latest = reading.latest
            KeyValueRow(
                "This week",
                if (latest == null || !latest.hasMiles) "No miles logged" else "${Money.format(latest.perMileCents)}/mi",
            )
            KeyValueRow(
                "The weeks before",
                "${Money.format(reading.earlierPerMileCents)}/mi",
            )
            Text(
                text = when {
                    !reading.falling && reading.slideCents == 0L ->
                        "A mile is paying exactly what it paid in the weeks before."
                    !reading.falling ->
                        "A mile is paying ${Money.format(reading.slideCents)} more than the weeks before."
                    reading.weeklyImpactCents > 0L ->
                        "A mile is down ${Money.format(-reading.slideCents)} on the weeks before " +
                            "(${reading.changePercent}%) — ${Money.format(reading.weeklyImpactCents)} a week " +
                            "at this week's mileage."
                    else ->
                        "A mile is down ${Money.format(-reading.slideCents)} on the weeks before " +
                            "(${reading.changePercent}%)."
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (reading.falling) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.primary,
            )
            if (reading.hasHourReading) {
                Text(
                    "An hour: ${Money.format(reading.latestPerHourCents)} now against " +
                        "${Money.format(reading.earlierPerHourCents)} before " +
                        "(${Money.signed(reading.hourSlideCents)}).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * Which night of the week pays a mile. The plan ranks nights in dollars, which flatters the long
 * Saturday; the same nights read per mile and per hour say which one is actually worth driving.
 */
@Composable
fun WeekdayCard(reading: WeekdayReading) {
    if (reading.rows.none { it.nights > 0 }) return
    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("Which night pays a mile", style = MaterialTheme.typography.titleMedium)
            Text(
                "Each weekday's logged nights over the last ${reading.weeks} pay weeks, per mile " +
                    "and per hour. Dollars alone flatter the long night.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            reading.rows.filter { it.nights > 0 }.forEach { day ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        day.label,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.width(46.dp),
                    )
                    Text(
                        "${day.nights} night${if (day.nights == 1) "" else "s"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        if (day.hasMiles) "${Money.format(day.perMileCents)}/mi" else "—",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.width(76.dp),
                        textAlign = TextAlign.End,
                    )
                    Text(
                        if (day.hasHours) "${Money.format(day.perHourCents)}/hr" else "—",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(76.dp),
                        textAlign = TextAlign.End,
                    )
                }
            }
            val best = reading.best
            val worst = reading.worst
            if (best != null && worst != null && best.day != worst.day) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "${best.label} pays ${Money.format(reading.spreadCents)} a mile more than " +
                        "${worst.label}: ${Money.format(best.perMileCents)} against " +
                        "${Money.format(worst.perMileCents)}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (reading.hasHourReading) {
                Text(
                    "Best paid hour: ${Money.format(reading.bestPerHourCents)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * Which length of trip pays. The floor judges one ping; only a group of trips says that a long one
 * is habitually worth less a mile than a short one, drive home included.
 */
@Composable
fun TripMixCard(reading: TripMixReading) {
    if (!reading.hasReading) return
    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("What length of trip pays", style = MaterialTheme.typography.titleMedium)
            Text(
                "The offers you took, grouped by length and priced over the miles and minutes they " +
                    "actually took — any drive home included.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            reading.rows.forEach { band ->
                if (band.count == 0) return@forEach
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(band.band.label, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "${band.taken} taken" +
                                (if (band.declined > 0) " · ${band.declined} declined" else ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = if (!band.hasReading) {
                            "—"
                        } else if (band.returnMilesTenths > 0 || band.returnMinutes > 0) {
                            "${Money.format(band.paidPerMileCents)} → ${Money.format(band.realPerMileCents)}/mi"
                        } else {
                            "${Money.format(band.paidPerMileCents)}/mi"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.End,
                    )
                }
            }
            val best = reading.best
            if (best != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (reading.longPaysWorst) {
                        "Long trips pay the least of any length once the miles are counted — the " +
                            "drive home is eating them."
                    } else {
                        "${best.band.label} pays best a mile, at ${Money.format(best.realPerMileCents)} " +
                            "over every mile driven."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (reading.longPaysWorst) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                "${reading.offers} offer${if (reading.offers == 1) "" else "s"} logged",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * The offer floor against what a mile actually costs: fuel or charge, wear, and the tax share held
 * back on top. A floor under that line loses money on every ping it accepts.
 */
@Composable
fun BreakEvenCard(state: AppState, policy: Policy, today: LocalDate) {
    val reading: BreakEvenReading = remember(state.fillUps, state.shifts, state.settings, policy, today) {
        BreakEven.read(state, policy, today, Fuel.summary(state.fillUps).costPerMileCents)
    }
    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("Floor against the car", style = MaterialTheme.typography.titleMedium)
            Text(
                "What a mile costs, what it has to earn to cover itself once the tax share is held " +
                    "back, and what your floor asks for.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!reading.hasCost) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "No cost of a mile yet. Add the car's yearly upkeep in Settings → The car, and a " +
                        "gas car needs two full tanks with an odometer to measure the pump side.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(
                    "A mile costs",
                    Money.format(reading.costPerMileCents),
                    Modifier.weight(1f),
                )
                StatTile(
                    "Must earn",
                    Money.format(reading.requiredPerMileCents),
                    Modifier.weight(1f),
                )
                StatTile(
                    "Your floor",
                    Money.format(reading.floorPerMileCents),
                    Modifier.weight(1f),
                )
            }
            if (reading.hasHourCost) {
                Spacer(Modifier.height(8.dp))
                KeyValueRow(
                    "An hour runs " +
                        "${Coach.tenthsToMiles(reading.milesPerHourTenths)} mi",
                    Money.format(reading.costPerHourCents),
                )
                KeyValueRow(
                    "An hour must earn",
                    "${Money.format(reading.requiredPerHourCents)} · your floor " +
                        "${Money.format(reading.floorPerHourCents)}",
                    if (reading.floorClearsHour) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                reading.headline,
                style = MaterialTheme.typography.bodySmall,
                color = if (reading.belowCost) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.primary,
            )
            Text(
                text = buildString {
                    append(if (reading.electric) "Priced from the charger" else "Priced from the pump")
                    append(" · wear included")
                    if (reading.taxPercent > 0) append(" · ${reading.taxPercent}% held back")
                    if (reading.nightsMeasured > 0) {
                        append(" · ${reading.nightsMeasured} night")
                        if (reading.nightsMeasured != 1) append("s")
                        append(" with miles and hours")
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun minutesLabel(minutes: Int): String =
    if (minutes < 60) "${minutes}m" else "${minutes / 60}h ${(minutes % 60).toString().padStart(2, '0')}m"

private fun hourLabel(hour: Int): String = Dates.clockLabel(LocalTime.of(hour.coerceIn(0, 23), 0))
