/// Faits cumulés sur le joueur, calculés à partir de ses données réelles (historique, entraînement).
public struct PlayerRecord: Sendable, Equatable {
    /// Parties terminées contre l'ordinateur ou en ligne (les parties à deux sur l'appareil ne comptent pas).
    public var games = 0
    public var wins = 0
    public var winsAsBlack = 0
    public var bestWinStreak = 0
    /// Niveau (1 à 10) du plus fort adversaire virtuel battu ; 0 si aucun.
    public var strongestOpponentBeaten = 0
    /// Nombre de coups de la victoire par mat la plus rapide.
    public var fastestMate: Int?
    public var onlineGames = 0
    public var onlineWins = 0
    public var puzzlesSolved = 0
    public var puzzlesFirstTry = 0
    public var lessonsCompleted = 0
    public var lessonCount = 0
    public var analyses = 0
    public var perfectDays = 0
    public var tournaments = 0

    public init() {}
}

/// Succès : un objectif chiffré, mesuré sur `PlayerRecord`. Rien n'est attribué sans avoir été accompli.
public struct Achievement: Identifiable, Sendable, Equatable {
    public enum Category: String, Sendable, CaseIterable {
        case play, online, training
    }

    public let id: String
    public let category: Category
    public let target: Int
    private let measure: @Sendable (PlayerRecord) -> Int

    init(_ id: String, _ category: Category, target: Int, measure: @escaping @Sendable (PlayerRecord) -> Int) {
        self.id = id
        self.category = category
        self.target = target
        self.measure = measure
    }

    /// Avancement borné à l'objectif.
    public func progress(_ record: PlayerRecord) -> Int {
        min(target, max(0, measure(record)))
    }

    public func isUnlocked(_ record: PlayerRecord) -> Bool {
        measure(record) >= target
    }

    public static func == (lhs: Achievement, rhs: Achievement) -> Bool { lhs.id == rhs.id }

    public static let all: [Achievement] = [
        Achievement("first-game", .play, target: 1) { $0.games },
        Achievement("first-win", .play, target: 1) { $0.wins },
        Achievement("ten-wins", .play, target: 10) { $0.wins },
        Achievement("fifty-games", .play, target: 50) { $0.games },
        Achievement("streak-3", .play, target: 3) { $0.bestWinStreak },
        Achievement("black-win", .play, target: 1) { $0.winsAsBlack },
        Achievement("quick-mate", .play, target: 1) { ($0.fastestMate ?? .max) <= 20 ? 1 : 0 },
        Achievement("level-5", .play, target: 5) { $0.strongestOpponentBeaten },
        Achievement("level-8", .play, target: 8) { $0.strongestOpponentBeaten },
        Achievement("online-debut", .online, target: 1) { $0.onlineGames },
        Achievement("online-wins-5", .online, target: 5) { $0.onlineWins },
        Achievement("tournament", .online, target: 1) { $0.tournaments },
        Achievement("puzzles-10", .training, target: 10) { $0.puzzlesSolved },
        Achievement("puzzles-50", .training, target: 50) { $0.puzzlesSolved },
        Achievement("first-try-10", .training, target: 10) { $0.puzzlesFirstTry },
        Achievement("first-lesson", .training, target: 1) { $0.lessonsCompleted },
        // Objectif fixé sur le catalogue livré ; sans leçon connue, le succès reste verrouillé.
        Achievement("all-lessons", .training, target: 1) { $0.lessonCount > 0 && $0.lessonsCompleted >= $0.lessonCount ? 1 : 0 },
        Achievement("analyst", .training, target: 3) { $0.analyses },
        Achievement("perfect-week", .training, target: 7) { $0.perfectDays },
    ]
}
