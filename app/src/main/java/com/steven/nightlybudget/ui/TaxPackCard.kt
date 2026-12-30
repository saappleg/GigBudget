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
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Entitlements
import com.steven.nightlybudget.domain.Form1099K
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.ProFeature
import com.steven.nightlybudget.domain.Tax1099Check
import com.steven.nightlybudget.domain.Tax1099Line
import com.steven.nightlybudget.domain.TaxPack
import com.steven.nightlybudget.domain.TaxPackBuilder
import com.steven.nightlybudget.domain.TaxQuarter
import com.steven.nightlybudget.domain.YearEndTaxSummaryBuilder
import com.steven.nightlybudget.ui.icons.AppIcons as Icons
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Locale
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
    entitlements: Entitlements = state.settings.entitlements,
    onUpgrade: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val current = remember(today) { TaxQuarter.of(today) }
    var year by rememberSaveable { mutableStateOf(current.year) }
    var quarterNumber by rememberSaveable { mutableStateOf(current.quarter) }
    val quarter = remember(year, quarterNumber) { TaxQuarter.of(year, quarterNumber) }
    val pack = remember(state, year, quarterNumber) { TaxPackBuilder.build(state, quarter) }
    val yearSummary = remember(state, quarter.year) { YearEndTaxSummaryBuilder.build(state, quarter.year) }

    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    val csvSavedTemplate = stringResource(R.string.ui_taxpackcard_csv_saved)
    val saveFailed = stringResource(R.string.ui_taxpackcard_save_failed)
    val clipLabelTemplate = stringResource(R.string.ui_taxpackcard_clip_label)
    val csvCopied = stringResource(R.string.ui_taxpackcard_csv_copied)
    val pdfSavedTemplate = stringResource(R.string.ui_taxpackcard_pdf_saved)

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
            String.format(Locale.getDefault(), csvSavedTemplate, quarter.label)
        } else {
            saveFailed
        }
    }

    val pdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val ok = runCatching {
            context.contentResolver.openOutputStream(uri)?.use {
                it.write(TaxSummaryPdf.bytes(yearSummary))
            } ?: error("no stream")
        }.isSuccess
        status = if (ok) {
            String.format(Locale.getDefault(), pdfSavedTemplate, quarter.year.toString())
        } else {
            saveFailed
        }
    }

    Column(modifier.fillMaxWidth()) {
    // The quarterly pack is the Pro option; recording a tax payment and the 1099-K check below
    // stay free so a free budget still closes its tax loop.
    ProGate(
        entitlements = entitlements,
        feature = ProFeature.TAX_EXPORT,
        onUpgrade = onUpgrade,
        modifier = Modifier.fillMaxWidth(),
    ) {
    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.ui_taxpackcard_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        stringResource(
                            R.string.ui_taxpackcard_quarter_range,
                            quarter.label,
                            quarter.rangeLabel,
                        ),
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
                        contentDescription = stringResource(R.string.ui_taxpackcard_previous_quarter),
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
                        contentDescription = stringResource(R.string.ui_taxpackcard_next_quarter),
                    )
                }
            }
            Text(
                stringResource(R.string.ui_taxpackcard_intro_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            if (!pack.hasData) {
                Text(
                    stringResource(R.string.ui_taxpackcard_empty_quarter, quarter.label),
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
                    ) {
                        Text(stringResource(R.string.ui_taxpackcard_save_csv), maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                clipboard.setClipEntry(
                                    textEntry(
                                        String.format(
                                            Locale.getDefault(),
                                            clipLabelTemplate,
                                            quarter.label,
                                        ),
                                        TaxPackBuilder.csv(pack),
                                    ),
                                )
                                status = csvCopied
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.ui_taxpackcard_copy_csv), maxLines = 1)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { pdfLauncher.launch("gig-budget-tax-year-${quarter.year}.pdf") },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.ui_taxpackcard_save_year_pdf))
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
    KeyValueRow(stringResource(R.string.ui_taxpackcard_nights), "${pack.nights}")
    KeyValueRow(
        stringResource(R.string.ui_taxpackcard_total_earnings),
        Money.format(pack.grossCents),
    )
    pack.platformGross.forEach { (account, cents) ->
        if (cents > 0L) KeyValueRow("  ${account.label}", Money.format(cents))
    }
    KeyValueRow(
        "  " + stringResource(R.string.ui_taxpackcard_of_which_tips),
        Money.format(pack.tipsCents),
    )
    KeyValueRow(stringResource(R.string.ui_taxpackcard_business_miles), pack.milesLabel)
    KeyValueRow(stringResource(R.string.ui_taxpackcard_fuel), Money.format(pack.gasCents))
    KeyValueRow(stringResource(R.string.ui_taxpackcard_car_costs), Money.format(pack.carCostsCents))
    pack.carCostsByKind.forEach { line ->
        KeyValueRow("  ${line.label}", Money.format(line.cents))
    }
    if (pack.setAsidePercent > 0) {
        KeyValueRow(
            stringResource(R.string.ui_taxpackcard_tax_set_aside, pack.setAsidePercent),
            Money.format(pack.setAsideCents),
            MaterialTheme.colorScheme.primary,
        )
    } else {
        Text(
            stringResource(R.string.ui_taxpackcard_tax_set_aside_off),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
    Spacer(Modifier.height(4.dp))
    Text(
        stringResource(R.string.ui_taxpackcard_pack_note),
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
    val context = LocalContext.current
    val paidThrough = Dates.parse(state.settings.taxPaidThrough)
    var payDate by remember(today) { mutableStateOf(today) }
    var paymentStatus by remember { mutableStateOf<String?>(null) }

    Text(
        stringResource(R.string.ui_taxpackcard_record_tax_payment),
        style = MaterialTheme.typography.titleSmall,
    )
    Text(
        if (paidThrough != null) {
            stringResource(R.string.ui_taxpackcard_payments_through, Dates.withYear(paidThrough))
        } else {
            stringResource(R.string.ui_taxpackcard_no_payment_yet)
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(6.dp))
    DatePickerRow(
        label = stringResource(R.string.ui_taxpackcard_covers_through),
        date = payDate,
        onDateSelected = {
            payDate = it
            paymentStatus = null
        },
    )
    Spacer(Modifier.height(6.dp))
    val paymentRecordedTemplate = stringResource(R.string.ui_taxpackcard_payment_recorded)
    OutlinedButton(
        onClick = {
            onRecordTaxPayment(payDate)
            paymentStatus = String.format(
                Locale.getDefault(),
                paymentRecordedTemplate,
                Dates.withYear(payDate),
            )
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

    // Every gig app gets its own form: the built-in apps and any app the driver added. Amounts
    // are stored by platform order in a saveable list, so a rotation keeps what was typed.
    val platforms = state.gigAccounts()
    var formTexts by rememberSaveable(year) { mutableStateOf(ArrayList<String>()) }
    var formErrors by remember { mutableStateOf(emptySet<String>()) }
    fun formText(account: Account): String {
        val index = platforms.indexOf(account)
        return if (index in formTexts.indices) formTexts[index] else ""
    }
    fun setFormText(account: Account, value: String) {
        val index = platforms.indexOf(account)
        if (index < 0) return
        val copy = ArrayList(formTexts)
        while (copy.size <= index) copy.add("")
        copy[index] = value
        formTexts = copy
    }
    var inputStatus by remember { mutableStateOf<String?>(null) }
    var check by remember { mutableStateOf<Tax1099Check?>(null) }

    Text(
        stringResource(R.string.ui_taxpackcard_check_title),
        style = MaterialTheme.typography.titleSmall,
    )
    Text(
        stringResource(R.string.ui_taxpackcard_1099_intro, year),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(6.dp))
    platforms.chunked(2).forEach { pair ->
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            pair.forEach { platform ->
                val bad = platform.id in formErrors
                BudgetField(
                    value = formText(platform),
                    onValueChange = {
                        setFormText(platform, it)
                        formErrors = formErrors - platform.id
                        inputStatus = null
                        check = null
                    },
                    label = {
                        Text(stringResource(R.string.ui_taxpackcard_form_1099_k, platform.label))
                    },
                    prefix = { Text("$") },
                    singleLine = true,
                    isError = bad,
                    supportingText = if (bad) {
                        { Text(stringResource(R.string.ui_taxpackcard_use_a_number_like_12)) }
                    } else {
                        null
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                )
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    val useNumberLike = stringResource(R.string.ui_taxpackcard_use_a_number_like_12)
    val noGigApp = stringResource(R.string.ui_taxpackcard_no_gig_app_for_1099)
    val enterOneAmount = stringResource(R.string.ui_taxpackcard_enter_one_form_amount)
    Button(
        onClick = {
            fun parseField(text: String): Pair<Long?, Boolean> {
                if (text.isBlank()) return null to false
                val cents = Money.parseToCents(text)
                return cents to (cents == null)
            }
            val parsed = platforms.associateWith { platform -> parseField(formText(platform)) }
            formErrors = parsed.filterValues { it.second }.keys.map { it.id }.toSet()
            val amounts = parsed.mapValues { it.value.first }
            if (formErrors.isNotEmpty()) {
                check = null
                inputStatus = useNumberLike
            } else if (amounts.isEmpty() || amounts.values.all { it == null }) {
                check = null
                inputStatus = if (platforms.isEmpty()) {
                    noGigApp
                } else {
                    enterOneAmount
                }
            } else {
                inputStatus = null
                check = Form1099K.check(state, year, amounts)
            }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(R.string.ui_taxpackcard_check_against_year, year)) }
    inputStatus?.let { message ->
        Text(
            message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
    val notEntered = stringResource(R.string.ui_taxpackcard_not_entered)
    check?.let { result ->
        result.lines.forEach { line ->
            Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                Text(line.platform.label, style = MaterialTheme.typography.titleSmall)
                KeyValueRow(
                    stringResource(R.string.ui_taxpackcard_form_line),
                    line.reportedCents?.let { Money.format(it) } ?: notEntered,
                )
                KeyValueRow(
                    stringResource(R.string.ui_taxpackcard_logged_in_app),
                    Money.format(line.loggedCents),
                )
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
                stringResource(R.string.ui_taxpackcard_difference_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
