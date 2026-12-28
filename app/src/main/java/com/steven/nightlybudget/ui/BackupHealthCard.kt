package com.steven.nightlybudget.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.steven.nightlybudget.R
import com.steven.nightlybudget.domain.BackupState
import com.steven.nightlybudget.domain.BackupStatus

/**
 * The weekly sealed copy card: what the phone knows about the last copy and the last test, and the
 * two actions that keep a backup honest — write one now, or open the newest one in the folder with
 * the passphrase kept on this phone. The status line is a live region so a screen reader announces
 * the result of a test without the driver hunting for it.
 */
@Composable
fun BackupHealthCard(
    status: BackupStatus,
    lastWrittenLabel: String?,
    lastCheckLabel: String?,
    busy: Boolean = false,
    message: String? = null,
    onCheckNow: () -> Unit,
    onWriteNow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val failed = status.state == BackupState.FAILED
    PanelCard(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                stringResource(R.string.ui_backuphealthcard_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = status.headline,
                style = MaterialTheme.typography.titleSmall,
                color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            Text(
                text = status.detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            KeyValueRow(
                stringResource(R.string.ui_backuphealthcard_last_copy),
                lastWrittenLabel ?: stringResource(R.string.ui_dialogs_not_yet),
            )
            KeyValueRow(
                stringResource(R.string.ui_backuphealthcard_last_test),
                lastCheckLabel ?: stringResource(R.string.ui_backuphealthcard_not_tested),
            )
            if (message != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            if (busy) {
                Spacer(Modifier.height(8.dp))
                InlineLoading(stringResource(R.string.ui_backuphealthcard_working))
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onCheckNow,
                    enabled = !busy && status.state != BackupState.OFF,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text(
                        stringResource(R.string.ui_backuphealthcard_test_backup),
                        maxLines = 1,
                    )
                }
                Button(
                    onClick = onWriteNow,
                    enabled = !busy && status.state != BackupState.OFF,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text(
                        stringResource(R.string.ui_backuphealthcard_back_up_now),
                        maxLines = 1,
                    )
                }
            }
            if (status.state == BackupState.OFF) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.ui_backuphealthcard_off_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
