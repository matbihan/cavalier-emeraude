package fr.matthieu_lebihan.echecs.online.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import fr.matthieu_lebihan.echecs.common.design.SecondaryButton
import fr.matthieu_lebihan.echecs.common.design.Theme
import fr.matthieu_lebihan.echecs.online.ProgressSync
import fr.matthieu_lebihan.echecs.online.R
import kotlinx.coroutines.launch
import fr.matthieu_lebihan.echecs.common.R as CommonR

/** État de la synchronisation de la progression, dans la section « Compte en ligne ». */
@Composable
internal fun SyncStatusRow(sync: ProgressSync) {
    val scope = rememberOnlineServices().scope
    var confirmReplace by remember { mutableStateOf(false) }

    when (sync.status) {
        ProgressSync.Status.waiting, ProgressSync.Status.syncing ->
            StatusLine(Icons.Filled.Sync, stringResource(R.string.online_sync_running), Theme.colors.textSecondary, "online_sync_running")
        ProgressSync.Status.done ->
            StatusLine(Icons.Filled.CloudDone, stringResource(R.string.online_sync_done), Theme.colors.emerald, "online_sync_done")
        ProgressSync.Status.failed ->
            StatusLine(Icons.Filled.CloudOff, stringResource(R.string.online_sync_failed), Theme.colors.textSecondary, "online_sync_failed") {
                TextButton(onClick = { scope.launch { sync.synchronize() } }) {
                    Text(stringResource(CommonR.string.action_retry), color = Theme.colors.emerald)
                }
            }
        ProgressSync.Status.otherAccount -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            StatusLine(Icons.Filled.People, stringResource(R.string.online_sync_other_title), Theme.colors.textPrimary, "online_sync_other")
            Footnote(stringResource(R.string.online_sync_other_text))
            SecondaryButton(
                stringResource(R.string.online_sync_add), { scope.launch { sync.addToCurrentAccount() } }, Modifier.testTag("online_sync_add"),
            )
            SecondaryButton(
                stringResource(R.string.online_sync_replace), { confirmReplace = true },
                Modifier.testTag("online_sync_replace"), contentColor = Theme.colors.danger,
            )
        }
    }

    if (confirmReplace) {
        AlertDialog(
            onDismissRequest = { confirmReplace = false },
            containerColor = Theme.colors.surface,
            title = { Text(stringResource(R.string.online_sync_replace_title), style = Theme.headline, color = Theme.colors.textPrimary) },
            text = { Text(stringResource(R.string.online_sync_replace_text), style = Theme.subheadline, color = Theme.colors.textSecondary) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmReplace = false
                        scope.launch { sync.replaceWithCurrentAccount() }
                    },
                    modifier = Modifier.testTag("online_sync_replace_confirm"),
                ) { Text(stringResource(R.string.online_sync_replace_action), color = Theme.colors.danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmReplace = false }) { Text(stringResource(CommonR.string.action_cancel)) }
            },
        )
    }
}

@Composable
private fun StatusLine(icon: ImageVector, text: String, tint: Color, tag: String, action: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 40.dp).testTag(tag), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, style = Theme.subheadline, color = tint, modifier = Modifier.weight(1f))
        action()
    }
}
