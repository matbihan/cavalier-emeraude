package fr.matthieu_lebihan.echecs.online.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import fr.matthieu_lebihan.echecs.common.design.ArenaCard
import fr.matthieu_lebihan.echecs.common.design.SecondaryButton
import fr.matthieu_lebihan.echecs.common.design.SectionTitle
import fr.matthieu_lebihan.echecs.common.design.Theme
import fr.matthieu_lebihan.echecs.online.R
import fr.matthieu_lebihan.echecs.online.push.PushFamily
import kotlinx.coroutines.launch

/**
 * Réglages des notifications distantes du compte en ligne : un interrupteur général, puis un par famille.
 * N'affiche rien tant que le joueur n'est pas connecté, que le serveur n'annonce pas les notifications
 * Android ou que le téléphone n'a pas les services Google Play. L'autorisation du système n'est demandée qu'à l'activation.
 */
@Composable
internal fun PushSettingsSection() {
    val services = rememberOnlineServices()
    val push = services.push
    if (!push.isOffered) return

    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        // Accordée ou non, `changeEnabled` relit l'état réel et signale un refus.
        services.scope.launch { push.changeEnabled(true) }
    }
    // Au retour des réglages du système, l'autorisation a pu changer.
    LifecycleResumeEffect(Unit) {
        val job = services.scope.launch { push.sync() }
        onPauseOrDispose { job.cancel() }
    }

    ArenaCard {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionTitle(stringResource(R.string.online_push_section))
            ToggleRow(stringResource(R.string.online_push_toggle), push.isEnabled, "online_push_toggle") { enabled ->
                if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    services.scope.launch { push.changeEnabled(enabled) }
                }
            }
            if (push.isEnabled) {
                for (family in PushFamily.entries) {
                    ToggleRow(stringResource(family.label), family in push.families, "online_push_${family.rawValue}") { enabled ->
                        services.scope.launch { push.changeFamily(family, enabled) }
                    }
                }
            }
            if (push.isDenied) {
                SecondaryButton(
                    stringResource(R.string.online_push_open_settings),
                    onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    },
                    modifier = Modifier.testTag("online_push_open_settings"),
                )
            }
            Footnote(stringResource(R.string.online_push_footer))
        }
    }
}

private val PushFamily.label: Int
    get() = when (this) {
        PushFamily.message -> R.string.online_push_family_message
        PushFamily.friend -> R.string.online_push_family_friend
        PushFamily.challenge -> R.string.online_push_family_challenge
        PushFamily.yourTurn -> R.string.online_push_family_your_turn
    }

@Composable
private fun ToggleRow(label: String, checked: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = Theme.subheadline, color = Theme.colors.textPrimary, modifier = Modifier.weight(1f))
        Switch(
            checked = checked, onCheckedChange = null,
            colors = SwitchDefaults.colors(checkedTrackColor = Theme.colors.emerald, checkedThumbColor = Theme.colors.onAccent),
        )
    }
}
