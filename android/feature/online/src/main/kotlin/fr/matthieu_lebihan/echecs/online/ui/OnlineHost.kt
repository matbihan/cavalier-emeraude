package fr.matthieu_lebihan.echecs.online.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import fr.matthieu_lebihan.echecs.common.AppBanner
import fr.matthieu_lebihan.echecs.common.BannerCenter
import fr.matthieu_lebihan.echecs.common.LocalAppNavigator
import fr.matthieu_lebihan.echecs.common.design.Theme
import fr.matthieu_lebihan.echecs.common.model.nameRes
import fr.matthieu_lebihan.echecs.network.RemoteChallenge
import fr.matthieu_lebihan.echecs.online.R
import fr.matthieu_lebihan.echecs.online.describe
import fr.matthieu_lebihan.echecs.online.timeControl
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.launch

/**
 * À placer une fois à la racine de l'application, sous le fournisseur de `LocalAppNavigator`. Tant que
 * l'application est au premier plan : relit le profil, relève la boîte de réception (demandes d'ami,
 * messages, défis) et présente l'alerte « Défi reçu » quand aucune partie en ligne n'est à l'écran.
 */
@Composable
fun OnlineHost() {
    val navigator = LocalAppNavigator.current
    val services = rememberOnlineServices()
    val account = services.account
    val social = services.social
    val context = LocalContext.current

    LifecycleResumeEffect(Unit) {
        val job = services.scope.launch {
            account.refresh()
            social.run()
        }
        onPauseOrDispose { job.cancel() }
    }
    // Connexion ou déconnexion : les pastilles suivent sans attendre le prochain relevé.
    LaunchedEffect(account.isSignedIn) { social.refresh() }

    val challenge = social.incomingChallenge
    if (challenge != null && services.gameSession == null) {
        fun answer(received: RemoteChallenge, accept: Boolean) {
            social.markChallengeHandled(received.id)
            services.scope.launch {
                try {
                    if (accept) {
                        account.api.acceptChallenge(received.id).challenge.gameId?.let(navigator::openOnlineGame)
                    } else {
                        account.api.declineChallenge(received.id)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    BannerCenter.show(
                        AppBanner(
                            symbol = "shield.lefthalf.filled",
                            title = context.getString(R.string.online_challenge_banner_title),
                            text = services.texts.describe(e),
                        ),
                    )
                }
            }
        }
        val control = timeControl(challenge.initialMs, challenge.incrementMs)
        AlertDialog(
            // Toucher à côté ne répond pas à la place du joueur : le défi reste proposé.
            onDismissRequest = { },
            containerColor = Theme.colors.surface,
            title = { Text(stringResource(R.string.online_challenge_received), style = Theme.headline, color = Theme.colors.textPrimary) },
            text = {
                Text(
                    stringResource(
                        R.string.online_challenge_received_message,
                        challenge.from.username, stringResource(control.category.nameRes), control.label,
                    ),
                    style = Theme.subheadline, color = Theme.colors.textSecondary,
                )
            },
            confirmButton = {
                TextButton(onClick = { answer(challenge, true) }, modifier = Modifier.testTag("online_challenge_accept")) {
                    Text(stringResource(R.string.online_action_accept))
                }
            },
            dismissButton = {
                TextButton(onClick = { answer(challenge, false) }, modifier = Modifier.testTag("online_challenge_decline")) {
                    Text(stringResource(R.string.online_action_decline))
                }
            },
        )
    }
}
