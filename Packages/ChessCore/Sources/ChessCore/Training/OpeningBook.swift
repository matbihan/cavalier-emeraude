/// Petit répertoire d'ouvertures : nom français d'après les premiers coups (notation SAN).
/// Le nom retenu est celui de la plus longue suite connue qui commence la partie.
public enum OpeningBook {
    public struct Entry: Sendable, Hashable {
        public var name: String
        public var moves: [String]
    }

    public static let entries: [Entry] = table.map { Entry(name: $0.0, moves: $0.1.split(separator: " ").map(String.init)) }

    private static let index: [String: String] = Dictionary(
        entries.map { ($0.moves.joined(separator: " "), $0.name) }, uniquingKeysWith: { first, _ in first }
    )
    private static let longest = entries.map(\.moves.count).max() ?? 0

    /// Nom de l'ouverture, ou `nil` si les premiers coups ne figurent pas au répertoire.
    public static func name(forSAN moves: [String]) -> String? {
        let cleaned = moves.prefix(longest).map { $0.filter { $0 != "+" && $0 != "#" } }
        for length in stride(from: cleaned.count, to: 0, by: -1) {
            if let name = index[cleaned.prefix(length).joined(separator: " ")] { return name }
        }
        return nil
    }

    public static func name(for game: Game) -> String? {
        game.initialPosition.fen == Position.startFEN ? name(forSAN: game.moves.prefix(longest).map(\.san)) : nil
    }

    private static let table: [(String, String)] = [
        ("Ouverture du pion roi", "e4"),
        ("Partie ouverte", "e4 e5"),
        ("Partie du cavalier roi", "e4 e5 Nf3"),
        ("Partie espagnole", "e4 e5 Nf3 Nc6 Bb5"),
        ("Espagnole, défense Morphy", "e4 e5 Nf3 Nc6 Bb5 a6"),
        ("Espagnole, défense berlinoise", "e4 e5 Nf3 Nc6 Bb5 Nf6"),
        ("Partie italienne", "e4 e5 Nf3 Nc6 Bc4"),
        ("Italienne, Giuoco Piano", "e4 e5 Nf3 Nc6 Bc4 Bc5"),
        ("Défense des deux cavaliers", "e4 e5 Nf3 Nc6 Bc4 Nf6"),
        ("Partie écossaise", "e4 e5 Nf3 Nc6 d4"),
        ("Partie des quatre cavaliers", "e4 e5 Nf3 Nc6 Nc3 Nf6"),
        ("Défense Petrov", "e4 e5 Nf3 Nf6"),
        ("Défense Philidor", "e4 e5 Nf3 d6"),
        ("Gambit du roi", "e4 e5 f4"),
        ("Partie viennoise", "e4 e5 Nc3"),
        ("Ouverture du fou", "e4 e5 Bc4"),
        ("Partie du centre", "e4 e5 d4"),
        ("Défense sicilienne", "e4 c5"),
        ("Sicilienne, variante Alapine", "e4 c5 c3"),
        ("Sicilienne fermée", "e4 c5 Nc3"),
        ("Sicilienne ouverte", "e4 c5 Nf3 d6 d4 cxd4 Nxd4"),
        ("Sicilienne, variante Najdorf", "e4 c5 Nf3 d6 d4 cxd4 Nxd4 Nf6 Nc3 a6"),
        ("Sicilienne, variante du dragon", "e4 c5 Nf3 d6 d4 cxd4 Nxd4 Nf6 Nc3 g6"),
        ("Défense française", "e4 e6"),
        ("Française, variante d'avance", "e4 e6 d4 d5 e5"),
        ("Française, variante d'échange", "e4 e6 d4 d5 exd5"),
        ("Défense Caro-Kann", "e4 c6"),
        ("Caro-Kann, variante d'avance", "e4 c6 d4 d5 e5"),
        ("Défense scandinave", "e4 d5"),
        ("Défense Alekhine", "e4 Nf6"),
        ("Défense Pirc", "e4 d6 d4 Nf6"),
        ("Défense moderne", "e4 g6"),
        ("Défense Nimzowitsch", "e4 Nc6"),
        ("Ouverture du pion dame", "d4"),
        ("Jeu du pion dame", "d4 d5"),
        ("Gambit dame", "d4 d5 c4"),
        ("Gambit dame accepté", "d4 d5 c4 dxc4"),
        ("Gambit dame refusé", "d4 d5 c4 e6"),
        ("Défense slave", "d4 d5 c4 c6"),
        ("Système de Londres", "d4 d5 Bf4"),
        ("Système de Londres", "d4 Nf6 Bf4"),
        ("Défense indienne", "d4 Nf6"),
        ("Attaque Trompowsky", "d4 Nf6 Bg5"),
        ("Défense est-indienne", "d4 Nf6 c4 g6 Nc3 Bg7"),
        ("Défense Grünfeld", "d4 Nf6 c4 g6 Nc3 d5"),
        ("Défense nimzo-indienne", "d4 Nf6 c4 e6 Nc3 Bb4"),
        ("Défense ouest-indienne", "d4 Nf6 c4 e6 Nf3 b6"),
        ("Défense Benoni", "d4 Nf6 c4 c5"),
        ("Défense hollandaise", "d4 f5"),
        ("Ouverture anglaise", "c4"),
        ("Ouverture Réti", "Nf3"),
        ("Ouverture Bird", "f4"),
        ("Ouverture Larsen", "b3"),
    ]
}
