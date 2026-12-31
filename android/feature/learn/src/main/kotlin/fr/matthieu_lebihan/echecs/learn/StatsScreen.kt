package fr.matthieu_lebihan.echecs.learn

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.matthieu_lebihan.echecs.common.LocalAppNavigator
import fr.matthieu_lebihan.echecs.common.data.CommonServices
import fr.matthieu_lebihan.echecs.common.design.ArenaCard
import fr.matthieu_lebihan.echecs.common.design.ArenaScrollScreen
import fr.matthieu_lebihan.echecs.common.design.EmptyState
import fr.matthieu_lebihan.echecs.common.design.Theme
import fr.matthieu_lebihan.echecs.common.model.nameRes
import java.time.format.DateTimeFormatter
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Statistiques détaillées : résultats par couleur, cadence, adversaire et ouverture, évolution par semaine. */
@Composable
internal fun StatsScreen() {
    val context = LocalContext.current
    val navigator = LocalAppNavigator.current
    val store = remember(context) { CommonServices.get(context).gameStore }
    var scopeName by rememberSaveable { mutableStateOf(DetailedStats.Scope.all.name) }
    val scope = DetailedStats.Scope.valueOf(scopeName)
    val games = store.games
    val labels = remember(context) {
        DetailedStats.Labels(
            noClock = context.getString(fr.matthieu_lebihan.echecs.common.R.string.no_clock),
            correspondence = context.getString(fr.matthieu_lebihan.echecs.common.R.string.category_correspondence),
            otherOpening = context.getString(R.string.learn_stats_other_opening),
            cadence = { context.getString(it.nameRes) },
            opening = { it.localizedName(context) },
        )
    }
    // La relecture des PGN (pour les ouvertures) se fait hors du fil principal.
    val stats by produceState<DetailedStats?>(null, scope, games) {
        value = withContext(Dispatchers.Default) { DetailedStats.compute(games, scope, labels) }
    }

    ArenaScrollScreen(title = stringResource(R.string.learn_stats_title), onBack = { navigator.back() }) {
        val pickerLabel = stringResource(R.string.learn_stats_scope)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().semantics { contentDescription = pickerLabel }) {
            val options = listOf(
                DetailedStats.Scope.all to R.string.learn_stats_scope_all,
                DetailedStats.Scope.computer to R.string.learn_stats_scope_computer,
                DetailedStats.Scope.online to R.string.learn_stats_scope_online,
            )
            options.forEachIndexed { index, (option, title) ->
                SegmentedButton(
                    selected = scope == option, onClick = { scopeName = option.name },
                    shape = SegmentedButtonDefaults.itemShape(index, options.size),
                    modifier = Modifier.testTag("stats_scope_${option.name}"),
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = Theme.colors.surfaceRaised, activeContentColor = Theme.colors.textPrimary,
                        inactiveContainerColor = Theme.colors.surface, inactiveContentColor = Theme.colors.textSecondary,
                        activeBorderColor = Theme.colors.border, inactiveBorderColor = Theme.colors.border,
                    ),
                    icon = {},
                ) { Text(stringResource(title), style = Theme.footnote) }
            }
        }

        val current = stats
        when {
            current == null -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Theme.colors.emerald)
            }
            current.overall.total == 0 -> EmptyState(
                Icons.Filled.BarChart, stringResource(R.string.learn_stats_empty_title), stringResource(R.string.learn_stats_empty_text),
            )
            else -> {
                Overview(current)
                Evolution(current)
                GroupCard(
                    stringResource(R.string.learn_stats_by_color),
                    listOf(
                        StatsGroup(stringResource(R.string.learn_stats_with_white), current.asWhite),
                        StatsGroup(stringResource(R.string.learn_stats_with_black), current.asBlack),
                    ),
                )
                GroupCard(stringResource(R.string.learn_stats_by_cadence), current.byCadence)
                GroupCard(stringResource(R.string.learn_stats_by_opening), current.byOpening)
                GroupCard(stringResource(R.string.learn_stats_by_opponent), current.byOpponent)
                Text(stringResource(R.string.learn_stats_footer), style = Theme.caption, color = Theme.colors.textSecondary)
            }
        }
    }
}

@Composable
private fun Overview(stats: DetailedStats) {
    val none = stringResource(R.string.learn_none)
    ArenaCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row {
                NumberCell(stats.overall.total.toString(), stringResource(R.string.learn_stats_games), Modifier.weight(1f))
                NumberCell(
                    stats.overall.winRate?.let { stringResource(R.string.learn_stats_percent, (it * 100).roundToInt()) } ?: none,
                    stringResource(R.string.learn_stats_wins), Modifier.weight(1f),
                )
                NumberCell(
                    stats.averageMoves?.roundToInt()?.toString() ?: none, stringResource(R.string.learn_stats_moves_per_game),
                    Modifier.weight(1f),
                )
            }
            ResultBar(stats.overall, Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                LegendItem(Theme.colors.emerald, stringResource(R.string.learn_stats_wins), stats.overall.wins)
                LegendItem(Theme.colors.textSecondary, stringResource(R.string.learn_stats_draws), stats.overall.draws)
                LegendItem(Theme.colors.danger, stringResource(R.string.learn_stats_losses), stats.overall.losses)
            }
        }
    }
}

@Composable
private fun NumberCell(value: String, title: String, modifier: Modifier = Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = Theme.number, color = Theme.colors.textPrimary)
        Text(title, style = Theme.caption, color = Theme.colors.textSecondary, textAlign = TextAlign.Center)
    }
}

@Composable
private fun LegendItem(color: Color, title: String, count: Int) {
    Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(5.dp))
        Text(title, style = Theme.caption, color = Theme.colors.textSecondary)
        Spacer(Modifier.width(5.dp))
        Text(count.toString(), style = Theme.caption.copy(fontFeatureSettings = "tnum"), color = Theme.colors.textPrimary)
    }
}

/** Barres empilées victoires / nulles / défaites par semaine, dessinées au `Canvas`. */
@Composable
private fun Evolution(stats: DetailedStats) {
    val context = LocalContext.current
    val measurer = rememberTextMeasurer()
    val labelStyle = Theme.caption2.copy(color = Theme.colors.textSecondary)
    val gridColor = Theme.colors.border.copy(alpha = 0.6f)
    val colors = listOf(Theme.colors.emerald, Theme.colors.textSecondary, Theme.colors.danger)
    val formatter = remember { DateTimeFormatter.ofPattern("dd/MM") }
    val description = remember(stats, context) {
        (listOf(context.getString(R.string.learn_stats_evolution_description)) + stats.weeks.filter { it.tally.total > 0 }.map {
            context.getString(R.string.learn_stats_week_description, it.start.format(formatter), it.tally.wins, it.tally.draws, it.tally.losses)
        }).joinToString(". ")
    }
    ArenaCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.learn_stats_evolution), style = Theme.headline, color = Theme.colors.textPrimary)
            Canvas(Modifier.fillMaxWidth().height(170.dp).clearAndSetSemantics { contentDescription = description }) {
                val left = 24.dp.toPx()
                val bottom = size.height - 18.dp.toPx()
                val top = 6.dp.toPx()
                val width = size.width - left
                val height = bottom - top
                val highest = maxOf(4, stats.weeks.maxOfOrNull { it.tally.total } ?: 0)
                val step = ceil(highest / 4.0).toInt()
                val scaleMax = step * 4
                fun y(value: Int) = bottom - height * value / scaleMax

                for (tick in 0..4) {
                    val lineY = y(tick * step)
                    drawLine(gridColor, Offset(left, lineY), Offset(size.width, lineY), strokeWidth = 1.dp.toPx())
                    val text = measurer.measure("${tick * step}", labelStyle)
                    drawText(text, topLeft = Offset(left - text.size.width - 4.dp.toPx(), (lineY - text.size.height / 2f).coerceAtLeast(0f)))
                }
                val slot = width / maxOf(1, stats.weeks.size)
                val barWidth = slot * 0.6f
                stats.weeks.forEachIndexed { index, week ->
                    val barLeft = left + slot * index + (slot - barWidth) / 2
                    var base = 0
                    listOf(week.tally.wins, week.tally.draws, week.tally.losses).forEachIndexed { part, count ->
                        if (count > 0) {
                            val segmentTop = y(base + count)
                            drawRoundRect(
                                colors[part], topLeft = Offset(barLeft, segmentTop), size = Size(barWidth, y(base) - segmentTop),
                                cornerRadius = CornerRadius(2.dp.toPx()),
                            )
                            base += count
                        }
                    }
                    val text = measurer.measure(week.start.format(formatter), labelStyle)
                    if (text.size.width <= slot || index % 2 == 0) {
                        drawText(text, topLeft = Offset(barLeft + barWidth / 2 - text.size.width / 2f, bottom + 3.dp.toPx()))
                    }
                }
            }
            Text(stringResource(R.string.learn_stats_evolution_help), style = Theme.caption, color = Theme.colors.textSecondary)
        }
    }
}

@Composable
private fun GroupCard(title: String, groups: List<StatsGroup>) {
    ArenaCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = Theme.headline, color = Theme.colors.textPrimary)
            for (group in groups.take(8)) {
                Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            group.name, style = Theme.subheadline, color = Theme.colors.textPrimary, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.learn_stats_wdl, group.tally.wins, group.tally.draws, group.tally.losses),
                            style = Theme.caption.copy(fontFeatureSettings = "tnum"), color = Theme.colors.textSecondary,
                        )
                    }
                    ResultBar(group.tally, Modifier.height(6.dp))
                }
            }
        }
    }
}

/** Barre de proportion victoires / nulles / défaites. */
@Composable
private fun ResultBar(tally: ResultTally, modifier: Modifier = Modifier) {
    val parts = listOf(tally.wins to Theme.colors.emerald, tally.draws to Theme.colors.textSecondary, tally.losses to Theme.colors.danger)
        .filter { it.first > 0 }
    Canvas(modifier.fillMaxWidth()) {
        val gap = 2.dp.toPx()
        val available = size.width - gap * maxOf(0, parts.size - 1)
        var x = 0f
        for ((count, color) in parts) {
            val width = maxOf(0f, available * count / maxOf(1, tally.total))
            drawRoundRect(color, topLeft = Offset(x, 0f), size = Size(width, size.height), cornerRadius = CornerRadius(3.dp.toPx()))
            x += width + gap
        }
    }
}
