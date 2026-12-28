package fr.matthieu_lebihan.echecs.learn

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.HourglassBottom
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.SelfImprovement
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fr.matthieu_lebihan.echecs.common.LocalAppNavigator
import fr.matthieu_lebihan.echecs.common.board.BoardView
import fr.matthieu_lebihan.echecs.common.data.CommonServices
import fr.matthieu_lebihan.echecs.common.design.ArenaCard
import fr.matthieu_lebihan.echecs.common.design.ArenaScrollScreen
import fr.matthieu_lebihan.echecs.common.design.EmptyState
import fr.matthieu_lebihan.echecs.common.design.PrimaryButton
import fr.matthieu_lebihan.echecs.common.design.SecondaryButton
import fr.matthieu_lebihan.echecs.common.design.SectionTitle
import fr.matthieu_lebihan.echecs.common.design.Theme
import fr.matthieu_lebihan.echecs.common.design.frenchSAN
import fr.matthieu_lebihan.echecs.core.CoachReport
import fr.matthieu_lebihan.echecs.core.Game
import fr.matthieu_lebihan.echecs.core.GamePhase
import fr.matthieu_lebihan.echecs.core.LessonCatalog
import fr.matthieu_lebihan.echecs.core.Move
import fr.matthieu_lebihan.echecs.core.PlanActivity
import fr.matthieu_lebihan.echecs.core.PlanStep
import fr.matthieu_lebihan.echecs.core.Position
import fr.matthieu_lebihan.echecs.core.PuzzleTheme
import fr.matthieu_lebihan.echecs.core.TrainingLine
import fr.matthieu_lebihan.echecs.core.Weakness

/** Carte d'accès au coach (accueil et onglet Apprendre). */
@Composable
fun CoachCard() {
    val coach = rememberLearnServices().coach
    val navigator = LocalAppNavigator.current
    val plan = coach.today.plan
    val done = plan.steps.count { coach.isDone(it) }
    val report = coach.report
    val main = report.weaknesses.firstOrNull()
    val headline = when {
        main != null -> stringResource(main.kind.titleRes)
        !report.isReliable -> stringResource(R.string.learn_coach_headline_waiting)
        else -> stringResource(R.string.learn_coach_headline_none, report.gameCount)
    }
    ArenaCard(Modifier.testTag("learn_coach"), onClick = { navigator.navigate(LearnRoutes.coach) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(Icons.Filled.SelfImprovement, container = Theme.colors.emerald, size = 48.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(stringResource(R.string.learn_coach_card_title), style = Theme.headline, color = Theme.colors.textPrimary)
                Text(headline, style = Theme.footnote, color = Theme.colors.textSecondary)
                Text(
                    pluralStringResource(R.plurals.learn_coach_card_session, done, plan.totalMinutes, done, plan.steps.size),
                    style = Theme.caption.copy(fontFeatureSettings = "tnum"),
                    color = if (coach.isSessionDone) Theme.colors.emerald else Theme.colors.gold,
                )
            }
            Spacer(Modifier.width(4.dp))
            Chevron()
        }
    }
}

@Composable
private fun percentText(value: Double?): String =
    value?.let { stringResource(R.string.learn_coach_percent, decimal(it * 100, 1)) } ?: stringResource(R.string.learn_coach_dash)

/** Coach personnel : faiblesses relevées dans les parties analysées, et séance du jour. */
@Composable
internal fun CoachScreen() {
    val services = rememberLearnServices()
    val coach = services.coach
    val navigator = LocalAppNavigator.current
    DisposableEffect(Unit) {
        services.attachCoach()
        onDispose { services.detachCoach() }
    }

    ArenaScrollScreen(title = stringResource(R.string.learn_coach_title), onBack = { navigator.back() }) {
        val report = coach.report
        ArenaCard {
            Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Stat(report.gameCount.toString(), stringResource(R.string.learn_coach_games_analyzed), Modifier.weight(1f))
                Stat(report.moveCount.toString(), stringResource(R.string.learn_coach_moves_studied), Modifier.weight(1f))
                Stat(percentText(report.averageLoss), stringResource(R.string.learn_coach_loss_per_move), Modifier.weight(1f))
            }
        }
        AnalysisCard(coach)
        Diagnosis(coach)
        Program(coach)
        Text(
            stringResource(R.string.learn_coach_footer, CoachStore.window, GameAnalysis.searchDepth),
            style = Theme.caption, color = Theme.colors.textSecondary,
        )
    }
}

@Composable
private fun Stat(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(value, style = Theme.number, color = Theme.colors.textPrimary)
        Text(label, style = Theme.caption, color = Theme.colors.textSecondary, textAlign = TextAlign.Center)
    }
}

@Composable
private fun AnalysisCard(coach: CoachStore) {
    val batch = coach.batch
    val pending = coach.pending.size
    if (batch is CoachStore.Batch.Running) {
        ArenaCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.learn_coach_batch_running, batch.game, batch.of, batch.position, batch.positions),
                    style = Theme.subheadline, color = Theme.colors.textPrimary,
                )
                ProgressBar(batch.position, maxOf(batch.positions, 1))
                TextAction(stringResource(R.string.learn_analysis_stop), { coach.cancelAnalysis() }, Modifier.testTag("coach_analysis_cancel"))
            }
        }
    } else if (pending > 0) {
        val failed = batch == CoachStore.Batch.Failed
        ArenaCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(pluralStringResource(R.plurals.learn_coach_pending, pending, pending), style = Theme.subheadline, color = Theme.colors.textPrimary)
                PrimaryButton(
                    pluralStringResource(R.plurals.learn_coach_analyze_pending, pending, pending), onClick = { coach.analyzePending() },
                    modifier = Modifier.testTag("coach_analyze"), icon = Icons.AutoMirrored.Filled.ShowChart,
                )
                Text(
                    stringResource(if (failed) R.string.learn_engine_failed else R.string.learn_coach_analysis_help),
                    style = Theme.caption, color = if (failed) Theme.colors.danger else Theme.colors.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun Notice(icon: ImageVector, tint: androidx.compose.ui.graphics.Color, text: String) {
    ArenaCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = tint)
            Spacer(Modifier.width(10.dp))
            Text(text, style = Theme.subheadline, color = Theme.colors.textPrimary)
        }
    }
}

@Composable
private fun Diagnosis(coach: CoachStore) {
    val context = LocalContext.current
    val hasGames = remember(context) { CommonServices.get(context).gameStore }.games.isNotEmpty()
    val report = coach.report
    SectionTitle(stringResource(R.string.learn_coach_weaknesses))
    if (!report.isReliable) {
        val missing = CoachReport.minimumGames - report.gameCount
        Notice(
            Icons.Filled.HourglassBottom, Theme.colors.gold,
            if (hasGames) {
                pluralStringResource(R.plurals.learn_coach_missing_games, missing, missing, CoachReport.minimumGames)
            } else {
                stringResource(R.string.learn_coach_need_games, CoachReport.minimumGames)
            },
        )
    } else if (report.weaknesses.isEmpty()) {
        Notice(Icons.Filled.Verified, Theme.colors.emerald, stringResource(R.string.learn_coach_no_weakness, report.gameCount))
    } else {
        for (weakness in report.weaknesses.take(3)) {
            WeaknessCard(weakness, report.averageLoss, coach.exercises)
        }
    }
    if (report.gameCount > 0) Phases(report)
}

@Composable
private fun Phases(report: CoachReport) {
    val scale = maxOf(report.lossByPhase.values.maxOrNull() ?: 0.0, 0.01)
    ArenaCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                stringResource(R.string.learn_coach_phase_loss), style = Theme.subheadline.copy(fontWeight = FontWeight.SemiBold),
                color = Theme.colors.textPrimary,
            )
            for (phase in GamePhase.entries) {
                val loss = report.lossByPhase[phase]
                Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(phase.titleRes), style = Theme.footnote, color = Theme.colors.textSecondary, modifier = Modifier.width(110.dp))
                    Box(Modifier.weight(1f).height(8.dp).clip(CircleShape).background(Theme.colors.surfaceRaised)) {
                        Box(
                            Modifier
                                .fillMaxWidth(((loss ?: 0.0) / scale).toFloat().coerceIn(0f, 1f))
                                .height(8.dp)
                                .clip(CircleShape)
                                .background(Theme.colors.emerald)
                        )
                    }
                    Text(
                        percentText(loss), style = Theme.footnote.copy(fontFeatureSettings = "tnum"), color = Theme.colors.textPrimary,
                        textAlign = TextAlign.End, modifier = Modifier.width(60.dp),
                    )
                }
            }
            Text(
                stringResource(
                    R.string.learn_coach_phase_help, report.movesByPhase[GamePhase.opening] ?: 0,
                    report.movesByPhase[GamePhase.middlegame] ?: 0, report.movesByPhase[GamePhase.endgame] ?: 0,
                ),
                style = Theme.caption, color = Theme.colors.textSecondary,
            )
        }
    }
}

@Composable
private fun WeaknessCard(weakness: Weakness, averageLoss: Double?, exercises: List<MistakeExercise>) {
    val context = LocalContext.current
    val navigator = LocalAppNavigator.current
    val examples = weakness.examples.take(3).mapNotNull { reference ->
        exercises.firstOrNull { it.record.id == reference.gameID && it.ply == reference.ply }
    }
    ArenaCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(weakness.kind.icon, contentDescription = null, tint = Theme.colors.gold)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(weakness.kind.titleRes), style = Theme.headline, color = Theme.colors.textPrimary)
            }
            Text(weakness.evidence(context, averageLoss), style = Theme.subheadline, color = Theme.colors.textPrimary)
            Text(stringResource(weakness.kind.adviceRes), style = Theme.footnote, color = Theme.colors.textSecondary)
            for (exercise in examples) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(Theme.radiusSmall))
                        .background(Theme.colors.surfaceRaised)
                        .clickable(role = Role.Button) { navigator.openReplay(exercise.record.id, exercise.ply + 1) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.learn_coach_example, exercise.opponentName, exercise.moveNumber, frenchSAN(exercise.playedSAN)),
                        style = Theme.footnote, color = Theme.colors.textPrimary, modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(4.dp))
                    Chevron()
                }
            }
        }
    }
}

@Composable
private fun Program(coach: CoachStore) {
    val navigator = LocalAppNavigator.current
    val plan = coach.today.plan
    fun open(step: PlanStep) {
        val activity = step.activity
        navigator.navigate(if (activity is PlanActivity.Lesson) LearnRoutes.lesson(activity.id) else LearnRoutes.coachStep(step.id))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        SectionTitle(stringResource(R.string.learn_coach_session), Modifier.weight(1f))
        Text(
            stringResource(R.string.learn_minutes, plan.totalMinutes),
            style = Theme.footnote.copy(fontFeatureSettings = "tnum"), color = Theme.colors.textSecondary,
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (step in plan.steps) {
            PlanStepRow(step, coach.progress(step), coach.target(step)) { open(step) }
        }
    }
    val next = plan.steps.firstOrNull { !coach.isDone(it) }
    if (next != null) {
        val started = plan.steps.any { coach.progress(it) > 0 }
        PrimaryButton(
            stringResource(if (started) R.string.learn_coach_resume_session else R.string.learn_coach_start_session),
            onClick = { open(next) }, modifier = Modifier.testTag("coach_start_session"),
        )
    }
    Text(
        stringResource(
            when {
                coach.isSessionDone -> R.string.learn_coach_session_done
                plan.isPersonalized -> R.string.learn_coach_session_personal
                else -> R.string.learn_coach_session_general
            }
        ),
        style = Theme.caption, color = if (coach.isSessionDone) Theme.colors.emerald else Theme.colors.textSecondary,
    )
}

@Composable
private fun PlanStepRow(step: PlanStep, progress: Int, target: Int, onClick: () -> Unit) {
    val done = progress >= target
    val minutes = stringResource(R.string.learn_minutes, step.minutes)
    val title = when (val activity = step.activity) {
        is PlanActivity.Mistakes -> pluralStringResource(R.plurals.learn_coach_step_mistakes, activity.count, activity.count)
        is PlanActivity.Lesson -> stringResource(R.string.learn_coach_step_lesson, LessonCatalog.lesson(activity.id)?.title(LocalContext.current) ?: activity.id)
        is PlanActivity.Puzzles -> activity.theme?.let {
            stringResource(R.string.learn_coach_step_puzzles_theme, activity.count, stringResource(it.titleRes))
        } ?: stringResource(R.string.learn_coach_step_puzzles, activity.count)
    }
    val detail = step.reason?.let { stringResource(R.string.learn_coach_step_reason, minutes, stringResource(it.shortNameRes)) }
        ?: stringResource(R.string.learn_coach_step_general, minutes)
    val icon = when (step.activity) {
        is PlanActivity.Mistakes -> Icons.AutoMirrored.Filled.Undo
        is PlanActivity.Lesson -> Icons.AutoMirrored.Filled.MenuBook
        is PlanActivity.Puzzles -> Icons.Filled.Extension
    }
    val doneLabel = stringResource(R.string.learn_coach_step_done)
    ArenaCard(
        Modifier.testTag("coach_step_${step.id}").semantics { if (done) stateDescription = doneLabel },
        padding = 12.dp, onClick = onClick,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(if (done) Icons.Filled.Check else icon, container = if (done) Theme.colors.emerald else Theme.colors.gold)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = Theme.subheadline.copy(fontWeight = FontWeight.SemiBold), color = Theme.colors.textPrimary)
                Text(detail, style = Theme.caption, color = Theme.colors.textSecondary)
            }
            Spacer(Modifier.width(4.dp))
            Text(
                if (target > 1) stringResource(R.string.learn_count_of, progress, target) else minutes,
                style = Theme.caption.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"), color = Theme.colors.textSecondary,
            )
        }
    }
}

/** Étape de la séance du jour désignée par son identifiant : erreurs à rejouer ou problèmes. */
@Composable
internal fun CoachStepScreen(stepId: String) {
    val coach = rememberLearnServices().coach
    val navigator = LocalAppNavigator.current
    val step = coach.today.plan.steps.firstOrNull { it.id == stepId }
    when (val activity = step?.activity) {
        is PlanActivity.Mistakes -> MistakeReviewScreen(step, activity.count)
        is PlanActivity.Puzzles -> CoachPuzzlesScreen(step, activity.theme)
        is PlanActivity.Lesson -> LessonScreen(activity.id)
        null -> ArenaScrollScreen(title = stringResource(R.string.learn_coach_title), onBack = { navigator.back() }) {
            EmptyState(
                Icons.Filled.HourglassBottom, stringResource(R.string.learn_coach_step_unknown_title),
                stringResource(R.string.learn_coach_step_unknown_text),
            )
        }
    }
}

/** Étape « rejoue tes erreurs » : retrouver, dans ses propres parties, le coup que Stockfish préférait. */
@Composable
private fun MistakeReviewScreen(step: PlanStep, count: Int) {
    val coach = rememberLearnServices().coach
    val navigator = LocalAppNavigator.current
    // Liste figée pour la durée de l'écran : revoir une erreur change l'ordre des propositions du coach.
    // Séance entamée : seules les erreurs qui restent à revoir sont proposées.
    val ids = rememberSaveable {
        val left = count - coach.progress(step)
        coach.exercises(if (left > 0) left else count).map { it.id }
    }
    val exercises = remember(ids, coach.exercises) { ids.mapNotNull { id -> coach.exercises.firstOrNull { it.id == id } } }
    var index by rememberSaveable { mutableIntStateOf(0) }

    ArenaScrollScreen(title = stringResource(R.string.learn_mistakes_title), onBack = { navigator.back() }) {
        if (index < exercises.size) {
            val exercise = exercises[index]
            val label = stringResource(R.string.learn_mistakes_progress, index + 1, exercises.size)
            ProgressBar(index, exercises.size, Modifier.semantics { contentDescription = label })
            key(exercise.id) {
                MistakeSolveView(
                    exercise, isLast = index == exercises.size - 1,
                    onReviewed = {
                        coach.markReviewed(exercise)
                        coach.advance(step)
                    },
                    onNext = { index += 1 },
                )
            }
        } else {
            DoneView(
                title = stringResource(R.string.learn_mistakes_done_title),
                text = if (exercises.isEmpty()) {
                    stringResource(R.string.learn_mistakes_none)
                } else {
                    pluralStringResource(R.plurals.learn_mistakes_done_text, exercises.size, exercises.size)
                },
                buttonText = stringResource(R.string.learn_coach_back_to_session), onBack = { navigator.back() },
            )
        }
    }
}

/** Variante du moteur en notation française, rejouée sur la position pour n'afficher que des coups légaux. */
private fun lineText(exercise: MistakeExercise): String {
    val start = runCatching { Position(exercise.fen) }.getOrNull() ?: return ""
    val game = Game(start)
    val parts = ArrayList<String>()
    for (uci in exercise.engineLine) {
        val move = Move(uci) ?: break
        val played = runCatching { game.play(move) }.getOrNull() ?: break
        parts.add(frenchSAN(played.san))
    }
    return parts.joinToString(" ")
}

@Composable
private fun MistakeSolveView(exercise: MistakeExercise, isLast: Boolean, onReviewed: () -> Unit, onNext: () -> Unit) {
    val context = LocalContext.current
    val feedback = remember(context) { CommonServices.get(context).feedback }
    val scope = rememberCoroutineScope()
    val player = remember(exercise.id) { LinePlayer.create(TrainingLine(fen = exercise.fen, moves = listOf(exercise.best))) } ?: return
    var reviewed by rememberSaveable { mutableStateOf(false) }
    fun markReviewed() {
        if (reviewed) return
        reviewed = true
        onReviewed()
    }
    LaunchedEffect(player.status) {
        if (player.status == LinePlayer.Status.solved) markReviewed()
    }
    val finished = player.status == LinePlayer.Status.solved || player.solutionShown

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                stringResource(R.string.learn_mistake_header, exercise.opponentName, exercise.moveNumber),
                style = Theme.headline, color = Theme.colors.textPrimary,
            )
            Text(
                stringResource(
                    R.string.learn_mistake_prompt, frenchSAN(exercise.playedSAN), exercise.before.label(context),
                    exercise.after.label(context), stringResource(player.solver.sideNameRes),
                ),
                style = Theme.footnote, color = Theme.colors.textSecondary,
            )
        }
        BoardView(
            position = player.position, modifier = Modifier.fillMaxWidth(), bottomColor = player.solver,
            lastMove = player.lastMove, interactiveColor = player.interactiveColor, hint = player.arrow,
            marks = setOfNotNull(player.hintSquare), onMove = { player.play(it, scope, feedback::play) },
        )
        when {
            player.status == LinePlayer.Status.solved -> StatusRow(
                Icons.Filled.CheckCircle,
                stringResource(if (player.usedHelp) R.string.learn_mistake_solved else R.string.learn_mistake_solved_first), Theme.colors.emerald,
            )
            player.arrow != null -> StatusRow(Icons.Filled.Lightbulb, stringResource(R.string.learn_mistake_arrow), Theme.colors.gold)
            player.status == LinePlayer.Status.wrong ->
                StatusRow(Icons.Filled.Cancel, stringResource(R.string.learn_mistake_wrong), Theme.colors.danger)
            else -> StatusRow(Icons.Filled.TouchApp, stringResource(R.string.learn_your_turn), Theme.colors.textSecondary)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (finished) {
                PrimaryButton(
                    stringResource(if (isLast) R.string.learn_mistake_finish else R.string.learn_mistake_next), onClick = onNext,
                    modifier = Modifier.testTag("mistake_next"),
                )
            } else {
                SecondaryButton(stringResource(R.string.learn_hint), onClick = { player.showHint() }, modifier = Modifier.weight(1f).testTag("mistake_hint"))
                SecondaryButton(
                    stringResource(R.string.learn_solution),
                    onClick = {
                        player.showSolution()
                        markReviewed()
                    },
                    modifier = Modifier.weight(1f).testTag("mistake_solution"),
                )
            }
        }
        if (finished) {
            ArenaCard(Modifier.fillMaxWidth(), padding = 12.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        stringResource(R.string.learn_mistake_line_title), style = Theme.footnote.copy(fontWeight = FontWeight.SemiBold),
                        color = Theme.colors.textPrimary,
                    )
                    Text(
                        remember(exercise.id) { lineText(exercise) }, style = Theme.footnote.copy(fontFamily = FontFamily.Monospace),
                        color = Theme.colors.textPrimary,
                    )
                }
            }
        }
        Text(
            stringResource(R.string.learn_mistake_note, exercise.engineName, exercise.depth),
            style = Theme.caption, color = Theme.colors.textSecondary,
        )
    }
}

/** Étape « problèmes » de la séance : un nombre fixé de problèmes du thème choisi par le coach. */
@Composable
private fun CoachPuzzlesScreen(step: PlanStep, theme: PuzzleTheme?) {
    val services = rememberLearnServices()
    val coach = services.coach
    val training = services.training
    val navigator = LocalAppNavigator.current
    var puzzleId by rememberSaveable { mutableStateOf<String?>(null) }
    var showDone by rememberSaveable { mutableStateOf(false) }
    val puzzle = puzzleId?.let { id -> training.puzzles.firstOrNull { it.id == id } }
    val target = coach.target(step)
    val progress = coach.progress(step)

    fun next(after: String?) {
        puzzleId = training.progress.nextPuzzle(training.puzzles, theme = theme, after = after)?.id
    }
    LaunchedEffect(Unit) {
        if (puzzleId == null && !coach.isDone(step)) next(after = null)
    }

    ArenaScrollScreen(title = stringResource(R.string.learn_coach_puzzles_title), onBack = { navigator.back() }) {
        when {
            showDone || (puzzle == null && coach.isDone(step)) -> DoneView(
                title = stringResource(R.string.learn_coach_puzzles_done_title),
                text = stringResource(R.string.learn_coach_puzzles_done_text, target),
                buttonText = stringResource(R.string.learn_coach_back_to_session), onBack = { navigator.back() },
            )
            puzzle != null -> {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        stringResource(
                            R.string.learn_coach_puzzles_progress, progress, target,
                            stringResource(theme?.titleRes ?: R.string.learn_theme_all), training.progress.level,
                        ),
                        style = Theme.footnote.copy(fontFeatureSettings = "tnum"), color = Theme.colors.textSecondary,
                    )
                    ProgressBar(progress, target)
                }
                key(puzzle.id) {
                    PuzzleSolveView(puzzle, onRecorded = { coach.advance(step) }) {
                        if (coach.isDone(step)) showDone = true else next(after = puzzle.id)
                    }
                }
            }
            else -> EmptyState(
                Icons.Filled.Extension, stringResource(R.string.learn_puzzle_none_title), stringResource(R.string.learn_puzzle_none_text),
            )
        }
    }
}
