package fr.matthieu_lebihan.echecs.core

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Portage de CoachTests.swift.

private fun game(ucis: List<String>, from: String = Position.startFEN): Game {
    val game = Game(position = Position(fen = from))
    for (uci in ucis) game.play(Move(uci = uci)!!)
    return game
}

private fun move(
    ply: Int = 0, phase: GamePhase = GamePhase.middlegame, pawnEnding: Boolean = false, loss: Double = 0.0,
    seconds: Double? = null, hung: Boolean = false, missedCapture: Boolean = false, missedMate: Boolean = false,
    exposed: Boolean = false, better: String? = "a2a3",
): CoachMove =
    CoachMove(
        ply = ply, phase = phase, isPawnEnding = pawnEnding, expectedLoss = loss, quality = MoveQuality(expectedLoss = loss),
        seconds = seconds, hungPiece = hung, missedCapture = missedCapture, missedMate = missedMate, exposedKing = exposed,
        betterMove = if (loss > 0) better else null,
    )

private fun coachGame(
    id: String, result: CoachResult = CoachResult.loss, moves: List<CoachMove>, castledAt: Int? = 6,
    winning: Boolean = false, initial: Double? = null,
): CoachGame =
    CoachGame(
        id = id, player = PieceColor.white, result = result, moves = moves, castledAtMove = castledAt,
        hadWinningPosition = winning, initialSeconds = initial,
    )

/** Vingt coups sans faute : de quoi atteindre les seuils de taille d'échantillon. */
private fun quiet(count: Int = 20, phase: GamePhase = GamePhase.middlegame, seconds: Double? = null): List<CoachMove> =
    (0 until count).map { move(ply = it * 2, phase = phase, seconds = seconds) }

private fun centipawns(vararg values: Int): List<Evaluation> = values.map { Evaluation.Centipawns(it) }

class CoachGameTests {
    @Test
    fun phaseFollowsMoveNumberAndMaterial() {
        assertEquals(GamePhase.opening, GamePhase(position = Position.start, ply = 0))
        assertEquals(GamePhase.opening, GamePhase(position = Position.start, ply = 19))
        assertEquals(GamePhase.middlegame, GamePhase(position = Position.start, ply = 20))
        val rookEnding = Position(fen = "8/5pk1/6p1/8/8/6P1/r4PK1/1R6 w - - 0 40")
        assertEquals(GamePhase.endgame, GamePhase(position = rookEnding, ply = 78))
        // Dame et fou contre dame et fou : 12 points chacun, c'est une finale.
        val light = Position(fen = "3bq1k1/5ppp/8/8/8/8/5PPP/3BQ1K1 w - - 0 30")
        assertEquals(GamePhase.endgame, GamePhase(position = light, ply = 58))
        // Dame et tour : 14 points, encore un milieu de partie.
        val heavy = Position(fen = "3rq1k1/5ppp/8/8/8/8/5PPP/3RQ1K1 w - - 0 30")
        assertEquals(GamePhase.middlegame, GamePhase(position = heavy, ply = 58))
    }

    @Test
    fun detectsAHungPiece() {
        // 1. e4 e5 2. Dh5 Cc6 3. Dxf7+?? : la dame est reprise par le roi.
        val played = game(listOf("e2e4", "e7e5", "d1h5", "b8c6", "h5f7", "e8f7"))
        val evaluations = centipawns(20, 20, 20, 0, 0, -900, -900)
        val best: List<String?> = listOf("e2e4", "e7e5", "g1f3", "b8c6", "f1c4", "e8f7", null)
        val sample = CoachGame(id = "g", game = played, player = PieceColor.white, result = CoachResult.loss, evaluations = evaluations, bestMoves = best)
        assertEquals(3, sample.moves.size)
        val blunder = sample.moves.last()
        assertEquals(4, blunder.ply)
        assertEquals(MoveQuality.blunder, blunder.quality)
        assertTrue(blunder.hungPiece)
        assertEquals("f1c4", blunder.betterMove)
        assertTrue(!blunder.missedCapture && !blunder.missedMate)
        assertNull(sample.moves[0].betterMove)
        assertNull(sample.castledAtMove)
        assertFalse(sample.hadWinningPosition)
    }

    @Test
    fun aDefendedPieceOfEqualValueIsNotHung() {
        // Échange de cavaliers défendus : la prise par le premier choix du moteur ne gagne rien.
        val played = game(listOf("e2e4", "e7e5", "g1f3", "b8c6", "b1c3", "g8f6", "f3e5", "c6e5"))
        val evaluations = centipawns(20, 20, 20, 20, 20, 20, 20, -300, -300)
        val best = MutableList<String?>(9) { null }
        best[6] = "d2d4"
        best[7] = "c6e5"
        val sample = CoachGame(id = "g", game = played, player = PieceColor.white, result = CoachResult.loss, evaluations = evaluations, bestMoves = best)
        val blunder = sample.moves.last()
        // Le cavalier e5 n'était pas défendu : c'est bien une pièce en prise.
        assertTrue(blunder.hungPiece)

        val position = Position(fen = "r1bqkb1r/pppp1ppp/2n2n2/4p3/4P3/2N2N2/PPPP1PPP/R1BQKB1R w KQkq - 4 4")
        // Cxe5 prend un pion : jamais compté comme un gain de pièce.
        assertFalse(CoachGame.winsPiece(Move(uci = "f3e5")!!, position))
        val exchange = Position(fen = "r1bqkb1r/pppp1ppp/5n2/4n3/4P3/2N5/PPPP1PPP/R1BQKB1R w KQkq - 0 5")
        // Un cavalier c3 qui prendrait un cavalier défendu : valeur égale, défendu → pas un gain.
        val defended = Position(fen = "r1bqkb1r/ppp2ppp/3p1n2/4n3/4P3/2N2N2/PPPP1PPP/R1BQKB1R w KQkq - 0 5")
        assertFalse(CoachGame.winsPiece(Move(uci = "f3e5")!!, defended))
        assertFalse(CoachGame.winsPiece(Move(uci = "c3d5")!!, exchange))
    }

    @Test
    fun detectsMissedCaptureAndMissedMate() {
        // Les Blancs peuvent prendre la dame en d5 avec le fou et jouent h3.
        val fen = "r1b1kbnr/ppp1pppp/2n5/3q4/8/5B2/PPPP1PPP/RNBQK1NR w KQkq - 0 4"
        val played = game(listOf("h2h3", "d5e5"), from = fen)
        val sample = CoachGame(
            id = "g", game = played, player = PieceColor.white, result = CoachResult.draw,
            evaluations = centipawns(600, 0, 0), bestMoves = listOf("f3d5", "d5e5", null),
        )
        assertTrue(sample.moves[0].missedCapture)
        assertFalse(sample.moves[0].hungPiece)
        assertTrue(sample.hadWinningPosition)

        // Mat en 1 disponible (Da8), le joueur joue autre chose.
        val mateFEN = "6k1/5ppp/8/8/8/8/5PPP/Q5K1 w - - 0 1"
        val slow = game(listOf("h2h3", "h7h6"), from = mateFEN)
        val missed = CoachGame(
            id = "m", game = slow, player = PieceColor.white, result = CoachResult.win,
            evaluations = listOf(Evaluation.Mate(1), Evaluation.Centipawns(100), Evaluation.Centipawns(100)),
            bestMoves = listOf("a1a8", "h7h6", null),
        )
        assertTrue(missed.moves[0].missedMate)
        // Mat manqué mais position toujours écrasante : ce n'est pas une erreur au sens du bilan.
        val harmless = CoachGame(
            id = "h", game = slow, player = PieceColor.white, result = CoachResult.win,
            evaluations = listOf(Evaluation.Mate(1), Evaluation.Centipawns(900), Evaluation.Centipawns(900)),
            bestMoves = listOf("a1a8", "h7h6", null),
        )
        assertFalse(harmless.moves[0].missedMate)
        // Un mat plus long reste un mat : rien n'est manqué.
        val kept = CoachGame(
            id = "k", game = slow, player = PieceColor.white, result = CoachResult.win,
            evaluations = listOf(Evaluation.Mate(1), Evaluation.Mate(3), Evaluation.Mate(2)),
            bestMoves = listOf("a1a8", "h7h6", null),
        )
        assertFalse(kept.moves[0].missedMate)
    }

    @Test
    fun recordsCastlingAndTimes() {
        val ucis = listOf("e2e4", "e7e5", "g1f3", "b8c6", "f1c4", "f8c5", "e1g1", "g8f6")
        val played = game(ucis)
        val evaluations = List<Evaluation>(9) { Evaluation.Centipawns(20) }
        val best = List<String?>(9) { null }
        val times = listOf(1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0, 8.0)
        val sample = CoachGame(
            id = "g", game = played, player = PieceColor.white, result = CoachResult.draw, evaluations = evaluations,
            bestMoves = best, moveTimes = times, initialSeconds = 180.0,
        )
        assertEquals(4, sample.castledAtMove)
        assertEquals(listOf<Double?>(1.0, 3.0, 5.0, 7.0), sample.moves.map { it.seconds })
        val black = CoachGame(
            id = "g", game = played, player = PieceColor.black, result = CoachResult.draw, evaluations = evaluations,
            bestMoves = best, moveTimes = listOf(1.0, 2.0),
        )
        assertNull(black.castledAtMove)
        // Temps incomplets : ignorés plutôt qu'attribués au mauvais coup.
        assertTrue(black.moves.all { it.seconds == null })
    }
}

class CoachReportTests {
    @Test
    fun staysSilentBelowThreeGames() {
        val games = (0 until 2).map {
            coachGame("g$it", moves = quiet() + listOf(move(ply = 40, loss = 0.4, hung = true), move(ply = 42, loss = 0.4, hung = true)))
        }
        val report = CoachReport(games = games)
        assertFalse(report.isReliable)
        assertTrue(report.weaknesses.isEmpty())
        assertEquals(4, report.errors.size)
    }

    @Test
    fun reportsHangingPiecesWithExamples() {
        val games = (0 until 4).map { index ->
            coachGame("g$index", moves = quiet() + listOf(move(ply = 40, loss = 0.2 + index.toDouble() / 10, hung = true)))
        }
        val report = CoachReport(games = games)
        val weakness = report.weaknesses.firstOrNull { it.kind == WeaknessKind.hangingPieces }
        assertEquals(4, weakness?.occurrences)
        assertEquals(4, weakness?.sample)
        // Exemples classés du plus coûteux au moins coûteux.
        assertEquals(MoveReference(gameID = "g3", ply = 40), weakness?.examples?.firstOrNull())
        assertEquals(WeaknessKind.hangingPieces, report.weaknesses.firstOrNull()?.kind)
    }

    @Test
    fun aSingleAccidentIsNotAWeakness() {
        val games = (0 until 5).map { coachGame("g$it", moves = quiet()) }.toMutableList()
        games[0] = games[0].copy(moves = games[0].moves + move(ply = 40, loss = 0.5, hung = true, missedCapture = true))
        assertTrue(CoachReport(games = games).weaknesses.isEmpty())
    }

    @Test
    fun reportsKingLeftInTheCentre() {
        val games = listOf(
            coachGame("a", moves = quiet(), castledAt = null),
            coachGame("b", moves = quiet(), castledAt = 15),
            coachGame("c", moves = quiet(), castledAt = 7),
            // Partie trop courte pour être comptée.
            coachGame("d", moves = quiet(8), castledAt = null),
        )
        val weakness = CoachReport(games = games).weaknesses.firstOrNull { it.kind == WeaknessKind.kingSafety }
        assertEquals(2, weakness?.occurrences)
        assertEquals(3, weakness?.sample)
    }

    @Test
    fun reportsSpoiledWinningPositions() {
        val games = listOf(
            coachGame("a", result = CoachResult.loss, moves = quiet(), winning = true),
            coachGame("b", result = CoachResult.draw, moves = quiet(), winning = true),
            coachGame("c", result = CoachResult.win, moves = quiet(), winning = true),
            coachGame("d", result = CoachResult.loss, moves = quiet(), winning = false),
        )
        val weakness = CoachReport(games = games).weaknesses.firstOrNull { it.kind == WeaknessKind.conversion }
        assertEquals(2, weakness?.occurrences)
        assertEquals(3, weakness?.sample)
    }

    @Test
    fun reportsTheWeakestPhaseOnlyWhenClearlyWorse() {
        val endgame = (0 until 6).map { move(ply = 80 + it * 2, phase = GamePhase.endgame, loss = if (it < 2) 0.3 else 0.0) }
        val games = (0 until 3).map { coachGame("g$it", moves = quiet() + endgame) }
        val report = CoachReport(games = games)
        val weakness = report.weaknesses.firstOrNull { it.kind == WeaknessKind.endgame }
        assertEquals(18, weakness?.sample)
        assertEquals(6, weakness?.occurrences)
        assertTrue(abs((weakness?.measure ?: 0.0) - 0.1) < 1e-9)
        assertTrue(report.weaknesses.all { it.kind != WeaknessKind.middlegame && it.kind != WeaknessKind.opening })

        // Même perte partout : aucune phase ne ressort.
        val flat = (0 until 3).map { index ->
            coachGame(
                "f$index",
                moves = (0 until 40).map { move(ply = it * 2, phase = if (it < 20) GamePhase.middlegame else GamePhase.endgame, loss = 0.06) },
            )
        }
        assertTrue(
            CoachReport(games = flat).weaknesses.all {
                !listOf(WeaknessKind.opening, WeaknessKind.middlegame, WeaknessKind.endgame).contains(it.kind)
            }
        )
    }

    @Test
    fun reportsPawnEndings() {
        val ending = (0 until 4).map {
            move(ply = 100 + it * 2, phase = GamePhase.endgame, pawnEnding = true, loss = if (it == 0) 0.3 else 0.0)
        }
        val games = (0 until 3).map { coachGame("g$it", moves = quiet(30) + ending) }
        val weakness = CoachReport(games = games).weaknesses.firstOrNull { it.kind == WeaknessKind.pawnEndings }
        assertEquals(3, weakness?.occurrences)
        assertEquals(12, weakness?.sample)
    }

    @Test
    fun reportsHastyErrorsOnlyFromMeasuredTimes() {
        val timed = (0 until 3).map { coachGame("g$it", moves = quiet(seconds = 10.0) + listOf(move(ply = 40, loss = 0.3, seconds = 1.5))) }
        val weakness = CoachReport(games = timed).weaknesses.firstOrNull { it.kind == WeaknessKind.hastyErrors }
        assertEquals(3, weakness?.occurrences)
        assertEquals(3, weakness?.sample)

        val untimed = (0 until 3).map { coachGame("g$it", moves = quiet() + listOf(move(ply = 40, loss = 0.3))) }
        assertTrue(CoachReport(games = untimed).weaknesses.all { it.kind != WeaknessKind.hastyErrors && it.kind != WeaknessKind.openingTime })

        val slow = (0 until 3).map { coachGame("g$it", moves = quiet(seconds = 10.0) + listOf(move(ply = 40, loss = 0.3, seconds = 20.0))) }
        assertTrue(CoachReport(games = slow).weaknesses.all { it.kind != WeaknessKind.hastyErrors })
    }

    @Test
    fun reportsTimeSpentInTheOpening() {
        // 8 s par coup sur 10 coups = 80 s sur 180 s.
        val games = (0 until 3).map { coachGame("g$it", moves = quiet(seconds = 8.0), initial = 180.0) }
        val weakness = CoachReport(games = games).weaknesses.firstOrNull { it.kind == WeaknessKind.openingTime }
        assertEquals(3, weakness?.sample)
        assertTrue(abs((weakness?.measure ?: 0.0) - 80.0 / 180) < 1e-9)
        val brisk = (0 until 3).map { coachGame("g$it", moves = quiet(seconds = 2.0), initial = 180.0) }
        assertTrue(CoachReport(games = brisk).weaknesses.isEmpty())
    }
}

class TrainingPlanTests {
    private fun report(kind: (Int) -> List<CoachMove>): CoachReport =
        CoachReport(games = (0 until 4).map { coachGame("g$it", moves = quiet() + kind(it)) })

    @Test
    fun aPersonalPlanTargetsTheMainWeakness() {
        val hanging = report { listOf(move(ply = 40, loss = 0.3, hung = true)) }
        val plan = TrainingPlan(report = hanging, progress = TrainingProgress(), day = 0, reviewableErrors = hanging.errors.size)
        assertTrue(plan.isPersonalized)
        assertEquals(
            listOf(
                PlanActivity.Mistakes(count = 4), PlanActivity.Lesson(id = "values"),
                PlanActivity.Puzzles(theme = PuzzleTheme.advantage, count = 3),
            ),
            plan.steps.map { it.activity },
        )
        assertTrue(plan.steps.all { it.reason == WeaknessKind.hangingPieces })
        assertTrue(TrainingPlan.minutes.contains(plan.totalMinutes))
    }

    @Test
    fun thePlanAdaptsToProgressAndDay() {
        val hanging = report { listOf(move(ply = 40, loss = 0.3, hung = true)) }
        var progress = TrainingProgress()
        progress = progress.copy(completedLessons = setOf("values"))
        val next = TrainingPlan(report = hanging, progress = progress, day = 1, reviewableErrors = 1)
        assertEquals(
            listOf(
                PlanActivity.Mistakes(count = 1), PlanActivity.Lesson(id = "fork"),
                PlanActivity.Puzzles(theme = PuzzleTheme.mateIn2, count = 6),
            ),
            next.steps.map { it.activity },
        )
        progress = progress.copy(completedLessons = setOf("values", "fork", "pin"))
        val done = TrainingPlan(report = hanging, progress = progress, day = 0, reviewableErrors = 0)
        assertEquals(listOf<PlanActivity>(PlanActivity.Puzzles(theme = PuzzleTheme.advantage, count = 12)), done.steps.map { it.activity })
        assertTrue(done.isPersonalized)
    }

    @Test
    fun withoutDiagnosisThePlanIsGeneral() {
        val empty = CoachReport(games = emptyList())
        val plan = TrainingPlan(report = empty, progress = TrainingProgress(), day = 3, reviewableErrors = 0)
        assertFalse(plan.isPersonalized)
        assertEquals(
            listOf(PlanActivity.Lesson(id = "pieces"), PlanActivity.Puzzles(theme = null, count = 7)),
            plan.steps.map { it.activity },
        )
        assertTrue(TrainingPlan.minutes.contains(plan.totalMinutes))
    }

    @Test
    fun everyPlanLastsTenToFifteenMinutes() {
        val reports = listOf(
            report { listOf(move(ply = 40, loss = 0.3, hung = true)) },
            report { listOf(move(ply = 40, loss = 0.3, missedMate = true)) },
            CoachReport(games = emptyList()),
        )
        var progress = TrainingProgress()
        for (round in 0 until 3) {
            for (report in reports) {
                for (errors in listOf(0, 1, 2, 9)) {
                    val plan = TrainingPlan(report = report, progress = progress, day = round, reviewableErrors = errors)
                    assertTrue(TrainingPlan.minutes.contains(plan.totalMinutes))
                    assertEquals(plan.steps.size, plan.steps.map { it.id }.toSet().size)
                }
            }
            progress = progress.copy(
                completedLessons = progress.completedLessons + LessonCatalog.all.take(round * 6 + 3).map { it.id }
            )
        }
    }

    @Test
    fun everyMappedLessonExists() {
        for (kind in WeaknessKind.entries) {
            for (id in TrainingPlan.lessons(kind)) assertTrue(id, LessonCatalog.lesson(id = id) != null)
        }
    }
}
