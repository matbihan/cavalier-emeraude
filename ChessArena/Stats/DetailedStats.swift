import ChessCore
import Foundation

/// Décompte de résultats du point de vue du joueur.
nonisolated struct ResultTally: Equatable, Sendable {
    var wins = 0
    var draws = 0
    var losses = 0

    var total: Int { wins + draws + losses }
    var winRate: Double? { total == 0 ? nil : Double(wins) / Double(total) }

    mutating func add(_ result: HumanResult) {
        switch result {
        case .win: wins += 1
        case .draw: draws += 1
        case .loss: losses += 1
        }
    }
}

nonisolated struct StatsGroup: Identifiable, Equatable, Sendable {
    var name: String
    var tally: ResultTally
    var id: String { name }
}

nonisolated struct WeekTally: Identifiable, Equatable, Sendable {
    var start: Date
    var tally: ResultTally
    var id: Date { start }
}

/// Statistiques détaillées, calculées sur l'appareil à partir de l'historique des parties
/// contre l'ordinateur et en ligne (les parties à deux sur le même appareil n'ont pas de « joueur »).
nonisolated struct DetailedStats: Equatable, Sendable {
    enum Scope: String, CaseIterable, Identifiable, Sendable {
        case all, computer, online
        var id: Self { self }
    }

    static let weekCount = 8

    var overall = ResultTally()
    var asWhite = ResultTally()
    var asBlack = ResultTally()
    var byCadence: [StatsGroup] = []
    var byOpponent: [StatsGroup] = []
    var byOpening: [StatsGroup] = []
    /// Les huit dernières semaines, de la plus ancienne à la semaine en cours.
    var weeks: [WeekTally] = []
    /// Longueur moyenne des parties, en coups complets.
    var averageMoves: Double?

    init(games: [SavedGame], scope: Scope, now: Date = .now, calendar: Calendar = .current) {
        var calendar = calendar
        calendar.firstWeekday = 2
        let thisWeek = calendar.dateInterval(of: .weekOfYear, for: now)?.start ?? now
        weeks = (0..<Self.weekCount).reversed().compactMap { back in
            calendar.date(byAdding: .weekOfYear, value: -back, to: thisWeek).map { WeekTally(start: $0, tally: ResultTally()) }
        }

        var cadences: [String: ResultTally] = [:], opponents: [String: ResultTally] = [:], openings: [String: ResultTally] = [:]
        var plies = 0
        for game in games {
            guard let result = game.humanResult else { continue }
            switch (scope, game.setup.mode) {
            case (.computer, .online), (.online, .ai): continue
            default: break
            }
            overall.add(result)
            if game.setup.humanColor == .white { asWhite.add(result) } else { asBlack.add(result) }
            plies += game.plyCount

            let cadence = game.setup.timeControl.map { $0.daysPerMove == nil ? $0.category.frenchName : String(localized: "Correspondance") } ?? String(localized: "Sans pendule")
            cadences[cadence, default: ResultTally()].add(result)
            opponents[game.setup.name(of: game.setup.humanColor.opposite), default: ResultTally()].add(result)

            let opening = (try? Game.parse(pgn: game.pgn)).flatMap { OpeningBook.name(for: $0.game) }
            openings[opening ?? String(localized: "Autre ouverture"), default: ResultTally()].add(result)

            if let end = game.endedAt, let index = weeks.lastIndex(where: { $0.start <= end }),
               end < (calendar.date(byAdding: .weekOfYear, value: 1, to: weeks[index].start) ?? end) {
                weeks[index].tally.add(result)
            }
        }
        let sorted = { (groups: [String: ResultTally]) in
            groups.map { StatsGroup(name: $0.key, tally: $0.value) }
                .sorted { ($0.tally.total, $1.name) > ($1.tally.total, $0.name) }
        }
        byCadence = sorted(cadences)
        byOpponent = sorted(opponents)
        byOpening = sorted(openings)
        averageMoves = overall.total == 0 ? nil : Double(plies) / 2 / Double(overall.total)
    }
}
