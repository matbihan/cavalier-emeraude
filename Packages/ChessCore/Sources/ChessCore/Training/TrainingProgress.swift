/// Progression du joueur dans les problèmes et les leçons, et niveau adaptatif des problèmes.
public struct TrainingProgress: Codable, Equatable, Sendable {
    public enum PuzzleResult: Sendable {
        /// Résolu sans erreur ni aide.
        case firstTry
        /// Résolu après au moins une erreur ou un indice.
        case withHelp
        /// Solution affichée : le problème reste à résoudre.
        case revealed
    }

    public static let levels = 1...5
    /// Réussites d'affilée pour monter d'un niveau, échecs d'affilée pour en descendre.
    public static let streakToPromote = 3
    public static let streakToDemote = 2

    public var solved: Set<String> = []
    public var solvedFirstTry: Set<String> = []
    public var completedLessons: Set<String> = []
    /// Niveau de difficulté proposé, de 1 à 5.
    public var level = 1
    /// Série en cours : positive pour des réussites du premier coup, négative pour des échecs.
    public var streak = 0
    /// Date du dernier changement de niveau ou de série, en millisecondes ; `nil` si elle n'est pas connue.
    public var levelAt: Int?

    public init() {}

    public mutating func record(_ puzzle: Puzzle, result: PuzzleResult) {
        if result != .revealed { solved.insert(puzzle.id) }
        if result == .firstTry {
            solvedFirstTry.insert(puzzle.id)
            streak = max(streak, 0) + 1
            if streak >= Self.streakToPromote {
                level = min(Self.levels.upperBound, level + 1)
                streak = 0
            }
        } else {
            streak = min(streak, 0) - 1
            if streak <= -Self.streakToDemote {
                level = max(Self.levels.lowerBound, level - 1)
                streak = 0
            }
        }
    }

    /// Prochain problème : en priorité un problème non résolu, du niveau le plus proche du niveau courant.
    public func nextPuzzle(in puzzles: [Puzzle], theme: PuzzleTheme? = nil, after current: String? = nil) -> Puzzle? {
        let pool = puzzles.filter { (theme == nil || $0.theme == theme) && $0.id != current }
        let fresh = pool.filter { !solved.contains($0.id) }
        return (fresh.isEmpty ? pool : fresh).min {
            (abs($0.level - level), $0.id) < (abs($1.level - level), $1.id)
        }
    }
}
