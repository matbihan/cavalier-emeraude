import Foundation

public enum PuzzleTheme: String, Codable, Sendable, CaseIterable, Hashable {
    case mateIn1, mateIn2, mateIn3
    /// Un seul coup donne un avantage décisif (gain de matériel, attaque gagnante).
    case advantage

    /// Nombre de coups du mat, pour les thèmes de mat.
    public var mateLength: Int? {
        switch self {
        case .mateIn1: 1
        case .mateIn2: 2
        case .mateIn3: 3
        case .advantage: nil
        }
    }
}

/// Problème tactique. Les solutions du recueil embarqué ont été produites et contrôlées par Stockfish
/// (voir Tools/PuzzleForge et docs/ARCHITECTURE.md).
public struct Puzzle: Codable, Sendable, Hashable, Identifiable {
    public var id: String
    public var fen: String
    public var moves: [String]
    public var theme: PuzzleTheme
    /// Difficulté estimée de 1 (facile) à 5, d'après la longueur et la nature de la solution.
    public var level: Int

    public init(id: String, fen: String, moves: [String], theme: PuzzleTheme, level: Int) {
        self.id = id
        self.fen = fen
        self.moves = moves
        self.theme = theme
        self.level = level
    }

    public var line: TrainingLine {
        TrainingLine(fen: fen, moves: moves, endsInMate: theme.mateLength != nil)
    }

    public enum ValidationError: Error, Equatable, Sendable {
        case line(TrainingLineError)
        case wrongMateLength
        case levelOutOfRange
    }

    public func validate() throws(ValidationError) {
        do { try line.validate() } catch { throw .line(error) }
        if let length = theme.mateLength, line.solverMoveCount != length { throw .wrongMateLength }
        guard (1...5).contains(level) else { throw .levelOutOfRange }
    }
}

public enum PuzzleLibrary {
    /// Recueil embarqué, trié par difficulté croissante.
    public static let bundled: [Puzzle] = {
        guard let url = Bundle.module.url(forResource: "puzzles", withExtension: "json"),
              let data = try? Data(contentsOf: url),
              let puzzles = try? JSONDecoder().decode([Puzzle].self, from: data)
        else { return [] }
        return puzzles
    }()
}
