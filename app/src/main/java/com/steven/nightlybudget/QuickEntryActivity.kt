package com.steven.nightlybudget

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.steven.nightlybudget.ui.BudgetField
import com.steven.nightlybudget.ui.scrollDialogContent
import com.steven.nightlybudget.data.BudgetRepository
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.FarePicks
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.QuickLog
import com.steven.nightlybudget.ui.theme.NightlyBudgetTheme
import com.steven.nightlybudget.ui.theme.darkThemeFor

/**
 * The card's own pad, floating over whatever app is already on screen.
 *
 * A promoted live update drops any action that carries a RemoteInput, so the operating system will
 * not put a text field inside the card itself — the dropdown the driver wants is not something an
 * app can draw there. What the platform does allow is this: a transparent, dialog-sized window over
 * the map that takes the amount, writes the fare into tonight and closes. The app never appears, so
 * there is nothing to swap back from.
 *
 * It is built for a moving car: the amounts this driver has already typed are offered as one-tap
 * chips, and the field takes focus straight away for the times the answer is not on a chip.
 */
class QuickEntryActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val tipOnly = intent?.getStringExtra(EXTRA_MODE) == MODE_TIP
        val state = BudgetRepository.get(this).state.value
        if (state.settings.securityLockEnabled) {
            startActivity(Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(if (tipOnly) MainActivity.EXTRA_LOG_TIP else MainActivity.EXTRA_QUICK_FARE, true)
                intent?.getStringExtra(EXTRA_PLATFORM)?.let { putExtra(MainActivity.EXTRA_FARE_PLATFORM, it) }
            })
            finish()
            return
        }
        // The apps the driver keeps switched on, not a fixed pair, with the one used most recently
        // first: the card may name Uber while Settings has it turned off, and the pad has to open
        // on an app that is actually worked.
        val platforms = state.platformsByRecentUse()
        val tapped = intent?.getStringExtra(EXTRA_PLATFORM)
            ?.let { name -> state.accountById(name) }
            ?.takeIf { it in platforms }
            ?: platforms.firstOrNull()
            ?: Account.UBER
        setContent {
            // Follow the theme saved in the app, not the phone's, so this pad matches the card
            // and the dashboard it floats over.
            NightlyBudgetTheme(
                darkTheme = darkThemeFor(state.settings.themeMode),
                dynamicColor = state.settings.wallpaperColors,
            ) {
                QuickEntryDialog(
                    state = state,
                    platforms = platforms,
                    tipOnly = tipOnly,
                    initialPlatform = tapped,
                    onDismiss = { finish() },
                    onSubmit = { account, fareCents, tipCents, tipInCash ->
                        if (log(account, fareCents, tipCents, tipInCash)) finish()
                        else Toast.makeText(this, R.string.gigbudget_save_failed, Toast.LENGTH_LONG).show()
                    },
                    onOpenPad = { account ->
                        // A fare from an earlier hour, or a date that is not tonight, still needs the
                        // mounted pad; this is the one-tap way there from the same button.
                        startActivity(
                            Intent(this, MainActivity::class.java).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                                    Intent.FLAG_ACTIVITY_CLEAR_TOP
                                putExtra(MainActivity.EXTRA_QUICK_FARE, true)
                                putExtra(MainActivity.EXTRA_FARE_PLATFORM, account.name)
                            },
                        )
                        finish()
                    },
                )
            }
        }
    }

    /**
     * Writes the entry the way the shade used to: one fare on the platform that was tapped, and a
     * toast that repeats tonight's total so the driver sees the night adding up without opening
     * anything.
     */
    private fun log(account: Account, fareCents: Long, tipCents: Long, tipInCash: Boolean): Boolean {
        return runCatching {
            val repository = BudgetRepository.get(this)
            if (!repository.quickLog(account, fareCents, tipCents, tipInCash = tipInCash)) return false
            val state = repository.state.value
            val today = Dates.key(Dates.nightDateAt(state.settings))
            val tonight = state.shifts.filter { it.date == today }
            val line = buildString {
                append(account.label)
                if (fareCents > 0L) {
                    append(
                        getString(
                            R.string.ui_quickentryactivity_toast_fare_suffix,
                            Money.format(fareCents),
                        ),
                    )
                }
                if (tipCents > 0L) {
                    val tipLabel = if (tipInCash) {
                        getString(R.string.ui_dialogs_cash_tip)
                    } else {
                        getString(R.string.ui_dialogs_tip_word)
                    }
                    if (fareCents > 0L) {
                        append(
                            getString(
                                R.string.ui_quickentryactivity_toast_tip_with_fare,
                                tipLabel,
                                Money.format(tipCents),
                            ),
                        )
                    } else {
                        append(
                            getString(
                                R.string.ui_quickentryactivity_toast_tip_only,
                                tipLabel,
                                Money.format(tipCents),
                            ),
                        )
                    }
                    if (tipInCash) {
                        append(getString(R.string.ui_quickentryactivity_toast_cash_balance))
                    }
                }
                append(
                    getString(
                        R.string.ui_quickentryactivity_toast_tonight,
                        Money.format(tonight.sumOf { it.earningsCents }),
                    ),
                )
            }
            Toast.makeText(this, line, Toast.LENGTH_SHORT).show()
            true
        }.getOrDefault(false)
    }

    companion object {
        /** Which pad the card asked for. */
        const val MODE_FARE = "fare"
        const val MODE_TIP = "tip"

        const val EXTRA_MODE = "com.steven.nightlybudget.ENTRY_MODE"
        const val EXTRA_PLATFORM = "com.steven.nightlybudget.ENTRY_PLATFORM"
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickEntryDialog(
    state: AppState,
    platforms: List<Account>,
    tipOnly: Boolean,
    initialPlatform: Account,
    onDismiss: () -> Unit,
    onSubmit: (Account, Long, Long, Boolean) -> Unit,
    onOpenPad: (Account) -> Unit,
) {
    var platform by remember { mutableStateOf(initialPlatform) }
    var text by remember { mutableStateOf("") }
    var tipInCash by remember { mutableStateOf(false) }
    // The amounts already typed on this platform, newest first: the fastest entry is the one that
    // needs no keyboard at all.
    val picks = remember(state, platform, tipOnly) {
        if (tipOnly) FarePicks.tips(state, platform) else FarePicks.fares(state, platform)
    }
    // The same one-field syntax the shade and the mounted pad use: 6.50 is a fare, 6.50+2 is a fare
    // and its tip, +2 is a tip on its own.
    val entry = QuickLog.entry(text)
    val tipCents = if (tipOnly) QuickLog.parseCents(text) else null
    val valid = platforms.isNotEmpty() && (if (tipOnly) tipCents != null else entry != null)

    // A driver with the phone in a cradle should not have to aim at a field as well as type in it.
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (tipOnly) R.string.ui_dialogs_add_a_tip else R.string.shortcut_fare_short,
                ),
            )
        },
        text = {
            Column(
                modifier = Modifier.scrollDialogContent(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (platforms.isEmpty()) {
                    Text(
                        stringResource(R.string.ui_quickentryactivity_no_gig_app),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Text(
                    stringResource(
                        if (tipOnly) {
                            R.string.ui_quickentryactivity_which_platform_tip
                        } else {
                            R.string.ui_quickentryactivity_which_app
                        },
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    platforms.forEach { candidate ->
                        FilterChip(
                            selected = platform == candidate,
                            onClick = { platform = candidate },
                            label = { Text(candidate.label) },
                        )
                    }
                }
                if (tipOnly) {
                    FilterChip(
                        selected = tipInCash,
                        onClick = { tipInCash = !tipInCash },
                        label = { Text(stringResource(R.string.ui_quickentryactivity_paid_in_cash)) },
                    )
                }
                if (picks.isNotEmpty()) {
                    Text(
                        stringResource(
                            if (tipOnly) {
                                R.string.ui_quickentryactivity_recent_tips
                            } else {
                                R.string.ui_quickentryactivity_recent_fares
                            },
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        picks.forEach { cents ->
                            SuggestionChip(
                                onClick = {
                                    onSubmit(
                                        platform,
                                        if (tipOnly) 0L else cents,
                                        if (tipOnly) cents else 0L,
                                        tipOnly && tipInCash,
                                    )
                                },
                                label = { Text(Money.format(cents)) },
                            )
                        }
                    }
                }
                BudgetField(
                    value = text,
                    onValueChange = { text = it },
                    label = {
                        Text(
                            stringResource(
                                if (tipOnly) {
                                    R.string.ui_quickentryactivity_tip_label
                                } else {
                                    R.string.ui_quickentryactivity_fare_label
                                },
                            ),
                        )
                    },
                    placeholder = {
                        Text(
                            stringResource(
                                if (tipOnly) {
                                    R.string.ui_quickentryactivity_tip_placeholder
                                } else {
                                    R.string.ui_mountedscreen_6_50_or_6_50
                                },
                            ),
                        )
                    },
                    prefix = { Text("$") },
                    // The one figure the pad exists for, so it is set as a figure: large, centred,
                    // tabular, with the dollar sign already in front of it.
                    textStyle = MaterialTheme.typography.headlineSmall.copy(textAlign = TextAlign.Center),
                    singleLine = true,
                    isError = text.isNotBlank() && !valid,
                    supportingText = {
                        if (!tipOnly) {
                            Text(stringResource(R.string.ui_quickentryactivity_syntax_help))
                        }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    focusRequester = focus,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    stringResource(
                        if (tipOnly && tipInCash) {
                            R.string.ui_quickentryactivity_cash_tip_note
                        } else {
                            R.string.ui_quickentryactivity_balance_note
                        },
                        platform.label,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    if (tipOnly) {
                        val cents = tipCents ?: return@TextButton
                        onSubmit(platform, 0L, cents, tipInCash)
                    } else {
                        val parsed = entry ?: return@TextButton
                        onSubmit(platform, parsed.fareCents, parsed.tipCents, false)
                    }
                },
            ) {
                Text(
                    stringResource(
                        if (tipOnly) R.string.ui_dialogs_add_tip else R.string.ui_dialogs_log_it,
                    ),
                )
            }
        },
        dismissButton = {
            TextButton(onClick = { onOpenPad(platform) }) {
                Text(stringResource(R.string.ui_quickentryactivity_open_pad))
            }
        },
    )
}
