package com.steven.nightlybudget.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.steven.nightlybudget.data.ScreenshotTextReader
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.Payout
import com.steven.nightlybudget.domain.PayoutImport
import com.steven.nightlybudget.domain.PayoutImportReading
import com.steven.nightlybudget.domain.PayoutImportRow
import com.steven.nightlybudget.ui.icons.AppIcons as Icons
import kotlinx.coroutines.launch
import java.time.LocalDate
import androidx.compose.ui.res.stringResource
import com.steven.nightlybudget.R

/** One parsed payout the driver is reviewing; every field can still be changed before adding it. */
private data class ImportDraft(
    val date: LocalDate,
    val platform: Account,
    val amount: String,
    val include: Boolean,
    val line: String,
)

/**
 * Review-first payout import.
 *
 * Cash-out statements arrive as text, as a screenshot, or both. The screen reads candidate rows
 * from either source and never saves on its own: each row is shown with its date, app and amount,
 * and only the ticked rows are added when the driver taps the confirm button.
 */
@Composable
fun PayoutImportDialog(
    fallbackPlatform: Account,
    /** The gig apps a row may be filed under, the built-ins and the driver's added apps alike. */
    platforms: List<Account>,
    onDismiss: () -> Unit,
    onAdd: (List<Payout>) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val screenshotFailed = stringResource(R.string.ui_payoutimportdialog_screenshot_failed)
    val choices = platforms.filter { it.gig }.ifEmpty { Account.GIGS }
    var fallback by remember {
        mutableStateOf(if (fallbackPlatform in choices) fallbackPlatform else choices.first())
    }
    var text by remember { mutableStateOf("") }
    var reading by remember { mutableStateOf(false) }
    var parsed by remember { mutableStateOf<PayoutImportReading?>(null) }
    var drafts by remember { mutableStateOf<List<ImportDraft>>(emptyList()) }
    var message by remember { mutableStateOf<String?>(null) }

    fun parse(source: String) {
        val result = PayoutImport.parse(source, fallback)
        parsed = result
        message = null
        drafts = result.rows.map { row ->
            ImportDraft(
                date = row.date,
                platform = row.platform,
                amount = Money.plain(row.cents),
                include = true,
                line = row.line,
            )
        }
    }

    fun updateDraft(index: Int, transform: (ImportDraft) -> ImportDraft) {
        drafts = drafts.mapIndexed { at, draft -> if (at == index) transform(draft) else draft }
    }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            reading = true
            val read = ScreenshotTextReader.read(context, uri)
            reading = false
            if (read.isNullOrBlank()) {
                message = screenshotFailed
            } else {
                text = read
                parse(read)
            }
        }
    }

    val included = drafts.filter { draft ->
        draft.include && (Money.parseToCents(draft.amount) ?: 0L) > 0L
    }
    val skipped = parsed?.skippedLines ?: 0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_payoutimportdialog_import_payouts)) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    stringResource(R.string.ui_payoutimportdialog_intro),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                PlatformDropdown(
                    selected = fallback,
                    onSelect = { fallback = it },
                    platforms = choices,
                    label = stringResource(R.string.ui_payoutimportdialog_fallback_app_label),
                )
                BudgetField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(R.string.ui_payoutimportdialog_payout_text)) },
                    placeholder = {
                        Text(stringResource(R.string.ui_payoutimportdialog_example_placeholder))
                    },
                    minLines = 3,
                    maxLines = 6,
                    supportingText = {
                        Text(stringResource(R.string.ui_payoutimportdialog_one_payout_per_line_is))
                    },
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = { parse(text) },
                        enabled = text.isNotBlank() && !reading,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            stringResource(R.string.ui_payoutimportdialog_read_text),
                            maxLines = 1,
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            picker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                        enabled = !reading,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            if (reading) stringResource(R.string.ui_payoutimportdialog_reading)
                            else stringResource(R.string.ui_payoutimportdialog_pick_screenshot),
                            maxLines = 1,
                        )
                    }
                }
                message?.let { note ->
                    Text(
                        note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                parsed?.let { result ->
                    val resultText = if (result.isEmpty) {
                        stringResource(R.string.ui_payoutimportdialog_none_found)
                    } else {
                        val found = if (result.rows.size == 1) {
                            stringResource(R.string.ui_payoutimportdialog_found_one)
                        } else {
                            stringResource(
                                R.string.ui_payoutimportdialog_found_many,
                                result.rows.size,
                            )
                        }
                        val skippedText = if (skipped > 0) {
                            val skippedLabel = if (skipped == 1) {
                                stringResource(R.string.ui_payoutimportdialog_other_line_skipped_one)
                            } else {
                                stringResource(
                                    R.string.ui_payoutimportdialog_other_lines_skipped_many,
                                    skipped,
                                )
                            }
                            " · " + skippedLabel
                        } else {
                            ""
                        }
                        found + skippedText + stringResource(
                            R.string.ui_payoutimportdialog_result_suffix,
                        )
                    }
                    Text(
                        text = resultText,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (result.isEmpty) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.primary,
                    )
                }
                drafts.forEachIndexed { index, draft ->
                    val cents = Money.parseToCents(draft.amount)
                    val invalidAmount = cents == null || cents <= 0L
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = draft.include,
                                onCheckedChange = { checked ->
                                    updateDraft(index) { it.copy(include = checked) }
                                },
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    Dates.withYear(draft.date),
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    draft.line,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(onClick = {
                                drafts = drafts.filterIndexed { at, _ -> at != index }
                            }) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = stringResource(
                                        R.string.ui_payoutimportdialog_remove_row,
                                    ),
                                )
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            PlatformDropdown(
                                selected = draft.platform,
                                onSelect = { platform ->
                                    updateDraft(index) { it.copy(platform = platform) }
                                },
                                platforms = choices,
                                label = stringResource(R.string.ui_payoutimportdialog_app_label),
                                modifier = Modifier.weight(1f),
                            )
                            BudgetField(
                                value = draft.amount,
                                onValueChange = { next ->
                                    updateDraft(index) { it.copy(amount = next) }
                                },
                                label = { Text(stringResource(R.string.ui_payoutimportdialog_amount)) },
                                prefix = { Text("$") },
                                singleLine = true,
                                isError = invalidAmount,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                textStyle = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.width(124.dp),
                            )
                        }
                        if (invalidAmount) {
                            Text(
                                stringResource(R.string.ui_payoutimportdialog_invalid_amount),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = included.isNotEmpty(),
                onClick = {
                    val payouts = included.map { draft ->
                        PayoutImportRow(
                            date = draft.date,
                            platform = draft.platform,
                            cents = Money.parseToCents(draft.amount) ?: 0L,
                            line = draft.line,
                        ).toPayout()
                    }
                    onAdd(payouts)
                },
            ) {
                Text(
                    when (included.size) {
                        0 -> stringResource(R.string.ui_payoutimportdialog_add_payouts)
                        1 -> stringResource(R.string.ui_payoutimportdialog_add_one_payout)
                        else -> stringResource(
                            R.string.ui_payoutimportdialog_add_count_payouts,
                            included.size,
                        )
                    },
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
    )
}
