import Charts
import ChessCore
import SwiftUI

/// Résultat d'une analyse : courbe d'évaluation, commentaire du coup affiché, bilan et coups clés.
struct AnalysisPanel: View {
    let game: Game
    let analysis: GameAnalysis
    let setup: GameSetup
    @Binding var ply: Int
    /// Ramène l'échiquier à l'écran après un saut vers un coup clé.
    let showBoard: () -> Void

    var body: some View {
        let review = analysis.review(of: game)
        VStack(alignment: .leading, spacing: 12) {
            VStack(alignment: .leading, spacing: 8) {
                HStack {
                    Text("Courbe d'évaluation").font(.arenaHeadline)
                    Spacer()
                    Text(verbatim: analysis.evaluations[ply].label)
                        .font(.subheadline.weight(.semibold).monospacedDigit())
                        .foregroundStyle(Theme.textSecondary)
                }
                EvaluationChart(analysis: analysis, keyMoments: review.keyMoments(), ply: $ply)
                    .frame(height: 130)
                Text("Au-dessus de zéro : avantage aux Blancs, en pions. Touche la courbe pour aller à un coup.")
                    .font(.caption)
                    .foregroundStyle(Theme.textSecondary)
            }
            .card()

            moveCard(review)
            summaryCard(review)
            keyMomentsCard(review)

            Text("Analyse de \(analysis.engineName) à la profondeur \(analysis.depth). Les variantes sont celles du moteur, sans ajout.")
                .font(.caption)
                .foregroundStyle(Theme.textSecondary)
        }
        .foregroundStyle(Theme.textPrimary)
    }

    // MARK: - Coup affiché

    @ViewBuilder
    private func moveCard(_ review: GameReview) -> some View {
        if ply > 0 {
            let index = ply - 1
            let move = review.moves[index]
            let played = frenchSAN(game.moves[index].san)
            let line = engineLine(at: index)
            VStack(alignment: .leading, spacing: 6) {
                Label {
                    Text("\(moveNumber(index)) \(played) — \(move.quality.title)").font(.arenaHeadline)
                } icon: {
                    Image(systemName: move.quality.symbol).foregroundStyle(move.quality.color)
                }
                if move.isBest {
                    Text("C'est le premier choix de Stockfish.")
                } else if let best = line.first {
                    Text("Stockfish préférait \(best).")
                    if line.count > 1 {
                        Text("Variante du moteur : \(line.joined(separator: " "))")
                            .foregroundStyle(Theme.textSecondary)
                    }
                }
            }
            .font(.subheadline)
            .frame(maxWidth: .infinity, alignment: .leading)
            .card()
        }
    }

    private func moveNumber(_ index: Int) -> String {
        let first = game.initialPosition.fullmoveNumber
        let whiteStarts = game.initialPosition.sideToMove == .white
        let offset = whiteStarts ? index : index + 1
        return "\(first + offset / 2)\(offset % 2 == 0 ? "." : "…")"
    }

    /// Variante du moteur pour la position précédant le coup `index`, en notation française.
    private func engineLine(at index: Int) -> [String] {
        var replay = Game(position: game.position(atPly: index))
        var line: [String] = []
        for uci in analysis.lines[index].prefix(5) {
            guard let move = Move(uci: uci), let step = try? replay.play(move) else { break }
            line.append(frenchSAN(step.san))
        }
        return line
    }

    // MARK: - Bilan

    private func summaryCard(_ review: GameReview) -> some View {
        let white = review.summary(for: .white), black = review.summary(for: .black)
        return VStack(alignment: .leading, spacing: 10) {
            Text("Bilan").font(.arenaHeadline)
            Grid(alignment: .leading, horizontalSpacing: 12, verticalSpacing: 8) {
                GridRow {
                    Text("")
                    Text(verbatim: setup.whiteName).lineLimit(1).gridColumnAlignment(.trailing)
                    Text(verbatim: setup.blackName).lineLimit(1).gridColumnAlignment(.trailing)
                }
                .font(.caption.weight(.semibold))
                .foregroundStyle(Theme.textSecondary)
                GridRow {
                    Text("Perte moyenne par coup (centipions)")
                    Text(verbatim: loss(white)).monospacedDigit()
                    Text(verbatim: loss(black)).monospacedDigit()
                }
                Divider().overlay(Theme.border)
                ForEach(MoveQuality.allCases, id: \.self) { quality in
                    GridRow {
                        Label {
                            Text(quality.title)
                        } icon: {
                            Image(systemName: quality.symbol).foregroundStyle(quality.color)
                        }
                        Text(verbatim: "\(white.count(quality))").monospacedDigit()
                        Text(verbatim: "\(black.count(quality))").monospacedDigit()
                    }
                }
            }
            .font(.subheadline)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .card()
    }

    private func loss(_ summary: SideSummary) -> String {
        summary.averageCentipawnLoss.map { $0.formatted(.number.precision(.fractionLength(0))) } ?? "–"
    }

    // MARK: - Coups clés

    private func keyMomentsCard(_ review: GameReview) -> some View {
        let moments = review.keyMoments()
        return VStack(alignment: .leading, spacing: 10) {
            Text("Coups clés").font(.arenaHeadline)
            if moments.isEmpty {
                Text("Aucune erreur marquante dans cette partie.")
                    .font(.subheadline)
                    .foregroundStyle(Theme.textSecondary)
            }
            ForEach(moments, id: \.ply) { moment in
                Button {
                    ply = moment.ply + 1
                    showBoard()
                } label: {
                    HStack(spacing: 10) {
                        Image(systemName: moment.quality.symbol).foregroundStyle(moment.quality.color)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(verbatim: "\(moveNumber(moment.ply)) \(frenchSAN(game.moves[moment.ply].san))")
                                .font(.subheadline.weight(.semibold))
                            Text("\(moment.quality.title) de \(setup.name(of: moment.mover)) · \(analysis.evaluations[moment.ply].label) → \(analysis.evaluations[moment.ply + 1].label)")
                                .font(.caption)
                                .foregroundStyle(Theme.textSecondary)
                        }
                        Spacer()
                        Image(systemName: "chevron.right").font(.caption).foregroundStyle(Theme.textSecondary)
                    }
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .card()
    }
}

/// Évaluation au fil de la partie, en pions du point de vue des Blancs, bornée à ±10.
private struct EvaluationChart: View {
    let analysis: GameAnalysis
    let keyMoments: [MoveReview]
    @Binding var ply: Int

    private func pawns(_ index: Int) -> Double {
        Double(analysis.evaluations[index].centipawns(limit: 1000)) / 100
    }

    var body: some View {
        let last = analysis.evaluations.count - 1
        Chart {
            ForEach(0...last, id: \.self) { index in
                AreaMark(x: .value("Demi-coup", index), y: .value("Évaluation", pawns(index)))
                    .foregroundStyle(Theme.textSecondary.opacity(0.18))
                LineMark(x: .value("Demi-coup", index), y: .value("Évaluation", pawns(index)))
                    .lineStyle(StrokeStyle(lineWidth: 2, lineJoin: .round))
                    .foregroundStyle(Theme.textPrimary)
            }
            RuleMark(y: .value("Égalité", 0))
                .lineStyle(StrokeStyle(lineWidth: 1))
                .foregroundStyle(Theme.border)
            RuleMark(x: .value("Position affichée", ply))
                .lineStyle(StrokeStyle(lineWidth: 1.5))
                .foregroundStyle(Theme.emerald)
            ForEach(keyMoments, id: \.ply) { moment in
                PointMark(x: .value("Demi-coup", moment.ply + 1), y: .value("Évaluation", pawns(moment.ply + 1)))
                    .symbolSize(70)
                    .foregroundStyle(moment.quality.color)
            }
        }
        .chartYScale(domain: -10...10)
        .chartXScale(domain: 0...max(1, last))
        .chartYAxis {
            AxisMarks(position: .leading, values: [-10, -5, 0, 5, 10]) { value in
                AxisGridLine().foregroundStyle(Theme.border.opacity(0.6))
                AxisValueLabel {
                    if let pawns = value.as(Int.self) {
                        Text(verbatim: pawns > 0 ? "+\(pawns)" : "\(pawns)").foregroundStyle(Theme.textSecondary)
                    }
                }
            }
        }
        .chartXAxis {
            AxisMarks(values: Array(stride(from: 0, through: last, by: last > 80 ? 40 : 20))) { value in
                AxisValueLabel {
                    if let index = value.as(Int.self) {
                        Text(verbatim: "\(index / 2)").foregroundStyle(Theme.textSecondary)
                    }
                }
            }
        }
        .chartOverlay { proxy in
            GeometryReader { geometry in
                Rectangle()
                    .fill(.clear)
                    .contentShape(Rectangle())
                    .gesture(
                        SpatialTapGesture().onEnded { select($0.location.x, proxy: proxy, geometry: geometry, last: last) }
                            .simultaneously(with: DragGesture(minimumDistance: 12).onChanged {
                                select($0.location.x, proxy: proxy, geometry: geometry, last: last)
                            })
                    )
            }
        }
        .accessibilityLabel(Text("Courbe d'évaluation de la partie"))
        .accessibilityValue(Text(verbatim: analysis.evaluations[ply].label))
    }

    private func select(_ x: CGFloat, proxy: ChartProxy, geometry: GeometryProxy, last: Int) {
        guard let frame = proxy.plotFrame, let value: Double = proxy.value(atX: x - geometry[frame].origin.x) else { return }
        ply = min(last, max(0, Int(value.rounded())))
    }
}
