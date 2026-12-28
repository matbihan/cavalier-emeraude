package fr.matthieu_lebihan.echecs.play

import android.content.Intent
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import fr.matthieu_lebihan.echecs.common.LocalAppNavigator
import fr.matthieu_lebihan.echecs.common.board.BoardView
import fr.matthieu_lebihan.echecs.common.data.CommonServices
import fr.matthieu_lebihan.echecs.common.design.ArenaScreen
import fr.matthieu_lebihan.echecs.common.design.EmptyState
import fr.matthieu_lebihan.echecs.common.design.Theme
import fr.matthieu_lebihan.echecs.common.game.MoveListView
import fr.matthieu_lebihan.echecs.common.model.SavedGame
import fr.matthieu_lebihan.echecs.common.model.reasonRes
import fr.matthieu_lebihan.echecs.common.model.titleRes
import fr.matthieu_lebihan.echecs.core.Game
import fr.matthieu_lebihan.echecs.core.PieceColor
import fr.matthieu_lebihan.echecs.core.parse
import kotlinx.coroutines.launch

/** Relit le PGN d'une partie enregistrée et rétablit son résultat ; `null` si le PGN est illisible. */
internal fun loadReplayGame(record: SavedGame): Game? {
    val game = runCatching { Game.parse(record.pgn).game }.getOrNull() ?: return null
    game.restoreOutcome(record.outcome)
    return game
}

/**
 * Destination de relecture : partie de l'historique rejouée coup par coup, avec export PGN.
 *
 * @param initialPly demi-coup affiché à l'ouverture ; par défaut, la position finale.
 * @param analysisSection section d'analyse fournie par l'hôte, sous l'échiquier.
 */
@Composable
internal fun ReplayRoute(
    gameId: String,
    initialPly: Int?,
    analysisSection: @Composable (record: SavedGame, game: Game, ply: Int, onSelectPly: (Int) -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val navigator = LocalAppNavigator.current
    val store = CommonServices.get(context).gameStore
    // La partie est retenue à l'ouverture : l'écran reste cohérent même si l'historique change ensuite.
    val record = remember(gameId) { store.game(gameId) }
    val game = remember(record) { record?.let(::loadReplayGame) }
    var flipped by rememberSaveable { mutableStateOf(false) }
    val shareTitle = stringResource(R.string.play_replay_export)

    ArenaScreen(
        title = stringResource(R.string.play_replay_title),
        onBack = navigator::back,
        actions = {
            if (record != null && game != null) {
                IconButton(onClick = { flipped = !flipped }, modifier = Modifier.testTag("replay_flip")) {
                    Icon(Icons.Filled.SwapVert, contentDescription = stringResource(R.string.play_replay_flip))
                }
                val subject = stringResource(R.string.play_replay_export_name_format, record.setup.whiteName, record.setup.blackName)
                IconButton(
                    onClick = {
                        val send = Intent(Intent.ACTION_SEND)
                            .setType("text/plain")
                            .putExtra(Intent.EXTRA_SUBJECT, subject)
                            .putExtra(Intent.EXTRA_TEXT, record.pgn)
                        context.startActivity(Intent.createChooser(send, shareTitle))
                    },
                    modifier = Modifier.testTag("replay_export"),
                ) {
                    Icon(Icons.Filled.Share, contentDescription = shareTitle)
                }
            }
        },
    ) { padding ->
        if (record == null || game == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                EmptyState(
                    Icons.Filled.Warning,
                    stringResource(R.string.play_replay_unreadable_title),
                    stringResource(R.string.play_replay_unreadable_text),
                )
            }
        } else {
            ReplayContent(record, game, initialPly, flipped, analysisSection, Modifier.padding(padding))
        }
    }
}

@Composable
private fun ReplayContent(
    record: SavedGame,
    game: Game,
    initialPly: Int?,
    flipped: Boolean,
    analysisSection: @Composable (record: SavedGame, game: Game, ply: Int, onSelectPly: (Int) -> Unit) -> Unit,
    modifier: Modifier = Modifier,
) {
    val last = game.moves.size
    var ply by rememberSaveable { mutableIntStateOf((initialPly ?: last).coerceIn(0, last)) }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val position = game.position(atPly = ply)
    val bottom = if (record.setup.opponent != null) record.setup.humanColor else PieceColor.white
    val orientation = if (flipped) bottom.opposite else bottom

    @Composable
    fun PlayerLine(color: PieceColor) {
        val advantage = position.material(of = color) - position.material(of = color.opposite)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(if (color == PieceColor.white) Color.White else Color.Black)
                    .border(1.dp, Theme.colors.border, CircleShape),
            )
            Text(
                record.setup.name(color),
                style = Theme.subheadline.copy(fontWeight = FontWeight.SemiBold),
                color = Theme.colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (advantage > 0) {
                Text("+$advantage", style = Theme.caption.copy(fontWeight = FontWeight.Bold), color = Theme.colors.gold)
            }
        }
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        // L'échiquier occupe toute la largeur en portrait ; en paysage il laisse voir les commandes.
        val boardSide = min(maxWidth, (maxHeight - 150.dp).coerceAtLeast(160.dp))
        Column(
            Modifier.fillMaxSize().verticalScroll(scroll).padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PlayerLine(orientation.opposite)
            BoardView(
                position = position,
                modifier = Modifier.size(boardSide),
                bottomColor = orientation,
                lastMove = if (ply > 0) game.moves[ply - 1].move else null,
            )
            PlayerLine(orientation)

            Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                MoveListView(
                    moves = game.moves,
                    firstMoveNumber = game.initialPosition.fullmoveNumber,
                    currentPly = ply,
                    onSelect = { ply = it },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NavButton(Icons.Filled.SkipPrevious, R.string.play_replay_start, "replay_start", enabled = ply > 0) { ply = 0 }
                    NavButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, R.string.play_replay_previous, "replay_prev", enabled = ply > 0) { ply -= 1 }
                    NavButton(Icons.AutoMirrored.Filled.KeyboardArrowRight, R.string.play_replay_next, "replay_next", enabled = ply < last) { ply += 1 }
                    NavButton(Icons.Filled.SkipNext, R.string.play_replay_end, "replay_end", enabled = ply < last) { ply = last }
                }
                val outcome = record.outcome
                if (outcome != null) {
                    Text(
                        stringResource(R.string.play_replay_outcome_format, stringResource(outcome.titleRes), stringResource(outcome.reasonRes)),
                        style = Theme.footnote,
                        color = Theme.colors.textSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                analysisSection(record, game, ply) { selected ->
                    ply = selected.coerceIn(0, last)
                    scope.launch { scroll.animateScrollTo(0) }
                }
            }
        }
    }
}

@Composable
private fun RowScope.NavButton(icon: ImageVector, @StringRes label: Int, tag: String, enabled: Boolean, onClick: () -> Unit) {
    val description = stringResource(label)
    Box(
        Modifier
            .weight(1f)
            .height(52.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(RoundedCornerShape(Theme.radiusSmall))
            .background(Theme.colors.surfaceRaised)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = Theme.colors.textPrimary)
    }
}
