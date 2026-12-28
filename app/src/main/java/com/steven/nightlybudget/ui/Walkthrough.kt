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
    R.string.ui_walkthrough_step1_title to R.string.ui_walkthrough_step1_body,
    R.string.ui_walkthrough_step2_title to R.string.ui_walkthrough_step2_body,
    R.string.ui_walkthrough_step3_title to R.string.ui_walkthrough_step3_body,
    R.string.ui_walkthrough_step4_title to R.string.ui_walkthrough_step4_body,
    R.string.ui_walkthrough_step5_title to R.string.ui_walkthrough_step5_body,
    R.string.ui_walkthrough_step6_title to R.string.ui_walkthrough_step6_body,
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
                    stringResource(R.string.ui_walkthrough_intro),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                STEPS.forEach { (titleRes, bodyRes) ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            stringResource(titleRes),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            stringResource(bodyRes),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.ui_walkthrough_footer),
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
