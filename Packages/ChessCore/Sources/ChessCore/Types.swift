/// Couleur d'un camp.
public enum PieceColor: String, Codable, Sendable, CaseIterable, Hashable {
    case white = "w"
    case black = "b"

    public var opposite: PieceColor { self == .white ? .black : .white }
}

/// Nature d'une pièce.
public enum PieceKind: String, Codable, Sendable, CaseIterable, Hashable {
    case pawn = "p"
    case knight = "n"
    case bishop = "b"
    case rook = "r"
    case queen = "q"
    case king = "k"

    /// Valeur matérielle conventionnelle (le roi vaut 0).
    public var value: Int {
        switch self {
        case .pawn: 1
        case .knight, .bishop: 3
        case .rook: 5
        case .queen: 9
        case .king: 0
        }
    }

    /// Lettre utilisée en notation algébrique anglaise (PGN). Vide pour le pion.
    public var sanLetter: String {
        self == .pawn ? "" : rawValue.uppercased()
    }
}

public struct Piece: Hashable, Codable, Sendable {
    public var color: PieceColor
    public var kind: PieceKind

    public init(_ color: PieceColor, _ kind: PieceKind) {
        self.color = color
        self.kind = kind
    }

    public var fenCharacter: Character {
        let c = Character(kind.rawValue)
        return color == .white ? Character(c.uppercased()) : c
    }

    public init?(fenCharacter: Character) {
        guard let kind = PieceKind(rawValue: fenCharacter.lowercased()) else { return nil }
        self.init(fenCharacter.isUppercase ? .white : .black, kind)
    }
}

/// Case de l'échiquier. `index` 0 = a1, 7 = h1, 56 = a8, 63 = h8.
public struct Square: Hashable, Codable, Sendable, CustomStringConvertible {
    public let index: Int

    public init(index: Int) {
        precondition((0..<64).contains(index), "Index de case hors limites")
        self.index = index
    }

    public init?(file: Int, rank: Int) {
        guard (0..<8).contains(file), (0..<8).contains(rank) else { return nil }
        self.index = rank * 8 + file
    }

    public init?(_ name: String) {
        let chars = Array(name.utf8)
        guard chars.count == 2 else { return nil }
        self.init(file: Int(chars[0]) - 97, rank: Int(chars[1]) - 49)
    }

    public var file: Int { index % 8 }
    public var rank: Int { index / 8 }
    /// `true` pour une case claire.
    public var isLight: Bool { (file + rank) % 2 == 1 }

    public var name: String {
        "\(Character(UnicodeScalar(UInt8(97 + file))))\(rank + 1)"
    }

    public var description: String { name }

    public static let all: [Square] = (0..<64).map(Square.init(index:))
}

public struct Move: Hashable, Codable, Sendable, CustomStringConvertible {
    public var from: Square
    public var to: Square
    public var promotion: PieceKind?

    public init(from: Square, to: Square, promotion: PieceKind? = nil) {
        self.from = from
        self.to = to
        self.promotion = promotion
    }

    /// Notation UCI (« e2e4 », « e7e8q »).
    public var uci: String { from.name + to.name + (promotion?.rawValue ?? "") }

    public init?(uci: String) {
        guard uci.count == 4 || uci.count == 5,
              let from = Square(String(uci.prefix(2))),
              let to = Square(String(uci.dropFirst(2).prefix(2)))
        else { return nil }
        var promotion: PieceKind?
        if uci.count == 5 {
            guard let kind = PieceKind(rawValue: String(uci.suffix(1))), kind != .king, kind != .pawn else { return nil }
            promotion = kind
        }
        self.init(from: from, to: to, promotion: promotion)
    }

    public var description: String { uci }
}

public struct CastlingRights: OptionSet, Hashable, Codable, Sendable {
    public let rawValue: UInt8
    public init(rawValue: UInt8) { self.rawValue = rawValue }

    public static let whiteKingside = CastlingRights(rawValue: 1)
    public static let whiteQueenside = CastlingRights(rawValue: 2)
    public static let blackKingside = CastlingRights(rawValue: 4)
    public static let blackQueenside = CastlingRights(rawValue: 8)
    public static let all: CastlingRights = [.whiteKingside, .whiteQueenside, .blackKingside, .blackQueenside]
}
