package fr.matthieu_lebihan.echecs.engine

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Évaluation renvoyée par le moteur, du point de vue du camp au trait. */
@Serializable
sealed interface EngineScore {
    @Serializable
    @SerialName("cp")
    data class Centipawns(val value: Int) : EngineScore

    /** Mat en `moves` coups (négatif : le camp au trait se fait mater). */
    @Serializable
    @SerialName("mate")
    data class Mate(val moves: Int) : EngineScore

    /** Valeur en centipions bornée, pratique pour comparer deux évaluations. */
    val clampedCentipawns: Int
        get() = when (this) {
            is Centipawns -> value.coerceIn(-2000, 2000)
            is Mate -> if (moves > 0) 2000 else -2000
        }
}

/** Une variante principale calculée par le moteur. */
data class EngineLine(
    /** Rang MultiPV (1 = meilleure ligne). */
    val rank: Int,
    val depth: Int,
    val score: EngineScore,
    /** Coups en notation UCI. */
    val moves: List<String>,
)

data class SearchResult(
    /** Coup choisi par le moteur (UCI), `null` s'il n'y a aucun coup légal. */
    val bestMove: String?,
    /** Variantes à la plus grande profondeur atteinte, triées par rang. */
    val lines: List<EngineLine>,
)

sealed interface SearchLimit {
    data class Depth(val depth: Int) : SearchLimit
    data class MoveTime(val milliseconds: Int) : SearchLimit
}

/** Transport UCI : le moteur natif en production, un faux en test. */
interface UciTransport {
    fun start()
    fun send(line: String)

    /** Bloque jusqu'à la prochaine ligne ; `null` quand le moteur s'est arrêté. */
    fun readLine(): String?
}

/** Ce dont l'application a besoin du moteur ; permet de le remplacer dans les tests. */
interface ChessEngine {
    suspend fun search(
        fen: String,
        moves: List<String> = emptyList(),
        limit: SearchLimit,
        multiPV: Int = 1,
        skillLevel: Int = 20,
    ): SearchResult

    suspend fun newGame()
}
