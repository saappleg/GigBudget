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
import java.time.LocalTime
import kotlin.math.abs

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
        title = { Text("Skip ${Dates.short(night.date)}?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Its ${Money.format(night.totalCents)} moves onto the nights that remain, " +
                        "so none of it disappears.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (moves.isEmpty()) {
                    Text(
                        text = "No other night is scheduled, so the amount waits for the next night you add.",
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
                                text = "${Money.format(move.beforeCents)} → ${Money.format(move.afterCents)}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Skip night") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Keep it") } },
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
    cutoffMinuteOfDay: Int,
    modifier: Modifier = Modifier,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    var previous by remember { mutableStateOf<TargetReadingSnapshot?>(null) }
    var changeSummary by remember { mutableStateOf<String?>(null) }
    val plan = night.plan
    val ahead = night.targetDate.isAfter(target.today)
    val dueCents = (plan?.dueCents ?: 0L) + (plan?.goalCents ?: 0L)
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
            WhatChanged.explain(before, current, latestActivity)?.let { changeSummary = it }
        }
        previous = current
    }

    PanelCard(modifier = modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                text = if (ahead) {
                    "Where the ${Dates.short(night.targetDate)} target comes from"
                } else {
                    "Where tonight's number comes from"
                },
                style = MaterialTheme.typography.titleSmall,
            )
            Spacer(Modifier.height(6.dp))
            changeSummary?.let { summary ->
                Text("What changed?", style = MaterialTheme.typography.labelMedium)
                Text(
                    summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
            }
            if (open) {
                val cutoff = LocalTime.of(cutoffMinuteOfDay / 60, cutoffMinuteOfDay % 60)
                val activeNight = target.week.firstOrNull { it.date == target.today }
                MathRow(
                    label = "Active budget night",
                    value = Dates.short(target.today),
                    note = "Ends ${Dates.short(target.today.plusDays(1))} at ${Dates.clockLabel(cutoff)}.",
                )
                if (night.targetDate != target.today) {
                    MathRow(
                        label = "Target date",
                        value = Dates.short(night.targetDate),
                        note = when {
                            activeNight?.isNight == true && activeNight.shortfallCents == 0L ->
                                "The active budget night is covered; this is the next target."
                            activeNight?.isNight == false ->
                                "No driving night is scheduled for the active budget date."
                            else -> "This is the next scheduled target after the active budget night."
                        },
                    )
                }
                MathRow(
                    label = "Gas & food allowance",
                    value = Money.format(plan?.allowanceCents ?: 0L),
                    note = "What you set aside to spend on a shift, in Money.",
                )
                MathRow(
                    label = "Bills due by ${Dates.short(night.targetDate.plusDays(6))}",
                    value = Money.format(dueCents),
                    note = "Each bill is split over the nights before its own due date.",
                )
                val goalCents = plan?.goalCents ?: 0L
                if (goalCents > 0L) {
                    MathRow(
                        label = "Goals counted in the number",
                        value = Money.format(goalCents),
                        note = "The rest of a goal spread over the nights before its date.",
                    )
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                MathRow(
                    label = "Nightly minimum",
                    value = Money.format(night.targetCents),
                    note = null,
                    emphasise = true,
                )
                if (night.coveredCents > 0L) {
                    MathRow(
                        label = "Covered by money you already have",
                        value = "− ${Money.format(night.coveredCents)}",
                        note = if (ahead) {
                            "This is what remains after tonight's target is covered, so the same money is counted once."
                        } else {
                            "Unassigned balances count toward the night, so you earn less."
                        },
                    )
                    MathRow(
                        label = "Still to earn",
                        value = Money.format(night.remainingCents),
                        note = null,
                        emphasise = true,
                    )
                }
                if (night.laterCents > 0L) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "${Money.format(night.laterCents)} of bills due after " +
                            "${Dates.short(night.windowEnd ?: target.windowEnd)} is held back until it comes inside the " +
                            "week, so no single night carries it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            TextButton(
                onClick = { open = !open },
                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
            ) {
                Text(if (open) "Hide the math" else "Show the math")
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
