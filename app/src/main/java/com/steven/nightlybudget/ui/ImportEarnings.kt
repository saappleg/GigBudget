package com.steven.nightlybudget.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.EarningsImport
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.Shift
import com.steven.nightlybudget.domain.ScannedShift
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.compose.ui.res.stringResource
import com.steven.nightlybudget.R

/**
 * The earnings import: paste the text, or arrive here with the text already read from a screenshot.
 * The platform is the driver's to state, every night is listed before it is saved, and a night that
 * is already logged is amended rather than duplicated.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ImportEarningsDialog(
    today: LocalDate,
    platforms: List<Account>,
    onDismiss: () -> Unit,
    onImport: (EarningsImport.MergePlan) -> Unit,
    initialPlatform: Account = Account.UBER,
    initialText: String = "",
    existing: List<Shift> = emptyList(),
) {
    var platform by remember(platforms) {
        mutableStateOf(
            initialPlatform.takeIf { it in platforms }
                ?: platforms.firstOrNull()
                ?: Account.UBER,
        )
    }
    var text by remember { mutableStateOf(initialText) }
    val nights by produceState(
        initialValue = emptyList<ScannedShift>(),
        key1 = text,
        key2 = platform,
        key3 = today,
    ) {
        if (text.isBlank()) {
            value = emptyList()
        } else {
            delay(120)
            value = withContext(Dispatchers.Default) {
                EarningsImport.parse(text, today, platform)
            }
        }
    }
    val planResult by produceState<EarningsImport.MergePlan?>(
        initialValue = null,
        key1 = nights,
        key2 = existing,
    ) {
        value = withContext(Dispatchers.Default) { EarningsImport.plan(existing, nights) }
    }
    val emptyPlan = remember { EarningsImport.MergePlan(emptyList(), emptyList()) }
    val plan = planResult ?: emptyPlan

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_importearnings_import_earnings)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Scan a screenshot or paste the text from one of your gig apps' " +
                        "earnings screens, and say which app it is. Each night it recognises is " +
                        "listed before anything is saved.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    platforms.forEach { account ->
                        FilterChip(
                            selected = platform == account,
                            onClick = { platform = account },
                            label = { Text(account.label) },
                        )
                    }
                }
                if (platforms.isEmpty()) {
                    Text(
                        text = "No gig app is switched on. Turn one on in Settings → Gig apps.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                BudgetField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(R.string.ui_importearnings_paste_earnings_text)) },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth(),
                )
                when {
                    text.isBlank() -> Text(
                        text = "Try: Mon, Mar 2   $131.40",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    nights.isEmpty() -> Text(
                        text = "No nights found yet. A weekday or a date next to each amount is " +
                            "what makes a row readable.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )

                    else -> {
                        HorizontalDivider()
                        Text(
                            text = "${nights.size} night${if (nights.size == 1) "" else "s"} · " +
                                Money.format(EarningsImport.totalCents(nights)),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            itemsIndexed(nights, key = { index, night -> "${night.date}-$index" }) { _, night ->
                                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                                    Text(
                                        text = Dates.short(night.date) + (
                                            if (night.hasTime) {
                                                " · ${Dates.clockLabel(LocalTime.of(night.atMinute / 60, night.atMinute % 60))}"
                                            } else {
                                                ""
                                            }
                                            ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = Money.format(night.cents),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                            }
                        }
                        if (plan.amends.isNotEmpty()) {
                            Text(
                                text = if (plan.amends.size == 1) {
                                    "One of these is already logged, so its figure is replaced and " +
                                        "the rest of that night is kept."
                                } else {
                                    "${plan.amends.size} of these are already logged, so their " +
                                        "figures are replaced and the rest of those nights are kept."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Text(
                            text = "A time on the screen is kept with the night, so the hour it " +
                                "paid can be read later. Totals and week headers are skipped, so a " +
                                "summary cannot import itself twice.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = planResult != null && !plan.isEmpty && platforms.isNotEmpty(),
                onClick = { onImport(plan) },
            ) { Text(if (plan.isEmpty) "Import" else "Import ${plan.nights}") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
    )
}
