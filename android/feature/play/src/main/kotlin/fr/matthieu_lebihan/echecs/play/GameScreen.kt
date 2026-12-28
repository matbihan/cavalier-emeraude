package fr.matthieu_lebihan.echecs.play

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Help
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Dangerous
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Handshake
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Warning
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.lifecycle.compose.LifecycleResumeEffect
import fr.matthieu_lebihan.echecs.common.LocalAppNavigator
import fr.matthieu_lebihan.echecs.common.board.BoardView
import fr.matthieu_lebihan.echecs.common.data.AppSettings
import fr.matthieu_lebihan.echecs.common.data.CommonServices
import fr.matthieu_lebihan.echecs.common.design.ArenaCard
import fr.matthieu_lebihan.echecs.common.design.PrimaryButton
import fr.matthieu_lebihan.echecs.common.design.SecondaryButton
import fr.matthieu_lebihan.echecs.common.design.Theme
import fr.matthieu_lebihan.echecs.common.design.hexColor
import fr.matthieu_lebihan.echecs.common.design.nameRes
import fr.matthieu_lebihan.echecs.common.game.GameResultContent
import fr.matthieu_lebihan.echecs.common.game.MoveListView
import fr.matthieu_lebihan.echecs.common.game.PlayerStrip
import fr.matthieu_lebihan.echecs.common.model.displayLabel
import fr.matthieu_lebihan.echecs.core.DrawReason
import fr.matthieu_lebihan.echecs.core.MoveQuality
import fr.matthieu_lebihan.echecs.core.PieceColor
import java.util.Locale
import fr.matthieu_lebihan.echecs.common.R as CommonR

/**
 * Destination [PlayRoutes.game] : affiche la partie active, met ses pendules en pause quand l'écran
 * quitte le premier plan et la ferme au retour arrière (elle reste sauvegardée si elle n'est pas terminée).
 */
@Composable
internal fun GameRoute() {
    val context = LocalContext.current
    val services = remember { PlayServices.get(context) }
    val settings = remember { CommonServices.get(context).settings }
    val navigator = LocalAppNavigator.current

    // La dernière partie reste affichée pendant la transition de fermeture ; une revanche la remplace.
    val active = services.activeSession
    var shown by remember { mutableStateOf(active) }
    LaunchedEffect(active) {
        if (active != null) shown = active
    }
    val session = shown
    if (session == null) {
        // Écran recréé sans partie en mémoire (processus relancé) : la partie sauvegardée est reprise, sinon retour.
        LaunchedEffect(Unit) {
            if (!services.resume()) navigator.back()
        }
        Box(Modifier.fillMaxSize().background(Theme.colors.background))
        return
    }

    var leaving by remember { mutableStateOf(false) }
    val close = {
        if (!leaving) {
            leaving = true
            services.close()
            navigator.back()
        }
    }
    BackHandler(onBack = close)
    LifecycleResumeEffect(session) {
        session.setActive(true)
        onPauseOrDispose { session.setActive(false) }
    }

    GameScreen(
        session = session,
        settings = settings,
        onClose = close,
        onRematch = { navigator.startGame(session.setup.rematch) },
        onReview = {
            session.showResult = false
            navigator.openReplay(session.id)
        },
    )
}

/** Hauteur réservée à tout ce qui entoure l'échiquier ; il rétrécit si l'écran est plus petit. */
private val reservedHeightAgainstComputer = 410.dp
private val reservedHeightLocal = 340.dp

/** Écran de partie : joueurs, pendules, échiquier, historique des coups et actions. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GameScreen(
    session: GameSession,
    settings: AppSettings,
    onClose: () -> Unit,
    onRematch: () -> Unit,
    onReview: () -> Unit,
) {
    val setup = session.setup
    val opponent = setup.opponent
    val isAgainstComputer = opponent != null
    var flipped by rememberSaveable(session.id) { mutableStateOf(false) }
    var confirmResign by remember(session) { mutableStateOf(false) }
    var confirmDraw by remember(session) { mutableStateOf(false) }

    val game = session.game
    val position = session.displayedPosition
    val bottom = if (flipped) session.bottomColor.opposite else session.bottomColor

    @Composable
    fun Strip(color: PieceColor) {
        val isComputer = opponent != null && color != setup.humanColor
        val avatarSymbol: String
        val avatarColor: Color
        when {
            isComputer -> {
                avatarSymbol = opponent.symbol
                avatarColor = opponent.color
            }
            opponent != null -> {
                avatarSymbol = settings.avatarSymbol
                avatarColor = hexColor(settings.avatarColorHex)
            }
            else -> {
                avatarSymbol = "person.fill"
                avatarColor = hexColor(if (color == PieceColor.white) 0x9AA3BF else 0x3D4C7D)
            }
        }
        PlayerStrip(
            name = setup.name(color),
            color = color,
            avatarSymbol = avatarSymbol,
            avatarColor = avatarColor,
            captured = game.capturedPieces(of = color.opposite, upToPly = session.displayedPly),
            advantage = position.material(of = color) - position.material(of = color.opposite),
            isTurn = !game.isOver && game.sideToMove == color,
            remaining = session.remaining(color),
            modifier = Modifier.padding(horizontal = 8.dp),
            isThinking = isComputer && session.isThinking,
        )
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Theme.colors.background)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        val reserved = if (isAgainstComputer) reservedHeightAgainstComputer else reservedHeightLocal
        val boardSide = min(maxWidth, maxHeight - reserved).coerceAtLeast(160.dp)

        Column(
            Modifier.fillMaxSize().padding(bottom = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Header(
                title = stringResource(if (isAgainstComputer) R.string.play_computer_title else R.string.play_local_game),
                subtitle = setup.timeControl.displayLabel(LocalContext.current),
                onClose = onClose,
                onFlip = { flipped = !flipped },
            )
            Strip(bottom.opposite)
            val message = session.opponentMessage
            if (message != null && isAgainstComputer) OpponentBubble(message.text())
            BoardView(
                position = position,
                modifier = Modifier.size(boardSide),
                bottomColor = bottom,
                lastMove = session.displayedMove?.move,
                interactiveColor = session.interactiveColor,
                premoveColor = session.premoveColor,
                premove = session.premove,
                hint = if (session.isLive) session.hint else null,
                threatened = session.threatenedSquares,
                onMove = session::humanPlay,
                onPremove = session::setPremove,
                onSelect = session::noteSelection,
            )
            Strip(bottom)
            MoveListView(
                moves = game.moves,
                firstMoveNumber = game.initialPosition.fullmoveNumber,
                currentPly = session.displayedPly,
                onSelect = { ply -> session.viewedPly = if (ply == game.moves.size) null else ply },
                modifier = Modifier.padding(horizontal = 12.dp),
            )
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val feedback = session.moveFeedback
                AnimatedVisibility(visible = feedback != null && session.isLive, enter = fadeIn(), exit = fadeOut()) {
                    if (feedback != null) FeedbackCard(feedback)
                }
                val claim = game.claimableDraw
                if (claim != null && session.interactiveColor != null) {
                    SecondaryButton(
                        stringResource(if (claim == DrawReason.threefoldRepetition) R.string.play_game_claim_threefold else R.string.play_game_claim_fifty),
                        onClick = session::claimDraw,
                        modifier = Modifier.testTag("game_claim_draw"),
                        icon = Icons.Filled.DragHandle,
                    )
                }
            }
            ActionBar(
                session = session,
                onRematch = onRematch,
                onResign = { confirmResign = true },
                onDraw = { if (isAgainstComputer) session.offerDrawToComputer() else confirmDraw = true },
            )
        }
    }

    if (confirmResign) {
        val resigning = if (isAgainstComputer) setup.humanColor else game.sideToMove
        ConfirmDialog(
            title = if (isAgainstComputer) {
                stringResource(R.string.play_game_resign_title)
            } else {
                stringResource(R.string.play_game_resign_side_title_format, stringResource(resigning.nameRes()))
            },
            confirm = stringResource(R.string.play_game_resign_confirm),
            dismiss = stringResource(R.string.play_game_resign_cancel),
            destructive = true,
            onConfirm = {
                confirmResign = false
                session.resign(resigning)
            },
            onDismiss = { confirmResign = false },
        )
    }
    if (confirmDraw) {
        ConfirmDialog(
            title = stringResource(R.string.play_game_draw_title),
            confirm = stringResource(R.string.play_game_draw_confirm),
            dismiss = stringResource(R.string.play_game_draw_cancel),
            destructive = false,
            onConfirm = {
                confirmDraw = false
                session.agreeToDraw()
            },
            onDismiss = { confirmDraw = false },
        )
    }

    val outcome = game.outcome
    if (session.showResult && outcome != null) {
        ModalBottomSheet(
            onDismissRequest = { session.showResult = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Theme.colors.surface,
        ) {
            GameResultContent(
                outcome = outcome,
                humanColor = if (isAgainstComputer) setup.humanColor else null,
                onRematch = onRematch,
                onReview = onReview,
                onClose = onClose,
                modifier = Modifier.padding(bottom = Theme.spacing),
            )
        }
    }
}

@Composable
private fun Header(title: String, subtitle: String, onClose: () -> Unit, onFlip: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundIconButton(Icons.Filled.KeyboardArrowDown, stringResource(R.string.play_game_close), onClose, Modifier.testTag("game_close"))
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = Theme.headline, color = Theme.colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = Theme.caption, color = Theme.colors.textSecondary, maxLines = 1)
        }
        RoundIconButton(Icons.Filled.SwapVert, stringResource(R.string.play_game_flip), onFlip, Modifier.testTag("game_flip"))
    }
}

@Composable
private fun RoundIconButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(Theme.colors.surfaceRaised)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = Theme.colors.textPrimary)
    }
}

@Composable
private fun OpponentBubble(text: String) {
    Text(
        text,
        style = Theme.footnote,
        color = Theme.colors.textPrimary,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .padding(horizontal = 12.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(Theme.radiusSmall))
            .background(Theme.colors.surfaceRaised)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

@Composable
private fun ActionBar(session: GameSession, onRematch: () -> Unit, onResign: () -> Unit, onDraw: () -> Unit) {
    val isAgainstComputer = session.isAgainstComputer
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        when {
            session.game.isOver -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton(
                    stringResource(R.string.play_game_result),
                    onClick = { session.showResult = true },
                    modifier = Modifier.weight(1f).testTag("game_show_result"),
                )
                PrimaryButton(stringResource(CommonR.string.action_rematch), onRematch, Modifier.weight(1f).testTag("game_rematch"))
            }

            !session.isLive -> PrimaryButton(
                stringResource(R.string.play_game_back_to_live),
                onClick = { session.viewedPly = null },
                modifier = Modifier.testTag("game_back_to_live"),
                icon = Icons.Filled.SkipNext,
            )

            else -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(R.string.play_game_undo, Icons.AutoMirrored.Filled.Undo, "game_undo", enabled = session.canUndo, onClick = session::undo)
                if (isAgainstComputer && session.setup.assists.hints) {
                    ActionButton(
                        R.string.play_game_hint, Icons.Filled.Lightbulb, "game_hint",
                        enabled = session.canUseHint && !session.isLoadingHint,
                        busy = session.isLoadingHint,
                        onClick = session::requestHint,
                    )
                }
                if (session.canShowThreats) {
                    ActionButton(
                        R.string.play_game_threats, Icons.Filled.Shield, "game_threats",
                        enabled = true,
                        on = session.showThreats,
                        onClick = { session.showThreats = !session.showThreats },
                    )
                }
                ActionButton(
                    R.string.play_game_draw, Icons.Filled.Handshake, "game_draw",
                    enabled = session.interactiveColor != null && !session.isConsideringDraw,
                    busy = session.isConsideringDraw,
                    onClick = onDraw,
                )
                ActionButton(R.string.play_game_resign, Icons.Filled.Flag, "game_resign", enabled = true, onClick = onResign)
            }
        }
    }
}

@Composable
private fun RowScope.ActionButton(
    @StringRes title: Int,
    icon: ImageVector,
    tag: String,
    enabled: Boolean,
    on: Boolean = false,
    busy: Boolean = false,
    onClick: () -> Unit,
) {
    val content = if (on) Theme.colors.onAccent else Theme.colors.textPrimary
    Column(
        Modifier
            .weight(1f)
            .defaultMinSize(minHeight = 52.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(RoundedCornerShape(Theme.radiusSmall))
            .background(if (on) Theme.colors.emerald else Theme.colors.surfaceRaised)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { selected = on }
            .testTag(tag)
            .padding(vertical = 6.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Box(Modifier.height(20.dp), contentAlignment = Alignment.Center) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(16.dp), color = content, strokeWidth = 2.dp)
            } else {
                Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(20.dp))
            }
        }
        Text(
            stringResource(title),
            style = Theme.caption2.copy(fontWeight = FontWeight.SemiBold),
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Explication chiffrée du dernier coup du joueur : tout ce qui est affiché vient de Stockfish. */
@Composable
private fun FeedbackCard(feedback: MoveFeedback) {
    val color = feedback.grade.color()
    ArenaCard(Modifier.testTag("game_feedback"), padding = 10.dp) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(feedback.grade.icon(), contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(feedback.title(), style = Theme.subheadline.copy(fontWeight = FontWeight.Bold), color = color)
                Text(feedback.message(), style = Theme.footnote, color = Theme.colors.textPrimary)
                if (feedback.bestSAN != null && feedback.bestLine.size > 1) {
                    Text(
                        stringResource(R.string.play_feedback_line_format, feedback.depth, feedback.bestLine.joinToString(" ")),
                        style = Theme.caption,
                        color = Theme.colors.textSecondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun ConfirmDialog(
    title: String,
    confirm: String,
    dismiss: String,
    destructive: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = Theme.headline) },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.testTag("dialog_confirm")) {
                Text(confirm, color = if (destructive) Theme.colors.danger else Theme.colors.emerald)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("dialog_dismiss")) {
                Text(dismiss, color = Theme.colors.textPrimary)
            }
        },
        containerColor = Theme.colors.surface,
        titleContentColor = Theme.colors.textPrimary,
    )
}

// Textes et couleurs

@Composable
private fun GameMessage.text(): String = stringResource(id, *args.toTypedArray())

@StringRes
private fun MoveQuality.titleRes(): Int = when (this) {
    MoveQuality.excellent -> R.string.play_grade_excellent
    MoveQuality.good -> R.string.play_grade_good
    MoveQuality.inaccuracy -> R.string.play_grade_inaccuracy
    MoveQuality.mistake -> R.string.play_grade_mistake
    MoveQuality.blunder -> R.string.play_grade_blunder
}

@Composable
private fun MoveQuality.color(): Color = when (this) {
    MoveQuality.excellent -> Theme.colors.emerald
    MoveQuality.good -> Theme.colors.textSecondary
    MoveQuality.inaccuracy -> Theme.colors.gold
    MoveQuality.mistake -> hexColor(0xE0803A)
    MoveQuality.blunder -> Theme.colors.danger
}

private fun MoveQuality.icon(): ImageVector = when (this) {
    MoveQuality.excellent -> Icons.Filled.Star
    MoveQuality.good -> Icons.Filled.CheckCircle
    MoveQuality.inaccuracy -> Icons.AutoMirrored.Filled.Help
    MoveQuality.mistake -> Icons.Filled.Warning
    MoveQuality.blunder -> Icons.Filled.Dangerous
}

@Composable
private fun MoveFeedback.title(): String =
    stringResource(if (isCostlyInDecidedPosition) R.string.play_feedback_decided_title else grade.titleRes())

@Composable
private fun MoveFeedback.message(): String {
    val loss = String.format(Locale.getDefault(), "%.1f", pawnLoss)
    val best = bestSAN.orEmpty()
    return when (messageKind) {
        MoveFeedback.MessageKind.firstChoice -> stringResource(R.string.play_feedback_first_choice_format, playedSAN)
        MoveFeedback.MessageKind.decided -> stringResource(R.string.play_feedback_decided_format, playedSAN, loss, best)
        MoveFeedback.MessageKind.close -> stringResource(R.string.play_feedback_close_format, playedSAN, best)
        MoveFeedback.MessageKind.costly -> stringResource(R.string.play_feedback_costly_format, playedSAN, loss, best)
    }
}
