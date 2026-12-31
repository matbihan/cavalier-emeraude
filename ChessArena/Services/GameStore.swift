import ChessCore
import Foundation
import Observation
import os

/// Statistiques locales calculées à partir de l'historique.
struct LocalStats {
    var total = 0
    var wins = 0
    var losses = 0
    var draws = 0
    var winsAsWhite = 0
    var gamesAsWhite = 0
    var winsAsBlack = 0
    var gamesAsBlack = 0
    /// Victoires consécutives contre l'ordinateur, en partant de la partie la plus récente.
    var winStreak = 0

    var winRate: Double? {
        let decided = wins + losses + draws
        return decided == 0 ? nil : Double(wins) / Double(decided)
    }
}

/// Historique local des parties et partie en cours, stockés en JSON dans Application Support.
@Observable
final class GameStore {
    private(set) var games: [SavedGame] = []
    private(set) var current: GameSnapshot?
    /// Appelé une fois par partie nouvellement archivée.
    @ObservationIgnored var onArchive: (SavedGame) -> Void = { _ in }
    /// Appelé après la suppression, par le joueur, d'une ou de toutes les parties.
    @ObservationIgnored var onDelete: ([SavedGame]) -> Void = { _ in }

    private let directory: URL
    private let logger = Logger(subsystem: "fr.matthieu-lebihan.echecs", category: "GameStore")

    private var gamesURL: URL { directory.appending(path: "games.json") }
    private var currentURL: URL { directory.appending(path: "current.json") }

    init(directory: URL? = nil) {
        let base = directory ?? URL.applicationSupportDirectory.appending(path: "ChessArena", directoryHint: .isDirectory)
        self.directory = base
        try? FileManager.default.createDirectory(at: base, withIntermediateDirectories: true)
        games = load([SavedGame].self, from: gamesURL) ?? []
        current = load(GameSnapshot.self, from: currentURL)
    }

    private func load<T: Decodable>(_ type: T.Type, from url: URL) -> T? {
        guard let data = try? Data(contentsOf: url) else { return nil }
        do {
            return try Self.decoder.decode(type, from: data)
        } catch {
            logger.error("Lecture impossible de \(url.lastPathComponent, privacy: .public) : \(error.localizedDescription, privacy: .public)")
            return nil
        }
    }

    private func write<T: Encodable>(_ value: T, to url: URL) {
        do {
            try Self.encoder.encode(value).write(to: url, options: .atomic)
        } catch {
            logger.error("Écriture impossible de \(url.lastPathComponent, privacy: .public) : \(error.localizedDescription, privacy: .public)")
        }
    }

    private static let encoder: JSONEncoder = {
        let encoder = JSONEncoder()
        encoder.dateEncodingStrategy = .iso8601
        return encoder
    }()

    private static let decoder: JSONDecoder = {
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        return decoder
    }()

    // MARK: - Partie en cours

    func saveCurrent(_ snapshot: GameSnapshot) {
        current = snapshot
        write(snapshot, to: currentURL)
    }

    func clearCurrent() {
        current = nil
        try? FileManager.default.removeItem(at: currentURL)
    }

    // MARK: - Historique

    /// Archive une partie terminée et efface la partie en cours correspondante.
    func archive(_ record: SavedGame) {
        let isNew = !games.contains { $0.id == record.id }
        games.removeAll { $0.id == record.id }
        games.insert(record, at: 0)
        write(games, to: gamesURL)
        if current?.record.id == record.id { clearCurrent() }
        if isNew { onArchive(record) }
    }

    func delete(_ id: SavedGame.ID) {
        let removed = games.filter { $0.id == id }
        games.removeAll { $0.id == id }
        write(games, to: gamesURL)
        AnalysisCache.remove(id)
        onDelete(removed)
    }

    func deleteAll() {
        let removed = games
        clear()
        onDelete(removed)
    }

    // MARK: - Synchronisation

    /// Vide l'historique sans le signaler comme une suppression du joueur (changement de compte).
    func clear() {
        games = []
        write(games, to: gamesURL)
        AnalysisCache.removeAll()
    }

    /// Reporte ce qui a changé sur les autres appareils : ni annonce de fin de partie, ni suppression à transmettre.
    func merge(added: [SavedGame], removed: Set<String>) {
        guard !added.isEmpty || !removed.isEmpty else { return }
        for game in games where removed.contains(game.syncKey) { AnalysisCache.remove(game.id) }
        games = (games.filter { !removed.contains($0.syncKey) } + added)
            .sorted { ($0.endedAt ?? $0.startedAt) > ($1.endedAt ?? $1.startedAt) }
        write(games, to: gamesURL)
    }

    // MARK: - Statistiques

    var stats: LocalStats {
        var stats = LocalStats()
        stats.total = games.count
        var streakOpen = true
        for game in games {
            // Les parties en ligne ont leurs propres statistiques, tenues par le serveur.
            guard case .ai = game.setup.mode, let result = game.humanResult else { continue }
            let asWhite = game.setup.humanColor == .white
            if asWhite { stats.gamesAsWhite += 1 } else { stats.gamesAsBlack += 1 }
            switch result {
            case .win:
                stats.wins += 1
                if asWhite { stats.winsAsWhite += 1 } else { stats.winsAsBlack += 1 }
                if streakOpen { stats.winStreak += 1 }
            case .loss:
                stats.losses += 1
                streakOpen = false
            case .draw:
                stats.draws += 1
                streakOpen = false
            }
        }
        return stats
    }

    /// Nombre de parties terminées pour chacun des 7 jours de la semaine en cours (lundi → dimanche).
    func gamesPerDayThisWeek(now: Date = .now, calendar: Calendar = .current) -> [Int] {
        var calendar = calendar
        calendar.firstWeekday = 2
        guard let week = calendar.dateInterval(of: .weekOfYear, for: now) else { return Array(repeating: 0, count: 7) }
        var counts = Array(repeating: 0, count: 7)
        for game in games {
            guard let end = game.endedAt, week.contains(end) else { continue }
            let day = calendar.dateComponents([.day], from: week.start, to: end).day ?? 0
            if (0..<7).contains(day) { counts[day] += 1 }
        }
        return counts
    }
}
