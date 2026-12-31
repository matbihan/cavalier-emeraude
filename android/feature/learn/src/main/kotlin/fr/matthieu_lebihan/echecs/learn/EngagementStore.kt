package fr.matthieu_lebihan.echecs.learn

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import fr.matthieu_lebihan.echecs.common.data.GameStore
import fr.matthieu_lebihan.echecs.common.data.JsonFile
import fr.matthieu_lebihan.echecs.common.model.GameMode
import fr.matthieu_lebihan.echecs.common.model.HumanResult
import fr.matthieu_lebihan.echecs.core.Achievement
import fr.matthieu_lebihan.echecs.core.DailyMissions
import fr.matthieu_lebihan.echecs.core.EngagementEvent
import fr.matthieu_lebihan.echecs.core.EngagementState
import fr.matthieu_lebihan.echecs.core.GameOutcome
import fr.matthieu_lebihan.echecs.core.LessonCatalog
import fr.matthieu_lebihan.echecs.core.PieceColor
import fr.matthieu_lebihan.echecs.core.PlayerRecord
import fr.matthieu_lebihan.echecs.core.SyncResponse
import fr.matthieu_lebihan.echecs.core.WinReason
import fr.matthieu_lebihan.echecs.core.absorbOthers
import fr.matthieu_lebihan.echecs.core.merge
import java.io.File

/**
 * Missions du jour et succès, calculés sur les données réelles de l'appareil et conservés en JSON
 * (`engagement.json`).
 *
 * @param today numéro du jour calendaire local (voir [DailyMissions.dayNumber]) ; remplaçable en test.
 */
class EngagementStore(
    private val store: GameStore,
    private val training: TrainingStore,
    directory: File,
    private val today: () -> Int = { DailyMissions.dayNumber() },
) {
    private val file = JsonFile(File(directory, "engagement.json"), EngagementState.serializer())

    var state: EngagementState by mutableStateOf(file.load() ?: EngagementState(day = today()))
        private set
    var record: PlayerRecord by mutableStateOf(PlayerRecord())
        private set

    /** Succès obtenus depuis le dernier affichage, à annoncer au joueur (voir [takePendingUnlocks]). */
    var pendingUnlocks: List<Achievement> = emptyList()
        private set

    /** Appelé à chaque [refresh], avec « les missions du jour sont toutes faites » : replanifie le rappel. */
    var onRefresh: (doneToday: Boolean) -> Unit = {}

    init {
        refresh()
    }

    fun handle(event: EngagementEvent) {
        state = state.record(event, day = today())
        refresh()
    }

    /** Note un tournoi terminé auquel le joueur a participé (appelé par le module en ligne). */
    fun noteTournament(id: String) {
        if (state.tournaments.contains(id)) return
        state = state.noteTournament(id)
        refresh()
    }

    // Synchronisation

    fun merge(remote: SyncResponse.Engagement, requestDay: Int) {
        state = state.merge(remote, requestDay)
        refresh()
    }

    fun absorbOthers() {
        state = state.absorbOthers()
        refresh()
    }

    fun reset() {
        state = EngagementState(day = today())
        refresh()
    }

    /** Recalcule les faits, passe au jour courant, détecte les nouveaux succès et replanifie le rappel. */
    fun refresh() {
        val rolled = state.roll(to = today())
        val facts = makeRecord(rolled)
        val (next, fresh) = rolled.unlockNew(facts)
        state = next
        record = facts
        pendingUnlocks = pendingUnlocks + fresh
        file.save(next)
        onRefresh(next.allDone)
    }

    /** Renvoie les succès à annoncer et vide la liste : chacun n'est annoncé qu'une fois. */
    fun takePendingUnlocks(): List<Achievement> {
        val unlocked = pendingUnlocks
        pendingUnlocks = emptyList()
        return unlocked
    }

    val unlockedCount: Int get() = state.unlocked.size

    private fun makeRecord(state: EngagementState): PlayerRecord {
        var games = 0; var wins = 0; var winsAsBlack = 0; var bestWinStreak = 0
        var strongest = 0; var fastestMate: Int? = null; var onlineGames = 0; var onlineWins = 0
        var streak = 0
        // L'historique est rangé du plus récent au plus ancien.
        for (game in store.games.asReversed()) {
            val result = game.humanResult ?: continue
            val mode = game.setup.mode
            games += 1
            if (mode.isOnline) onlineGames += 1
            if (result != HumanResult.win) {
                streak = 0
                continue
            }
            wins += 1
            streak += 1
            bestWinStreak = maxOf(bestWinStreak, streak)
            if (game.setup.humanColor == PieceColor.black) winsAsBlack += 1
            if (mode.isOnline) onlineWins += 1
            if (mode is GameMode.Ai) strongest = maxOf(strongest, mode.opponentId)
            val outcome = game.outcome
            if (outcome is GameOutcome.Win && outcome.reason == WinReason.checkmate) {
                val moves = (game.plyCount + 1) / 2
                fastestMate = minOf(fastestMate ?: moves, moves)
            }
        }
        val progress = training.progress
        return PlayerRecord(
            games = games, wins = wins, winsAsBlack = winsAsBlack, bestWinStreak = bestWinStreak,
            strongestOpponentBeaten = strongest, fastestMate = fastestMate, onlineGames = onlineGames,
            onlineWins = onlineWins, puzzlesSolved = progress.solved.size, puzzlesFirstTry = progress.solvedFirstTry.size,
            lessonsCompleted = LessonCatalog.all.count { progress.completedLessons.contains(it.id) },
            lessonCount = LessonCatalog.all.size, analyses = state.totalAnalyses, perfectDays = state.perfectDays.size,
            tournaments = state.tournaments.size,
        )
    }
}
