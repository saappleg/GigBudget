package com.steven.nightlybudget.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.steven.nightlybudget.data.SelfCheck
import com.steven.nightlybudget.data.SelfCheckItem
import com.steven.nightlybudget.domain.AppState
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import com.steven.nightlybudget.R

/**
 * The health check, shown where the other diagnostics live. It is the answer to "the shade stopped
 * updating": each line says what the phone is actually doing, and the ones Android lets the app
 * repair carry the settings page that repairs them.
 */

@Composable
fun SelfCheckCard(
    state: AppState,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val clipboardScope = rememberCoroutineScope()
    val healthCheckLabel = stringResource(R.string.ui_selfcheckcard_health_check)
    val openingSetting = stringResource(R.string.ui_selfcheckcard_opening_setting)
    val noSettingsPage = stringResource(R.string.ui_selfcheckcard_no_settings_page)
    val copiedMessage = stringResource(R.string.ui_selfcheckcard_copied)
    var refresh by remember { mutableStateOf(0) }
    // "Fix" opens an Android settings page; coming back has to re-read the phone, or the card
    // keeps reporting the problem that was just fixed.
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh++
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val items = remember(refresh, state) { SelfCheck.run(context, state) }
    val problems = items.count { it.state == SelfCheckItem.State.ATTENTION }

    PanelCard(modifier = modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    healthCheckLabel,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    if (problems == 0) stringResource(R.string.ui_selfcheckcard_all_clear)
                    else stringResource(R.string.ui_selfcheckcard_to_fix, problems),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (problems == 0) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.ui_selfcheckcard_intro),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            items.forEach { item ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Spacer(
                        Modifier
                            .padding(top = 6.dp)
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                when (item.state) {
                                    SelfCheckItem.State.OK -> MaterialTheme.colorScheme.primary
                                    SelfCheckItem.State.ATTENTION -> MaterialTheme.colorScheme.error
                                    SelfCheckItem.State.INFO -> MaterialTheme.colorScheme.outline
                                },
                            ),
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(item.name, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            item.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val fix = item.fix
                    if (fix != null) {
                        TextButton(onClick = {
                            val opened = runCatching { context.startActivity(fix) }.isSuccess
                            onMessage(if (opened) openingSetting else noSettingsPage)
                        }) { Text(stringResource(R.string.ui_selfcheckcard_fix)) }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            // Repairing is the point: the card should leave the phone healthier than it found it.
            Button(
                onClick = {
                    val line = SelfCheck.repair(context, state)
                    refresh++
                    onMessage(line)
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.ui_selfcheckcard_repair_what_the_app_can)) }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { refresh++ },
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.ui_selfcheckcard_check_again), maxLines = 1) }
                OutlinedButton(
                    onClick = {
                        clipboardScope.launch {
                            clipboard.setClipEntry(
                                textEntry(healthCheckLabel, SelfCheck.report(context, state)),
                            )
                            onMessage(copiedMessage)
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.ui_selfcheckcard_copy), maxLines = 1) }
            }
        }
    }
}
