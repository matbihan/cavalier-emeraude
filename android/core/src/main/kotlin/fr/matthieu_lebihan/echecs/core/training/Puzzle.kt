package fr.matthieu_lebihan.echecs.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@Serializable
enum class PuzzleTheme {
    mateIn1, mateIn2, mateIn3,

    /** Un seul coup donne un avantage décisif (gain de matériel, attaque gagnante). */
    advantage;

    val rawValue: String get() = name

    /** Nombre de coups du mat, pour les thèmes de mat. */
    val mateLength: Int?
        get() = when (this) {
            mateIn1 -> 1
            mateIn2 -> 2
            mateIn3 -> 3
            advantage -> null
        }

    companion object {
        operator fun invoke(rawValue: String): PuzzleTheme? = entries.firstOrNull { it.name == rawValue }
    }
}

/**
 * Problème tactique. Les solutions du recueil embarqué ont été produites et contrôlées par Stockfish
 * (voir Tools/PuzzleForge et docs/ARCHITECTURE.md).
 */
@Serializable
data class Puzzle(
    val id: String,
    val fen: String,
    val moves: List<String>,
    val theme: PuzzleTheme,
    /** Difficulté estimée de 1 (facile) à 5, d'après la longueur et la nature de la solution. */
    val level: Int,
) {
    val line: TrainingLine
        get() = TrainingLine(fen = fen, moves = moves, endsInMate = theme.mateLength != null)

    sealed class ValidationError(message: String) : Exception(message) {
        data class Line(val error: TrainingLineError) : ValidationError("suite invalide : ${error.message}")
        data object WrongMateLength : ValidationError("longueur de mat incorrecte")
        data object LevelOutOfRange : ValidationError("niveau hors limites")
    }

    @Throws(ValidationError::class)
    fun validate() {
        try {
            line.validate()
        } catch (error: TrainingLineError) {
            throw ValidationError.Line(error)
        }
        val length = theme.mateLength
        if (length != null && line.solverMoveCount != length) throw ValidationError.WrongMateLength
        if (level !in 1..5) throw ValidationError.LevelOutOfRange
    }
}

object PuzzleLibrary {
    /** Recueil embarqué, trié par difficulté croissante. Liste vide si la ressource est illisible. */
    val bundled: List<Puzzle> by lazy {
        try {
            val text = PuzzleLibrary::class.java.getResourceAsStream("/puzzles.json")
                ?.use { it.readBytes().toString(Charsets.UTF_8) }
            if (text == null) emptyList() else Json.decodeFromString(ListSerializer(Puzzle.serializer()), text)
        } catch (_: Exception) {
            emptyList()
        }
    }
}
