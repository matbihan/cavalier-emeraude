public enum WinReason: String, Codable, Sendable, Hashable {
    case checkmate, resignation, timeout
}

public enum DrawReason: String, Codable, Sendable, Hashable {
    case stalemate
    case insufficientMaterial
    /// Cinq répétitions : nulle automatique (article 9.6.1).
    case fivefoldRepetition
    /// 75 coups sans prise ni coup de pion : nulle automatique (article 9.6.2).
    case seventyFiveMoves
    /// Triple répétition réclamée par un joueur (article 9.2).
    case threefoldRepetition
    /// 50 coups réclamés par un joueur (article 9.3).
    case fiftyMoves
    case agreement
    /// Chute du drapeau alors que l'adversaire ne peut plus mater (article 6.9).
    case timeoutVersusInsufficientMaterial
}

public enum GameOutcome: Codable, Sendable, Hashable {
    case win(PieceColor, WinReason)
    case draw(DrawReason)

    public var winner: PieceColor? {
        if case .win(let color, _) = self { color } else { nil }
    }

    public var pgnResult: String {
        switch self {
        case .win(.white, _): "1-0"
        case .win(.black, _): "0-1"
        case .draw: "1/2-1/2"
        }
    }
}

public enum GameError: Error, Equatable, Sendable {
    case gameOver
    case illegalMove(String)
    case drawNotClaimable
}

/// Un coup joué, avec tout ce dont l'interface a besoin pour l'afficher et l'animer.
public struct PlayedMove: Hashable, Sendable {
    public let move: Move
    public let piece: Piece
    public let captured: Piece?
    public let captureSquare: Square?
    public let san: String
    public let isCastling: Bool
    public let isCheck: Bool
    public let positionAfter: Position
}

/// Une partie : position initiale, coups joués, détection des fins de partie réglementaires.
public struct Game: Sendable {
    public let initialPosition: Position
    public private(set) var moves: [PlayedMove] = []
    public private(set) var outcome: GameOutcome?
    private var repetitions: [String: Int] = [:]

    public init(position: Position = .start) {
        initialPosition = position
        repetitions[position.repetitionKey] = 1
        outcome = automaticOutcome()
    }

    public var position: Position { moves.last?.positionAfter ?? initialPosition }
    public var isOver: Bool { outcome != nil }
    public var sideToMove: PieceColor { position.sideToMove }

    /// Position après `ply` demi-coups (0 = position initiale).
    public func position(atPly ply: Int) -> Position {
        ply <= 0 ? initialPosition : moves[min(ply, moves.count) - 1].positionAfter
    }

    // MARK: - Jouer

    @discardableResult
    public mutating func play(_ move: Move) throws(GameError) -> PlayedMove {
        guard outcome == nil else { throw .gameOver }
        let before = position
        let legal = before.legalMoves()
        guard legal.contains(move), let piece = before[move.from] else { throw .illegalMove(move.uci) }

        let after = before.applying(move)
        let suffix = before.checkSuffix(after: move)
        let played = PlayedMove(
            move: move,
            piece: piece,
            captured: before.capturedPiece(by: move),
            captureSquare: before.captureSquare(of: move),
            san: before.sanBody(for: move, among: legal) + suffix,
            isCastling: before.isCastling(move),
            isCheck: !suffix.isEmpty,
            positionAfter: after
        )
        moves.append(played)
        repetitions[after.repetitionKey, default: 0] += 1
        outcome = automaticOutcome()
        return played
    }

    @discardableResult
    public mutating func play(san: String) throws(GameError) -> PlayedMove {
        guard let move = position.move(fromSAN: san) else { throw .illegalMove(san) }
        return try play(move)
    }

    /// Annule le dernier demi-coup (et toute fin de partie qui en découlait).
    @discardableResult
    public mutating func undo() -> PlayedMove? {
        guard let last = moves.popLast() else { return nil }
        let key = last.positionAfter.repetitionKey
        if let count = repetitions[key] {
            repetitions[key] = count > 1 ? count - 1 : nil
        }
        outcome = nil
        return last
    }

    private func automaticOutcome() -> GameOutcome? {
        let current = position
        if current.legalMoves().isEmpty {
            return current.isCheck ? .win(current.sideToMove.opposite, .checkmate) : .draw(.stalemate)
        }
        if current.isInsufficientMaterial { return .draw(.insufficientMaterial) }
        if repetitionCount >= 5 { return .draw(.fivefoldRepetition) }
        if current.halfmoveClock >= 150 { return .draw(.seventyFiveMoves) }
        return nil
    }

    // MARK: - Nulles sur réclamation et fins hors échiquier

    /// Nombre d'occurrences de la position courante depuis le début de la partie.
    public var repetitionCount: Int { repetitions[position.repetitionKey] ?? 0 }

    /// Motif de nulle que le joueur au trait peut réclamer maintenant, s'il y en a un.
    public var claimableDraw: DrawReason? {
        guard outcome == nil else { return nil }
        if repetitionCount >= 3 { return .threefoldRepetition }
        if position.halfmoveClock >= 100 { return .fiftyMoves }
        return nil
    }

    public mutating func claimDraw() throws(GameError) {
        guard let reason = claimableDraw else { throw .drawNotClaimable }
        outcome = .draw(reason)
    }

    public mutating func resign(_ color: PieceColor) {
        guard outcome == nil else { return }
        outcome = .win(color.opposite, .resignation)
    }

    public mutating func agreeToDraw() {
        guard outcome == nil else { return }
        outcome = .draw(.agreement)
    }

    /// Chute du drapeau de `color`. La partie est perdue, sauf si l'adversaire n'a plus
    /// de matériel pour mater (roi seul, ou position déjà morte) : elle est alors nulle.
    /// Approximation documentée de l'article 6.9, fondée sur le matériel.
    public mutating func flagFall(_ color: PieceColor) {
        guard outcome == nil else { return }
        if position.hasBareKing(color.opposite) || position.isInsufficientMaterial {
            outcome = .draw(.timeoutVersusInsufficientMaterial)
        } else {
            outcome = .win(color.opposite, .timeout)
        }
    }

    /// Rétablit une issue enregistrée ailleurs (abandon, temps…) après rechargement d'un PGN.
    public mutating func restoreOutcome(_ recorded: GameOutcome?) {
        if outcome == nil { outcome = recorded }
    }

    // MARK: - Matériel capturé

    /// Pièces de couleur `color` qui ont été capturées, triées de la plus forte à la plus faible.
    public func capturedPieces(of color: PieceColor, upToPly ply: Int? = nil) -> [PieceKind] {
        moves.prefix(ply ?? moves.count)
            .compactMap { $0.captured?.color == color ? $0.captured?.kind : nil }
            .sorted { $0.value > $1.value }
    }
}
