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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.steven.nightlybudget.R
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
            Text(
                stringResource(R.string.ui_costpermilecard_measured_cost_per_mile),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(R.string.ui_costpermilecard_intro),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))

            if (!reading.hasReading) {
                Text(
                    stringResource(R.string.ui_costpermilecard_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(
                    stringResource(R.string.ui_costpermilecard_planned_in_settings),
                    reading.estimateLabel,
                    Modifier.weight(1f),
                )
                StatTile(
                    stringResource(R.string.ui_costpermilecard_logged_costs),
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
                        stringResource(
                            R.string.ui_costpermilecard_measured_no_plan,
                            reading.measuredLabel,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    reading.aboveEstimate -> Text(
                        stringResource(
                            R.string.ui_costpermilecard_measured_above,
                            reading.measuredLabel,
                            reading.estimateLabel,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    reading.belowEstimate -> Text(
                        stringResource(
                            R.string.ui_costpermilecard_measured_below,
                            reading.measuredLabel,
                            reading.estimateLabel,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> Text(
                        stringResource(
                            R.string.ui_costpermilecard_measured_same,
                            reading.measuredLabel,
                            reading.estimateLabel,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val sample = reading.sampleLabel
                if (sample != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(
                            R.string.ui_costpermilecard_from_sample,
                            reading.totalCostLabel,
                            reading.costRows,
                            stringResource(
                                if (reading.costRows == 1) R.string.ui_costpermilecard_cost_one
                                else R.string.ui_costpermilecard_cost_other,
                            ),
                            sample,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (reading.smallSample) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(
                            R.string.ui_costpermilecard_small_sample,
                            CostPerMile.SMALL_SAMPLE_MILES,
                            CostPerMile.SMALL_SAMPLE_DAYS,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (reading.totalCostCents > 0L) {
                        stringResource(
                            R.string.ui_costpermilecard_no_miles,
                            reading.totalCostLabel,
                        )
                    } else {
                        stringResource(R.string.ui_costpermilecard_nothing_logged)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (reading.fuelPerMileCents > 0L) {
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Spacer(Modifier.height(6.dp))
                KeyValueRow(
                    stringResource(R.string.ui_costpermilecard_fuel_separate),
                    "${Money.format(reading.fuelPerMileCents)}/mi",
                )
                Text(
                    stringResource(R.string.ui_costpermilecard_fuel_note),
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
