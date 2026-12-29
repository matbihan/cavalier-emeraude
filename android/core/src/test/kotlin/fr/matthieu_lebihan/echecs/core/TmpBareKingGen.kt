package fr.matthieu_lebihan.echecs.core

import java.io.File
import kotlin.random.Random
import org.junit.Test

/** Fichier provisoire : cherche une partie légale où les Noirs n'ont plus que leur roi. */
class TmpBareKingGen {
    @Test
    fun generate() {
        var best: List<String>? = null
        val random = Random(7)
        repeat(60000) {
            val game = Game()
            val line = ArrayList<String>()
            while (!game.isOver && line.size < (best?.size ?: 130)) {
                val legal = game.position.legalMoves().filter { it.promotion == null }
                if (legal.isEmpty()) break
                val white = game.sideToMove == PieceColor.white
                val captures = legal.filter { game.copy().play(it).captured != null }
                val quiet = legal - captures.toSet()
                val pick = if (white) (if (captures.isNotEmpty()) captures.random(random) else legal.random(random))
                else (if (quiet.isNotEmpty() && random.nextInt(10) > 0) quiet.random(random) else legal.random(random))
                game.play(pick); line.add(pick.uci)
                if (!game.isOver && game.position.hasBareKing(PieceColor.black) && game.sideToMove == PieceColor.white) {
                    if (best == null || line.size < best!!.size) best = ArrayList(line)
                    break
                }
            }
        }
        File("build/bareking.txt").writeText(best?.joinToString(" ") ?: "rien")
    }
}
