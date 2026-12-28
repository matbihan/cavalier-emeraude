import Testing
@testable import ChessCore

private func perft(_ position: Position, depth: Int) -> Int {
    if depth == 0 { return 1 }
    let moves = position.legalMoves()
    if depth == 1 { return moves.count }
    return moves.reduce(0) { $0 + perft(position.applying($1), depth: depth - 1) }
}

private func game(_ sans: String, from fen: String = Position.startFEN) throws -> Game {
    var game = Game(position: try Position(fen: fen))
    for san in sans.split(separator: " ") { try game.play(san: String(san)) }
    return game
}

/// Positions de référence du Chess Programming Wiki (« Perft Results »).
@Suite struct PerftTests {
    @Test(arguments: [
        (Position.startFEN, [20, 400, 8902, 197_281]),
        ("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1", [48, 2039, 97862]),
        ("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1", [14, 191, 2812, 43238]),
        ("r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1", [6, 264, 9467]),
        ("rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8", [44, 1486, 62379]),
        ("r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - - 0 10", [46, 2079, 89890]),
    ])
    func referencePositions(fen: String, expected: [Int]) throws {
        let position = try Position(fen: fen)
        for (i, count) in expected.enumerated() {
            #expect(perft(position, depth: i + 1) == count, "profondeur \(i + 1)")
        }
    }
}

@Suite struct FENTests {
    @Test func roundTrip() throws {
        let fens = [
            Position.startFEN,
            "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1",
            "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 b - - 12 34",
        ]
        for fen in fens { #expect(try Position(fen: fen).fen == fen) }
    }

    @Test(arguments: [
        "", "8/8/8/8/8/8/8/8 w - - 0 1", "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBN w KQkq - 0 1",
        "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR x KQkq - 0 1", "k6K/8/8/8/8/8/8/P7 w - - 0 1",
        "k7/8/8/8/8/8/8/K6r b - - 0 1",
    ])
    func rejectsInvalid(fen: String) {
        #expect(throws: FENError.self) { try Position(fen: fen) }
    }

    @Test func enPassantSquareAfterDoublePush() throws {
        let g = try game("e4")
        #expect(g.position.fen == "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1")
    }
}

@Suite struct SpecialMoveTests {
    @Test func castlingBothSides() throws {
        var g = Game(position: try Position(fen: "r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1"))
        let ks = try g.play(san: "O-O")
        #expect(ks.isCastling)
        #expect(g.position[Square("f1")!] == Piece(.white, .rook))
        #expect(g.position[Square("g1")!] == Piece(.white, .king))
        try g.play(san: "O-O-O")
        #expect(g.position[Square("d8")!] == Piece(.black, .rook))
        #expect(g.position[Square("c8")!] == Piece(.black, .king))
        #expect(g.position.castling.isEmpty)
    }

    @Test func castlingForbiddenThroughOrOutOfCheck() throws {
        // La tour noire en f8 contrôle f1 : petit roque interdit, grand roque permis.
        let through = try Position(fen: "4kr2/8/8/8/8/8/8/R3K2R w KQ - 0 1")
        #expect(through.move(fromSAN: "O-O") == nil)
        #expect(through.move(fromSAN: "O-O-O") != nil)
        // Roi en échec : aucun roque.
        let inCheck = try Position(fen: "4k3/8/8/8/8/8/4r3/R3K2R w KQ - 0 1")
        #expect(inCheck.move(fromSAN: "O-O") == nil)
        #expect(inCheck.move(fromSAN: "O-O-O") == nil)
        // La case b1 attaquée n'empêche pas le grand roque.
        let b1 = try Position(fen: "1r2k3/8/8/8/8/8/8/R3K3 w Q - 0 1")
        #expect(b1.move(fromSAN: "O-O-O") != nil)
    }

    @Test func castlingRightsLostWhenRookCaptured() throws {
        let g = try game("Bxh1", from: "4k3/8/8/8/8/8/6b1/R3K2R b KQ - 0 1")
        #expect(g.position.castling == .whiteQueenside)
    }

    @Test func enPassantCapture() throws {
        var g = try game("e4 a6 e5 d5")
        let played = try g.play(san: "exd6")
        #expect(played.captured == Piece(.black, .pawn))
        #expect(played.captureSquare == Square("d5"))
        #expect(g.position[Square("d5")!] == nil)
        #expect(g.position[Square("d6")!] == Piece(.white, .pawn))
    }

    @Test func enPassantOnlyImmediately() throws {
        let g = try game("e4 a6 e5 d5 h3 h6")
        #expect(g.position.move(fromSAN: "exd6") == nil)
    }

    @Test func enPassantIllegalWhenItExposesKing() throws {
        // Après b4, la prise c4xb3 e.p. ouvrirait la 4e rangée entre la tour b… h4 et le roi : interdite.
        let position = try Position(fen: "8/8/8/8/k1p4R/8/1P6/4K3 w - - 0 1").applying(Move(uci: "b2b4")!)
        #expect(position.enPassant == Square("b3"))
        #expect(position.move(fromSAN: "cxb3") == nil)
    }

    @Test func promotionOffersFourPieces() throws {
        let position = try Position(fen: "8/P6k/8/8/8/8/8/K7 w - - 0 1")
        let promotions = position.legalMoves(from: Square("a7")!).compactMap(\.promotion)
        #expect(Set(promotions) == [.queen, .rook, .bishop, .knight])
        var g = Game(position: position)
        let played = try g.play(san: "a8=N")
        #expect(g.position[Square("a8")!] == Piece(.white, .knight))
        #expect(played.san == "a8=N")
    }

    @Test func illegalMoveRejected() throws {
        var g = Game()
        #expect(throws: GameError.self) { try g.play(Move(uci: "e2e5")!) }
        #expect(g.moves.isEmpty)
    }
}

@Suite struct SANTests {
    @Test func disambiguation() throws {
        let files = try Position(fen: "4k3/8/8/8/8/8/1K6/R6R w - - 0 1")
        #expect(files.san(for: Move(uci: "h1d1")!) == "Rhd1")
        let ranks = try Position(fen: "R7/7k/8/8/8/8/8/R3K3 w - - 0 1")
        #expect(ranks.san(for: Move(uci: "a1a4")!) == "R1a4")
        let both = try Position(fen: "1k6/8/8/8/4Q2Q/8/8/K6Q w - - 0 1")
        #expect(both.san(for: Move(uci: "h4e1")!) == "Qh4e1")
    }

    @Test func checkAndMateSuffixes() throws {
        let g = try game("f3 e5 g4 Qh4#")
        #expect(g.moves.last?.san == "Qh4#")
        let check = try game("e4 d5 Bb5+")
        #expect(check.moves.last?.isCheck == true)
    }
}

@Suite struct OutcomeTests {
    @Test func foolsMate() throws {
        let g = try game("f3 e5 g4 Qh4#")
        #expect(g.outcome == .win(.black, .checkmate))
    }

    @Test func stalemate() throws {
        let g = try game("Qc7", from: "k7/8/1K6/8/8/8/8/2Q5 w - - 0 1")
        #expect(g.outcome == .draw(.stalemate))
    }

    @Test(arguments: [
        ("8/8/4k3/8/8/3K4/8/8 w - - 0 1", true),
        ("8/8/4k3/8/8/3KN3/8/8 w - - 0 1", true),
        ("8/8/4k3/8/8/3KB3/8/8 w - - 0 1", true),
        ("8/8/4kb2/8/8/3KB3/8/8 w - - 0 1", true), // fous de même couleur
        ("8/5b2/4k3/8/8/3KB3/8/8 w - - 0 1", false), // fous de couleurs opposées
        ("8/8/4k3/8/8/3KNN2/8/8 w - - 0 1", false),
        ("8/8/4k3/8/8/3KP3/8/8 w - - 0 1", false),
    ])
    func insufficientMaterial(fen: String, expected: Bool) throws {
        #expect(try Position(fen: fen).isInsufficientMaterial == expected)
    }

    @Test func captureLeadingToDeadPosition() throws {
        let g = try game("Kxe5", from: "6k1/8/8/4p3/4K3/8/8/8 w - - 0 1")
        #expect(g.outcome == .draw(.insufficientMaterial))
    }

    @Test func threefoldIsClaimableAndFivefoldIsAutomatic() throws {
        var g = Game()
        let cycle = ["Nf3", "Nf6", "Ng1", "Ng8"]
        for san in cycle { try g.play(san: san) }
        #expect(g.claimableDraw == nil) // 2 occurrences
        for san in cycle { try g.play(san: san) }
        #expect(g.claimableDraw == .threefoldRepetition)
        #expect(g.outcome == nil)
        for san in cycle + cycle { try g.play(san: san) }
        #expect(g.outcome == .draw(.fivefoldRepetition))
    }

    @Test func claimDraw() throws {
        var g = try game("Nf3 Nf6 Ng1 Ng8 Nf3 Nf6 Ng1 Ng8")
        try g.claimDraw()
        #expect(g.outcome == .draw(.threefoldRepetition))
        var fresh = Game()
        #expect(throws: GameError.drawNotClaimable) { try fresh.claimDraw() }
    }

    @Test func repetitionIgnoresPositionsWithDifferentCastlingRights() throws {
        // Même placement, mais les droits de roque changent quand la tour bouge.
        var g = Game(position: try Position(fen: "4k3/8/8/8/8/8/8/R3K3 w Q - 0 1"))
        for san in ["Ra2", "Kd8", "Ra1", "Ke8"] { try g.play(san: san) }
        #expect(g.repetitionCount == 1)
    }

    @Test func fiftyMovesClaimableAnd75Automatic() throws {
        var g = Game(position: try Position(fen: "8/8/4k3/8/8/R2K4/8/8 w - - 99 80"))
        #expect(g.claimableDraw == nil)
        try g.play(san: "Kd4")
        #expect(g.claimableDraw == .fiftyMoves)

        var long = Game(position: try Position(fen: "8/8/4k3/8/8/R2K4/8/8 w - - 149 120"))
        try long.play(san: "Kd4")
        #expect(long.outcome == .draw(.seventyFiveMoves))
    }

    @Test func checkmateTakesPrecedenceOver75Moves() throws {
        var g = Game(position: try Position(fen: "k7/8/1K6/8/8/8/8/7R w - - 149 120"))
        try g.play(san: "Rh8#")
        #expect(g.outcome == .win(.white, .checkmate))
    }

    @Test func flagFall() throws {
        var normal = Game()
        normal.flagFall(.white)
        #expect(normal.outcome == .win(.black, .timeout))

        var bareKing = Game(position: try Position(fen: "8/8/4k3/8/8/3K4/8/Q7 w - - 0 1"))
        bareKing.flagFall(.white) // les Noirs n'ont que leur roi
        #expect(bareKing.outcome == .draw(.timeoutVersusInsufficientMaterial))
    }

    @Test func undoRestoresEverything() throws {
        var g = try game("f3 e5 g4 Qh4#")
        g.undo()
        #expect(g.outcome == nil)
        #expect(g.moves.count == 3)
        #expect(g.repetitionCount == 1)
        try g.play(san: "d5")
        #expect(g.outcome == nil)
    }

    @Test func capturedPieces() throws {
        let g = try game("e4 d5 exd5 Qxd5 Nc3 Qxg2 Bxg2")
        #expect(g.capturedPieces(of: .black) == [.queen, .pawn])
        #expect(g.capturedPieces(of: .white) == [.pawn, .pawn])
    }
}

@Suite struct PGNTests {
    @Test func exportThenImport() throws {
        let original = try game("e4 e5 Nf3 Nc6 Bb5 a6 Ba4 Nf6 O-O Be7 Re1 b5 Bb3 d6 c3 O-O")
        let pgn = original.pgn(tags: [PGNTag("Event", "Test \"citation\""), PGNTag("White", "A"), PGNTag("Black", "B")])
        #expect(pgn.contains("[Result \"*\"]"))
        #expect(pgn.contains("1. e4 e5 2. Nf3 Nc6 3. Bb5 a6"))
        let (tags, parsed) = try Game.parse(pgn: pgn)
        #expect(tags["Event"] == "Test \"citation\"")
        #expect(parsed.position == original.position)
        #expect(parsed.moves.map(\.san) == original.moves.map(\.san))
    }

    @Test func importWithCommentsVariationsAndNAGs() throws {
        let pgn = """
        [Event "?"]
        [Result "0-1"]

        1. f3 {mauvais} e5 $1 2. g4?? (2. e4 Nf6) 2... Qh4# 0-1
        """
        let (_, g) = try Game.parse(pgn: pgn)
        #expect(g.outcome == .win(.black, .checkmate))
        #expect(g.pgn().contains("[Result \"0-1\"]"))
    }

    @Test func customStartPosition() throws {
        let source = try game("Kb8", from: "k7/8/1K6/8/8/8/8/2Q5 b - - 0 40")
        let pgn = source.pgn()
        #expect(pgn.contains("[SetUp \"1\"]"))
        #expect(pgn.contains("40... Kb8"))
        #expect(try Game.parse(pgn: pgn).game.position == source.position)
    }

    @Test func rejectsIllegalMove() {
        #expect(throws: PGNError.self) { try Game.parse(pgn: "1. e4 e5 2. Ke3 *") }
    }
}
