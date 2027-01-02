package com.steven.nightlybudget.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.steven.nightlybudget.R

/**
 * One passphrase prompt for both halves of a sealed backup. Sealing asks twice, because a mistyped
 * passphrase would produce a file nobody can open; opening asks once.
 *
 * The fields are [SecureBudgetField]s: Compose's secure text field, since masking through a
 * VisualTransformation is deprecated.
 */
@Composable
fun PassphraseDialog(
    title: String,
    confirmLabel: String,
    hint: String,
    /** Set when a previous attempt failed, so the reason is on screen instead of in a snackbar. */
    error: String? = null,
    sealing: Boolean = true,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit,
) {
    val first = rememberTextFieldState()
    val second = rememberTextFieldState()
    val firstText = first.text.toString()
    val secondText = second.text.toString()
    val longEnough = firstText.length >= MIN_LENGTH
    val matches = !sealing || firstText == secondText
    val valid = firstText.isNotBlank() && matches && (!sealing || longEnough)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.scrollDialogContent(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SecureBudgetField(
                    state = first,
                    label = { Text(stringResource(R.string.ui_passphrasedialog_passphrase)) },
                    supportingText = if (sealing && firstText.isNotBlank() && !longEnough) {
                        {
                            Text(
                                stringResource(
                                    R.string.ui_passphrasedialog_min_chars,
                                    MIN_LENGTH,
                                ),
                            )
                        }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (sealing) {
                    SecureBudgetField(
                        state = second,
                        label = { Text(stringResource(R.string.ui_passphrasedialog_again)) },
                        isError = secondText.isNotBlank() && firstText != secondText,
                        supportingText = if (secondText.isNotBlank() && firstText != secondText) {
                            { Text(stringResource(R.string.ui_passphrasedialog_the_two_do_not_match)) }
                        } else {
                            null
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (error != null) {
                    Text(
                        error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Text(
                    stringResource(R.string.ui_passphrasedialog_recovery_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { onSubmit(firstText) }) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
    )
}

private const val MIN_LENGTH = 6
