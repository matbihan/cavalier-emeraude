package fr.matthieu_lebihan.echecs.online.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import fr.matthieu_lebihan.echecs.common.design.ArenaCard
import fr.matthieu_lebihan.echecs.common.design.Theme
import fr.matthieu_lebihan.echecs.common.model.nameRes
import fr.matthieu_lebihan.echecs.core.TimeControl
import fr.matthieu_lebihan.echecs.network.RatingHistory
import fr.matthieu_lebihan.echecs.online.R
import fr.matthieu_lebihan.echecs.online.describe
import java.text.DateFormat
import java.util.Date
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import fr.matthieu_lebihan.echecs.common.R as CommonR

/**
 * Carte de classement en ligne de l'onglet Profil : évolution du classement, partie classée après partie
 * classée, pour une cadence. Rien n'est affiché hors connexion au compte.
 */
@Composable
fun OnlineRatingCard() {
    val services = rememberOnlineServices()
    val account = services.account
    if (!account.isConfigured || !account.isSignedIn) return

    // Ouvre sur la cadence la plus jouée.
    var category by remember {
        val ratings = account.user?.ratings.orEmpty()
        val best = TimeControl.Category.entries.maxByOrNull { ratings[it.rawValue]?.games ?: 0 }
        mutableStateOf(best?.takeIf { (ratings[it.rawValue]?.games ?: 0) > 0 } ?: TimeControl.Category.blitz)
    }
    var history by remember { mutableStateOf<RatingHistory?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var selectedGame by remember { mutableStateOf<Int?>(null) }
    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(category, reload) {
        failure = null
        selectedGame = null
        try {
            history = account.ratingHistory(category.rawValue)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            history = null
            failure = services.texts.describe(e)
        }
    }

    ArenaCard(Modifier.testTag("online_rating_card")) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.online_rating_card_title), style = Theme.headline, color = Theme.colors.textPrimary)
            SegmentedChoice(
                options = TimeControl.Category.entries.map { it to stringResource(it.nameRes) },
                selected = category,
                onSelect = { category = it },
            )
            val current = history?.takeIf { it.category == category.rawValue }
            val error = failure
            when {
                current != null && current.points.isEmpty() -> Footnote(
                    stringResource(R.string.online_rating_card_empty),
                    Modifier.defaultMinSize(minHeight = 60.dp), style = Theme.subheadline,
                )
                current != null -> {
                    val selected = current.points.firstOrNull { it.games == selectedGame }
                    Summary(current, selected ?: current.points.last())
                    RatingChart(
                        history = current,
                        selected = selected,
                        description = pluralStringResource(
                            R.plurals.online_rating_chart_description, current.points.size,
                            stringResource(category.nameRes), current.points.size,
                        ),
                        // Un toucher fixe la lecture sur la partie la plus proche ; toucher la même partie revient à la dernière.
                        onSelect = { game -> selectedGame = if (game == selectedGame) null else game },
                    )
                    Footnote(stringResource(R.string.online_rating_card_hint), style = Theme.caption)
                }
                error != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Footnote(error, Modifier.weight(1f), style = Theme.subheadline)
                    TextButton(onClick = { reload += 1 }) { Text(stringResource(CommonR.string.action_retry), color = Theme.colors.emerald) }
                }
                else -> Box(Modifier.fillMaxWidth().defaultMinSize(minHeight = 60.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Theme.colors.emerald)
                }
            }
        }
    }
}

/** Valeur lue : le point touché, sinon le dernier. */
@Composable
private fun Summary(history: RatingHistory, point: RatingHistory.Point) {
    val index = history.points.indexOf(point)
    val previous = if (index > 0) history.points[index - 1].rating else history.initialRating
    val delta = point.rating - previous
    val date = remember(point.at) { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(point.at)) }
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) { },
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("${point.rating}", style = Theme.number, color = Theme.colors.textPrimary)
        Text(
            if (delta >= 0) "+$delta" else "−${-delta}",
            style = Theme.subheadline.copy(fontFeatureSettings = "tnum"), color = Theme.colors.textSecondary,
            modifier = Modifier.weight(1f),
        )
        Text(stringResource(R.string.online_rating_card_point, point.games, date), style = Theme.caption, color = Theme.colors.textSecondary)
    }
}

/** Courbe du classement : départ au classement initial (partie 0), puis un point par partie classée. */
@Composable
private fun RatingChart(history: RatingHistory, selected: RatingHistory.Point?, description: String, onSelect: (Int) -> Unit) {
    val measurer = rememberTextMeasurer()
    val lineColor = Theme.colors.emerald
    val gridColor = Theme.colors.border
    val labelStyle = Theme.caption2.copy(color = Theme.colors.textSecondary)
    val ratings = history.points.map { it.rating } + history.initialRating
    val low = ratings.min() - 25
    val high = ratings.max() + 25
    val lastGame = max(history.points.last().games, 4)

    Canvas(
        Modifier
            .fillMaxWidth()
            .height(170.dp)
            .testTag("online_rating_chart")
            .semantics { contentDescription = description }
            .pointerInput(history) {
                detectTapGestures { tap ->
                    val left = 40.dp.toPx()
                    val right = size.width - 8.dp.toPx()
                    val game = (tap.x - left) / (right - left) * lastGame
                    history.points.minByOrNull { abs(it.games - game) }?.let { onSelect(it.games) }
                }
            },
    ) {
        val left = 40.dp.toPx()
        val right = size.width - 8.dp.toPx()
        val top = 6.dp.toPx()
        val bottom = size.height - 20.dp.toPx()
        fun x(game: Int) = left + (right - left) * game / lastGame
        fun y(rating: Int) = bottom - (bottom - top) * (rating - low) / (high - low)

        // Graduations du classement, à gauche.
        for (step in 0..3) {
            val rating = low + ((high - low) * step / 3f).roundToInt()
            val line = y(rating)
            drawLine(gridColor.copy(alpha = 0.6f), Offset(left, line), Offset(right, line), strokeWidth = 1.dp.toPx())
            val label = measurer.measure("$rating", labelStyle)
            drawText(label, topLeft = Offset(left - label.size.width - 6.dp.toPx(), line - label.size.height / 2f))
        }
        // Numéros de partie, en bas.
        val stride = max(1, lastGame / 4)
        for (game in 0..lastGame step stride) {
            val label = measurer.measure("$game", labelStyle)
            drawText(label, topLeft = Offset(x(game) - label.size.width / 2f, bottom + 4.dp.toPx()))
        }

        val path = Path().apply {
            moveTo(x(0), y(history.initialRating))
            for (point in history.points) lineTo(x(point.games), y(point.rating))
        }
        drawPath(path, lineColor, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))

        if (selected != null) {
            val column = x(selected.games)
            drawLine(gridColor, Offset(column, top), Offset(column, bottom), strokeWidth = 1.dp.toPx())
            drawCircle(lineColor, 5.dp.toPx(), Offset(column, y(selected.rating)))
        } else {
            val last = history.points.last()
            drawCircle(lineColor, 4.dp.toPx(), Offset(x(last.games), y(last.rating)))
        }
    }
}
