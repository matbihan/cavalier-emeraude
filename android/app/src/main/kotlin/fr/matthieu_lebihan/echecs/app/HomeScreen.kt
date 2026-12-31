package fr.matthieu_lebihan.echecs.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fr.matthieu_lebihan.echecs.common.LocalAppNavigator
import fr.matthieu_lebihan.echecs.common.data.CommonServices
import fr.matthieu_lebihan.echecs.common.data.LocalStats
import fr.matthieu_lebihan.echecs.common.design.FittedText
import fr.matthieu_lebihan.echecs.common.design.ArenaCard
import fr.matthieu_lebihan.echecs.common.design.ArenaScrollScreen
import fr.matthieu_lebihan.echecs.common.design.AvatarView
import fr.matthieu_lebihan.echecs.common.design.PrimaryButton
import fr.matthieu_lebihan.echecs.common.design.SectionTitle
import fr.matthieu_lebihan.echecs.common.design.Theme
import fr.matthieu_lebihan.echecs.common.design.hexColor
import fr.matthieu_lebihan.echecs.common.model.GameSetup
import fr.matthieu_lebihan.echecs.common.model.GameSnapshot
import fr.matthieu_lebihan.echecs.common.model.displayLabel
import fr.matthieu_lebihan.echecs.learn.CoachCard
import fr.matthieu_lebihan.echecs.learn.MissionsCard
import fr.matthieu_lebihan.echecs.online.OnlineServices
import fr.matthieu_lebihan.echecs.play.GameRow
import fr.matthieu_lebihan.echecs.play.PlayRoutes

/** Onglet « Accueil » : profil, partie rapide, reprises, missions, coach, semaine et dernières parties. */
@Composable
fun HomeScreen() {
    val context = LocalContext.current
    val services = CommonServices.get(context)
    val settings = services.settings
    val store = services.gameStore
    val account = OnlineServices.get(context).account
    val navigator = LocalAppNavigator.current
    val stats = store.stats

    ArenaScrollScreen(stringResource(R.string.app_name)) {
        ProfileHeader(settings.displayName, settings.avatarSymbol, hexColor(settings.avatarColorHex), stats)

        val setup = settings.quickPlaySetup()
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PrimaryButton(
                stringResource(R.string.app_home_play_now),
                onClick = { navigator.startGame(setup) },
                modifier = Modifier.testTag("home_play_now"),
                icon = Icons.Filled.PlayArrow,
            )
            Text(quickPlayDescription(setup), style = Theme.footnote, color = Theme.colors.textSecondary)
        }

        account.activeGameId?.let { gameId ->
            LinkCard(
                Icons.Filled.Public, Theme.colors.emerald,
                stringResource(R.string.app_home_online_title), stringResource(R.string.app_home_online_detail),
                Modifier.testTag("home_resume_online"),
            ) { navigator.openOnlineGame(gameId) }
        }
        store.current?.let { snapshot ->
            LinkCard(
                Icons.Filled.Replay, Theme.colors.gold,
                stringResource(R.string.app_home_resume_title), resumeDetail(snapshot),
                Modifier.testTag("home_resume"),
            ) { navigator.resumeGame() }
        }

        MissionsCard()
        CoachCard()
        WeeklyProgress(store.gamesPerDayThisWeek())

        ArenaCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle(stringResource(R.string.app_home_recent), Modifier.weight(1f))
                if (store.games.isNotEmpty()) {
                    Text(
                        stringResource(R.string.app_home_see_all),
                        style = Theme.footnote.copy(fontWeight = FontWeight.SemiBold),
                        color = Theme.colors.emerald,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { navigator.navigate(PlayRoutes.history) }
                            .testTag("home_history")
                            .padding(horizontal = 8.dp, vertical = 14.dp),
                    )
                }
            }
            if (store.games.isEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(stringResource(R.string.app_home_no_games), style = Theme.footnote, color = Theme.colors.textSecondary)
            }
            store.games.take(4).forEachIndexed { index, record ->
                GameRow(
                    record,
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { navigator.openReplay(record.id) }
                        .testTag("home_game_$index")
                        .padding(vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun ProfileHeader(name: String, symbol: String, color: Color, stats: LocalStats) {
    val streakLabel = stringResource(R.string.app_home_win_streak)
    ArenaCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AvatarView(symbol, color, size = 60.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                // Un pseudo long rétrécit d'abord, puis passe à la ligne (de préférence après un trait d'union) plutôt que d'être coupé.
                FittedText(
                    name, style = Theme.title.copy(hyphens = Hyphens.Auto), color = Theme.colors.textPrimary,
                    startLines = 1, maxLines = 3, minScale = 0.75f,
                )
                Text(
                    pluralStringResource(R.plurals.app_home_games_played, stats.total, stats.total),
                    style = Theme.footnote, color = Theme.colors.textSecondary,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(
                Modifier.clearAndSetSemantics { contentDescription = "$streakLabel : ${stats.winStreak}" },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Filled.LocalFireDepartment, contentDescription = null, tint = Theme.colors.gold, modifier = Modifier.size(20.dp))
                    Text("${stats.winStreak}", style = Theme.number, color = Theme.colors.textPrimary)
                }
                // Largeur bornée : le libellé passe sur deux lignes et laisse la place au nombre de parties.
                FittedText(
                    streakLabel, style = Theme.caption2, color = Theme.colors.textSecondary,
                    maxLines = 2, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 72.dp),
                )
            }
        }
    }
}

@Composable
private fun quickPlayDescription(setup: GameSetup): String {
    val control = setup.timeControl.displayLabel(LocalContext.current)
    val opponent = setup.opponent
    return if (opponent != null) {
        stringResource(R.string.app_home_quick_ai, opponent.name, opponent.id, control)
    } else {
        stringResource(R.string.app_home_quick_local, control)
    }
}

@Composable
private fun resumeDetail(snapshot: GameSnapshot): String {
    val record = snapshot.record
    val moves = (record.plyCount + 1) / 2
    return pluralStringResource(R.plurals.app_home_resume_detail, moves, record.setup.whiteName, record.setup.blackName, moves)
}

/** Carte cliquable : icône, titre, détail et chevron. */
@Composable
private fun LinkCard(icon: ImageVector, tint: Color, title: String, detail: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    ArenaCard(modifier, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(32.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = Theme.headline, color = Theme.colors.textPrimary)
                Text(detail, style = Theme.footnote, color = Theme.colors.textSecondary)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Theme.colors.textSecondary)
        }
    }
}

/** Parties terminées par jour de la semaine en cours (lundi → dimanche). */
@Composable
private fun WeeklyProgress(counts: List<Int>) {
    val peak = maxOf(1, counts.maxOrNull() ?: 1)
    val labels = stringResource(R.string.app_home_weekday_initials).split(",")
    val total = counts.sum()
    ArenaCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle(stringResource(R.string.app_home_weekly), Modifier.weight(1f))
            Text(
                pluralStringResource(R.plurals.app_home_weekly_count, total, total),
                style = Theme.footnote.copy(fontWeight = FontWeight.SemiBold), color = Theme.colors.emerald,
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.height(76.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (day in 0 until 7) {
                val count = counts.getOrElse(day) { 0 }
                val description = pluralStringResource(R.plurals.app_home_day_description, count, day + 1, count)
                Column(
                    Modifier.weight(1f).clearAndSetSemantics { contentDescription = description },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height((8 + 44 * count / peak).dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(if (count > 0) Theme.colors.emerald else Theme.colors.surfaceRaised),
                    )
                    Text(labels.getOrElse(day) { "" }, style = Theme.caption2, color = Theme.colors.textSecondary)
                }
            }
        }
    }
}
