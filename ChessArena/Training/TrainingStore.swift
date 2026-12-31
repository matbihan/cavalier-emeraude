import ChessCore
import Foundation
import Observation

/// Progression dans les leçons et les problèmes, conservée en JSON dans Application Support.
@Observable
final class TrainingStore {
    private(set) var progress: TrainingProgress
    let puzzles = PuzzleLibrary.bundled
    private let url: URL
    @ObservationIgnored var onEvent: (EngagementEvent) -> Void = { _ in }

    init(directory: URL? = nil) {
        let base = directory ?? URL.applicationSupportDirectory.appending(path: "ChessArena", directoryHint: .isDirectory)
        try? FileManager.default.createDirectory(at: base, withIntermediateDirectories: true)
        url = base.appending(path: "training.json")
        progress = (try? Data(contentsOf: url)).flatMap { try? JSONDecoder().decode(TrainingProgress.self, from: $0) } ?? TrainingProgress()
    }

    func record(_ puzzle: Puzzle, result: TrainingProgress.PuzzleResult) {
        progress.record(puzzle, result: result)
        progress.levelAt = SyncGame.milliseconds(.now)
        save()
        switch result {
        case .firstTry: onEvent(.puzzleSolved(firstTry: true))
        case .withHelp: onEvent(.puzzleSolved(firstTry: false))
        case .revealed: break
        }
    }

    func complete(_ lesson: Lesson) {
        if progress.completedLessons.insert(lesson.id).inserted { save() }
        onEvent(.lessonCompleted)
    }

    func reset() {
        progress = TrainingProgress()
        save()
    }

    /// Ajoute la progression venue du compte, sans la compter pour les missions du jour. Vrai si elle apporte quelque chose.
    func merge(_ remote: SyncTraining) -> Bool {
        var merged = progress
        merged.merge(remote)
        guard merged != progress else { return false }
        progress = merged
        save()
        return true
    }

    func forgetLevelDate() {
        progress.levelAt = nil
        save()
    }

    private func save() {
        try? JSONEncoder().encode(progress).write(to: url, options: .atomic)
    }
}

/// Déroule une suite d'entraînement à l'écran : contrôle des coups, réponse adverse différée, aides.
@Observable
final class LinePlayer {
    enum Status: Equatable {
        case waiting, wrong, replying, solved
    }

    private var run: TrainingRun
    private(set) var position: Position
    private(set) var lastMove: Move?
    private(set) var status = Status.waiting
    /// Le joueur s'est trompé ou a demandé un indice.
    private(set) var usedHelp = false
    private(set) var solutionShown = false
    /// Case de départ du coup attendu (indice).
    private(set) var hintSquare: Square?
    /// Coup attendu, affiché en flèche (solution).
    private(set) var arrow: Move?

    let solver: PieceColor
    var solverMoveCount: Int { run.line.solverMoveCount }
    var solvedMoveCount: Int { run.solvedMoveCount }

    init?(line: TrainingLine) {
        guard let run = try? TrainingRun(line: line) else { return nil }
        self.run = run
        position = run.position
        solver = run.solver
    }

    var interactiveColor: PieceColor? {
        status == .waiting || status == .wrong ? solver : nil
    }

    func play(_ move: Move, feedback: FeedbackPlayer) {
        guard interactiveColor != nil else { return }
        let before = run.position
        guard case .correct(let reply, let solved) = run.play(move) else {
            status = .wrong
            usedHelp = true
            return
        }
        hintSquare = nil
        arrow = nil
        feedback.play(before.capturedPiece(by: move) == nil ? .move : .capture)
        let afterMove = before.applying(move)
        position = afterMove
        lastMove = move
        guard let reply else {
            status = solved ? .solved : .waiting
            if solved { feedback.play(.gameEnd) }
            return
        }
        status = .replying
        Task {
            try? await Task.sleep(for: .milliseconds(550))
            position = run.position
            lastMove = reply
            feedback.play(afterMove.capturedPiece(by: reply) == nil ? .move : .capture)
            status = .waiting
        }
    }

    func showHint() {
        guard interactiveColor != nil, let move = run.expectedMove else { return }
        usedHelp = true
        hintSquare = move.from
    }

    func showSolution() {
        guard interactiveColor != nil, let move = run.expectedMove else { return }
        usedHelp = true
        solutionShown = true
        hintSquare = nil
        arrow = move
    }
}

extension PuzzleTheme {
    var title: String {
        switch self {
        case .mateIn1: String(localized: "Mat en 1")
        case .mateIn2: String(localized: "Mat en 2")
        case .mateIn3: String(localized: "Mat en 3")
        case .advantage: String(localized: "Avantage décisif")
        }
    }
}

extension PieceColor {
    /// « Les Blancs » / « Les Noirs ».
    var sideName: String {
        self == .white ? String(localized: "Les Blancs") : String(localized: "Les Noirs")
    }
}
