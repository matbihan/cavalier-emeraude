import ChessCore
import Foundation
import Observation

/// Missions du jour et succès, calculés sur les données réelles de l'appareil et conservés en JSON.
@Observable
final class EngagementStore {
    private(set) var state: EngagementState
    private(set) var record = PlayerRecord()
    /// Succès obtenus depuis le dernier affichage, à annoncer au joueur.
    var pendingUnlocks: [Achievement] = []
    let reminders = ReminderScheduler()

    @ObservationIgnored private let store: GameStore
    @ObservationIgnored private let training: TrainingStore
    @ObservationIgnored private let url: URL

    init(store: GameStore, training: TrainingStore, directory: URL? = nil) {
        self.store = store
        self.training = training
        let base = directory ?? URL.applicationSupportDirectory.appending(path: "ChessArena", directoryHint: .isDirectory)
        try? FileManager.default.createDirectory(at: base, withIntermediateDirectories: true)
        url = base.appending(path: "engagement.json")
        let today = Self.dayNumber()
        state = (try? Data(contentsOf: url)).flatMap { try? JSONDecoder().decode(EngagementState.self, from: $0) }
            ?? EngagementState(day: today)
        refresh()
    }

    /// Numéro du jour calendaire local, compté depuis le 1er janvier 2026.
    static func dayNumber(_ date: Date = .now, calendar: Calendar = .current) -> Int {
        let reference = calendar.date(from: DateComponents(year: 2026, month: 1, day: 1)) ?? .distantPast
        return calendar.dateComponents([.day], from: reference, to: calendar.startOfDay(for: date)).day ?? 0
    }

    func handle(_ event: EngagementEvent) {
        state.record(event, day: Self.dayNumber())
        refresh()
    }

    func noteTournament(_ id: String) {
        guard !state.tournaments.contains(id) else { return }
        state.noteTournament(id)
        refresh()
    }

    // MARK: - Synchronisation

    func merge(_ remote: SyncResponse.Engagement, requestDay: Int) {
        state.merge(remote, requestDay: requestDay)
        refresh()
    }

    func absorbOthers() {
        state.absorbOthers()
        refresh()
    }

    func reset() {
        state = EngagementState(day: Self.dayNumber())
        refresh()
    }

    /// Recalcule les faits, passe au jour courant, détecte les nouveaux succès et replanifie le rappel.
    func refresh() {
        state.roll(to: Self.dayNumber())
        record = makeRecord()
        pendingUnlocks += state.unlockNew(for: record)
        try? JSONEncoder().encode(state).write(to: url, options: .atomic)
        let done = state.allDone
        Task { await reminders.reschedule(doneToday: done) }
    }

    var unlockedCount: Int { state.unlocked.count }

    private func makeRecord() -> PlayerRecord {
        var record = PlayerRecord()
        var streak = 0
        // L'historique est rangé du plus récent au plus ancien.
        for game in store.games.reversed() {
            guard let result = game.humanResult else { continue }
            record.games += 1
            if game.setup.mode.isOnline { record.onlineGames += 1 }
            guard result == .win else {
                streak = 0
                continue
            }
            record.wins += 1
            streak += 1
            record.bestWinStreak = max(record.bestWinStreak, streak)
            if game.setup.humanColor == .black { record.winsAsBlack += 1 }
            if game.setup.mode.isOnline { record.onlineWins += 1 }
            if case .ai(let level) = game.setup.mode {
                record.strongestOpponentBeaten = max(record.strongestOpponentBeaten, level)
            }
            if case .win(_, .checkmate) = game.outcome {
                let moves = (game.plyCount + 1) / 2
                record.fastestMate = min(record.fastestMate ?? moves, moves)
            }
        }
        let progress = training.progress
        record.puzzlesSolved = progress.solved.count
        record.puzzlesFirstTry = progress.solvedFirstTry.count
        record.lessonCount = LessonCatalog.all.count
        record.lessonsCompleted = LessonCatalog.all.count { progress.completedLessons.contains($0.id) }
        record.analyses = state.totalAnalyses
        record.perfectDays = state.perfectDays.count
        record.tournaments = state.tournaments.count
        return record
    }
}

// MARK: - Textes

extension Mission {
    var title: String {
        switch kind {
        case .playGame:
            target == 1
                ? String(localized: "Termine une partie contre l'ordinateur ou en ligne")
                : String(localized: "Termine \(target) parties contre l'ordinateur ou en ligne")
        case .winGame: String(localized: "Gagne une partie contre l'ordinateur ou en ligne")
        case .solvePuzzles: String(localized: "Résous \(target) problèmes tactiques")
        case .firstTryPuzzles: String(localized: "Résous \(target) problèmes du premier coup")
        case .completeLesson: String(localized: "Termine une leçon")
        case .analyseGame: String(localized: "Analyse une de tes parties")
        }
    }

    var symbol: String {
        switch kind {
        case .playGame: "gamecontroller.fill"
        case .winGame: "crown.fill"
        case .solvePuzzles: "puzzlepiece.fill"
        case .firstTryPuzzles: "scope"
        case .completeLesson: "book.fill"
        case .analyseGame: "chart.xyaxis.line"
        }
    }
}

extension Achievement {
    var title: String {
        switch id {
        case "first-game": String(localized: "Premiers pas")
        case "first-win": String(localized: "Première victoire")
        case "ten-wins": String(localized: "Dix victoires")
        case "fifty-games": String(localized: "Habitué")
        case "streak-3": String(localized: "Sur sa lancée")
        case "black-win": String(localized: "Côté obscur")
        case "quick-mate": String(localized: "Mat éclair")
        case "level-5": String(localized: "Tombeur de capitaine")
        case "level-8": String(localized: "Tombeur de maître")
        case "online-debut": String(localized: "Entrée dans l'arène")
        case "online-wins-5": String(localized: "Compétiteur")
        case "tournament": String(localized: "Joueur de tournoi")
        case "puzzles-10": String(localized: "Œil tactique")
        case "puzzles-50": String(localized: "Tacticien")
        case "first-try-10": String(localized: "Coup d'œil")
        case "first-lesson": String(localized: "Élève appliqué")
        case "all-lessons": String(localized: "Diplômé")
        case "analyst": String(localized: "Analyste")
        case "perfect-week": String(localized: "Assidu")
        default: id
        }
    }

    var detail: String {
        switch id {
        case "first-game": String(localized: "Terminer une partie contre l'ordinateur ou en ligne")
        case "first-win": String(localized: "Gagner une partie")
        case "ten-wins": String(localized: "Gagner 10 parties")
        case "fifty-games": String(localized: "Terminer 50 parties")
        case "streak-3": String(localized: "Gagner 3 parties de suite")
        case "black-win": String(localized: "Gagner avec les Noirs")
        case "quick-mate": String(localized: "Mater en 20 coups ou moins")
        case "level-5": String(localized: "Battre l'adversaire de niveau 5")
        case "level-8": String(localized: "Battre l'adversaire de niveau 8")
        case "online-debut": String(localized: "Terminer une partie en ligne")
        case "online-wins-5": String(localized: "Gagner 5 parties en ligne")
        case "tournament": String(localized: "Aller au bout d'un tournoi")
        case "puzzles-10": String(localized: "Résoudre 10 problèmes")
        case "puzzles-50": String(localized: "Résoudre 50 problèmes")
        case "first-try-10": String(localized: "Résoudre 10 problèmes du premier coup")
        case "first-lesson": String(localized: "Terminer une leçon")
        case "all-lessons": String(localized: "Terminer toutes les leçons")
        case "analyst": String(localized: "Analyser 3 parties")
        case "perfect-week": String(localized: "Accomplir toutes les missions du jour, 7 jours")
        default: ""
        }
    }

    var symbol: String {
        switch id {
        case "first-game": "figure.walk"
        case "first-win": "flag.checkered"
        case "ten-wins": "rosette"
        case "fifty-games": "infinity"
        case "streak-3": "flame.fill"
        case "black-win": "moon.fill"
        case "quick-mate": "bolt.fill"
        case "level-5": "sailboat.fill"
        case "level-8": "crown.fill"
        case "online-debut": "globe"
        case "online-wins-5": "medal.fill"
        case "tournament": "trophy.fill"
        case "puzzles-10": "eye.fill"
        case "puzzles-50": "puzzlepiece.fill"
        case "first-try-10": "scope"
        case "first-lesson": "book.fill"
        case "all-lessons": "graduationcap.fill"
        case "analyst": "chart.xyaxis.line"
        case "perfect-week": "calendar.badge.checkmark"
        default: "star.fill"
        }
    }
}

extension Achievement.Category {
    var title: String {
        switch self {
        case .play: String(localized: "Jeu")
        case .online: String(localized: "En ligne")
        case .training: String(localized: "Entraînement")
        }
    }
}
