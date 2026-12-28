package com.steven.nightlybudget.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.steven.nightlybudget.data.GeminiClient
import com.steven.nightlybudget.data.GeminiKey
import com.steven.nightlybudget.data.GeminiModels
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.CoachPrompt
import com.steven.nightlybudget.domain.TargetResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.ui.res.stringResource
import com.steven.nightlybudget.R

/**
 * The second opinion's answer and request state. Held above the tab content so switching tabs does
 * not drop a reply or cancel a request that is still running.
 */
@Stable
class GeminiCoachState {
    var asking by mutableStateOf(false)
    var reply by mutableStateOf<String?>(null)
    var answeredBy by mutableStateOf<String?>(null)
    var error by mutableStateOf<String?>(null)
}

/**
 * A second opinion on tonight, from Gemini, with the driver's own key. Opt-in by construction: with
 * no key stored, nothing leaves the phone and the panel only explains how to turn it on.
 */
@Composable
fun GeminiCoachCard(
    state: AppState,
    target: TargetResult,
    modifier: Modifier = Modifier,
    coachState: GeminiCoachState = remember { GeminiCoachState() },
    /** The scope the request runs in; BudgetApp's outlives this card so a tab change cannot drop it. */
    requestScope: CoroutineScope? = null,
) {
    val context = LocalContext.current
    val localScope = rememberCoroutineScope()
    val scope = requestScope ?: localScope
    var key by remember { mutableStateOf(GeminiKey.read(context)) }
    var editingKey by remember { mutableStateOf(false) }
    val asking = coachState.asking
    val reply = coachState.reply
    val answeredBy = coachState.answeredBy
    val error = coachState.error
    var slow by remember { mutableStateOf(false) }

    // Google can queue a free-tier request for over half a minute; say so instead of looking frozen.
    LaunchedEffect(asking) {
        slow = false
        if (asking) {
            delay(8_000)
            if (asking) slow = true
        }
    }

    PanelCard(modifier = modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("Second opinion", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Gemini 4 Hydrogen reads tonight's figures — the minimum, the allowance, the week and " +
                    "your offer floor — and suggests one thing to do. No balances, no bill names, " +
                    "no notes and no account details are sent.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))

            if (key == null) {
                Text(
                    text = "Off until you add a key. Paste a Gemini API key and it is kept in this " +
                        "app's private storage — it is never part of an export.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { editingKey = true },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.ui_geminicoach_add_gemini_key)) }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            // Read once: the key is a delegated property, so it cannot be smart-cast
                            // inside a coroutine that outlives this composition.
                            val savedKey = key
                            if (savedKey == null) return@Button
                            scope.launch {
                                coachState.asking = true
                                coachState.error = null
                                coachState.reply = null
                                coachState.answeredBy = null
                                GeminiClient
                                    .ask(savedKey, CoachPrompt.build(target, state.settings)) { delta ->
                                        // The callback runs while the request is still open, so the
                                        // card fills in instead of sitting blank.
                                        coachState.reply = (coachState.reply ?: "") + delta
                                    }
                                    .onSuccess { answer ->
                                        coachState.reply = answer.text
                                        coachState.answeredBy = GeminiModels.displayName(answer.model)
                                    }
                                    .onFailure { failure ->
                                        if (coachState.reply.isNullOrBlank()) coachState.reply = null
                                        coachState.error = failure.message ?: "Gemini did not answer"
                                    }
                                coachState.asking = false
                            }
                        },
                        enabled = !asking,
                        modifier = Modifier.weight(1f),
                    ) { Text(if (asking) "Thinking…" else "Ask about tonight") }
                    TextButton(onClick = { editingKey = true }) { Text(stringResource(R.string.ui_geminicoach_key)) }
                }
            }

            if (asking) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = if (slow) {
                        "Google is busy — this can take up to a minute. The answer will appear here."
                    } else {
                        "Asking Gemini…"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            reply?.takeIf { it.isNotBlank() }?.let { text ->
                Spacer(Modifier.height(10.dp))
                Text(text, style = MaterialTheme.typography.bodyMedium)
                answeredBy?.let { model ->
                    Text(
                        text = "Answered by $model",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(
                    onClick = {
                        coachState.reply = null
                        coachState.answeredBy = null
                    },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        horizontal = 0.dp,
                        vertical = 4.dp,
                    ),
                ) { Text(stringResource(R.string.ui_components_clear)) }
            }
            error?.let { message ->
                Spacer(Modifier.height(10.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }

    if (editingKey) {
        GeminiKeyDialog(
            current = key,
            onSave = { entered ->
                GeminiKey.save(context, entered)
                key = GeminiKey.read(context)
                coachState.reply = null
                coachState.error = null
                editingKey = false
            },
            onClear = {
                GeminiKey.clear(context)
                key = null
                coachState.reply = null
                coachState.error = null
                editingKey = false
            },
            onDismiss = { editingKey = false },
        )
    }
}

@Composable
private fun GeminiKeyDialog(
    current: String?,
    onSave: (String) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    val draft = rememberTextFieldState()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_geminicoach_gemini_api_key)) },
        text = {
            Column {
                Text(
                    text = "Create a key in Google AI Studio and paste it here. It is stored on this " +
                        "phone only, and every request goes straight to Google — there is no server " +
                        "in between.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                SecureBudgetField(
                    state = draft,
                    label = { Text(stringResource(R.string.ui_geminicoach_api_key)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (current != null) {
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = onClear) { Text(stringResource(R.string.ui_geminicoach_remove_the_saved_key)) }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = draft.text.isNotBlank(), onClick = { onSave(draft.text.toString()) }) { Text(stringResource(R.string.ui_dialogs_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
    )
}
