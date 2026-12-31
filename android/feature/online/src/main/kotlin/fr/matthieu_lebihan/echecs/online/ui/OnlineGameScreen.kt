package fr.matthieu_lebihan.echecs.online.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Balance
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.Mail
import androidx.compose.material.icons.filled.PersonOff
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.matthieu_lebihan.echecs.common.LocalAppNavigator
import fr.matthieu_lebihan.echecs.common.board.BoardView
import fr.matthieu_lebihan.echecs.common.data.CommonServices
import fr.matthieu_lebihan.echecs.common.design.ArenaCard
import fr.matthieu_lebihan.echecs.common.design.ArenaScreen
import fr.matthieu_lebihan.echecs.common.design.PrimaryButton
import fr.matthieu_lebihan.echecs.common.design.SecondaryButton
import fr.matthieu_lebihan.echecs.common.design.Theme
import fr.matthieu_lebihan.echecs.common.design.hexColor
import fr.matthieu_lebihan.echecs.common.game.MoveListView
import fr.matthieu_lebihan.echecs.common.game.PlayerStrip
import fr.matthieu_lebihan.echecs.common.model.HumanResult
import fr.matthieu_lebihan.echecs.common.model.displayLabel
import fr.matthieu_lebihan.echecs.common.model.nameRes
import fr.matthieu_lebihan.echecs.core.PieceColor
import fr.matthieu_lebihan.echecs.network.SocialUser
import fr.matthieu_lebihan.echecs.online.OnlineGameSession
import fr.matthieu_lebihan.echecs.online.OnlineServices
import fr.matthieu_lebihan.echecs.online.R
import kotlinx.coroutines.launch
import fr.matthieu_lebihan.echecs.common.R as CommonR

/** Vit autant que la destination de navigation : la quitter pour de bon arrête la synchronisation de la partie. */
internal class GameRouteHolder : ViewModel() {
    var onClose: (() -> Unit)? = null

    override fun onCleared() {
        onClose?.invoke()
    }
}

/** Écran d'une partie en ligne : même échiquier que hors ligne, état dicté par le serveur. */
@Composable
internal fun OnlineGameScreen(routeId: String) {
    val navigator = LocalAppNavigator.current
    val services = rememberOnlineServices()
    val holder: GameRouteHolder = viewModel()
    SideEffect { holder.onClose = { services.closeGame(routeId) } }
    LaunchedEffect(routeId) { services.openGame(routeId) }

    val session = services.gameSession
    // De retour au premier plan, l'état du serveur est relu sans attendre la prochaine interrogation.
    LifecycleResumeEffect(session) {
        session?.resync()
        // Partie à l'écran : ses « à toi de jouer » ne font pas de notification distante.
        val shown = session?.id
        services.visibleGameId = shown
        onPauseOrDispose { if (services.visibleGameId == shown) services.visibleGameId = null }
    }

    val context = LocalContext.current
    val remote = session?.remote
    val kind = stringResource(
        when {
            remote == null -> R.string.online_game_title
            remote.tournamentId != null -> R.string.online_game_title_tournament
            remote.rated -> R.string.online_game_title_rated
            else -> R.string.online_game_title_casual
        },
    )
    // « Correspondance · 3 j par coup » suffit : ces parties sont toujours amicales, et le titre tient sur une ligne.
    val title = when {
        remote == null -> kind
        session.isCorrespondence -> session.timeControl.displayLabel(context)
        else -> "$kind · ${session.timeControl.displayLabel(context)}"
    }

    ArenaScreen(title = title, onBack = navigator::back) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 12.dp).padding(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val failure = session?.failure
            when {
                session == null || (remote == null && failure == null) -> Loading()
                failure != null -> Unavailable(failure, onRetry = session::resync, onClose = navigator::back)
                else -> GameBody(session, services)
            }
        }
    }
}

@Composable
private fun Loading() {
    Column(
        Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        CircularProgressIndicator(color = Theme.colors.emerald)
        Text(stringResource(R.string.online_game_loading), style = Theme.subheadline, color = Theme.colors.textSecondary)
    }
}

@Composable
private fun Unavailable(message: String, onRetry: () -> Unit, onClose: () -> Unit) {
    Column(
        Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
    ) {
        Icon(Icons.Filled.WifiOff, contentDescription = null, tint = Theme.colors.gold, modifier = Modifier.size(40.dp))
        Text(message, style = Theme.subheadline, color = Theme.colors.textPrimary, textAlign = TextAlign.Center)
        PrimaryButton(stringResource(CommonR.string.action_retry), onRetry, Modifier.testTag("online_retry"))
        SecondaryButton(stringResource(CommonR.string.action_close), onClose)
    }
}

@Composable
private fun ColumnScope.GameBody(session: OnlineGameSession, services: OnlineServices) {
    val navigator = LocalAppNavigator.current
    val context = LocalContext.current
    val common = remember { CommonServices.get(context) }
    var confirmResign by rememberSaveable { mutableStateOf(false) }
    var showReport by rememberSaveable { mutableStateOf(false) }
    var opponentBlocked by rememberSaveable(session.id) { mutableStateOf(false) }

    OnlinePlayerStrip(session, session.myColor.opposite, common.settings.avatarColorHex)
    // L'échiquier cède de la hauteur sur les petits écrans plutôt que de pousser les boutons hors de l'écran.
    Box(Modifier.fillMaxWidth().weight(1f, fill = false), contentAlignment = Alignment.Center) {
        BoardView(
            position = session.displayedPosition,
            bottomColor = session.myColor,
            lastMove = session.displayedMove?.move,
            interactiveColor = session.interactiveColor,
            premoveColor = session.premoveColor,
            premove = session.premove,
            onMove = session::humanPlay,
            onPremove = session::choosePremove,
            onSelect = { common.feedback.selection() },
        )
    }
    OnlinePlayerStrip(session, session.myColor, common.settings.avatarColorHex)
    StatusArea(session, services)
    MoveListView(
        moves = session.game.moves,
        firstMoveNumber = 1,
        currentPly = session.displayedPly,
        onSelect = { ply -> session.viewedPly = if (ply == session.game.moves.size) null else ply },
    )
    ActionBar(session, onResign = { confirmResign = true }, onClose = navigator::back)

    if (confirmResign) {
        val abort = session.canAbort
        AlertDialog(
            onDismissRequest = { confirmResign = false },
            containerColor = Theme.colors.surface,
            title = {
                Text(
                    stringResource(if (abort) R.string.online_abort_title else R.string.online_resign_title),
                    style = Theme.headline, color = Theme.colors.textPrimary,
                )
            },
            text = {
                Text(
                    stringResource(if (abort) R.string.online_abort_message else R.string.online_resign_message),
                    style = Theme.subheadline, color = Theme.colors.textSecondary,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmResign = false
                        services.scope.launch { session.resign() }
                    },
                    modifier = Modifier.testTag("online_resign_confirm"),
                ) {
                    Text(
                        stringResource(if (abort) R.string.online_action_abort_game else R.string.online_action_resign),
                        color = Theme.colors.danger,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmResign = false }) { Text(stringResource(R.string.online_action_continue_game)) }
            },
        )
    }

    if (session.showResult) {
        ResultSheet(
            session = session,
            services = services,
            opponentBlocked = opponentBlocked,
            onReview = {
                session.showResult = false
                session.archivedRecord?.let { navigator.openReplay(it.id) }
            },
            onReport = { showReport = true },
            onClose = {
                session.showResult = false
                navigator.back()
            },
        )
    }
    if (showReport) {
        opponent(session)?.let { user ->
            ReportSheet(
                user = user,
                gameId = session.id,
                onDone = { blocked -> if (blocked) opponentBlocked = true },
                onDismiss = { showReport = false },
            )
        }
    }
}

/** Adversaire, tel que le serveur le décrit. */
private fun opponent(session: OnlineGameSession): SocialUser? =
    session.player(session.myColor.opposite)?.let { SocialUser(id = it.id, username = it.username, avatar = it.avatar) }

/** Bandeau d'un joueur en ligne : avatar, pseudo, classement, pièces capturées et pendule. */
@Composable
private fun OnlinePlayerStrip(session: OnlineGameSession, color: PieceColor, myAvatarColor: Long) {
    val position = session.displayedPosition
    val player = session.player(color)
    PlayerStrip(
        name = player?.username ?: "…",
        color = color,
        avatarSymbol = player?.avatar ?: "person.fill",
        avatarColor = if (color == session.myColor) hexColor(myAvatarColor) else neutralAvatar,
        captured = session.capturedPieces(color.opposite),
        advantage = position.material(color) - position.material(color.opposite),
        isTurn = session.isClockRunning(color),
        remaining = session.remaining(color),
        detail = player?.takeIf { !session.isCorrespondence }?.let { "${it.rating}" },
    )
}

/** Sous l'échiquier, pour que les cases ne bougent pas sous le doigt quand la connexion tombe. */
@Composable
private fun StatusArea(session: OnlineGameSession, services: OnlineServices) {
    if (session.connection == OnlineGameSession.Connection.reconnecting && session.isActive) {
        StatusBanner(Icons.Filled.WifiOff, stringResource(R.string.online_game_reconnecting), Theme.colors.danger)
    }
    session.notice?.let { StatusBanner(Icons.Filled.Warning, it, Theme.colors.gold) }
    val countdown = session.startCountdown
    when {
        session.drawOfferedToMe -> ArenaCard(padding = 10.dp) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.online_draw_offered_to_me),
                    style = Theme.footnote.copy(fontWeight = FontWeight.SemiBold), color = Theme.colors.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                CompactButton(
                    stringResource(R.string.online_action_decline), { services.scope.launch { session.answerDraw(false) } },
                    Modifier.testTag("online_draw_decline"),
                )
                CompactButton(
                    stringResource(R.string.online_action_accept), { services.scope.launch { session.answerDraw(true) } },
                    Modifier.testTag("online_draw_accept"), prominent = true,
                )
            }
        }
        session.drawOfferedByMe -> StatusBanner(Icons.Filled.Balance, stringResource(R.string.online_draw_offered_by_me))
        countdown != null -> StatusBanner(
            Icons.Filled.HourglassEmpty,
            when {
                session.game.sideToMove != session.myColor -> stringResource(R.string.online_start_waiting_opponent, countdown)
                session.tournamentId != null -> stringResource(R.string.online_start_your_move_forfeit, countdown)
                else -> stringResource(R.string.online_start_your_move_abort, countdown)
            },
            live = false,
        )
        session.isActive && session.isCorrespondence -> StatusBanner(
            Icons.Filled.Mail,
            stringResource(
                if (session.game.sideToMove == session.myColor) R.string.online_correspondence_my_move else R.string.online_correspondence_their_move,
            ),
        )
        session.isActive && session.remote?.opponentOnline == false ->
            StatusBanner(Icons.Filled.PersonOff, stringResource(R.string.online_opponent_offline))
    }
}

@Composable
private fun StatusBanner(icon: ImageVector, text: String, tint: Color? = null, live: Boolean = true) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Theme.radiusSmall))
            .background(Theme.colors.surfaceRaised)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .then(if (live) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = tint ?: Theme.colors.textPrimary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = Theme.footnote, color = tint ?: Theme.colors.textPrimary)
    }
}

@Composable
private fun ActionBar(session: OnlineGameSession, onResign: () -> Unit, onClose: () -> Unit) {
    val services = rememberOnlineServices()
    when {
        !session.isActive -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(
                stringResource(R.string.online_action_result), { session.showResult = true },
                Modifier.weight(1f).testTag("online_result"),
            )
            PrimaryButton(stringResource(CommonR.string.action_close), onClose, Modifier.weight(1f).testTag("online_game_close"))
        }
        !session.isLive -> PrimaryButton(
            stringResource(R.string.online_action_back_to_live), { session.viewedPly = null },
            Modifier.testTag("online_back_to_live"), icon = Icons.Filled.SkipNext,
        )
        else -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(
                stringResource(R.string.online_action_offer_draw), { services.scope.launch { session.offerDraw() } },
                Modifier.weight(1f).testTag("online_draw"),
                enabled = session.game.moves.size >= 2 && !session.drawOfferedByMe && !session.drawOfferedToMe && !session.isBusy,
                icon = Icons.Filled.Balance,
            )
            SecondaryButton(
                stringResource(if (session.canAbort) R.string.online_action_abort else R.string.online_action_resign), onResign,
                Modifier.weight(1f).testTag("online_resign"),
                enabled = !session.isBusy, icon = Icons.Filled.Flag,
            )
        }
    }
}

/** Résultat d'une partie en ligne : issue, variation de classement, revanche ou ronde suivante. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ResultSheet(
    session: OnlineGameSession,
    services: OnlineServices,
    opponentBlocked: Boolean,
    onReview: () -> Unit,
    onReport: () -> Unit,
    onClose: () -> Unit,
) {
    val remote = session.remote
    // Partie de la ronde suivante, dès que le serveur l'a créée : le délai du premier coup court déjà.
    val nextRound = services.account.activeGameId?.takeIf { session.tournamentId != null && it != session.id }
    val result = session.myResult

    ModalBottomSheet(
        onDismissRequest = { session.showResult = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Theme.colors.surface,
        contentColor = Theme.colors.textPrimary,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(Theme.spacing),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                when (result) {
                    HumanResult.win -> Icons.Filled.EmojiEvents
                    HumanResult.loss -> Icons.Filled.Flag
                    HumanResult.draw -> Icons.Filled.Balance
                    null -> Icons.Filled.Cancel
                },
                contentDescription = null, tint = Theme.colors.gold, modifier = Modifier.size(40.dp),
            )
            Text(
                stringResource(
                    when (result) {
                        HumanResult.win -> R.string.online_result_win
                        HumanResult.loss -> R.string.online_result_loss
                        HumanResult.draw -> R.string.online_result_draw
                        null -> R.string.online_result_aborted
                    },
                ),
                style = Theme.title, color = Theme.colors.textPrimary,
                modifier = Modifier.testTag("online_result_title"),
            )
            Text(session.reasonText, style = Theme.subheadline, color = Theme.colors.textSecondary, textAlign = TextAlign.Center)

            val change = session.ratingChange
            val category = session.timeControl?.category
            if (change != null && category != null) {
                val delta = change.second - change.first
                Row(
                    Modifier.semantics(mergeDescendants = true) { },
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.online_result_rating, stringResource(category.nameRes)),
                        style = Theme.subheadline, color = Theme.colors.textPrimary,
                    )
                    Text(
                        "${change.first} → ${change.second}",
                        style = Theme.subheadline.copy(fontFeatureSettings = "tnum"), color = Theme.colors.textPrimary,
                    )
                    Text(
                        if (delta >= 0) "+$delta" else "−${-delta}",
                        style = Theme.subheadline.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                        color = if (delta >= 0) Theme.colors.emerald else Theme.colors.danger,
                    )
                }
            } else if (remote?.rated == false && session.tournamentId == null && remote.reason != "aborted") {
                Footnote(stringResource(R.string.online_result_casual), align = TextAlign.Center)
            }
            session.notice?.let { Footnote(it, color = Theme.colors.danger, align = TextAlign.Center) }

            when {
                nextRound != null -> {
                    Footnote(stringResource(R.string.online_result_next_round_started), color = Theme.colors.gold, align = TextAlign.Center)
                    PrimaryButton(
                        stringResource(R.string.online_action_next_round), { services.replaceGame(session.id, nextRound) },
                        Modifier.testTag("online_next_round"),
                    )
                }
                session.tournamentId != null ->
                    Footnote(stringResource(R.string.online_result_tournament_note), align = TextAlign.Center)
                !opponentBlocked && !session.isCorrespondence -> PrimaryButton(
                    stringResource(
                        when {
                            session.rematchOfferedByMe -> R.string.online_rematch_waiting
                            session.rematchOfferedToMe -> R.string.online_action_accept_rematch
                            else -> R.string.online_action_offer_rematch
                        },
                    ),
                    { services.scope.launch { session.requestRematch() } },
                    Modifier.testTag("online_rematch"),
                    enabled = !session.rematchOfferedByMe && !session.isBusy,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (session.archivedRecord != null) {
                    SecondaryButton(stringResource(R.string.online_action_review), onReview, Modifier.weight(1f).testTag("online_review"))
                }
                SecondaryButton(stringResource(CommonR.string.action_close), onClose, Modifier.weight(1f).testTag("online_result_close"))
            }
            if (remote != null) {
                TextButton(onClick = onReport, modifier = Modifier.testTag("online_report_opponent")) {
                    Text(stringResource(R.string.online_action_report_opponent), style = Theme.footnote, color = Theme.colors.textSecondary)
                }
            }
        }
    }
}
