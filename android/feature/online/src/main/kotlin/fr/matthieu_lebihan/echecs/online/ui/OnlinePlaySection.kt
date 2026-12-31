package fr.matthieu_lebihan.echecs.online.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Mail
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.matthieu_lebihan.echecs.common.LocalAppNavigator
import fr.matthieu_lebihan.echecs.common.design.ArenaCard
import fr.matthieu_lebihan.echecs.common.design.AvatarView
import fr.matthieu_lebihan.echecs.common.design.PrimaryButton
import fr.matthieu_lebihan.echecs.common.design.SecondaryButton
import fr.matthieu_lebihan.echecs.common.design.SectionTitle
import fr.matthieu_lebihan.echecs.common.design.Theme
import fr.matthieu_lebihan.echecs.common.model.displayLabel
import fr.matthieu_lebihan.echecs.common.model.nameRes
import fr.matthieu_lebihan.echecs.core.TimeControl
import fr.matthieu_lebihan.echecs.network.ApiError
import fr.matthieu_lebihan.echecs.network.RemoteInvitation
import fr.matthieu_lebihan.echecs.online.InviteLinks
import fr.matthieu_lebihan.echecs.online.OnlineRoutes
import fr.matthieu_lebihan.echecs.online.R
import fr.matthieu_lebihan.echecs.online.attempt
import fr.matthieu_lebihan.echecs.online.describe
import fr.matthieu_lebihan.echecs.online.timeControl
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class PlaySheet { seek, invite, join }

/**
 * Section « En ligne » insérée en tête de l'onglet Jouer : partie classée, invitation, code d'un ami,
 * amis, tournois et état de la connexion.
 */
@Composable
fun OnlinePlaySection() {
    val navigator = LocalAppNavigator.current
    val services = rememberOnlineServices()
    val account = services.account
    var sheet by rememberSaveable { mutableStateOf<PlaySheet?>(null) }

    // Un lien d'invitation a été ouvert : on affiche l'invitation, après connexion si nécessaire.
    val pendingCode = services.pendingInviteCode
    LaunchedEffect(pendingCode, account.isSignedIn) {
        if (pendingCode == null || !account.isConfigured) return@LaunchedEffect
        if (account.isSignedIn) {
            sheet = PlaySheet.join
        } else if (services.invitePromptedFor != pendingCode) {
            services.invitePromptedFor = pendingCode
            navigator.openAccount()
        }
    }

    ArenaCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionTitle(stringResource(R.string.online_section_title))
            val gameId = account.activeGameId
            when {
                !account.isConfigured -> Footnote(stringResource(R.string.online_not_configured))
                !account.isSignedIn -> {
                    Footnote(stringResource(R.string.online_section_signed_out))
                    PrimaryButton(
                        stringResource(R.string.online_action_sign_in_or_create), navigator::openAccount,
                        Modifier.testTag("online_open_account"), icon = Icons.Filled.PersonAdd,
                    )
                }
                gameId != null -> {
                    Footnote(stringResource(R.string.online_section_active_game))
                    PrimaryButton(
                        stringResource(R.string.online_action_resume_game), { navigator.openOnlineGame(gameId) },
                        Modifier.testTag("online_resume"), icon = Icons.Filled.Refresh,
                    )
                }
                else -> {
                    Footnote(stringResource(R.string.online_section_intro))
                    PrimaryButton(
                        stringResource(R.string.online_ranked_game), { sheet = PlaySheet.seek },
                        Modifier.testTag("online_ranked"), icon = Icons.Filled.Public,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SecondaryButton(
                            stringResource(R.string.online_invite_title), { sheet = PlaySheet.invite },
                            Modifier.weight(1f).testTag("online_invite"), icon = Icons.Filled.PersonAdd,
                        )
                        SecondaryButton(
                            stringResource(R.string.online_action_have_code), { sheet = PlaySheet.join },
                            Modifier.weight(1f).testTag("online_join"), icon = Icons.Filled.Tag,
                        )
                    }
                }
            }
            if (account.isConfigured && account.isSignedIn) {
                HorizontalDivider(color = Theme.colors.border)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) {
                        SecondaryButton(
                            stringResource(R.string.online_friends_title), { navigator.navigate(OnlineRoutes.friends) },
                            Modifier.testTag("online_friends"), icon = Icons.Filled.Group,
                        )
                        CountBadge(services.social.badgeCount, Modifier.align(Alignment.TopEnd))
                    }
                    SecondaryButton(
                        stringResource(R.string.online_tournaments_title), { navigator.navigate(OnlineRoutes.tournaments) },
                        Modifier.weight(1f).testTag("online_tournaments"), icon = Icons.Filled.EmojiEvents,
                    )
                }
                if (services.social.correspondenceAvailable) {
                    Box {
                        SecondaryButton(
                            stringResource(R.string.online_correspondence_open), { navigator.navigate(OnlineRoutes.correspondence) },
                            Modifier.testTag("online_correspondence"), icon = Icons.Filled.Mail,
                        )
                        CountBadge(services.social.correspondenceBadge, Modifier.align(Alignment.TopEnd))
                    }
                }
            }
        }
    }

    when (sheet) {
        PlaySheet.seek -> SeekSheet { sheet = null }
        PlaySheet.invite -> InviteSheet { sheet = null }
        PlaySheet.join -> JoinSheet { sheet = null }
        null -> Unit
    }
}

/** Pastille : nombre de nouveautés, rien s'il n'y en a pas. */
@Composable
private fun CountBadge(count: Int, modifier: Modifier = Modifier) {
    if (count <= 0) return
    val label = pluralStringResource(R.plurals.online_badge_news, count, count)
    Text(
        "$count",
        style = Theme.caption2.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
        color = Theme.colors.onAccent,
        modifier = modifier
            .offset(x = (-6).dp, y = (-6).dp)
            .clip(CircleShape)
            .background(Theme.colors.gold)
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .semantics { contentDescription = label },
    )
}

// Recherche d'un adversaire

@Composable
private fun SeekSheet(onDismiss: () -> Unit) {
    val navigator = LocalAppNavigator.current
    val services = rememberOnlineServices()
    val account = services.account
    val context = LocalContext.current
    var control by remember { mutableStateOf(services.lastSeekControl) }
    var isSearching by remember { mutableStateOf(false) }
    var elapsed by remember { mutableIntStateOf(0) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    fun open(gameId: String) {
        onDismiss()
        navigator.openOnlineGame(gameId)
    }

    // La recherche vit tant qu'elle est affichée ; l'interrompre retire la demande du serveur.
    LaunchedEffect(isSearching) {
        if (!isSearching) return@LaunchedEffect
        val initialMs = control.initialSeconds * 1000
        val incrementMs = control.incrementSeconds * 1000
        try {
            var status = account.api.seek(initialMs, incrementMs)
            while (status.gameId == null) {
                delay(1500)
                status = account.api.pollSeek()
                if (status.status == "none") status = account.api.seek(initialMs, incrementMs)
            }
            status.gameId?.let(::open)
        } catch (e: CancellationException) {
            services.scope.launch { attempt { account.api.cancelSeek() } }
            throw e
        } catch (e: Exception) {
            val gameId = (e as? ApiError)?.gameId
            if (gameId != null) {
                open(gameId)
            } else {
                errorMessage = services.texts.describe(e)
                isSearching = false
                attempt { account.api.cancelSeek() }
            }
        }
    }
    LaunchedEffect(isSearching) {
        elapsed = 0
        while (isSearching) {
            delay(1000)
            elapsed += 1
        }
    }

    OnlineSheet(stringResource(R.string.online_ranked_game), onDismiss) {
        if (isSearching) {
            Column(
                Modifier.fillMaxWidth().padding(vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CircularProgressIndicator(color = Theme.colors.emerald)
                Text(stringResource(R.string.online_seek_searching), style = Theme.headline, color = Theme.colors.textPrimary)
                Text(
                    stringResource(R.string.online_seek_elapsed, control.displayLabel(context), elapsed),
                    style = Theme.subheadline.copy(fontFeatureSettings = "tnum"), color = Theme.colors.textSecondary,
                )
                Footnote(stringResource(R.string.online_seek_widening), align = TextAlign.Center)
            }
            SecondaryButton(
                stringResource(R.string.online_action_cancel_seek), { isSearching = false },
                Modifier.testTag("online_seek_cancel"),
            )
        } else {
            ArenaCard {
                SectionTitle(stringResource(R.string.online_cadence))
                Spacer(Modifier.height(6.dp))
                OnlineTimeControlPicker(control, { control = it })
            }
            account.user?.ratings?.get(control.category.rawValue)?.let { rating ->
                Footnote(
                    pluralStringResource(
                        R.plurals.online_seek_rating, rating.games,
                        stringResource(control.category.nameRes), rating.label, rating.games,
                    ),
                )
            }
            errorMessage?.let { ErrorLabel(it) }
            PrimaryButton(
                stringResource(R.string.online_action_seek),
                onClick = {
                    services.lastSeekControl = control
                    errorMessage = null
                    isSearching = true
                },
                modifier = Modifier.testTag("online_seek"),
                icon = Icons.Filled.Search,
            )
        }
    }
}

// Invitation d'un ami

@Composable
private fun InviteSheet(onDismiss: () -> Unit) {
    val navigator = LocalAppNavigator.current
    val services = rememberOnlineServices()
    val account = services.account
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var control by remember { mutableStateOf(TimeControl(minutes = 10, increment = 0)) }
    var color by remember { mutableStateOf("random") }
    var invitation by remember { mutableStateOf<RemoteInvitation?>(null) }
    var isWorking by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val expiredText = stringResource(R.string.online_invite_expired)

    val code = invitation?.code
    LaunchedEffect(code) {
        if (code == null) return@LaunchedEffect
        while (true) {
            delay(2000)
            try {
                val current = account.api.invitation(code).invitation
                errorMessage = null
                val gameId = current.gameId
                if (gameId != null) {
                    onDismiss()
                    navigator.openOnlineGame(gameId)
                    return@LaunchedEffect
                }
                if (current.expired) {
                    invitation = null
                    errorMessage = expiredText
                    return@LaunchedEffect
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if ((e as? ApiError)?.status == 404) {
                    invitation = null
                    return@LaunchedEffect
                }
                errorMessage = services.texts.describe(e)
            }
        }
    }

    OnlineSheet(stringResource(R.string.online_invite_title), onDismiss) {
        val current = invitation
        if (current != null) {
            val spelled = stringResource(R.string.online_invite_code_spoken, current.code.toList().joinToString(" "))
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(stringResource(R.string.online_invite_code_label), style = Theme.subheadline, color = Theme.colors.textSecondary)
                SelectionContainer {
                    Text(
                        current.code,
                        style = TextStyle(fontSize = 40.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, letterSpacing = 6.sp),
                        color = Theme.colors.gold,
                        modifier = Modifier.testTag("online_invite_code").semantics { contentDescription = spelled },
                    )
                }
                Text(control.displayLabel(context), style = Theme.subheadline, color = Theme.colors.textPrimary)
            }
            PrimaryButton(
                stringResource(R.string.online_action_share_link),
                onClick = {
                    val text = context.getString(R.string.online_invite_share_message, current.code) + "\n" + InviteLinks.url(current.code)
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                    context.startActivity(
                        Intent.createChooser(send, context.getString(R.string.online_action_share_link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                },
                modifier = Modifier.testTag("online_invite_share"),
                icon = Icons.Filled.Share,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), color = Theme.colors.textSecondary, strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Footnote(stringResource(R.string.online_invite_waiting))
            }
            errorMessage?.let { ErrorLabel(it) }
            SecondaryButton(
                stringResource(R.string.online_action_cancel_invitation),
                onClick = {
                    invitation = null
                    services.scope.launch { attempt { account.api.cancelInvitation(current.code) } }
                },
                modifier = Modifier.testTag("online_invite_cancel"),
            )
        } else {
            ArenaCard {
                SectionTitle(stringResource(R.string.online_cadence))
                Spacer(Modifier.height(6.dp))
                OnlineTimeControlPicker(control, { control = it })
            }
            ArenaCard {
                SectionTitle(stringResource(R.string.online_invite_your_color))
                Spacer(Modifier.height(10.dp))
                SegmentedChoice(
                    options = listOf(
                        "white" to stringResource(R.string.online_color_white),
                        "random" to stringResource(R.string.online_color_random),
                        "black" to stringResource(R.string.online_color_black),
                    ),
                    selected = color,
                    onSelect = { color = it },
                )
            }
            Footnote(stringResource(R.string.online_invite_casual_note))
            errorMessage?.let { ErrorLabel(it) }
            PrimaryButton(
                stringResource(R.string.online_action_create_invitation),
                onClick = {
                    isWorking = true
                    errorMessage = null
                    scope.launch {
                        try {
                            invitation = account.api
                                .createInvitation(control.initialSeconds * 1000, control.incrementSeconds * 1000, color).invitation
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            errorMessage = services.texts.describe(e)
                        } finally {
                            isWorking = false
                        }
                    }
                },
                modifier = Modifier.testTag("online_invite_create"),
                enabled = !isWorking,
                icon = Icons.Filled.Link,
            )
        }
    }
}

// Rejoindre avec un code

@Composable
private fun JoinSheet(onDismiss: () -> Unit) {
    val navigator = LocalAppNavigator.current
    val services = rememberOnlineServices()
    val account = services.account
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var code by rememberSaveable { mutableStateOf("") }
    var invitation by remember { mutableStateOf<RemoteInvitation?>(null) }
    var isWorking by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val trimmedCode = code.trim().uppercase()

    fun open(gameId: String) {
        onDismiss()
        navigator.openOnlineGame(gameId)
    }

    suspend fun lookUp(wanted: String) {
        if (!InviteLinks.isValidCode(wanted)) {
            errorMessage = context.getString(R.string.online_join_bad_format)
            return
        }
        isWorking = true
        try {
            val found = account.api.invitation(wanted).invitation
            when {
                found.gameId != null -> errorMessage = context.getString(R.string.online_join_already_accepted)
                found.expired -> errorMessage = context.getString(R.string.online_join_expired)
                else -> {
                    errorMessage = null
                    invitation = found
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorMessage = services.texts.describe(e)
        } finally {
            isWorking = false
        }
    }

    // Code reçu par un lien d'invitation : il est saisi et recherché d'office.
    LaunchedEffect(Unit) {
        val pending = services.pendingInviteCode ?: return@LaunchedEffect
        services.pendingInviteCode = null
        code = pending
        lookUp(pending)
    }

    OnlineSheet(stringResource(R.string.online_join_title), onDismiss) {
        ArenaCard {
            SectionTitle(stringResource(R.string.online_invite_code_label))
            Spacer(Modifier.height(10.dp))
            OnlineField(
                code,
                {
                    code = it.take(8)
                    invitation = null
                    errorMessage = null
                },
                stringResource(R.string.online_join_placeholder),
                Modifier.testTag("online_join_code"),
                KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
                textStyle = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace),
            )
        }
        val found = invitation
        if (found != null) {
            ArenaCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AvatarView(found.creator.avatar, neutralAvatar, size = 44.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            stringResource(R.string.online_join_invites_you, found.creator.username),
                            style = Theme.headline, color = Theme.colors.textPrimary,
                        )
                        val colorText = stringResource(
                            when (found.creatorColor) {
                                "white" -> R.string.online_join_you_play_black
                                "black" -> R.string.online_join_you_play_white
                                else -> R.string.online_join_random_colors
                            },
                        )
                        Footnote(
                            stringResource(
                                R.string.online_join_details,
                                timeControl(found.initialMs, found.incrementMs).displayLabel(context), colorText,
                            ),
                        )
                    }
                }
            }
        }
        errorMessage?.let { ErrorLabel(it) }
        if (found != null) {
            PrimaryButton(
                stringResource(R.string.online_action_accept_and_play),
                onClick = {
                    isWorking = true
                    scope.launch {
                        try {
                            account.api.acceptInvitation(trimmedCode).invitation.gameId?.let(::open)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            val gameId = (e as? ApiError)?.gameId
                            if (gameId != null) open(gameId) else errorMessage = services.texts.describe(e)
                        } finally {
                            isWorking = false
                        }
                    }
                },
                modifier = Modifier.testTag("online_join_submit"),
                enabled = !isWorking,
                icon = Icons.Filled.PlayArrow,
            )
        } else {
            PrimaryButton(
                stringResource(R.string.online_action_see_invitation),
                onClick = { scope.launch { lookUp(trimmedCode) } },
                modifier = Modifier.testTag("online_join_submit"),
                enabled = !isWorking && trimmedCode.length >= 4,
                icon = Icons.Filled.Search,
            )
        }
    }
}
