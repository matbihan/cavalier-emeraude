import ChessCore
import Foundation
import Observation
import StockfishKit

/// Analyse complète d'une partie : une évaluation de Stockfish par position.
/// Méthode et seuils : docs/ARCHITECTURE.md, « Analyse de partie ».
nonisolated struct GameAnalysis: Codable, Sendable, Equatable {
    /// Profondeur de recherche demandée pour chaque position.
    static let searchDepth = 12

    var depth: Int
    var engineName: String
    /// Évaluations du point de vue des Blancs, de la position initiale à la position finale.
    var evaluations: [Evaluation]
    /// Variante principale du moteur (UCI) pour chaque position ; vide si la partie y est terminée.
    var lines: [[String]]

    func review(of game: Game) -> GameReview {
        let playedBest = game.moves.enumerated().map { index, played in
            index < lines.count && lines[index].first == played.move.uci
        }
        return GameReview(evaluations: evaluations, firstMover: game.initialPosition.sideToMove, playedBest: playedBest)
    }
}

nonisolated enum AnalysisFailure: Error {
    case cancelled, engine
}

extension GameAnalysis {
    /// Interroge Stockfish sur chaque position de la partie. S'interrompt si la tâche est annulée.
    @MainActor
    static func compute(_ game: Game, progress: (Int) -> Void = { _ in }) async -> Result<GameAnalysis, AnalysisFailure> {
        let engine = StockfishEngine.shared
        var evaluations: [Evaluation] = []
        var lines: [[String]] = []
        for ply in 0...game.moves.count {
            let position = game.position(atPly: ply)
            if position.legalMoves().isEmpty {
                // Mat ou pat : le résultat est connu, le moteur n'est pas interrogé.
                let whiteScore = position.isCheck ? (position.sideToMove == .white ? 0.0 : 1.0) : 0.5
                evaluations.append(.finished(whiteScore: whiteScore))
                lines.append([])
            } else {
                let result = await engine.search(fen: position.fen, limit: .depth(searchDepth))
                if Task.isCancelled { return .failure(.cancelled) }
                guard let line = result.lines.first else { return .failure(.engine) }
                evaluations.append(Evaluation(line.score, sideToMove: position.sideToMove))
                lines.append(Array(line.moves.prefix(6)))
            }
            progress(ply + 1)
        }
        return .success(GameAnalysis(depth: searchDepth, engineName: await engine.engineName, evaluations: evaluations, lines: lines))
    }
}

extension Evaluation {
    nonisolated init(_ score: EngineScore, sideToMove: PieceColor) {
        let sign = sideToMove == .white ? 1 : -1
        switch score {
        case .centipawns(let cp): self = .centipawns(sign * cp)
        case .mate(let n): self = .mate(sign * n)
        }
    }

    /// Texte court : « +1,3 », « Mat en 3 pour les Noirs », « 1-0 ».
    var label: String {
        switch self {
        case .centipawns(let cp):
            let pawns = (Double(cp) / 100).formatted(.number.precision(.fractionLength(1)).sign(strategy: .always(includingZero: false)))
            return pawns
        case .mate(let n):
            return n > 0 ? String(localized: "Mat en \(n) pour les Blancs") : String(localized: "Mat en \(-n) pour les Noirs")
        case .finished(let score):
            return score > 0.5 ? "1-0" : score < 0.5 ? "0-1" : "½-½"
        }
    }
}

/// Analyses déjà calculées, conservées sur l'appareil (un fichier JSON par partie).
nonisolated enum AnalysisCache {
    private static var directory: URL {
        URL.applicationSupportDirectory.appending(path: "ChessArena/analyses", directoryHint: .isDirectory)
    }

    private static func url(_ id: UUID) -> URL { directory.appending(path: "\(id.uuidString).json") }

    static func load(_ id: UUID) -> GameAnalysis? {
        guard let data = try? Data(contentsOf: url(id)) else { return nil }
        return try? JSONDecoder().decode(GameAnalysis.self, from: data)
    }

    static func save(_ analysis: GameAnalysis, for id: UUID) {
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        try? JSONEncoder().encode(analysis).write(to: url(id), options: .atomic)
    }

    static func remove(_ id: UUID) { try? FileManager.default.removeItem(at: url(id)) }
    static func removeAll() { try? FileManager.default.removeItem(at: directory) }
}

/// Pilote l'analyse d'une partie par Stockfish et en publie l'avancement.
@Observable
final class GameAnalyzer {
    enum Phase: Equatable {
        case idle
        case running(done: Int, total: Int)
        case failed
    }

    private(set) var phase = Phase.idle
    private(set) var analysis: GameAnalysis?
    private var task: Task<Void, Never>?
    /// Appelé quand une analyse vient d'être menée à son terme (pas au rechargement du cache).
    @ObservationIgnored var onFinished: () -> Void = {}

    func loadCached(_ id: UUID, expectedPositions: Int) {
        guard analysis == nil, let cached = AnalysisCache.load(id), cached.evaluations.count == expectedPositions else { return }
        analysis = cached
    }

    func start(game: Game, id: UUID) {
        guard task == nil else { return }
        let total = game.moves.count + 1
        phase = .running(done: 0, total: total)
        task = Task {
            defer { task = nil }
            let result = await GameAnalysis.compute(game) { [weak self] done in
                self?.phase = .running(done: done, total: total)
            }
            switch result {
            case .success(let finished):
                AnalysisCache.save(finished, for: id)
                analysis = finished
                phase = .idle
                onFinished()
            case .failure(.cancelled): phase = .idle
            case .failure(.engine): phase = .failed
            }
        }
    }

    func cancel() {
        task?.cancel()
    }
}
