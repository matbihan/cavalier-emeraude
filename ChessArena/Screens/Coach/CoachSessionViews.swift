import ChessCore
import SwiftUI

/// Étape « rejoue tes erreurs » : retrouver, dans ses propres parties, le coup que Stockfish préférait.
struct MistakeReviewView: View {
    let step: PlanStep
    /// Erreurs proposées à l'ouverture de l'écran.
    let proposed: [MistakeExercise]

    @Environment(CoachStore.self) private var coach
    @Environment(\.dismiss) private var dismiss
    /// Liste figée pour la durée de l'écran : revoir une erreur change l'ordre des propositions du coach.
    @State private var session: [MistakeExercise]?
    @State private var index = 0

    init(step: PlanStep, exercises: [MistakeExercise]) {
        self.step = step
        proposed = exercises
    }

    var body: some View {
        let exercises = session ?? proposed
        ScrollView {
            VStack(spacing: 12) {
                if index < exercises.count {
                    let exercise = exercises[index]
                    ProgressView(value: Double(index), total: Double(exercises.count))
                        .tint(Theme.emerald)
                        .accessibilityLabel(Text("Erreur \(index + 1) sur \(exercises.count)"))
                    MistakeSolveView(exercise: exercise, isLast: index == exercises.count - 1) {
                        coach.markReviewed(exercise)
                        coach.advance(step)
                    } onNext: {
                        index += 1
                    }
                    .id(exercise.id)
                } else {
                    StepDoneView(
                        title: "Erreurs revues",
                        text: exercises.isEmpty
                            ? "Aucune erreur à rejouer pour l'instant."
                            : "Tu as revu \(exercises.count) position(s) tirée(s) de tes parties."
                    ) { dismiss() }
                }
            }
            .padding(12)
        }
        .arenaBackground()
        .navigationTitle("Tes erreurs")
        .navigationBarTitleDisplayMode(.inline)
        .onAppear {
            if session == nil { session = proposed }
        }
    }
}

private struct MistakeSolveView: View {
    let exercise: MistakeExercise
    let isLast: Bool
    let onReviewed: () -> Void
    let onNext: () -> Void

    @Environment(AppModel.self) private var model
    @State private var player: LinePlayer?
    @State private var reviewed = false

    var body: some View {
        VStack(spacing: 12) {
            if let player {
                VStack(alignment: .leading, spacing: 4) {
                    Text("Contre \(exercise.opponentName), \(exercise.moveNumber)e coup")
                        .font(.arenaHeadline)
                        .foregroundStyle(Theme.textPrimary)
                    Text("Tu as joué \(exercise.playedSAN) : l'évaluation est passée de \(exercise.before.label) à \(exercise.after.label). \(player.solver.sideName) jouent : retrouve le coup que Stockfish préférait.")
                        .font(.footnote)
                        .foregroundStyle(Theme.textSecondary)
                }
                .frame(maxWidth: .infinity, alignment: .leading)

                BoardView(
                    position: player.position, bottomColor: player.solver, lastMove: player.lastMove,
                    interactiveColor: player.interactiveColor, hint: player.arrow,
                    marks: player.hintSquare.map { [$0] } ?? [],
                    onMove: { player.play($0, feedback: model.feedback) }
                )

                status(player)

                HStack(spacing: 8) {
                    if finished(player) {
                        Button(isLast ? "Terminer" : "Erreur suivante", action: onNext).buttonStyle(PrimaryButtonStyle())
                    } else {
                        Button("Indice") { player.showHint() }.buttonStyle(SecondaryButtonStyle())
                        Button("Solution") {
                            player.showSolution()
                            markReviewed()
                        }
                        .buttonStyle(SecondaryButtonStyle())
                    }
                }
                if finished(player) {
                    VStack(alignment: .leading, spacing: 4) {
                        Text("Variante de Stockfish").font(.footnote.weight(.semibold)).foregroundStyle(Theme.textPrimary)
                        Text(verbatim: lineText).font(.footnote.monospaced()).foregroundStyle(Theme.textPrimary)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .card(padding: 12)
                }
                Text("Coup et variante calculés par Stockfish 17.1 à profondeur \(exercise.depth), tels qu'enregistrés dans l'analyse de ta partie. Seul son premier choix est accepté ici : d'autres coups peuvent être presque aussi bons.")
                    .font(.caption)
                    .foregroundStyle(Theme.textSecondary)
            }
        }
        .onAppear {
            if player == nil { player = LinePlayer(line: TrainingLine(fen: exercise.fen, moves: [exercise.best])) }
        }
        .onChange(of: player?.status) {
            if player?.status == .solved { markReviewed() }
        }
    }

    private func finished(_ player: LinePlayer) -> Bool {
        player.status == .solved || player.solutionShown
    }

    private func markReviewed() {
        guard !reviewed else { return }
        reviewed = true
        onReviewed()
    }

    /// Variante du moteur en notation française, rejouée sur la position pour n'afficher que des coups légaux.
    private var lineText: String {
        guard let start = try? Position(fen: exercise.fen) else { return "" }
        var game = Game(position: start)
        var parts: [String] = []
        for uci in exercise.engineLine {
            guard let move = Move(uci: uci), let played = try? game.play(move) else { break }
            parts.append(frenchSAN(played.san))
        }
        return parts.joined(separator: " ")
    }

    @ViewBuilder
    private func status(_ player: LinePlayer) -> some View {
        Group {
            if player.status == .solved {
                Label(player.usedHelp ? "C'est le coup de Stockfish." : "C'est le coup de Stockfish, trouvé du premier coup !", systemImage: "checkmark.circle.fill")
                    .foregroundStyle(Theme.emerald)
            } else if player.arrow != nil {
                Label("La flèche montre le premier choix de Stockfish.", systemImage: "lightbulb.fill").foregroundStyle(Theme.gold)
            } else if player.status == .wrong {
                Label("Ce n'est pas le premier choix de Stockfish. Réessaie.", systemImage: "xmark.circle.fill")
                    .foregroundStyle(Theme.danger)
            } else {
                Label("À toi de jouer.", systemImage: "hand.point.up.left.fill").foregroundStyle(Theme.textSecondary)
            }
        }
        .font(.subheadline.weight(.semibold))
        .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
        .padding(.horizontal, 12)
        .background(Theme.surface, in: RoundedRectangle(cornerRadius: Theme.radiusSmall))
        .accessibilityAddTraits(.updatesFrequently)
    }
}

/// Étape « problèmes » de la séance : un nombre fixé de problèmes du thème choisi par le coach.
struct CoachPuzzlesView: View {
    let step: PlanStep
    let theme: PuzzleTheme?

    @Environment(CoachStore.self) private var coach
    @Environment(TrainingStore.self) private var training
    @Environment(\.dismiss) private var dismiss
    @State private var puzzle: Puzzle?
    @State private var showDone = false

    var body: some View {
        let target = coach.target(of: step)
        let progress = coach.progress(of: step)
        ScrollView {
            VStack(spacing: 12) {
                if showDone || (puzzle == nil && coach.isDone(step)) {
                    StepDoneView(title: "Problèmes terminés", text: "Tu as travaillé \(target) problèmes aujourd'hui.") { dismiss() }
                } else if let puzzle {
                    ProgressView(value: Double(progress), total: Double(target)) {
                        Text("\(progress) / \(target) · \(theme?.title ?? String(localized: "Tous les thèmes")) · niveau \(training.progress.level)")
                            .font(.footnote.monospacedDigit())
                            .foregroundStyle(Theme.textSecondary)
                    }
                    .tint(Theme.emerald)
                    PuzzleSolveView(puzzle: puzzle, onRecorded: { coach.advance(step) }) {
                        if coach.isDone(step) { showDone = true } else { next(after: puzzle) }
                    }
                    .id(puzzle.id)
                } else {
                    ContentUnavailableView("Aucun problème", systemImage: "puzzlepiece", description: Text("Le recueil de problèmes est vide."))
                }
            }
            .padding(12)
        }
        .arenaBackground()
        .navigationTitle("Problèmes du jour")
        .navigationBarTitleDisplayMode(.inline)
        .onAppear {
            if puzzle == nil, !coach.isDone(step) { next(after: nil) }
        }
    }

    private func next(after current: Puzzle?) {
        puzzle = training.progress.nextPuzzle(in: training.puzzles, theme: theme, after: current?.id)
    }
}

private struct StepDoneView: View {
    let title: LocalizedStringKey
    let text: LocalizedStringKey
    let onBack: () -> Void

    var body: some View {
        VStack(spacing: 14) {
            Image(systemName: "checkmark.seal.fill").font(.system(size: 56)).foregroundStyle(Theme.emerald)
            Text(title).font(.arenaTitle).foregroundStyle(Theme.textPrimary)
            Text(text).font(.subheadline).foregroundStyle(Theme.textSecondary).multilineTextAlignment(.center)
            Button("Retour à la séance", action: onBack).buttonStyle(PrimaryButtonStyle())
        }
        .padding(.top, 40)
    }
}
