package com.steven.nightlybudget.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.steven.nightlybudget.R

private val STEPS = listOf(
    "1 · Say when you drive" to
        "Setup asks for the days you normally drive, the day you get paid, what a shift costs in " +
        "gas and food, and what each account holds right now. Plan and Money change the schedule and " +
        "the balances later; Settings holds your shift window — any time of day — cut-off and " +
        "notifications.",
    "2 · Add the bills" to
        "Bills → Add bill. Give it an amount and its payment date. Only bills due within the next " +
        "seven days join tonight's target, and a bill is divided across the nights before its date.",
    "3 · Log tonight" to
        "Tonight → Log shift for what Uber and Lyft paid, plus the gas and food you spent. A " +
        "skipped night moves its share onto the nights that remain. Scanning the earnings screen " +
        "is quicker: say which app it is and each night is listed before it is saved.",
    "4 · Track gas" to
        "Money → Gas & miles → Log fill-up with the gallons and the total. It is a plain spending " +
        "log, and the money comes out of the account you pick.",
    "5 · Let the coach learn" to
        "Tap Coach at the top of the app to read offer screenshots on this phone. Every offer you log, taken or declined, " +
        "tightens the per-mile and per-hour floor it suggests. With a Gemini key added, it will " +
        "also give a second opinion on tonight's figures.",
    "6 · Keep a copy" to
        "Everything is stored on this phone only, apart from the optional Gemini second opinion on " +
        "Coach, which sends tonight's figures and nothing else when you tap it. " +
        "Settings → Export writes one JSON file; " +
        "Restore puts it back on a new phone or after a reinstall.",
)

/**
 * The setup walkthrough: what to enter, in what order, and where each number ends up. Reachable
 * from the first onboarding screen and from the Money tab, so a fresh install explains itself
 * without anyone reading a README.
 */
@Composable
fun WalkthroughDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_walkthrough_set_up_gig_budget)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    "Six steps from an empty app to tonight's number, all on this phone.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                STEPS.forEach { (title, body) ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(title, style = MaterialTheme.typography.titleSmall)
                        Text(
                            body,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "A new install starts deliberately empty: no balances, no bills and no shifts " +
                        "until you enter your own.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_walkthrough_got_it)) }
        },
    )
}
