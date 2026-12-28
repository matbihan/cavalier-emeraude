import Testing
@testable import ChessCore

private func game(_ ucis: [String], from fen: String = Position.startFEN) throws -> Game {
    var game = Game(position: try Position(fen: fen))
    for uci in ucis { try game.play(try #require(Move(uci: uci))) }
    return game
}

private func move(
    ply: Int = 0, phase: GamePhase = .middlegame, pawnEnding: Bool = false, loss: Double = 0, seconds: Double? = nil,
    hung: Bool = false, missedCapture: Bool = false, missedMate: Bool = false, exposed: Bool = false, better: String? = "a2a3"
) -> CoachMove {
    CoachMove(
        ply: ply, phase: phase, isPawnEnding: pawnEnding, expectedLoss: loss, quality: MoveQuality(expectedLoss: loss),
        seconds: seconds, hungPiece: hung, missedCapture: missedCapture, missedMate: missedMate, exposedKing: exposed,
        betterMove: loss > 0 ? better : nil
    )
}

private func coachGame(
    _ id: String, result: CoachResult = .loss, moves: [CoachMove], castledAt: Int? = 6, winning: Bool = false, initial: Double? = nil
) -> CoachGame {
    CoachGame(id: id, player: .white, result: result, moves: moves, castledAtMove: castledAt, hadWinningPosition: winning, initialSeconds: initial)
}

/// Vingt coups sans faute : de quoi atteindre les seuils de taille d'échantillon.
private func quiet(_ count: Int = 20, phase: GamePhase = .middlegame, seconds: Double? = nil) -> [CoachMove] {
    (0..<count).map { move(ply: $0 * 2, phase: phase, seconds: seconds) }
}

@Suite struct CoachGameTests {
    @Test func phaseFollowsMoveNumberAndMaterial() throws {
        #expect(GamePhase(position: .start, ply: 0) == .opening)
        #expect(GamePhase(position: .start, ply: 19) == .opening)
        #expect(GamePhase(position: .start, ply: 20) == .middlegame)
        let rookEnding = try Position(fen: "8/5pk1/6p1/8/8/6P1/r4PK1/1R6 w - - 0 40")
        #expect(GamePhase(position: rookEnding, ply: 78) == .endgame)
        // Dame et fou contre dame et fou : 12 points chacun, c'est une finale.
        let light = try Position(fen: "3bq1k1/5ppp/8/8/8/8/5PPP/3BQ1K1 w - - 0 30")
        #expect(GamePhase(position: light, ply: 58) == .endgame)
        // Dame et tour : 14 points, encore un milieu de partie.
        let heavy = try Position(fen: "3rq1k1/5ppp/8/8/8/8/5PPP/3RQ1K1 w - - 0 30")
        #expect(GamePhase(position: heavy, ply: 58) == .middlegame)
    }

    @Test func detectsAHungPiece() throws {
        // 1. e4 e5 2. Dh5 Cc6 3. Dxf7+?? : la dame est reprise par le roi.
        let played = try game(["e2e4", "e7e5", "d1h5", "b8c6", "h5f7", "e8f7"])
        let evaluations: [Evaluation] = [20, 20, 20, 0, 0, -900, -900].map { .centipawns($0) }
        let best: [String?] = ["e2e4", "e7e5", "g1f3", "b8c6", "f1c4", "e8f7", nil]
        let sample = CoachGame(id: "g", game: played, player: .white, result: .loss, evaluations: evaluations, bestMoves: best)
        #expect(sample.moves.count == 3)
        let blunder = try #require(sample.moves.last)
        #expect(blunder.ply == 4)
        #expect(blunder.quality == .blunder)
        #expect(blunder.hungPiece)
        #expect(blunder.betterMove == "f1c4")
        #expect(!blunder.missedCapture && !blunder.missedMate)
        #expect(sample.moves[0].betterMove == nil)
        #expect(sample.castledAtMove == nil)
        #expect(!sample.hadWinningPosition)
    }

    @Test func aDefendedPieceOfEqualValueIsNotHung() throws {
        // Échange de cavaliers défendus : la prise par le premier choix du moteur ne gagne rien.
        let played = try game(["e2e4", "e7e5", "g1f3", "b8c6", "b1c3", "g8f6", "f3e5", "c6e5"])
        let evaluations: [Evaluation] = [20, 20, 20, 20, 20, 20, 20, -300, -300].map { .centipawns($0) }
        var best: [String?] = Array(repeating: nil, count: 9)
        best[6] = "d2d4"
        best[7] = "c6e5"
        let sample = CoachGame(id: "g", game: played, player: .white, result: .loss, evaluations: evaluations, bestMoves: best)
        let blunder = try #require(sample.moves.last)
        // Le cavalier e5 n'était pas défendu : c'est bien une pièce en prise.
        #expect(blunder.hungPiece)

        let position = try Position(fen: "r1bqkb1r/pppp1ppp/2n2n2/4p3/4P3/2N2N2/PPPP1PPP/R1BQKB1R w KQkq - 4 4")
        // Cxe5 prend un pion : jamais compté comme un gain de pièce.
        #expect(!CoachGame.winsPiece(try #require(Move(uci: "f3e5")), in: position))
        let exchange = try Position(fen: "r1bqkb1r/pppp1ppp/5n2/4n3/4P3/2N5/PPPP1PPP/R1BQKB1R w KQkq - 0 5")
        // Un cavalier c3 qui prendrait un cavalier défendu : valeur égale, défendu → pas un gain.
        let defended = try Position(fen: "r1bqkb1r/ppp2ppp/3p1n2/4n3/4P3/2N2N2/PPPP1PPP/R1BQKB1R w KQkq - 0 5")
        #expect(!CoachGame.winsPiece(try #require(Move(uci: "f3e5")), in: defended))
        #expect(!CoachGame.winsPiece(try #require(Move(uci: "c3d5")), in: exchange))
    }

    @Test func detectsMissedCaptureAndMissedMate() throws {
        // Les Blancs peuvent prendre la dame en d5 avec le fou et jouent h3.
        let fen = "r1b1kbnr/ppp1pppp/2n5/3q4/8/5B2/PPPP1PPP/RNBQK1NR w KQkq - 0 4"
        let played = try game(["h2h3", "d5e5"], from: fen)
        let sample = CoachGame(
            id: "g", game: played, player: .white, result: .draw,
            evaluations: [.centipawns(600), .centipawns(0), .centipawns(0)], bestMoves: ["f3d5", "d5e5", nil]
        )
        #expect(sample.moves[0].missedCapture)
        #expect(!sample.moves[0].hungPiece)
        #expect(sample.hadWinningPosition)

        // Mat en 1 disponible (Da8), le joueur joue autre chose.
        let mateFEN = "6k1/5ppp/8/8/8/8/5PPP/Q5K1 w - - 0 1"
        let slow = try game(["h2h3", "h7h6"], from: mateFEN)
        let missed = CoachGame(
            id: "m", game: slow, player: .white, result: .win,
            evaluations: [.mate(1), .centipawns(100), .centipawns(100)], bestMoves: ["a1a8", "h7h6", nil]
        )
        #expect(missed.moves[0].missedMate)
        // Mat manqué mais position toujours écrasante : ce n'est pas une erreur au sens du bilan.
        let harmless = CoachGame(
            id: "h", game: slow, player: .white, result: .win,
            evaluations: [.mate(1), .centipawns(900), .centipawns(900)], bestMoves: ["a1a8", "h7h6", nil]
        )
        #expect(!harmless.moves[0].missedMate)
        // Un mat plus long reste un mat : rien n'est manqué.
        let kept = CoachGame(
            id: "k", game: slow, player: .white, result: .win,
            evaluations: [.mate(1), .mate(3), .mate(2)], bestMoves: ["a1a8", "h7h6", nil]
        )
        #expect(!kept.moves[0].missedMate)
    }

    @Test func recordsCastlingAndTimes() throws {
        let ucis = ["e2e4", "e7e5", "g1f3", "b8c6", "f1c4", "f8c5", "e1g1", "g8f6"]
        let played = try game(ucis)
        let evaluations = [Evaluation](repeating: .centipawns(20), count: 9)
        let best = [String?](repeating: nil, count: 9)
        let times: [Double] = [1, 2, 3, 4, 5, 6, 7, 8]
        let sample = CoachGame(id: "g", game: played, player: .white, result: .draw, evaluations: evaluations, bestMoves: best, moveTimes: times, initialSeconds: 180)
        #expect(sample.castledAtMove == 4)
        #expect(sample.moves.map(\.seconds) == [1, 3, 5, 7])
        let black = CoachGame(id: "g", game: played, player: .black, result: .draw, evaluations: evaluations, bestMoves: best, moveTimes: [1, 2])
        #expect(black.castledAtMove == nil)
        // Temps incomplets : ignorés plutôt qu'attribués au mauvais coup.
        #expect(black.moves.allSatisfy { $0.seconds == nil })
    }
}

@Suite struct CoachReportTests {
    @Test func staysSilentBelowThreeGames() {
        let games = (0..<2).map { coachGame("g\($0)", moves: quiet() + [move(ply: 40, loss: 0.4, hung: true), move(ply: 42, loss: 0.4, hung: true)]) }
        let report = CoachReport(games: games)
        #expect(!report.isReliable)
        #expect(report.weaknesses.isEmpty)
        #expect(report.errors.count == 4)
    }

    @Test func reportsHangingPiecesWithExamples() {
        let games = (0..<4).map { index in
            coachGame("g\(index)", moves: quiet() + [move(ply: 40, loss: 0.2 + Double(index) / 10, hung: true)])
        }
        let report = CoachReport(games: games)
        let weakness = report.weaknesses.first { $0.kind == .hangingPieces }
        #expect(weakness?.occurrences == 4)
        #expect(weakness?.sample == 4)
        // Exemples classés du plus coûteux au moins coûteux.
        #expect(weakness?.examples.first == MoveReference(gameID: "g3", ply: 40))
        #expect(report.weaknesses.first?.kind == .hangingPieces)
    }

    @Test func aSingleAccidentIsNotAWeakness() {
        var games = (0..<5).map { coachGame("g\($0)", moves: quiet()) }
        games[0].moves.append(move(ply: 40, loss: 0.5, hung: true, missedCapture: true))
        #expect(CoachReport(games: games).weaknesses.isEmpty)
    }

    @Test func reportsKingLeftInTheCentre() {
        let games = [
            coachGame("a", moves: quiet(), castledAt: nil),
            coachGame("b", moves: quiet(), castledAt: 15),
            coachGame("c", moves: quiet(), castledAt: 7),
            // Partie trop courte pour être comptée.
            coachGame("d", moves: quiet(8), castledAt: nil),
        ]
        let weakness = CoachReport(games: games).weaknesses.first { $0.kind == .kingSafety }
        #expect(weakness?.occurrences == 2)
        #expect(weakness?.sample == 3)
    }

    @Test func reportsSpoiledWinningPositions() {
        let games = [
            coachGame("a", result: .loss, moves: quiet(), winning: true),
            coachGame("b", result: .draw, moves: quiet(), winning: true),
            coachGame("c", result: .win, moves: quiet(), winning: true),
            coachGame("d", result: .loss, moves: quiet(), winning: false),
        ]
        let weakness = CoachReport(games: games).weaknesses.first { $0.kind == .conversion }
        #expect(weakness?.occurrences == 2)
        #expect(weakness?.sample == 3)
    }

    @Test func reportsTheWeakestPhaseOnlyWhenClearlyWorse() {
        let endgame = (0..<6).map { move(ply: 80 + $0 * 2, phase: .endgame, loss: $0 < 2 ? 0.3 : 0) }
        let games = (0..<3).map { coachGame("g\($0)", moves: quiet() + endgame) }
        let report = CoachReport(games: games)
        let weakness = report.weaknesses.first { $0.kind == .endgame }
        #expect(weakness?.sample == 18)
        #expect(weakness?.occurrences == 6)
        #expect(abs((weakness?.measure ?? 0) - 0.1) < 1e-9)
        #expect(report.weaknesses.allSatisfy { $0.kind != .middlegame && $0.kind != .opening })

        // Même perte partout : aucune phase ne ressort.
        let flat = (0..<3).map { coachGame("f\($0)", moves: (0..<40).map { move(ply: $0 * 2, phase: $0 < 20 ? .middlegame : .endgame, loss: 0.06) }) }
        #expect(CoachReport(games: flat).weaknesses.allSatisfy { ![.opening, .middlegame, .endgame].contains($0.kind) })
    }

    @Test func reportsPawnEndings() {
        let ending = (0..<4).map { move(ply: 100 + $0 * 2, phase: .endgame, pawnEnding: true, loss: $0 == 0 ? 0.3 : 0) }
        let games = (0..<3).map { coachGame("g\($0)", moves: quiet(30) + ending) }
        let weakness = CoachReport(games: games).weaknesses.first { $0.kind == .pawnEndings }
        #expect(weakness?.occurrences == 3)
        #expect(weakness?.sample == 12)
    }

    @Test func reportsHastyErrorsOnlyFromMeasuredTimes() {
        let timed = (0..<3).map { coachGame("g\($0)", moves: quiet(seconds: 10) + [move(ply: 40, loss: 0.3, seconds: 1.5)]) }
        let weakness = CoachReport(games: timed).weaknesses.first { $0.kind == .hastyErrors }
        #expect(weakness?.occurrences == 3)
        #expect(weakness?.sample == 3)

        let untimed = (0..<3).map { coachGame("g\($0)", moves: quiet() + [move(ply: 40, loss: 0.3)]) }
        #expect(CoachReport(games: untimed).weaknesses.allSatisfy { $0.kind != .hastyErrors && $0.kind != .openingTime })

        let slow = (0..<3).map { coachGame("g\($0)", moves: quiet(seconds: 10) + [move(ply: 40, loss: 0.3, seconds: 20)]) }
        #expect(CoachReport(games: slow).weaknesses.allSatisfy { $0.kind != .hastyErrors })
    }

    @Test func reportsTimeSpentInTheOpening() {
        // 8 s par coup sur 10 coups = 80 s sur 180 s.
        let games = (0..<3).map { coachGame("g\($0)", moves: quiet(seconds: 8), initial: 180) }
        let weakness = CoachReport(games: games).weaknesses.first { $0.kind == .openingTime }
        #expect(weakness?.sample == 3)
        #expect(abs((weakness?.measure ?? 0) - 80.0 / 180) < 1e-9)
        let brisk = (0..<3).map { coachGame("g\($0)", moves: quiet(seconds: 2), initial: 180) }
        #expect(CoachReport(games: brisk).weaknesses.isEmpty)
    }
}

@Suite struct TrainingPlanTests {
    private func report(_ kind: (Int) -> [CoachMove]) -> CoachReport {
        CoachReport(games: (0..<4).map { coachGame("g\($0)", moves: quiet() + kind($0)) })
    }

    @Test func aPersonalPlanTargetsTheMainWeakness() {
        let hanging = report { _ in [move(ply: 40, loss: 0.3, hung: true)] }
        let plan = TrainingPlan(report: hanging, progress: TrainingProgress(), day: 0, reviewableErrors: hanging.errors.count)
        #expect(plan.isPersonalized)
        #expect(plan.steps.map(\.activity) == [.mistakes(count: 4), .lesson(id: "values"), .puzzles(theme: .advantage, count: 3)])
        #expect(plan.steps.allSatisfy { $0.reason == .hangingPieces })
        #expect(TrainingPlan.minutes.contains(plan.totalMinutes))
    }

    @Test func thePlanAdaptsToProgressAndDay() {
        let hanging = report { _ in [move(ply: 40, loss: 0.3, hung: true)] }
        var progress = TrainingProgress()
        progress.completedLessons = ["values"]
        let next = TrainingPlan(report: hanging, progress: progress, day: 1, reviewableErrors: 1)
        #expect(next.steps.map(\.activity) == [.mistakes(count: 1), .lesson(id: "fork"), .puzzles(theme: .mateIn2, count: 6)])
        progress.completedLessons = ["values", "fork", "pin"]
        let done = TrainingPlan(report: hanging, progress: progress, day: 0, reviewableErrors: 0)
        #expect(done.steps.map(\.activity) == [.puzzles(theme: .advantage, count: 12)])
        #expect(done.isPersonalized)
    }

    @Test func withoutDiagnosisThePlanIsGeneral() {
        let empty = CoachReport(games: [])
        let plan = TrainingPlan(report: empty, progress: TrainingProgress(), day: 3, reviewableErrors: 0)
        #expect(!plan.isPersonalized)
        #expect(plan.steps.map(\.activity) == [.lesson(id: "pieces"), .puzzles(theme: nil, count: 7)])
        #expect(TrainingPlan.minutes.contains(plan.totalMinutes))
    }

    @Test func everyPlanLastsTenToFifteenMinutes() {
        let reports = [
            report { _ in [move(ply: 40, loss: 0.3, hung: true)] },
            report { _ in [move(ply: 40, loss: 0.3, missedMate: true)] },
            CoachReport(games: []),
        ]
        var progress = TrainingProgress()
        for round in 0..<3 {
            for report in reports {
                for errors in [0, 1, 2, 9] {
                    let plan = TrainingPlan(report: report, progress: progress, day: round, reviewableErrors: errors)
                    #expect(TrainingPlan.minutes.contains(plan.totalMinutes))
                    #expect(Set(plan.steps.map(\.id)).count == plan.steps.count)
                }
            }
            progress.completedLessons.formUnion(LessonCatalog.all.prefix(round * 6 + 3).map(\.id))
        }
    }

    @Test func everyMappedLessonExists() {
        for kind in WeaknessKind.allCases {
            for id in TrainingPlan.lessons(for: kind) { #expect(LessonCatalog.lesson(id: id) != nil) }
        }
    }
}
