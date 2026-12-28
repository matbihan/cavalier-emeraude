import Foundation

/// Moment de la partie où un coup est joué.
public enum GamePhase: String, Codable, Sendable, CaseIterable, Hashable {
    case opening, middlegame, endgame

    /// Dix premiers coups : ouverture. Finale dès que chaque camp a au plus 13 points de pièces
    /// (pions et roi non comptés), soit au plus une dame et une pièce mineure. Sinon : milieu de partie.
    public init(position: Position, ply: Int) {
        if Self.pieceMaterial(position, .white) <= 13, Self.pieceMaterial(position, .black) <= 13, ply >= 12 {
            self = .endgame
        } else {
            self = ply < 20 ? .opening : .middlegame
        }
    }

    static func pieceMaterial(_ position: Position, _ color: PieceColor) -> Int {
        position.pieces(of: color).reduce(0) { $0 + ($1.piece.kind == .pawn ? 0 : $1.piece.kind.value) }
    }
}

/// Un coup du joueur, avec ce que l'analyse du moteur permet d'en dire.
public struct CoachMove: Hashable, Sendable {
    /// Rang du coup dans la partie (0 = premier demi-coup).
    public var ply: Int
    public var phase: GamePhase
    /// Finale où il ne reste que les rois et des pions.
    public var isPawnEnding: Bool
    /// Espérance de gain perdue par le coup (≥ 0), d'après les évaluations du moteur.
    public var expectedLoss: Double
    public var quality: MoveQuality
    /// Temps de réflexion en secondes, s'il a été mesuré.
    public var seconds: Double?
    /// Erreur après laquelle le premier choix du moteur prend aussitôt une pièce mal défendue.
    public var hungPiece: Bool
    /// Erreur alors que le premier choix du moteur prenait une pièce mal défendue.
    public var missedCapture: Bool
    /// Le moteur annonçait un mat forcé avant le coup, et plus après.
    public var missedMate: Bool
    /// Erreur suivie d'un échec immédiat (premier choix du moteur) sur le roi resté au centre, non roqué.
    public var exposedKing: Bool
    /// Premier choix du moteur dans la position (UCI), s'il diffère du coup joué.
    public var betterMove: String?

    public var isError: Bool { quality >= .mistake }
}

public enum CoachResult: String, Codable, Sendable, Hashable {
    case win, draw, loss
}

/// Une partie vue par le coach : uniquement des faits mesurés sur la partie et sur l'analyse du moteur.
public struct CoachGame: Hashable, Sendable, Identifiable {
    /// Seuil d'espérance de gain à partir duquel une position est dite gagnante (environ +3,8 pions).
    public static let winningExpectation = 0.9
    /// Coup avant lequel le roque est attendu.
    public static let castlingDeadline = 12

    public var id: String
    public var player: PieceColor
    public var result: CoachResult
    /// Coups du joueur, dans l'ordre.
    public var moves: [CoachMove]
    /// Numéro du coup où le joueur a roqué ; `nil` s'il n'a pas roqué.
    public var castledAtMove: Int?
    /// Nombre de coups joués par le joueur.
    public var moveCount: Int { moves.count }
    /// Le joueur a eu, à son tour de jouer, une position gagnante selon le moteur.
    public var hadWinningPosition: Bool
    /// Temps initial de la pendule en secondes, s'il y en avait une.
    public var initialSeconds: Double?

    public init(
        id: String, player: PieceColor, result: CoachResult, moves: [CoachMove],
        castledAtMove: Int?, hadWinningPosition: Bool, initialSeconds: Double?
    ) {
        self.id = id
        self.player = player
        self.result = result
        self.moves = moves
        self.castledAtMove = castledAtMove
        self.hadWinningPosition = hadWinningPosition
        self.initialSeconds = initialSeconds
    }

    /// Construit la fiche d'une partie à partir de ses coups et de l'analyse du moteur.
    /// - Parameters:
    ///   - evaluations: une évaluation par position, de la position initiale à la position finale.
    ///   - bestMoves: premier choix du moteur (UCI) pour chaque position ; `nil` s'il est inconnu.
    ///   - moveTimes: temps de réflexion par demi-coup, en secondes, si la partie a été chronométrée
    ///     coup par coup. Ignoré s'il ne couvre pas tous les coups.
    public init(
        id: String, game: Game, player: PieceColor, result: CoachResult,
        evaluations: [Evaluation], bestMoves: [String?], moveTimes: [Double]? = nil, initialSeconds: Double? = nil
    ) {
        let played = game.moves
        let times = moveTimes.flatMap { $0.count == played.count ? $0 : nil }
        let review = GameReview(
            evaluations: evaluations, firstMover: game.initialPosition.sideToMove,
            playedBest: played.enumerated().map { $0.offset < bestMoves.count && bestMoves[$0.offset] == $0.element.move.uci }
        )
        var moves: [CoachMove] = []
        var castledAt: Int?
        var hadWinning = false

        for item in review.moves where item.mover == player && item.ply < played.count {
            let ply = item.ply
            let before = game.position(atPly: ply)
            let after = played[ply].positionAfter
            let moveNumber = ply / 2 + 1
            if played[ply].isCastling, castledAt == nil { castledAt = moveNumber }
            if evaluations[ply].expectedScore(for: player) >= Self.winningExpectation { hadWinning = true }

            let best = ply < bestMoves.count ? bestMoves[ply] : nil
            let reply = ply + 1 < bestMoves.count ? bestMoves[ply + 1].flatMap(Move.init(uci:)) : nil
            let isError = item.quality >= .mistake
            var move = CoachMove(
                ply: ply, phase: GamePhase(position: before, ply: ply),
                isPawnEnding: GamePhase.pieceMaterial(before, .white) == 0 && GamePhase.pieceMaterial(before, .black) == 0,
                expectedLoss: item.expectedLoss, quality: item.quality, seconds: times?[ply],
                hungPiece: false, missedCapture: false, missedMate: false, exposedKing: false,
                betterMove: item.isBest ? nil : best
            )
            if isError {
                if let reply { move.hungPiece = Self.winsPiece(reply, in: after) }
                if let best = best.flatMap(Move.init(uci:)), !item.isBest {
                    move.missedCapture = Self.winsPiece(best, in: before)
                }
                if case .mate(let n) = evaluations[ply], (n > 0) == (player == .white) {
                    if case .mate(let m) = evaluations[ply + 1], (m > 0) == (player == .white) {} else if case .finished = evaluations[ply + 1] {} else {
                        move.missedMate = true
                    }
                }
                if castledAt == nil, moveNumber >= 8, let reply, Self.isKingInCenter(after, player),
                   after.isLegal(reply), after.applying(reply).isCheck {
                    move.exposedKing = true
                }
            }
            moves.append(move)
        }
        self.init(
            id: id, player: player, result: result, moves: moves, castledAtMove: castledAt,
            hadWinningPosition: hadWinning, initialSeconds: initialSeconds
        )
    }

    /// Le coup prend une pièce (pas un pion) qui n'est pas défendue, ou qui vaut plus que la pièce qui la prend.
    static func winsPiece(_ move: Move, in position: Position) -> Bool {
        guard position.isLegal(move), let captured = position.capturedPiece(by: move), captured.kind != .pawn,
              let target = position.captureSquare(of: move),
              let capturer = position.pieces(of: position.sideToMove).first(where: { $0.square == move.from })?.piece
        else { return false }
        if captured.kind.value > capturer.kind.value { return true }
        // Défenseurs de la case une fois la prise jouée (les pièces en batterie sont alors comptées).
        let after = position.applying(move)
        return after.attackers(of: target, by: captured.color).isEmpty
    }

    /// Roi sur sa rangée de départ, entre les colonnes c et f.
    static func isKingInCenter(_ position: Position, _ color: PieceColor) -> Bool {
        let king = position.kingSquare(of: color)
        return king.rank == (color == .white ? 0 : 7) && (2...5).contains(king.file)
    }
}
