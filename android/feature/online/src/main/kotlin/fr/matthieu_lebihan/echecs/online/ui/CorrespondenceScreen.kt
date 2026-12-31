package fr.matthieu_lebihan.echecs.online.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mail
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import fr.matthieu_lebihan.echecs.common.LocalAppNavigator
import fr.matthieu_lebihan.echecs.common.design.ArenaCard
import fr.matthieu_lebihan.echecs.common.design.ArenaScrollScreen
import fr.matthieu_lebihan.echecs.common.design.AvatarView
import fr.matthieu_lebihan.echecs.common.design.PrimaryButton
import fr.matthieu_lebihan.echecs.common.design.SecondaryButton
import fr.matthieu_lebihan.echecs.common.design.SectionTitle
import fr.matthieu_lebihan.echecs.common.design.Theme
import fr.matthieu_lebihan.echecs.core.TimeControl
import fr.matthieu_lebihan.echecs.network.CorrespondenceList
import fr.matthieu_lebihan.echecs.network.RemoteGame
import fr.matthieu_lebihan.echecs.network.SocialUser
import fr.matthieu_lebihan.echecs.online.R
import fr.matthieu_lebihan.echecs.online.describe
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import fr.matthieu_lebihan.echecs.common.R as CommonR

/** Parties par correspondance : propositions, parties en cours et dernières parties terminées. */
@Composable
internal fun CorrespondenceScreen() {
    val navigator = LocalAppNavigator.current
    val services = rememberOnlineServices()
    val account = services.account
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<CorrespondenceList?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isWorking by remember { mutableStateOf(false) }
    var showNew by remember { mutableStateOf(false) }

    suspend fun load() {
        try {
            list = account.api.correspondence()
            errorMessage = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorMessage = services.texts.describe(e)
        }
    }

    fun act(action: suspend () -> Unit) {
        if (isWorking) return
        isWorking = true
        scope.launch {
            try {
                var failure: String? = null
                try {
                    action()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failure = services.texts.describe(e)
                }
                // La liste est relue d'abord : un chargement réussi effacerait le message.
                load()
                failure?.let { errorMessage = it }
                services.social.refresh()
            } finally {
                isWorking = false
            }
        }
    }

    // Relue au retour d'une partie, puis toutes les dix secondes tant que l'écran est au premier plan.
    LifecycleResumeEffect(account.isSignedIn) {
        var job: Job? = null
        if (account.isSignedIn) {
            job = scope.launch {
                services.social.refresh()
                while (true) {
                    load()
                    delay(10_000)
                }
            }
        }
        onPauseOrDispose { job?.cancel() }
    }

    ArenaScrollScreen(
        title = stringResource(R.string.online_correspondence_title),
        onBack = navigator::back,
        actions = {
            if (account.isSignedIn) {
                IconButton(onClick = { showNew = true }, modifier = Modifier.testTag("correspondence_new")) {
                    Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.online_correspondence_new))
                }
            }
        },
    ) {
        if (!account.isSignedIn) {
            SignedOutNotice()
            return@ArenaScrollScreen
        }
        errorMessage?.let { message ->
            ArenaCard {
                ErrorLabel(message)
                if (list == null) {
                    Spacer(Modifier.height(8.dp))
                    SecondaryButton(stringResource(CommonR.string.action_retry), { scope.launch { load() } }, Modifier.testTag("online_retry"))
                }
            }
        }
        val current = list
        if (current == null) {
            if (errorMessage == null) {
                CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).padding(top = 60.dp), color = Theme.colors.emerald)
            }
            return@ArenaScrollScreen
        }
        if (current.received.isNotEmpty()) {
            Section(stringResource(R.string.online_correspondence_received)) {
                for (proposal in current.received) {
                    PlayerRow(proposal.from.username, proposal.from.avatar, stringResource(R.string.online_correspondence_days, proposal.daysPerMove)) {
                        CompactButton(
                            stringResource(R.string.online_action_accept),
                            { act { navigator.openOnlineGame(account.api.acceptCorrespondence(proposal.id).gameId) } },
                            Modifier.testTag("correspondence_accept"), prominent = true, enabled = !isWorking,
                        )
                        IconButton(onClick = { act { account.api.declineCorrespondence(proposal.id) } }, enabled = !isWorking) {
                            Icon(
                                Icons.Filled.Close, tint = Theme.colors.textPrimary,
                                contentDescription = stringResource(R.string.online_correspondence_decline, proposal.from.username),
                            )
                        }
                    }
                }
            }
        }
        GameSection(stringResource(R.string.online_correspondence_my_turn), current.myTurn, navigator::openOnlineGame)
        GameSection(stringResource(R.string.online_correspondence_their_turn), current.theirTurn, navigator::openOnlineGame)
        if (current.received.isEmpty() && current.myTurn.isEmpty() && current.theirTurn.isEmpty()) {
            Section(stringResource(R.string.online_correspondence_empty_title)) {
                Footnote(stringResource(R.string.online_correspondence_empty))
                PrimaryButton(stringResource(R.string.online_correspondence_new), { showNew = true }, icon = Icons.Filled.Add)
            }
        }
        if (current.sent.isNotEmpty()) {
            Section(stringResource(R.string.online_correspondence_sent)) {
                for (proposal in current.sent) {
                    PlayerRow(proposal.to.username, proposal.to.avatar, stringResource(R.string.online_correspondence_days_unanswered, proposal.daysPerMove)) {
                        CompactButton(
                            stringResource(CommonR.string.action_cancel), { act { account.api.declineCorrespondence(proposal.id) } },
                            enabled = !isWorking,
                        )
                    }
                }
            }
        }
        GameSection(stringResource(R.string.online_correspondence_finished), current.finished, navigator::openOnlineGame)
    }

    if (showNew) {
        NewCorrespondenceSheet(
            onDismiss = {
                showNew = false
                scope.launch { load() }
            },
        )
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    ArenaCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionTitle(title)
            content()
        }
    }
}

@Composable
private fun GameSection(title: String, games: List<RemoteGame>, onOpen: (String) -> Unit) {
    if (games.isEmpty()) return
    Section(title) {
        for (game in games) {
            PlayerRow(
                game.opponent.username, game.opponent.avatar, game.detail(),
                Modifier.clickable(role = Role.Button) { onOpen(game.id) }.testTag("correspondence_game"),
            ) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Theme.colors.textSecondary)
            }
        }
    }
}

/** Numéro du coup et délai restant, ou l'issue vue par le joueur. */
@Composable
private fun RemoteGame.detail(): String {
    if (!isActive) {
        return stringResource(
            when (result) {
                null -> R.string.online_result_aborted
                "1/2-1/2" -> R.string.online_result_draw
                if (you == "b") "0-1" else "1-0" -> R.string.online_result_win
                else -> R.string.online_result_loss
            },
        )
    }
    val offered = drawOfferBy != null && drawOfferBy != you
    return stringResource(
        if (offered) R.string.online_correspondence_detail_draw else R.string.online_correspondence_detail,
        moves.size / 2 + 1, TimeControl.delayLabel(runningMs / 1000.0),
    )
}

@Composable
private fun PlayerRow(name: String, avatar: String, detail: String, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit) {
    Row(modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        AvatarView(avatar, neutralAvatar, size = 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) { }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                name, style = Theme.subheadline.copy(fontWeight = FontWeight.SemiBold), color = Theme.colors.textPrimary,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(detail, style = Theme.caption, color = Theme.colors.textSecondary)
        }
        Spacer(Modifier.width(8.dp))
        trailing()
    }
}

private val dayChoices = listOf(1, 2, 3, 5, 7, 14)

/** Choix du délai accordé pour chaque coup. */
@Composable
internal fun DaysPerMovePicker(selection: Int, onSelect: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionTitle(stringResource(R.string.online_correspondence_delay))
        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (days in dayChoices) {
                val isSelected = days == selection
                val label = stringResource(R.string.online_correspondence_days, days)
                Box(
                    Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .selectable(selected = isSelected, role = Role.RadioButton, onClick = { onSelect(days) })
                        .semantics { contentDescription = label }
                        .testTag("correspondence_days_$days"),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(CircleShape)
                            .background(if (isSelected) Theme.colors.emerald else Theme.colors.surfaceRaised)
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            stringResource(R.string.online_correspondence_day_chip, days),
                            maxLines = 1, softWrap = false,
                            style = Theme.subheadline.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                            color = if (isSelected) Theme.colors.onAccent else Theme.colors.textPrimary,
                        )
                    }
                }
            }
        }
        Footnote(stringResource(R.string.online_correspondence_delay_note))
    }
}

/** Nouvelle partie : choix du délai et de l'ami. */
@Composable
private fun NewCorrespondenceSheet(onDismiss: () -> Unit) {
    val services = rememberOnlineServices()
    val scope = rememberCoroutineScope()
    var friends by remember { mutableStateOf<List<SocialUser>?>(null) }
    var selected by remember { mutableStateOf<SocialUser?>(null) }
    var daysPerMove by remember { mutableIntStateOf(3) }
    var isWorking by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        try {
            val loaded = services.account.api.friends().friends
            friends = loaded
            selected = loaded.singleOrNull()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            message = services.texts.describe(e)
        }
    }

    OnlineSheet(stringResource(R.string.online_correspondence_new), onDismiss) {
        ArenaCard { DaysPerMovePicker(daysPerMove, { daysPerMove = it }) }
        Section(stringResource(R.string.online_correspondence_opponent)) {
            val known = friends
            if (known == null) {
                if (message == null) CircularProgressIndicator(color = Theme.colors.emerald)
            } else {
                if (known.isEmpty()) Footnote(stringResource(R.string.online_correspondence_no_friend))
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (friend in known) {
                        val isSelected = friend.id == selected?.id
                        Box(
                            Modifier
                                .selectable(selected = isSelected, role = Role.RadioButton, onClick = { selected = friend })
                                .testTag("correspondence_friend_${friend.username}"),
                        ) {
                            SocialUserRow(friend) {
                                Icon(
                                    if (isSelected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked, contentDescription = null,
                                    tint = if (isSelected) Theme.colors.emerald else Theme.colors.textSecondary,
                                )
                            }
                        }
                    }
                }
                Footnote(stringResource(R.string.online_challenge_casual_note))
            }
        }
        message?.let { ErrorLabel(it) }
        PrimaryButton(
            stringResource(R.string.online_action_propose_game),
            onClick = {
                val friend = selected ?: return@PrimaryButton
                isWorking = true
                scope.launch {
                    try {
                        services.proposeCorrespondence(friend, daysPerMove)
                        onDismiss()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        message = services.texts.describe(e)
                    } finally {
                        isWorking = false
                    }
                }
            },
            modifier = Modifier.testTag("correspondence_propose"),
            enabled = selected != null && !isWorking,
            icon = Icons.Filled.Mail,
        )
    }
}
