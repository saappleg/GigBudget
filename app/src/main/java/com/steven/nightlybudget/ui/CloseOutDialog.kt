package com.steven.nightlybudget.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.Coach
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Fuel
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.NightFloor
import com.steven.nightlybudget.domain.Odometer
import com.steven.nightlybudget.domain.Shift
import com.steven.nightlybudget.domain.ShiftClock
import com.steven.nightlybudget.domain.TargetResult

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
    target: TargetResult,
    onDismiss: () -> Unit,
    onSubmit: (Shift) -> Unit,
    onOpenFull: () -> Unit,
) {
    // The close-out asks each app that is switched on what it paid, so a delivery driver is not
    // handed two empty Uber and Lyft fields and a night that can never be closed out.
    val platforms = state.platforms()
    var drafts by remember(platforms) { mutableStateOf(platforms.associateWith { "" }) }
    var milesText by remember { mutableStateOf("") }
    var odometerText by remember { mutableStateOf("") }

    val values = platforms.associateWith { account ->
        Money.parseToCents(drafts[account].orEmpty()) ?: 0L
    }
    val earned = values.values.sum()
    val night = target.nextShift
    val date = defaultShiftDate(state)
    // The ask belongs to the night the clock belonged to, not to whatever the next live night is.
    val asked = if (night?.date == date) night.totalCents else 0L
    val odometer = Fuel.parseOdometer(odometerText)
    val derived = odometer?.let { tenths -> Odometer.measure(state, date, tenths) }
    // A reading is measured, so it wins over a typed number whenever it can be used.
    val miles = derived?.takeIf { it.measured }?.tenths ?: Coach.parseMilesToTenths(milesText) ?: 0
    val startMinute = state.lastShiftStartedAtMillis.takeIf { it > 0L }?.let { millis ->
        java.time.Instant.ofEpochMilli(millis)
            .atZone(java.time.ZoneId.systemDefault())
            .toLocalTime()
            .let { it.hour * 60 + it.minute }
    } ?: -1
    val grade = NightFloor.grade(earned, state.lastShiftMinutes, state.settings.nightFloorCents)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Close out ${Dates.short(date)}") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "What the apps paid and how far you drove. Costs and tips stay on the full form.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                platforms.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { account ->
                            DraftMoneyField(
                                label = account.label,
                                value = drafts[account].orEmpty(),
                                onValueChange = { value -> drafts = drafts + (account to value) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                if (platforms.isEmpty()) {
                    Text(
                        "No gig app is switched on. Turn one on in Settings → Gig apps.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                BudgetField(
                    value = milesText,
                    onValueChange = { text -> milesText = text.filter { it.isDigit() || it == '.' } },
                    label = { Text("Miles driven") },
                    singleLine = true,
                    enabled = derived?.measured != true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    supportingText = if (derived?.measured == true) {
                        { Text("Measured from the odometer below.") }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                BudgetField(
                    value = odometerText,
                    onValueChange = { text -> odometerText = text.filter { it.isDigit() || it == '.' } },
                    label = { Text("Odometer now") },
                    singleLine = true,
                    isError = derived?.problem != null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    supportingText = {
                        val problem = derived?.problem
                        val measured = derived?.takeIf { it.measured }
                        val from = measured?.from
                        Text(
                            when {
                                problem != null -> problem
                                measured != null && from != null ->
                                    "${Coach.tenthsToMiles(measured.tenths)} mi since " +
                                        "${Dates.short(from.date)} — that is what gets logged."
                                else -> Odometer.hint(state, date)
                                    ?: "Optional. No earlier reading yet, so type the miles above."
                            },
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (state.lastShiftMinutes > 0) {
                    Text(
                        "${ShiftClock.short(state.lastShiftMinutes.toLong())} on the clock",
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
                            "${Money.format(earned)} covers the ${Money.format(asked)} this night asked for."
                        } else {
                            "${Money.format(asked - earned)} short of the ${Money.format(asked)} " +
                                "this night asked for."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (earned >= asked) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.error,
                    )
                }
                Spacer(Modifier.height(2.dp))
            }
        },
        confirmButton = {
            TextButton(
                enabled = earned > 0L,
                onClick = {
                    onSubmit(
                        Shift(
                            id = newShiftId(),
                            date = Dates.key(date),
                            uberCents = values[Account.UBER] ?: 0L,
                            lyftCents = values[Account.LYFT] ?: 0L,
                            gigCents = platforms
                                .filter {
                                    it != Account.UBER && it != Account.LYFT &&
                                        (values[it] ?: 0L) > 0L
                                }
                                .associateWith { values[it] ?: 0L },
                            milesTenths = miles,
                            minutes = state.lastShiftMinutes,
                            startMinute = startMinute,
                            odometerTenths = odometer ?: 0,
                        ),
                    )
                },
            ) { Text(if (earned > 0L) "Log ${Money.format(earned)}" else "Log the night") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onOpenFull) { Text("Full form") }
                TextButton(onClick = onDismiss) { Text("Not now") }
            }
        },
    )
}
