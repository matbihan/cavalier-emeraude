package fr.matthieu_lebihan.echecs.online.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.SportsKabaddi
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import fr.matthieu_lebihan.echecs.common.LocalAppNavigator
import fr.matthieu_lebihan.echecs.common.design.ArenaScreen
import fr.matthieu_lebihan.echecs.common.design.Theme
import fr.matthieu_lebihan.echecs.network.ChatMessage
import fr.matthieu_lebihan.echecs.network.SocialUser
import fr.matthieu_lebihan.echecs.online.R
import fr.matthieu_lebihan.echecs.online.describe
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Messagerie minimale entre deux amis : texte seul, les cent derniers messages. */
@Composable
internal fun ConversationScreen(friendId: String) {
    val navigator = LocalAppNavigator.current
    val services = rememberOnlineServices()
    val account = services.account
    val scope = rememberCoroutineScope()

    var friend by remember { mutableStateOf<SocialUser?>(null) }
    var messages by remember { mutableStateOf<List<ChatMessage>>(emptyList()) }
    var draft by rememberSaveable { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isSending by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    var showChallenge by remember { mutableStateOf(false) }
    var showReport by remember { mutableStateOf(false) }
    var confirmBlock by remember { mutableStateOf(false) }
    var blockedFromReport by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    val trimmed = draft.trim()

    fun leave() {
        services.scope.launch { services.social.refresh() }
        navigator.back()
    }

    suspend fun load() {
        try {
            val response = account.api.conversation(friendId)
            friend = response.friend
            val changed = response.messages != messages
            if (changed) messages = response.messages
            loaded = true
            // La lecture marque les messages reçus comme lus : les pastilles se mettent à jour.
            if (changed) services.social.refresh()
            if (errorMessage != null && !isSending) errorMessage = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorMessage = services.texts.describe(e)
        }
    }

    // Relève toutes les quatre secondes tant que la conversation est à l'écran ; ses messages n'y font pas de bannière.
    LifecycleResumeEffect(friendId, account.isSignedIn) {
        var job: Job? = null
        if (account.isSignedIn) {
            services.social.openConversationId = friendId
            job = scope.launch {
                while (true) {
                    load()
                    delay(4000)
                }
            }
        }
        onPauseOrDispose {
            job?.cancel()
            if (services.social.openConversationId == friendId) services.social.openConversationId = null
        }
    }

    val listState = rememberLazyListState()
    val lastId = messages.lastOrNull()?.id
    LaunchedEffect(lastId) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }

    val current = friend
    ArenaScreen(
        title = current?.username ?: stringResource(R.string.online_conversation_title),
        onBack = navigator::back,
        actions = {
            if (current != null) {
                IconButton(onClick = { showChallenge = true }, modifier = Modifier.testTag("online_conversation_challenge")) {
                    Icon(Icons.Filled.SportsKabaddi, contentDescription = stringResource(R.string.online_challenge_title, current.username))
                }
                Box {
                    IconButton(onClick = { menuOpen = true }, modifier = Modifier.testTag("online_conversation_menu")) {
                        Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.online_report_or_block))
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, containerColor = Theme.colors.surfaceRaised) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.online_action_report), color = Theme.colors.textPrimary) },
                            onClick = {
                                menuOpen = false
                                showReport = true
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.online_action_block), color = Theme.colors.danger) },
                            onClick = {
                                menuOpen = false
                                confirmBlock = true
                            },
                        )
                    }
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
            if (!account.isSignedIn) {
                Column(Modifier.weight(1f).padding(Theme.spacing), verticalArrangement = Arrangement.spacedBy(Theme.spacing)) {
                    SignedOutNotice()
                }
                return@Column
            }
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                state = listState,
                contentPadding = PaddingValues(Theme.spacing),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (loaded && messages.isEmpty()) {
                    item {
                        Footnote(stringResource(R.string.online_conversation_empty), Modifier.padding(top = 40.dp), align = TextAlign.Center)
                    }
                }
                items(messages, key = { it.id }) { Bubble(it) }
            }
            // Zone de saisie
            Column(
                Modifier.fillMaxWidth().background(Theme.colors.surface).padding(horizontal = Theme.spacing, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                errorMessage?.let { Text(it, style = Theme.caption, color = Theme.colors.danger) }
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OnlineField(
                        draft, { draft = it }, stringResource(R.string.online_conversation_placeholder),
                        Modifier.weight(1f).testTag("online_message_field"),
                        KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        singleLine = false, maxLines = 4,
                    )
                    IconButton(
                        onClick = {
                            isSending = true
                            scope.launch {
                                try {
                                    messages = account.api.sendMessage(friendId, trimmed).messages
                                    draft = ""
                                    errorMessage = null
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    errorMessage = services.texts.describe(e)
                                } finally {
                                    isSending = false
                                }
                            }
                        },
                        enabled = trimmed.isNotEmpty() && draft.length <= MAX_TEXT_LENGTH && !isSending,
                        colors = IconButtonDefaults.iconButtonColors(
                            containerColor = Theme.colors.emerald, contentColor = Theme.colors.onAccent,
                            disabledContainerColor = Theme.colors.surfaceRaised, disabledContentColor = Theme.colors.textSecondary,
                        ),
                        modifier = Modifier.size(48.dp).testTag("online_message_send"),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.online_action_send))
                    }
                }
                LengthCounter(draft.length)
            }
        }
    }

    if (current != null) {
        if (showChallenge) ChallengeSheet(current) { showChallenge = false }
        if (showReport) {
            ReportSheet(
                user = current,
                onDone = { blocked -> blockedFromReport = blocked },
                onDismiss = {
                    showReport = false
                    // Bloqué : la conversation n'existe plus, on revient à la liste d'amis une fois la confirmation lue.
                    if (blockedFromReport) leave()
                },
            )
        }
        if (confirmBlock) {
            ConfirmDialog(
                title = stringResource(R.string.online_block_title, current.username),
                message = stringResource(R.string.online_block_message),
                confirmLabel = stringResource(R.string.online_action_block_and_erase),
                onConfirm = {
                    confirmBlock = false
                    scope.launch {
                        try {
                            account.api.block(friendId)
                            leave()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            errorMessage = services.texts.describe(e)
                        }
                    }
                },
                onDismiss = { confirmBlock = false },
            )
        }
    }
}

@Composable
private fun Bubble(message: ChatMessage) {
    val date = remember(message.createdAt) {
        SimpleDateFormat("d MMM HH:mm", Locale.getDefault()).format(Date(message.createdAt))
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = if (message.mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Column(
            Modifier.widthIn(max = 300.dp).semantics(mergeDescendants = true) { },
            horizontalAlignment = if (message.mine) Alignment.End else Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                message.body,
                style = Theme.subheadline,
                color = if (message.mine) Theme.colors.onAccent else Theme.colors.textPrimary,
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (message.mine) Theme.colors.emerald else Theme.colors.surfaceRaised)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
            Text(
                if (message.mine && message.read) stringResource(R.string.online_message_read, date) else date,
                style = Theme.caption2, color = Theme.colors.textSecondary,
            )
        }
    }
}
