package fr.matthieu_lebihan.echecs.core

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Portage de TrainingTests.swift.

class TrainingLineTests {
    @Test
    fun acceptsExpectedMovesAndPlaysReplies() {
        val run = TrainingRun(line = TrainingLine(fen = "8/6k1/R7/1R6/8/8/8/6K1 w - - 0 1", moves = listOf("b5b7", "g7g8", "a6a8"), endsInMate = true))
        assertEquals(PieceColor.white, run.solver)
        assertEquals(TrainingRun.Verdict.Wrong, run.play(Move(uci = "b5b8")!!))
        assertEquals(TrainingRun.Verdict.Correct(reply = Move(uci = "g7g8"), solved = false), run.play(Move(uci = "b5b7")!!))
        assertEquals(1, run.solvedMoveCount)
        assertEquals(TrainingRun.Verdict.Correct(reply = null, solved = true), run.play(Move(uci = "a6a8")!!))
        assertTrue(run.isSolved && run.position.isCheckmate)
    }

    @Test
    fun acceptsAnyMateOnTheLastMoveOnly() {
        val run = TrainingRun(line = TrainingLine(fen = "7k/4Q3/6K1/8/8/8/8/8 w - - 0 1", moves = listOf("e7e8"), endsInMate = true))
        // Dame en f7 fait pat : refusé.
        assertEquals(TrainingRun.Verdict.Wrong, run.play(Move(uci = "e7f7")!!))
        // Un autre mat que celui de la solution est accepté.
        assertEquals(TrainingRun.Verdict.Correct(reply = null, solved = true), run.play(Move(uci = "e7g7")!!))
    }

    @Test
    fun acceptsAlternativesOnSingleMoveLines() {
        val run = TrainingRun(line = TrainingLine(fen = Position.startFEN, moves = listOf("e2e4"), alternatives = listOf("d2d4")))
        assertEquals(TrainingRun.Verdict.Wrong, run.play(Move(uci = "g1f3")!!))
        assertEquals(TrainingRun.Verdict.Correct(reply = null, solved = true), run.play(Move(uci = "d2d4")!!))
    }

    @Test
    fun rejectsBrokenLines() {
        assertEquals(
            TrainingLineError.InvalidFEN,
            expectThrows<TrainingLineError> { TrainingLine(fen = "nope", moves = listOf("e2e4")).validate() },
        )
        assertEquals(
            TrainingLineError.IllegalMove(index = 0, uci = "e2e5"),
            expectThrows<TrainingLineError> { TrainingLine(fen = Position.startFEN, moves = listOf("e2e5")).validate() },
        )
        assertEquals(
            TrainingLineError.EndsWithReply,
            expectThrows<TrainingLineError> { TrainingLine(fen = Position.startFEN, moves = listOf("e2e4", "e7e5")).validate() },
        )
        assertEquals(
            TrainingLineError.DoesNotEndInMate,
            expectThrows<TrainingLineError> { TrainingLine(fen = Position.startFEN, moves = listOf("e2e4"), endsInMate = true).validate() },
        )
    }
}

class LessonCatalogTests {
    @Test
    fun lessonIdentifiersAreUnique() {
        assertEquals(LessonCatalog.all.size, LessonCatalog.all.map { it.id }.toSet().size)
        assertEquals(11, LessonCatalog.all.size)
    }

    @Test
    fun everyStepIsPlayable() {
        for (lesson in LessonCatalog.all) {
            assertTrue(lesson.id, lesson.exerciseCount >= 1)
            for (step in lesson.steps) {
                val position = Position(fen = step.fen)
                for (mark in step.marks) assertNotNull("case invalide $mark", Square(mark))
                step.arrow?.let { assertNotNull(Move(uci = it)) }
                val exercise = step.exercise
                if (exercise != null) {
                    exercise.validate()
                    assertEquals(step.fen, exercise.fen)
                } else {
                    // Une position d'explication doit être légale : le camp qui vient de jouer n'est pas en échec.
                    val king = position.kingSquare(of = position.sideToMove.opposite)
                    assertFalse("position illégale : ${step.fen}", position.isAttacked(king, by = position.sideToMove))
                }
            }
        }
    }

    @Test
    fun stalemateExampleIsAStalemate() {
        assertTrue(Position(fen = "7k/5Q2/6K1/8/8/8/8/8 b - - 0 1").isStalemate)
        assertTrue(Position(fen = "3R2k1/5ppp/8/8/8/8/8/6K1 b - - 0 1").isCheckmate)
    }
}

class PuzzleLibraryTests {
    @Test
    fun bundledPuzzlesAreValid() {
        val puzzles = PuzzleLibrary.bundled
        assertEquals(puzzles.size, puzzles.map { it.id }.toSet().size)
        assertEquals(puzzles.size, puzzles.map { it.fen }.toSet().size)
        for (puzzle in puzzles) puzzle.validate()
        assertEquals(puzzles.map { it.level }.sorted(), puzzles.map { it.level })
    }

    @Test
    fun mateThemeRequiresTheAnnouncedLength() {
        val puzzle = Puzzle(id = "x", fen = "6k1/5ppp/8/8/8/8/8/3R2K1 w - - 0 1", moves = listOf("d1d8"), theme = PuzzleTheme.mateIn2, level = 1)
        assertEquals(Puzzle.ValidationError.WrongMateLength, expectThrows<Puzzle.ValidationError> { puzzle.validate() })
    }
}

class GameReviewTests {
    @Test
    fun expectedScoreIsSymmetric() {
        assertEquals(0.5, Evaluation.Centipawns(0).whiteExpectedScore, 0.0)
        assertTrue(abs(Evaluation.Centipawns(400).whiteExpectedScore - 10.0 / 11.0) < 1e-9)
        assertTrue(abs(Evaluation.Centipawns(150).whiteExpectedScore + Evaluation.Centipawns(-150).whiteExpectedScore - 1) < 1e-9)
        assertTrue(Evaluation.Mate(3).whiteExpectedScore > 0.99997)
        assertEquals(0.5, Evaluation.Finished(whiteScore = 0.5).expectedScore(PieceColor.black), 0.0)
        assertEquals(-1000, Evaluation.Finished(whiteScore = 0.0).centipawns(limit = 1000))
    }

    @Test
    fun qualityThresholds() {
        assertEquals(MoveQuality.excellent, MoveQuality(expectedLoss = 0.0))
        assertEquals(MoveQuality.good, MoveQuality(expectedLoss = 0.03))
        assertEquals(MoveQuality.inaccuracy, MoveQuality(expectedLoss = 0.07))
        assertEquals(MoveQuality.mistake, MoveQuality(expectedLoss = 0.15))
        assertEquals(MoveQuality.blunder, MoveQuality(expectedLoss = 0.4))
    }

    @Test
    fun reviewAttributesLossesToTheMover() {
        // Blancs : coup neutre. Noirs : gaffe de 300. Blancs : rendent 300. Noirs : premier choix du moteur.
        val evaluations: List<Evaluation> = listOf(
            Evaluation.Centipawns(20), Evaluation.Centipawns(20), Evaluation.Centipawns(320), Evaluation.Centipawns(20),
            Evaluation.Centipawns(60),
        )
        val review = GameReview(evaluations = evaluations, firstMover = PieceColor.white, playedBest = listOf(false, false, false, true))
        assertEquals(listOf(PieceColor.white, PieceColor.black, PieceColor.white, PieceColor.black), review.moves.map { it.mover })
        assertEquals(listOf(0, 300, 300, 0), review.moves.map { it.centipawnLoss })
        assertEquals(MoveQuality.blunder, review.moves[1].quality)
        assertTrue(review.moves[3].quality == MoveQuality.excellent && review.moves[3].isBest)
        assertEquals(150.0, review.summary(PieceColor.white).averageCentipawnLoss)
        assertEquals(1, review.summary(PieceColor.black).count(MoveQuality.blunder))
        assertEquals(listOf(1, 2), review.keyMoments().map { it.ply })
    }

    @Test
    fun aMoveThatImprovesTheEvaluationCostsNothing() {
        val review = GameReview(
            evaluations = listOf(Evaluation.Centipawns(0), Evaluation.Centipawns(80)), firstMover = PieceColor.white,
            playedBest = listOf(false),
        )
        assertTrue(review.moves[0].expectedLoss == 0.0 && review.moves[0].centipawnLoss == 0)
    }

    @Test
    fun emptyGameHasNoSummary() {
        val review = GameReview(evaluations = listOf(Evaluation.Centipawns(0)), firstMover = PieceColor.white, playedBest = emptyList())
        assertTrue(review.moves.isEmpty())
        assertNull(review.summary(PieceColor.white).averageCentipawnLoss)
    }
}

class OpeningBookTests {
    @Test
    fun everyLineIsLegalAndUnique() {
        val seen = HashSet<List<String>>()
        for (entry in OpeningBook.entries) {
            assertTrue("doublon : ${entry.moves}", seen.add(entry.moves))
            val game = Game()
            for (san in entry.moves) {
                val played = game.play(san = san)
                assertEquals("${entry.name} : $san s'écrit ${played.san}", san, played.san)
            }
        }
    }

    @Test
    fun longestKnownPrefixWins() {
        assertEquals("Espagnole, défense Morphy", OpeningBook.name(forSAN = listOf("e4", "e5", "Nf3", "Nc6", "Bb5", "a6", "Ba4")))
        assertEquals("Défense sicilienne", OpeningBook.name(forSAN = listOf("e4", "c5", "Nf3", "Nc6")))
        assertEquals("Partie ouverte", OpeningBook.name(forSAN = listOf("e4", "e5", "Qh5", "Nc6", "Bc4", "Nf6", "Qxf7#")))
        assertNull(OpeningBook.name(forSAN = listOf("a3")))
        assertNull(OpeningBook.name(forSAN = emptyList()))
    }
}

class TrainingProgressTests {
    private fun puzzle(id: String, level: Int, theme: PuzzleTheme = PuzzleTheme.mateIn1): Puzzle =
        Puzzle(id = id, fen = "6k1/5ppp/8/8/8/8/8/3R2K1 w - - 0 1", moves = listOf("d1d8"), theme = theme, level = level)

    @Test
    fun levelRisesAfterThreeCleanSolvesAndFallsAfterTwoFailures() {
        var progress = TrainingProgress()
        for (index in 0 until 3) progress = progress.record(puzzle("a$index", level = 1), result = TrainingProgress.PuzzleResult.firstTry)
        assertTrue(progress.level == 2 && progress.streak == 0)
        progress = progress.record(puzzle("b", level = 2), result = TrainingProgress.PuzzleResult.withHelp)
        assertTrue(progress.level == 2 && progress.solved.contains("b") && !progress.solvedFirstTry.contains("b"))
        progress = progress.record(puzzle("c", level = 2), result = TrainingProgress.PuzzleResult.revealed)
        assertTrue(progress.level == 1 && !progress.solved.contains("c"))
        progress = progress.record(puzzle("d", level = 1), result = TrainingProgress.PuzzleResult.revealed)
        progress = progress.record(puzzle("e", level = 1), result = TrainingProgress.PuzzleResult.revealed)
        assertEquals(1, progress.level)
    }

    @Test
    fun levelIsCappedAtFive() {
        var progress = TrainingProgress()
        for (index in 0 until 30) progress = progress.record(puzzle("a$index", level = 1), result = TrainingProgress.PuzzleResult.firstTry)
        assertEquals(5, progress.level)
    }

    @Test
    fun nextPuzzlePrefersUnsolvedAtTheClosestLevel() {
        val puzzles = listOf(puzzle("p1", level = 1), puzzle("p2", level = 3), puzzle("p3", level = 3, theme = PuzzleTheme.mateIn2), puzzle("p4", level = 5))
        var progress = TrainingProgress()
        progress = progress.copy(level = 3)
        assertEquals("p2", progress.nextPuzzle(puzzles)?.id)
        assertEquals("p3", progress.nextPuzzle(puzzles, theme = PuzzleTheme.mateIn2)?.id)
        assertEquals("p3", progress.nextPuzzle(puzzles, after = "p2")?.id)
        progress = progress.copy(solved = setOf("p2", "p3"))
        assertEquals("p1", progress.nextPuzzle(puzzles)?.id)
        progress = progress.copy(solved = setOf("p1", "p2", "p3", "p4"))
        assertEquals("p3", progress.nextPuzzle(puzzles, after = "p2")?.id)
        assertNull(progress.nextPuzzle(emptyList(), theme = null))
    }
}
