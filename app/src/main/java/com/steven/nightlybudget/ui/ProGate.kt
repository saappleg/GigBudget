package com.steven.nightlybudget.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.steven.nightlybudget.domain.Entitlements
import com.steven.nightlybudget.domain.ProFeature
import androidx.compose.ui.res.stringResource
import com.steven.nightlybudget.R

/**
 * The one gate a paid option goes through.
 *
 * The screen shows its real content when the entitlement grants the feature, and a quiet card
 * otherwise — no modal on launch, no disabled control with no explanation. Billing never appears
 * here: [onUpgrade] takes the driver to the options list, and the purchase flow lives behind that.
 */
@Composable
fun ProGate(
    entitlements: Entitlements,
    feature: ProFeature,
    onUpgrade: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (entitlements.grants(feature)) {
        content()
    } else {
        UpgradeCard(feature = feature, onUpgrade = onUpgrade, modifier = modifier)
    }
}

/** What a locked option shows instead: what it does, then the way to see the plans. */
@Composable
fun UpgradeCard(
    feature: ProFeature,
    onUpgrade: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PanelCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(feature.title, style = MaterialTheme.typography.titleMedium)
            Text(
                feature.blurb,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = onUpgrade) { Text(stringResource(R.string.ui_progate_see_options)) }
        }
    }
}
