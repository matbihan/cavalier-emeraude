import Charts
import SwiftUI

/// Statistiques détaillées : résultats par couleur, cadence, adversaire et ouverture, évolution par semaine.
struct StatsView: View {
    @Environment(GameStore.self) private var store
    @Environment(AccountModel.self) private var account
    @State private var scope = DetailedStats.Scope.all
    @State private var stats: DetailedStats?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Theme.spacing) {
                Picker("Parties prises en compte", selection: $scope) {
                    Text("Toutes").tag(DetailedStats.Scope.all)
                    Text("Ordinateur").tag(DetailedStats.Scope.computer)
                    Text("En ligne").tag(DetailedStats.Scope.online)
                }
                .pickerStyle(.segmented)

                if account.user != nil, scope != .computer {
                    OnlineRatingCard()
                }

                if let stats {
                    if stats.overall.total == 0 {
                        ContentUnavailableView(
                            "Pas encore de partie", systemImage: "chart.bar",
                            description: Text("Termine une partie contre l'ordinateur ou en ligne pour voir tes statistiques.")
                        )
                    } else {
                        overview(stats)
                        evolution(stats)
                        groupCard("Par couleur", [
                            StatsGroup(name: String(localized: "Avec les Blancs"), tally: stats.asWhite),
                            StatsGroup(name: String(localized: "Avec les Noirs"), tally: stats.asBlack),
                        ])
                        groupCard("Par cadence", stats.byCadence)
                        groupCard("Par ouverture", stats.byOpening)
                        groupCard("Par adversaire", stats.byOpponent)
                        Text("Statistiques calculées sur cet appareil à partir de l'historique local ; seule la courbe du classement en ligne vient du serveur. Les parties à deux sur le même appareil ne sont pas comptées.")
                            .font(.caption)
                            .foregroundStyle(Theme.textSecondary)
                    }
                } else {
                    ProgressView().frame(maxWidth: .infinity)
                }
            }
            .padding(Theme.spacing)
        }
        .arenaBackground()
        .navigationTitle("Statistiques")
        .navigationBarTitleDisplayMode(.inline)
        .task(id: StatsKey(scope: scope, count: store.games.count)) {
            let games = store.games, scope = scope
            stats = await Self.compute(games: games, scope: scope)
        }
    }

    private struct StatsKey: Equatable {
        var scope: DetailedStats.Scope
        var count: Int
    }

    /// La relecture des PGN (pour les ouvertures) se fait hors du fil principal.
    @concurrent
    private nonisolated static func compute(games: [SavedGame], scope: DetailedStats.Scope) async -> DetailedStats {
        DetailedStats(games: games, scope: scope)
    }

    // MARK: - Vue d'ensemble

    private func overview(_ stats: DetailedStats) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                number("\(stats.overall.total)", "Parties")
                number(percent(stats.overall.winRate), "Victoires")
                number(stats.averageMoves.map { $0.formatted(.number.precision(.fractionLength(0))) } ?? "–", "Coups par partie")
            }
            ResultBar(tally: stats.overall).frame(height: 10)
            ResultLegend(tally: stats.overall)
        }
        .card()
    }

    private func number(_ value: String, _ title: LocalizedStringKey) -> some View {
        VStack(spacing: 2) {
            Text(verbatim: value).font(.arenaNumber).foregroundStyle(Theme.textPrimary)
            Text(title).font(.caption).foregroundStyle(Theme.textSecondary)
        }
        .frame(maxWidth: .infinity)
    }

    private func percent(_ rate: Double?) -> String {
        rate.map { $0.formatted(.percent.precision(.fractionLength(0))) } ?? "–"
    }

    // MARK: - Évolution

    private func evolution(_ stats: DetailedStats) -> some View {
        let series: [(key: String, color: Color, value: (ResultTally) -> Int)] = [
            (String(localized: "Victoires"), Theme.emerald, { $0.wins }),
            (String(localized: "Nulles"), Theme.textSecondary, { $0.draws }),
            (String(localized: "Défaites"), Theme.danger, { $0.losses }),
        ]
        return VStack(alignment: .leading, spacing: 10) {
            Text("Évolution sur huit semaines").font(.arenaHeadline).foregroundStyle(Theme.textPrimary)
            Chart {
                ForEach(stats.weeks) { week in
                    ForEach(series, id: \.key) { item in
                        BarMark(
                            x: .value("Semaine", week.start.formatted(.dateTime.day(.twoDigits).month(.twoDigits))),
                            y: .value("Parties", item.value(week.tally)),
                            width: .ratio(0.6)
                        )
                        .foregroundStyle(by: .value("Résultat", item.key))
                    }
                }
            }
            .chartForegroundStyleScale(domain: series.map(\.key), range: series.map(\.color))
            .chartXAxis {
                AxisMarks { _ in AxisValueLabel() }
            }
            .chartYAxis {
                AxisMarks(position: .leading) { _ in
                    AxisGridLine().foregroundStyle(Theme.border.opacity(0.6))
                    AxisValueLabel()
                }
            }
            .chartYScale(domain: 0...max(4, stats.weeks.map(\.tally.total).max() ?? 0))
            .frame(height: 170)
            .accessibilityLabel(Text("Résultats par semaine sur huit semaines"))
            Text("Parties terminées par semaine (lundi indiqué), selon le résultat.")
                .font(.caption)
                .foregroundStyle(Theme.textSecondary)
        }
        .card()
    }

    // MARK: - Répartitions

    private func groupCard(_ title: LocalizedStringKey, _ groups: [StatsGroup]) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(title).font(.arenaHeadline).foregroundStyle(Theme.textPrimary)
            ForEach(groups.prefix(8)) { group in
                VStack(alignment: .leading, spacing: 5) {
                    HStack {
                        Text(verbatim: group.name).font(.subheadline).foregroundStyle(Theme.textPrimary).lineLimit(1)
                        Spacer()
                        Text("\(group.tally.wins) V · \(group.tally.draws) N · \(group.tally.losses) D")
                            .font(.caption.monospacedDigit())
                            .foregroundStyle(Theme.textSecondary)
                    }
                    ResultBar(tally: group.tally).frame(height: 6)
                }
                .accessibilityElement(children: .combine)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .card()
    }
}

/// Barre de proportion victoires / nulles / défaites.
private struct ResultBar: View {
    let tally: ResultTally

    var body: some View {
        GeometryReader { proxy in
            let parts = [(tally.wins, Theme.emerald), (tally.draws, Theme.textSecondary), (tally.losses, Theme.danger)].filter { $0.0 > 0 }
            let gap: CGFloat = 2
            let available = proxy.size.width - gap * CGFloat(max(0, parts.count - 1))
            HStack(spacing: gap) {
                ForEach(parts.indices, id: \.self) { index in
                    RoundedRectangle(cornerRadius: 3)
                        .fill(parts[index].1)
                        .frame(width: max(0, available * CGFloat(parts[index].0) / CGFloat(max(1, tally.total))))
                }
            }
        }
        .accessibilityHidden(true)
    }
}

private struct ResultLegend: View {
    let tally: ResultTally

    var body: some View {
        HStack(spacing: 14) {
            item(Theme.emerald, "Victoires", tally.wins)
            item(Theme.textSecondary, "Nulles", tally.draws)
            item(Theme.danger, "Défaites", tally.losses)
        }
        .font(.caption)
        .foregroundStyle(Theme.textSecondary)
    }

    private func item(_ color: Color, _ title: LocalizedStringKey, _ count: Int) -> some View {
        HStack(spacing: 5) {
            Circle().fill(color).frame(width: 8, height: 8)
            Text(title)
            Text(verbatim: "\(count)").monospacedDigit().foregroundStyle(Theme.textPrimary)
        }
    }
}
