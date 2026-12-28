package fr.matthieu_lebihan.echecs.core

import java.util.Collections
import kotlin.math.abs

sealed class FENError(message: String) : Exception(message) {
    data class Malformed(val reason: String) : FENError(reason)
}

/** Une pièce et sa case (le tuple `(square:, piece:)` du Swift). */
data class PlacedPiece(val square: Square, val piece: Piece)

private val knightDeltas = arrayOf(1 to 2, 2 to 1, 2 to -1, 1 to -2, -1 to -2, -2 to -1, -2 to 1, -1 to 2)
private val kingDeltas = arrayOf(1 to 0, 1 to 1, 0 to 1, -1 to 1, -1 to 0, -1 to -1, 0 to -1, 1 to -1)
private val rookDirections = arrayOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
private val bishopDirections = arrayOf(1 to 1, 1 to -1, -1 to 1, -1 to -1)
private val queenDirections = bishopDirections + rookDirections
private val promotionKinds = arrayOf(PieceKind.queen, PieceKind.rook, PieceKind.bishop, PieceKind.knight)
private val pawnCaptureFiles = intArrayOf(-1, 1)

/** Index de la case (colonne, rangée), ou -1 hors de l'échiquier. */
private fun indexAt(file: Int, rank: Int): Int = if (file in 0..7 && rank in 0..7) rank * 8 + file else -1

/**
 * Position d'échecs complète (équivalent d'une chaîne FEN).
 *
 * Immuable : [applying] renvoie une nouvelle position, et le tableau interne n'est jamais partagé en
 * écriture ([board] en donne une vue en lecture seule). Égalité par valeur, comme la `struct` Swift.
 * `Position(fen)` lève [FENError] si la chaîne est invalide.
 */
class Position private constructor(
    private val squares: Array<Piece?>,
    val sideToMove: PieceColor,
    val castling: CastlingRights,
    val enPassant: Square?,
    val halfmoveClock: Int,
    val fullmoveNumber: Int,
) {
    /** Les 64 cases, index 0 = a1. Vue en lecture seule. */
    val board: List<Piece?> get() = Collections.unmodifiableList(squares.asList())

    companion object {
        const val startFEN = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
        val start: Position = Position(startFEN)

        // MARK: - FEN

        @Throws(FENError::class)
        operator fun invoke(fen: String): Position {
            val fields = fen.split(' ').filter { it.isNotEmpty() }
            if (fields.size < 4) throw FENError.Malformed("champs manquants")

            val board = arrayOfNulls<Piece>(64)
            val ranks = fields[0].split('/')
            if (ranks.size != 8) throw FENError.Malformed("8 rangées attendues")
            for ((i, rankText) in ranks.withIndex()) {
                val rank = 7 - i
                var file = 0
                for (ch in rankText) {
                    val n = ch.digitToIntOrNull()
                    val piece = if (n == null) Piece(fenCharacter = ch) else null
                    if (n != null) {
                        if (n !in 1..8) throw FENError.Malformed("chiffre invalide")
                        file += n
                    } else if (piece != null) {
                        if (file >= 8) throw FENError.Malformed("rangée trop longue")
                        board[rank * 8 + file] = piece
                        file += 1
                    } else {
                        throw FENError.Malformed("caractère inconnu « $ch »")
                    }
                }
                if (file != 8) throw FENError.Malformed("rangée incomplète")
            }

            val side = PieceColor(fields[1]) ?: throw FENError.Malformed("trait invalide")

            var castling = CastlingRights.none
            if (fields[2] != "-") {
                for (ch in fields[2]) {
                    castling = castling.inserting(
                        when (ch) {
                            'K' -> CastlingRights.whiteKingside
                            'Q' -> CastlingRights.whiteQueenside
                            'k' -> CastlingRights.blackKingside
                            'q' -> CastlingRights.blackQueenside
                            else -> throw FENError.Malformed("droits de roque invalides")
                        }
                    )
                }
            }

            var enPassant: Square? = null
            if (fields[3] != "-") {
                val sq = Square(fields[3])
                if (sq == null || (sq.rank != 2 && sq.rank != 5)) throw FENError.Malformed("case en passant invalide")
                enPassant = sq
            }

            val halfmove = if (fields.size > 4) fields[4].toIntOrNull() else 0
            val fullmove = if (fields.size > 5) fields[5].toIntOrNull() else 1
            if (halfmove == null || fullmove == null || halfmove < 0 || fullmove < 1) {
                throw FENError.Malformed("compteurs invalides")
            }

            for (color in PieceColor.entries) {
                val kings = board.count { it != null && it.color == color && it.kind == PieceKind.king }
                if (kings != 1) throw FENError.Malformed("chaque camp doit avoir exactement un roi")
            }
            for (file in 0 until 8) {
                if (board[file]?.kind == PieceKind.pawn || board[56 + file]?.kind == PieceKind.pawn) {
                    throw FENError.Malformed("pion sur une rangée extrême")
                }
            }

            // Droits de roque incohérents avec la position : on les retire.
            val position = Position(
                board, side, castling.intersection(consistentCastlingRights(board)), enPassant, halfmove, fullmove
            )
            if (position.isAttacked(position.kingSquare(side.opposite), side)) {
                throw FENError.Malformed("le camp qui n'a pas le trait est en échec")
            }
            return position
        }

        private fun consistentCastlingRights(board: Array<Piece?>): CastlingRights {
            fun has(index: Int, color: PieceColor, kind: PieceKind): Boolean =
                board[index].let { it != null && it.color == color && it.kind == kind }

            var rights = CastlingRights.none
            if (has(4, PieceColor.white, PieceKind.king)) {
                if (has(7, PieceColor.white, PieceKind.rook)) rights = rights.inserting(CastlingRights.whiteKingside)
                if (has(0, PieceColor.white, PieceKind.rook)) rights = rights.inserting(CastlingRights.whiteQueenside)
            }
            if (has(60, PieceColor.black, PieceKind.king)) {
                if (has(63, PieceColor.black, PieceKind.rook)) rights = rights.inserting(CastlingRights.blackKingside)
                if (has(56, PieceColor.black, PieceKind.rook)) rights = rights.inserting(CastlingRights.blackQueenside)
            }
            return rights
        }
    }

    private val placementField: String
        get() {
            val out = StringBuilder()
            for (rank in 7 downTo 0) {
                var empty = 0
                for (file in 0 until 8) {
                    val piece = squares[rank * 8 + file]
                    if (piece != null) {
                        if (empty > 0) {
                            out.append(empty)
                            empty = 0
                        }
                        out.append(piece.fenCharacter)
                    } else {
                        empty += 1
                    }
                }
                if (empty > 0) out.append(empty)
                if (rank > 0) out.append('/')
            }
            return out.toString()
        }

    private val castlingField: String
        get() {
            var out = ""
            if (castling.contains(CastlingRights.whiteKingside)) out += "K"
            if (castling.contains(CastlingRights.whiteQueenside)) out += "Q"
            if (castling.contains(CastlingRights.blackKingside)) out += "k"
            if (castling.contains(CastlingRights.blackQueenside)) out += "q"
            return out.ifEmpty { "-" }
        }

    val fen: String
        get() = "$placementField ${sideToMove.rawValue} $castlingField ${enPassant?.name ?: "-"} $halfmoveClock $fullmoveNumber"

    /**
     * Clé d'identité de position au sens des règles de répétition (article 9.2 FIDE) :
     * mêmes pièces, même trait, mêmes droits de roque et mêmes prises en passant possibles.
     */
    val repetitionKey: String
        get() {
            val ep = if (legalEnPassantExists) enPassant!!.name else "-"
            return "$placementField ${sideToMove.rawValue} $castlingField $ep"
        }

    private val legalEnPassantExists: Boolean
        get() {
            val ep = enPassant ?: return false
            return legalMoves().any { it.to == ep && squares[it.from.index]?.kind == PieceKind.pawn }
        }

    // MARK: - Lecture

    operator fun get(square: Square): Piece? = squares[square.index]

    fun kingSquare(of: PieceColor): Square = Square.all[kingIndex(of)]

    private fun kingIndex(color: PieceColor): Int {
        for (index in 0 until 64) {
            val piece = squares[index]
            if (piece != null && piece.kind == PieceKind.king && piece.color == color) return index
        }
        error("Position sans roi $color")
    }

    val isCheck: Boolean get() = isAttackedAt(kingIndex(sideToMove), sideToMove.opposite)

    fun pieces(of: PieceColor): List<PlacedPiece> {
        val result = ArrayList<PlacedPiece>(16)
        for (sq in Square.all) {
            val piece = squares[sq.index]
            if (piece != null && piece.color == of) result.add(PlacedPiece(sq, piece))
        }
        return result
    }

    // MARK: - Attaques

    private fun holds(index: Int, color: PieceColor, kind: PieceKind): Boolean {
        val piece = squares[index]
        return piece != null && piece.kind == kind && piece.color == color
    }

    /** Cases d'où des pièces de `by` attaquent `of`. */
    fun attackers(of: Square, by: PieceColor): List<Square> {
        val result = ArrayList<Square>()
        collectAttackers(of.index, by, result)
        return result
    }

    fun isAttacked(square: Square, by: PieceColor): Boolean = isAttackedAt(square.index, by)

    private fun isAttackedAt(index: Int, color: PieceColor): Boolean = collectAttackers(index, color, null)

    /**
     * Parcourt les attaquants dans l'ordre du Swift (cavaliers, roi, pions, lignes, diagonales).
     * Avec `into == null`, s'arrête au premier trouvé. Renvoie `true` s'il y en a au moins un.
     */
    private fun collectAttackers(index: Int, color: PieceColor, into: MutableList<Square>?): Boolean {
        val f = index % 8
        val r = index / 8
        var found = false

        for ((df, dr) in knightDeltas) {
            val sq = indexAt(f + df, r + dr)
            if (sq >= 0 && holds(sq, color, PieceKind.knight)) {
                if (into == null) return true
                into.add(Square.all[sq]); found = true
            }
        }
        for ((df, dr) in kingDeltas) {
            val sq = indexAt(f + df, r + dr)
            if (sq >= 0 && holds(sq, color, PieceKind.king)) {
                if (into == null) return true
                into.add(Square.all[sq]); found = true
            }
        }
        // Un pion blanc attaque vers le haut : il se trouve donc une rangée en dessous de la case visée.
        val pawnRank = if (color == PieceColor.white) r - 1 else r + 1
        for (df in pawnCaptureFiles) {
            val sq = indexAt(f + df, pawnRank)
            if (sq >= 0 && holds(sq, color, PieceKind.pawn)) {
                if (into == null) return true
                into.add(Square.all[sq]); found = true
            }
        }
        for (pass in 0..1) {
            val directions = if (pass == 0) rookDirections else bishopDirections
            val slider = if (pass == 0) PieceKind.rook else PieceKind.bishop
            for ((df, dr) in directions) {
                var cf = f + df
                var cr = r + dr
                while (true) {
                    val sq = indexAt(cf, cr)
                    if (sq < 0) break
                    val piece = squares[sq]
                    if (piece != null) {
                        if (piece.color == color && (piece.kind == slider || piece.kind == PieceKind.queen)) {
                            if (into == null) return true
                            into.add(Square.all[sq]); found = true
                        }
                        break
                    }
                    cf += df; cr += dr
                }
            }
        }
        return found
    }

    // MARK: - Génération des coups

    private fun pseudoLegalMoves(): ArrayList<Move> {
        val moves = ArrayList<Move>(48)
        val us = sideToMove

        for (index in 0 until 64) {
            val piece = squares[index] ?: continue
            if (piece.color != us) continue
            val from = Square.all[index]
            val f = from.file
            val r = from.rank

            when (piece.kind) {
                PieceKind.pawn -> {
                    val dir = if (us == PieceColor.white) 1 else -1
                    val startRank = if (us == PieceColor.white) 1 else 6
                    val promotionRank = if (us == PieceColor.white) 7 else 0
                    fun add(to: Int) {
                        if (to / 8 == promotionRank) {
                            for (kind in promotionKinds) moves.add(Move(from, Square.all[to], kind))
                        } else {
                            moves.add(Move(from, Square.all[to]))
                        }
                    }
                    val one = indexAt(f, r + dir)
                    if (one >= 0 && squares[one] == null) {
                        add(one)
                        if (r == startRank) {
                            val two = indexAt(f, r + 2 * dir)
                            if (two >= 0 && squares[two] == null) moves.add(Move(from, Square.all[two]))
                        }
                    }
                    for (df in pawnCaptureFiles) {
                        val to = indexAt(f + df, r + dir)
                        if (to < 0) continue
                        val target = squares[to]
                        if (target != null) {
                            if (target.color != us) add(to)
                        } else if (enPassant != null && enPassant.index == to) {
                            add(to)
                        }
                    }
                }

                PieceKind.knight, PieceKind.king -> {
                    val deltas = if (piece.kind == PieceKind.knight) knightDeltas else kingDeltas
                    for ((df, dr) in deltas) {
                        val to = indexAt(f + df, r + dr)
                        if (to < 0) continue
                        if (squares[to]?.color != us) moves.add(Move(from, Square.all[to]))
                    }
                }

                PieceKind.bishop, PieceKind.rook, PieceKind.queen -> {
                    val directions = when (piece.kind) {
                        PieceKind.bishop -> bishopDirections
                        PieceKind.rook -> rookDirections
                        else -> queenDirections
                    }
                    for ((df, dr) in directions) {
                        var cf = f + df
                        var cr = r + dr
                        while (true) {
                            val to = indexAt(cf, cr)
                            if (to < 0) break
                            val target = squares[to]
                            if (target != null) {
                                if (target.color != us) moves.add(Move(from, Square.all[to]))
                                break
                            }
                            moves.add(Move(from, Square.all[to]))
                            cf += df; cr += dr
                        }
                    }
                }
            }
        }
        return moves
    }

    private fun castlingMoves(): List<Move> {
        val us = sideToMove
        val them = us.opposite
        val rank = if (us == PieceColor.white) 0 else 7
        val kingside = if (us == PieceColor.white) CastlingRights.whiteKingside else CastlingRights.blackKingside
        val queenside = if (us == PieceColor.white) CastlingRights.whiteQueenside else CastlingRights.blackQueenside
        if (castling.isDisjoint(kingside.union(queenside))) return emptyList()

        fun sq(file: Int): Int = rank * 8 + file
        if (isAttackedAt(sq(4), them)) return emptyList()

        val moves = ArrayList<Move>(2)
        if (castling.contains(kingside) &&
            squares[sq(5)] == null && squares[sq(6)] == null &&
            !isAttackedAt(sq(5), them) && !isAttackedAt(sq(6), them)
        ) {
            moves.add(Move(Square.all[sq(4)], Square.all[sq(6)]))
        }
        if (castling.contains(queenside) &&
            squares[sq(1)] == null && squares[sq(2)] == null && squares[sq(3)] == null &&
            !isAttackedAt(sq(3), them) && !isAttackedAt(sq(2), them)
        ) {
            moves.add(Move(Square.all[sq(4)], Square.all[sq(2)]))
        }
        return moves
    }

    /** Tous les coups légaux du camp au trait (nouvelle liste à chaque appel). */
    fun legalMoves(): List<Move> {
        val us = sideToMove
        val them = us.opposite
        val moves = ArrayList<Move>(48)
        for (move in pseudoLegalMoves()) {
            val next = applying(move)
            if (!next.isAttackedAt(next.kingIndex(us), them)) moves.add(move)
        }
        moves.addAll(castlingMoves())
        return moves
    }

    fun legalMoves(from: Square): List<Move> {
        if (squares[from.index]?.color != sideToMove) return emptyList()
        return legalMoves().filter { it.from == from }
    }

    fun isLegal(move: Move): Boolean = legalMoves().contains(move)

    // MARK: - Classification d'un coup

    fun isCastling(move: Move): Boolean =
        squares[move.from.index]?.kind == PieceKind.king && abs(move.to.file - move.from.file) == 2

    fun isEnPassant(move: Move): Boolean =
        squares[move.from.index]?.kind == PieceKind.pawn && move.to == enPassant && move.from.file != move.to.file

    /** Pièce capturée par ce coup, le cas échéant (prise en passant comprise). */
    fun capturedPiece(by: Move): Piece? {
        if (isEnPassant(by)) return Piece.of(sideToMove.opposite, PieceKind.pawn)
        return squares[by.to.index]
    }

    /** Case où se trouve réellement la pièce capturée (diffère de la case d'arrivée en passant). */
    fun captureSquare(of: Move): Square? {
        if (isEnPassant(of)) return Square(file = of.to.file, rank = of.from.rank)
        return if (squares[of.to.index] == null) null else of.to
    }

    // MARK: - Application

    /**
     * Applique un coup supposé pseudo-légal, sans vérification, et renvoie la nouvelle position
     * (celle-ci n'est pas modifiée). Utiliser `Game.play` pour jouer.
     */
    fun applying(move: Move): Position {
        val fromIndex = move.from.index
        val toIndex = move.to.index
        val original = squares[fromIndex] ?: return this
        var piece: Piece = original
        val us = piece.color
        val enPassantCapture = isEnPassant(move)
        val isCapture = enPassantCapture || squares[toIndex] != null

        val next = squares.copyOf()
        var rights = castling

        if (enPassantCapture) {
            next[move.from.rank * 8 + move.to.file] = null
        }
        if (isCastling(move)) {
            val rank = move.from.rank
            val kingside = move.to.file == 6
            val rookFrom = rank * 8 + (if (kingside) 7 else 0)
            val rookTo = rank * 8 + (if (kingside) 5 else 3)
            next[rookTo] = next[rookFrom]
            next[rookFrom] = null
        }
        val promotion = move.promotion
        if (promotion != null) piece = Piece.of(us, promotion)

        next[fromIndex] = null
        next[toIndex] = piece

        if (piece.kind == PieceKind.king && promotion == null) {
            rights = rights.subtracting(
                if (us == PieceColor.white) CastlingRights.whiteKingside.union(CastlingRights.whiteQueenside)
                else CastlingRights.blackKingside.union(CastlingRights.blackQueenside)
            )
        }
        if (fromIndex == 0 || toIndex == 0) rights = rights.removing(CastlingRights.whiteQueenside)
        if (fromIndex == 7 || toIndex == 7) rights = rights.removing(CastlingRights.whiteKingside)
        if (fromIndex == 56 || toIndex == 56) rights = rights.removing(CastlingRights.blackQueenside)
        if (fromIndex == 63 || toIndex == 63) rights = rights.removing(CastlingRights.blackKingside)

        val isPawnMove = original.kind == PieceKind.pawn
        val nextEnPassant =
            if (isPawnMove && abs(move.to.rank - move.from.rank) == 2) {
                Square(file = move.from.file, rank = (move.from.rank + move.to.rank) / 2)
            } else {
                null
            }

        return Position(
            squares = next,
            sideToMove = us.opposite,
            castling = rights,
            enPassant = nextEnPassant,
            halfmoveClock = if (isPawnMove || isCapture) 0 else halfmoveClock + 1,
            fullmoveNumber = if (us == PieceColor.black) fullmoveNumber + 1 else fullmoveNumber,
        )
    }

    // MARK: - Matériel

    /**
     * Position morte par matériel insuffisant (article 5.2.2) : aucun mat n'est possible,
     * même avec le concours de l'adversaire. Cas couverts : R contre R, R+C contre R,
     * R+F contre R, et rois avec uniquement des fous tous sur cases de même couleur.
     */
    val isInsufficientMaterial: Boolean
        get() {
            var minors = 0
            var bishopsOnLight = 0
            var bishopsOnDark = 0
            var knights = 0
            for (sq in Square.all) {
                val piece = squares[sq.index] ?: continue
                when (piece.kind) {
                    PieceKind.king -> continue
                    PieceKind.pawn, PieceKind.rook, PieceKind.queen -> return false
                    PieceKind.knight -> {
                        knights += 1
                        minors += 1
                    }
                    PieceKind.bishop -> {
                        minors += 1
                        if (sq.isLight) bishopsOnLight += 1 else bishopsOnDark += 1
                    }
                }
            }
            if (minors <= 1) return true
            return knights == 0 && (bishopsOnLight == 0 || bishopsOnDark == 0)
        }

    /** `true` si `color` ne possède que son roi. */
    fun hasBareKing(color: PieceColor): Boolean =
        squares.none { it != null && it.color == color && it.kind != PieceKind.king }

    /** Somme du matériel d'un camp. */
    fun material(of: PieceColor): Int = squares.sumOf { if (it != null && it.color == of) it.kind.value else 0 }

    // MARK: - Égalité par valeur (`Hashable` en Swift)

    override fun equals(other: Any?): Boolean =
        this === other || (
            other is Position &&
                sideToMove == other.sideToMove &&
                castling == other.castling &&
                enPassant == other.enPassant &&
                halfmoveClock == other.halfmoveClock &&
                fullmoveNumber == other.fullmoveNumber &&
                squares.contentEquals(other.squares)
            )

    override fun hashCode(): Int {
        var result = squares.contentHashCode()
        result = 31 * result + sideToMove.hashCode()
        result = 31 * result + castling.hashCode()
        result = 31 * result + (enPassant?.hashCode() ?: 0)
        result = 31 * result + halfmoveClock
        result = 31 * result + fullmoveNumber
        return result
    }

    override fun toString(): String = "Position($fen)"
}
