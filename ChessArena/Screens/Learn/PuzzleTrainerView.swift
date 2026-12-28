import ChessCore
import SwiftUI

/// Entraînement tactique : problèmes vérifiés par Stockfish, proposés selon le niveau du joueur.
struct PuzzleTrainerView: View {
    @Environment(TrainingStore.self) private var training
    @State private var theme: PuzzleTheme?
    @State private var puzzle: Puzzle?

    var body: some View {
        ScrollView {
            VStack(spacing: 12) {
                header
                if let puzzle {
                    PuzzleSolveView(puzzle: puzzle) { next(after: puzzle) }
                        .id(puzzle.id)
                } else {
                    ContentUnavailableView("Aucun problème", systemImage: "puzzlepiece", description: Text("Le recueil de problèmes est vide."))
                }
            }
            .padding(12)
        }
        .arenaBackground()
        .navigationTitle("Problèmes tactiques")
        .navigationBarTitleDisplayMode(.inline)
        .onAppear {
            if puzzle == nil { next(after: nil) }
        }
        .onChange(of: theme) { next(after: nil) }
    }

    private var header: some View {
        let pool = training.puzzles.filter { theme == nil || $0.theme == theme }
        let solved = pool.count { training.progress.solved.contains($0.id) }
        return HStack {
            Menu {
                Picker("Thème", selection: $theme) {
                    Text("Tous les thèmes").tag(PuzzleTheme?.none)
                    ForEach(PuzzleTheme.allCases, id: \.self) { Text($0.title).tag(PuzzleTheme?.some($0)) }
                }
            } label: {
                Label(theme?.title ?? String(localized: "Tous les thèmes"), systemImage: "line.3.horizontal.decrease.circle")
                    .font(.subheadline.weight(.semibold))
            }
            Spacer()
            Text("\(solved) / \(pool.count) résolus · niveau \(training.progress.level)")
                .font(.footnote.monospacedDigit())
                .foregroundStyle(Theme.textSecondary)
        }
    }

    private func next(after current: Puzzle?) {
        puzzle = training.progress.nextPuzzle(in: training.puzzles, theme: theme, after: current?.id)
    }
}

struct PuzzleSolveView: View {
    let puzzle: Puzzle
    /// Appelé une fois, quand le problème est résolu ou sa solution affichée.
    var onRecorded: () -> Void = {}
    let onNext: () -> Void

    @Environment(AppModel.self) private var model
    @Environment(TrainingStore.self) private var training
    @State private var player: LinePlayer?
    @State private var recorded = false
    @State private var solvedBefore = false

    var body: some View {
        VStack(spacing: 12) {
            if let player {
                VStack(alignment: .leading, spacing: 4) {
                    Text(verbatim: prompt(player)).font(.arenaHeadline).foregroundStyle(Theme.textPrimary)
                    HStack(spacing: 4) {
                        Text(puzzle.theme.title)
                        Text(verbatim: "·")
                        Text("Difficulté \(puzzle.level) sur 5")
                        if solvedBefore {
                            Text(verbatim: "·")
                            Label("Déjà résolu", systemImage: "checkmark.circle.fill").foregroundStyle(Theme.emerald)
                        }
                    }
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
                    if player.status == .solved || player.solutionShown {
                        Button("Problème suivant", action: onNext).buttonStyle(PrimaryButtonStyle())
                    } else {
                        Button("Indice") { player.showHint() }.buttonStyle(SecondaryButtonStyle())
                        Button("Solution") {
                            player.showSolution()
                            record(.revealed)
                        }
                        .buttonStyle(SecondaryButtonStyle())
                        Button("Passer", action: onNext).buttonStyle(SecondaryButtonStyle())
                    }
                }
                Text("Solution calculée et vérifiée par Stockfish 17.1. La difficulté est une estimation d'après la longueur de la solution, pas un classement Elo.")
                    .font(.caption)
                    .foregroundStyle(Theme.textSecondary)
            }
        }
        .onAppear {
            guard player == nil else { return }
            solvedBefore = training.progress.solved.contains(puzzle.id)
            player = LinePlayer(line: puzzle.line)
        }
        .onChange(of: player?.status) {
            if player?.status == .solved { record(player?.usedHelp == true ? .withHelp : .firstTry) }
        }
    }

    private func record(_ result: TrainingProgress.PuzzleResult) {
        guard !recorded else { return }
        recorded = true
        training.record(puzzle, result: result)
        onRecorded()
    }

    private func prompt(_ player: LinePlayer) -> String {
        let side = player.solver.sideName
        if let length = puzzle.theme.mateLength {
            return length == 1
                ? String(localized: "\(side) jouent et font mat en 1 coup.")
                : String(localized: "\(side) jouent et font mat en \(length) coups.")
        }
        return player.solverMoveCount == 1
            ? String(localized: "\(side) jouent : trouve le coup gagnant.")
            : String(localized: "\(side) jouent : trouve les \(player.solverMoveCount) coups gagnants.")
    }

    @ViewBuilder
    private func status(_ player: LinePlayer) -> some View {
        Group {
            switch player.status {
            case .solved:
                Label(player.usedHelp ? "Résolu." : "Résolu du premier coup !", systemImage: "checkmark.circle.fill")
                    .foregroundStyle(Theme.emerald)
            case .wrong:
                Label("Ce n'est pas le bon coup. Réessaie.", systemImage: "xmark.circle.fill")
                    .foregroundStyle(Theme.danger)
            case .replying:
                Label("Bien joué, continue.", systemImage: "checkmark.circle").foregroundStyle(Theme.emerald)
            case .waiting:
                if player.arrow != nil {
                    Label("La flèche montre le coup de Stockfish. Joue-le pour continuer, ou passe au suivant.", systemImage: "lightbulb.fill")
                        .foregroundStyle(Theme.gold)
                } else if player.solvedMoveCount > 0 {
                    Label("Bien joué, continue : coup \(player.solvedMoveCount + 1) sur \(player.solverMoveCount).", systemImage: "checkmark.circle")
                        .foregroundStyle(Theme.emerald)
                } else {
                    Label("À toi de jouer.", systemImage: "hand.point.up.left.fill").foregroundStyle(Theme.textSecondary)
                }
            }
        }
        .font(.subheadline.weight(.semibold))
        .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
        .padding(.horizontal, 12)
        .background(Theme.surface, in: RoundedRectangle(cornerRadius: Theme.radiusSmall))
        .accessibilityAddTraits(.updatesFrequently)
    }
}
