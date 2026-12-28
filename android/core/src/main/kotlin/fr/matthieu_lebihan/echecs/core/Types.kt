@file:OptIn(ExperimentalSerializationApi::class)

package fr.matthieu_lebihan.echecs.core

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Portage de Types.swift. Les noms (types, propriétés, cas d'énumération) sont ceux du Swift.
// Les initialiseurs faillibles du Swift (`Square("e4")`, `Move(uci:)`, `Piece(fenCharacter:)`…) sont des
// `operator fun invoke` du compagnon qui renvoient `null` : l'écriture à l'appel reste la même.

/** Couleur d'un camp. */
@Serializable
enum class PieceColor(val rawValue: String) {
    @SerialName("w") white("w"),
    @SerialName("b") black("b");

    val opposite: PieceColor get() = if (this == white) black else white

    companion object {
        operator fun invoke(rawValue: String): PieceColor? = entries.firstOrNull { it.rawValue == rawValue }
    }
}

/** Nature d'une pièce. */
@Serializable
enum class PieceKind(val rawValue: String) {
    @SerialName("p") pawn("p"),
    @SerialName("n") knight("n"),
    @SerialName("b") bishop("b"),
    @SerialName("r") rook("r"),
    @SerialName("q") queen("q"),
    @SerialName("k") king("k");

    /** Valeur matérielle conventionnelle (le roi vaut 0). */
    val value: Int
        get() = when (this) {
            pawn -> 1
            knight, bishop -> 3
            rook -> 5
            queen -> 9
            king -> 0
        }

    /** Lettre utilisée en notation algébrique anglaise (PGN). Vide pour le pion. */
    val sanLetter: String get() = if (this == pawn) "" else rawValue.uppercase()

    companion object {
        operator fun invoke(rawValue: String): PieceKind? = entries.firstOrNull { it.rawValue == rawValue }
    }
}

@Serializable
data class Piece(val color: PieceColor, val kind: PieceKind) {
    val fenCharacter: Char
        get() {
            val c = kind.rawValue[0]
            return if (color == PieceColor.white) c.uppercaseChar() else c
        }

    companion object {
        private val table: Array<Piece> = Array(12) { Piece(PieceColor.entries[it / 6], PieceKind.entries[it % 6]) }

        /** Instance partagée (les pièces sont immuables) : évite les allocations dans le générateur de coups. */
        internal fun of(color: PieceColor, kind: PieceKind): Piece = table[color.ordinal * 6 + kind.ordinal]

        operator fun invoke(fenCharacter: Char): Piece? {
            val kind = PieceKind(fenCharacter.lowercase()) ?: return null
            return of(if (fenCharacter.isUpperCase()) PieceColor.white else PieceColor.black, kind)
        }
    }
}

/** Case de l'échiquier. `index` 0 = a1, 7 = h1, 56 = a8, 63 = h8. */
@Serializable
data class Square(val index: Int) {
    init {
        require(index in 0..63) { "Index de case hors limites" }
    }

    val file: Int get() = index % 8
    val rank: Int get() = index / 8

    /** `true` pour une case claire. */
    val isLight: Boolean get() = (file + rank) % 2 == 1

    val name: String get() = names[index]

    override fun toString(): String = name

    companion object {
        private val names: Array<String> = Array(64) { "${'a' + it % 8}${it / 8 + 1}" }

        val all: List<Square> = List(64) { Square(it) }

        operator fun invoke(file: Int, rank: Int): Square? =
            if (file in 0..7 && rank in 0..7) all[rank * 8 + file] else null

        operator fun invoke(name: String): Square? {
            if (name.length != 2) return null
            return invoke(file = name[0].code - 97, rank = name[1].code - 49)
        }
    }
}

@Serializable
data class Move(
    val from: Square,
    val to: Square,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val promotion: PieceKind? = null,
) {
    /** Notation UCI (« e2e4 », « e7e8q »). */
    val uci: String get() = from.name + to.name + (promotion?.rawValue ?: "")

    override fun toString(): String = uci

    companion object {
        operator fun invoke(uci: String): Move? {
            if (uci.length != 4 && uci.length != 5) return null
            val from = Square(uci.substring(0, 2)) ?: return null
            val to = Square(uci.substring(2, 4)) ?: return null
            var promotion: PieceKind? = null
            if (uci.length == 5) {
                val kind = PieceKind(uci.substring(4)) ?: return null
                if (kind == PieceKind.king || kind == PieceKind.pawn) return null
                promotion = kind
            }
            return Move(from, to, promotion)
        }
    }
}

/**
 * Droits de roque (l'`OptionSet` du Swift). Valeur immuable : `inserting`, `removing`, `subtracting`
 * renvoient un nouvel ensemble. Encodé en JSON comme le Swift, par sa valeur brute (un entier de 0 à 15).
 */
@Serializable
@JvmInline
value class CastlingRights(val rawValue: Int) {
    val isEmpty: Boolean get() = rawValue == 0

    fun contains(member: CastlingRights): Boolean = rawValue and member.rawValue == member.rawValue
    fun union(other: CastlingRights): CastlingRights = CastlingRights(rawValue or other.rawValue)
    fun intersection(other: CastlingRights): CastlingRights = CastlingRights(rawValue and other.rawValue)
    fun subtracting(other: CastlingRights): CastlingRights = CastlingRights(rawValue and other.rawValue.inv())
    fun isDisjoint(with: CastlingRights): Boolean = rawValue and with.rawValue == 0

    /** Équivalents sans mutation de `insert` et `remove`. */
    fun inserting(member: CastlingRights): CastlingRights = union(member)
    fun removing(member: CastlingRights): CastlingRights = subtracting(member)

    companion object {
        /** L'ensemble vide (`[]` en Swift). */
        val none = CastlingRights(0)
        val whiteKingside = CastlingRights(1)
        val whiteQueenside = CastlingRights(2)
        val blackKingside = CastlingRights(4)
        val blackQueenside = CastlingRights(8)
        val all = CastlingRights(15)
    }
}
