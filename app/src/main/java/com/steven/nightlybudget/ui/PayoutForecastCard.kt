package com.steven.nightlybudget.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.PayoutForecastReading
import com.steven.nightlybudget.domain.PlatformForecast
import androidx.compose.ui.res.stringResource
import com.steven.nightlybudget.R

/**
 * The next weekly payout, per app.
 *
 * The figure is the pending money the driver already has on the books. Landed payouts are shown
 * beside it as the usual amount, not added on top: money that has already arrived is history, not
 * a second deposit. Instant-payout apps get a plain line saying they have no scheduled deposit.
 */
@Composable
fun PayoutForecastCard(
    forecast: PayoutForecastReading,
    modifier: Modifier = Modifier,
    onImport: (() -> Unit)? = null,
) {
    PanelCard(modifier = modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                stringResource(R.string.ui_payoutforecastcard_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(R.string.ui_payoutforecastcard_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))

            val weekly = forecast.weeklyLines
            if (weekly.isEmpty()) {
                Text(
                    stringResource(R.string.ui_payoutforecastcard_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            weekly.forEach { line ->
                ForecastLine(line)
            }
            forecast.instantLines.forEach { line ->
                Text(
                    stringResource(R.string.ui_payoutforecastcard_instant_line, line.platform.label),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }

            if (forecast.hasEstimate) {
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                Spacer(Modifier.height(6.dp))
                forecast.expectedDate?.let { day ->
                    KeyValueRow(
                        stringResource(R.string.ui_payoutforecastcard_next_payout_day),
                        Dates.short(day),
                    )
                }
                KeyValueRow(
                    stringResource(R.string.ui_payoutforecastcard_expected_next),
                    Money.format(forecast.totalPendingCents),
                )
            } else if (weekly.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.ui_payoutforecastcard_no_pending_payout),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.ui_payoutforecastcard_footnote),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (onImport != null) {
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onImport,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.ui_payoutforecastcard_import_payouts_from_text_or)) }
            }
        }
    }
}

@Composable
private fun ForecastLine(line: PlatformForecast) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(line.platform.label, style = MaterialTheme.typography.titleSmall)
                line.expectedDate?.let { day ->
                    Text(
                        stringResource(
                            R.string.ui_payoutforecastcard_expected,
                            Dates.short(day),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                text = if (line.hasPending) {
                    Money.format(line.pendingCents)
                } else {
                    stringResource(R.string.ui_payoutforecastcard_none_pending)
                },
                style = if (line.hasPending) MaterialTheme.typography.titleMedium
                else MaterialTheme.typography.bodySmall,
                color = if (line.hasPending) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End,
            )
        }
        Text(
            text = historyLine(line),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        line.versusTypicalCents?.let { diff ->
            Text(
                text = when {
                    diff > 0L -> stringResource(
                        R.string.ui_payoutforecastcard_more_than_usual,
                        Money.format(diff),
                    )
                    diff < 0L -> stringResource(
                        R.string.ui_payoutforecastcard_less_than_usual,
                        Money.format(-diff),
                    )
                    else -> stringResource(R.string.ui_payoutforecastcard_matches_usual)
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (diff >= 0L) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun historyLine(line: PlatformForecast): String {
    val typical = line.typicalCents
        ?: return stringResource(R.string.ui_payoutforecastcard_no_history)
    val count = if (line.historyCount == 1) {
        stringResource(R.string.ui_payoutforecastcard_one_payout)
    } else {
        stringResource(R.string.ui_payoutforecastcard_payouts_count, line.historyCount)
    }
    val average = Money.format(typical)
    return if (line.lowCents != null && line.highCents != null && line.lowCents != line.highCents) {
        stringResource(
            R.string.ui_payoutforecastcard_last_average_range,
            count,
            average,
            Money.format(line.lowCents),
            Money.format(line.highCents),
        )
    } else {
        stringResource(R.string.ui_payoutforecastcard_last_average, count, average)
    }
}
