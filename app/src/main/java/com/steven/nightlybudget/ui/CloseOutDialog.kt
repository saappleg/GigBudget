package com.steven.nightlybudget.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.Coach
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Fuel
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.NightFloor
import com.steven.nightlybudget.domain.NightRollover
import com.steven.nightlybudget.domain.Odometer
import com.steven.nightlybudget.domain.SetAside
import com.steven.nightlybudget.domain.Shift
import com.steven.nightlybudget.domain.ShiftAttribution
import com.steven.nightlybudget.domain.ShiftClock
import com.steven.nightlybudget.domain.ShiftProjection
import com.steven.nightlybudget.domain.TargetEngine
import com.steven.nightlybudget.domain.Tonight
import com.steven.nightlybudget.domain.TonightNumber
import androidx.compose.ui.res.stringResource
import com.steven.nightlybudget.R
import java.util.Locale

data class CloseOutDraft(
    val existing: Shift?,
    val date: java.time.LocalDate,
    val earnings: Map<Account, String>,
    val milesText: String,
    val odometerText: String,
    /** Earnings for later budget nights in the same timer, entered as final totals per night. */
    val additionalEarningsByDate: Map<java.time.LocalDate, Map<Account, String>> = emptyMap(),
)

internal fun closeOutDate(state: AppState): java.time.LocalDate {
    val startMillis = state.activeShiftStartedAt
        ?: state.lastShiftStartedAtMillis.takeIf { it > 0L }
        ?: return defaultShiftDate(state)
    return Dates.nightDateAt(state.settings, startMillis)
}

internal fun earningsAreComplete(platforms: List<Account>, drafts: Map<Account, String>): Boolean =
    platforms.isNotEmpty() && platforms.all { account ->
        drafts[account].orEmpty().isNotBlank() && Money.parseToCents(drafts[account].orEmpty()) != null
    }

internal fun closeOutExistingShift(shifts: List<Shift>, date: java.time.LocalDate): Shift? =
    shifts.firstOrNull { it.date == Dates.key(date) && !it.costOnly }

internal fun preserveShiftCashRides(updated: Shift, source: Shift?): Shift =
    updated.copy(cashRides = source?.cashRides.orEmpty())

private data class CloseOutPreview(
    val nights: List<TonightNumber>,
    val nextDate: java.time.LocalDate?,
    val nextRemainingCents: Long,
    val expensesCents: Long,
)

internal fun closeOutDates(state: AppState): List<java.time.LocalDate> {
    val start = state.lastShiftStartedAtMillis.takeIf { it > 0L } ?: return listOf(closeOutDate(state))
    val end = state.lastShiftEndedAtMillis.takeIf { it >= start } ?: return listOf(closeOutDate(state))
    return runCatching {
        ShiftAttribution.dates(start, end, state.settings)
    }.getOrDefault(listOf(closeOutDate(state)))
}

private fun closeOutDraftShift(
    state: AppState,
    date: java.time.LocalDate,
    existingShift: Shift?,
    platforms: List<Account>,
    earnings: Map<Account, Long?>,
    milesTenths: Int,
    odometerTenths: Int?,
    includeSessionDetails: Boolean = true,
): Shift? {
    if (platforms.isEmpty() || platforms.any { earnings[it] == null }) return null
    val updatedGigs = existingShift?.gigCents.orEmpty().toMutableMap()
    platforms.filter { it != Account.UBER && it != Account.LYFT }.forEach { account ->
        val amount = earnings[account] ?: 0L
        if (amount > 0L) updatedGigs[account] = amount else updatedGigs.remove(account)
    }
    val started = state.lastShiftStartedAtMillis.takeIf { it > 0L } ?: 0L
    val startMinute = if (started > 0L) {
        java.time.Instant.ofEpochMilli(started).atZone(java.time.ZoneId.systemDefault())
            .toLocalTime().let { it.hour * 60 + it.minute }
    } else {
        -1
    }
    return existingShift?.copy(
        uberCents = if (Account.UBER in platforms) earnings[Account.UBER] ?: 0L else existingShift.uberCents,
        lyftCents = if (Account.LYFT in platforms) earnings[Account.LYFT] ?: 0L else existingShift.lyftCents,
        gigCents = updatedGigs,
        milesTenths = milesTenths.takeIf { it > 0 } ?: existingShift.milesTenths,
        minutes = if (includeSessionDetails) {
            state.lastShiftMinutes.takeIf { it > 0 } ?: existingShift.minutes
        } else existingShift.minutes,
        startMinute = if (includeSessionDetails && startMinute >= 0) startMinute else existingShift.startMinute,
        odometerTenths = if (includeSessionDetails) odometerTenths ?: existingShift.odometerTenths
            else existingShift.odometerTenths,
    ) ?: Shift(
        id = newShiftId(),
        date = Dates.key(date),
        uberCents = earnings[Account.UBER] ?: 0L,
        lyftCents = earnings[Account.LYFT] ?: 0L,
        gigCents = updatedGigs,
        milesTenths = milesTenths,
        minutes = if (includeSessionDetails) state.lastShiftMinutes else 0,
        startMinute = if (includeSessionDetails) startMinute else -1,
        odometerTenths = if (includeSessionDetails) odometerTenths ?: 0 else 0,
    )
}

internal fun closeOutAdditionalShifts(state: AppState, draft: CloseOutDraft): List<Shift> =
    draft.additionalEarningsByDate.mapNotNull { (date, entries) ->
        val platforms = (state.platforms() + entries.keys).distinct()
        val values = platforms.associateWith { account ->
            entries[account]?.let(Money::parseToCents)
        }
        if (!earningsAreComplete(platforms, entries)) return@mapNotNull null
        closeOutDraftShift(
            state = state,
            date = date,
            existingShift = closeOutExistingShift(state.shifts, date),
            platforms = platforms,
            earnings = values,
            milesTenths = 0,
            odometerTenths = null,
            includeSessionDetails = false,
        )
    }

/**
 * The night closed out where it ends: in the car, straight after the clock stops.
 *
 * What the apps paid, how far it went and how much of the tank the dash says was used, read against
 * the number the night was asked for, with the hours the timer just measured. Costs, tips and the
 * rest stay on the full form, one tap away. The point is that a night logged at 2 AM is a night that
 * gets logged at all, and every figure downstream is built on those nights.
 *
 * The odometer is the one field that makes the miles a measurement rather than a memory: the reading
 * minus the last one is exactly how far the night went, and it is what the wear, the all-in cost of a
 * mile and the business mileage are all built on. Typing miles stays, for a night the dash cannot
 * speak for.
 */
@Composable
fun CloseOutDialog(
    state: AppState,
    onDismiss: () -> Unit,
    onSubmit: (List<Shift>) -> Unit,
    onOpenFull: (CloseOutDraft) -> Unit,
) {
    val dates = remember(
        state.settings,
        state.activeShiftStartedAt,
        state.lastShiftStartedAtMillis,
        state.lastShiftEndedAtMillis,
    ) {
        closeOutDates(state)
    }
    val date = dates.first()
    val existingByDate = remember(state.shifts, dates) {
        dates.associateWith { closeOutExistingShift(state.shifts, it) }
    }
    val platforms = remember(state.settings.enabledPlatforms, state.settings.customAccounts, existingByDate) {
        (state.platforms() + existingByDate.values.flatMap { shift ->
            shift?.gigAccountsOn.orEmpty().filter { platform ->
                (shift?.earningsFor(platform) ?: 0L) > 0L || (shift?.tipsFor(platform) ?: 0L) > 0L
            }
        }).distinct()
    }
    var draftsByDate by remember(platforms, existingByDate, dates) {
        mutableStateOf(dates.associateWith { day ->
            val saved = existingByDate[day]
            platforms.associateWith { account ->
                saved?.earningsFor(account)?.takeIf { it > 0L }?.let(Money::plain).orEmpty()
            }
        })
    }
    val existingShift = existingByDate[date]
    val drafts = draftsByDate[date].orEmpty()
    val earningsByDate = dates.associateWith { day ->
        platforms.associateWith { account ->
            Money.parseToCents(draftsByDate[day]?.get(account).orEmpty())
        }
    }
    var milesText by remember(existingShift) {
        mutableStateOf(existingShift?.milesTenths?.takeIf { it > 0 }?.let(Coach::tenthsToMiles).orEmpty())
    }
    var odometerText by remember(existingShift) {
        mutableStateOf(existingShift?.odometerTenths?.takeIf { it > 0 }?.let(Fuel::odometerText).orEmpty())
    }
    val values = earningsByDate[date].orEmpty()
    val earned = earningsByDate.values.sumOf { perDate ->
        perDate.values.filterNotNull().sum()
    }
    val completeEarnings = dates.all { day ->
        earningsAreComplete(platforms, draftsByDate[day].orEmpty())
    }
    // Read the same target Tonight shows for this exact date. The target engine owns the allocation
    // and carry calculation; do not try to reverse existing earnings from a clamped remaining value.
    val currentNight = remember(state, date) { Tonight.of(state, date) }
    val asked = if (dates.size > 1) {
        dates.sumOf { Tonight.of(state, it).targetCents }
    } else currentNight.targetCents
    val odometer = Fuel.parseOdometer(odometerText)
    val derived = odometer?.let { tenths -> Odometer.measure(state, date, tenths) }
    // A reading is measured, so it wins over a typed number whenever it can be used.
    val miles = derived?.takeIf { it.measured }?.tenths ?: Coach.parseMilesToTenths(milesText) ?: 0
    val milesValid = derived?.measured == true || milesText.isBlank() ||
        Coach.parseMilesToTenths(milesText) != null
    val odometerValid = odometerText.isBlank() || (odometer != null && derived?.problem == null)
    val draftMiles = derived?.takeIf { it.measured }?.tenths ?: Coach.parseMilesToTenths(milesText) ?: 0
    val draftShifts = remember(
        state,
        dates,
        existingByDate,
        platforms,
        earningsByDate,
        draftMiles,
        odometer,
        completeEarnings,
        milesValid,
        odometerValid,
    ) {
        if (!completeEarnings || !milesValid || !odometerValid) null else dates.mapIndexedNotNull { index, day ->
            closeOutDraftShift(
                state = state,
                date = day,
                existingShift = existingByDate[day],
                platforms = platforms,
                earnings = earningsByDate[day].orEmpty(),
                milesTenths = if (index == 0) draftMiles else 0,
                odometerTenths = if (index == 0) odometer else null,
                includeSessionDetails = index == 0,
            )
        }
    }
    val preview = remember(state, dates, draftShifts, milesValid, odometerValid) {
        if (draftShifts == null || draftShifts.isEmpty() || !milesValid || !odometerValid) {
            null
        } else {
            val nowMillis = System.currentTimeMillis()
            val actualNow = java.time.Instant.ofEpochMilli(nowMillis)
                .atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
            val loggedProjection = draftShifts.fold(state, ShiftProjection::log)
            val projectedState = SetAside.fit(NightRollover.record(state, loggedProjection, actualNow, nowMillis))
            val projectedTarget = TargetEngine.compute(
                state = projectedState,
                today = Dates.nightDateAt(state.settings, nowMillis),
                now = actualNow.toLocalTime(),
                actualNow = actualNow,
                actualNowMillis = nowMillis,
            )
            val finalDate = dates.last()
            val next = projectedTarget.week.firstOrNull { it.isNight && it.date.isAfter(finalDate) }
            val projectedRows = dates.mapNotNull { day ->
                projectedState.shifts.firstOrNull { it.date == Dates.key(day) }
            }
            CloseOutPreview(
                nights = dates.map { Tonight.of(projectedState, it, now = nowMillis) },
                nextDate = next?.date,
                nextRemainingCents = next?.shortfallCents ?: 0L,
                expensesCents = projectedRows.sumOf { it.expensesCents },
            )
        }
    }
    val grade = NightFloor.grade(earned, state.lastShiftMinutes, state.settings.nightFloorCents)
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0] ?: Locale.ROOT
    // Read the templates once in composition; the share builder and its click handler are plain
    // Kotlin lambdas, so they format these strings instead of calling stringResource themselves.
    val shareHeaderTemplate = stringResource(R.string.ui_closeoutdialog_share_header)
    val shareEarnedTemplate = stringResource(R.string.ui_closeoutdialog_share_earned)
    val shareEarnedAskedTemplate = stringResource(R.string.ui_closeoutdialog_share_earned_asked)
    val shareWorkedTemplate = stringResource(R.string.ui_closeoutdialog_share_worked)
    val shareNightLeftTemplate = stringResource(R.string.ui_closeoutdialog_share_night_left)
    val shareNextNightTemplate = stringResource(R.string.ui_closeoutdialog_share_next_night)
    val shareSubjectTemplate = stringResource(R.string.ui_closeoutdialog_share_subject)
    val shareChooser = stringResource(R.string.ui_closeoutdialog_share_chooser)
    // The same summary the dialog prints, as plain text for a text message or a note.
    val shareSummary = buildString {
        val range = if (dates.size > 1) {
            "${Dates.short(date)}–${Dates.short(dates.last())}"
        } else {
            Dates.short(date)
        }
        append(String.format(locale, shareHeaderTemplate, range))
        append('\n')
        if (earned > 0L) {
            append(
                if (asked > 0L) {
                    String.format(
                        locale,
                        shareEarnedAskedTemplate,
                        Money.format(earned),
                        Money.format(asked),
                    )
                } else {
                    String.format(
                        locale,
                        shareEarnedTemplate,
                        Money.format(earned),
                    )
                },
            )
            append('\n')
        }
        if (state.lastShiftMinutes > 0) {
            append(
                String.format(
                    locale,
                    shareWorkedTemplate,
                    ShiftClock.short(state.lastShiftMinutes.toLong()),
                ),
            )
            append('\n')
        }
        preview?.let { reading ->
            reading.nights.forEach { night ->
                append(
                    String.format(
                        locale,
                        shareNightLeftTemplate,
                        Dates.short(night.date),
                        Money.format(night.remainingCents),
                    ),
                )
                append('\n')
            }
            if (reading.nextDate != null) {
                append(
                    String.format(
                        locale,
                        shareNextNightTemplate,
                        Dates.short(reading.nextDate),
                        Money.format(reading.nextRemainingCents),
                    ),
                )
                append('\n')
            }
        }
    }.trimEnd()
    val shareCloseOut: () -> Unit = {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(
                Intent.EXTRA_SUBJECT,
                String.format(locale, shareSubjectTemplate, Dates.short(date)),
            )
            putExtra(Intent.EXTRA_TEXT, shareSummary)
        }
        runCatching { context.startActivity(Intent.createChooser(send, shareChooser)) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    R.string.ui_closeoutdialog_title,
                    if (dates.size > 1) "${Dates.short(date)}–${Dates.short(dates.last())}"
                    else Dates.short(date),
                ),
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val introText = if (dates.size > 1) {
                    stringResource(R.string.ui_closeoutdialog_split_intro, Dates.short(date))
                } else {
                    stringResource(R.string.ui_closeoutdialog_single_intro)
                }
                Text(
                    introText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                dates.forEach { day ->
                    Text(
                        stringResource(R.string.ui_closeoutdialog_budget_night, Dates.short(day)),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    val timedTotal = existingByDate[day]?.fares.orEmpty().sumOf { it.totalCents }
                    if (dates.size > 1 && timedTotal > 0L) {
                        Text(
                            stringResource(
                                R.string.ui_closeoutdialog_timed_fares,
                                Money.format(timedTotal),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    platforms.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { account ->
                                val text = draftsByDate[day]?.get(account).orEmpty()
                                DraftMoneyField(
                                    label = account.label,
                                    value = text,
                                    onValueChange = { value ->
                                        val current = draftsByDate[day].orEmpty()
                                        draftsByDate = draftsByDate + (day to (current + (account to value)))
                                    },
                                    modifier = Modifier.weight(1f),
                                    supporting = if (text.isBlank()) {
                                        stringResource(R.string.ui_closeoutdialog_required)
                                    } else null,
                                )
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
                if (platforms.isEmpty()) {
                    Text(
                        stringResource(R.string.ui_closeoutdialog_no_gig_app),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                BudgetField(
                    value = milesText,
                    onValueChange = { text -> milesText = text.filter { it.isDigit() || it == '.' } },
                    label = { Text(stringResource(R.string.ui_closeoutdialog_miles_driven)) },
                    singleLine = true,
                    enabled = derived?.measured != true,
                    isError = derived?.measured != true && milesText.isNotBlank() && !milesValid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    supportingText = if (derived?.measured == true) {
                        { Text(stringResource(R.string.ui_closeoutdialog_measured_from_the_odometer_below)) }
                    } else if (milesText.isNotBlank() && !milesValid) {
                        { Text(stringResource(R.string.ui_closeoutdialog_enter_a_valid_number_of)) }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                BudgetField(
                    value = odometerText,
                    onValueChange = { text -> odometerText = text.filter { it.isDigit() || it == '.' } },
                    label = { Text(stringResource(R.string.ui_closeoutdialog_odometer_now)) },
                    singleLine = true,
                    isError = odometerText.isNotBlank() && (odometer == null || derived?.problem != null),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    supportingText = {
                        val problem = derived?.problem
                        val measured = derived?.takeIf { it.measured }
                        val from = measured?.from
                        Text(
                            when {
                                odometerText.isNotBlank() && odometer == null ->
                                    stringResource(R.string.ui_closeoutdialog_invalid_odometer)
                                problem != null -> problem
                                measured != null && from != null -> stringResource(
                                    R.string.ui_dialogs_mi_since,
                                    Coach.tenthsToMiles(measured.tenths),
                                    Dates.short(from.date),
                                )
                                else -> Odometer.hint(state, date)
                                    ?: stringResource(R.string.ui_dialogs_optional_no_earlier_reading)
                            },
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (state.lastShiftMinutes > 0) {
                    Text(
                        stringResource(
                            R.string.ui_closeoutdialog_worked_across,
                            ShiftClock.short(state.lastShiftMinutes.toLong()),
                            dates.joinToString(
                                stringResource(R.string.ui_closeoutdialog_and_separator),
                            ) { Dates.short(it) },
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (grade != null) {
                    Text(
                        grade.line,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (grade.below) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.primary,
                    )
                }
                if (asked > 0L && earned > 0L) {
                    Text(
                        if (earned >= asked) {
                            stringResource(
                                if (dates.size == 1) R.string.ui_closeoutdialog_logged_across_one
                                else R.string.ui_closeoutdialog_logged_across_many,
                                Money.format(earned),
                                dates.size,
                                Money.format(asked),
                            )
                        } else {
                            stringResource(
                                if (dates.size == 1) R.string.ui_closeoutdialog_short_one
                                else R.string.ui_closeoutdialog_short_many,
                                Money.format(asked - earned),
                                Money.format(asked),
                            )
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (earned >= asked) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.error,
                    )
                }
                preview?.let { reading ->
                    PanelCard(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                stringResource(R.string.ui_closeoutdialog_what_leaves),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            reading.nights.forEach { night ->
                                Text(
                                    stringResource(
                                        R.string.ui_closeoutdialog_item_left,
                                        Dates.short(night.date),
                                        Money.format(night.remainingCents),
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                night.plan?.funded.orEmpty().mapNotNull { share ->
                                    val left = (share.cents - share.coveredCents).coerceAtLeast(0L)
                                    if (left > 0L) share.itemName to left else null
                                }.take(3).forEach { (name, left) ->
                                    Text(
                                        stringResource(
                                            R.string.ui_closeoutdialog_item_left,
                                            name,
                                            Money.format(left),
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Text(
                                stringResource(
                                    R.string.ui_closeoutdialog_costs_included,
                                    Money.format(reading.expensesCents),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            if (reading.nextDate != null) {
                                Text(
                                    stringResource(
                                        R.string.ui_closeoutdialog_share_next_night,
                                        Dates.short(reading.nextDate),
                                        Money.format(reading.nextRemainingCents),
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                Text(
                                    stringResource(R.string.ui_closeoutdialog_no_next_night),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                stringResource(R.string.ui_closeoutdialog_preview_note),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
            }
        },
        confirmButton = {
            Row {
                TextButton(
                    enabled = completeEarnings && milesValid && odometerValid && draftShifts != null,
                    onClick = shareCloseOut,
                ) { Text(stringResource(R.string.ui_closeoutdialog_share)) }
                TextButton(
                    enabled = completeEarnings && milesValid && odometerValid,
                    onClick = {
                        draftShifts?.let(onSubmit)
                    },
                ) {
                    Text(
                        if (earned > 0L) {
                            stringResource(R.string.ui_closeoutdialog_log_amount, Money.format(earned))
                        } else {
                            stringResource(R.string.ui_mountedscreen_log_the_night)
                        },
                    )
                }
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = {
                    onOpenFull(
                        CloseOutDraft(
                            existing = existingShift,
                            date = date,
                            earnings = drafts,
                            milesText = milesText,
                            odometerText = odometerText,
                            additionalEarningsByDate = draftsByDate - date,
                        ),
                    )
                }, enabled = dates.size == 1 || completeEarnings) { Text(stringResource(R.string.ui_closeoutdialog_full_form)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_closeoutdialog_not_now)) }
            }
        },
    )
}
