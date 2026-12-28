package fr.matthieu_lebihan.echecs.learn

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.matthieu_lebihan.echecs.common.design.ArenaCard
import fr.matthieu_lebihan.echecs.common.design.PrimaryButton
import fr.matthieu_lebihan.echecs.common.design.SecondaryButton
import fr.matthieu_lebihan.echecs.common.design.Theme
import fr.matthieu_lebihan.echecs.common.design.frenchSAN
import fr.matthieu_lebihan.echecs.common.model.GameSetup
import fr.matthieu_lebihan.echecs.common.model.SavedGame
import fr.matthieu_lebihan.echecs.core.Game
import fr.matthieu_lebihan.echecs.core.GameReview
import fr.matthieu_lebihan.echecs.core.Move
import fr.matthieu_lebihan.echecs.core.MoveQuality
import fr.matthieu_lebihan.echecs.core.MoveReview
import fr.matthieu_lebihan.echecs.core.PieceColor
import fr.matthieu_lebihan.echecs.core.SideSummary
import kotlin.math.roundToInt

/**
 * Bloc d'analyse de l'écran de relecture : lance l'analyse de la partie par Stockfish, en montre l'avancement,
 * puis la courbe d'évaluation, le commentaire du coup affiché, le bilan et les coups clés.
 *
 * @param ply position affichée par la relecture (0 = position de départ).
 * @param onSelectPly demande à la relecture d'afficher une autre position.
 */
@Composable
fun AnalysisSection(record: SavedGame, game: Game, ply: Int, onSelectPly: (Int) -> Unit) {
    if (game.moves.isEmpty()) return
    val services = rememberLearnServices()
    val analyzer = services.analyzer
    val positions = game.moves.size + 1
    DisposableEffect(record.id, positions) {
        services.attachAnalysis(record.id, positions)
        onDispose { services.detachAnalysis() }
    }
    if (analyzer.gameId != record.id) return

    val analysis = analyzer.analysis?.takeIf { it.evaluations.size == positions && it.lines.size >= game.moves.size }
    if (analysis != null) {
        AnalysisPanel(game, analysis, record.setup, ply.coerceIn(0, positions - 1), onSelectPly)
        return
    }
    ArenaCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (val phase = analyzer.phase) {
                is GameAnalyzer.Phase.Running -> {
                    Text(
                        stringResource(R.string.learn_analysis_running, minOf(phase.done + 1, phase.total), phase.total),
                        style = Theme.subheadline, color = Theme.colors.textPrimary,
                    )
                    ProgressBar(phase.done, phase.total)
                    SecondaryButton(
                        stringResource(R.string.learn_analysis_stop), onClick = { analyzer.cancel() },
                        modifier = Modifier.testTag("analysis_cancel"), icon = Icons.Filled.Close,
                    )
                }
                else -> {
                    if (phase == GameAnalyzer.Phase.Failed) {
                        Text(
                            stringResource(R.string.learn_engine_failed), style = Theme.subheadline, color = Theme.colors.danger,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    } else {
                        Text(stringResource(R.string.learn_analysis_intro), style = Theme.subheadline, color = Theme.colors.textSecondary)
                    }
                    PrimaryButton(
                        stringResource(R.string.learn_analysis_start), onClick = { analyzer.start(game, record.id) },
                        modifier = Modifier.testTag("analysis_start"), icon = Icons.AutoMirrored.Filled.ShowChart,
                    )
                }
            }
        }
    }
}

/** Numéro d'un coup tel qu'on l'écrit sur une feuille de partie : « 12. » pour les Blancs, « 12… » pour les Noirs. */
private fun moveNumber(game: Game, index: Int): String {
    val first = game.initialPosition.fullmoveNumber
    val offset = if (game.initialPosition.sideToMove == PieceColor.white) index else index + 1
    return "${first + offset / 2}${if (offset % 2 == 0) "." else "…"}"
}

/** Variante du moteur pour la position précédant le coup `index`, en notation française. */
private fun engineLine(game: Game, analysis: GameAnalysis, index: Int): List<String> {
    val replay = Game(game.position(atPly = index))
    val line = ArrayList<String>()
    for (uci in analysis.lines[index].take(5)) {
        val move = Move(uci) ?: break
        val step = runCatching { replay.play(move) }.getOrNull() ?: break
        line.add(frenchSAN(step.san))
    }
    return line
}

/** Résultat d'une analyse : courbe d'évaluation, commentaire du coup affiché, bilan et coups clés. */
@Composable
private fun AnalysisPanel(game: Game, analysis: GameAnalysis, setup: GameSetup, ply: Int, onSelectPly: (Int) -> Unit) {
    val context = LocalContext.current
    val review = remember(game, analysis) { analysis.review(game) }
    val keyMoments = remember(review) { review.keyMoments() }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ArenaCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.learn_analysis_chart), style = Theme.headline, color = Theme.colors.textPrimary, modifier = Modifier.weight(1f))
                    Text(
                        analysis.evaluations[ply].label(context),
                        style = Theme.subheadline.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                        color = Theme.colors.textSecondary,
                    )
                }
                EvaluationChart(analysis, keyMoments, ply, onSelectPly)
                Text(stringResource(R.string.learn_analysis_chart_help), style = Theme.caption, color = Theme.colors.textSecondary)
            }
        }
        if (ply > 0) MoveCard(game, analysis, review, ply - 1)
        SummaryCard(review, setup)
        KeyMomentsCard(game, analysis, setup, keyMoments, onSelectPly)
        Text(
            stringResource(R.string.learn_analysis_footer, analysis.engineName, analysis.depth),
            style = Theme.caption, color = Theme.colors.textSecondary,
        )
    }
}

@Composable
private fun MoveCard(game: Game, analysis: GameAnalysis, review: GameReview, index: Int) {
    val move = review.moves[index]
    val line = remember(game, analysis, index) { engineLine(game, analysis, index) }
    ArenaCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(move.quality.icon, contentDescription = null, tint = move.quality.color, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(
                        R.string.learn_analysis_move_title, moveNumber(game, index), frenchSAN(game.moves[index].san),
                        stringResource(move.quality.titleRes),
                    ),
                    style = Theme.headline, color = Theme.colors.textPrimary,
                )
            }
            if (move.isBest) {
                Text(stringResource(R.string.learn_analysis_best), style = Theme.subheadline, color = Theme.colors.textPrimary)
            } else if (line.isNotEmpty()) {
                Text(stringResource(R.string.learn_analysis_preferred, line.first()), style = Theme.subheadline, color = Theme.colors.textPrimary)
                if (line.size > 1) {
                    Text(
                        stringResource(R.string.learn_analysis_line, line.joinToString(" "), analysis.depth),
                        style = Theme.subheadline, color = Theme.colors.textSecondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun SummaryCard(review: GameReview, setup: GameSetup) {
    val white = review.summary(PieceColor.white)
    val black = review.summary(PieceColor.black)
    ArenaCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.learn_analysis_summary), style = Theme.headline, color = Theme.colors.textPrimary)
            SummaryRow(
                label = { Spacer(Modifier.weight(1f)) }, white = setup.whiteName, black = setup.blackName, header = true,
            )
            SummaryRow(
                label = {
                    Text(
                        stringResource(R.string.learn_analysis_avg_loss), style = Theme.subheadline, color = Theme.colors.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                },
                white = loss(white), black = loss(black),
            )
            HorizontalDivider(color = Theme.colors.border)
            for (quality in MoveQuality.entries) {
                SummaryRow(
                    label = {
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            Icon(quality.icon, contentDescription = null, tint = quality.color, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(quality.titleRes), style = Theme.subheadline, color = Theme.colors.textPrimary)
                        }
                    },
                    white = white.count(quality).toString(), black = black.count(quality).toString(),
                )
            }
        }
    }
}

@Composable
private fun loss(summary: SideSummary): String =
    summary.averageCentipawnLoss?.let { it.roundToInt().toString() } ?: stringResource(R.string.learn_none)

@Composable
private fun SummaryRow(label: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit, white: String, black: String, header: Boolean = false) {
    val style = if (header) Theme.caption.copy(fontWeight = FontWeight.SemiBold) else Theme.subheadline.copy(fontFeatureSettings = "tnum")
    val color = if (header) Theme.colors.textSecondary else Theme.colors.textPrimary
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        label()
        for (value in listOf(white, black)) {
            Text(
                value, style = style, color = color, textAlign = TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.width(76.dp),
            )
        }
    }
}

@Composable
private fun KeyMomentsCard(game: Game, analysis: GameAnalysis, setup: GameSetup, moments: List<MoveReview>, onSelectPly: (Int) -> Unit) {
    val context = LocalContext.current
    ArenaCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.learn_analysis_key_moves), style = Theme.headline, color = Theme.colors.textPrimary)
            if (moments.isEmpty()) {
                Text(stringResource(R.string.learn_analysis_no_key), style = Theme.subheadline, color = Theme.colors.textSecondary)
            }
            for (moment in moments) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clickable(role = Role.Button) { onSelectPly(moment.ply + 1) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(moment.quality.icon, contentDescription = null, tint = moment.quality.color, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            stringResource(R.string.learn_analysis_key_title, moveNumber(game, moment.ply), frenchSAN(game.moves[moment.ply].san)),
                            style = Theme.subheadline.copy(fontWeight = FontWeight.SemiBold), color = Theme.colors.textPrimary,
                        )
                        Text(
                            stringResource(
                                R.string.learn_analysis_key_detail, stringResource(moment.quality.titleRes), setup.name(moment.mover),
                                analysis.evaluations[moment.ply].label(context), analysis.evaluations[moment.ply + 1].label(context),
                            ),
                            style = Theme.caption, color = Theme.colors.textSecondary,
                        )
                    }
                    Chevron()
                }
            }
        }
    }
}

/** Évaluation au fil de la partie, en pions du point de vue des Blancs, bornée à ±10. Dessinée au `Canvas`. */
@Composable
private fun EvaluationChart(analysis: GameAnalysis, keyMoments: List<MoveReview>, ply: Int, onSelectPly: (Int) -> Unit) {
    val context = LocalContext.current
    val last = analysis.evaluations.size - 1
    val pawns = remember(analysis) { analysis.evaluations.map { it.centipawns(limit = 1000) / 100f } }
    val measurer = rememberTextMeasurer()
    val labelStyle = Theme.caption2.copy(color = Theme.colors.textSecondary)
    val lineColor = Theme.colors.textPrimary
    val areaColor = Theme.colors.textSecondary.copy(alpha = 0.18f)
    val gridColor = Theme.colors.border.copy(alpha = 0.6f)
    val zeroColor = Theme.colors.border
    val cursorColor = Theme.colors.emerald
    val momentColors = keyMoments.map { it.quality.color }
    val select by rememberUpdatedState(onSelectPly)
    val description = stringResource(R.string.learn_analysis_chart_description)
    val value = analysis.evaluations[ply].label(context)

    Canvas(
        Modifier
            .fillMaxWidth()
            .height(130.dp)
            .clearAndSetSemantics {
                contentDescription = description
                stateDescription = value
            }
            .pointerInput(last) {
                fun pick(x: Float) {
                    val left = AXIS_WIDTH.dp.toPx()
                    val width = size.width - left - PLOT_INSET.dp.toPx()
                    if (width <= 0f) return
                    select((((x - left) / width) * maxOf(1, last)).roundToInt().coerceIn(0, last))
                }
                detectTapGestures { pick(it.x) }
            }
            .pointerInput(last) {
                fun pick(x: Float) {
                    val left = AXIS_WIDTH.dp.toPx()
                    val width = size.width - left - PLOT_INSET.dp.toPx()
                    if (width <= 0f) return
                    select((((x - left) / width) * maxOf(1, last)).roundToInt().coerceIn(0, last))
                }
                detectHorizontalDragGestures { change, _ -> pick(change.position.x) }
            },
    ) {
        val left = AXIS_WIDTH.dp.toPx()
        val bottom = size.height - 16.dp.toPx()
        val top = 6.dp.toPx()
        val width = size.width - left - PLOT_INSET.dp.toPx()
        val height = bottom - top
        fun x(index: Int) = left + width * index / maxOf(1, last)
        fun y(value: Float) = top + height * (10f - value) / 20f

        for (mark in listOf(-10, -5, 0, 5, 10)) {
            val lineY = y(mark.toFloat())
            drawLine(if (mark == 0) zeroColor else gridColor, Offset(left, lineY), Offset(left + width, lineY), strokeWidth = 1.dp.toPx())
            val text = measurer.measure(if (mark > 0) "+$mark" else "$mark", labelStyle)
            drawText(text, topLeft = Offset(left - text.size.width - 4.dp.toPx(), (lineY - text.size.height / 2f).coerceIn(0f, size.height - text.size.height)))
        }
        val step = if (last > 80) 40 else 20
        for (index in 0..last step step) {
            val text = measurer.measure("${index / 2}", labelStyle)
            drawText(text, topLeft = Offset((x(index) - text.size.width / 2f).coerceAtLeast(left), bottom + 2.dp.toPx()))
        }

        val line = Path()
        val area = Path()
        area.moveTo(x(0), y(0f))
        pawns.forEachIndexed { index, value ->
            if (index == 0) line.moveTo(x(index), y(value)) else line.lineTo(x(index), y(value))
            area.lineTo(x(index), y(value))
        }
        area.lineTo(x(last), y(0f))
        area.close()
        drawPath(area, areaColor)
        drawPath(line, lineColor, style = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Round))

        drawLine(cursorColor, Offset(x(ply), top), Offset(x(ply), bottom), strokeWidth = 1.5.dp.toPx())
        keyMoments.forEachIndexed { index, moment ->
            drawCircle(momentColors[index], radius = 4.5.dp.toPx(), center = Offset(x(moment.ply + 1), y(pawns[moment.ply + 1])))
        }
    }
}

private const val AXIS_WIDTH = 28
private const val PLOT_INSET = 6
