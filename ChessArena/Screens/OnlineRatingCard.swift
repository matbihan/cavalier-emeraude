import Charts
import ChessCore
import SwiftUI

/// Évolution du classement en ligne, partie classée après partie classée, pour une cadence.
struct OnlineRatingCard: View {
    @Environment(AccountModel.self) private var account

    @State private var category = TimeControl.Category.blitz
    @State private var didPickDefault = false
    @State private var history: RatingHistory?
    @State private var failure: String?
    @State private var selectedGame: Int?

    private var selectedPoint: RatingHistory.Point? {
        guard let selectedGame else { return nil }
        return history?.points.first { $0.games == selectedGame }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Classement en ligne").font(.arenaHeadline).foregroundStyle(Theme.textPrimary)
            Picker("Cadence", selection: $category) {
                ForEach(TimeControl.Category.allCases, id: \.self) { category in
                    Text(category.frenchName).tag(category)
                }
            }
            .pickerStyle(.segmented)

            if let history, history.category == category.rawValue {
                if history.points.isEmpty {
                    Text("Aucune partie classée dans cette cadence pour l'instant.")
                        .font(.subheadline)
                        .foregroundStyle(Theme.textSecondary)
                        .frame(maxWidth: .infinity, minHeight: 60, alignment: .leading)
                } else {
                    summary(history)
                    chart(history)
                    Text("Classement après chaque partie classée. Touche la courbe pour lire une valeur.")
                        .font(.caption)
                        .foregroundStyle(Theme.textSecondary)
                }
            } else if let failure {
                HStack {
                    Text(verbatim: failure).font(.subheadline).foregroundStyle(Theme.textSecondary)
                    Spacer()
                    Button("Réessayer") { Task { await load() } }
                }
            } else {
                ProgressView().frame(maxWidth: .infinity, minHeight: 60)
            }
        }
        .card()
        .task(id: category) {
            if !didPickDefault {
                didPickDefault = true
                // Ouvre sur la cadence la plus jouée.
                let best = TimeControl.Category.allCases.max {
                    (account.user?.ratings[$0.rawValue]?.games ?? 0) < (account.user?.ratings[$1.rawValue]?.games ?? 0)
                }
                if let best, best != category, (account.user?.ratings[best.rawValue]?.games ?? 0) > 0 {
                    category = best
                    return
                }
            }
            await load()
        }
    }

    private func load() async {
        failure = nil
        selectedGame = nil
        do {
            history = try await account.ratingHistory(category: category.rawValue)
        } catch is CancellationError {
        } catch {
            history = nil
            failure = (error as? APIError)?.message ?? APIError.unreachable.message
        }
    }

    /// Valeur lue : le point touché, sinon le dernier.
    private func summary(_ history: RatingHistory) -> some View {
        let point = selectedPoint ?? history.points[history.points.count - 1]
        let index = history.points.firstIndex(of: point) ?? 0
        let previous = index > 0 ? history.points[index - 1].rating : history.initialRating
        let delta = point.rating - previous
        return HStack(alignment: .firstTextBaseline, spacing: 8) {
            Text(verbatim: "\(point.rating)").font(.arenaNumber).foregroundStyle(Theme.textPrimary)
            Text(verbatim: delta >= 0 ? "+\(delta)" : "−\(-delta)")
                .font(.subheadline.monospacedDigit())
                .foregroundStyle(Theme.textSecondary)
            Spacer()
            Text("Partie \(point.games) · \(point.date.formatted(date: .abbreviated, time: .omitted))")
                .font(.caption)
                .foregroundStyle(Theme.textSecondary)
        }
        .accessibilityElement(children: .combine)
    }

    private func chart(_ history: RatingHistory) -> some View {
        let ratings = history.points.map(\.rating) + [history.initialRating]
        let low = (ratings.min() ?? 1500) - 25, high = (ratings.max() ?? 1500) + 25
        let lastGame = history.points.last?.games ?? 1
        return Chart {
            // Point de départ : le classement initial, avant la première partie.
            LineMark(x: .value("Partie", 0), y: .value("Classement", history.initialRating))
                .foregroundStyle(Theme.emerald)
                .lineStyle(StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round))
            ForEach(history.points) { point in
                LineMark(x: .value("Partie", point.games), y: .value("Classement", point.rating))
                    .foregroundStyle(Theme.emerald)
                    .lineStyle(StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round))
            }
            if let selectedPoint {
                RuleMark(x: .value("Partie", selectedPoint.games))
                    .foregroundStyle(Theme.border)
                    .lineStyle(StrokeStyle(lineWidth: 1))
                PointMark(x: .value("Partie", selectedPoint.games), y: .value("Classement", selectedPoint.rating))
                    .foregroundStyle(Theme.emerald)
                    .symbolSize(70)
            } else if let last = history.points.last {
                PointMark(x: .value("Partie", last.games), y: .value("Classement", last.rating))
                    .foregroundStyle(Theme.emerald)
                    .symbolSize(50)
            }
        }
        .chartXScale(domain: 0...max(lastGame, 4), range: .plotDimension(endPadding: 8))
        .chartYScale(domain: low...high)
        .chartXAxis {
            AxisMarks(values: .automatic(desiredCount: 5)) { value in
                if let game = value.as(Int.self), game >= 0 {
                    AxisValueLabel { Text(verbatim: "\(game)") }
                }
            }
        }
        .chartYAxis {
            AxisMarks(position: .leading, values: .automatic(desiredCount: 4)) { _ in
                AxisGridLine().foregroundStyle(Theme.border.opacity(0.6))
                AxisValueLabel()
            }
        }
        // Un toucher fixe la lecture sur la partie la plus proche ; toucher la même partie revient à la dernière.
        .chartOverlay { proxy in
            GeometryReader { geometry in
                Rectangle().fill(.clear).contentShape(Rectangle())
                    .onTapGesture { location in
                        guard let frame = proxy.plotFrame, let game: Double = proxy.value(atX: location.x - geometry[frame].origin.x) else { return }
                        let nearest = history.points.min { abs(Double($0.games) - game) < abs(Double($1.games) - game) }?.games
                        selectedGame = nearest == selectedGame ? nil : nearest
                    }
            }
        }
        .frame(height: 170)
        .accessibilityLabel(Text("Évolution du classement \(category.frenchName) sur \(history.points.count) parties classées"))
    }
}
