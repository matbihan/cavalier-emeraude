import ChessCore
import Foundation
import Observation

/// Erreur du joueur à rejouer : la position, le coup joué et le premier choix de Stockfish.
struct MistakeExercise: Identifiable, Hashable {
    var id: String { "\(record.id.uuidString)-\(ply)" }
    var record: SavedGame
    var ply: Int
    var fen: String
    var player: PieceColor
    /// Coup joué dans la partie, en notation française.
    var playedSAN: String
    /// Premier choix du moteur (UCI) et sa variante principale, telle qu'il l'a calculée.
    var best: String
    var engineLine: [String]
    var before: Evaluation
    var after: Evaluation
    var depth: Int

    var moveNumber: Int { ply / 2 + 1 }
    var opponentName: String { record.setup.name(of: player.opposite) }
}

/// Avancement de la séance du jour, conservé sur l'appareil.
nonisolated struct CoachDay: Codable, Equatable {
    var day: Int
    var plan: TrainingPlan
    /// Avancement par étape : erreurs revues, problèmes travaillés.
    var progress: [String: Int] = [:]
    /// Erreurs déjà revues (tous jours confondus), pour en proposer de nouvelles.
    var reviewed: Set<String> = []
}

/// Coach personnel : diagnostic tiré des parties analysées par Stockfish, et séance du jour.
/// Méthode et seuils : docs/ARCHITECTURE.md, « Coach ».
@Observable
final class CoachStore {
    /// Nombre de parties récentes prises en compte.
    static let window = 10
    /// Une partie plus courte que dix coups par camp n'apprend rien au coach.
    static let minimumPlies = 20

    enum Batch: Equatable {
        case idle
        case running(game: Int, of: Int, position: Int, positions: Int)
        case failed
    }

    private(set) var report = CoachReport(games: [])
    /// Erreurs rejouables, classées : celles de la faiblesse principale d'abord.
    private(set) var exercises: [MistakeExercise] = []
    /// Parties récentes pas encore analysées.
    private(set) var pending: [SavedGame] = []
    private(set) var batch = Batch.idle
    private(set) var today: CoachDay

    @ObservationIgnored private let store: GameStore
    @ObservationIgnored private let training: TrainingStore
    @ObservationIgnored private let url: URL
    @ObservationIgnored private var task: Task<Void, Never>?
    /// Appelé pour chaque partie dont l'analyse vient d'aboutir.
    @ObservationIgnored var onAnalysis: () -> Void = {}

    init(store: GameStore, training: TrainingStore, directory: URL? = nil) {
        self.store = store
        self.training = training
        let base = directory ?? URL.applicationSupportDirectory.appending(path: "ChessArena", directoryHint: .isDirectory)
        try? FileManager.default.createDirectory(at: base, withIntermediateDirectories: true)
        url = base.appending(path: "coach.json")
        let saved = (try? Data(contentsOf: url)).flatMap { try? JSONDecoder().decode(CoachDay.self, from: $0) }
        today = saved ?? CoachDay(day: -1, plan: TrainingPlan(report: CoachReport(games: []), progress: TrainingProgress(), day: 0, reviewableErrors: 0))
        refresh()
    }

    /// Parties dont le coach peut tirer quelque chose : jouées par le joueur, terminées, assez longues.
    private var eligible: [SavedGame] {
        Array(store.games.lazy.filter { $0.setup.mode != .local && $0.outcome != nil && $0.plyCount >= Self.minimumPlies }.prefix(Self.window))
    }

    /// Relit les analyses en cache, refait le diagnostic et, si la séance du jour n'est pas entamée, le programme.
    func refresh() {
        var samples: [CoachGame] = []
        var sources: [String: (record: SavedGame, game: Game, analysis: GameAnalysis)] = [:]
        var waiting: [SavedGame] = []
        for record in eligible {
            guard let parsed = try? Game.parse(pgn: record.pgn),
                  let analysis = AnalysisCache.load(record.id), analysis.evaluations.count == parsed.game.moves.count + 1,
                  let result = record.humanResult
            else {
                waiting.append(record)
                continue
            }
            let id = record.id.uuidString
            samples.append(CoachGame(
                id: id, game: parsed.game, player: record.setup.humanColor,
                result: result == .win ? .win : result == .loss ? .loss : .draw,
                evaluations: analysis.evaluations, bestMoves: analysis.lines.map(\.first),
                moveTimes: record.moveTimes, initialSeconds: record.setup.timeControl.map { Double($0.initialSeconds) }
            ))
            sources[id] = (record, parsed.game, analysis)
        }
        pending = waiting
        report = CoachReport(games: samples)

        // Les erreurs qui illustrent la faiblesse principale passent en premier.
        var order = report.weaknesses.first?.examples ?? []
        let seen = Set(order)
        order += report.errors.filter { !seen.contains($0) }
        exercises = order.compactMap { reference in
            guard let source = sources[reference.gameID], reference.ply < source.game.moves.count,
                  let best = source.analysis.lines[reference.ply].first
            else { return nil }
            let position = source.game.position(atPly: reference.ply)
            guard let move = Move(uci: best), position.isLegal(move) else { return nil }
            return MistakeExercise(
                record: source.record, ply: reference.ply, fen: position.fen, player: source.record.setup.humanColor,
                playedSAN: frenchSAN(source.game.moves[reference.ply].san), best: best,
                engineLine: source.analysis.lines[reference.ply],
                before: source.analysis.evaluations[reference.ply], after: source.analysis.evaluations[reference.ply + 1],
                depth: source.analysis.depth
            )
        }
        rollDay()
    }

    private func rollDay() {
        let day = EngagementStore.dayNumber()
        let fresh = TrainingPlan(report: report, progress: training.progress, day: day, reviewableErrors: exercises.count)
        // Une séance entamée ne change plus dans la journée : le joueur finit ce qu'il a commencé.
        let started = today.progress.values.contains { $0 > 0 } || completedLesson(in: today.plan)
        // Sauf si elle ne peut plus être finie : l'historique a été effacé et il n'y a plus d'erreur à rejouer.
        let stuck = exercises.isEmpty && today.plan.steps.contains { step in
            if case .mistakes = step.activity { !isDone(step) } else { false }
        }
        if today.day != day {
            today = CoachDay(day: day, plan: fresh, reviewed: today.reviewed)
            save()
        } else if (!started || stuck) && today.plan != fresh {
            // Le même jour, ce qui a déjà été fait sur une étape conservée reste acquis.
            let kept = today.progress.filter { entry in fresh.steps.contains { $0.id == entry.key } }
            today = CoachDay(day: day, plan: fresh, progress: kept, reviewed: today.reviewed)
            save()
        }
    }

    private func completedLesson(in plan: TrainingPlan) -> Bool {
        plan.steps.contains { step in
            if case .lesson(let id) = step.activity { training.progress.completedLessons.contains(id) } else { false }
        }
    }

    // MARK: - Séance du jour

    func target(of step: PlanStep) -> Int {
        switch step.activity {
        case .mistakes(let count), .puzzles(_, let count): count
        case .lesson: 1
        }
    }

    func progress(of step: PlanStep) -> Int {
        if case .lesson(let id) = step.activity { return training.progress.completedLessons.contains(id) ? 1 : 0 }
        return min(today.progress[step.id] ?? 0, target(of: step))
    }

    func isDone(_ step: PlanStep) -> Bool { progress(of: step) >= target(of: step) }
    var isSessionDone: Bool { today.plan.steps.allSatisfy(isDone) }

    func advance(_ step: PlanStep) {
        guard today.plan.steps.contains(step), !isDone(step) else { return }
        today.progress[step.id, default: 0] += 1
        save()
    }

    /// Erreurs proposées pour l'étape du jour : d'abord celles qui n'ont jamais été revues.
    func exercises(for count: Int) -> [MistakeExercise] {
        let fresh = exercises.filter { !today.reviewed.contains($0.id) }
        return Array((fresh + exercises.filter { today.reviewed.contains($0.id) }).prefix(count))
    }

    func markReviewed(_ exercise: MistakeExercise) {
        if today.reviewed.insert(exercise.id).inserted { save() }
    }

    private func save() {
        try? JSONEncoder().encode(today).write(to: url, options: .atomic)
    }

    // MARK: - Analyse en série

    /// Analyse les parties récentes qui ne l'ont pas encore été, l'une après l'autre.
    func analyzePending() {
        guard task == nil, !pending.isEmpty else { return }
        let queue = pending
        batch = .running(game: 1, of: queue.count, position: 0, positions: 1)
        task = Task {
            defer { task = nil }
            for (index, record) in queue.enumerated() {
                guard let parsed = try? Game.parse(pgn: record.pgn) else { continue }
                let positions = parsed.game.moves.count + 1
                let result = await GameAnalysis.compute(parsed.game) { [weak self] done in
                    self?.batch = .running(game: index + 1, of: queue.count, position: done, positions: positions)
                }
                switch result {
                case .success(let analysis):
                    AnalysisCache.save(analysis, for: record.id)
                    onAnalysis()
                    refresh()
                case .failure(.cancelled):
                    batch = .idle
                    return
                case .failure(.engine):
                    batch = .failed
                    return
                }
            }
            batch = .idle
        }
    }

    func cancelAnalysis() {
        task?.cancel()
    }
}

extension WeaknessKind {
    var title: String {
        switch self {
        case .hangingPieces: String(localized: "Tu laisses des pièces en prise")
        case .missedTactics: String(localized: "Tu passes à côté de gains tactiques")
        case .kingSafety: String(localized: "Ton roi reste trop longtemps au centre")
        case .conversion: String(localized: "Tu ne convertis pas tes positions gagnantes")
        case .opening: String(localized: "L'ouverture te coûte cher")
        case .middlegame: String(localized: "Le milieu de partie te coûte cher")
        case .endgame: String(localized: "Les finales te coûtent cher")
        case .pawnEndings: String(localized: "Les finales de pions te posent problème")
        case .hastyErrors: String(localized: "Tu joues trop vite aux moments critiques")
        case .openingTime: String(localized: "Tu dépenses trop de temps en début de partie")
        }
    }

    /// Nom court, pour dire ce qu'une étape du programme travaille.
    var shortName: String {
        switch self {
        case .hangingPieces: String(localized: "pièces en prise")
        case .missedTactics: String(localized: "gains tactiques manqués")
        case .kingSafety: String(localized: "sécurité du roi")
        case .conversion: String(localized: "conclusion des positions gagnantes")
        case .opening: String(localized: "ouverture")
        case .middlegame: String(localized: "milieu de partie")
        case .endgame: String(localized: "finales")
        case .pawnEndings: String(localized: "finales de pions")
        case .hastyErrors: String(localized: "coups précipités")
        case .openingTime: String(localized: "gestion du temps")
        }
    }

    var symbol: String {
        switch self {
        case .hangingPieces: "exclamationmark.shield"
        case .missedTactics: "scope"
        case .kingSafety: "crown"
        case .conversion: "flag.checkered"
        case .opening: "book"
        case .middlegame: "square.grid.3x3"
        case .endgame, .pawnEndings: "hourglass.bottomhalf.filled"
        case .hastyErrors: "hare"
        case .openingTime: "timer"
        }
    }

    /// Conseil pratique, formulé à partir de ce que la mesure établit, sans rien y ajouter.
    var advice: String {
        switch self {
        case .hangingPieces: String(localized: "Avant de lâcher une pièce, regarde chaque pièce adverse qui peut prendre au coup suivant.")
        case .missedTactics: String(localized: "À chaque coup, passe en revue les échecs et les prises possibles avant de choisir.")
        case .kingSafety: String(localized: "Développe tes pièces mineures et roque avant d'ouvrir le centre.")
        case .conversion: String(localized: "Avec l'avantage, simplifie : échange des pièces et garde ton roi à l'abri.")
        case .opening: String(localized: "Occupe le centre, sors cavaliers et fous, ne joue pas deux fois la même pièce.")
        case .middlegame: String(localized: "Vérifie ce que menace le dernier coup adverse avant de lancer ton propre plan.")
        case .endgame, .pawnEndings: String(localized: "En finale, le roi est une pièce d'attaque : amène-le vers le centre et vers les pions.")
        case .hastyErrors: String(localized: "Quand la position se tend, prends au moins quelques secondes pour vérifier ton coup.")
        case .openingTime: String(localized: "Joue les coups de développement naturels plus vite et garde ton temps pour le milieu de partie.")
        }
    }
}

extension Weakness {
    /// Constat chiffré, tiré des parties et de l'analyse de Stockfish.
    func evidence(averageLoss: Double?) -> String {
        let percent = { (value: Double) in (value * 100).formatted(.number.precision(.fractionLength(1))) }
        switch kind {
        case .hangingPieces:
            return String(localized: "\(occurrences) fois en \(sample) parties, le premier choix de Stockfish a pris aussitôt une pièce que ton coup laissait mal défendue.")
        case .missedTactics:
            return String(localized: "\(occurrences) fois en \(sample) parties, le premier choix de Stockfish gagnait une pièce ou gardait un mat forcé, et tu as joué autre chose.")
        case .kingSafety:
            let base = String(localized: "Dans \(occurrences) parties sur \(sample), tu n'avais pas roqué au 12e coup.")
            return examples.isEmpty ? base : base + " " + String(localized: "Erreurs suivies d'un échec immédiat sur ce roi : \(examples.count).")
        case .conversion:
            return String(localized: "Stockfish te donnait une position gagnante dans \(sample) parties ; tu n'en as pas gagné \(occurrences).")
        case .opening, .middlegame, .endgame:
            return String(localized: "Tu y perds en moyenne \(percent(measure ?? 0)) % d'espérance de gain par coup, contre \(percent(averageLoss ?? 0)) % sur l'ensemble (\(sample) coups, dont \(occurrences) erreurs).")
        case .pawnEndings:
            return String(localized: "\(occurrences) erreurs en \(sample) coups joués dans des finales de pions.")
        case .hastyErrors:
            return String(localized: "\(occurrences) de tes \(sample) erreurs chronométrées ont été jouées en moins de 3 secondes.")
        case .openingTime:
            return String(localized: "En moyenne \(percent(measure ?? 0)) % de ton temps initial part dans les dix premiers coups (\(sample) parties avec pendule).")
        }
    }
}
