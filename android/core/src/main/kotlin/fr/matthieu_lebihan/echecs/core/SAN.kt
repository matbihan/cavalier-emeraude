package fr.matthieu_lebihan.echecs.core

/** Notation algébrique standard (SAN, lettres anglaises comme dans le PGN) d'un coup légal. */
fun Position.san(move: Move): String = sanBody(move, among = legalMoves()) + checkSuffix(after = move)

internal fun Position.checkSuffix(after: Move): String {
    val next = applying(after)
    if (!next.isCheck) return ""
    return if (next.legalMoves().isEmpty()) "#" else "+"
}

internal fun Position.sanBody(move: Move, among: List<Move>): String {
    val piece = this[move.from] ?: return move.uci
    if (isCastling(move)) return if (move.to.file == 6) "O-O" else "O-O-O"

    val isCapture = capturedPiece(by = move) != null
    var out = ""

    if (piece.kind == PieceKind.pawn) {
        if (isCapture) out += move.from.name.take(1) + "x"
        out += move.to.name
        move.promotion?.let { out += "=" + it.sanLetter }
        return out
    }

    out += piece.kind.sanLetter
    val rivals = among.filter { it.to == move.to && it.from != move.from && this[it.from] == piece }
    if (rivals.isNotEmpty()) {
        out += if (rivals.none { it.from.file == move.from.file }) {
            move.from.name.take(1)
        } else if (rivals.none { it.from.rank == move.from.rank }) {
            move.from.name.takeLast(1)
        } else {
            move.from.name
        }
    }
    if (isCapture) out += "x"
    out += move.to.name
    return out
}

/** Retrouve le coup légal correspondant à un texte SAN (tolère « + », « # », « ! », « ? » et « 0-0 »). */
fun Position.move(fromSAN: String): Move? {
    val wanted = fromSAN.filter { it !in "+#!?" }.replace('0', 'O')
    val legal = legalMoves()
    return legal.firstOrNull { sanBody(it, among = legal) == wanted }
}
