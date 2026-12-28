package fr.matthieu_lebihan.echecs.core

sealed class PGNError(message: String) : Exception(message) {
    data object InvalidFEN : PGNError("FEN invalide")
    data class IllegalMove(val san: String, val ply: Int) : PGNError("coup illégal « $san » au demi-coup $ply")
}

data class PGNTag(val name: String, val value: String)

/** Résultat de [parse] (le tuple `(tags:, game:)` du Swift) ; se déstructure : `val (tags, game) = …`. */
data class ParsedPGN(val tags: Map<String, String>, val game: Game)

/** Export PGN. Les balises `Result`, `SetUp` et `FEN` sont gérées automatiquement. */
fun Game.pgn(tags: List<PGNTag> = emptyList()): String {
    val result = outcome?.pgnResult ?: "*"
    val allTags = tags.filter { it.name !in setOf("Result", "SetUp", "FEN") }.toMutableList()
    allTags.add(PGNTag("Result", result))
    if (initialPosition != Position.start) {
        allTags.add(PGNTag("SetUp", "1"))
        allTags.add(PGNTag("FEN", initialPosition.fen))
    }

    val out = StringBuilder()
    for (tag in allTags) {
        val escaped = tag.value.replace("\\", "\\\\").replace("\"", "\\\"")
        out.append("[${tag.name} \"$escaped\"]\n")
    }
    out.append("\n")

    val tokens = ArrayList<String>()
    var number = initialPosition.fullmoveNumber
    var side = initialPosition.sideToMove
    for ((i, played) in moves.withIndex()) {
        if (side == PieceColor.white) {
            tokens.add("$number.")
        } else if (i == 0) {
            tokens.add("$number...")
        }
        tokens.add(played.san)
        if (side == PieceColor.black) number += 1
        side = side.opposite
    }
    tokens.add(result)

    var line = ""
    for (token in tokens) {
        if (line.isNotEmpty() && line.length + 1 + token.length > 80) {
            out.append(line).append("\n")
            line = token
        } else {
            line += if (line.isEmpty()) token else " $token"
        }
    }
    out.append(line).append("\n")
    return out.toString()
}

// Séparateurs de ligne reconnus par `Character.isNewline` en Swift.
private val newlines = Regex("[\\n\\r\\u000B\\u000C\\u0085\\u2028\\u2029]+")
// `Character.isWhitespace` du Swift : espaces Unicode compris (et non le seul `\\s` ASCII de Java).
private val whitespace = Regex("[\\s\\p{Z}\\u0085]+")
private val pgnResults = setOf("1-0", "0-1", "1/2-1/2", "*")

/** Équivalent de `Character.isNumber` (chiffres, nombres-lettres et autres caractères numériques). */
private fun Char.isNumber(): Boolean =
    isDigit() || category == CharCategory.LETTER_NUMBER || category == CharCategory.OTHER_NUMBER

/** Import d'une partie PGN (ligne principale ; commentaires, variantes et NAG ignorés). */
@Throws(PGNError::class)
fun Game.Companion.parse(pgn: String): ParsedPGN {
    val tags = LinkedHashMap<String, String>()
    val movetext = StringBuilder()
    for (rawLine in pgn.split(newlines)) {
        if (rawLine.isEmpty()) continue
        val line = rawLine.trimStart()
        val quote = line.indexOf('"')
        val endQuote = line.lastIndexOf('"')
        if (line.startsWith("[") && quote >= 0 && quote < endQuote) {
            val name = line.substring(1, quote).filter { !it.isWhitespace() }
            val value = line.substring(quote + 1, endQuote).replace("\\\"", "\"").replace("\\\\", "\\")
            tags[name] = value
        } else if (!line.startsWith("%")) {
            movetext.append(line).append(" ")
        }
    }

    val fen = tags["FEN"]
    val game = if (fen != null) {
        val position = try {
            Position(fen)
        } catch (_: FENError) {
            throw PGNError.InvalidFEN
        }
        Game(position)
    } else {
        Game()
    }

    // Retire commentaires { }, commentaires de fin de ligne déjà aplatis et variantes ( ).
    val cleaned = StringBuilder()
    var braceDepth = 0
    var parenDepth = 0
    for (ch in movetext) {
        when {
            ch == '{' -> braceDepth += 1
            ch == '}' -> {
                braceDepth = maxOf(0, braceDepth - 1)
                cleaned.append(' ')
            }
            ch == '(' && braceDepth == 0 -> parenDepth += 1
            ch == ')' && braceDepth == 0 -> {
                parenDepth = maxOf(0, parenDepth - 1)
                cleaned.append(' ')
            }
            else -> if (braceDepth == 0 && parenDepth == 0) cleaned.append(ch)
        }
    }

    for (token in cleaned.split(whitespace)) {
        if (token.isEmpty()) continue
        if (token in pgnResults) break
        if (token.startsWith("$")) continue
        // « 12. », « 12... » ou « 12.e4 »
        val san = token.trimStart { it.isNumber() || it == '.' }
        if (san.isEmpty()) continue
        try {
            game.play(san = san)
        } catch (_: GameError) {
            throw PGNError.IllegalMove(san, ply = game.moves.size + 1)
        }
    }
    return ParsedPGN(tags, game)
}
