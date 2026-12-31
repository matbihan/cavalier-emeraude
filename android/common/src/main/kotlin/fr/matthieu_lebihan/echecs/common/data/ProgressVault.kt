package fr.matthieu_lebihan.echecs.common.data

import fr.matthieu_lebihan.echecs.common.model.Assists
import fr.matthieu_lebihan.echecs.common.model.GameMode
import fr.matthieu_lebihan.echecs.common.model.GameSetup
import fr.matthieu_lebihan.echecs.common.model.Opponent
import fr.matthieu_lebihan.echecs.common.model.SavedGame
import fr.matthieu_lebihan.echecs.core.EngagementState
import fr.matthieu_lebihan.echecs.core.SyncGame
import fr.matthieu_lebihan.echecs.core.SyncResponse
import fr.matthieu_lebihan.echecs.core.TimeControl
import fr.matthieu_lebihan.echecs.core.TrainingProgress
import java.util.UUID

/**
 * Progression du joueur sur cet appareil, telle que la synchronisation la lit et la complète. Fournie par le module
 * d'apprentissage au module en ligne, qui ne se connaissent pas.
 */
interface ProgressVault {
    val games: List<SavedGame>
    val training: TrainingProgress
    val engagement: EngagementState

    /** Numéro du jour calendaire local. */
    val today: Int

    /** Appelé après un changement dû au joueur. */
    var onLocalChange: () -> Unit

    /** Appelé après la suppression, par le joueur, de parties de l'historique. */
    var onPlayerDelete: (List<SavedGame>) -> Unit

    /** Ajoute ce qui vient du compte, sans rien compter pour les missions du jour. */
    fun merge(response: SyncResponse, added: List<SavedGame>, removed: Set<String>, requestDay: Int)

    /** La progression rejoint un compte : son niveau, jamais comparé, n'écrase pas celui du compte. */
    fun forgetLevelDate()

    /** La progression quitte son compte. */
    fun absorbOthers()

    /** Efface la progression de l'appareil. */
    fun clear()
}

val SavedGame.syncKey: String get() = SyncGame.keyOf(id, (setup.mode as? GameMode.Online)?.gameId)

/** `null` pour une partie sans résultat. */
val SavedGame.syncValue: SyncGame?
    get() {
        val outcome = outcome ?: return null
        val mode = setup.mode
        return SyncGame(
            key = syncKey, id = id.lowercase(), startedAt = startedAt, endedAt = endedAt,
            mode = when (mode) {
                is GameMode.Ai -> SyncGame.Mode.ai
                GameMode.Local -> SyncGame.Mode.local
                is GameMode.Online -> SyncGame.Mode.online
            },
            opponent = (mode as? GameMode.Ai)?.opponentId, gameId = (mode as? GameMode.Online)?.gameId,
            color = SyncGame.Side.of(setup.humanColor), white = setup.whiteName, black = setup.blackName,
            pgn = pgn, plies = plyCount, outcome = SyncGame.Outcome.of(outcome),
            clock = setup.timeControl?.let { SyncGame.Clock(it.initialSeconds, it.incrementSeconds) }, moveTimes = moveTimes,
            assists = with(setup.assists) { SyncGame.Assists(hints, undo, threats, explanations) },
        )
    }

/** `null` pour une partie que cette version de l'application ne sait pas représenter. */
fun SyncGame.toSavedGame(): SavedGame? {
    if (runCatching { UUID.fromString(id) }.isFailure) return null
    val mode = when (mode) {
        SyncGame.Mode.ai -> GameMode.Ai(opponent?.takeIf { Opponent.byId(it) != null } ?: return null)
        SyncGame.Mode.local -> GameMode.Local
        SyncGame.Mode.online -> GameMode.Online(gameId ?: return null)
    }
    return SavedGame(
        id = id, startedAt = startedAt, endedAt = endedAt,
        setup = GameSetup(
            mode = mode, humanColor = color.color,
            timeControl = clock?.let { TimeControl(minutes = 0, increment = it.increment).copy(initialSeconds = it.initial) },
            whiteName = white, blackName = black,
            assists = assists?.let { Assists(it.hints, it.undo, it.threats, it.explanations) } ?: Assists(),
        ),
        pgn = pgn, outcome = outcome.value ?: return null, plyCount = plies, moveTimes = moveTimes,
    )
}
