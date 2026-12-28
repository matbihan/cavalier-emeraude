package fr.matthieu_lebihan.echecs.learn

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CheckCircleOutline
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.matthieu_lebihan.echecs.common.LocalAppNavigator
import fr.matthieu_lebihan.echecs.common.board.BoardView
import fr.matthieu_lebihan.echecs.common.data.CommonServices
import fr.matthieu_lebihan.echecs.common.design.ArenaScrollScreen
import fr.matthieu_lebihan.echecs.common.design.EmptyState
import fr.matthieu_lebihan.echecs.common.design.PrimaryButton
import fr.matthieu_lebihan.echecs.common.design.SecondaryButton
import fr.matthieu_lebihan.echecs.common.design.Theme
import fr.matthieu_lebihan.echecs.core.Puzzle
import fr.matthieu_lebihan.echecs.core.PuzzleTheme
import fr.matthieu_lebihan.echecs.core.TrainingProgress

/** Entraînement tactique : problèmes vérifiés par Stockfish, proposés selon le niveau du joueur. */
@Composable
internal fun PuzzleTrainerScreen() {
    val training = rememberLearnServices().training
    val navigator = LocalAppNavigator.current
    var themeName by rememberSaveable { mutableStateOf<String?>(null) }
    var puzzleId by rememberSaveable { mutableStateOf<String?>(null) }
    val theme = themeName?.let { PuzzleTheme(it) }
    val puzzle = puzzleId?.let { id -> training.puzzles.firstOrNull { it.id == id } }

    fun next(after: Puzzle?, inTheme: PuzzleTheme? = theme) {
        puzzleId = training.progress.nextPuzzle(training.puzzles, theme = inTheme, after = after?.id)?.id
    }
    LaunchedEffect(Unit) {
        if (puzzleId == null) next(after = null)
    }

    ArenaScrollScreen(title = stringResource(R.string.learn_puzzles_title), onBack = { navigator.back() }) {
        val pool = training.puzzles.filter { theme == null || it.theme == theme }
        val solved = pool.count { training.progress.solved.contains(it.id) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            ThemeMenu(theme) { chosen ->
                themeName = chosen?.rawValue
                next(after = null, inTheme = chosen)
            }
            Spacer(Modifier.weight(1f))
            Text(
                stringResource(R.string.learn_puzzle_header, solved, pool.size, training.progress.level),
                style = Theme.footnote.copy(fontFeatureSettings = "tnum"), color = Theme.colors.textSecondary,
            )
        }
        if (puzzle != null) {
            key(puzzle.id) {
                PuzzleSolveView(puzzle, onNext = { next(after = puzzle) })
            }
        } else {
            EmptyState(Icons.Filled.Extension, stringResource(R.string.learn_puzzle_none_title), stringResource(R.string.learn_puzzle_none_text))
        }
    }
}

@Composable
private fun ThemeMenu(theme: PuzzleTheme?, onSelect: (PuzzleTheme?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }, modifier = Modifier.testTag("puzzle_theme")) {
            Icon(Icons.Filled.FilterList, contentDescription = stringResource(R.string.learn_theme), modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                stringResource(theme?.titleRes ?: R.string.learn_theme_all),
                style = Theme.subheadline.copy(fontWeight = FontWeight.SemiBold),
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (option in listOf<PuzzleTheme?>(null) + PuzzleTheme.entries) {
                DropdownMenuItem(
                    text = { Text(stringResource(option?.titleRes ?: R.string.learn_theme_all)) },
                    onClick = {
                        open = false
                        if (option != theme) onSelect(option)
                    },
                    trailingIcon = {
                        if (option == theme) Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Theme.colors.emerald)
                    },
                )
            }
        }
    }
}

/**
 * Résolution d'un problème.
 * @param onRecorded appelé une fois, quand le problème est résolu ou sa solution affichée.
 */
@Composable
internal fun PuzzleSolveView(puzzle: Puzzle, onRecorded: () -> Unit = {}, onNext: () -> Unit) {
    val context = LocalContext.current
    val feedback = remember(context) { CommonServices.get(context).feedback }
    val training = rememberLearnServices().training
    val scope = rememberCoroutineScope()
    var attempt by remember { mutableIntStateOf(0) }
    val player = remember(puzzle.id, attempt) { LinePlayer.create(puzzle.line) } ?: return
    var recorded by rememberSaveable { mutableStateOf(false) }
    val solvedBefore = rememberSaveable { training.progress.solved.contains(puzzle.id) }
    val currentOnRecorded by rememberUpdatedState(onRecorded)

    fun record(result: TrainingProgress.PuzzleResult) {
        if (recorded) return
        recorded = true
        training.record(puzzle, result)
        currentOnRecorded()
    }
    LaunchedEffect(player, player.status) {
        if (player.status == LinePlayer.Status.solved) {
            record(if (player.usedHelp) TrainingProgress.PuzzleResult.withHelp else TrainingProgress.PuzzleResult.firstTry)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(prompt(puzzle, player), style = Theme.headline, color = Theme.colors.textPrimary)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.learn_puzzle_meta, stringResource(puzzle.theme.titleRes), puzzle.level),
                    style = Theme.footnote, color = Theme.colors.textSecondary,
                )
                if (solvedBefore) {
                    Text(" · ", style = Theme.footnote, color = Theme.colors.textSecondary)
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Theme.colors.emerald, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.learn_puzzle_already), style = Theme.footnote, color = Theme.colors.emerald)
                }
            }
        }

        BoardView(
            position = player.position, modifier = Modifier.fillMaxWidth(), bottomColor = player.solver,
            lastMove = player.lastMove, interactiveColor = player.interactiveColor, hint = player.arrow,
            marks = setOfNotNull(player.hintSquare), onMove = { player.play(it, scope, feedback::play) },
        )

        PuzzleStatus(player)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (player.status == LinePlayer.Status.solved || player.solutionShown) {
                SecondaryButton(
                    stringResource(R.string.learn_puzzle_retry), onClick = { attempt += 1 },
                    modifier = Modifier.weight(1f).testTag("puzzle_retry"),
                )
                PrimaryButton(stringResource(R.string.learn_puzzle_next), onClick = onNext, modifier = Modifier.weight(2f).testTag("puzzle_next"))
            } else {
                SecondaryButton(stringResource(R.string.learn_hint), onClick = { player.showHint() }, modifier = Modifier.weight(1f).testTag("puzzle_hint"))
                SecondaryButton(
                    stringResource(R.string.learn_solution),
                    onClick = {
                        player.showSolution()
                        record(TrainingProgress.PuzzleResult.revealed)
                    },
                    modifier = Modifier.weight(1f).testTag("puzzle_solution"),
                )
                SecondaryButton(stringResource(R.string.learn_skip), onClick = onNext, modifier = Modifier.weight(1f).testTag("puzzle_skip"))
            }
        }
        Text(stringResource(R.string.learn_puzzle_note), style = Theme.caption, color = Theme.colors.textSecondary)
    }
}

@Composable
private fun prompt(puzzle: Puzzle, player: LinePlayer): String {
    val side = stringResource(player.solver.sideNameRes)
    val length = puzzle.theme.mateLength
    return when {
        length == 1 -> stringResource(R.string.learn_puzzle_prompt_mate1, side)
        length != null -> stringResource(R.string.learn_puzzle_prompt_mate, side, length)
        player.solverMoveCount == 1 -> stringResource(R.string.learn_puzzle_prompt_win1, side)
        else -> stringResource(R.string.learn_puzzle_prompt_win, side, player.solverMoveCount)
    }
}

@Composable
private fun PuzzleStatus(player: LinePlayer) {
    when (player.status) {
        LinePlayer.Status.solved -> StatusRow(
            Icons.Filled.CheckCircle,
            stringResource(if (player.usedHelp) R.string.learn_puzzle_solved else R.string.learn_puzzle_solved_first), Theme.colors.emerald,
        )
        LinePlayer.Status.wrong -> StatusRow(Icons.Filled.Cancel, stringResource(R.string.learn_puzzle_wrong), Theme.colors.danger)
        LinePlayer.Status.replying -> StatusRow(Icons.Filled.CheckCircleOutline, stringResource(R.string.learn_well_played), Theme.colors.emerald)
        LinePlayer.Status.waiting -> when {
            player.arrow != null -> StatusRow(Icons.Filled.Lightbulb, stringResource(R.string.learn_puzzle_arrow), Theme.colors.gold)
            player.solvedMoveCount > 0 -> StatusRow(
                Icons.Filled.CheckCircleOutline,
                stringResource(R.string.learn_puzzle_continue, player.solvedMoveCount + 1, player.solverMoveCount), Theme.colors.emerald,
            )
            else -> StatusRow(Icons.Filled.TouchApp, stringResource(R.string.learn_your_turn), Theme.colors.textSecondary)
        }
    }
}
