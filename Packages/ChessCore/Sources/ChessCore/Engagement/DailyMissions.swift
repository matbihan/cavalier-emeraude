/// Ce que le joueur vient de faire, compté pour les missions du jour.
public enum EngagementEvent: Sendable, Equatable {
    case gameFinished(won: Bool)
    case puzzleSolved(firstTry: Bool)
    case lessonCompleted
    case analysisCompleted
}

public struct Mission: Sendable, Equatable, Identifiable, Codable {
    public enum Kind: String, Sendable, Codable, CaseIterable {
        case playGame, winGame, solvePuzzles, firstTryPuzzles, completeLesson, analyseGame
    }

    public let kind: Kind
    public let target: Int

    public var id: String { kind.rawValue }

    public init(_ kind: Kind, _ target: Int) {
        self.kind = kind
        self.target = target
    }
}

public enum DailyMissions {
    /// Trois missions par jour : une de jeu, une de tactique, une d'étude. Le choix ne dépend que du jour,
    /// toutes sont réalisables hors connexion.
    public static func missions(forDay day: Int) -> [Mission] {
        let play: [Mission] = [Mission(.playGame, 1), Mission(.winGame, 1), Mission(.playGame, 2)]
        let tactics: [Mission] = [Mission(.solvePuzzles, 3), Mission(.firstTryPuzzles, 2), Mission(.solvePuzzles, 5)]
        let study: [Mission] = [Mission(.completeLesson, 1), Mission(.analyseGame, 1)]
        let index = ((day % 6) + 6) % 6
        return [play[index % 3], tactics[(index / 2 + index) % 3], study[index % 2]]
    }
}

/// Avancement des missions et compteurs durables de l'engagement. Le « jour » est un numéro de jour
/// calendaire fourni par l'appelant, ce qui rend la logique testable sans horloge.
public struct EngagementState: Codable, Sendable, Equatable {
    public private(set) var day: Int
    public private(set) var counters: [String: Int] = [:]
    /// Jours où les trois missions ont été accomplies.
    public private(set) var perfectDays: Set<Int> = []
    public private(set) var analyses = 0
    /// Tournois terminés auxquels le joueur a participé.
    public private(set) var tournaments: Set<String> = []
    /// Succès déjà annoncés au joueur, avec le jour de leur obtention.
    public private(set) var unlocked: [String: Int] = [:]
    /// Compteurs du jour et analyses des autres appareils du joueur ; `nil` sans synchronisation.
    public private(set) var otherCounters: [String: Int]?
    public private(set) var otherAnalyses: Int?

    public init(day: Int) {
        self.day = day
    }

    public var missions: [Mission] { DailyMissions.missions(forDay: day) }

    public func progress(of mission: Mission) -> Int {
        min(mission.target, (counters[mission.kind.rawValue] ?? 0) + (otherCounters?[mission.kind.rawValue] ?? 0))
    }

    public func isDone(_ mission: Mission) -> Bool {
        progress(of: mission) >= mission.target
    }

    /// Analyses menées sur tous les appareils du joueur.
    public var totalAnalyses: Int { analyses + (otherAnalyses ?? 0) }

    public var allDone: Bool { missions.allSatisfy(isDone) }

    /// Jours parfaits consécutifs jusqu'à aujourd'hui (ou hier si la journée n'est pas finie).
    public var perfectStreak: Int {
        var cursor = perfectDays.contains(day) ? day : day - 1
        var streak = 0
        while perfectDays.contains(cursor) {
            streak += 1
            cursor -= 1
        }
        return streak
    }

    /// Passe au jour indiqué : les compteurs du jour repartent de zéro.
    public mutating func roll(to newDay: Int) {
        guard newDay != day else { return }
        day = newDay
        counters = [:]
        otherCounters = nil
    }

    public mutating func record(_ event: EngagementEvent, day today: Int) {
        roll(to: today)
        func add(_ kind: Mission.Kind) { counters[kind.rawValue, default: 0] += 1 }
        switch event {
        case .gameFinished(let won):
            add(.playGame)
            if won { add(.winGame) }
        case .puzzleSolved(let firstTry):
            add(.solvePuzzles)
            if firstTry { add(.firstTryPuzzles) }
        case .lessonCompleted:
            add(.completeLesson)
        case .analysisCompleted:
            add(.analyseGame)
            analyses += 1
        }
        if allDone { perfectDays.insert(day) }
    }

    public mutating func noteTournament(_ id: String) {
        tournaments.insert(id)
    }

    /// Enregistre les succès nouvellement obtenus et les renvoie, dans l'ordre du catalogue.
    public mutating func unlockNew(for record: PlayerRecord) -> [Achievement] {
        let fresh = Achievement.all.filter { unlocked[$0.id] == nil && $0.isUnlocked(record) }
        for achievement in fresh { unlocked[achievement.id] = day }
        return fresh
    }

    // MARK: - Synchronisation (docs/SYNCHRONISATION.md)

    /// Ce que cet appareil envoie : ses propres compteurs, sans ceux des autres.
    public var syncValue: SyncRequest.Engagement {
        SyncRequest.Engagement(perfectDays: perfectDays.sorted(), tournaments: tournaments.sorted(), unlocked: unlocked, analyses: analyses, counters: counters)
    }

    /// Ajoute la progression du compte. Un succès garde la date la plus ancienne ; ceux venus d'un autre appareil
    /// ne seront pas annoncés une seconde fois.
    /// - Parameter requestDay: jour de la question posée au serveur, auquel se rapportent les compteurs rendus.
    public mutating func merge(_ remote: SyncResponse.Engagement, requestDay: Int) {
        perfectDays.formUnion(remote.perfectDays)
        tournaments.formUnion(remote.tournaments)
        unlocked.merge(remote.unlocked) { min($0, $1) }
        otherAnalyses = remote.otherAnalyses
        if requestDay == day { otherCounters = remote.otherCounters }
        if allDone { perfectDays.insert(day) }
    }

    /// Fait siens les compteurs des autres appareils, quand la progression quitte son compte.
    public mutating func absorbOthers() {
        analyses = totalAnalyses
        counters.merge(otherCounters ?? [:]) { $0 + $1 }
        otherAnalyses = nil
        otherCounters = nil
    }
}
