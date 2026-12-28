package fr.matthieu_lebihan.echecs.core

import java.time.ZoneId
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests propres au portage Kotlin (ils n'existent pas en Swift) : compatibilité des fichiers enregistrés.
 *
 * Les chaînes JSON ci-dessous ont été PRODUITES PAR LE CODE SWIFT (sources de Packages/ChessCore compilées
 * telles quelles, `JSONEncoder` avec clés triées). Chaque valeur Kotlin équivalente doit se relire depuis
 * ce JSON et s'encoder avec la même structure (mêmes clés, mêmes valeurs ; `180` et `180.0` sont égaux).
 */
class SwiftCompatibilityTests {
    private val formats = listOf(Json, Json { encodeDefaults = true })

    private fun same(a: JsonElement, b: JsonElement): Boolean = when {
        a is JsonObject && b is JsonObject -> a.keys == b.keys && a.keys.all { same(a.getValue(it), b.getValue(it)) }
        a is JsonArray && b is JsonArray -> a.size == b.size && a.indices.all { same(a[it], b[it]) }
        a is JsonPrimitive && b is JsonPrimitive ->
            if (a.isString || b.isString) {
                a.isString && b.isString && a.content == b.content
            } else if (a.booleanOrNull != null || b.booleanOrNull != null) {
                a.booleanOrNull == b.booleanOrNull
            } else {
                a.doubleOrNull != null && a.doubleOrNull == b.doubleOrNull
            }
        else -> false
    }

    private fun <T> check(name: String, serializer: KSerializer<T>, value: T, swift: String) {
        for (json in formats) {
            assertEquals("$name : lecture du JSON Swift", value, json.decodeFromString(serializer, swift))
            val encoded = json.encodeToString(serializer, value)
            assertTrue("$name : Kotlin écrit $encoded, Swift écrit $swift", same(json.parseToJsonElement(swift), json.parseToJsonElement(encoded)))
            assertEquals("$name : relecture", value, json.decodeFromString(serializer, encoded))
        }
    }

    private val puzzle = Puzzle(id = "x", fen = "6k1/5ppp/8/8/8/8/8/3R2K1 w - - 0 1", moves = listOf("d1d8"), theme = PuzzleTheme.mateIn1, level = 1)

    private fun clock() = ChessClock(control = TimeControl(minutes = 3, increment = 2))

    private fun engagement(): EngagementState {
        var state = EngagementState(day = 361)
        state = state.record(EngagementEvent.GameFinished(won = true), day = 361)
        state = state.record(EngagementEvent.PuzzleSolved(firstTry = true), day = 361)
        state = state.record(EngagementEvent.PuzzleSolved(firstTry = true), day = 361)
        state = state.record(EngagementEvent.AnalysisCompleted, day = 361)
        state = state.noteTournament("abc")
        return state.unlockNew(PlayerRecord(games = 1, wins = 1)).first
    }

    @Test
    fun jsonMatchesSwiftCodable() {
        check("PieceColor", ListSerializer(PieceColor.serializer()), listOf(PieceColor.white, PieceColor.black), """["w","b"]""")
        check("PieceKind", ListSerializer(PieceKind.serializer()), PieceKind.entries.toList(), """["p","n","b","r","q","k"]""")
        check("Piece", Piece.serializer(), Piece(PieceColor.black, PieceKind.queen), """{"color":"b","kind":"q"}""")
        check("Square", Square.serializer(), Square("e4")!!, """{"index":28}""")
        check("MovePromotion", Move.serializer(), Move(uci = "e7e8q")!!, """{"from":{"index":52},"promotion":"q","to":{"index":60}}""")
        check("MovePlain", Move.serializer(), Move(uci = "e2e4")!!, """{"from":{"index":12},"to":{"index":28}}""")
        check("CastlingRights", ListSerializer(CastlingRights.serializer()), listOf(CastlingRights.whiteKingside.union(CastlingRights.blackQueenside), CastlingRights.all, CastlingRights.none), """[9,15,0]""")
        check("TimeControl", TimeControl.serializer(), TimeControl(minutes = 3, increment = 2), """{"incrementSeconds":2,"initialSeconds":180}""")
        check("TimeControlCategory", ListSerializer(TimeControl.Category.serializer()), TimeControl.Category.entries.toList(), """["bullet","blitz","rapid","classical"]""")
        check("ClockFresh", ChessClock.serializer(), clock(), """{"blackRemaining":180,"control":{"incrementSeconds":2,"initialSeconds":180},"whiteRemaining":180}""")
        check("ClockRunning", ChessClock.serializer(), clock().also { it.start(PieceColor.white, at = 0.0); it.press(at = 12.0) }, """{"activeColor":"b","blackRemaining":180,"control":{"incrementSeconds":2,"initialSeconds":180},"runningSince":12,"whiteRemaining":170}""")
        check("ClockPaused", ChessClock.serializer(), clock().also { it.start(PieceColor.white, at = 0.0); it.press(at = 12.0); it.pause(at = 20.5) }, """{"activeColor":"b","blackRemaining":171.5,"control":{"incrementSeconds":2,"initialSeconds":180},"whiteRemaining":170}""")
        check("WinReason", ListSerializer(WinReason.serializer()), WinReason.entries.toList(), """["checkmate","resignation","timeout"]""")
        check("DrawReason", ListSerializer(DrawReason.serializer()), DrawReason.entries.toList(), """["stalemate","insufficientMaterial","fivefoldRepetition","seventyFiveMoves","threefoldRepetition","fiftyMoves","agreement","timeoutVersusInsufficientMaterial"]""")
        check("GameOutcome", ListSerializer(GameOutcome.serializer()), listOf(GameOutcome.Win(PieceColor.white, WinReason.checkmate), GameOutcome.Win(PieceColor.black, WinReason.timeout), GameOutcome.Draw(DrawReason.stalemate)), """[{"win":{"_0":"w","_1":"checkmate"}},{"win":{"_0":"b","_1":"timeout"}},{"draw":{"_0":"stalemate"}}]""")
        check("TrainingLine", TrainingLine.serializer(), TrainingLine(fen = Position.startFEN, moves = listOf("e2e4"), alternatives = listOf("d2d4")), """{"alternatives":["d2d4"],"endsInMate":false,"fen":"rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1","moves":["e2e4"]}""")
        check("TrainingLineMate", TrainingLine.serializer(), TrainingLine(fen = "6k1/5ppp/8/8/8/8/8/3R2K1 w - - 0 1", moves = listOf("d1d8"), endsInMate = true), """{"alternatives":[],"endsInMate":true,"fen":"6k1/5ppp/8/8/8/8/8/3R2K1 w - - 0 1","moves":["d1d8"]}""")
        check("PuzzleTheme", ListSerializer(PuzzleTheme.serializer()), PuzzleTheme.entries.toList(), """["mateIn1","mateIn2","mateIn3","advantage"]""")
        check("Puzzle", Puzzle.serializer(), puzzle, """{"fen":"6k1/5ppp/8/8/8/8/8/3R2K1 w - - 0 1","id":"x","level":1,"moves":["d1d8"],"theme":"mateIn1"}""")
        check("ProgressFresh", TrainingProgress.serializer(), TrainingProgress(), """{"completedLessons":[],"level":1,"solved":[],"solvedFirstTry":[],"streak":0}""")
        check("Progress", TrainingProgress.serializer(), TrainingProgress().record(puzzle, result = TrainingProgress.PuzzleResult.firstTry).copy(completedLessons = setOf("fork")), """{"completedLessons":["fork"],"level":1,"solved":["x"],"solvedFirstTry":["x"],"streak":1}""")
        check("Evaluation", ListSerializer(Evaluation.serializer()), listOf(Evaluation.Centipawns(-35), Evaluation.Mate(3), Evaluation.Finished(whiteScore = 0.5)), """[{"centipawns":{"_0":-35}},{"mate":{"_0":3}},{"finished":{"whiteScore":0.5}}]""")
        check("MoveQuality", ListSerializer(MoveQuality.serializer()), MoveQuality.entries.toList(), """[0,1,2,3,4]""")
        check("MoveReview", MoveReview.serializer(), MoveReview(ply = 3, mover = PieceColor.black, expectedLoss = 0.25, centipawnLoss = 310, quality = MoveQuality.blunder, isBest = false), """{"centipawnLoss":310,"expectedLoss":0.25,"isBest":false,"mover":"b","ply":3,"quality":4}""")
        check("GamePhase", ListSerializer(GamePhase.serializer()), GamePhase.entries.toList(), """["opening","middlegame","endgame"]""")
        check("CoachResult", ListSerializer(CoachResult.serializer()), CoachResult.entries.toList(), """["win","draw","loss"]""")
        check("WeaknessKind", ListSerializer(WeaknessKind.serializer()), WeaknessKind.entries.toList(), """["hangingPieces","missedTactics","kingSafety","conversion","opening","middlegame","endgame","pawnEndings","hastyErrors","openingTime"]""")
        check("MoveReference", MoveReference.serializer(), MoveReference(gameID = "g3", ply = 40), """{"gameID":"g3","ply":40}""")
        check("PlanActivity", ListSerializer(PlanActivity.serializer()), listOf(PlanActivity.Mistakes(count = 4), PlanActivity.Lesson(id = "fork"), PlanActivity.Puzzles(theme = PuzzleTheme.mateIn2, count = 6), PlanActivity.Puzzles(theme = null, count = 7)), """[{"mistakes":{"count":4}},{"lesson":{"id":"fork"}},{"puzzles":{"count":6,"theme":"mateIn2"}},{"puzzles":{"count":7}}]""")
        check("PlanStep", ListSerializer(PlanStep.serializer()), listOf(PlanStep(id = "mistakes", activity = PlanActivity.Mistakes(count = 2), minutes = 2, reason = WeaknessKind.hangingPieces), PlanStep(id = "puzzles-all", activity = PlanActivity.Puzzles(theme = null, count = 7), minutes = 7, reason = null)), """[{"activity":{"mistakes":{"count":2}},"id":"mistakes","minutes":2,"reason":"hangingPieces"},{"activity":{"puzzles":{"count":7}},"id":"puzzles-all","minutes":7}]""")
        check("TrainingPlan", TrainingPlan.serializer(), TrainingPlan(report = CoachReport(games = emptyList()), progress = TrainingProgress(), day = 3, reviewableErrors = 0), """{"steps":[{"activity":{"lesson":{"id":"pieces"}},"id":"lesson-pieces","minutes":5},{"activity":{"puzzles":{"count":7}},"id":"puzzles-all","minutes":7}]}""")
        check("Mission", Mission.serializer(), Mission(Mission.Kind.solvePuzzles, 3), """{"kind":"solvePuzzles","target":3}""")
        check("MissionKind", ListSerializer(Mission.Kind.serializer()), Mission.Kind.entries.toList(), """["playGame","winGame","solvePuzzles","firstTryPuzzles","completeLesson","analyseGame"]""")
        check("EngagementFresh", EngagementState.serializer(), EngagementState(day = 7), """{"analyses":0,"counters":{},"day":7,"perfectDays":[],"tournaments":[],"unlocked":{}}""")
        check("Engagement", EngagementState.serializer(), engagement(), """{"analyses":1,"counters":{"analyseGame":1,"firstTryPuzzles":2,"playGame":1,"solvePuzzles":2,"winGame":1},"day":361,"perfectDays":[361],"tournaments":["abc"],"unlocked":{"first-game":361,"first-win":361}}""")
    }

    @Test
    fun valueSemanticsOfMutableObjects() {
        // `Game`, `ChessClock` et `TrainingRun` sont mutables : `copy()` doit donner une copie indépendante.
        val game = Game()
        game.play(san = "e4")
        val snapshot = game.copy()
        val movesBefore = game.moves
        game.play(san = "e5")
        game.resign(PieceColor.white)
        assertEquals(1, snapshot.moves.size)
        assertEquals(1, movesBefore.size)
        assertEquals(null, snapshot.outcome)
        assertEquals(1, snapshot.repetitionCount)
        snapshot.undo()
        assertEquals(2, game.moves.size)
        assertEquals(1, game.repetitionCount)

        val clock = clock()
        clock.start(PieceColor.white, at = 0.0)
        val frozen = clock.copy()
        clock.press(at = 30.0)
        assertEquals(PieceColor.white, frozen.activeColor)
        assertEquals(170.0, frozen.remaining(PieceColor.white, at = 10.0), 0.0)
        assertEquals(152.0, clock.remaining(PieceColor.white, at = 99.0), 0.0)

        val run = TrainingRun(line = TrainingLine(fen = "8/6k1/R7/1R6/8/8/8/6K1 w - - 0 1", moves = listOf("b5b7", "g7g8", "a6a8"), endsInMate = true))
        val before = run.copy()
        run.play(Move(uci = "b5b7")!!)
        assertEquals(0, before.solvedMoveCount)
        assertEquals(1, run.solvedMoveCount)

        // Une position n'est jamais modifiée par `applying`.
        val start = Position.start
        start.applying(Move(uci = "e2e4")!!)
        assertEquals(Position.startFEN, start.fen)
    }

    @Test
    fun bundledPuzzlesAreLoadedFromTheSharedResource() {
        // Le test porté du Swift passerait aussi sur une liste vide : vérifier que la ressource est bien lue.
        assertEquals(160, PuzzleLibrary.bundled.size)
    }

    /**
     * Numéros de jour produits par `EngagementStore.dayNumber` de l'application iOS (calendrier grégorien,
     * fuseau indiqué) : « fuseau|millisecondes depuis 1970|numéro attendu ».
     */
    @Test
    fun dayNumberMatchesTheIOSApp() {
        val expected = listOf(
            "Europe/Paris|1767220200000|-1",
            "Europe/Paris|1767223800000|0",
            "Europe/Paris|1767225600000|0",
            "Europe/Paris|1767268800000|0",
            "Europe/Paris|1774740600000|87",
            "Europe/Paris|1774744200000|87",
            "Europe/Paris|1774747800000|87",
            "Europe/Paris|1774823400000|88",
            "Europe/Paris|1792881000000|297",
            "Europe/Paris|1792888200000|297",
            "Europe/Paris|1792971000000|298",
            "Europe/Paris|1798452000000|361",
            "Europe/Paris|1798779600000|365",
            "Europe/Paris|1835481599000|790",
            "Europe/Paris|1835521200000|790",
            "Europe/Paris|1709208000000|-672",
            "Europe/Paris|1941764400000|2020",
            "UTC|1767220200000|-1",
            "UTC|1767223800000|-1",
            "UTC|1767225600000|0",
            "UTC|1767268800000|0",
            "UTC|1774740600000|86",
            "UTC|1774744200000|87",
            "UTC|1774747800000|87",
            "UTC|1774823400000|87",
            "UTC|1792881000000|296",
            "UTC|1792888200000|297",
            "UTC|1792971000000|297",
            "UTC|1798452000000|361",
            "UTC|1798779600000|365",
            "UTC|1835481599000|789",
            "UTC|1835521200000|790",
            "UTC|1709208000000|-672",
            "UTC|1941764400000|2020",
            "America/Los_Angeles|1767220200000|-1",
            "America/Los_Angeles|1767223800000|-1",
            "America/Los_Angeles|1767225600000|-1",
            "America/Los_Angeles|1767268800000|0",
            "America/Los_Angeles|1774740600000|86",
            "America/Los_Angeles|1774744200000|86",
            "America/Los_Angeles|1774747800000|86",
            "America/Los_Angeles|1774823400000|87",
            "America/Los_Angeles|1792881000000|296",
            "America/Los_Angeles|1792888200000|296",
            "America/Los_Angeles|1792971000000|297",
            "America/Los_Angeles|1798452000000|361",
            "America/Los_Angeles|1798779600000|364",
            "America/Los_Angeles|1835481599000|789",
            "America/Los_Angeles|1835521200000|790",
            "America/Los_Angeles|1709208000000|-672",
            "America/Los_Angeles|1941764400000|2019",
            "Pacific/Auckland|1767220200000|0",
            "Pacific/Auckland|1767223800000|0",
            "Pacific/Auckland|1767225600000|0",
            "Pacific/Auckland|1767268800000|1",
            "Pacific/Auckland|1774740600000|87",
            "Pacific/Auckland|1774744200000|87",
            "Pacific/Auckland|1774747800000|87",
            "Pacific/Auckland|1774823400000|88",
            "Pacific/Auckland|1792881000000|297",
            "Pacific/Auckland|1792888200000|297",
            "Pacific/Auckland|1792971000000|298",
            "Pacific/Auckland|1798452000000|361",
            "Pacific/Auckland|1798779600000|365",
            "Pacific/Auckland|1835481599000|790",
            "Pacific/Auckland|1835521200000|791",
            "Pacific/Auckland|1709208000000|-671",
            "Pacific/Auckland|1941764400000|2020",
            "Asia/Kolkata|1767220200000|0",
            "Asia/Kolkata|1767223800000|0",
            "Asia/Kolkata|1767225600000|0",
            "Asia/Kolkata|1767268800000|0",
            "Asia/Kolkata|1774740600000|87",
            "Asia/Kolkata|1774744200000|87",
            "Asia/Kolkata|1774747800000|87",
            "Asia/Kolkata|1774823400000|88",
            "Asia/Kolkata|1792881000000|297",
            "Asia/Kolkata|1792888200000|297",
            "Asia/Kolkata|1792971000000|298",
            "Asia/Kolkata|1798452000000|361",
            "Asia/Kolkata|1798779600000|365",
            "Asia/Kolkata|1835481599000|790",
            "Asia/Kolkata|1835521200000|790",
            "Asia/Kolkata|1709208000000|-672",
            "Asia/Kolkata|1941764400000|2020",
            "America/Sao_Paulo|1767220200000|-1",
            "America/Sao_Paulo|1767223800000|-1",
            "America/Sao_Paulo|1767225600000|-1",
            "America/Sao_Paulo|1767268800000|0",
            "America/Sao_Paulo|1774740600000|86",
            "America/Sao_Paulo|1774744200000|86",
            "America/Sao_Paulo|1774747800000|86",
            "America/Sao_Paulo|1774823400000|87",
            "America/Sao_Paulo|1792881000000|296",
            "America/Sao_Paulo|1792888200000|296",
            "America/Sao_Paulo|1792971000000|297",
            "America/Sao_Paulo|1798452000000|361",
            "America/Sao_Paulo|1798779600000|365",
            "America/Sao_Paulo|1835481599000|789",
            "America/Sao_Paulo|1835521200000|790",
            "America/Sao_Paulo|1709208000000|-672",
            "America/Sao_Paulo|1941764400000|2020",
            "Pacific/Kiritimati|1767220200000|0",
            "Pacific/Kiritimati|1767223800000|0",
            "Pacific/Kiritimati|1767225600000|0",
            "Pacific/Kiritimati|1767268800000|1",
            "Pacific/Kiritimati|1774740600000|87",
            "Pacific/Kiritimati|1774744200000|87",
            "Pacific/Kiritimati|1774747800000|87",
            "Pacific/Kiritimati|1774823400000|88",
            "Pacific/Kiritimati|1792881000000|297",
            "Pacific/Kiritimati|1792888200000|297",
            "Pacific/Kiritimati|1792971000000|298",
            "Pacific/Kiritimati|1798452000000|362",
            "Pacific/Kiritimati|1798779600000|365",
            "Pacific/Kiritimati|1835481599000|790",
            "Pacific/Kiritimati|1835521200000|791",
            "Pacific/Kiritimati|1709208000000|-671",
            "Pacific/Kiritimati|1941764400000|2020",
        )
        assertEquals(119, expected.size)
        for (line in expected) {
            val (zone, millis, day) = line.split("|")
            assertEquals(line, day.toInt(), DailyMissions.dayNumber(epochMillis = millis.toLong(), zone = ZoneId.of(zone)))
        }
    }
}
