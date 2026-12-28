import ChessCore
import SwiftUI

/// Leçon interactive : explications illustrées et exercices à résoudre sur l'échiquier.
struct LessonView: View {
    let lesson: Lesson

    @Environment(TrainingStore.self) private var training
    @Environment(\.dismiss) private var dismiss
    @State private var index = 0
    @State private var finished = false

    var body: some View {
        ScrollView {
            VStack(spacing: 12) {
                if finished {
                    completion
                } else {
                    ProgressView(value: Double(index), total: Double(lesson.steps.count))
                        .tint(Theme.emerald)
                        .accessibilityLabel(Text("Étape \(index + 1) sur \(lesson.steps.count)"))
                    LessonStepView(step: lesson.steps[index], isLast: index == lesson.steps.count - 1) {
                        if index == lesson.steps.count - 1 {
                            training.complete(lesson)
                            finished = true
                        } else {
                            index += 1
                        }
                    }
                    .id(index)
                    if index > 0 {
                        Button("Étape précédente") { index -= 1 }
                            .font(.footnote)
                            .foregroundStyle(Theme.textSecondary)
                    }
                }
            }
            .padding(12)
        }
        .arenaBackground()
        .navigationTitle(lesson.title)
        .navigationBarTitleDisplayMode(.inline)
    }

    private var completion: some View {
        VStack(spacing: 14) {
            Image(systemName: "checkmark.seal.fill").font(.system(size: 56)).foregroundStyle(Theme.emerald)
            Text("Leçon terminée").font(.arenaTitle).foregroundStyle(Theme.textPrimary)
            Text(verbatim: lesson.summary)
                .font(.subheadline)
                .foregroundStyle(Theme.textSecondary)
                .multilineTextAlignment(.center)
            Button("Retour") { dismiss() }.buttonStyle(PrimaryButtonStyle())
            Button("Revoir la leçon") {
                index = 0
                finished = false
            }
            .buttonStyle(SecondaryButtonStyle())
        }
        .padding(.top, 40)
    }
}

private struct LessonStepView: View {
    let step: LessonStep
    let isLast: Bool
    let onContinue: () -> Void

    @Environment(AppModel.self) private var model
    @State private var player: LinePlayer?
    @State private var showHint = false

    var body: some View {
        VStack(spacing: 12) {
            board
            Text(verbatim: step.text)
                .font(.body)
                .foregroundStyle(Theme.textPrimary)
                .frame(maxWidth: .infinity, alignment: .leading)
                .card()

            if let player {
                exerciseStatus(player)
            }

            let ready = player == nil || player?.status == .solved
            Button(isLast ? "Terminer la leçon" : "Continuer", action: onContinue)
                .buttonStyle(PrimaryButtonStyle())
                .disabled(!ready)
                .opacity(ready ? 1 : 0.45)
        }
        .onAppear {
            if player == nil, let exercise = step.exercise { player = LinePlayer(line: exercise) }
        }
    }

    @ViewBuilder
    private var board: some View {
        let marks = Set(step.marks.compactMap { Square($0) })
        if let player {
            BoardView(
                position: player.position, bottomColor: player.solver, lastMove: player.lastMove,
                interactiveColor: player.interactiveColor, hint: player.arrow,
                marks: player.lastMove == nil ? marks : [],
                onMove: { player.play($0, feedback: model.feedback) }
            )
        } else if let position = try? Position(fen: step.fen) {
            BoardView(position: position, hint: step.arrow.flatMap { Move(uci: $0) }, marks: marks)
        }
    }

    @ViewBuilder
    private func exerciseStatus(_ player: LinePlayer) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            switch player.status {
            case .solved:
                Label(step.success ?? String(localized: "Exact !"), systemImage: "checkmark.circle.fill")
                    .foregroundStyle(Theme.emerald)
            case .wrong:
                Label("Ce n'est pas le coup attendu. Réessaie.", systemImage: "xmark.circle.fill")
                    .foregroundStyle(Theme.danger)
            case .replying:
                Label("Bien joué, continue.", systemImage: "checkmark.circle").foregroundStyle(Theme.emerald)
            case .waiting:
                if player.solvedMoveCount > 0 {
                    Label("Bien joué, continue.", systemImage: "checkmark.circle").foregroundStyle(Theme.emerald)
                } else {
                    Label("À toi : joue le coup sur l'échiquier.", systemImage: "hand.point.up.left.fill")
                        .foregroundStyle(Theme.textSecondary)
                }
            }
            if player.status != .solved {
                if showHint, let hint = step.hint {
                    Text(verbatim: hint).font(.footnote).foregroundStyle(Theme.gold)
                }
                HStack(spacing: 16) {
                    if step.hint != nil, !showHint {
                        Button("Indice") { showHint = true }
                    }
                    Button("Voir la solution") { player.showSolution() }
                }
                .font(.footnote.weight(.semibold))
            }
        }
        .font(.subheadline.weight(.semibold))
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(12)
        .background(Theme.surface, in: RoundedRectangle(cornerRadius: Theme.radiusSmall))
    }
}
