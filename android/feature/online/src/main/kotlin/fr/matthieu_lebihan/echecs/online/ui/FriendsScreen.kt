package fr.matthieu_lebihan.echecs.online.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mail
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SportsKabaddi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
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
import fr.matthieu_lebihan.echecs.network.ApiError
import fr.matthieu_lebihan.echecs.network.FriendsResponse
import fr.matthieu_lebihan.echecs.network.RemoteChallenge
import fr.matthieu_lebihan.echecs.network.SocialUser
import fr.matthieu_lebihan.echecs.online.OnlineRoutes
import fr.matthieu_lebihan.echecs.online.R
import fr.matthieu_lebihan.echecs.online.attempt
import fr.matthieu_lebihan.echecs.online.describe
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import fr.matthieu_lebihan.echecs.common.R as CommonR

/** Ligne d'un joueur : avatar, pseudo, présence, puis les actions. */
@Composable
internal fun SocialUserRow(user: SocialUser, trailing: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box {
            AvatarView(user.avatar, neutralAvatar, size = 40.dp)
            if (user.online == true) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .size(11.dp)
                        .clip(CircleShape)
                        .background(Theme.colors.emerald)
                        .border(2.dp, Theme.colors.surface, CircleShape),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) { }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                user.username, style = Theme.subheadline.copy(fontWeight = FontWeight.SemiBold), color = Theme.colors.textPrimary,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            user.online?.let { online ->
                Text(
                    stringResource(if (online) R.string.online_presence_online else R.string.online_presence_offline),
                    style = Theme.caption, color = if (online) Theme.colors.emerald else Theme.colors.textSecondary,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        trailing()
    }
}

/** Demande de confirmation avant un geste destructeur. */
@Composable
internal fun ConfirmDialog(title: String, message: String?, confirmLabel: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Theme.colors.surface,
        title = { Text(title, style = Theme.headline, color = Theme.colors.textPrimary) },
        text = message?.let { { Text(it, style = Theme.subheadline, color = Theme.colors.textSecondary) } },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.testTag("online_confirm")) {
                Text(confirmLabel, color = Theme.colors.danger)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(CommonR.string.action_cancel)) } },
    )
}

/** Amis : liste, demandes reçues et envoyées, recherche de joueurs. */
@Composable
internal fun FriendsScreen() {
    val navigator = LocalAppNavigator.current
    val services = rememberOnlineServices()
    val account = services.account
    val scope = rememberCoroutineScope()

    var data by remember { mutableStateOf<FriendsResponse?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showSearch by remember { mutableStateOf(false) }
    var showBlocked by remember { mutableStateOf(false) }
    var challengeTarget by remember { mutableStateOf<SocialUser?>(null) }
    var removalTarget by remember { mutableStateOf<SocialUser?>(null) }
    var blockTarget by remember { mutableStateOf<SocialUser?>(null) }
    var reportTarget by remember { mutableStateOf<SocialUser?>(null) }

    suspend fun load() {
        try {
            data = account.api.friends()
            errorMessage = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorMessage = services.texts.describe(e)
        }
    }

    suspend fun reload() {
        load()
        services.social.refresh()
    }

    fun act(action: suspend () -> Unit) {
        scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorMessage = services.texts.describe(e)
            }
            reload()
        }
    }

    // La liste se rafraîchit toutes les dix secondes tant que l'écran est au premier plan.
    LifecycleResumeEffect(account.isSignedIn) {
        var job: Job? = null
        if (account.isSignedIn) {
            job = scope.launch {
                while (true) {
                    load()
                    delay(10_000)
                }
            }
        }
        onPauseOrDispose { job?.cancel() }
    }

    ArenaScrollScreen(
        title = stringResource(R.string.online_friends_title),
        onBack = navigator::back,
        actions = {
            if (account.isSignedIn) {
                IconButton(onClick = { showSearch = true }, modifier = Modifier.testTag("online_friend_add")) {
                    Icon(Icons.Filled.PersonAdd, contentDescription = stringResource(R.string.online_friend_add_title))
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
                if (data == null) {
                    Spacer(Modifier.height(8.dp))
                    SecondaryButton(stringResource(CommonR.string.action_retry), { scope.launch { load() } }, Modifier.testTag("online_retry"))
                }
            }
        }
        val current = data
        if (current == null) {
            if (errorMessage == null) {
                CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).padding(top = 60.dp), color = Theme.colors.emerald)
            }
            return@ArenaScrollScreen
        }
        if (current.incoming.isNotEmpty()) {
            ArenaCard {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionTitle(stringResource(R.string.online_friends_incoming))
                    for (user in current.incoming) {
                        SocialUserRow(user) {
                            CompactButton(
                                stringResource(R.string.online_action_accept), { act { account.api.acceptFriend(user.id) } },
                                Modifier.testTag("online_friend_accept_${user.username}"), prominent = true,
                            )
                            IconButton(onClick = { act { account.api.removeFriend(user.id) } }) {
                                Icon(
                                    Icons.Filled.Close, tint = Theme.colors.textPrimary,
                                    contentDescription = stringResource(R.string.online_friend_decline, user.username),
                                )
                            }
                        }
                    }
                }
            }
        }
        ArenaCard {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SectionTitle(stringResource(R.string.online_friends_mine, current.friends.size))
                if (current.friends.isEmpty()) {
                    Footnote(stringResource(R.string.online_friends_empty))
                    PrimaryButton(
                        stringResource(R.string.online_action_search_player), { showSearch = true },
                        Modifier.testTag("online_friend_search"), icon = Icons.Filled.Search,
                    )
                }
                for (user in current.friends) {
                    FriendRow(
                        user = user,
                        onMessage = { navigator.navigate(OnlineRoutes.conversation(user.id)) },
                        onChallenge = { challengeTarget = user },
                        onRemove = { removalTarget = user },
                        onReport = { reportTarget = user },
                        onBlock = { blockTarget = user },
                    )
                }
            }
        }
        if (current.outgoing.isNotEmpty()) {
            ArenaCard {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionTitle(stringResource(R.string.online_friends_outgoing))
                    for (user in current.outgoing) {
                        SocialUserRow(user) {
                            CompactButton(stringResource(CommonR.string.action_cancel), { act { account.api.removeFriend(user.id) } })
                        }
                    }
                }
            }
        }
        SecondaryButton(
            stringResource(R.string.online_blocked_title), { showBlocked = true },
            Modifier.testTag("online_blocked"), icon = Icons.Filled.Block,
        )
    }

    if (showSearch) {
        FriendSearchSheet {
            showSearch = false
            scope.launch { load() }
        }
    }
    challengeTarget?.let { ChallengeSheet(it) { challengeTarget = null } }
    if (showBlocked) {
        BlockedUsersSheet {
            showBlocked = false
            scope.launch { reload() }
        }
    }
    reportTarget?.let { user ->
        ReportSheet(user) {
            reportTarget = null
            scope.launch { reload() }
        }
    }
    blockTarget?.let { user ->
        ConfirmDialog(
            title = stringResource(R.string.online_block_title, user.username),
            message = stringResource(R.string.online_block_message),
            confirmLabel = stringResource(R.string.online_action_block_and_erase),
            onConfirm = {
                blockTarget = null
                act { account.api.block(user.id) }
            },
            onDismiss = { blockTarget = null },
        )
    }
    removalTarget?.let { user ->
        ConfirmDialog(
            title = stringResource(R.string.online_friend_remove_title, user.username),
            message = null,
            confirmLabel = stringResource(R.string.online_action_remove_and_erase),
            onConfirm = {
                removalTarget = null
                act { account.api.removeFriend(user.id) }
            },
            onDismiss = { removalTarget = null },
        )
    }
}

/** Message des écrans sociaux ouverts sans session (lien suivi après une déconnexion, par exemple). */
@Composable
internal fun SignedOutNotice() {
    val navigator = LocalAppNavigator.current
    val configured = rememberOnlineServices().account.isConfigured
    Footnote(
        stringResource(if (configured) R.string.online_signed_out_notice else R.string.online_not_configured),
        style = Theme.subheadline, align = TextAlign.Center,
    )
    if (configured) {
        PrimaryButton(
            stringResource(R.string.online_action_sign_in_or_create), navigator::openAccount,
            Modifier.testTag("online_open_account"),
        )
    }
}

@Composable
private fun FriendRow(
    user: SocialUser,
    onMessage: () -> Unit,
    onChallenge: () -> Unit,
    onRemove: () -> Unit,
    onReport: () -> Unit,
    onBlock: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    SocialUserRow(user) {
        val unread = user.unread ?: 0
        if (unread > 0) {
            val label = pluralStringResource(R.plurals.online_unread_messages, unread, unread)
            Text(
                "$unread",
                style = Theme.caption.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                color = Theme.colors.onAccent,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Theme.colors.gold)
                    .padding(horizontal = 7.dp, vertical = 3.dp)
                    .semantics { contentDescription = label },
            )
        }
        IconButton(onClick = onMessage, modifier = Modifier.testTag("online_friend_message_${user.username}")) {
            Icon(
                Icons.AutoMirrored.Filled.Chat, tint = Theme.colors.textPrimary,
                contentDescription = stringResource(R.string.online_friend_write, user.username),
            )
        }
        IconButton(onClick = onChallenge, modifier = Modifier.testTag("online_friend_challenge_${user.username}")) {
            Icon(
                Icons.Filled.SportsKabaddi, tint = Theme.colors.textPrimary,
                contentDescription = stringResource(R.string.online_challenge_title, user.username),
            )
        }
        Box {
            IconButton(onClick = { menuOpen = true }, modifier = Modifier.testTag("online_friend_menu_${user.username}")) {
                Icon(
                    Icons.Filled.MoreVert, tint = Theme.colors.textPrimary,
                    contentDescription = stringResource(R.string.online_friend_more, user.username),
                )
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, containerColor = Theme.colors.surfaceRaised) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.online_action_remove_friend), color = Theme.colors.danger) },
                    onClick = {
                        menuOpen = false
                        onRemove()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.online_action_report), color = Theme.colors.textPrimary) },
                    onClick = {
                        menuOpen = false
                        onReport()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.online_action_block), color = Theme.colors.danger) },
                    onClick = {
                        menuOpen = false
                        onBlock()
                    },
                )
            }
        }
    }
}

// Recherche

@Composable
private fun FriendSearchSheet(onDismiss: () -> Unit) {
    val services = rememberOnlineServices()
    val account = services.account
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<SocialUser>>(emptyList()) }
    var message by remember { mutableStateOf<String?>(null) }
    val tooShort = stringResource(R.string.online_search_too_short)
    val noMatch = stringResource(R.string.online_search_no_match)

    LaunchedEffect(query) {
        val text = query.trim()
        if (text.length < 2) {
            results = emptyList()
            message = tooShort
            return@LaunchedEffect
        }
        // Laisse le temps de finir la saisie avant d'interroger le serveur.
        delay(350)
        try {
            val users = account.api.searchUsers(text).users
            results = users
            message = if (users.isEmpty()) noMatch else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            results = emptyList()
            message = services.texts.describe(e)
        }
    }

    fun send(user: SocialUser, request: suspend () -> String) {
        scope.launch {
            try {
                val relation = request()
                results = results.map { if (it.id == user.id) it.copy(relation = relation) else it }
                message = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = services.texts.describe(e)
            }
        }
    }

    OnlineSheet(stringResource(R.string.online_friend_add_title), onDismiss) {
        OnlineField(
            query, { query = it.take(20) }, stringResource(R.string.online_search_placeholder),
            Modifier.testTag("online_search_field"),
            KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
        )
        message?.let { Footnote(it) }
        for (user in results) {
            SocialUserRow(user) {
                when (user.relation) {
                    "friend" -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Check, contentDescription = null, tint = Theme.colors.emerald, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.online_relation_friend), style = Theme.caption, color = Theme.colors.emerald)
                    }
                    "outgoing" -> Text(stringResource(R.string.online_relation_outgoing), style = Theme.caption, color = Theme.colors.textSecondary)
                    "incoming" -> CompactButton(
                        stringResource(R.string.online_action_accept), { send(user) { account.api.acceptFriend(user.id).relation } },
                        Modifier.testTag("online_search_accept_${user.username}"), prominent = true,
                    )
                    else -> CompactButton(
                        stringResource(R.string.online_action_add), { send(user) { account.api.requestFriend(user.id).relation } },
                        Modifier.testTag("online_search_add_${user.username}"), prominent = true,
                    )
                }
            }
        }
    }
}

// Défi

/** Défie un ami : choix de la cadence, puis attente de sa réponse. Fermer la feuille annule le défi en attente. */
@Composable
internal fun ChallengeSheet(friend: SocialUser, onDismiss: () -> Unit) {
    val navigator = LocalAppNavigator.current
    val services = rememberOnlineServices()
    val account = services.account
    val scope = rememberCoroutineScope()
    var control by remember { mutableStateOf(TimeControl(minutes = 5, increment = 0)) }
    var byCorrespondence by remember { mutableStateOf(false) }
    var daysPerMove by remember { mutableStateOf(3) }
    var challenge by remember { mutableStateOf<RemoteChallenge?>(null) }
    var isWorking by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val declined = stringResource(R.string.online_challenge_declined, friend.username)
    val expired = stringResource(R.string.online_challenge_expired)

    fun cancel() {
        val id = challenge?.id ?: return
        challenge = null
        services.scope.launch { attempt { account.api.declineChallenge(id) } }
    }

    val pendingId = challenge?.id
    LaunchedEffect(pendingId) {
        if (pendingId == null) return@LaunchedEffect
        while (true) {
            delay(2000)
            try {
                val current = account.api.challengeStatus(pendingId).challenge
                when (current.status) {
                    "accepted" -> {
                        val gameId = current.gameId ?: continue
                        challenge = null
                        onDismiss()
                        navigator.openOnlineGame(gameId)
                        return@LaunchedEffect
                    }
                    "declined" -> {
                        challenge = null
                        message = declined
                        return@LaunchedEffect
                    }
                    "expired" -> {
                        challenge = null
                        message = expired
                        return@LaunchedEffect
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiError) {
                if (e.status == 404) {
                    challenge = null
                    return@LaunchedEffect
                }
                // Réseau momentanément indisponible : on réessaie au tour suivant.
            }
        }
    }

    OnlineSheet(
        stringResource(R.string.online_challenge_title, friend.username),
        onDismiss = {
            cancel()
            onDismiss()
        },
    ) {
        if (challenge != null) {
            Column(
                Modifier.fillMaxWidth().padding(vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CircularProgressIndicator(color = Theme.colors.emerald)
                Text(
                    stringResource(R.string.online_challenge_waiting, friend.username),
                    style = Theme.headline, color = Theme.colors.textPrimary, textAlign = TextAlign.Center,
                )
                Footnote(stringResource(R.string.online_challenge_waiting_note), align = TextAlign.Center)
            }
            SecondaryButton(stringResource(R.string.online_action_cancel_challenge), ::cancel, Modifier.testTag("online_challenge_cancel"))
        } else {
            if (services.social.correspondenceAvailable) {
                SegmentedChoice(
                    listOf(
                        false to stringResource(R.string.online_challenge_live),
                        true to stringResource(R.string.online_challenge_correspondence),
                    ),
                    byCorrespondence, { byCorrespondence = it },
                    tagFor = { if (it) "online_challenge_by_correspondence" else "online_challenge_live" },
                )
            }
            ArenaCard {
                if (byCorrespondence) {
                    DaysPerMovePicker(daysPerMove, { daysPerMove = it })
                } else {
                    SectionTitle(stringResource(R.string.online_cadence))
                    Spacer(Modifier.height(6.dp))
                    OnlineTimeControlPicker(control, { control = it })
                }
            }
            Footnote(stringResource(R.string.online_challenge_casual_note))
            message?.let { ErrorLabel(it) }
            PrimaryButton(
                stringResource(if (byCorrespondence) R.string.online_action_propose_game else R.string.online_action_send_challenge),
                onClick = {
                    isWorking = true
                    scope.launch {
                        try {
                            if (byCorrespondence) {
                                services.proposeCorrespondence(friend, daysPerMove)
                                onDismiss()
                                return@launch
                            }
                            challenge = account.api
                                .challenge(friend.id, control.initialSeconds * 1000, control.incrementSeconds * 1000).challenge
                            message = null
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            message = services.texts.describe(e)
                        } finally {
                            isWorking = false
                        }
                    }
                },
                modifier = Modifier.testTag("online_challenge_send"),
                enabled = !isWorking,
                icon = if (byCorrespondence) Icons.Filled.Mail else Icons.Filled.SportsKabaddi,
            )
        }
    }
}
