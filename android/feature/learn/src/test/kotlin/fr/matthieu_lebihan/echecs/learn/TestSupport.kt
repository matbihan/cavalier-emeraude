package fr.matthieu_lebihan.echecs.learn

import fr.matthieu_lebihan.echecs.common.model.GameMode
import fr.matthieu_lebihan.echecs.common.model.GameSetup
import fr.matthieu_lebihan.echecs.common.model.SavedGame
import fr.matthieu_lebihan.echecs.core.Game
import fr.matthieu_lebihan.echecs.core.GameOutcome
import fr.matthieu_lebihan.echecs.core.Move
import fr.matthieu_lebihan.echecs.core.PieceColor
import fr.matthieu_lebihan.echecs.core.Position
import fr.matthieu_lebihan.echecs.core.TimeControl
import fr.matthieu_lebihan.echecs.core.WinReason
import fr.matthieu_lebihan.echecs.core.pgn
import fr.matthieu_lebihan.echecs.engine.ChessEngine
import fr.matthieu_lebihan.echecs.engine.EngineLine
import fr.matthieu_lebihan.echecs.engine.EngineScore
import fr.matthieu_lebihan.echecs.engine.SearchLimit
import fr.matthieu_lebihan.echecs.engine.SearchResult
import kotlinx.coroutines.awaitCancellation

/** Vingt demi-coups d'une partie espagnole fermée. */
val spanish = listOf(
    "e2e4", "e7e5", "g1f3", "b8c6", "f1b5", "a7a6", "b5a4", "g8f6", "e1g1", "f8e7",
    "f1e1", "b7b5", "a4b3", "d7d6", "c2c3", "e8g8", "h2h3", "c6a5", "b3c2", "c7c5",
)

/** Mat du lion : les Noirs matent au deuxième coup. */
val foolsMate = listOf("f2f3", "e7e5", "g2g4", "d8h4")

fun gameOf(moves: List<String>): Game {
    val game = Game()
    for (uci in moves) game.play(Move(uci)!!)
    return game
}

fun savedGame(
    id: String,
    moves: List<String> = spanish,
    mode: GameMode = GameMode.Ai(3),
    humanColor: PieceColor = PieceColor.white,
    outcome: GameOutcome? = GameOutcome.Win(PieceColor.white, WinReason.resignation),
    timeControl: TimeControl? = null,
    endedAt: Long? = 0L,
    whiteName: String = "Moi",
    blackName: String = "Ordinateur",
): SavedGame = SavedGame(
    id = id, startedAt = endedAt ?: 0L, endedAt = endedAt,
    setup = GameSetup(mode, humanColor = humanColor, timeControl = timeControl, whiteName = whiteName, blackName = blackName),
    pgn = gameOf(moves).pgn(), outcome = outcome, plyCount = moves.size,
)

/**
 * Faux moteur : répond à chaque position par son premier coup légal et une évaluation fixe.
 * @param failAt numéro (à partir de 1) de la recherche qui échoue.
 * @param hangAt numéro de la recherche qui ne répond jamais (jusqu'à l'annulation).
 */
class FakeEngine(private val centipawns: Int = 30, private val failAt: Int? = null, private val hangAt: Int? = null) : ChessEngine {
    val searched = ArrayList<String>()
    var depths = HashSet<Int>()
    var cancelled = false

    override suspend fun search(fen: String, moves: List<String>, limit: SearchLimit, multiPV: Int, skillLevel: Int): SearchResult {
        searched.add(fen)
        (limit as? SearchLimit.Depth)?.let { depths.add(it.depth) }
        if (searched.size == failAt) throw IllegalStateException("moteur arrêté")
        if (searched.size == hangAt) {
            try {
                awaitCancellation()
            } finally {
                cancelled = true
            }
        }
        val best = Position(fen).legalMoves().first().uci
        return SearchResult(best, listOf(EngineLine(rank = 1, depth = 12, score = EngineScore.Centipawns(centipawns), moves = listOf(best))))
    }

    override suspend fun newGame() = Unit
}
