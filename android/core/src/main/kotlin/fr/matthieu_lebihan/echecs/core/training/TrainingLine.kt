@file:OptIn(ExperimentalSerializationApi::class)

package fr.matthieu_lebihan.echecs.core

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

/** Suite de coups à retrouver : exercice de leçon ou problème tactique. */
@Serializable
data class TrainingLine(
    /** Position de départ ; le camp au trait est celui qui résout. */
    val fen: String,
    /** Coups UCI alternés : coup attendu, réponse adverse, coup attendu… Se termine par un coup attendu. */
    val moves: List<String>,
    /** La suite se conclut par un mat : tout coup qui mate est alors accepté au dernier coup. */
    @EncodeDefault val endsInMate: Boolean = false,
    /** Autres coups acceptés quand la suite ne compte qu'un seul coup. */
    @EncodeDefault val alternatives: List<String> = emptyList(),
) {
    /** Nombre de coups que le joueur doit trouver. */
    val solverMoveCount: Int get() = (moves.size + 1) / 2

    /** Vérifie que la suite est jouable de bout en bout. Renvoie la position finale. */
    @Throws(TrainingLineError::class)
    fun validate(): Position {
        var position = try {
            Position(fen)
        } catch (_: FENError) {
            throw TrainingLineError.InvalidFEN
        }
        if (moves.isEmpty()) throw TrainingLineError.EmptyLine
        if (moves.size % 2 != 1) throw TrainingLineError.EndsWithReply
        if (alternatives.isNotEmpty() && moves.size != 1) throw TrainingLineError.AlternativesOnLongLine
        for (uci in alternatives) {
            val move = Move(uci)
            if (move == null || !position.isLegal(move)) throw TrainingLineError.IllegalAlternative(uci)
        }
        for ((index, uci) in moves.withIndex()) {
            val move = Move(uci)
            if (move == null || !position.isLegal(move)) throw TrainingLineError.IllegalMove(index, uci)
            position = position.applying(move)
        }
        if (endsInMate && !position.isCheckmate) throw TrainingLineError.DoesNotEndInMate
        return position
    }
}

sealed class TrainingLineError(message: String) : Exception(message) {
    data object InvalidFEN : TrainingLineError("FEN invalide")
    data object EmptyLine : TrainingLineError("suite vide")

    /** La suite doit se terminer par un coup du joueur. */
    data object EndsWithReply : TrainingLineError("la suite se termine par une réponse adverse")
    data class IllegalMove(val index: Int, val uci: String) : TrainingLineError("coup illégal $uci (rang $index)")
    data class IllegalAlternative(val uci: String) : TrainingLineError("variante illégale $uci")
    data object AlternativesOnLongLine : TrainingLineError("variantes sur une suite de plusieurs coups")
    data object DoesNotEndInMate : TrainingLineError("la suite ne se termine pas par un mat")
}

val Position.isCheckmate: Boolean get() = isCheck && legalMoves().isEmpty()
val Position.isStalemate: Boolean get() = !isCheck && legalMoves().isEmpty()

/**
 * Déroulement d'une suite d'entraînement : contrôle chaque coup du joueur et joue les réponses.
 *
 * Objet mutable ([play] avance dans la suite) ; [copy] en donne une copie indépendante.
 * `TrainingRun(line)` lève [TrainingLineError] si la suite est invalide.
 */
class TrainingRun private constructor(
    val line: TrainingLine,
    val solver: PieceColor,
    position: Position,
    lastMove: Move?,
    private var cursor: Int,
) {
    sealed interface Verdict {
        data object Wrong : Verdict

        /** Coup accepté. `reply` est la réponse adverse déjà jouée, s'il y en a une. */
        data class Correct(val reply: Move?, val solved: Boolean) : Verdict
    }

    var position: Position = position
        private set

    /** Dernier coup joué sur l'échiquier (du joueur ou de l'adversaire). */
    var lastMove: Move? = lastMove
        private set

    fun copy(): TrainingRun = TrainingRun(line, solver, position, lastMove, cursor)

    val isSolved: Boolean get() = cursor >= line.moves.size

    /** Coup attendu à ce stade (pour afficher la solution). */
    val expectedMove: Move? get() = if (isSolved) null else Move(line.moves[cursor])

    /** Nombre de coups du joueur déjà trouvés. */
    val solvedMoveCount: Int get() = (cursor + 1) / 2

    fun accepts(move: Move): Boolean {
        if (isSolved || !position.isLegal(move)) return false
        if (move.uci == line.moves[cursor]) return true
        if (line.moves.size == 1 && line.alternatives.contains(move.uci)) return true
        return line.endsInMate && cursor == line.moves.size - 1 && position.applying(move).isCheckmate
    }

    fun play(move: Move): Verdict {
        if (!accepts(move)) return Verdict.Wrong
        position = position.applying(move)
        lastMove = move
        cursor += 1
        var reply: Move? = null
        if (cursor < line.moves.size) {
            val answer = Move(line.moves[cursor])
            if (answer != null) {
                position = position.applying(answer)
                lastMove = answer
                reply = answer
                cursor += 1
            }
        }
        return Verdict.Correct(reply = reply, solved = isSolved)
    }

    companion object {
        @Throws(TrainingLineError::class)
        operator fun invoke(line: TrainingLine): TrainingRun {
            line.validate()
            val start = try {
                Position(line.fen)
            } catch (_: FENError) {
                throw TrainingLineError.InvalidFEN
            }
            return TrainingRun(line, start.sideToMove, start, null, 0)
        }
    }
}
