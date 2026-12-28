package fr.matthieu_lebihan.echecs.play

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.matthieu_lebihan.echecs.common.LocalAppNavigator
import fr.matthieu_lebihan.echecs.common.data.CommonServices
import fr.matthieu_lebihan.echecs.common.design.ArenaScreen
import fr.matthieu_lebihan.echecs.common.design.AvatarView
import fr.matthieu_lebihan.echecs.common.design.EmptyState
import fr.matthieu_lebihan.echecs.common.design.Theme
import fr.matthieu_lebihan.echecs.common.design.hexColor
import fr.matthieu_lebihan.echecs.common.model.HumanResult
import fr.matthieu_lebihan.echecs.common.model.SavedGame
import fr.matthieu_lebihan.echecs.common.model.displayLabel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Ligne d'une partie de l'historique : adversaire, joueurs, cadence, nombre de coups, date et résultat. */
@Composable
fun GameRow(record: SavedGame, modifier: Modifier = Modifier) {
    val setup = record.setup
    val opponent = setup.opponent
    val badge: String
    val badgeColor: Color
    when (record.humanResult) {
        HumanResult.win -> {
            badge = stringResource(R.string.play_row_win)
            badgeColor = Theme.colors.emerald
        }
        HumanResult.loss -> {
            badge = stringResource(R.string.play_row_loss)
            badgeColor = Theme.colors.danger
        }
        HumanResult.draw -> {
            badge = stringResource(R.string.play_row_draw)
            badgeColor = Theme.colors.textSecondary
        }
        null -> {
            badge = record.outcome?.pgnResult?.replace("1/2-1/2", "½-½") ?: "*"
            badgeColor = Theme.colors.gold
        }
    }
    val moves = (record.plyCount + 1) / 2
    val date = remember(record.endedAt, record.startedAt) {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
            .format(Instant.ofEpochMilli(record.endedAt ?: record.startedAt).atZone(ZoneId.systemDefault()))
    }

    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        when {
            opponent != null -> AvatarView(opponent.symbol, opponent.color, size = 36.dp)
            setup.mode.isOnline -> IconAvatar(Icons.Filled.Public, Theme.colors.emerald)
            else -> IconAvatar(Icons.Filled.Group, hexColor(0x3D4C7D))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                stringResource(R.string.play_row_players_format, setup.whiteName, setup.blackName),
                style = Theme.subheadline.copy(fontWeight = FontWeight.SemiBold),
                color = Theme.colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                stringResource(
                    R.string.play_row_details_format,
                    setup.timeControl.displayLabel(LocalContext.current),
                    pluralStringResource(R.plurals.play_row_moves, moves, moves),
                    date,
                ),
                style = Theme.caption,
                color = Theme.colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(badge, style = Theme.caption.copy(fontWeight = FontWeight.Bold), color = badgeColor, maxLines = 1)
    }
}

/** Pastille d'avatar pour les parties sans adversaire virtuel (en ligne, à deux). */
@Composable
private fun IconAvatar(icon: ImageVector, color: Color) {
    Box(Modifier.size(36.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
    }
}

/** Destination [PlayRoutes.history] : parties terminées, de la plus récente à la plus ancienne. */
@Composable
internal fun HistoryRoute() {
    val store = CommonServices.get(LocalContext.current).gameStore
    val navigator = LocalAppNavigator.current
    var editing by rememberSaveable { mutableStateOf(false) }
    val games = store.games

    ArenaScreen(
        title = stringResource(R.string.play_history_title),
        onBack = navigator::back,
        actions = {
            if (games.isNotEmpty()) {
                TextButton(onClick = { editing = !editing }, modifier = Modifier.testTag("history_edit")) {
                    Text(stringResource(if (editing) R.string.play_history_done else R.string.play_history_edit), color = Theme.colors.emerald)
                }
            }
        },
    ) { padding ->
        if (games.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                EmptyState(Icons.Filled.History, stringResource(R.string.play_history_empty_title), stringResource(R.string.play_history_empty_text))
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(Theme.spacing),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(games, key = { _, record -> record.id }) { index, record ->
                    HistoryItem(
                        record = record,
                        index = index,
                        editing = editing,
                        onOpen = { navigator.openReplay(record.id) },
                        onDelete = { store.delete(record.id) },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }
}

/** Ligne de l'historique : ouvre la relecture ; se supprime par balayage ou par le bouton du mode édition. */
@Composable
private fun HistoryItem(
    record: SavedGame,
    index: Int,
    editing: Boolean,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dismissState = rememberSwipeToDismissBoxState()
    LaunchedEffect(dismissState.currentValue) {
        if (dismissState.currentValue != SwipeToDismissBoxValue.Settled) onDelete()
    }
    SwipeToDismissBox(
        state = dismissState,
        modifier = modifier,
        backgroundContent = {
            Box(
                Modifier.fillMaxSize().clip(RoundedCornerShape(Theme.radiusSmall)).background(Theme.colors.danger).padding(horizontal = 16.dp),
                contentAlignment = if (dismissState.dismissDirection == SwipeToDismissBoxValue.StartToEnd) Alignment.CenterStart else Alignment.CenterEnd,
            ) {
                Icon(Icons.Filled.Delete, contentDescription = null, tint = Color.White)
            }
        },
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Theme.radiusSmall))
                .background(Theme.colors.surface)
                .clickable(role = Role.Button, onClick = onOpen)
                .testTag("history_row_$index")
                .defaultMinSize(minHeight = 60.dp)
                .padding(start = 12.dp, end = if (editing) 0.dp else 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GameRow(record, Modifier.weight(1f))
            if (editing) {
                IconButton(onClick = onDelete, modifier = Modifier.testTag("history_delete_$index")) {
                    Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.play_history_delete), tint = Theme.colors.danger)
                }
            }
        }
    }
}
