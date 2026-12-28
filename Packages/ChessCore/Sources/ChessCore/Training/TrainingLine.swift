/// Suite de coups à retrouver : exercice de leçon ou problème tactique.
public struct TrainingLine: Hashable, Sendable, Codable {
    /// Position de départ ; le camp au trait est celui qui résout.
    public var fen: String
    /// Coups UCI alternés : coup attendu, réponse adverse, coup attendu… Se termine par un coup attendu.
    public var moves: [String]
    /// La suite se conclut par un mat : tout coup qui mate est alors accepté au dernier coup.
    public var endsInMate: Bool
    /// Autres coups acceptés quand la suite ne compte qu'un seul coup.
    public var alternatives: [String]

    public init(fen: String, moves: [String], endsInMate: Bool = false, alternatives: [String] = []) {
        self.fen = fen
        self.moves = moves
        self.endsInMate = endsInMate
        self.alternatives = alternatives
    }

    /// Nombre de coups que le joueur doit trouver.
    public var solverMoveCount: Int { (moves.count + 1) / 2 }
}

public enum TrainingLineError: Error, Equatable, Sendable {
    case invalidFEN
    case emptyLine
    /// La suite doit se terminer par un coup du joueur.
    case endsWithReply
    case illegalMove(index: Int, uci: String)
    case illegalAlternative(String)
    case alternativesOnLongLine
    case doesNotEndInMate
}

extension Position {
    public var isCheckmate: Bool { isCheck && legalMoves().isEmpty }
    public var isStalemate: Bool { !isCheck && legalMoves().isEmpty }
}

extension TrainingLine {
    /// Vérifie que la suite est jouable de bout en bout. Renvoie la position finale.
    @discardableResult
    public func validate() throws(TrainingLineError) -> Position {
        guard var position = try? Position(fen: fen) else { throw .invalidFEN }
        guard !moves.isEmpty else { throw .emptyLine }
        guard moves.count % 2 == 1 else { throw .endsWithReply }
        guard alternatives.isEmpty || moves.count == 1 else { throw .alternativesOnLongLine }
        for uci in alternatives {
            guard let move = Move(uci: uci), position.isLegal(move) else { throw .illegalAlternative(uci) }
        }
        for (index, uci) in moves.enumerated() {
            guard let move = Move(uci: uci), position.isLegal(move) else { throw .illegalMove(index: index, uci: uci) }
            position = position.applying(move)
        }
        if endsInMate, !position.isCheckmate { throw .doesNotEndInMate }
        return position
    }
}

/// Déroulement d'une suite d'entraînement : contrôle chaque coup du joueur et joue les réponses.
public struct TrainingRun: Sendable {
    public enum Verdict: Equatable, Sendable {
        case wrong
        /// Coup accepté. `reply` est la réponse adverse déjà jouée, s'il y en a une.
        case correct(reply: Move?, solved: Bool)
    }

    public let line: TrainingLine
    public let solver: PieceColor
    public private(set) var position: Position
    /// Dernier coup joué sur l'échiquier (du joueur ou de l'adversaire).
    public private(set) var lastMove: Move?
    private var cursor = 0

    public init(line: TrainingLine) throws(TrainingLineError) {
        try line.validate()
        guard let start = try? Position(fen: line.fen) else { throw .invalidFEN }
        self.line = line
        position = start
        solver = start.sideToMove
    }

    public var isSolved: Bool { cursor >= line.moves.count }
    /// Coup attendu à ce stade (pour afficher la solution).
    public var expectedMove: Move? { isSolved ? nil : Move(uci: line.moves[cursor]) }
    /// Nombre de coups du joueur déjà trouvés.
    public var solvedMoveCount: Int { (cursor + 1) / 2 }

    public func accepts(_ move: Move) -> Bool {
        guard !isSolved, position.isLegal(move) else { return false }
        if move.uci == line.moves[cursor] { return true }
        if line.moves.count == 1, line.alternatives.contains(move.uci) { return true }
        return line.endsInMate && cursor == line.moves.count - 1 && position.applying(move).isCheckmate
    }

    public mutating func play(_ move: Move) -> Verdict {
        guard accepts(move) else { return .wrong }
        position = position.applying(move)
        lastMove = move
        cursor += 1
        var reply: Move?
        if cursor < line.moves.count, let answer = Move(uci: line.moves[cursor]) {
            position = position.applying(answer)
            lastMove = answer
            reply = answer
            cursor += 1
        }
        return .correct(reply: reply, solved: isSolved)
    }
}
