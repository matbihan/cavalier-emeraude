package fr.matthieu_lebihan.echecs.online.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import fr.matthieu_lebihan.echecs.common.AppEvents
import fr.matthieu_lebihan.echecs.common.LocalAppNavigator
import fr.matthieu_lebihan.echecs.common.design.ArenaCard
import fr.matthieu_lebihan.echecs.common.design.ArenaScrollScreen
import fr.matthieu_lebihan.echecs.common.design.AvatarView
import fr.matthieu_lebihan.echecs.common.design.PrimaryButton
import fr.matthieu_lebihan.echecs.common.design.SecondaryButton
import fr.matthieu_lebihan.echecs.common.design.SectionTitle
import fr.matthieu_lebihan.echecs.common.design.Theme
import fr.matthieu_lebihan.echecs.common.model.nameRes
import fr.matthieu_lebihan.echecs.core.TimeControl
import fr.matthieu_lebihan.echecs.network.ApiError
import fr.matthieu_lebihan.echecs.network.RemoteTournament
import fr.matthieu_lebihan.echecs.network.TournamentListResponse
import fr.matthieu_lebihan.echecs.online.OnlineRoutes
import fr.matthieu_lebihan.echecs.online.R
import fr.matthieu_lebihan.echecs.online.describe
import fr.matthieu_lebihan.echecs.online.timeControl
import java.text.DecimalFormat
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import fr.matthieu_lebihan.echecs.common.R as CommonR

private val RemoteTournament.control: TimeControl get() = timeControl(initialMs, incrementMs)

@Composable
private fun RemoteTournament.statusText(): String = when (status) {
    "open" -> stringResource(R.string.online_tournament_status_open, playerCount, maxPlayers)
    "running" -> stringResource(R.string.online_tournament_status_running, round, rounds)
    else -> stringResource(R.string.online_tournament_status_finished)
}

/** Tournois toutes rondes : ceux où je joue et ceux ouverts aux inscriptions. */
@Composable
internal fun TournamentsScreen() {
    val navigator = LocalAppNavigator.current
    val services = rememberOnlineServices()
    val account = services.account
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<TournamentListResponse?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showCreate by remember { mutableStateOf(false) }

    suspend fun load() {
        try {
            list = account.api.tournaments()
            errorMessage = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorMessage = services.texts.describe(e)
        }
    }

    LifecycleResumeEffect(account.isSignedIn) {
        var job: Job? = null
        if (account.isSignedIn) {
            job = scope.launch {
                while (true) {
                    load()
                    delay(8000)
                }
            }
        }
        onPauseOrDispose { job?.cancel() }
    }

    ArenaScrollScreen(
        title = stringResource(R.string.online_tournaments_title),
        onBack = navigator::back,
        actions = {
            if (account.isSignedIn) {
                IconButton(onClick = { showCreate = true }, modifier = Modifier.testTag("online_tournament_create")) {
                    Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.online_tournament_create))
                }
            }
        },
    ) {
        if (!account.isSignedIn) {
            SignedOutNotice()
            return@ArenaScrollScreen
        }
        Footnote(stringResource(R.string.online_tournaments_intro))
        errorMessage?.let { message ->
            ArenaCard {
                ErrorLabel(message)
                if (list == null) {
                    Spacer(Modifier.height(8.dp))
                    SecondaryButton(stringResource(CommonR.string.action_retry), { scope.launch { load() } }, Modifier.testTag("online_retry"))
                }
            }
        }
        val current = list
        if (current != null) {
            TournamentSection(
                stringResource(R.string.online_tournaments_mine), current.mine,
                stringResource(R.string.online_tournaments_mine_empty),
            )
            TournamentSection(
                stringResource(R.string.online_tournaments_open), current.open.filter { !it.joined },
                stringResource(R.string.online_tournaments_open_empty),
            )
        } else if (errorMessage == null) {
            CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).padding(top = 60.dp), color = Theme.colors.emerald)
        }
    }

    if (showCreate) {
        CreateTournamentSheet(
            onCreated = { id ->
                showCreate = false
                navigator.navigate(OnlineRoutes.tournament(id))
            },
            onDismiss = { showCreate = false },
        )
    }
}

@Composable
private fun TournamentSection(title: String, items: List<RemoteTournament>, empty: String) {
    val navigator = LocalAppNavigator.current
    ArenaCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionTitle(title)
            if (items.isEmpty()) Footnote(empty)
            for (tournament in items) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clickable(role = Role.Button) { navigator.navigate(OnlineRoutes.tournament(tournament.id)) }
                        .testTag("online_tournament_${tournament.name}"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        if (tournament.status == "finished") Icons.Filled.EmojiEvents else Icons.Outlined.EmojiEvents,
                        contentDescription = null, tint = Theme.colors.gold, modifier = Modifier.size(28.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            tournament.name, style = Theme.subheadline.copy(fontWeight = FontWeight.SemiBold),
                            color = Theme.colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "${stringResource(tournament.control.category.nameRes)} ${tournament.control.label} · ${tournament.statusText()}",
                            style = Theme.caption, color = Theme.colors.textSecondary,
                        )
                        Text(
                            stringResource(R.string.online_tournament_organized_by, tournament.organizer.username),
                            style = Theme.caption, color = Theme.colors.textSecondary,
                        )
                    }
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null,
                        tint = Theme.colors.textSecondary, modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun CreateTournamentSheet(onCreated: (String) -> Unit, onDismiss: () -> Unit) {
    val services = rememberOnlineServices()
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var control by remember { mutableStateOf(TimeControl(minutes = 5, increment = 0)) }
    var maxPlayers by remember { mutableIntStateOf(4) }
    var isWorking by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val trimmedName = name.trim()

    OnlineSheet(stringResource(R.string.online_tournament_new_title), onDismiss) {
        ArenaCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionTitle(stringResource(R.string.online_tournament_name))
                OnlineField(
                    name, { name = it.take(40) }, stringResource(R.string.online_tournament_name_placeholder),
                    Modifier.testTag("online_tournament_name"),
                    KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                Footnote(stringResource(R.string.online_tournament_name_rule), style = Theme.caption)
            }
        }
        ArenaCard {
            SectionTitle(stringResource(R.string.online_cadence))
            Spacer(Modifier.height(6.dp))
            OnlineTimeControlPicker(control, { control = it })
        }
        ArenaCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.online_tournament_max_players, maxPlayers),
                        style = Theme.headline, color = Theme.colors.textPrimary, modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = { maxPlayers -= 1 }, enabled = maxPlayers > 3,
                        modifier = Modifier.testTag("online_tournament_fewer"),
                    ) {
                        Icon(Icons.Filled.Remove, contentDescription = stringResource(R.string.online_tournament_fewer_players))
                    }
                    IconButton(
                        onClick = { maxPlayers += 1 }, enabled = maxPlayers < 8,
                        modifier = Modifier.testTag("online_tournament_more"),
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.online_tournament_more_players))
                    }
                }
                Footnote(stringResource(R.string.online_tournament_create_note))
            }
        }
        errorMessage?.let { ErrorLabel(it) }
        PrimaryButton(
            stringResource(R.string.online_action_create_tournament),
            onClick = {
                isWorking = true
                scope.launch {
                    try {
                        val created = services.account.api.createTournament(
                            trimmedName, control.initialSeconds * 1000, control.incrementSeconds * 1000, maxPlayers,
                        ).tournament
                        onCreated(created.id)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        errorMessage = services.texts.describe(e)
                    } finally {
                        isWorking = false
                    }
                }
            },
            modifier = Modifier.testTag("online_tournament_submit"),
            enabled = !isWorking && trimmedName.length in 3..40,
            icon = Icons.Filled.EmojiEvents,
        )
    }
}

/** Un tournoi : inscription, classement, rondes. L'écran interroge le serveur, ce qui fait aussi avancer les rondes. */
@Composable
internal fun TournamentScreen(id: String) {
    val navigator = LocalAppNavigator.current
    val services = rememberOnlineServices()
    val account = services.account
    val scope = rememberCoroutineScope()
    var tournament by remember { mutableStateOf<RemoteTournament?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isWorking by remember { mutableStateOf(false) }
    var isGone by remember { mutableStateOf(false) }
    // Parties déjà ouvertes automatiquement, pour ne pas rouvrir une partie que le joueur a fermée.
    var openedGames by rememberSaveable { mutableStateOf(listOf<String>()) }

    fun apply(new: RemoteTournament) {
        tournament = new
        // Nouvelle ronde : ma partie s'ouvre d'elle-même, une seule fois, si aucune autre partie en ligne n'est à l'écran.
        val gameId = new.myGameId ?: return
        if (services.gameSession == null && gameId !in openedGames) {
            openedGames = openedGames + gameId
            navigator.openOnlineGame(gameId)
        }
    }

    suspend fun load() {
        try {
            apply(account.api.tournament(id).tournament)
            errorMessage = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if ((e as? ApiError)?.status == 404) {
                isGone = true
                tournament = null
            } else {
                errorMessage = services.texts.describe(e)
            }
        }
    }

    fun act(action: suspend () -> Unit) {
        isWorking = true
        scope.launch {
            try {
                action()
                errorMessage = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorMessage = services.texts.describe(e)
            } finally {
                isWorking = false
            }
        }
    }

    fun leave() = act {
        account.api.leaveTournament(id)
        navigator.back()
    }

    // Relevé seulement au premier plan : pendant une partie, c'est l'écran de la partie qui a la main.
    LifecycleResumeEffect(id, account.isSignedIn) {
        var job: Job? = null
        if (account.isSignedIn) {
            job = scope.launch {
                while (!isGone) {
                    load()
                    tournament?.let { if (it.status == "finished" && it.joined) AppEvents.tournamentFinished(it.id) }
                    delay(if (tournament?.status == "finished") 30_000 else 4000)
                }
            }
        }
        onPauseOrDispose { job?.cancel() }
    }

    val current = tournament
    ArenaScrollScreen(title = current?.name ?: stringResource(R.string.online_tournament_title), onBack = navigator::back) {
        if (!account.isSignedIn) {
            SignedOutNotice()
            return@ArenaScrollScreen
        }
        errorMessage?.let { message ->
            ArenaCard {
                ErrorLabel(message)
                if (current == null) {
                    Spacer(Modifier.height(8.dp))
                    SecondaryButton(stringResource(CommonR.string.action_retry), { scope.launch { load() } }, Modifier.testTag("online_retry"))
                }
            }
        }
        when {
            isGone -> ArenaCard { Footnote(stringResource(R.string.online_tournament_gone), style = Theme.subheadline) }
            current != null -> {
                TournamentHeader(current)
                if (current.status == "open") {
                    Registration(
                        tournament = current,
                        isWorking = isWorking,
                        onStart = { act { apply(account.api.startTournament(id).tournament) } },
                        onJoin = { act { apply(account.api.joinTournament(id).tournament) } },
                        onLeave = ::leave,
                    )
                } else {
                    current.myGameId?.let { gameId ->
                        ArenaCard {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Footnote(stringResource(R.string.online_tournament_my_game_note))
                                PrimaryButton(
                                    stringResource(R.string.online_action_join_my_game), { navigator.openOnlineGame(gameId) },
                                    Modifier.testTag("online_tournament_my_game"), icon = Icons.Filled.PlayArrow,
                                )
                            }
                        }
                    }
                    Standings(current, account.user?.id)
                    for (round in current.schedule.orEmpty()) RoundCard(round)
                }
            }
            errorMessage == null ->
                CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).padding(top = 60.dp), color = Theme.colors.emerald)
        }
    }
}

@Composable
private fun TournamentHeader(tournament: RemoteTournament) {
    ArenaCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.EmojiEvents, contentDescription = null, tint = Theme.colors.gold, modifier = Modifier.size(32.dp))
            Spacer(Modifier.width(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    stringResource(
                        R.string.online_tournament_format,
                        stringResource(tournament.control.category.nameRes), tournament.control.label,
                    ),
                    style = Theme.subheadline.copy(fontWeight = FontWeight.SemiBold), color = Theme.colors.textPrimary,
                )
                Text(tournament.statusText(), style = Theme.footnote, color = Theme.colors.textSecondary)
                Text(
                    stringResource(R.string.online_tournament_organized_by, tournament.organizer.username),
                    style = Theme.footnote, color = Theme.colors.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun Registration(
    tournament: RemoteTournament,
    isWorking: Boolean,
    onStart: () -> Unit,
    onJoin: () -> Unit,
    onLeave: () -> Unit,
) {
    ArenaCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionTitle(stringResource(R.string.online_tournament_registered))
            for (standing in tournament.standings.orEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AvatarView(standing.user.avatar ?: "person.fill", neutralAvatar, size = 32.dp)
                    Text(standing.user.username, style = Theme.subheadline, color = Theme.colors.textPrimary)
                    if (standing.user.id == tournament.organizer.id) {
                        Text(stringResource(R.string.online_tournament_organizer), style = Theme.caption, color = Theme.colors.gold)
                    }
                }
            }
            when {
                tournament.isOrganizer -> {
                    PrimaryButton(
                        stringResource(R.string.online_action_start_tournament), onStart,
                        Modifier.testTag("online_tournament_start"),
                        enabled = !isWorking && tournament.playerCount >= 3, icon = Icons.Filled.PlayArrow,
                    )
                    if (tournament.playerCount < 3) Footnote(stringResource(R.string.online_tournament_needs_three))
                    SecondaryButton(
                        stringResource(R.string.online_action_cancel_tournament), onLeave,
                        Modifier.testTag("online_tournament_cancel"), enabled = !isWorking, contentColor = Theme.colors.danger,
                    )
                }
                tournament.joined -> {
                    Footnote(stringResource(R.string.online_tournament_joined_note))
                    SecondaryButton(
                        stringResource(R.string.online_action_leave_tournament), onLeave,
                        Modifier.testTag("online_tournament_leave"), enabled = !isWorking,
                    )
                }
                else -> PrimaryButton(
                    stringResource(R.string.online_action_join_tournament), onJoin,
                    Modifier.testTag("online_tournament_join"),
                    enabled = !isWorking && tournament.playerCount < tournament.maxPlayers, icon = Icons.Filled.PersonAdd,
                )
            }
        }
    }
}

private fun points(value: Double): String = DecimalFormat("0.##").format(value)

@Composable
private fun Standings(tournament: RemoteTournament, myId: String?) {
    val finished = tournament.status == "finished"
    ArenaCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionTitle(stringResource(if (finished) R.string.online_tournament_final_standings else R.string.online_tournament_standings))
            Row {
                Text(stringResource(R.string.online_tournament_column_player), Modifier.weight(1f), style = Theme.caption, color = Theme.colors.textSecondary)
                Text(stringResource(R.string.online_tournament_column_games), Modifier.width(56.dp), style = Theme.caption, color = Theme.colors.textSecondary, textAlign = TextAlign.End)
                Text(stringResource(R.string.online_tournament_column_tiebreak), Modifier.width(44.dp), style = Theme.caption, color = Theme.colors.textSecondary, textAlign = TextAlign.End)
                Text(stringResource(R.string.online_tournament_column_points), Modifier.width(52.dp), style = Theme.caption, color = Theme.colors.textSecondary, textAlign = TextAlign.End)
            }
            val numbers = Theme.subheadline.copy(fontFeatureSettings = "tnum")
            for (standing in tournament.standings.orEmpty()) {
                Row(Modifier.semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${standing.rank}", Modifier.width(28.dp),
                        style = numbers.copy(fontWeight = FontWeight.Bold),
                        color = if (standing.rank == 1 && finished) Theme.colors.gold else Theme.colors.textSecondary,
                    )
                    Text(
                        standing.user.username, Modifier.weight(1f),
                        style = Theme.subheadline.copy(fontWeight = if (standing.user.id == myId) FontWeight.Bold else FontWeight.Normal),
                        color = Theme.colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text("${standing.played}", Modifier.width(56.dp), style = numbers, color = Theme.colors.textPrimary, textAlign = TextAlign.End)
                    Text(points(standing.tieBreak), Modifier.width(44.dp), style = numbers, color = Theme.colors.textPrimary, textAlign = TextAlign.End)
                    Text(
                        points(standing.points), Modifier.width(52.dp),
                        style = numbers.copy(fontWeight = FontWeight.Bold), color = Theme.colors.textPrimary, textAlign = TextAlign.End,
                    )
                }
            }
            Footnote(stringResource(R.string.online_tournament_standings_note), style = Theme.caption)
        }
    }
}

@Composable
private fun RoundCard(round: RemoteTournament.Round) {
    ArenaCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle(stringResource(R.string.online_tournament_round, round.round))
            for (pairing in round.pairings) {
                Row(Modifier.semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.CenterVertically) {
                    val white = pairing.white
                    val black = pairing.black
                    if (white != null && black != null) {
                        Text(
                            "${white.username} – ${black.username}", Modifier.weight(1f),
                            style = Theme.subheadline, color = Theme.colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    } else {
                        Text(
                            stringResource(R.string.online_tournament_bye, (white ?: black)?.username ?: "?"), Modifier.weight(1f),
                            style = Theme.subheadline, color = Theme.colors.textSecondary,
                        )
                    }
                    Text(
                        when (pairing.result) {
                            null -> stringResource(R.string.online_tournament_result_running)
                            "1/2-1/2" -> "½-½"
                            "bye" -> "1"
                            "0-0" -> stringResource(R.string.online_tournament_result_double_forfeit)
                            else -> pairing.result.orEmpty()
                        },
                        style = Theme.subheadline.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                        color = if (pairing.result == null) Theme.colors.emerald else Theme.colors.textPrimary,
                    )
                }
            }
        }
    }
}
