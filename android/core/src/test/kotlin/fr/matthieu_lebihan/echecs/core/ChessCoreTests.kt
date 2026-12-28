package fr.matthieu_lebihan.echecs.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Portage de ChessCoreTests.swift. Un test Swift paramétré (`@Test(arguments:)`) devient un test JUnit
// qui parcourt les mêmes arguments.

private fun perft(position: Position, depth: Int): Int {
    if (depth == 0) return 1
    val moves = position.legalMoves()
    if (depth == 1) return moves.size
    return moves.sumOf { perft(position.applying(it), depth - 1) }
}

private fun game(sans: String, from: String = Position.startFEN): Game {
    val game = Game(position = Position(fen = from))
    for (san in sans.split(" ").filter { it.isNotEmpty() }) game.play(san = san)
    return game
}

/** Positions de référence du Chess Programming Wiki (« Perft Results »). */
class PerftTests {
    @Test
    fun referencePositions() {
        val arguments = listOf(
            Position.startFEN to listOf(20, 400, 8902, 197_281),
            "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1" to listOf(48, 2039, 97862),
            "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1" to listOf(14, 191, 2812, 43238),
            "r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1" to listOf(6, 264, 9467),
            "rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8" to listOf(44, 1486, 62379),
            "r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - - 0 10" to listOf(46, 2079, 89890),
        )
        assertEquals(6, arguments.size)
        for ((fen, expected) in arguments) {
            val position = Position(fen = fen)
            for ((i, count) in expected.withIndex()) {
                assertEquals("$fen : profondeur ${i + 1}", count, perft(position, depth = i + 1))
            }
        }
    }
}

class FENTests {
    @Test
    fun roundTrip() {
        val fens = listOf(
            Position.startFEN,
            "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1",
            "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 b - - 12 34",
        )
        for (fen in fens) assertEquals(fen, Position(fen = fen).fen)
    }

    @Test
    fun rejectsInvalid() {
        val arguments = listOf(
            "", "8/8/8/8/8/8/8/8 w - - 0 1", "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBN w KQkq - 0 1",
            "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR x KQkq - 0 1", "k6K/8/8/8/8/8/8/P7 w - - 0 1",
            "k7/8/8/8/8/8/8/K6r b - - 0 1",
        )
        for (fen in arguments) {
            try {
                Position(fen = fen)
            } catch (_: FENError) {
                continue
            }
            throw AssertionError("FEN acceptée à tort : « $fen »")
        }
    }

    @Test
    fun enPassantSquareAfterDoublePush() {
        val g = game("e4")
        assertEquals("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1", g.position.fen)
    }
}

class SpecialMoveTests {
    @Test
    fun castlingBothSides() {
        val g = Game(position = Position(fen = "r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1"))
        val ks = g.play(san = "O-O")
        assertTrue(ks.isCastling)
        assertEquals(Piece(PieceColor.white, PieceKind.rook), g.position[Square("f1")!!])
        assertEquals(Piece(PieceColor.white, PieceKind.king), g.position[Square("g1")!!])
        g.play(san = "O-O-O")
        assertEquals(Piece(PieceColor.black, PieceKind.rook), g.position[Square("d8")!!])
        assertEquals(Piece(PieceColor.black, PieceKind.king), g.position[Square("c8")!!])
        assertTrue(g.position.castling.isEmpty)
    }

    @Test
    fun castlingForbiddenThroughOrOutOfCheck() {
        // La tour noire en f8 contrôle f1 : petit roque interdit, grand roque permis.
        val through = Position(fen = "4kr2/8/8/8/8/8/8/R3K2R w KQ - 0 1")
        assertNull(through.move(fromSAN = "O-O"))
        assertNotNull(through.move(fromSAN = "O-O-O"))
        // Roi en échec : aucun roque.
        val inCheck = Position(fen = "4k3/8/8/8/8/8/4r3/R3K2R w KQ - 0 1")
        assertNull(inCheck.move(fromSAN = "O-O"))
        assertNull(inCheck.move(fromSAN = "O-O-O"))
        // La case b1 attaquée n'empêche pas le grand roque.
        val b1 = Position(fen = "1r2k3/8/8/8/8/8/8/R3K3 w Q - 0 1")
        assertNotNull(b1.move(fromSAN = "O-O-O"))
    }

    @Test
    fun castlingRightsLostWhenRookCaptured() {
        val g = game("Bxh1", from = "4k3/8/8/8/8/8/6b1/R3K2R b KQ - 0 1")
        assertEquals(CastlingRights.whiteQueenside, g.position.castling)
    }

    @Test
    fun enPassantCapture() {
        val g = game("e4 a6 e5 d5")
        val played = g.play(san = "exd6")
        assertEquals(Piece(PieceColor.black, PieceKind.pawn), played.captured)
        assertEquals(Square("d5"), played.captureSquare)
        assertNull(g.position[Square("d5")!!])
        assertEquals(Piece(PieceColor.white, PieceKind.pawn), g.position[Square("d6")!!])
    }

    @Test
    fun enPassantOnlyImmediately() {
        val g = game("e4 a6 e5 d5 h3 h6")
        assertNull(g.position.move(fromSAN = "exd6"))
    }

    @Test
    fun enPassantIllegalWhenItExposesKing() {
        // Après b4, la prise c4xb3 e.p. ouvrirait la 4e rangée entre la tour b… h4 et le roi : interdite.
        val position = Position(fen = "8/8/8/8/k1p4R/8/1P6/4K3 w - - 0 1").applying(Move(uci = "b2b4")!!)
        assertEquals(Square("b3"), position.enPassant)
        assertNull(position.move(fromSAN = "cxb3"))
    }

    @Test
    fun promotionOffersFourPieces() {
        val position = Position(fen = "8/P6k/8/8/8/8/8/K7 w - - 0 1")
        val promotions = position.legalMoves(from = Square("a7")!!).mapNotNull { it.promotion }
        assertEquals(setOf(PieceKind.queen, PieceKind.rook, PieceKind.bishop, PieceKind.knight), promotions.toSet())
        val g = Game(position = position)
        val played = g.play(san = "a8=N")
        assertEquals(Piece(PieceColor.white, PieceKind.knight), g.position[Square("a8")!!])
        assertEquals("a8=N", played.san)
    }

    @Test
    fun illegalMoveRejected() {
        val g = Game()
        expectThrows<GameError> { g.play(Move(uci = "e2e5")!!) }
        assertTrue(g.moves.isEmpty())
    }
}

class SANTests {
    @Test
    fun disambiguation() {
        val files = Position(fen = "4k3/8/8/8/8/8/1K6/R6R w - - 0 1")
        assertEquals("Rhd1", files.san(Move(uci = "h1d1")!!))
        val ranks = Position(fen = "R7/7k/8/8/8/8/8/R3K3 w - - 0 1")
        assertEquals("R1a4", ranks.san(Move(uci = "a1a4")!!))
        val both = Position(fen = "1k6/8/8/8/4Q2Q/8/8/K6Q w - - 0 1")
        assertEquals("Qh4e1", both.san(Move(uci = "h4e1")!!))
    }

    @Test
    fun checkAndMateSuffixes() {
        val g = game("f3 e5 g4 Qh4#")
        assertEquals("Qh4#", g.moves.lastOrNull()?.san)
        val check = game("e4 d5 Bb5+")
        assertEquals(true, check.moves.lastOrNull()?.isCheck)
    }
}

class OutcomeTests {
    @Test
    fun foolsMate() {
        val g = game("f3 e5 g4 Qh4#")
        assertEquals(GameOutcome.Win(PieceColor.black, WinReason.checkmate), g.outcome)
    }

    @Test
    fun stalemate() {
        val g = game("Qc7", from = "k7/8/1K6/8/8/8/8/2Q5 w - - 0 1")
        assertEquals(GameOutcome.Draw(DrawReason.stalemate), g.outcome)
    }

    @Test
    fun insufficientMaterial() {
        val arguments = listOf(
            "8/8/4k3/8/8/3K4/8/8 w - - 0 1" to true,
            "8/8/4k3/8/8/3KN3/8/8 w - - 0 1" to true,
            "8/8/4k3/8/8/3KB3/8/8 w - - 0 1" to true,
            "8/8/4kb2/8/8/3KB3/8/8 w - - 0 1" to true, // fous de même couleur
            "8/5b2/4k3/8/8/3KB3/8/8 w - - 0 1" to false, // fous de couleurs opposées
            "8/8/4k3/8/8/3KNN2/8/8 w - - 0 1" to false,
            "8/8/4k3/8/8/3KP3/8/8 w - - 0 1" to false,
        )
        assertEquals(7, arguments.size)
        for ((fen, expected) in arguments) {
            assertEquals(fen, expected, Position(fen = fen).isInsufficientMaterial)
        }
    }

    @Test
    fun captureLeadingToDeadPosition() {
        val g = game("Kxe5", from = "6k1/8/8/4p3/4K3/8/8/8 w - - 0 1")
        assertEquals(GameOutcome.Draw(DrawReason.insufficientMaterial), g.outcome)
    }

    @Test
    fun threefoldIsClaimableAndFivefoldIsAutomatic() {
        val g = Game()
        val cycle = listOf("Nf3", "Nf6", "Ng1", "Ng8")
        for (san in cycle) g.play(san = san)
        assertNull(g.claimableDraw) // 2 occurrences
        for (san in cycle) g.play(san = san)
        assertEquals(DrawReason.threefoldRepetition, g.claimableDraw)
        assertNull(g.outcome)
        for (san in cycle + cycle) g.play(san = san)
        assertEquals(GameOutcome.Draw(DrawReason.fivefoldRepetition), g.outcome)
    }

    @Test
    fun claimDraw() {
        val g = game("Nf3 Nf6 Ng1 Ng8 Nf3 Nf6 Ng1 Ng8")
        g.claimDraw()
        assertEquals(GameOutcome.Draw(DrawReason.threefoldRepetition), g.outcome)
        val fresh = Game()
        assertEquals(GameError.DrawNotClaimable, expectThrows<GameError> { fresh.claimDraw() })
    }

    @Test
    fun repetitionIgnoresPositionsWithDifferentCastlingRights() {
        // Même placement, mais les droits de roque changent quand la tour bouge.
        val g = Game(position = Position(fen = "4k3/8/8/8/8/8/8/R3K3 w Q - 0 1"))
        for (san in listOf("Ra2", "Kd8", "Ra1", "Ke8")) g.play(san = san)
        assertEquals(1, g.repetitionCount)
    }

    @Test
    fun fiftyMovesClaimableAnd75Automatic() {
        val g = Game(position = Position(fen = "8/8/4k3/8/8/R2K4/8/8 w - - 99 80"))
        assertNull(g.claimableDraw)
        g.play(san = "Kd4")
        assertEquals(DrawReason.fiftyMoves, g.claimableDraw)

        val long = Game(position = Position(fen = "8/8/4k3/8/8/R2K4/8/8 w - - 149 120"))
        long.play(san = "Kd4")
        assertEquals(GameOutcome.Draw(DrawReason.seventyFiveMoves), long.outcome)
    }

    @Test
    fun checkmateTakesPrecedenceOver75Moves() {
        val g = Game(position = Position(fen = "k7/8/1K6/8/8/8/8/7R w - - 149 120"))
        g.play(san = "Rh8#")
        assertEquals(GameOutcome.Win(PieceColor.white, WinReason.checkmate), g.outcome)
    }

    @Test
    fun flagFall() {
        val normal = Game()
        normal.flagFall(PieceColor.white)
        assertEquals(GameOutcome.Win(PieceColor.black, WinReason.timeout), normal.outcome)

        val bareKing = Game(position = Position(fen = "8/8/4k3/8/8/3K4/8/Q7 w - - 0 1"))
        bareKing.flagFall(PieceColor.white) // les Noirs n'ont que leur roi
        assertEquals(GameOutcome.Draw(DrawReason.timeoutVersusInsufficientMaterial), bareKing.outcome)
    }

    @Test
    fun undoRestoresEverything() {
        val g = game("f3 e5 g4 Qh4#")
        g.undo()
        assertNull(g.outcome)
        assertEquals(3, g.moves.size)
        assertEquals(1, g.repetitionCount)
        g.play(san = "d5")
        assertNull(g.outcome)
    }

    @Test
    fun capturedPieces() {
        val g = game("e4 d5 exd5 Qxd5 Nc3 Qxg2 Bxg2")
        assertEquals(listOf(PieceKind.queen, PieceKind.pawn), g.capturedPieces(of = PieceColor.black))
        assertEquals(listOf(PieceKind.pawn, PieceKind.pawn), g.capturedPieces(of = PieceColor.white))
    }
}

class PGNTests {
    @Test
    fun exportThenImport() {
        val original = game("e4 e5 Nf3 Nc6 Bb5 a6 Ba4 Nf6 O-O Be7 Re1 b5 Bb3 d6 c3 O-O")
        val pgn = original.pgn(tags = listOf(PGNTag("Event", "Test \"citation\""), PGNTag("White", "A"), PGNTag("Black", "B")))
        assertTrue(pgn.contains("[Result \"*\"]"))
        assertTrue(pgn.contains("1. e4 e5 2. Nf3 Nc6 3. Bb5 a6"))
        val (tags, parsed) = Game.parse(pgn = pgn)
        assertEquals("Test \"citation\"", tags["Event"])
        assertEquals(original.position, parsed.position)
        assertEquals(original.moves.map { it.san }, parsed.moves.map { it.san })
    }

    @Test
    fun importWithCommentsVariationsAndNAGs() {
        val pgn = """
        [Event "?"]
        [Result "0-1"]

        1. f3 {mauvais} e5 ${'$'}1 2. g4?? (2. e4 Nf6) 2... Qh4# 0-1
        """.trimIndent()
        assertTrue(pgn.contains(" e5 $1 2. g4?? "))
        val (_, g) = Game.parse(pgn = pgn)
        assertEquals(GameOutcome.Win(PieceColor.black, WinReason.checkmate), g.outcome)
        assertTrue(g.pgn().contains("[Result \"0-1\"]"))
    }

    @Test
    fun customStartPosition() {
        val source = game("Kb8", from = "k7/8/1K6/8/8/8/8/2Q5 b - - 0 40")
        val pgn = source.pgn()
        assertTrue(pgn.contains("[SetUp \"1\"]"))
        assertTrue(pgn.contains("40... Kb8"))
        assertEquals(source.position, Game.parse(pgn = pgn).game.position)
    }

    @Test
    fun rejectsIllegalMove() {
        expectThrows<PGNError> { Game.parse(pgn = "1. e4 e5 2. Ke3 *") }
    }
}
