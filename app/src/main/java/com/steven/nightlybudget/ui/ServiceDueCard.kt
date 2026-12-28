package com.steven.nightlybudget.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.Fuel
import com.steven.nightlybudget.domain.ServiceDue
import com.steven.nightlybudget.domain.ServiceDueReading
import java.time.LocalDate
import androidx.compose.ui.res.stringResource
import com.steven.nightlybudget.R

/**
 * When the next service is due, measured from the odometer readings the driver already logs.
 *
 * The interval and the last service reading are the driver's own numbers. The card shows the
 * reading it measured from, where that reading came from, and a dated estimate only when the
 * driver's own recent miles per day support one.
 */
@Composable
fun ServiceDueCard(
    state: AppState,
    today: LocalDate,
    onSave: (intervalMiles: Int, lastServiceMiles: Int, lastServiceDate: LocalDate?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val reading = remember(
        state.settings.serviceIntervalMiles,
        state.settings.lastServiceMiles,
        state.settings.lastServiceDate,
        state.shifts,
        state.fillUps,
        today,
    ) {
        ServiceDue.read(state, today)
    }
    var editing by remember { mutableStateOf(false) }

    PanelCard(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Service due",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = { editing = true },
                    modifier = Modifier.heightIn(min = 44.dp),
                ) {
                    Text(if (reading.isTracked) "Edit" else "Set up")
                }
            }
            Text(
                reading.message,
                style = MaterialTheme.typography.bodySmall,
                color = when {
                    reading.isOverdue -> MaterialTheme.colorScheme.error
                    reading.isDueSoon -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )

            if (reading.hasMeasurement) {
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatTile(
                        "Since service",
                        reading.milesSinceLabel.orEmpty(),
                        Modifier.weight(1f),
                    )
                    StatTile(
                        if (reading.isOverdue) "Past due" else "Until due",
                        reading.milesUntilLabel.orEmpty(),
                        Modifier.weight(1f),
                        valueColor = if (reading.isOverdue) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                }
            }

            reading.latestReadingLabel?.let { latest ->
                Spacer(Modifier.height(8.dp))
                Text(
                    "Newest odometer: $latest.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (reading.hasMeasurement) {
                Spacer(Modifier.height(4.dp))
                val rate = reading.rateLabel
                val date = reading.estimatedDateLabel
                Text(
                    when {
                        rate != null && date != null ->
                            "At your recent $rate: around $date. Interval ${reading.intervalMiles} mi."
                        rate != null ->
                            "At your recent $rate. Interval ${reading.intervalMiles} mi."
                        else -> "Interval ${reading.intervalMiles} mi. Not enough dated readings " +
                            "yet to give miles per day or a date."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!reading.isTracked) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "Readings come from the odometer on fill-ups and close-outs. Nothing is " +
                        "guessed when no reading exists.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (editing) {
        ServiceEditDialog(
            reading = reading,
            onDismiss = { editing = false },
            onSave = { interval, miles, date ->
                onSave(interval, miles, date)
                editing = false
            },
        )
    }
}

/** Reads "148230", "148,230" or "148230.5" as a whole-mile odometer figure, rounded to the mile. */
private fun parseWholeMiles(input: String): Int? {
    val trimmed = input.trim()
    if (trimmed.isEmpty()) return null
    val tenths = Fuel.parseOdometer(trimmed) ?: return null
    return (tenths + 5) / 10
}

/** Keeps digits and at most one decimal point, up to seven digits either side of it. */
private fun sanitizeOdometerInput(input: String): String {
    val cleaned = input.filter { it.isDigit() || it == '.' }
    val dot = cleaned.indexOf('.')
    val single = if (dot < 0) cleaned else {
        cleaned.substring(0, dot) + "." + cleaned.substring(dot + 1).replace(".", "")
    }
    return single.take(9)
}

@Composable
private fun ServiceEditDialog(
    reading: ServiceDueReading,
    onDismiss: () -> Unit,
    onSave: (intervalMiles: Int, lastServiceMiles: Int, lastServiceDate: LocalDate?) -> Unit,
) {
    var intervalText by remember {
        mutableStateOf(reading.intervalMiles.takeIf { it > 0 }?.toString() ?: "")
    }
    var odometerText by remember {
        mutableStateOf(reading.lastServiceMiles.takeIf { it > 0 }?.toString() ?: "")
    }
    var date by remember { mutableStateOf(reading.lastServiceDate) }

    val interval = if (intervalText.isBlank()) 0 else intervalText.trim().toIntOrNull()
    val intervalInvalid = interval == null || (interval != null && interval > 100_000)
    val odometerMiles = if (odometerText.isBlank()) 0 else parseWholeMiles(odometerText)
    val odometerInvalid = odometerText.isNotBlank() && odometerMiles == null
    val odometerTooLarge = (odometerMiles ?: 0) > 2_000_000
    val needsOdometer = (interval ?: 0) > 0 && (odometerMiles ?: 0) <= 0
    val valid = !intervalInvalid && !odometerInvalid && !odometerTooLarge && !needsOdometer

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_serviceduecard_service_tracking)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    "Set how many miles your car goes between services, the odometer at the last " +
                        "one and when it was. The interval is your own number.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                BudgetField(
                    value = intervalText,
                    onValueChange = { input ->
                        intervalText = input.filter { it.isDigit() }.take(6)
                    },
                    label = { Text(stringResource(R.string.ui_serviceduecard_miles_between_services)) },
                    suffix = { Text(stringResource(R.string.ui_dialogs_mi)) },
                    singleLine = true,
                    isError = intervalInvalid,
                    supportingText = {
                        Text(
                            when {
                                intervalInvalid -> "Use whole miles, e.g. 5000."
                                else -> "Leave blank or 0 to turn tracking off."
                            },
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                BudgetField(
                    value = odometerText,
                    onValueChange = { input -> odometerText = sanitizeOdometerInput(input) },
                    label = { Text(stringResource(R.string.ui_serviceduecard_odometer_at_last_service)) },
                    suffix = { Text(stringResource(R.string.ui_dialogs_mi)) },
                    singleLine = true,
                    isError = odometerInvalid || odometerTooLarge || needsOdometer,
                    supportingText = {
                        Text(
                            when {
                                odometerInvalid -> "Use a number like 148230.5."
                                odometerTooLarge -> "That reading is too large. Check the odometer."
                                needsOdometer -> "Add the odometer at that service, or set the interval to 0."
                                else -> "Whole miles or one decimal, as it reads on the dash."
                            },
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                DatePickerRow(
                    label = "Date of last service",
                    date = date,
                    onDateSelected = { date = it },
                    allowClear = true,
                    onClear = { date = null },
                    supporting = "Optional. The miles-per-day rate uses readings from this day onward.",
                )
                if (reading.isTracked) {
                    TextButton(
                        onClick = { onSave(0, reading.lastServiceMiles, reading.lastServiceDate) },
                        modifier = Modifier.heightIn(min = 44.dp),
                    ) {
                        Text(stringResource(R.string.ui_serviceduecard_turn_tracking_off))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    onSave(interval ?: 0, odometerMiles ?: 0, date)
                },
            ) {
                Text(stringResource(R.string.ui_dialogs_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
    )
}
