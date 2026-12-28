package fr.matthieu_lebihan.echecs.learn

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import fr.matthieu_lebihan.echecs.common.data.JsonFile
import fr.matthieu_lebihan.echecs.core.Evaluation
import fr.matthieu_lebihan.echecs.core.Game
import fr.matthieu_lebihan.echecs.core.GameReview
import fr.matthieu_lebihan.echecs.core.PieceColor
import fr.matthieu_lebihan.echecs.engine.ChessEngine
import fr.matthieu_lebihan.echecs.engine.EngineScore
import fr.matthieu_lebihan.echecs.engine.SearchLimit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.io.File

/**
 * Analyse complète d'une partie : une évaluation de Stockfish par position.
 * Méthode et seuils : docs/ARCHITECTURE.md, « Analyse de partie ».
 */
@Serializable
data class GameAnalysis(
    /** Profondeur de recherche demandée pour chaque position. */
    val depth: Int,
    val engineName: String,
    /** Évaluations du point de vue des Blancs, de la position initiale à la position finale. */
    val evaluations: List<Evaluation>,
    /** Variante principale du moteur (UCI) pour chaque position ; vide si la partie y est terminée. */
    val lines: List<List<String>>,
) {
    fun review(game: Game): GameReview {
        val playedBest = game.moves.mapIndexed { index, played ->
            index < lines.size && lines[index].firstOrNull() == played.move.uci
        }
        return GameReview(evaluations = evaluations, firstMover = game.initialPosition.sideToMove, playedBest = playedBest)
    }

    companion object {
        /** Profondeur de recherche demandée pour chaque position. */
        const val searchDepth = 12

        /**
         * Interroge le moteur sur chaque position de la partie. Renvoie `null` si le moteur ne répond pas ;
         * l'annulation de la coroutine interrompt la recherche en cours (et se propage).
         */
        suspend fun compute(
            game: Game,
            engine: ChessEngine,
            engineName: () -> String,
            progress: (Int) -> Unit = {},
        ): GameAnalysis? {
            val evaluations = ArrayList<Evaluation>()
            val lines = ArrayList<List<String>>()
            for (ply in 0..game.moves.size) {
                val position = game.position(atPly = ply)
                if (position.legalMoves().isEmpty()) {
                    // Mat ou pat : le résultat est connu, le moteur n'est pas interrogé.
                    val whiteScore = if (position.isCheck) (if (position.sideToMove == PieceColor.white) 0.0 else 1.0) else 0.5
                    evaluations.add(Evaluation.Finished(whiteScore))
                    lines.add(emptyList())
                } else {
                    val result = try {
                        engine.search(fen = position.fen, limit = SearchLimit.Depth(searchDepth))
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        return null
                    }
                    val line = result.lines.firstOrNull() ?: return null
                    evaluations.add(evaluation(line.score, position.sideToMove))
                    lines.add(line.moves.take(6))
                }
                progress(ply + 1)
            }
            return GameAnalysis(depth = searchDepth, engineName = engineName(), evaluations = evaluations, lines = lines)
        }

        /** Évaluation du moteur (camp au trait) ramenée au point de vue des Blancs. */
        fun evaluation(score: EngineScore, sideToMove: PieceColor): Evaluation {
            val sign = if (sideToMove == PieceColor.white) 1 else -1
            return when (score) {
                is EngineScore.Centipawns -> Evaluation.Centipawns(sign * score.value)
                is EngineScore.Mate -> Evaluation.Mate(sign * score.moves)
            }
        }
    }
}

/** Analyses déjà calculées, conservées sur l'appareil (un fichier JSON par partie, dossier `analyses`). */
class AnalysisCache(dataDirectory: File) {
    private val directory = File(dataDirectory, "analyses")

    private fun file(id: String) = JsonFile(File(directory, "${id.replace(Regex("[^A-Za-z0-9_-]"), "_")}.json"), GameAnalysis.serializer())

    fun load(id: String): GameAnalysis? = file(id).load()

    fun save(analysis: GameAnalysis, id: String) = file(id).save(analysis)

    fun remove(id: String) = file(id).delete()

    fun removeAll() {
        directory.deleteRecursively()
    }
}

/**
 * Pilote l'analyse d'une partie par le moteur et en publie l'avancement. Un seul exemplaire sert l'écran de
 * relecture : [open] le rattache à une partie (et abandonne ce qui concernait la précédente).
 */
class GameAnalyzer(
    private val engine: ChessEngine,
    private val cache: AnalysisCache,
    private val scope: CoroutineScope,
    private val engineName: () -> String,
) {
    sealed interface Phase {
        data object Idle : Phase
        data class Running(val done: Int, val total: Int) : Phase
        data object Failed : Phase
    }

    var phase: Phase by mutableStateOf(Phase.Idle)
        private set
    var analysis: GameAnalysis? by mutableStateOf(null)
        private set

    /** Partie à laquelle [phase] et [analysis] se rapportent. */
    var gameId: String? by mutableStateOf(null)
        private set

    /** Appelé quand une analyse vient d'être menée à son terme (pas au rechargement du cache). */
    var onFinished: () -> Unit = {}

    private var job: Job? = null

    /** Rattache l'analyseur à une partie et relit son analyse en cache, si elle correspond à la partie. */
    fun open(id: String, expectedPositions: Int) {
        if (gameId != id) {
            job?.cancel()
            job = null
            phase = Phase.Idle
            analysis = null
            gameId = id
        }
        loadCached(id, expectedPositions)
    }

    fun loadCached(id: String, expectedPositions: Int) {
        if (analysis != null || gameId != id) return
        val cached = cache.load(id) ?: return
        if (cached.evaluations.size == expectedPositions) analysis = cached
    }

    val isRunning: Boolean get() = job != null

    fun start(game: Game, id: String) {
        if (job != null) return
        if (gameId != id) {
            analysis = null
            gameId = id
        }
        val total = game.moves.size + 1
        phase = Phase.Running(done = 0, total = total)
        lateinit var mine: Job
        mine = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val result = GameAnalysis.compute(game, engine, engineName) { done ->
                    if (job === mine) phase = Phase.Running(done = done, total = total)
                }
                // Entre-temps l'analyseur a pu être rattaché à une autre partie : ce résultat ne le concerne plus.
                if (job !== mine) return@launch
                job = null
                if (result != null) {
                    cache.save(result, id)
                    analysis = result
                    phase = Phase.Idle
                    onFinished()
                } else {
                    phase = Phase.Failed
                }
            } finally {
                if (job === mine) {
                    job = null
                    phase = Phase.Idle
                }
            }
        }
        job = mine
        mine.start()
    }

    fun cancel() {
        job?.cancel()
    }
}
