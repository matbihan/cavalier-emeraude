public enum LessonLevel: Int, Sendable, Hashable, CaseIterable, Comparable {
    case beginner, intermediate

    public static func < (lhs: LessonLevel, rhs: LessonLevel) -> Bool { lhs.rawValue < rhs.rawValue }
}

/// Étape d'une leçon : une explication illustrée, ou un exercice à résoudre sur l'échiquier.
public struct LessonStep: Sendable, Hashable {
    public var text: String
    public var fen: String
    /// Cases mises en valeur (notation algébrique).
    public var marks: [String]
    /// Flèche illustrant un coup (UCI), sans obligation qu'il soit joué.
    public var arrow: String?
    /// Suite à trouver ; `nil` pour une simple explication.
    public var exercise: TrainingLine?
    /// L'exercice a une solution objective, contrôlée par Stockfish (Tools/PuzzleForge verify-lessons).
    public var engineChecked: Bool
    public var hint: String?
    public var success: String?

    public static func explain(_ text: String, fen: String, marks: [String] = [], arrow: String? = nil) -> LessonStep {
        LessonStep(text: text, fen: fen, marks: marks, arrow: arrow, exercise: nil, engineChecked: false, hint: nil, success: nil)
    }

    public static func exercise(
        _ text: String, fen: String, moves: [String], mate: Bool = false, alternatives: [String] = [],
        checked: Bool = true, marks: [String] = [], hint: String? = nil, success: String? = nil
    ) -> LessonStep {
        LessonStep(
            text: text, fen: fen, marks: marks, arrow: nil,
            exercise: TrainingLine(fen: fen, moves: moves, endsInMate: mate, alternatives: alternatives),
            engineChecked: checked, hint: hint, success: success
        )
    }
}

public struct Lesson: Sendable, Hashable, Identifiable {
    public var id: String
    public var title: String
    public var summary: String
    /// Nom de symbole SF Symbols.
    public var symbol: String
    public var level: LessonLevel
    public var steps: [LessonStep]

    public var exerciseCount: Int { steps.count { $0.exercise != nil } }
}
