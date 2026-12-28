import ChessCore
import SwiftUI

/// Relecture coup par coup d'une partie de l'historique, avec export PGN.
struct ReplayView: View {
    let record: SavedGame
    /// Demi-coup affiché à l'ouverture ; par défaut, la position finale.
    var initialPly: Int?

    @Environment(AppModel.self) private var model
    @State private var game: Game?
    @State private var ply = 0
    @State private var flipped = false
    @State private var analyzer = GameAnalyzer()

    var body: some View {
        ScrollViewReader { scroll in
        ScrollView {
        VStack(spacing: 12) {
            if let game {
                let position = game.position(atPly: ply)
                let bottom: PieceColor = (record.setup.opponent != nil ? record.setup.humanColor : .white)
                let orientation = flipped ? bottom.opposite : bottom

                playerLine(orientation.opposite, game: game).id("top")
                BoardView(position: position, bottomColor: orientation, lastMove: ply > 0 ? game.moves[ply - 1].move : nil)
                playerLine(orientation, game: game)

                MoveListView(moves: game.moves, firstMoveNumber: game.initialPosition.fullmoveNumber, currentPly: ply) { ply = $0 }

                HStack(spacing: 8) {
                    navButton("backward.end.fill", label: "Début", disabled: ply == 0) { ply = 0 }
                    navButton("chevron.backward", label: "Coup précédent", disabled: ply == 0) { ply -= 1 }
                    navButton("chevron.forward", label: "Coup suivant", disabled: ply == game.moves.count) { ply += 1 }
                    navButton("forward.end.fill", label: "Fin", disabled: ply == game.moves.count) { ply = game.moves.count }
                }

                if let outcome = record.outcome {
                    Text("\(outcome.title) \(outcome.reasonText)")
                        .font(.footnote)
                        .foregroundStyle(Theme.textSecondary)
                        .multilineTextAlignment(.center)
                }
                analysisSection(game) {
                    withAnimation(Theme.quick) { scroll.scrollTo("top", anchor: .top) }
                }
            } else {
                ContentUnavailableView("Partie illisible", systemImage: "exclamationmark.triangle", description: Text("Le PGN enregistré n'a pas pu être relu."))
            }
        }
        .padding(12)
        }
        }
        .arenaBackground()
        .onDisappear { analyzer.cancel() }
        .navigationTitle("Relecture")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button {
                    flipped.toggle()
                } label: {
                    Image(systemName: "arrow.up.arrow.down")
                }
                .accessibilityLabel(Text("Retourner l'échiquier"))
            }
            ToolbarItem(placement: .topBarTrailing) {
                ShareLink(item: record.pgn, preview: SharePreview("\(record.setup.whiteName) – \(record.setup.blackName).pgn")) {
                    Image(systemName: "square.and.arrow.up")
                }
                .accessibilityLabel(Text("Exporter au format PGN"))
            }
        }
        .task {
            guard game == nil, let parsed = try? Game.parse(pgn: record.pgn) else { return }
            var loaded = parsed.game
            loaded.restoreOutcome(record.outcome)
            game = loaded
            ply = min(initialPly ?? loaded.moves.count, loaded.moves.count)
            analyzer.loadCached(record.id, expectedPositions: loaded.moves.count + 1)
            analyzer.onFinished = { model.noteAnalysisCompleted() }
        }
    }

    @ViewBuilder
    private func analysisSection(_ game: Game, showBoard: @escaping () -> Void) -> some View {
        if let analysis = analyzer.analysis {
            AnalysisPanel(game: game, analysis: analysis, setup: record.setup, ply: $ply, showBoard: showBoard)
        } else if case .running(let done, let total) = analyzer.phase {
            VStack(alignment: .leading, spacing: 8) {
                ProgressView(value: Double(done), total: Double(total)) {
                    Text("Analyse en cours… position \(done) sur \(total)")
                        .font(.subheadline)
                        .foregroundStyle(Theme.textPrimary)
                }
                .tint(Theme.emerald)
                Button("Arrêter l'analyse") { analyzer.cancel() }
                    .font(.footnote)
                    .foregroundStyle(Theme.textSecondary)
            }
            .card()
        } else if !game.moves.isEmpty {
            VStack(spacing: 8) {
                Button {
                    analyzer.start(game: game, id: record.id)
                } label: {
                    Label("Analyser la partie", systemImage: "chart.xyaxis.line")
                }
                .buttonStyle(PrimaryButtonStyle())
                if analyzer.phase == .failed {
                    Text("Le moteur n'a pas répondu. Réessaie.")
                        .font(.footnote)
                        .foregroundStyle(Theme.danger)
                }
                Text("Stockfish évalue chaque position sur ton appareil : courbe d'évaluation, qualité des coups et coups clés.")
                    .font(.caption)
                    .foregroundStyle(Theme.textSecondary)
                    .multilineTextAlignment(.center)
            }
        }
    }

    private func playerLine(_ color: PieceColor, game: Game) -> some View {
        let position = game.position(atPly: ply)
        let advantage = position.material(of: color) - position.material(of: color.opposite)
        return HStack {
            Circle()
                .fill(color == .white ? Color.white : Color.black)
                .overlay(Circle().strokeBorder(Theme.border))
                .frame(width: 14, height: 14)
            Text(record.setup.name(of: color))
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(Theme.textPrimary)
            if advantage > 0 {
                Text("+\(advantage)").font(.caption.weight(.bold)).foregroundStyle(Theme.gold)
            }
            Spacer()
        }
        .padding(.horizontal, 4)
    }

    private func navButton(_ symbol: String, label: LocalizedStringKey, disabled: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: symbol)
        }
        .buttonStyle(SecondaryButtonStyle())
        .disabled(disabled)
        .accessibilityLabel(Text(label))
    }
}
