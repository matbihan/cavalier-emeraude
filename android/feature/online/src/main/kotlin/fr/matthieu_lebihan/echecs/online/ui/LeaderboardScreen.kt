package fr.matthieu_lebihan.echecs.online.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.matthieu_lebihan.echecs.common.LocalAppNavigator
import fr.matthieu_lebihan.echecs.common.design.ArenaCard
import fr.matthieu_lebihan.echecs.common.design.ArenaScrollScreen
import fr.matthieu_lebihan.echecs.common.design.AvatarView
import fr.matthieu_lebihan.echecs.common.design.PrimaryButton
import fr.matthieu_lebihan.echecs.common.design.SecondaryButton
import fr.matthieu_lebihan.echecs.common.design.Theme
import fr.matthieu_lebihan.echecs.common.model.nameRes
import fr.matthieu_lebihan.echecs.core.TimeControl
import fr.matthieu_lebihan.echecs.network.LeaderboardEntry
import fr.matthieu_lebihan.echecs.network.LeaderboardResponse
import fr.matthieu_lebihan.echecs.online.R
import fr.matthieu_lebihan.echecs.online.describe
import kotlin.coroutines.cancellation.CancellationException
import fr.matthieu_lebihan.echecs.common.R as CommonR

private sealed interface LeaderboardPhase {
    data object Loading : LeaderboardPhase
    data class Loaded(val board: LeaderboardResponse) : LeaderboardPhase
    data class Failed(val text: String) : LeaderboardPhase
}

/** Contenu de l'onglet « Classement » : classement Glicko-2 par cadence, fourni par le serveur. */
@Composable
fun LeaderboardScreen() {
    val navigator = LocalAppNavigator.current
    val services = rememberOnlineServices()
    val account = services.account
    var category by rememberSaveable { mutableStateOf(TimeControl.Category.blitz) }
    var phase by remember { mutableStateOf<LeaderboardPhase>(LeaderboardPhase.Loading) }
    var reload by remember { mutableIntStateOf(0) }
    val showsBoard = account.isConfigured && account.isSignedIn

    LaunchedEffect(category, account.isSignedIn, reload) {
        if (!showsBoard) return@LaunchedEffect
        if (phase !is LeaderboardPhase.Loaded) phase = LeaderboardPhase.Loading
        phase = try {
            LeaderboardPhase.Loaded(account.api.leaderboard(category.rawValue))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LeaderboardPhase.Failed(services.texts.describe(e))
        }
    }

    ArenaScrollScreen(
        title = stringResource(R.string.online_leaderboard_title),
        actions = {
            if (showsBoard) {
                IconButton(onClick = { reload += 1 }, modifier = Modifier.testTag("online_leaderboard_refresh")) {
                    Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.online_action_refresh))
                }
            }
        },
    ) {
        when {
            !account.isConfigured -> CenterMessage(Icons.Filled.Dns, stringResource(R.string.online_not_configured))
            !account.isSignedIn -> {
                CenterMessage(Icons.Filled.EmojiEvents, stringResource(R.string.online_leaderboard_signed_out))
                PrimaryButton(
                    stringResource(R.string.online_action_sign_in_or_create), navigator::openAccount,
                    Modifier.testTag("online_open_account"),
                )
            }
            else -> {
                SegmentedChoice(
                    options = TimeControl.Category.entries.map { it to stringResource(it.nameRes) },
                    selected = category,
                    onSelect = { category = it },
                    tagFor = { "online_leaderboard_${it.rawValue}" },
                )
                when (val current = phase) {
                    LeaderboardPhase.Loading -> CircularProgressIndicator(
                        Modifier.align(Alignment.CenterHorizontally).padding(top = 40.dp), color = Theme.colors.emerald,
                    )
                    is LeaderboardPhase.Failed -> {
                        CenterMessage(Icons.Filled.CloudOff, current.text)
                        SecondaryButton(stringResource(CommonR.string.action_retry), { reload += 1 }, Modifier.testTag("online_retry"))
                    }
                    is LeaderboardPhase.Loaded -> Board(current.board, account.user?.id)
                }
            }
        }
    }
}

@Composable
private fun Board(board: LeaderboardResponse, myId: String?) {
    val me = board.me
    if (me != null) {
        ArenaCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.online_leaderboard_your_rank), style = Theme.headline, color = Theme.colors.textPrimary, modifier = Modifier.weight(1f))
                Text(stringResource(R.string.online_leaderboard_rank, me.rank), style = Theme.number, color = Theme.colors.gold)
                Text(" · ${me.rating}${if (me.provisional) "?" else ""}", style = Theme.number, color = Theme.colors.textPrimary)
            }
        }
    } else {
        Footnote(stringResource(R.string.online_leaderboard_not_ranked))
    }
    if (board.entries.isEmpty()) {
        CenterMessage(Icons.Outlined.EmojiEvents, stringResource(R.string.online_leaderboard_empty))
        return
    }
    ArenaCard(padding = 6.dp) {
        board.entries.forEachIndexed { index, entry ->
            LeaderboardRow(entry, isMe = entry.userId == myId)
            if (index != board.entries.lastIndex) HorizontalDivider(color = Theme.colors.border)
        }
    }
    Footnote(stringResource(R.string.online_leaderboard_footer), style = Theme.caption)
}

@Composable
private fun LeaderboardRow(entry: LeaderboardEntry, isMe: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(8.dp).semantics(mergeDescendants = true) { },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "${entry.rank}",
            style = Theme.subheadline.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
            color = if (entry.rank <= 3) Theme.colors.gold else Theme.colors.textSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(30.dp),
        )
        Spacer(Modifier.width(12.dp))
        AvatarView(entry.avatar, if (isMe) Theme.colors.emerald else neutralAvatar, size = 34.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                entry.username,
                style = Theme.subheadline.copy(fontWeight = FontWeight.SemiBold),
                color = if (isMe) Theme.colors.emerald else Theme.colors.textPrimary,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                pluralStringResource(R.plurals.online_leaderboard_games, entry.games, entry.games),
                style = Theme.caption, color = Theme.colors.textSecondary,
            )
        }
        Spacer(Modifier.width(4.dp))
        Text("${entry.rating}${if (entry.provisional) "?" else ""}", style = Theme.number, color = Theme.colors.textPrimary)
    }
}

/** Message central : pictogramme doré et explication. */
@Composable
internal fun CenterMessage(icon: ImageVector, text: String) {
    Column(
        Modifier.fillMaxWidth().padding(top = 30.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, contentDescription = null, tint = Theme.colors.gold, modifier = Modifier.size(40.dp))
        Text(text, style = Theme.subheadline, color = Theme.colors.textSecondary, textAlign = TextAlign.Center)
    }
}
