/// Activité d'une séance d'entraînement.
public enum PlanActivity: Hashable, Sendable, Codable {
    /// Rejouer ses propres erreurs : retrouver le coup que le moteur préférait.
    case mistakes(count: Int)
    case lesson(id: String)
    case puzzles(theme: PuzzleTheme?, count: Int)
}

public struct PlanStep: Hashable, Sendable, Identifiable, Codable {
    public var id: String
    public var activity: PlanActivity
    public var minutes: Int
    /// Faiblesse que l'étape travaille ; `nil` pour un entraînement général.
    public var reason: WeaknessKind?
}

/// Séance du jour : 10 à 15 minutes, construite à partir du diagnostic.
public struct TrainingPlan: Hashable, Sendable, Codable {
    public static let minutes = 10...15
    public static let lessonMinutes = 5
    public static let maximumMistakes = 4

    public var steps: [PlanStep]
    public var totalMinutes: Int { steps.reduce(0) { $0 + $1.minutes } }
    /// Faux : aucune faiblesse n'est établie, le programme est un entraînement général.
    public var isPersonalized: Bool { steps.contains { $0.reason != nil } }

    /// Leçons qui travaillent une faiblesse, par ordre de priorité.
    public static func lessons(for kind: WeaknessKind) -> [String] {
        switch kind {
        case .hangingPieces: ["values", "fork", "pin"]
        case .missedTactics, .middlegame: ["fork", "pin", "skewer", "discovery"]
        case .kingSafety: ["opening-principles", "special-moves"]
        case .conversion: ["basic-mates", "check-and-mate"]
        case .opening, .openingTime: ["opening-principles"]
        case .endgame, .pawnEndings: ["pawn-endings", "basic-mates"]
        case .hastyErrors: []
        }
    }

    /// Thèmes de problèmes qui travaillent une faiblesse.
    public static func themes(for kind: WeaknessKind) -> [PuzzleTheme] {
        switch kind {
        case .hangingPieces, .missedTactics, .middlegame, .hastyErrors: [.advantage, .mateIn2]
        case .kingSafety: [.mateIn1, .mateIn2]
        case .conversion, .endgame, .pawnEndings: [.mateIn2, .mateIn3]
        case .opening, .openingTime: []
        }
    }

    /// - Parameters:
    ///   - day: numéro du jour, pour faire tourner les thèmes d'un jour à l'autre.
    ///   - reviewableErrors: nombre d'erreurs du joueur qui peuvent être rejouées.
    public init(report: CoachReport, progress: TrainingProgress, day: Int, reviewableErrors: Int) {
        var steps: [PlanStep] = []
        let main = report.weaknesses.first
        let second = report.weaknesses.dropFirst().first

        let mistakes = min(Self.maximumMistakes, reviewableErrors)
        if mistakes > 0 {
            steps.append(PlanStep(id: "mistakes", activity: .mistakes(count: mistakes), minutes: mistakes, reason: main?.kind))
        }

        // Une leçon : la première non terminée parmi celles de la faiblesse principale, puis de la deuxième,
        // sinon la suivante du cursus.
        let open = { (id: String) in !progress.completedLessons.contains(id) && LessonCatalog.lesson(id: id) != nil }
        var lesson: (id: String, reason: WeaknessKind?)?
        for weakness in [main, second].compactMap({ $0 }) where lesson == nil {
            if let id = Self.lessons(for: weakness.kind).first(where: open) { lesson = (id, weakness.kind) }
        }
        if lesson == nil, main == nil, let next = LessonCatalog.all.first(where: { open($0.id) }) {
            lesson = (next.id, nil)
        }
        if let lesson {
            steps.append(PlanStep(id: "lesson-\(lesson.id)", activity: .lesson(id: lesson.id), minutes: Self.lessonMinutes, reason: lesson.reason))
        }

        // Des problèmes pour compléter jusqu'à 12 minutes environ, une minute par problème, au moins trois.
        let source = [main, second].compactMap { $0 }.first { !Self.themes(for: $0.kind).isEmpty }
        let themes = source.map { Self.themes(for: $0.kind) } ?? []
        let theme = themes.isEmpty ? nil : themes[((day % themes.count) + themes.count) % themes.count]
        let used = steps.reduce(0) { $0 + $1.minutes }
        let count = max(3, min(Self.minutes.upperBound - used, 12 - used))
        steps.append(PlanStep(
            id: "puzzles-\(theme?.rawValue ?? "all")", activity: .puzzles(theme: theme, count: count), minutes: count, reason: source?.kind
        ))
        self.steps = steps
    }
}
