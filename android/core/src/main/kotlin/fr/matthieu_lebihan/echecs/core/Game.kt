@file:OptIn(ExperimentalSerializationApi::class)

package fr.matthieu_lebihan.echecs.core

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

@Serializable
enum class WinReason {
    checkmate, resignation, timeout;

    val rawValue: String get() = name

    companion object {
        operator fun invoke(rawValue: String): WinReason? = entries.firstOrNull { it.name == rawValue }
    }
}

@Serializable
enum class DrawReason {
    stalemate,
    insufficientMaterial,

    /** Cinq répétitions : nulle automatique (article 9.6.1). */
    fivefoldRepetition,

    /** 75 coups sans prise ni coup de pion : nulle automatique (article 9.6.2). */
    seventyFiveMoves,

    /** Triple répétition réclamée par un joueur (article 9.2). */
    threefoldRepetition,

    /** 50 coups réclamés par un joueur (article 9.3). */
    fiftyMoves,
    agreement,

    /** Chute du drapeau alors que l'adversaire ne peut plus mater (article 6.9). */
    timeoutVersusInsufficientMaterial;

    val rawValue: String get() = name

    companion object {
        operator fun invoke(rawValue: String): DrawReason? = entries.firstOrNull { it.name == rawValue }
    }
}

/**
 * Issue d'une partie : `.win(couleur, motif)` ou `.draw(motif)` en Swift, ici [Win] et [Draw].
 * JSON identique à celui du Swift : `{"win":{"_0":"w","_1":"checkmate"}}`, `{"draw":{"_0":"stalemate"}}`.
 */
@Serializable(with = GameOutcomeSerializer::class)
sealed interface GameOutcome {
    data class Win(val color: PieceColor, val reason: WinReason) : GameOutcome
    data class Draw(val reason: DrawReason) : GameOutcome

    val winner: PieceColor? get() = (this as? Win)?.color

    val pgnResult: String
        get() = when (this) {
            is Win -> if (color == PieceColor.white) "1-0" else "0-1"
            is Draw -> "1/2-1/2"
        }
}

@Serializable
private class GameOutcomeSurrogate(
    @EncodeDefault(EncodeDefault.Mode.NEVER) val win: WinPayload? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val draw: DrawPayload? = null,
) {
    @Serializable
    class WinPayload(@SerialName("_0") val color: PieceColor, @SerialName("_1") val reason: WinReason)

    @Serializable
    class DrawPayload(@SerialName("_0") val reason: DrawReason)
}

internal object GameOutcomeSerializer : KSerializer<GameOutcome> {
    override val descriptor: SerialDescriptor =
        SerialDescriptor("fr.matthieu_lebihan.echecs.core.GameOutcome", GameOutcomeSurrogate.serializer().descriptor)

    override fun serialize(encoder: Encoder, value: GameOutcome) {
        val surrogate = when (value) {
            is GameOutcome.Win -> GameOutcomeSurrogate(win = GameOutcomeSurrogate.WinPayload(value.color, value.reason))
            is GameOutcome.Draw -> GameOutcomeSurrogate(draw = GameOutcomeSurrogate.DrawPayload(value.reason))
        }
        encoder.encodeSerializableValue(GameOutcomeSurrogate.serializer(), surrogate)
    }

    override fun deserialize(decoder: Decoder): GameOutcome {
        val surrogate = decoder.decodeSerializableValue(GameOutcomeSurrogate.serializer())
        surrogate.win?.let { return GameOutcome.Win(it.color, it.reason) }
        surrogate.draw?.let { return GameOutcome.Draw(it.reason) }
        throw SerializationException("GameOutcome : ni « win » ni « draw »")
    }
}

sealed class GameError(message: String) : Exception(message) {
    data object GameOver : GameError("partie terminée")
    data class IllegalMove(val move: String) : GameError("coup illégal : $move")
    data object DrawNotClaimable : GameError("nulle non réclamable")
}

/** Un coup joué, avec tout ce dont l'interface a besoin pour l'afficher et l'animer. */
data class PlayedMove(
    val move: Move,
    val piece: Piece,
    val captured: Piece?,
    val captureSquare: Square?,
    val san: String,
    val isCastling: Boolean,
    val isCheck: Boolean,
    val positionAfter: Position,
)

/**
 * Une partie : position initiale, coups joués, détection des fins de partie réglementaires.
 *
 * La `struct` Swift a une sémantique de valeur ; ici c'est un objet mutable (`play`, `undo`, `resign`…
 * modifient la partie). [copy] en donne une copie indépendante. [moves] renvoie une liste immuable,
 * remplacée (jamais modifiée) à chaque coup : la conserver ne fuit aucun état. Non synchronisé :
 * à utiliser depuis un seul fil à la fois.
 */
class Game private constructor(
    val initialPosition: Position,
    moves: List<PlayedMove>,
    outcome: GameOutcome?,
    private val repetitions: HashMap<String, Int>,
) {
    var moves: List<PlayedMove> = moves
        private set
    var outcome: GameOutcome? = outcome
        private set

    constructor(position: Position = Position.start) : this(position, emptyList(), null, HashMap()) {
        repetitions[position.repetitionKey] = 1
        outcome = automaticOutcome()
    }

    companion object

    /** Copie indépendante (l'équivalent d'une affectation de `struct` en Swift). */
    fun copy(): Game = Game(initialPosition, moves, outcome, HashMap(repetitions))

    val position: Position get() = moves.lastOrNull()?.positionAfter ?: initialPosition
    val isOver: Boolean get() = outcome != null
    val sideToMove: PieceColor get() = position.sideToMove

    /** Position après `atPly` demi-coups (0 = position initiale). */
    fun position(atPly: Int): Position =
        if (atPly <= 0) initialPosition else moves[minOf(atPly, moves.size) - 1].positionAfter

    // MARK: - Jouer

    @Throws(GameError::class)
    fun play(move: Move): PlayedMove {
        if (outcome != null) throw GameError.GameOver
        val before = position
        val legal = before.legalMoves()
        val piece = before[move.from]
        if (!legal.contains(move) || piece == null) throw GameError.IllegalMove(move.uci)

        val after = before.applying(move)
        val suffix = before.checkSuffix(after = move)
        val played = PlayedMove(
            move = move,
            piece = piece,
            captured = before.capturedPiece(by = move),
            captureSquare = before.captureSquare(of = move),
            san = before.sanBody(move, among = legal) + suffix,
            isCastling = before.isCastling(move),
            isCheck = suffix.isNotEmpty(),
            positionAfter = after,
        )
        moves = moves + played
        repetitions.merge(after.repetitionKey, 1, Int::plus)
        outcome = automaticOutcome()
        return played
    }

    @Throws(GameError::class)
    fun play(san: String): PlayedMove {
        val move = position.move(fromSAN = san) ?: throw GameError.IllegalMove(san)
        return play(move)
    }

    /** Annule le dernier demi-coup (et toute fin de partie qui en découlait). */
    fun undo(): PlayedMove? {
        val last = moves.lastOrNull() ?: return null
        moves = moves.subList(0, moves.size - 1).toList()
        val key = last.positionAfter.repetitionKey
        val count = repetitions[key]
        if (count != null) {
            if (count > 1) repetitions[key] = count - 1 else repetitions.remove(key)
        }
        outcome = null
        return last
    }

    private fun automaticOutcome(): GameOutcome? {
        val current = position
        if (current.legalMoves().isEmpty()) {
            return if (current.isCheck) GameOutcome.Win(current.sideToMove.opposite, WinReason.checkmate)
            else GameOutcome.Draw(DrawReason.stalemate)
        }
        if (current.isInsufficientMaterial) return GameOutcome.Draw(DrawReason.insufficientMaterial)
        if (repetitionCount >= 5) return GameOutcome.Draw(DrawReason.fivefoldRepetition)
        if (current.halfmoveClock >= 150) return GameOutcome.Draw(DrawReason.seventyFiveMoves)
        return null
    }

    // MARK: - Nulles sur réclamation et fins hors échiquier

    /** Nombre d'occurrences de la position courante depuis le début de la partie. */
    val repetitionCount: Int get() = repetitions[position.repetitionKey] ?: 0

    /** Motif de nulle que le joueur au trait peut réclamer maintenant, s'il y en a un. */
    val claimableDraw: DrawReason?
        get() {
            if (outcome != null) return null
            if (repetitionCount >= 3) return DrawReason.threefoldRepetition
            if (position.halfmoveClock >= 100) return DrawReason.fiftyMoves
            return null
        }

    @Throws(GameError::class)
    fun claimDraw() {
        val reason = claimableDraw ?: throw GameError.DrawNotClaimable
        outcome = GameOutcome.Draw(reason)
    }

    fun resign(color: PieceColor) {
        if (outcome != null) return
        outcome = GameOutcome.Win(color.opposite, WinReason.resignation)
    }

    fun agreeToDraw() {
        if (outcome != null) return
        outcome = GameOutcome.Draw(DrawReason.agreement)
    }

    /**
     * Chute du drapeau de `color`. La partie est perdue, sauf si l'adversaire n'a plus
     * de matériel pour mater (roi seul, ou position déjà morte) : elle est alors nulle.
     * Approximation documentée de l'article 6.9, fondée sur le matériel.
     */
    fun flagFall(color: PieceColor) {
        if (outcome != null) return
        outcome = if (position.hasBareKing(color.opposite) || position.isInsufficientMaterial) {
            GameOutcome.Draw(DrawReason.timeoutVersusInsufficientMaterial)
        } else {
            GameOutcome.Win(color.opposite, WinReason.timeout)
        }
    }

    /** Rétablit une issue enregistrée ailleurs (abandon, temps…) après rechargement d'un PGN. */
    fun restoreOutcome(recorded: GameOutcome?) {
        if (outcome == null) outcome = recorded
    }

    // MARK: - Matériel capturé

    /** Pièces de couleur `of` qui ont été capturées, triées de la plus forte à la plus faible. */
    fun capturedPieces(of: PieceColor, upToPly: Int? = null): List<PieceKind> =
        moves.take(upToPly ?: moves.size)
            .mapNotNull { played -> played.captured?.takeIf { it.color == of }?.kind }
            .sortedByDescending { it.value }
}
