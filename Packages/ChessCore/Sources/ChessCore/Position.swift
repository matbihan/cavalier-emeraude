public enum FENError: Error, Equatable, Sendable {
    case malformed(String)
}

/// Position d'échecs complète (équivalent d'une chaîne FEN).
public struct Position: Hashable, Sendable {
    public private(set) var board: [Piece?]
    public private(set) var sideToMove: PieceColor
    public private(set) var castling: CastlingRights
    public private(set) var enPassant: Square?
    public private(set) var halfmoveClock: Int
    public private(set) var fullmoveNumber: Int

    public static let startFEN = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
    public static let start = try! Position(fen: startFEN)

    // MARK: - FEN

    public init(fen: String) throws(FENError) {
        let fields = fen.split(separator: " ", omittingEmptySubsequences: true)
        guard fields.count >= 4 else { throw .malformed("champs manquants") }

        var board = [Piece?](repeating: nil, count: 64)
        let ranks = fields[0].split(separator: "/", omittingEmptySubsequences: false)
        guard ranks.count == 8 else { throw .malformed("8 rangées attendues") }
        for (i, rankText) in ranks.enumerated() {
            let rank = 7 - i
            var file = 0
            for ch in rankText {
                if let n = ch.wholeNumberValue {
                    guard (1...8).contains(n) else { throw .malformed("chiffre invalide") }
                    file += n
                } else if let piece = Piece(fenCharacter: ch) {
                    guard file < 8 else { throw .malformed("rangée trop longue") }
                    board[rank * 8 + file] = piece
                    file += 1
                } else {
                    throw .malformed("caractère inconnu « \(ch) »")
                }
            }
            guard file == 8 else { throw .malformed("rangée incomplète") }
        }

        guard let side = PieceColor(rawValue: String(fields[1])) else { throw .malformed("trait invalide") }

        var castling: CastlingRights = []
        if fields[2] != "-" {
            for ch in fields[2] {
                switch ch {
                case "K": castling.insert(.whiteKingside)
                case "Q": castling.insert(.whiteQueenside)
                case "k": castling.insert(.blackKingside)
                case "q": castling.insert(.blackQueenside)
                default: throw .malformed("droits de roque invalides")
                }
            }
        }

        var enPassant: Square?
        if fields[3] != "-" {
            guard let sq = Square(String(fields[3])), sq.rank == 2 || sq.rank == 5 else {
                throw .malformed("case en passant invalide")
            }
            enPassant = sq
        }

        let halfmove = fields.count > 4 ? Int(fields[4]) : 0
        let fullmove = fields.count > 5 ? Int(fields[5]) : 1
        guard let halfmove, let fullmove, halfmove >= 0, fullmove >= 1 else {
            throw .malformed("compteurs invalides")
        }

        for color in PieceColor.allCases {
            let kings = board.count { $0 == Piece(color, .king) }
            guard kings == 1 else { throw .malformed("chaque camp doit avoir exactement un roi") }
        }
        for file in 0..<8 where board[file]?.kind == .pawn || board[56 + file]?.kind == .pawn {
            throw .malformed("pion sur une rangée extrême")
        }

        self.board = board
        self.sideToMove = side
        self.castling = castling
        self.enPassant = enPassant
        self.halfmoveClock = halfmove
        self.fullmoveNumber = fullmove

        // Droits de roque incohérents avec la position : on les retire.
        self.castling = castling.intersection(consistentCastlingRights())
        guard !isAttacked(kingSquare(of: side.opposite), by: side) else {
            throw .malformed("le camp qui n'a pas le trait est en échec")
        }
    }

    private func consistentCastlingRights() -> CastlingRights {
        var rights: CastlingRights = []
        if board[4] == Piece(.white, .king) {
            if board[7] == Piece(.white, .rook) { rights.insert(.whiteKingside) }
            if board[0] == Piece(.white, .rook) { rights.insert(.whiteQueenside) }
        }
        if board[60] == Piece(.black, .king) {
            if board[63] == Piece(.black, .rook) { rights.insert(.blackKingside) }
            if board[56] == Piece(.black, .rook) { rights.insert(.blackQueenside) }
        }
        return rights
    }

    private var placementField: String {
        var out = ""
        for rank in stride(from: 7, through: 0, by: -1) {
            var empty = 0
            for file in 0..<8 {
                if let piece = board[rank * 8 + file] {
                    if empty > 0 { out += String(empty); empty = 0 }
                    out.append(piece.fenCharacter)
                } else {
                    empty += 1
                }
            }
            if empty > 0 { out += String(empty) }
            if rank > 0 { out += "/" }
        }
        return out
    }

    private var castlingField: String {
        var out = ""
        if castling.contains(.whiteKingside) { out += "K" }
        if castling.contains(.whiteQueenside) { out += "Q" }
        if castling.contains(.blackKingside) { out += "k" }
        if castling.contains(.blackQueenside) { out += "q" }
        return out.isEmpty ? "-" : out
    }

    public var fen: String {
        "\(placementField) \(sideToMove.rawValue) \(castlingField) \(enPassant?.name ?? "-") \(halfmoveClock) \(fullmoveNumber)"
    }

    /// Clé d'identité de position au sens des règles de répétition (article 9.2 FIDE) :
    /// mêmes pièces, même trait, mêmes droits de roque et mêmes prises en passant possibles.
    public var repetitionKey: String {
        let ep = legalEnPassantExists ? enPassant!.name : "-"
        return "\(placementField) \(sideToMove.rawValue) \(castlingField) \(ep)"
    }

    private var legalEnPassantExists: Bool {
        guard let ep = enPassant else { return false }
        return legalMoves().contains { $0.to == ep && board[$0.from.index]?.kind == .pawn }
    }

    // MARK: - Lecture

    public subscript(square: Square) -> Piece? { board[square.index] }

    public func kingSquare(of color: PieceColor) -> Square {
        let king = Piece(color, .king)
        guard let index = board.firstIndex(of: king) else {
            preconditionFailure("Position sans roi \(color)")
        }
        return Square(index: index)
    }

    public var isCheck: Bool {
        isAttacked(kingSquare(of: sideToMove), by: sideToMove.opposite)
    }

    public func pieces(of color: PieceColor) -> [(square: Square, piece: Piece)] {
        Square.all.compactMap { sq in
            guard let piece = board[sq.index], piece.color == color else { return nil }
            return (sq, piece)
        }
    }

    // MARK: - Attaques

    private static let knightDeltas = [(1, 2), (2, 1), (2, -1), (1, -2), (-1, -2), (-2, -1), (-2, 1), (-1, 2)]
    private static let kingDeltas = [(1, 0), (1, 1), (0, 1), (-1, 1), (-1, 0), (-1, -1), (0, -1), (1, -1)]
    private static let rookDirections = [(1, 0), (-1, 0), (0, 1), (0, -1)]
    private static let bishopDirections = [(1, 1), (1, -1), (-1, 1), (-1, -1)]

    /// Cases d'où des pièces de `color` attaquent `square`.
    public func attackers(of square: Square, by color: PieceColor) -> [Square] {
        var result: [Square] = []
        let f = square.file, r = square.rank

        for (df, dr) in Self.knightDeltas {
            if let sq = Square(file: f + df, rank: r + dr), board[sq.index] == Piece(color, .knight) { result.append(sq) }
        }
        for (df, dr) in Self.kingDeltas {
            if let sq = Square(file: f + df, rank: r + dr), board[sq.index] == Piece(color, .king) { result.append(sq) }
        }
        // Un pion blanc attaque vers le haut : il se trouve donc une rangée en dessous de la case visée.
        let pawnRank = color == .white ? r - 1 : r + 1
        for df in [-1, 1] {
            if let sq = Square(file: f + df, rank: pawnRank), board[sq.index] == Piece(color, .pawn) { result.append(sq) }
        }
        func scan(_ directions: [(Int, Int)], _ kinds: (PieceKind, PieceKind)) {
            for (df, dr) in directions {
                var cf = f + df, cr = r + dr
                while let sq = Square(file: cf, rank: cr) {
                    if let piece = board[sq.index] {
                        if piece.color == color, piece.kind == kinds.0 || piece.kind == kinds.1 { result.append(sq) }
                        break
                    }
                    cf += df; cr += dr
                }
            }
        }
        scan(Self.rookDirections, (.rook, .queen))
        scan(Self.bishopDirections, (.bishop, .queen))
        return result
    }

    public func isAttacked(_ square: Square, by color: PieceColor) -> Bool {
        !attackers(of: square, by: color).isEmpty
    }

    // MARK: - Génération des coups

    private func pseudoLegalMoves() -> [Move] {
        var moves: [Move] = []
        moves.reserveCapacity(48)
        let us = sideToMove

        for index in 0..<64 {
            guard let piece = board[index], piece.color == us else { continue }
            let from = Square(index: index)
            let f = from.file, r = from.rank

            switch piece.kind {
            case .pawn:
                let dir = us == .white ? 1 : -1
                let startRank = us == .white ? 1 : 6
                let promotionRank = us == .white ? 7 : 0
                func add(_ to: Square) {
                    if to.rank == promotionRank {
                        for kind in [PieceKind.queen, .rook, .bishop, .knight] {
                            moves.append(Move(from: from, to: to, promotion: kind))
                        }
                    } else {
                        moves.append(Move(from: from, to: to))
                    }
                }
                if let one = Square(file: f, rank: r + dir), board[one.index] == nil {
                    add(one)
                    if r == startRank, let two = Square(file: f, rank: r + 2 * dir), board[two.index] == nil {
                        moves.append(Move(from: from, to: two))
                    }
                }
                for df in [-1, 1] {
                    guard let to = Square(file: f + df, rank: r + dir) else { continue }
                    if let target = board[to.index] {
                        if target.color != us { add(to) }
                    } else if to == enPassant {
                        add(to)
                    }
                }

            case .knight, .king:
                let deltas = piece.kind == .knight ? Self.knightDeltas : Self.kingDeltas
                for (df, dr) in deltas {
                    guard let to = Square(file: f + df, rank: r + dr) else { continue }
                    if board[to.index]?.color != us { moves.append(Move(from: from, to: to)) }
                }

            case .bishop, .rook, .queen:
                var directions: [(Int, Int)] = []
                if piece.kind != .rook { directions += Self.bishopDirections }
                if piece.kind != .bishop { directions += Self.rookDirections }
                for (df, dr) in directions {
                    var cf = f + df, cr = r + dr
                    while let to = Square(file: cf, rank: cr) {
                        if let target = board[to.index] {
                            if target.color != us { moves.append(Move(from: from, to: to)) }
                            break
                        }
                        moves.append(Move(from: from, to: to))
                        cf += df; cr += dr
                    }
                }
            }
        }
        return moves
    }

    private func castlingMoves() -> [Move] {
        let us = sideToMove, them = us.opposite
        let rank = us == .white ? 0 : 7
        let kingside: CastlingRights = us == .white ? .whiteKingside : .blackKingside
        let queenside: CastlingRights = us == .white ? .whiteQueenside : .blackQueenside
        guard !castling.isDisjoint(with: [kingside, queenside]) else { return [] }

        func sq(_ file: Int) -> Square { Square(index: rank * 8 + file) }
        guard !isAttacked(sq(4), by: them) else { return [] }

        var moves: [Move] = []
        if castling.contains(kingside),
           board[sq(5).index] == nil, board[sq(6).index] == nil,
           !isAttacked(sq(5), by: them), !isAttacked(sq(6), by: them) {
            moves.append(Move(from: sq(4), to: sq(6)))
        }
        if castling.contains(queenside),
           board[sq(1).index] == nil, board[sq(2).index] == nil, board[sq(3).index] == nil,
           !isAttacked(sq(3), by: them), !isAttacked(sq(2), by: them) {
            moves.append(Move(from: sq(4), to: sq(2)))
        }
        return moves
    }

    /// Tous les coups légaux du camp au trait.
    public func legalMoves() -> [Move] {
        let us = sideToMove
        var moves = pseudoLegalMoves().filter { move in
            let next = applying(move)
            return !next.isAttacked(next.kingSquare(of: us), by: us.opposite)
        }
        moves += castlingMoves()
        return moves
    }

    public func legalMoves(from square: Square) -> [Move] {
        guard board[square.index]?.color == sideToMove else { return [] }
        return legalMoves().filter { $0.from == square }
    }

    public func isLegal(_ move: Move) -> Bool {
        legalMoves().contains(move)
    }

    // MARK: - Classification d'un coup

    public func isCastling(_ move: Move) -> Bool {
        board[move.from.index]?.kind == .king && abs(move.to.file - move.from.file) == 2
    }

    public func isEnPassant(_ move: Move) -> Bool {
        board[move.from.index]?.kind == .pawn && move.to == enPassant && move.from.file != move.to.file
    }

    /// Pièce capturée par ce coup, le cas échéant (prise en passant comprise).
    public func capturedPiece(by move: Move) -> Piece? {
        if isEnPassant(move) { return Piece(sideToMove.opposite, .pawn) }
        return board[move.to.index]
    }

    /// Case où se trouve réellement la pièce capturée (diffère de la case d'arrivée en passant).
    public func captureSquare(of move: Move) -> Square? {
        if isEnPassant(move) { return Square(file: move.to.file, rank: move.from.rank) }
        return board[move.to.index] == nil ? nil : move.to
    }

    // MARK: - Application

    /// Applique un coup supposé pseudo-légal, sans vérification. Utiliser `Game.play` pour jouer.
    public func applying(_ move: Move) -> Position {
        var next = self
        guard var piece = board[move.from.index] else { return next }
        let us = piece.color
        let isCapture = capturedPiece(by: move) != nil

        if isEnPassant(move), let victim = captureSquare(of: move) {
            next.board[victim.index] = nil
        }
        if isCastling(move) {
            let rank = move.from.rank
            let kingside = move.to.file == 6
            let rookFrom = rank * 8 + (kingside ? 7 : 0)
            let rookTo = rank * 8 + (kingside ? 5 : 3)
            next.board[rookTo] = next.board[rookFrom]
            next.board[rookFrom] = nil
        }
        if let promotion = move.promotion { piece.kind = promotion }

        next.board[move.from.index] = nil
        next.board[move.to.index] = piece

        if piece.kind == .king, move.promotion == nil {
            next.castling.subtract(us == .white ? [.whiteKingside, .whiteQueenside] : [.blackKingside, .blackQueenside])
        }
        for index in [move.from.index, move.to.index] {
            switch index {
            case 0: next.castling.remove(.whiteQueenside)
            case 7: next.castling.remove(.whiteKingside)
            case 56: next.castling.remove(.blackQueenside)
            case 63: next.castling.remove(.blackKingside)
            default: break
            }
        }

        let isPawnMove = board[move.from.index]?.kind == .pawn
        if isPawnMove, abs(move.to.rank - move.from.rank) == 2 {
            next.enPassant = Square(file: move.from.file, rank: (move.from.rank + move.to.rank) / 2)
        } else {
            next.enPassant = nil
        }

        next.halfmoveClock = (isPawnMove || isCapture) ? 0 : halfmoveClock + 1
        if us == .black { next.fullmoveNumber += 1 }
        next.sideToMove = us.opposite
        return next
    }

    // MARK: - Matériel

    /// Position morte par matériel insuffisant (article 5.2.2) : aucun mat n'est possible,
    /// même avec le concours de l'adversaire. Cas couverts : R contre R, R+C contre R,
    /// R+F contre R, et rois avec uniquement des fous tous sur cases de même couleur.
    public var isInsufficientMaterial: Bool {
        var minors = 0
        var bishopsOnLight = 0, bishopsOnDark = 0, knights = 0
        for sq in Square.all {
            guard let piece = board[sq.index] else { continue }
            switch piece.kind {
            case .king: continue
            case .pawn, .rook, .queen: return false
            case .knight: knights += 1; minors += 1
            case .bishop:
                minors += 1
                if sq.isLight { bishopsOnLight += 1 } else { bishopsOnDark += 1 }
            }
        }
        if minors <= 1 { return true }
        return knights == 0 && (bishopsOnLight == 0 || bishopsOnDark == 0)
    }

    /// `true` si `color` ne possède que son roi.
    public func hasBareKing(_ color: PieceColor) -> Bool {
        !board.contains { $0?.color == color && $0?.kind != .king }
    }

    /// Somme du matériel d'un camp.
    public func material(of color: PieceColor) -> Int {
        board.reduce(0) { $0 + ($1?.color == color ? $1!.kind.value : 0) }
    }
}
