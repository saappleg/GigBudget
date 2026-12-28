package com.steven.nightlybudget.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.CostPerMile
import com.steven.nightlybudget.domain.Money
import java.time.LocalDate

/**
 * The car's yearly upkeep plan beside what its own logged costs came to per mile.
 *
 * The plan is one number in Settings; the measurement is the driver's own repairs, tyres, services
 * and insurance over the miles covered in the same window. Fuel stays out of the comparison — the
 * pump log already counts it — and is shown on its own line when the fill-ups support a figure. The
 * card never edits Settings: it only puts the two readings next to each other.
 */
@Composable
fun CostPerMileCard(state: AppState, today: LocalDate, modifier: Modifier = Modifier) {
    val reading = remember(state.carCosts, state.shifts, state.fillUps, state.settings, today) {
        CostPerMile.read(state, today)
    }
    PanelCard(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("Measured cost per mile", style = MaterialTheme.typography.titleMedium)
            Text(
                "Your upkeep plan beside what repairs, tyres, services and insurance actually " +
                    "cost per mile driven. Fuel is kept out of the comparison.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))

            if (!reading.hasReading) {
                Text(
                    "Add the yearly upkeep and miles in Settings → The car to set a plan. Log a " +
                        "repair, tyres or insurance in Money → Car cost history to measure what " +
                        "the car really costs.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(
                    "Planned in Settings",
                    reading.estimateLabel,
                    Modifier.weight(1f),
                )
                StatTile(
                    "Logged costs",
                    reading.measuredLabel,
                    Modifier.weight(1f),
                    valueColor = if (reading.aboveEstimate) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
            }

            if (reading.hasMeasured) {
                Spacer(Modifier.height(8.dp))
                when {
                    !reading.hasEstimate -> Text(
                        "Measured ${reading.measuredLabel} from your logged costs. Add the yearly " +
                            "upkeep in Settings → The car to compare it with a plan.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    reading.aboveEstimate -> Text(
                        "Measured ${reading.measuredLabel} against a planned ${reading.estimateLabel}: " +
                            "the car is costing more than the plan.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    reading.belowEstimate -> Text(
                        "Measured ${reading.measuredLabel} against a planned ${reading.estimateLabel}: " +
                            "the plan is holding.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> Text(
                        "Measured ${reading.measuredLabel}, the same as the planned " +
                            "${reading.estimateLabel}.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val sample = reading.sampleLabel
                if (sample != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "From ${reading.totalCostLabel} across ${reading.costRows} " +
                            "${if (reading.costRows == 1) "cost" else "costs"} over $sample.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (reading.smallSample) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Small sample: under ${CostPerMile.SMALL_SAMPLE_MILES} miles or " +
                            "${CostPerMile.SMALL_SAMPLE_DAYS} days. Treat it as a hint, not a rate yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (reading.totalCostCents > 0L) {
                        "${reading.totalCostLabel} in logged costs, but no miles to divide it by. " +
                            "Log an odometer reading on a fill-up or at close-out."
                    } else {
                        "No repairs, tyres, services or insurance logged yet. Add a car cost in " +
                            "Money → Car cost history to measure this."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (reading.fuelPerMileCents > 0L) {
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Spacer(Modifier.height(6.dp))
                KeyValueRow("Fuel, logged separately", "${Money.format(reading.fuelPerMileCents)}/mi")
                Text(
                    "From two full tanks. Not added to the logged wear figure, because a pump " +
                        "receipt is already counted as fuel spending.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (reading.byKind.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Spacer(Modifier.height(6.dp))
                reading.byKind.forEach { total ->
                    KeyValueRow(total.label, Money.format(total.cents))
                }
            }
        }
    }
}
