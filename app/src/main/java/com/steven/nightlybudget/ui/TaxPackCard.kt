package com.steven.nightlybudget.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Form1099K
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.Tax1099Check
import com.steven.nightlybudget.domain.Tax1099Line
import com.steven.nightlybudget.domain.TaxPack
import com.steven.nightlybudget.domain.TaxPackBuilder
import com.steven.nightlybudget.domain.TaxQuarter
import com.steven.nightlybudget.ui.icons.AppIcons as Icons
import kotlinx.coroutines.launch
import java.time.LocalDate
import androidx.compose.ui.res.stringResource
import com.steven.nightlybudget.R

/**
 * The quarterly tax pack: one calendar quarter of logged driving, built into a CSV or plain-text
 * summary for a preparer. Nothing here guesses a mileage rate, a deduction or a bracket — the
 * figures are reported as logged, and the set-aside is the driver's own rate from Plan.
 *
 * It also holds the two things that close the tax loop: recording that a payment was made through
 * a date (so the envelope stops asking), and checking the yearly 1099-K forms against the nights
 * logged for the same year. Neither one changes any logged night.
 */
@Composable
fun TaxPackCard(
    state: AppState,
    today: LocalDate,
    onRecordTaxPayment: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val current = remember(today) { TaxQuarter.of(today) }
    var year by rememberSaveable { mutableStateOf(current.year) }
    var quarterNumber by rememberSaveable { mutableStateOf(current.quarter) }
    val quarter = remember(year, quarterNumber) { TaxQuarter.of(year, quarterNumber) }
    val pack = remember(state, year, quarterNumber) { TaxPackBuilder.build(state, quarter) }

    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }

    val csvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val ok = runCatching {
            context.contentResolver.openOutputStream(uri)?.use {
                it.write(TaxPackBuilder.csv(pack).toByteArray())
            } ?: error("no stream")
        }.isSuccess
        status = if (ok) {
            "Tax pack CSV saved for ${quarter.label}."
        } else {
            "Could not save that file."
        }
    }

    Column(modifier.fillMaxWidth()) {
    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Quarterly tax pack", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${quarter.label} · ${quarter.rangeLabel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = {
                        val previous = quarter.previous()
                        year = previous.year
                        quarterNumber = previous.quarter
                        status = null
                    },
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = "Previous quarter",
                    )
                }
                IconButton(
                    onClick = {
                        val next = quarter.next()
                        year = next.year
                        quarterNumber = next.quarter
                        status = null
                    },
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "Next quarter",
                    )
                }
            }
            Text(
                "What the app logged in this quarter, ready to hand to a preparer. No mileage rate, " +
                    "deduction or bracket is worked out here — those stay with you or your preparer.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            if (!pack.hasData) {
                Text(
                    "Nothing is logged for ${quarter.label}. Log shifts, fill-ups or car costs, or " +
                        "pick another quarter.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                PackLines(pack)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            csvLauncher.launch("gig-budget-tax-${quarter.year}-Q${quarter.quarter}.csv")
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text("Save CSV", maxLines = 1) }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                clipboard.setClipEntry(
                                    textEntry("Tax pack ${quarter.label}", TaxPackBuilder.csv(pack)),
                                )
                                status = "Tax pack CSV copied to the clipboard."
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text("Copy CSV", maxLines = 1) }
                }
            }
            status?.let { message ->
                Spacer(Modifier.height(6.dp))
                Text(
                    message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            TaxClosingRows(state = state, year = quarter.year, today = today, onRecordTaxPayment = onRecordTaxPayment)
        }
    }
    }
}

/** The quarter's figures, written as plain labelled rows. */
@Composable
private fun PackLines(pack: TaxPack) {
    KeyValueRow("Nights", "${pack.nights}")
    KeyValueRow("Total earnings", Money.format(pack.grossCents))
    pack.platformGross.forEach { (account, cents) ->
        if (cents > 0L) KeyValueRow("  ${account.label}", Money.format(cents))
    }
    KeyValueRow("  of which tips", Money.format(pack.tipsCents))
    KeyValueRow("Business miles", pack.milesLabel)
    KeyValueRow("Fuel", Money.format(pack.gasCents))
    KeyValueRow("Car costs", Money.format(pack.carCostsCents))
    pack.carCostsByKind.forEach { line ->
        KeyValueRow("  ${line.label}", Money.format(line.cents))
    }
    if (pack.setAsidePercent > 0) {
        KeyValueRow(
            "Tax set aside · ${pack.setAsidePercent}%",
            Money.format(pack.setAsideCents),
            MaterialTheme.colorScheme.primary,
        )
    } else {
        Text(
            "Tax set-aside is off. Pick a rate on the tax envelope in Plan to include it here.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
    Spacer(Modifier.height(4.dp))
    Text(
        "Miles are the miles logged on the nights. Fuel comes from fill-ups, or from gas typed on " +
            "a night when no fill-up is logged for that date.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * Records a tax payment through a date and checks the yearly 1099-K forms against the app's log.
 * Both are actions on the selected quarter's year; neither edits a logged night.
 */
@Composable
private fun TaxClosingRows(
    state: AppState,
    year: Int,
    today: LocalDate,
    onRecordTaxPayment: (LocalDate) -> Unit,
) {
    val paidThrough = Dates.parse(state.settings.taxPaidThrough)
    var payDate by remember(today) { mutableStateOf(today) }
    var paymentStatus by remember { mutableStateOf<String?>(null) }

    Text("Record a tax payment", style = MaterialTheme.typography.titleSmall)
    Text(
        if (paidThrough != null) {
            "Payments recorded through ${Dates.withYear(paidThrough)}. The envelope now counts " +
                "from the day after that date."
        } else {
            "No tax payment recorded yet. The envelope counts from the day after the last deadline."
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(6.dp))
    DatePickerRow(
        label = "Covers earnings through",
        date = payDate,
        onDateSelected = {
            payDate = it
            paymentStatus = null
        },
    )
    Spacer(Modifier.height(6.dp))
    OutlinedButton(
        onClick = {
            onRecordTaxPayment(payDate)
            paymentStatus = "Tax payment recorded through ${Dates.withYear(payDate)}."
        },
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(R.string.ui_taxpackcard_record_payment)) }
    paymentStatus?.let { message ->
        Text(
            message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 4.dp),
        )
    }

    Spacer(Modifier.height(12.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    Spacer(Modifier.height(12.dp))

    var uberText by rememberSaveable(year) { mutableStateOf("") }
    var lyftText by rememberSaveable(year) { mutableStateOf("") }
    var uberError by remember { mutableStateOf(false) }
    var lyftError by remember { mutableStateOf(false) }
    var inputStatus by remember { mutableStateOf<String?>(null) }
    var check by remember { mutableStateOf<Tax1099Check?>(null) }

    Text("1099-K check", style = MaterialTheme.typography.titleSmall)
    Text(
        "Type the yearly gross from each form to compare with the nights logged in $year. This " +
            "only compares the two; it does not change any shift.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BudgetField(
            value = uberText,
            onValueChange = {
                uberText = it
                uberError = false
                inputStatus = null
                check = null
            },
            label = { Text(stringResource(R.string.ui_taxpackcard_uber_1099_k)) },
            prefix = { Text("$") },
            singleLine = true,
            isError = uberError,
            supportingText = if (uberError) {
                { Text(stringResource(R.string.ui_taxpackcard_use_a_number_like_12)) }
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.weight(1f),
        )
        BudgetField(
            value = lyftText,
            onValueChange = {
                lyftText = it
                lyftError = false
                inputStatus = null
                check = null
            },
            label = { Text(stringResource(R.string.ui_taxpackcard_lyft_1099_k)) },
            prefix = { Text("$") },
            singleLine = true,
            isError = lyftError,
            supportingText = if (lyftError) {
                { Text(stringResource(R.string.ui_taxpackcard_use_a_number_like_12)) }
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.weight(1f),
        )
    }
    Spacer(Modifier.height(6.dp))
    Button(
        onClick = {
            fun parseField(text: String): Pair<Long?, Boolean> {
                if (text.isBlank()) return null to false
                val cents = Money.parseToCents(text)
                return cents to (cents == null)
            }
            val (uberCents, uberBad) = parseField(uberText)
            val (lyftCents, lyftBad) = parseField(lyftText)
            uberError = uberBad
            lyftError = lyftBad
            if (uberBad || lyftBad) {
                check = null
                inputStatus = "Use a number like 12,345.00"
            } else if (uberCents == null && lyftCents == null) {
                check = null
                inputStatus = "Enter at least one form amount."
            } else {
                inputStatus = null
                check = Form1099K.check(state, year, uberCents, lyftCents)
            }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Check against $year") }
    inputStatus?.let { message ->
        Text(
            message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
    check?.let { result ->
        result.lines.forEach { line ->
            Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                Text(line.platform.label, style = MaterialTheme.typography.titleSmall)
                KeyValueRow(
                    "Form 1099-K",
                    line.reportedCents?.let { Money.format(it) } ?: "Not entered",
                )
                KeyValueRow("Logged in app", Money.format(line.loggedCents))
                Text(
                    Form1099K.verdictText(line),
                    style = MaterialTheme.typography.bodySmall,
                    color = when (line.verdict) {
                        Tax1099Line.Verdict.MATCH -> MaterialTheme.colorScheme.primary
                        Tax1099Line.Verdict.LOGGED_LOWER,
                        Tax1099Line.Verdict.LOGGED_HIGHER -> MaterialTheme.colorScheme.error
                        Tax1099Line.Verdict.NOT_ENTERED -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
        if (result.hasAny) {
            Spacer(Modifier.height(6.dp))
            Text(
                "A difference can come from nights logged on another phone, cash rides, or a shift " +
                    "dated in a different year. Check the log before filing.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
