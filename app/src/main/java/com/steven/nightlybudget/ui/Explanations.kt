package com.steven.nightlybudget.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.TargetEngine
import com.steven.nightlybudget.domain.TargetResult
import com.steven.nightlybudget.domain.TonightNumber
import com.steven.nightlybudget.domain.TargetReadingSnapshot
import com.steven.nightlybudget.domain.WhatChanged
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.abs
import androidx.compose.ui.res.stringResource
import com.steven.nightlybudget.R

private data class NightMove(val date: LocalDate, val beforeCents: Long, val afterCents: Long)

/**
 * Skipping a night is one tap and moves money onto every other night. The engine is pure, so the
 * consequence can be shown before it happens instead of reported afterwards.
 */
@Composable
fun SkipNightDialog(
    state: AppState,
    target: TargetResult,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val night = target.nextShift ?: return
    val key = Dates.key(night.date)
    val actualNow = LocalDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.MINUTES)
    val after = remember(state, key, target.today, actualNow) {
        TargetEngine.compute(
            state.copy(skipped = state.skipped + key),
            target.today,
            actualNow.toLocalTime(),
            actualNow,
        )
    }
    val before = remember(target.week) { target.week.associateBy { it.date } }
    val moves = remember(before, after) {
        after.week.mapNotNull { plan ->
            val old = before[plan.date] ?: return@mapNotNull null
            if (plan.totalCents == old.totalCents) {
                null
            } else {
                NightMove(plan.date, old.totalCents, plan.totalCents)
            }
        }.sortedByDescending { abs(it.afterCents - it.beforeCents) }.take(3)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_explanations_skip_title, Dates.short(night.date))) },
        text = {
            Column(
                modifier = Modifier.scrollDialogContent(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(
                        R.string.ui_explanations_skip_body,
                        Money.format(night.totalCents),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (moves.isEmpty()) {
                    Text(
                        text = stringResource(R.string.ui_explanations_skip_no_other),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    HorizontalDivider()
                    moves.forEach { move ->
                        Row(Modifier.fillMaxWidth()) {
                            Text(
                                text = Dates.short(move.date),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = stringResource(
                                    R.string.ui_explanations_move_amount,
                                    Money.format(move.beforeCents),
                                    Money.format(move.afterCents),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.ui_explanations_skip_night)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_explanations_keep_it)) } },
    )
}

/**
 * The hero's number is a sum of exactly three things. When it surprises someone, the answer is one
 * tap away instead of four panels of reverse-engineering.
 */
@Composable
fun ShowTheMath(
    state: AppState,
    target: TargetResult,
    night: TonightNumber,
    settings: com.steven.nightlybudget.domain.Settings,
    modifier: Modifier = Modifier,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    var previous by remember { mutableStateOf<TargetReadingSnapshot?>(null) }
    var changeSummary by remember { mutableStateOf<String?>(null) }
    val plan = night.plan
    val ahead = night.targetDate.isAfter(target.today)
    val dueCents = plan?.dueCents ?: 0L
    val carriedCents = plan?.rolledCents ?: 0L
    val latestActivity = state.activity.firstOrNull()
    val latestActivityAt = latestActivity?.recordedAtMillis ?: 0L

    LaunchedEffect(target.today, night.targetDate, night.remainingCents, latestActivityAt) {
        val current = TargetReadingSnapshot(
            budgetDate = target.today,
            targetDate = night.targetDate,
            remainingCents = night.remainingCents,
            lastActivityAtMillis = latestActivityAt,
        )
        previous?.let { before ->
            changeSummary = WhatChanged.explain(before, current, latestActivity)
        }
        previous = current
    }

    Column(modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)) {
        Column {
            Text(
                stringResource(R.string.ui_explanations_target_details),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = if (ahead) {
                    stringResource(R.string.ui_explanations_for_date, Dates.short(night.targetDate))
                } else {
                    stringResource(R.string.ui_explanations_for_date, Dates.short(target.today))
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(
                onClick = { open = !open },
                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
            ) {
                Text(
                    if (open) stringResource(R.string.ui_explanations_hide_math)
                    else stringResource(R.string.ui_explanations_show_math),
                )
            }
        }
        changeSummary?.let { summary ->
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.ui_explanations_what_changed),
                style = MaterialTheme.typography.labelMedium,
            )
            Text(
                summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (open) {
            val activeNight = target.week.firstOrNull { it.date == target.today }
            MathRow(
                label = stringResource(R.string.ui_explanations_active_budget_night),
                value = Dates.short(target.today),
                note = stringResource(
                    R.string.ui_explanations_ends,
                    budgetNightEndLabel(settings, target.today),
                ),
            )
            if (night.targetDate != target.today) {
                MathRow(
                    label = stringResource(R.string.ui_explanations_target_date),
                    value = Dates.short(night.targetDate),
                    note = when {
                        activeNight?.isNight == true && activeNight.shortfallCents == 0L ->
                            stringResource(R.string.ui_explanations_active_covered)
                        activeNight?.isNight == false ->
                            stringResource(R.string.ui_explanations_no_driving_night)
                        else -> stringResource(R.string.ui_explanations_next_target)
                    },
                )
            }
            MathRow(
                label = stringResource(R.string.ui_explanations_allowance),
                value = Money.format(plan?.allowanceCents ?: 0L),
                note = stringResource(R.string.ui_explanations_allowance_note),
            )
            MathRow(
                label = stringResource(
                    R.string.ui_explanations_bills_due_by,
                    Dates.short(night.windowEnd ?: target.windowEnd),
                ),
                value = Money.format(dueCents),
                note = if (carriedCents > 0L) {
                    stringResource(
                        R.string.ui_explanations_includes_carried,
                        Money.format(carriedCents),
                    )
                } else {
                    stringResource(R.string.ui_explanations_bills_split)
                },
            )
            val goalCents = plan?.goalCents ?: 0L
            if (goalCents > 0L) {
                MathRow(
                    label = stringResource(R.string.ui_explanations_goals_counted),
                    value = Money.format(goalCents),
                    note = stringResource(R.string.ui_explanations_goals_note),
                )
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            MathRow(
                label = stringResource(R.string.ui_explanations_nightly_minimum),
                value = Money.format(night.targetCents),
                note = null,
                emphasise = true,
            )
            if (night.targetCents > 0L) {
                MathRow(
                    label = stringResource(R.string.ui_explanations_covered_by_money),
                    value = stringResource(
                        R.string.ui_explanations_covered_value,
                        Money.format(night.coveredCents),
                    ),
                    note = if (ahead) {
                        stringResource(R.string.ui_explanations_available_after)
                    } else {
                        stringResource(R.string.ui_explanations_unassigned_count)
                    },
                )
                MathRow(
                    label = stringResource(R.string.ui_explanations_still_to_earn),
                    value = Money.format(night.remainingCents),
                    note = null,
                    emphasise = true,
                )
            }
            if (night.laterCents > 0L) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(
                        R.string.ui_explanations_later_bills,
                        Money.format(night.laterCents),
                        Dates.short(night.windowEnd ?: target.windowEnd),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun MathRow(
    label: String,
    value: String,
    note: String?,
    emphasise: Boolean = false,
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = if (emphasise) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (emphasise) FontWeight.SemiBold else FontWeight.Normal,
            )
        }
        if (note != null) {
            Text(
                text = note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
