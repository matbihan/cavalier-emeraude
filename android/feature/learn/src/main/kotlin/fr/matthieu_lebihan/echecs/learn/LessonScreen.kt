package fr.matthieu_lebihan.echecs.learn

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CheckCircleOutline
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.matthieu_lebihan.echecs.common.LocalAppNavigator
import fr.matthieu_lebihan.echecs.common.board.BoardView
import fr.matthieu_lebihan.echecs.common.data.CommonServices
import fr.matthieu_lebihan.echecs.common.design.ArenaCard
import fr.matthieu_lebihan.echecs.common.design.ArenaScrollScreen
import fr.matthieu_lebihan.echecs.common.design.EmptyState
import fr.matthieu_lebihan.echecs.common.design.PrimaryButton
import fr.matthieu_lebihan.echecs.common.design.SecondaryButton
import fr.matthieu_lebihan.echecs.common.design.Theme
import fr.matthieu_lebihan.echecs.core.LessonCatalog
import fr.matthieu_lebihan.echecs.core.LessonStep
import fr.matthieu_lebihan.echecs.core.Move
import fr.matthieu_lebihan.echecs.core.Position
import fr.matthieu_lebihan.echecs.core.Square

/** Leçon interactive : explications illustrées et exercices à résoudre sur l'échiquier. */
@Composable
internal fun LessonScreen(lessonId: String) {
    val navigator = LocalAppNavigator.current
    val lesson = LessonCatalog.lesson(lessonId)
    if (lesson == null) {
        ArenaScrollScreen(title = stringResource(R.string.learn_title), onBack = { navigator.back() }) {
            EmptyState(
                Icons.AutoMirrored.Filled.MenuBook, stringResource(R.string.learn_lesson_unknown_title),
                stringResource(R.string.learn_lesson_unknown_text),
            )
        }
        return
    }
    val training = rememberLearnServices().training
    var index by rememberSaveable(lesson.id) { mutableIntStateOf(0) }
    var finished by rememberSaveable(lesson.id) { mutableStateOf(false) }

    ArenaScrollScreen(title = lesson.title(LocalContext.current), onBack = { navigator.back() }) {
        if (finished) {
            DoneView(
                title = stringResource(R.string.learn_lesson_done), text = lesson.summary(LocalContext.current),
                buttonText = stringResource(fr.matthieu_lebihan.echecs.common.R.string.action_back), onBack = { navigator.back() },
            ) {
                SecondaryButton(stringResource(R.string.learn_lesson_review), onClick = {
                    index = 0
                    finished = false
                })
            }
        } else {
            val stepLabel = stringResource(R.string.learn_lesson_step, index + 1, lesson.steps.size)
            ProgressBar(index, lesson.steps.size, Modifier.semantics { contentDescription = stepLabel })
            val isLast = index == lesson.steps.size - 1
            key(index) {
                LessonStepView(lesson.steps[index], lesson.stepTexts(LocalContext.current, index), isLast) {
                    if (isLast) {
                        training.complete(lesson)
                        finished = true
                    } else {
                        index += 1
                    }
                }
            }
            if (index > 0) {
                TextAction(
                    stringResource(R.string.learn_lesson_prev), onClick = { index -= 1 },
                    modifier = Modifier.align(Alignment.CenterHorizontally).testTag("lesson_prev"),
                )
            }
        }
    }
}

@Composable
private fun LessonStepView(step: LessonStep, texts: StepTexts, isLast: Boolean, onContinue: () -> Unit) {
    val context = LocalContext.current
    val feedback = remember(context) { CommonServices.get(context).feedback }
    val scope = rememberCoroutineScope()
    val player = remember(step) { step.exercise?.let { LinePlayer.create(it) } }
    var showHint by rememberSaveable { mutableStateOf(false) }
    val marks = remember(step) { step.marks.mapNotNull { Square(it) }.toSet() }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (player != null) {
            BoardView(
                position = player.position, modifier = Modifier.fillMaxWidth(), bottomColor = player.solver,
                lastMove = player.lastMove, interactiveColor = player.interactiveColor, hint = player.arrow,
                marks = if (player.lastMove == null) marks else emptySet(),
                onMove = { player.play(it, scope, feedback::play) },
            )
        } else {
            val position = remember(step) { runCatching { Position(step.fen) }.getOrNull() }
            if (position != null) {
                BoardView(position = position, modifier = Modifier.fillMaxWidth(), hint = step.arrow?.let { Move(it) }, marks = marks)
            }
        }
        ArenaCard {
            Text(texts.text, style = Theme.subheadline.copy(fontSize = Theme.headline.fontSize), color = Theme.colors.textPrimary)
        }
        if (player != null) {
            ExerciseStatus(texts, player, showHint, onShowHint = { showHint = true })
        }
        PrimaryButton(
            stringResource(if (isLast) R.string.learn_lesson_finish else R.string.learn_continue), onClick = onContinue,
            modifier = Modifier.testTag("lesson_next"), enabled = player == null || player.status == LinePlayer.Status.solved,
        )
    }
}

@Composable
private fun ExerciseStatus(texts: StepTexts, player: LinePlayer, showHint: Boolean, onShowHint: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Theme.radiusSmall))
            .background(Theme.colors.surface)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val wellPlayed = stringResource(R.string.learn_well_played)
        when (player.status) {
            LinePlayer.Status.solved ->
                StatusLine(Icons.Filled.CheckCircle, texts.success ?: stringResource(R.string.learn_exact), Theme.colors.emerald)
            LinePlayer.Status.wrong -> StatusLine(Icons.Filled.Cancel, stringResource(R.string.learn_lesson_wrong), Theme.colors.danger)
            LinePlayer.Status.replying -> StatusLine(Icons.Filled.CheckCircleOutline, wellPlayed, Theme.colors.emerald)
            LinePlayer.Status.waiting ->
                if (player.solvedMoveCount > 0) {
                    StatusLine(Icons.Filled.CheckCircleOutline, wellPlayed, Theme.colors.emerald)
                } else {
                    StatusLine(Icons.Filled.TouchApp, stringResource(R.string.learn_lesson_your_turn), Theme.colors.textSecondary)
                }
        }
        if (player.status != LinePlayer.Status.solved) {
            val hint = texts.hint
            if (showHint && hint != null) Text(hint, style = Theme.footnote, color = Theme.colors.gold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (hint != null && !showHint) {
                    TextAction(stringResource(R.string.learn_hint), onShowHint, Modifier.testTag("lesson_hint"), Theme.colors.emerald)
                }
                TextAction(
                    stringResource(R.string.learn_show_solution), { player.showSolution() }, Modifier.testTag("lesson_solution"),
                    Theme.colors.emerald,
                )
            }
        }
    }
}

@Composable
private fun StatusLine(icon: ImageVector, text: String, color: Color) {
    Row(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = Theme.subheadline.copy(fontWeight = FontWeight.SemiBold), color = color)
    }
}
