package fr.matthieu_lebihan.echecs.online.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Report
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fr.matthieu_lebihan.echecs.common.design.ArenaCard
import fr.matthieu_lebihan.echecs.common.design.PrimaryButton
import fr.matthieu_lebihan.echecs.common.design.SecondaryButton
import fr.matthieu_lebihan.echecs.common.design.SectionTitle
import fr.matthieu_lebihan.echecs.common.design.Theme
import fr.matthieu_lebihan.echecs.network.SocialUser
import fr.matthieu_lebihan.echecs.online.R
import fr.matthieu_lebihan.echecs.online.describe
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.launch
import fr.matthieu_lebihan.echecs.common.R as CommonR

/** Longueur maximale d'un message ou de la précision d'un signalement, imposée par le serveur. */
internal const val MAX_TEXT_LENGTH = 500

/** Motifs de signalement acceptés par le serveur. */
private enum class ReportReason(val wireValue: String, val title: Int) {
    cheating("cheating", R.string.online_report_reason_cheating),
    insults("insults", R.string.online_report_reason_insults),
    username("username", R.string.online_report_reason_username),
    other("other", R.string.online_report_reason_other),
}

/** Compteur de caractères, affiché à l'approche de la limite. */
@Composable
internal fun LengthCounter(length: Int) {
    if (length <= MAX_TEXT_LENGTH - 50) return
    Text(
        "$length / $MAX_TEXT_LENGTH",
        style = Theme.caption2.copy(fontFeatureSettings = "tnum"),
        color = if (length > MAX_TEXT_LENGTH) Theme.colors.danger else Theme.colors.textSecondary,
    )
}

/**
 * Signale un joueur, avec la possibilité de le bloquer du même geste. `gameId` : partie concernée, quand le
 * signalement part de l'écran de fin de partie. `onDone` est appelé après l'envoi ; vrai si le joueur a aussi été bloqué.
 */
@Composable
internal fun ReportSheet(user: SocialUser, gameId: String? = null, onDone: (Boolean) -> Unit = {}, onDismiss: () -> Unit) {
    val services = rememberOnlineServices()
    val scope = rememberCoroutineScope()
    var reason by remember { mutableStateOf(ReportReason.cheating) }
    var details by remember { mutableStateOf("") }
    var alsoBlock by remember { mutableStateOf(true) }
    var isSending by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var sent by remember { mutableStateOf(false) }

    OnlineSheet(
        stringResource(R.string.online_report_title, user.username), onDismiss,
        closeLabel = stringResource(if (sent) CommonR.string.action_close else CommonR.string.action_cancel),
    ) {
        if (sent) {
            Column(
                Modifier.fillMaxWidth().padding(top = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Filled.Verified, contentDescription = null, tint = Theme.colors.emerald, modifier = Modifier.size(44.dp))
                Text(stringResource(R.string.online_report_sent), style = Theme.headline, color = Theme.colors.textPrimary)
                Footnote(
                    if (alsoBlock) stringResource(R.string.online_report_sent_blocked, user.username)
                    else stringResource(R.string.online_report_sent_thanks),
                    align = TextAlign.Center,
                )
                SecondaryButton(stringResource(CommonR.string.action_close), onDismiss)
            }
            return@OnlineSheet
        }
        ArenaCard {
            SectionTitle(stringResource(R.string.online_report_reason))
            Column(Modifier.selectableGroup()) {
                for (item in ReportReason.entries) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .selectable(selected = reason == item, role = Role.RadioButton, onClick = { reason = item })
                            .testTag("online_report_reason_${item.wireValue}"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(stringResource(item.title), style = Theme.subheadline, color = Theme.colors.textPrimary, modifier = Modifier.weight(1f))
                        RadioButton(
                            selected = reason == item, onClick = null,
                            colors = RadioButtonDefaults.colors(selectedColor = Theme.colors.emerald, unselectedColor = Theme.colors.textSecondary),
                        )
                    }
                }
            }
        }
        ArenaCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle(stringResource(R.string.online_report_details))
                OnlineField(
                    details, { details = it }, stringResource(R.string.online_report_details_placeholder),
                    Modifier.testTag("online_report_details"), singleLine = false, minLines = 3,
                )
                LengthCounter(details.length)
            }
        }
        ArenaCard(padding = 10.dp) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .toggleable(alsoBlock, role = Role.Switch, onValueChange = { alsoBlock = it })
                    .testTag("online_report_block"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.online_report_also_block), style = Theme.subheadline, color = Theme.colors.textPrimary, modifier = Modifier.weight(1f))
                Switch(
                    checked = alsoBlock, onCheckedChange = null,
                    colors = SwitchDefaults.colors(checkedTrackColor = Theme.colors.emerald, checkedThumbColor = Theme.colors.onAccent),
                )
            }
        }
        Footnote(
            stringResource(if (reason == ReportReason.insults) R.string.online_report_note_insults else R.string.online_report_note),
        )
        errorMessage?.let { ErrorLabel(it) }
        PrimaryButton(
            stringResource(R.string.online_action_send_report),
            onClick = {
                isSending = true
                scope.launch {
                    try {
                        // Le signalement part avant le blocage : bloquer efface la conversation jointe comme preuve.
                        services.account.api.report(user.id, reason.wireValue, details.trim(), gameId)
                        if (alsoBlock) services.account.api.block(user.id)
                        errorMessage = null
                        sent = true
                        onDone(alsoBlock)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        errorMessage = services.texts.describe(e)
                    } finally {
                        isSending = false
                    }
                }
            },
            modifier = Modifier.testTag("online_report_send"),
            enabled = !isSending && details.length <= MAX_TEXT_LENGTH,
            icon = Icons.Filled.Report,
        )
    }
}

/** Liste des joueurs bloqués, avec déblocage. */
@Composable
internal fun BlockedUsersSheet(onDismiss: () -> Unit) {
    val services = rememberOnlineServices()
    val scope = rememberCoroutineScope()
    var users by remember { mutableStateOf<List<SocialUser>?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    suspend fun load() {
        try {
            users = services.account.api.blocked().users
            errorMessage = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorMessage = services.texts.describe(e)
        }
    }
    LaunchedEffect(Unit) { load() }

    OnlineSheet(stringResource(R.string.online_blocked_title), onDismiss) {
        errorMessage?.let { message ->
            ErrorLabel(message)
            if (users == null) SecondaryButton(stringResource(CommonR.string.action_retry), { scope.launch { load() } })
        }
        val current = users
        if (current != null) {
            if (current.isEmpty()) Footnote(stringResource(R.string.online_blocked_empty))
            for (user in current) {
                // La présence n'est pas montrée pour un joueur bloqué.
                SocialUserRow(user.copy(online = null)) {
                    CompactButton(
                        stringResource(R.string.online_action_unblock),
                        onClick = {
                            scope.launch {
                                try {
                                    services.account.api.unblock(user.id)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    errorMessage = services.texts.describe(e)
                                }
                                load()
                            }
                        },
                        modifier = Modifier.testTag("online_unblock_${user.username}"),
                    )
                }
            }
        } else if (errorMessage == null) {
            Box(Modifier.fillMaxWidth().padding(top = 40.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Theme.colors.emerald)
            }
        }
        Footnote(stringResource(R.string.online_blocked_note), style = Theme.caption)
    }
}
