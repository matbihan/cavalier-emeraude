import Testing
@testable import ChessCore

@Suite struct TrainingLineTests {
    @Test func acceptsExpectedMovesAndPlaysReplies() throws {
        var run = try TrainingRun(line: TrainingLine(fen: "8/6k1/R7/1R6/8/8/8/6K1 w - - 0 1", moves: ["b5b7", "g7g8", "a6a8"], endsInMate: true))
        #expect(run.solver == .white)
        #expect(run.play(Move(uci: "b5b8")!) == .wrong)
        #expect(run.play(Move(uci: "b5b7")!) == .correct(reply: Move(uci: "g7g8"), solved: false))
        #expect(run.solvedMoveCount == 1)
        #expect(run.play(Move(uci: "a6a8")!) == .correct(reply: nil, solved: true))
        #expect(run.isSolved && run.position.isCheckmate)
    }

    @Test func acceptsAnyMateOnTheLastMoveOnly() throws {
        var run = try TrainingRun(line: TrainingLine(fen: "7k/4Q3/6K1/8/8/8/8/8 w - - 0 1", moves: ["e7e8"], endsInMate: true))
        // Dame en f7 fait pat : refusé.
        #expect(run.play(Move(uci: "e7f7")!) == .wrong)
        // Un autre mat que celui de la solution est accepté.
        #expect(run.play(Move(uci: "e7g7")!) == .correct(reply: nil, solved: true))
    }

    @Test func acceptsAlternativesOnSingleMoveLines() throws {
        var run = try TrainingRun(line: TrainingLine(fen: Position.startFEN, moves: ["e2e4"], alternatives: ["d2d4"]))
        #expect(run.play(Move(uci: "g1f3")!) == .wrong)
        #expect(run.play(Move(uci: "d2d4")!) == .correct(reply: nil, solved: true))
    }

    @Test func rejectsBrokenLines() {
        #expect(throws: TrainingLineError.invalidFEN) { try TrainingLine(fen: "nope", moves: ["e2e4"]).validate() }
        #expect(throws: TrainingLineError.illegalMove(index: 0, uci: "e2e5")) { try TrainingLine(fen: Position.startFEN, moves: ["e2e5"]).validate() }
        #expect(throws: TrainingLineError.endsWithReply) { try TrainingLine(fen: Position.startFEN, moves: ["e2e4", "e7e5"]).validate() }
        #expect(throws: TrainingLineError.doesNotEndInMate) { try TrainingLine(fen: Position.startFEN, moves: ["e2e4"], endsInMate: true).validate() }
    }
}

@Suite struct LessonCatalogTests {
    @Test func lessonIdentifiersAreUnique() {
        #expect(Set(LessonCatalog.all.map(\.id)).count == LessonCatalog.all.count)
        #expect(LessonCatalog.all.count == 11)
    }

    @Test(arguments: LessonCatalog.all)
    func everyStepIsPlayable(lesson: Lesson) throws {
        #expect(lesson.exerciseCount >= 1)
        for step in lesson.steps {
            let position = try Position(fen: step.fen)
            for mark in step.marks { #expect(Square(mark) != nil, "case invalide \(mark)") }
            if let arrow = step.arrow { #expect(Move(uci: arrow) != nil) }
            if let exercise = step.exercise {
                try exercise.validate()
                #expect(exercise.fen == step.fen)
            } else {
                // Une position d'explication doit être légale : le camp qui vient de jouer n'est pas en échec.
                let king = position.kingSquare(of: position.sideToMove.opposite)
                #expect(!position.isAttacked(king, by: position.sideToMove), "position illégale : \(step.fen)")
            }
        }
    }

    @Test func stalemateExampleIsAStalemate() throws {
        #expect(try Position(fen: "7k/5Q2/6K1/8/8/8/8/8 b - - 0 1").isStalemate)
        #expect(try Position(fen: "3R2k1/5ppp/8/8/8/8/8/6K1 b - - 0 1").isCheckmate)
    }
}

@Suite struct PuzzleLibraryTests {
    @Test func bundledPuzzlesAreValid() throws {
        let puzzles = PuzzleLibrary.bundled
        #expect(Set(puzzles.map(\.id)).count == puzzles.count)
        #expect(Set(puzzles.map(\.fen)).count == puzzles.count)
        for puzzle in puzzles { try puzzle.validate() }
        #expect(puzzles.map(\.level) == puzzles.map(\.level).sorted())
    }

    @Test func mateThemeRequiresTheAnnouncedLength() {
        let puzzle = Puzzle(id: "x", fen: "6k1/5ppp/8/8/8/8/8/3R2K1 w - - 0 1", moves: ["d1d8"], theme: .mateIn2, level: 1)
        #expect(throws: Puzzle.ValidationError.wrongMateLength) { try puzzle.validate() }
    }
}

@Suite struct GameReviewTests {
    @Test func expectedScoreIsSymmetric() {
        #expect(Evaluation.centipawns(0).whiteExpectedScore == 0.5)
        #expect(abs(Evaluation.centipawns(400).whiteExpectedScore - 10.0 / 11.0) < 1e-9)
        #expect(abs(Evaluation.centipawns(150).whiteExpectedScore + Evaluation.centipawns(-150).whiteExpectedScore - 1) < 1e-9)
        #expect(Evaluation.mate(3).whiteExpectedScore > 0.99997)
        #expect(Evaluation.finished(whiteScore: 0.5).expectedScore(for: .black) == 0.5)
        #expect(Evaluation.finished(whiteScore: 0).centipawns(limit: 1000) == -1000)
    }

    @Test func qualityThresholds() {
        #expect(MoveQuality(expectedLoss: 0) == .excellent)
        #expect(MoveQuality(expectedLoss: 0.03) == .good)
        #expect(MoveQuality(expectedLoss: 0.07) == .inaccuracy)
        #expect(MoveQuality(expectedLoss: 0.15) == .mistake)
        #expect(MoveQuality(expectedLoss: 0.4) == .blunder)
    }

    @Test func reviewAttributesLossesToTheMover() {
        // Blancs : coup neutre. Noirs : gaffe de 300. Blancs : rendent 300. Noirs : premier choix du moteur.
        let evaluations: [Evaluation] = [.centipawns(20), .centipawns(20), .centipawns(320), .centipawns(20), .centipawns(60)]
        let review = GameReview(evaluations: evaluations, firstMover: .white, playedBest: [false, false, false, true])
        #expect(review.moves.map(\.mover) == [.white, .black, .white, .black])
        #expect(review.moves.map(\.centipawnLoss) == [0, 300, 300, 0])
        #expect(review.moves[1].quality == .blunder)
        #expect(review.moves[3].quality == .excellent && review.moves[3].isBest)
        #expect(review.summary(for: .white).averageCentipawnLoss == 150)
        #expect(review.summary(for: .black).count(.blunder) == 1)
        #expect(review.keyMoments().map(\.ply) == [1, 2])
    }

    @Test func aMoveThatImprovesTheEvaluationCostsNothing() {
        let review = GameReview(evaluations: [.centipawns(0), .centipawns(80)], firstMover: .white, playedBest: [false])
        #expect(review.moves[0].expectedLoss == 0 && review.moves[0].centipawnLoss == 0)
    }

    @Test func emptyGameHasNoSummary() {
        let review = GameReview(evaluations: [.centipawns(0)], firstMover: .white, playedBest: [])
        #expect(review.moves.isEmpty)
        #expect(review.summary(for: .white).averageCentipawnLoss == nil)
    }
}

@Suite struct OpeningBookTests {
    @Test func everyLineIsLegalAndUnique() throws {
        var seen: Set<[String]> = []
        for entry in OpeningBook.entries {
            #expect(seen.insert(entry.moves).inserted, "doublon : \(entry.moves)")
            var game = Game()
            for san in entry.moves {
                let played = try game.play(san: san)
                #expect(played.san == san, "\(entry.name) : \(san) s'écrit \(played.san)")
            }
        }
    }

    @Test func longestKnownPrefixWins() {
        #expect(OpeningBook.name(forSAN: ["e4", "e5", "Nf3", "Nc6", "Bb5", "a6", "Ba4"]) == "Espagnole, défense Morphy")
        #expect(OpeningBook.name(forSAN: ["e4", "c5", "Nf3", "Nc6"]) == "Défense sicilienne")
        #expect(OpeningBook.name(forSAN: ["e4", "e5", "Qh5", "Nc6", "Bc4", "Nf6", "Qxf7#"]) == "Partie ouverte")
        #expect(OpeningBook.name(forSAN: ["a3"]) == nil)
        #expect(OpeningBook.name(forSAN: []) == nil)
    }
}

@Suite struct TrainingProgressTests {
    private func puzzle(_ id: String, level: Int, theme: PuzzleTheme = .mateIn1) -> Puzzle {
        Puzzle(id: id, fen: "6k1/5ppp/8/8/8/8/8/3R2K1 w - - 0 1", moves: ["d1d8"], theme: theme, level: level)
    }

    @Test func levelRisesAfterThreeCleanSolvesAndFallsAfterTwoFailures() {
        var progress = TrainingProgress()
        for index in 0..<3 { progress.record(puzzle("a\(index)", level: 1), result: .firstTry) }
        #expect(progress.level == 2 && progress.streak == 0)
        progress.record(puzzle("b", level: 2), result: .withHelp)
        #expect(progress.level == 2 && progress.solved.contains("b") && !progress.solvedFirstTry.contains("b"))
        progress.record(puzzle("c", level: 2), result: .revealed)
        #expect(progress.level == 1 && !progress.solved.contains("c"))
        progress.record(puzzle("d", level: 1), result: .revealed)
        progress.record(puzzle("e", level: 1), result: .revealed)
        #expect(progress.level == 1)
    }

    @Test func levelIsCappedAtFive() {
        var progress = TrainingProgress()
        for index in 0..<30 { progress.record(puzzle("a\(index)", level: 1), result: .firstTry) }
        #expect(progress.level == 5)
    }

    @Test func nextPuzzlePrefersUnsolvedAtTheClosestLevel() {
        let puzzles = [puzzle("p1", level: 1), puzzle("p2", level: 3), puzzle("p3", level: 3, theme: .mateIn2), puzzle("p4", level: 5)]
        var progress = TrainingProgress()
        progress.level = 3
        #expect(progress.nextPuzzle(in: puzzles)?.id == "p2")
        #expect(progress.nextPuzzle(in: puzzles, theme: .mateIn2)?.id == "p3")
        #expect(progress.nextPuzzle(in: puzzles, after: "p2")?.id == "p3")
        progress.solved = ["p2", "p3"]
        #expect(progress.nextPuzzle(in: puzzles)?.id == "p1")
        progress.solved = ["p1", "p2", "p3", "p4"]
        #expect(progress.nextPuzzle(in: puzzles, after: "p2")?.id == "p3")
        #expect(progress.nextPuzzle(in: [], theme: nil) == nil)
    }
}
