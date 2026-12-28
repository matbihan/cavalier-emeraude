package fr.matthieu_lebihan.echecs.learn

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.matthieu_lebihan.echecs.common.LocalAppNavigator
import fr.matthieu_lebihan.echecs.common.data.CommonServices
import fr.matthieu_lebihan.echecs.common.design.ArenaCard
import fr.matthieu_lebihan.echecs.common.design.ArenaScreen
import fr.matthieu_lebihan.echecs.common.design.ArenaScrollScreen
import fr.matthieu_lebihan.echecs.common.design.EmptyState
import fr.matthieu_lebihan.echecs.common.design.Pill
import fr.matthieu_lebihan.echecs.common.design.SectionTitle
import fr.matthieu_lebihan.echecs.common.design.Theme
import fr.matthieu_lebihan.echecs.common.model.SavedGame
import fr.matthieu_lebihan.echecs.common.model.displayLabel
import fr.matthieu_lebihan.echecs.common.model.titleRes
import fr.matthieu_lebihan.echecs.core.Lesson
import fr.matthieu_lebihan.echecs.core.LessonCatalog
import fr.matthieu_lebihan.echecs.core.LessonLevel

/** Contenu de l'onglet « Apprendre » : coach, problèmes tactiques, analyse, statistiques et leçons. */
@Composable
fun LearnScreen() {
    val services = rememberLearnServices()
    val context = LocalContext.current
    val store = remember(context) { CommonServices.get(context).gameStore }
    val navigator = LocalAppNavigator.current
    val progress = services.training.progress

    ArenaScrollScreen(title = stringResource(R.string.learn_title)) {
        CoachCard()
        FeatureCard(
            icon = Icons.Filled.Extension, color = Theme.colors.gold, title = stringResource(R.string.learn_puzzles_title),
            detail = stringResource(R.string.learn_puzzles_detail, progress.solved.size, services.training.puzzles.size, progress.level),
            modifier = Modifier.testTag("learn_puzzles"),
        ) { navigator.navigate(LearnRoutes.puzzles) }

        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FeatureCard(
                icon = Icons.AutoMirrored.Filled.ShowChart, color = Theme.colors.emerald,
                title = stringResource(R.string.learn_analyze_title),
                detail = stringResource(R.string.learn_analyze_detail, store.games.size),
                modifier = Modifier.weight(1f).fillMaxHeight().testTag("learn_analyze"),
            ) { navigator.navigate(LearnRoutes.games) }
            FeatureCard(
                icon = Icons.Filled.BarChart, color = Theme.colors.emerald, title = stringResource(R.string.learn_stats_title),
                detail = stringResource(R.string.learn_stats_detail),
                modifier = Modifier.weight(1f).fillMaxHeight().testTag("learn_stats"),
            ) { navigator.navigate(LearnRoutes.stats) }
        }

        for (level in LessonLevel.entries) {
            val lessons = LessonCatalog.all.filter { it.level == level }
            val done = lessons.count { progress.completedLessons.contains(it.id) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle(
                    stringResource(if (level == LessonLevel.beginner) R.string.learn_lessons_beginner else R.string.learn_lessons_intermediate),
                    Modifier.weight(1f),
                )
                Text(
                    stringResource(R.string.learn_count_of, done, lessons.size),
                    style = Theme.footnote.copy(fontFeatureSettings = "tnum"), color = Theme.colors.textSecondary,
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (lesson in lessons) {
                    LessonRow(lesson, done = progress.completedLessons.contains(lesson.id)) {
                        navigator.navigate(LearnRoutes.lesson(lesson.id))
                    }
                }
            }
        }
    }
}

@Composable
private fun FeatureCard(icon: ImageVector, color: Color, title: String, detail: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    ArenaCard(modifier, onClick = onClick) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(28.dp))
        Spacer(Modifier.height(6.dp))
        Text(title, style = Theme.headline, color = Theme.colors.textPrimary)
        Spacer(Modifier.height(6.dp))
        Text(detail, style = Theme.footnote, color = Theme.colors.textSecondary)
    }
}

@Composable
private fun LessonRow(lesson: Lesson, done: Boolean, onClick: () -> Unit) {
    ArenaCard(Modifier.testTag("learn_lesson_${lesson.id}"), padding = 12.dp, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(lesson.icon, container = if (done) Theme.colors.emerald else Theme.colors.gold)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(lesson.title(LocalContext.current), style = Theme.subheadline.copy(fontWeight = FontWeight.SemiBold), color = Theme.colors.textPrimary)
                Text(lesson.summary(LocalContext.current), style = Theme.caption, color = Theme.colors.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(4.dp))
            if (done) {
                Icon(Icons.Filled.CheckCircle, contentDescription = stringResource(R.string.learn_lesson_done), tint = Theme.colors.emerald)
            } else {
                Chevron()
            }
        }
    }
}

/** Choix, dans l'historique local, de la partie à ouvrir en relecture pour l'analyser. */
@Composable
internal fun GamePickerScreen() {
    val services = rememberLearnServices()
    val context = LocalContext.current
    val store = remember(context) { CommonServices.get(context).gameStore }
    val navigator = LocalAppNavigator.current
    val games = store.games

    ArenaScreen(title = stringResource(R.string.learn_analyze_title), onBack = { navigator.back() }) { padding ->
        if (games.isEmpty()) {
            EmptyState(
                Icons.Filled.History, stringResource(R.string.learn_games_empty_title), stringResource(R.string.learn_games_empty_text),
                Modifier.padding(padding).padding(top = 40.dp),
            )
        } else {
            LazyColumn(
                Modifier.fillMaxSize().padding(padding),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(Theme.spacing),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(games, key = { it.id }) { record ->
                    val analyzed = remember(record.id) { services.analysisCache.load(record.id) != null }
                    GameRow(record, analyzed) { navigator.openReplay(record.id) }
                }
            }
        }
    }
}

@Composable
private fun GameRow(record: SavedGame, analyzed: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    ArenaCard(padding = 12.dp, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    stringResource(R.string.learn_games_players, record.setup.whiteName, record.setup.blackName),
                    style = Theme.subheadline.copy(fontWeight = FontWeight.SemiBold), color = Theme.colors.textPrimary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stringResource(
                        R.string.learn_games_detail,
                        record.outcome?.let { stringResource(it.titleRes) } ?: stringResource(R.string.learn_games_in_progress),
                        record.setup.timeControl.displayLabel(context),
                    ),
                    style = Theme.caption, color = Theme.colors.textSecondary,
                )
            }
            if (analyzed) {
                Pill(stringResource(R.string.learn_games_analyzed), content = Theme.colors.emerald)
                Spacer(Modifier.width(6.dp))
            }
            Chevron()
        }
    }
}
