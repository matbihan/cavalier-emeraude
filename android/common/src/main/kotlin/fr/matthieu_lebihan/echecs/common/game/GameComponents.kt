package fr.matthieu_lebihan.echecs.common.game

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Handshake
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.matthieu_lebihan.echecs.common.R
import fr.matthieu_lebihan.echecs.common.board.LocalBoardStyle
import fr.matthieu_lebihan.echecs.common.design.AvatarView
import fr.matthieu_lebihan.echecs.common.design.PieceView
import fr.matthieu_lebihan.echecs.common.design.PrimaryButton
import fr.matthieu_lebihan.echecs.common.design.SecondaryButton
import fr.matthieu_lebihan.echecs.common.design.Theme
import fr.matthieu_lebihan.echecs.common.design.frenchSAN
import fr.matthieu_lebihan.echecs.common.design.nameRes
import fr.matthieu_lebihan.echecs.common.model.reasonRes
import fr.matthieu_lebihan.echecs.common.model.titleRes
import fr.matthieu_lebihan.echecs.core.GameOutcome
import fr.matthieu_lebihan.echecs.core.Piece
import fr.matthieu_lebihan.echecs.core.PieceColor
import fr.matthieu_lebihan.echecs.core.PieceKind
import fr.matthieu_lebihan.echecs.core.PlayedMove
import fr.matthieu_lebihan.echecs.core.TimeControl
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor

/** Affichage d'un temps de pendule : dixièmes sous 20 s, heures au-delà d'une heure. */
fun formatClock(seconds: Double): String {
    val safe = maxOf(0.0, seconds)
    if (safe < 20) {
        val tenths = floor(safe * 10).toInt()
        return String.format(Locale.ROOT, "%d:%02d.%d", tenths / 600, (tenths / 10) % 60, tenths % 10)
    }
    val whole = ceil(safe).toInt()
    if (whole >= 86_400) return TimeControl.delayLabel(whole.toDouble())
    if (whole >= 3600) return String.format(Locale.ROOT, "%d:%02d:%02d", whole / 3600, (whole / 60) % 60, whole % 60)
    return String.format(Locale.ROOT, "%d:%02d", whole / 60, whole % 60)
}

@Composable
fun ClockLabel(seconds: Double, isActive: Boolean, modifier: Modifier = Modifier) {
    val isLow = seconds < 20
    val text = formatClock(seconds)
    val label = stringResource(R.string.clock_remaining_format, text)
    Text(
        text,
        style = Theme.number,
        color = if (isActive) Theme.colors.onAccent else Theme.colors.textPrimary,
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (isActive) (if (isLow) Theme.colors.danger else Theme.colors.emerald) else Theme.colors.surfaceRaised)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .semantics { contentDescription = label },
    )
}

/**
 * Bandeau d'un joueur : avatar, nom, pièces capturées, avantage matériel et pendule.
 *
 * @param captured pièces adverses prises par ce joueur.
 * @param advantage avantage matériel de ce joueur (affiché s'il est positif).
 * @param remaining temps restant, ou `null` sans pendule.
 * @param detail texte secondaire facultatif (classement en ligne, par exemple).
 */
@Composable
fun PlayerStrip(
    name: String,
    color: PieceColor,
    avatarSymbol: String,
    avatarColor: Color,
    captured: List<PieceKind>,
    advantage: Int,
    isTurn: Boolean,
    remaining: Double?,
    modifier: Modifier = Modifier,
    isThinking: Boolean = false,
    detail: String? = null,
) {
    val pieceStyle = LocalBoardStyle.current.pieceStyle
    Row(modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        AvatarView(avatarSymbol, avatarColor, size = 38.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    name, style = Theme.subheadline.copy(fontWeight = FontWeight.SemiBold), color = Theme.colors.textPrimary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
                if (detail != null) Text(detail, style = Theme.caption, color = Theme.colors.textSecondary, maxLines = 1)
                if (isThinking) {
                    val thinking = stringResource(R.string.computer_thinking)
                    CircularProgressIndicator(
                        Modifier.size(12.dp).semantics { contentDescription = thinking },
                        color = Theme.colors.textSecondary, strokeWidth = 2.dp,
                    )
                }
            }
            Row(Modifier.height(16.dp), verticalAlignment = Alignment.CenterVertically) {
                for (kind in captured) {
                    PieceView(Piece(color.opposite, kind), Modifier.size(15.dp).clearAndSetSemantics { }, pieceStyle)
                }
                if (advantage > 0) {
                    Text(
                        "+$advantage", style = Theme.caption.copy(fontWeight = FontWeight.Bold), color = Theme.colors.gold,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
                if (captured.isEmpty() && advantage <= 0) {
                    Text(stringResource(color.nameRes()), style = Theme.caption, color = Theme.colors.textSecondary)
                }
            }
        }
        Spacer(Modifier.width(4.dp))
        if (remaining != null) {
            ClockLabel(remaining, isTurn)
        } else if (isTurn) {
            Text(
                stringResource(R.string.to_move),
                style = Theme.caption.copy(fontWeight = FontWeight.SemiBold),
                color = Theme.colors.onAccent,
                modifier = Modifier.clip(CircleShape).background(Theme.colors.emerald).padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
    }
}

/** Historique des coups, défilant horizontalement ; toucher un coup affiche la position correspondante. */
@Composable
fun MoveListView(
    moves: List<PlayedMove>,
    firstMoveNumber: Int,
    currentPly: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scroll = rememberScrollState()
    LaunchedEffect(currentPly, moves.size, scroll.maxValue) {
        // Garde le coup affiché visible : en fin de liste, défile jusqu'au bout.
        val fraction = if (moves.isEmpty()) 0f else currentPly.toFloat() / moves.size
        scroll.animateScrollTo((scroll.maxValue * fraction).toInt())
    }
    Row(
        modifier.fillMaxWidth().height(36.dp).horizontalScroll(scroll).padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (moves.isEmpty()) {
            Text(stringResource(R.string.no_move_played), style = Theme.footnote, color = Theme.colors.textSecondary)
        }
        moves.forEachIndexed { index, played ->
            val ply = index + 1
            if (played.piece.color == PieceColor.white || index == 0) {
                Text(
                    "${firstMoveNumber + index / 2}.${if (played.piece.color == PieceColor.black) ".." else ""}",
                    style = Theme.footnote, color = Theme.colors.textSecondary, modifier = Modifier.padding(start = 4.dp),
                )
            }
            val selected = ply == currentPly
            Text(
                frenchSAN(played.san),
                style = Theme.footnote.copy(fontWeight = FontWeight.SemiBold),
                color = if (selected) Theme.colors.onAccent else Theme.colors.textPrimary,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) Theme.colors.gold else Theme.colors.surfaceRaised)
                    .clickable { onSelect(ply) }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
    }
}

/**
 * Contenu de la feuille de fin de partie.
 *
 * @param humanColor couleur du joueur s'il affrontait un adversaire (ordinateur ou en ligne), sinon `null`.
 * @param onRematch `null` masque le bouton « Revanche ».
 * @param extra contenu supplémentaire (variation de classement en ligne, par exemple).
 */
@Composable
fun GameResultContent(
    outcome: GameOutcome,
    humanColor: PieceColor?,
    onRematch: (() -> Unit)?,
    onReview: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    extra: @Composable () -> Unit = {},
) {
    val title = stringResource(outcome.titleRes)
    val reason = stringResource(outcome.reasonRes)
    val winner = outcome.winner
    val headline = when {
        humanColor == null -> title
        winner == null -> stringResource(R.string.outcome_draw)
        winner == humanColor -> stringResource(R.string.result_victory)
        else -> stringResource(R.string.result_defeat)
    }
    val icon = when {
        winner == null -> Icons.Filled.Handshake
        humanColor != null && winner != humanColor -> Icons.Filled.Flag
        else -> Icons.Filled.EmojiEvents
    }
    Column(
        modifier.fillMaxWidth().padding(Theme.spacing).testTag("game_result"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, contentDescription = null, tint = Theme.colors.gold, modifier = Modifier.padding(top = 8.dp).size(44.dp))
        Text(headline, style = Theme.title, color = Theme.colors.textPrimary)
        Text(
            if (headline == title) reason.replaceFirstChar { it.uppercase() } else "$title $reason",
            style = Theme.subheadline, color = Theme.colors.textSecondary, textAlign = TextAlign.Center,
        )
        extra()
        if (onRematch != null) PrimaryButton(stringResource(R.string.action_rematch), onRematch)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(stringResource(R.string.action_review_game), onReview, Modifier.weight(1f))
            SecondaryButton(stringResource(R.string.action_close), onClose, Modifier.weight(1f))
        }
    }
}
