package fr.matthieu_lebihan.echecs.play

import fr.matthieu_lebihan.echecs.common.data.AppSettings
import fr.matthieu_lebihan.echecs.common.data.GameStore
import fr.matthieu_lebihan.echecs.common.data.MemoryKeyValueStore
import fr.matthieu_lebihan.echecs.common.data.SoundEffect
import fr.matthieu_lebihan.echecs.common.model.Assists
import fr.matthieu_lebihan.echecs.common.model.GameMode
import fr.matthieu_lebihan.echecs.common.model.GameSetup
import fr.matthieu_lebihan.echecs.common.model.Opponent
import fr.matthieu_lebihan.echecs.core.Move
import fr.matthieu_lebihan.echecs.core.PieceColor
import fr.matthieu_lebihan.echecs.core.TimeControl
import fr.matthieu_lebihan.echecs.engine.ChessEngine
import fr.matthieu_lebihan.echecs.engine.EngineLine
import fr.matthieu_lebihan.echecs.engine.EngineScore
import fr.matthieu_lebihan.echecs.engine.SearchLimit
import fr.matthieu_lebihan.echecs.engine.SearchResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import java.io.File
import java.nio.file.Files
import kotlin.random.Random

/** Faux moteur : enregistre les demandes et répond par des fonctions fournies par le test. */
class FakeEngine : ChessEngine {
    data class Request(val fen: String, val moves: List<String>, val limit: SearchLimit, val multiPV: Int, val skillLevel: Int) {
        /** Les analyses d'aide portent sur une position seule, à profondeur fixe. */
        val isAnalysis: Boolean get() = moves.isEmpty() && limit == SearchLimit.Depth(MoveFeedback.analysisDepth) && multiPV == 1
    }

    val requests = ArrayList<Request>()
    var newGames = 0
    var cancelledAnalyses = 0

    /** Si présent, les analyses d'aide attendent sa complétion (recherche longue). */
    var analysisHold: CompletableDeferred<Unit>? = null

    /** Si vrai, toute recherche échoue. */
    var failing = false

    var computer: (Request) -> SearchResult = { SearchResult(null, emptyList()) }
    var analyse: (Request) -> SearchResult = { SearchResult(null, emptyList()) }

    val computerRequests: List<Request> get() = requests.filterNot { it.isAnalysis }
    val analysisRequests: List<Request> get() = requests.filter { it.isAnalysis }

    override suspend fun search(fen: String, moves: List<String>, limit: SearchLimit, multiPV: Int, skillLevel: Int): SearchResult {
        val request = Request(fen, moves, limit, multiPV, skillLevel)
        requests.add(request)
        if (failing) throw IllegalStateException("moteur indisponible")
        if (!request.isAnalysis) return computer(request)
        try {
            analysisHold?.await()
        } catch (error: CancellationException) {
            cancelledAnalyses += 1
            throw error
        }
        return analyse(request)
    }

    override suspend fun newGame() {
        newGames += 1
    }
}

class FakeSounds : GameSounds {
    val played = ArrayList<SoundEffect>()
    var selections = 0

    override fun play(effect: SoundEffect) {
        played.add(effect)
    }

    override fun selection() {
        selections += 1
    }
}

/** Aléa fixé : tire toujours le premier élément ; `double` est la valeur renvoyée par `nextDouble()`. */
class FixedRandom(private val double: Double = 0.0) : Random() {
    override fun nextBits(bitCount: Int): Int = 0
    override fun nextDouble(): Double = double
}

/** Environnement d'une session de test : horloge virtuelle, dossier temporaire, faux moteur et faux sons. */
@OptIn(ExperimentalCoroutinesApi::class)
class Harness(private val scope: TestScope, random: Random = FixedRandom()) {
    val directory: File = Files.createTempDirectory("play-tests").toFile()
    val engine = FakeEngine()
    val sounds = FakeSounds()
    val settings = AppSettings(MemoryKeyValueStore())
    val store = GameStore(directory)
    val services = GameServices(
        engine = engine,
        store = store,
        settings = settings,
        sounds = sounds,
        scope = scope.backgroundScope,
        now = { scope.testScheduler.currentTime / 1000.0 },
        random = random,
    )

    fun session(setup: GameSetup): GameSession = GameSession(setup, services).also { scope.runCurrent() }

    /** Avance l'horloge virtuelle et exécute tout ce qui est arrivé à échéance. */
    fun advance(milliseconds: Long) {
        scope.advanceTimeBy(milliseconds)
        scope.runCurrent()
    }

    fun delete() {
        directory.deleteRecursively()
    }
}

fun opponent(id: Int): Opponent = Opponent.byId(id)!!

fun computerSetup(
    opponentId: Int = 10,
    humanColor: PieceColor = PieceColor.white,
    assists: Assists = Assists.none,
    timeControl: TimeControl? = null,
): GameSetup = GameSetup.againstComputer(opponent(opponentId), humanColor, "Camille", timeControl, assists)

fun localSetup(timeControl: TimeControl? = null, autoFlip: Boolean = true): GameSetup =
    GameSetup(mode = GameMode.Local, timeControl = timeControl, whiteName = "Blancs", blackName = "Noirs", assists = Assists.none, autoFlip = autoFlip)

fun move(uci: String): Move = Move(uci)!!

fun line(score: Int, vararg moves: String, rank: Int = 1, depth: Int = 12): EngineLine =
    EngineLine(rank, depth, EngineScore.Centipawns(score), moves.toList())

fun result(vararg lines: EngineLine): SearchResult = SearchResult(lines.firstOrNull()?.moves?.firstOrNull(), lines.toList())
