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
    val estimatedTaxName = stringResource(R.string.ui_ideacards_estimated_tax)
    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                stringResource(R.string.ui_ideacards_tax_envelope),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(R.string.ui_ideacards_tax_intro),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0, 10, 15, 20, 25, 30).forEach { percent ->
                    FilterChip(
                        selected = reading.percent == percent,
                        onClick = { actions.setTaxPercent(percent) },
                        label = {
                            Text(
                                if (percent == 0) stringResource(R.string.ui_ideacards_off)
                                else "$percent%",
                            )
                        },
                    )
                }
            }
            if (!reading.enabled) {
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.ui_ideacards_tax_off_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }
            Spacer(Modifier.height(10.dp))
            KeyValueRow(
                stringResource(R.string.ui_ideacards_earned_period, reading.periodLabel),
                Money.format(reading.grossCents),
            )
            KeyValueRow(
                stringResource(R.string.ui_ideacards_hold_back_percent, reading.percent),
                Money.format(reading.setAsideCents),
                MaterialTheme.colorScheme.primary,
            )
            KeyValueRow(
                stringResource(R.string.ui_ideacards_next_payment),
                Dates.withYear(reading.dueDate),
            )
            if (reading.setAsideCents > 0L) {
                Text(
                    text = if (reading.nightsUntilDue > 0) {
                        stringResource(
                            R.string.ui_ideacards_tax_per_night,
                            Money.format(reading.perNightCents),
                            reading.nightsUntilDue,
                            if (reading.nightsUntilDue == 1) "" else "s",
                        )
                    } else {
                        stringResource(R.string.ui_ideacards_tax_no_nights)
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
                                name = estimatedTaxName,
                                amountCents = reading.setAsideCents,
                                dueDate = Dates.key(reading.dueDate),
                                recurrence = Recurrence.ONE_TIME,
                            ),
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        stringResource(
                            R.string.ui_ideacards_add_bill_for,
                            Money.format(reading.setAsideCents),
                        ),
                    )
                }
            } else {
                Text(
                    stringResource(R.string.ui_ideacards_tax_nothing_earned),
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
            Text(
                stringResource(R.string.ui_ideacards_nights_off),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(R.string.ui_ideacards_nights_off_intro),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            DatePickerRow(
                label = stringResource(R.string.ui_ideacards_from),
                date = from,
                onDateSelected = {
                    from = it
                    if (to.isBefore(it)) to = it
                },
            )
            Spacer(Modifier.height(6.dp))
            DatePickerRow(
                label = stringResource(R.string.ui_ideacards_to),
                date = to,
                supporting = if (range) null else stringResource(R.string.ui_ideacards_same_as_from),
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
                ) {
                    Text(
                        if (range) stringResource(R.string.ui_ideacards_take_them_off)
                        else stringResource(R.string.ui_ideacards_take_it_off),
                    )
                }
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
                    stringResource(
                        R.string.ui_ideacards_days_off,
                        days.size,
                        if (days.size == 1) "" else "s",
                    ) +
                        if (contiguous) {
                            stringResource(
                                R.string.ui_ideacards_days_off_range,
                                Dates.short(days.first()),
                                Dates.short(days.last()),
                            )
                        } else {
                            ""
                        },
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
                stringResource(
                    R.string.ui_ideacards_already_off_range,
                    Dates.short(from),
                    Dates.short(to),
                )
            } else {
                stringResource(
                    R.string.ui_ideacards_already_off_single,
                    Dates.short(reading.date),
                )
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    KeyValueRow(
        stringResource(R.string.ui_ideacards_tonight),
        Money.format(reading.baselineTonightCents),
    )
    KeyValueRow(
        if (range) stringResource(R.string.ui_ideacards_tonight_with_them_off)
        else stringResource(R.string.ui_ideacards_tonight_without_it),
        Money.format(reading.withoutTonightCents),
        MaterialTheme.colorScheme.primary,
    )
    KeyValueRow(
        stringResource(R.string.ui_ideacards_this_week),
        "${Money.format(reading.baselineWeekCents)} → ${Money.format(reading.withoutWeekCents)}",
    )
    KeyValueRow(
        if (range) stringResource(R.string.ui_ideacards_a_night_after)
        else stringResource(R.string.ui_ideacards_a_night),
        "${Money.format(reading.baselinePerNightCents)} → " +
            "${Money.format(reading.withoutPerNightCents)} " +
            "(${Money.signed(reading.withoutPerNightCents - reading.baselinePerNightCents)})",
        MaterialTheme.colorScheme.primary,
    )
    Text(
        text = when {
            reading.costsNothing ->
                if (range) {
                    stringResource(R.string.ui_ideacards_costs_nothing_range)
                } else {
                    stringResource(R.string.ui_ideacards_costs_nothing_single)
                }
            reading.extraPerNightCents > 0L ->
                stringResource(
                    R.string.ui_ideacards_nights_carry_more,
                    reading.withoutNightsLeft,
                    Money.format(reading.extraPerNightCents),
                )
            else ->
                stringResource(
                    R.string.ui_ideacards_week_still_asks,
                    Money.format(reading.withoutWeekCents),
                    reading.withoutNightsLeft,
                )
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
        !reading.hasReading -> stringResource(R.string.ui_ideacards_car_no_costs, reading.months)
        reading.hasMiles ->
            stringResource(
                R.string.ui_ideacards_car_summary_miles,
                Money.format(reading.totalCents),
                reading.months,
                Money.format(reading.perMileCents),
            ) + if (reading.aboveEstimate) {
                stringResource(R.string.ui_ideacards_above_plan_suffix)
            } else {
                ""
            }
        else -> stringResource(
            R.string.ui_ideacards_car_summary_no_miles,
            Money.format(reading.totalCents),
            reading.months,
        )
    }

    ExpandablePanel(
        title = stringResource(R.string.ui_ideacards_car_cost_history),
        summary = summary,
        initiallyExpanded = reading.aboveEstimate,
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.ui_ideacards_repairs_and_other_costs),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { adding = true }) { Text(stringResource(R.string.ui_dialogs_add_cost)) }
            }
            Text(
                stringResource(R.string.ui_ideacards_car_cost_intro),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!reading.hasReading) {
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.ui_ideacards_car_nothing_logged, reading.months),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(
                    stringResource(R.string.ui_ideacards_last_months, reading.months),
                    Money.format(reading.totalCents),
                    Modifier.weight(1f),
                )
                StatTile(
                    stringResource(R.string.ui_ideacards_a_month),
                    Money.format(reading.perMonthCents),
                    Modifier.weight(1f),
                )
            }
            if (reading.hasMiles) {
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatTile(
                        stringResource(R.string.ui_ideacards_a_mile),
                        "${Money.format(reading.perMileCents)}",
                        Modifier.weight(1f),
                    )
                    StatTile(
                        stringResource(R.string.ui_ideacards_a_night),
                        Money.format(reading.perNightCents),
                        Modifier.weight(1f),
                    )
                }
                Text(
                    text = if (reading.estimatedPerMileCents <= 0L) {
                        stringResource(R.string.ui_ideacards_car_add_upkeep_to_compare)
                    } else if (reading.aboveEstimate) {
                        stringResource(
                            R.string.ui_ideacards_car_measured_above,
                            Money.format(reading.perMileCents),
                            Money.format(reading.estimatedPerMileCents),
                        )
                    } else {
                        stringResource(
                            R.string.ui_ideacards_car_measured_holding,
                            Money.format(reading.perMileCents),
                            Money.format(reading.estimatedPerMileCents),
                        )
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
            Column(
                modifier = Modifier.scrollDialogContent(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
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
                    label = stringResource(R.string.ui_ideacards_cost),
                    value = amount,
                    onValueChange = { amount = it },
                )
                DatePickerRow(
                    label = stringResource(R.string.ui_ideacards_when),
                    date = date,
                    onDateSelected = { date = it },
                )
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
    val reading = remember(state, today) {
        PayoutCheck.read(state, today)
    }
    // A payout row is a reading of an app this driver still works; one switched off keeps its
    // history in the document but no longer holds a row here.
    val platforms = state.platforms()
    var adding by remember { mutableStateOf(false) }
    val summary = when {
        !reading.hasReading -> stringResource(R.string.ui_ideacards_payout_no_data)
        reading.hasMismatch -> stringResource(
            R.string.ui_ideacards_payout_difference,
            Money.signed(reading.varianceCents),
            reading.weeks,
            reading.rangeLabel,
        )
        else -> if (reading.withheldCents > 0L) {
            stringResource(
                R.string.ui_ideacards_payout_agree_withheld,
                reading.weeks,
                reading.rangeLabel,
            )
        } else {
            stringResource(
                R.string.ui_ideacards_payout_agree,
                reading.weeks,
                reading.rangeLabel,
            )
        }
    }

    ExpandablePanel(
        title = stringResource(R.string.ui_ideacards_payout_history),
        summary = summary,
        initiallyExpanded = reading.hasMismatch,
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.ui_ideacards_compare_nights_transfers),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { adding = true }) { Text(stringResource(R.string.ui_ideacards_add_payout)) }
            }
            Text(
                stringResource(R.string.ui_ideacards_payout_history_intro),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.ui_ideacards_last_pay_weeks, reading.weeks, reading.rangeLabel),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!reading.hasReading) {
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.ui_ideacards_payout_no_window_data),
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
                        val transfersSuffix = if (row.payouts > 0) {
                            stringResource(
                                R.string.ui_ideacards_payout_transfers_suffix,
                                row.payouts,
                                if (row.payouts == 1) "" else "s",
                            )
                        } else {
                            ""
                        }
                        val withheldSuffix = if (row.withheldCents > 0L) {
                            stringResource(
                                R.string.ui_ideacards_withheld_suffix,
                                Money.format(row.withheldCents),
                            )
                        } else {
                            ""
                        }
                        Text(
                            stringResource(
                                R.string.ui_ideacards_payout_row,
                                Money.format(row.earnedCents),
                                row.nights,
                                if (row.nights == 1) "" else "s",
                                Money.format(row.paidCents),
                            ) + transfersSuffix + withheldSuffix,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val start = row.start
                        val end = row.end
                        if (start != null && end != null) {
                            Text(
                                stringResource(
                                    R.string.ui_ideacards_pay_weeks_for_app,
                                    Dates.short(start),
                                    Dates.short(end),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Text(
                        text = when {
                            row.settled -> stringResource(R.string.ui_ideacards_agrees)
                            row.varianceCents > 0L -> stringResource(
                                R.string.ui_ideacards_not_landed,
                                Money.format(row.shortCents),
                            )
                            else -> stringResource(
                                R.string.ui_ideacards_more_than_recorded,
                                Money.format(row.overCents),
                            )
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
                    KeyValueRow(
                        stringResource(R.string.ui_ideacards_landed_in_all),
                        Money.format(reading.paidCents),
                    )
                }
                if (reading.withheldCents > 0L) {
                    KeyValueRow(
                        stringResource(R.string.ui_ideacards_backup_repaid),
                        Money.format(reading.withheldCents),
                    )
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
            Column(
                modifier = Modifier.scrollDialogContent(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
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
                    label = stringResource(R.string.ui_ideacards_amount_that_landed),
                    value = amount,
                    onValueChange = { amount = it },
                    supporting = stringResource(R.string.ui_ideacards_amount_that_landed_supporting),
                )
                DatePickerRow(
                    label = stringResource(R.string.ui_ideacards_landed),
                    date = date,
                    onDateSelected = { date = it },
                )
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
            Text(
                stringResource(R.string.ui_ideacards_when_night_pays),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(R.string.ui_ideacards_night_pays_intro),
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
                KeyValueRow(
                    stringResource(R.string.ui_ideacards_best_hour),
                    stringResource(
                        R.string.ui_ideacards_best_hour_value,
                        hourLabel(hour),
                        Money.format(reading.peakCents),
                    ),
                )
            }
            reading.lastPayingHour?.let { hour ->
                KeyValueRow(
                    stringResource(R.string.ui_ideacards_still_pays_until),
                    hourLabel(hour),
                )
            }
            Text(
                text = when {
                    reading.lastPayingHour == null -> stringResource(
                        R.string.ui_ideacards_no_hour_clears,
                        Money.format(reading.thresholdCents),
                    )
                    reading.afterLastPayingCents <= 0L -> stringResource(
                        R.string.ui_ideacards_nothing_after_hour,
                        hourLabel(reading.lastPayingHour),
                    )
                    else -> stringResource(
                        R.string.ui_ideacards_after_last_paying,
                        Money.format(reading.afterLastPayingCents),
                        hourLabel(reading.lastPayingHour),
                        (reading.lateShare * 100).toInt(),
                    )
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                stringResource(
                    R.string.ui_ideacards_night_pays_floor,
                    Money.format(reading.thresholdCents),
                    reading.timedNights,
                    if (reading.timedNights == 1) "" else "s",
                ),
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
            Text(
                stringResource(R.string.ui_ideacards_drive_home),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(R.string.ui_ideacards_drive_home_intro),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(
                    stringResource(R.string.ui_ideacards_on_the_ping),
                    "${Money.format(reading.paidPerMileCents)}/mi",
                    Modifier.weight(1f),
                )
                StatTile(
                    stringResource(R.string.ui_ideacards_really_paid),
                    "${Money.format(reading.realPerMileCents)}/mi",
                    Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(
                    stringResource(R.string.ui_ideacards_empty_miles),
                    "${Coach.tenthsToMiles(reading.returnMilesTenths)} mi",
                    Modifier.weight(1f),
                )
                StatTile(
                    stringResource(R.string.ui_ideacards_of_the_miles),
                    "${(reading.emptyShare * 100).toInt()}%",
                    Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(8.dp))
            KeyValueRow(
                stringResource(R.string.ui_ideacards_offers_with_way_back),
                "${reading.count}",
            )
            KeyValueRow(
                stringResource(R.string.ui_ideacards_cleared_floor_on_ping),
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
                stringResource(
                    R.string.ui_ideacards_drive_home_floor,
                    Money.format(reading.floor.minPerMileCents),
                    Money.format(reading.floor.minPerHourCents),
                    reading.floor.maxPickupMinutes,
                ),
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
            Text(
                stringResource(R.string.ui_ideacards_waiting_between_pings),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(R.string.ui_ideacards_waiting_intro),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(
                    stringResource(R.string.ui_ideacards_on_the_clock),
                    minutesLabel(reading.onlineMinutes),
                    Modifier.weight(1f),
                )
                StatTile(
                    stringResource(R.string.ui_ideacards_on_a_trip),
                    minutesLabel(reading.tripMinutes),
                    Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(
                    stringResource(R.string.ui_ideacards_engaged),
                    "${(reading.engagedShare * 100).toInt()}%",
                    Modifier.weight(1f),
                )
                StatTile(
                    stringResource(R.string.ui_ideacards_waiting_costs),
                    "${Money.format(reading.waitingPerHourCents)}/hr",
                    Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(8.dp))
            KeyValueRow(
                stringResource(R.string.ui_ideacards_paid_hour_on_clock),
                Money.format(reading.onlinePerHourCents),
            )
            KeyValueRow(
                stringResource(R.string.ui_ideacards_paid_hour_on_trip),
                Money.format(reading.tripPerHourCents),
                MaterialTheme.colorScheme.primary,
            )
            reading.idleLabel?.let { idle ->
                Text(
                    stringResource(
                        R.string.ui_ideacards_idle_share,
                        idle,
                        reading.weeks,
                        100 - (reading.engagedShare * 100).toInt(),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                stringResource(
                    R.string.ui_ideacards_measurable_nights,
                    reading.measurableNights,
                    if (reading.measurableNights == 1) "" else "s",
                ) + if (reading.unmeasurableNights > 0) {
                    stringResource(
                        R.string.ui_ideacards_unmeasurable_nights_suffix,
                        reading.unmeasurableNights,
                    )
                } else {
                    ""
                },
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
            Text(
                stringResource(R.string.ui_ideacards_what_a_mile_pays),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(R.string.ui_ideacards_rate_trend_intro),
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
                stringResource(R.string.ui_ideacards_this_week),
                if (latest == null || !latest.hasMiles) {
                    stringResource(R.string.ui_ideacards_no_miles_logged)
                } else {
                    "${Money.format(latest.perMileCents)}/mi"
                },
            )
            KeyValueRow(
                stringResource(R.string.ui_ideacards_the_weeks_before),
                "${Money.format(reading.earlierPerMileCents)}/mi",
            )
            Text(
                text = when {
                    !reading.falling && reading.slideCents == 0L ->
                        stringResource(R.string.ui_ideacards_mile_pays_same)
                    !reading.falling ->
                        stringResource(
                            R.string.ui_ideacards_mile_pays_more,
                            Money.format(reading.slideCents),
                        )
                    reading.weeklyImpactCents > 0L ->
                        stringResource(
                            R.string.ui_ideacards_mile_down_impact,
                            Money.format(-reading.slideCents),
                            reading.changePercent,
                            Money.format(reading.weeklyImpactCents),
                        )
                    else ->
                        stringResource(
                            R.string.ui_ideacards_mile_down,
                            Money.format(-reading.slideCents),
                            reading.changePercent,
                        )
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (reading.falling) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.primary,
            )
            if (reading.hasHourReading) {
                Text(
                    stringResource(
                        R.string.ui_ideacards_hour_compare,
                        Money.format(reading.latestPerHourCents),
                        Money.format(reading.earlierPerHourCents),
                        Money.signed(reading.hourSlideCents),
                    ),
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
            Text(
                stringResource(R.string.ui_ideacards_which_night_pays),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(R.string.ui_ideacards_weekday_intro, reading.weeks),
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
                        stringResource(
                            R.string.ui_ideacards_nights_count,
                            day.nights,
                            if (day.nights == 1) "" else "s",
                        ),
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
                    stringResource(
                        R.string.ui_ideacards_best_day_spread,
                        best.label,
                        Money.format(reading.spreadCents),
                        worst.label,
                        Money.format(best.perMileCents),
                        Money.format(worst.perMileCents),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (reading.hasHourReading) {
                Text(
                    stringResource(
                        R.string.ui_ideacards_best_paid_hour,
                        Money.format(reading.bestPerHourCents),
                    ),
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
            Text(
                stringResource(R.string.ui_ideacards_trip_length_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(R.string.ui_ideacards_trip_mix_intro),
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
                            stringResource(R.string.ui_ideacards_taken, band.taken) +
                                if (band.declined > 0) {
                                    stringResource(
                                        R.string.ui_ideacards_declined_suffix,
                                        band.declined,
                                    )
                                } else {
                                    ""
                                },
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
                        stringResource(R.string.ui_ideacards_long_trips_pay_least)
                    } else {
                        stringResource(
                            R.string.ui_ideacards_best_band_pays,
                            best.band.label,
                            Money.format(best.realPerMileCents),
                        )
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (reading.longPaysWorst) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                stringResource(
                    R.string.ui_ideacards_offers_logged,
                    reading.offers,
                    if (reading.offers == 1) "" else "s",
                ),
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
            Text(
                stringResource(R.string.ui_ideacards_break_even_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(R.string.ui_ideacards_break_even_intro),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!reading.hasCost) {
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.ui_ideacards_break_even_no_cost),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(
                    stringResource(R.string.ui_ideacards_a_mile_costs),
                    Money.format(reading.costPerMileCents),
                    Modifier.weight(1f),
                )
                StatTile(
                    stringResource(R.string.ui_ideacards_must_earn),
                    Money.format(reading.requiredPerMileCents),
                    Modifier.weight(1f),
                )
                StatTile(
                    stringResource(R.string.ui_ideacards_your_floor),
                    Money.format(reading.floorPerMileCents),
                    Modifier.weight(1f),
                )
            }
            if (reading.hasHourCost) {
                Spacer(Modifier.height(8.dp))
                KeyValueRow(
                    stringResource(
                        R.string.ui_ideacards_an_hour_runs,
                        Coach.tenthsToMiles(reading.milesPerHourTenths),
                    ),
                    Money.format(reading.costPerHourCents),
                )
                KeyValueRow(
                    stringResource(R.string.ui_ideacards_an_hour_must_earn),
                    stringResource(
                        R.string.ui_ideacards_an_hour_must_earn_value,
                        Money.format(reading.requiredPerHourCents),
                        Money.format(reading.floorPerHourCents),
                    ),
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
            val costSource = stringResource(
                if (reading.electric) R.string.ui_ideacards_priced_from_charger
                else R.string.ui_ideacards_priced_from_pump,
            )
            val wearSuffix = stringResource(R.string.ui_ideacards_wear_included)
            val taxSuffix = if (reading.taxPercent > 0) {
                stringResource(R.string.ui_ideacards_tax_held_suffix, reading.taxPercent)
            } else {
                ""
            }
            val nightsSuffix = if (reading.nightsMeasured > 0) {
                stringResource(
                    R.string.ui_ideacards_nights_miles_hours_suffix,
                    reading.nightsMeasured,
                    if (reading.nightsMeasured == 1) "" else "s",
                )
            } else {
                ""
            }
            Text(
                text = costSource + wearSuffix + taxSuffix + nightsSuffix,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun minutesLabel(minutes: Int): String =
    if (minutes < 60) "${minutes}m" else "${minutes / 60}h ${(minutes % 60).toString().padStart(2, '0')}m"

private fun hourLabel(hour: Int): String = Dates.clockLabel(LocalTime.of(hour.coerceIn(0, 23), 0))
