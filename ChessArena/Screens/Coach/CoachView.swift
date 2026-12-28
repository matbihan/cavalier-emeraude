import ChessCore
import SwiftUI

/// Coach personnel : faiblesses relevées dans les parties analysées, et séance du jour.
struct CoachView: View {
    @Environment(CoachStore.self) private var coach
    @Environment(GameStore.self) private var store

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Theme.spacing) {
                summary
                analysisCard
                diagnosis
                program
                Text("Le diagnostic repose sur les \(CoachStore.window) dernières parties d'au moins dix coups, analysées par Stockfish 17.1 à profondeur \(GameAnalysis.searchDepth). Chaque constat est un décompte fait sur tes coups ; aucune variante n'est inventée. Sur peu de parties, il reste une indication, pas une certitude.")
                    .font(.caption)
                    .foregroundStyle(Theme.textSecondary)
            }
            .padding(Theme.spacing)
        }
        .arenaBackground()
        .navigationTitle("Coach")
        .navigationBarTitleDisplayMode(.inline)
        .onAppear { coach.refresh() }
        .onDisappear { coach.cancelAnalysis() }
    }

    // MARK: - Résumé et analyse

    private var summary: some View {
        let report = coach.report
        return HStack(spacing: 12) {
            stat("\(report.gameCount)", label: "parties analysées")
            stat("\(report.moveCount)", label: "coups étudiés")
            stat(report.averageLoss.map { ($0 * 100).formatted(.number.precision(.fractionLength(1))) + " %" } ?? "—", label: "perte par coup")
        }
        .card()
        .accessibilityElement(children: .combine)
    }

    private func stat(_ value: String, label: LocalizedStringKey) -> some View {
        VStack(spacing: 4) {
            Text(verbatim: value).font(.arenaNumber).foregroundStyle(Theme.textPrimary)
            Text(label).font(.caption).foregroundStyle(Theme.textSecondary).multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity)
    }

    @ViewBuilder
    private var analysisCard: some View {
        if case .running(let game, let total, let position, let positions) = coach.batch {
            VStack(alignment: .leading, spacing: 8) {
                ProgressView(value: Double(position), total: Double(max(positions, 1))) {
                    Text("Analyse de la partie \(game) sur \(total)… position \(position) sur \(positions)")
                        .font(.subheadline)
                        .foregroundStyle(Theme.textPrimary)
                }
                .tint(Theme.emerald)
                Button("Arrêter l'analyse") { coach.cancelAnalysis() }
                    .font(.footnote)
                    .foregroundStyle(Theme.textSecondary)
            }
            .card()
        } else if !coach.pending.isEmpty {
            VStack(alignment: .leading, spacing: 10) {
                Text(coach.pending.count == 1 ? "1 partie récente n'est pas encore analysée." : "\(coach.pending.count) parties récentes ne sont pas encore analysées.")
                    .font(.subheadline)
                    .foregroundStyle(Theme.textPrimary)
                Button {
                    coach.analyzePending()
                } label: {
                    Label(coach.pending.count == 1 ? "Analyser cette partie" : "Analyser ces \(coach.pending.count) parties", systemImage: "chart.xyaxis.line")
                }
                .buttonStyle(PrimaryButtonStyle())
                Text(coach.batch == .failed
                    ? "Le moteur n'a pas répondu. Réessaie."
                    : "Stockfish étudie chaque position sur l'appareil : compte quelques secondes à une minute par partie.")
                    .font(.caption)
                    .foregroundStyle(coach.batch == .failed ? Theme.danger : Theme.textSecondary)
            }
            .card()
        }
    }

    // MARK: - Diagnostic

    @ViewBuilder
    private var diagnosis: some View {
        let report = coach.report
        SectionTitle("Tes points faibles")
        if !report.isReliable {
            let missing = CoachReport.minimumGames - report.gameCount
            Label {
                Text(store.games.isEmpty
                    ? "Joue quelques parties contre l'ordinateur ou en ligne : le coach a besoin d'au moins \(CoachReport.minimumGames) parties analysées pour se prononcer."
                    : "Il manque \(missing) partie(s) analysée(s) : en dessous de \(CoachReport.minimumGames), le coach ne se prononce pas. Seules comptent les parties d'au moins dix coups contre l'ordinateur ou en ligne.")
            } icon: {
                Image(systemName: "hourglass").foregroundStyle(Theme.gold)
            }
            .font(.subheadline)
            .foregroundStyle(Theme.textPrimary)
            .card()
        } else if report.weaknesses.isEmpty {
            Label {
                Text("Aucune faiblesse ne ressort nettement de ces \(report.gameCount) parties. Le programme du jour reste un entraînement général.")
            } icon: {
                Image(systemName: "checkmark.seal.fill").foregroundStyle(Theme.emerald)
            }
            .font(.subheadline)
            .foregroundStyle(Theme.textPrimary)
            .card()
        } else {
            ForEach(report.weaknesses.prefix(3)) { weakness in
                WeaknessCard(weakness: weakness, averageLoss: report.averageLoss, exercises: coach.exercises)
            }
        }
        if report.gameCount > 0 { phases(report) }
    }

    private func phases(_ report: CoachReport) -> some View {
        let scale = max(report.lossByPhase.values.max() ?? 0, 0.01)
        return VStack(alignment: .leading, spacing: 10) {
            Text("Perte d'espérance de gain par coup").font(.subheadline.weight(.semibold)).foregroundStyle(Theme.textPrimary)
            ForEach(GamePhase.allCases, id: \.self) { phase in
                let loss = report.lossByPhase[phase]
                HStack(spacing: 10) {
                    Text(phase.title).font(.footnote).foregroundStyle(Theme.textSecondary).frame(width: 110, alignment: .leading)
                    GeometryReader { proxy in
                        Capsule().fill(Theme.surfaceRaised)
                            .overlay(alignment: .leading) {
                                Capsule().fill(Theme.emerald).frame(width: proxy.size.width * (loss ?? 0) / scale)
                            }
                    }
                    .frame(height: 8)
                    Text(verbatim: loss.map { ($0 * 100).formatted(.number.precision(.fractionLength(1))) + " %" } ?? "—")
                        .font(.footnote.monospacedDigit())
                        .foregroundStyle(Theme.textPrimary)
                        .frame(width: 54, alignment: .trailing)
                }
                .accessibilityElement(children: .combine)
            }
            Text("Ouverture : dix premiers coups. Finale : au plus une dame et une pièce mineure par camp. \(report.movesByPhase[.opening] ?? 0), \(report.movesByPhase[.middlegame] ?? 0) et \(report.movesByPhase[.endgame] ?? 0) coups étudiés.")
                .font(.caption)
                .foregroundStyle(Theme.textSecondary)
        }
        .card()
    }

    // MARK: - Programme

    @ViewBuilder
    private var program: some View {
        let plan = coach.today.plan
        HStack {
            SectionTitle("Séance du jour")
            Spacer()
            Text("\(plan.totalMinutes) min").font(.footnote.monospacedDigit()).foregroundStyle(Theme.textSecondary)
        }
        VStack(spacing: 10) {
            ForEach(plan.steps) { step in
                NavigationLink {
                    destination(step)
                } label: {
                    PlanStepRow(step: step, progress: coach.progress(of: step), target: coach.target(of: step))
                }
                .buttonStyle(.plain)
            }
        }
        Text(coach.isSessionDone
            ? "Séance terminée. Une nouvelle séance t'attend demain."
            : plan.isPersonalized
                ? "Programme construit à partir de tes points faibles ; il change quand ton diagnostic change."
                : "Programme général : il deviendra personnel dès que le coach aura relevé un point faible.")
            .font(.caption)
            .foregroundStyle(coach.isSessionDone ? Theme.emerald : Theme.textSecondary)
    }

    @ViewBuilder
    private func destination(_ step: PlanStep) -> some View {
        switch step.activity {
        case .mistakes(let count):
            // Séance entamée : seules les erreurs qui restent à revoir sont proposées.
            let left = count - coach.progress(of: step)
            MistakeReviewView(step: step, exercises: coach.exercises(for: left > 0 ? left : count))
        case .lesson(let id):
            if let lesson = LessonCatalog.lesson(id: id) { LessonView(lesson: lesson) }
        case .puzzles(let theme, _): CoachPuzzlesView(step: step, theme: theme)
        }
    }
}

extension GamePhase {
    var title: LocalizedStringKey {
        switch self {
        case .opening: "Ouverture"
        case .middlegame: "Milieu de partie"
        case .endgame: "Finale"
        }
    }
}

private struct WeaknessCard: View {
    let weakness: Weakness
    let averageLoss: Double?
    let exercises: [MistakeExercise]

    var body: some View {
        let examples = weakness.examples.prefix(3).compactMap { reference in
            exercises.first { $0.record.id.uuidString == reference.gameID && $0.ply == reference.ply }
        }
        VStack(alignment: .leading, spacing: 10) {
            Label {
                Text(verbatim: weakness.kind.title).font(.arenaHeadline).foregroundStyle(Theme.textPrimary)
            } icon: {
                Image(systemName: weakness.kind.symbol).foregroundStyle(Theme.gold)
            }
            Text(verbatim: weakness.evidence(averageLoss: averageLoss)).font(.subheadline).foregroundStyle(Theme.textPrimary)
            Text(verbatim: weakness.kind.advice).font(.footnote).foregroundStyle(Theme.textSecondary)
            ForEach(examples) { exercise in
                NavigationLink {
                    ReplayView(record: exercise.record, initialPly: exercise.ply + 1)
                } label: {
                    HStack {
                        Text("Contre \(exercise.opponentName), \(exercise.moveNumber)e coup : \(exercise.playedSAN)")
                            .font(.footnote)
                            .foregroundStyle(Theme.textPrimary)
                            .multilineTextAlignment(.leading)
                        Spacer(minLength: 4)
                        Image(systemName: "chevron.right").font(.caption).foregroundStyle(Theme.textSecondary)
                    }
                    .padding(.vertical, 8)
                    .padding(.horizontal, 12)
                    .background(Theme.surfaceRaised, in: RoundedRectangle(cornerRadius: Theme.radiusSmall))
                }
                .buttonStyle(.plain)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .card()
    }
}

private struct PlanStepRow: View {
    let step: PlanStep
    let progress: Int
    let target: Int

    var body: some View {
        let done = progress >= target
        HStack(spacing: 12) {
            Image(systemName: done ? "checkmark" : symbol)
                .font(.headline)
                .foregroundStyle(Theme.onAccent)
                .frame(width: 40, height: 40)
                .background(done ? Theme.emerald : Theme.gold, in: RoundedRectangle(cornerRadius: 10))
            VStack(alignment: .leading, spacing: 3) {
                Text(verbatim: title).font(.subheadline.weight(.semibold)).foregroundStyle(Theme.textPrimary)
                    .multilineTextAlignment(.leading)
                Text(verbatim: detail).font(.caption).foregroundStyle(Theme.textSecondary).multilineTextAlignment(.leading)
            }
            Spacer(minLength: 4)
            Text(verbatim: target > 1 ? "\(progress) / \(target)" : String(localized: "\(step.minutes) min"))
                .font(.caption.weight(.semibold).monospacedDigit())
                .foregroundStyle(Theme.textSecondary)
        }
        .card(padding: 12)
        .accessibilityElement(children: .combine)
        .accessibilityValue(done ? Text("Étape terminée") : Text(""))
    }

    private var symbol: String {
        switch step.activity {
        case .mistakes: "arrow.uturn.backward"
        case .lesson: "book.fill"
        case .puzzles: "puzzlepiece.fill"
        }
    }

    private var title: String {
        switch step.activity {
        case .mistakes(let count):
            count == 1 ? String(localized: "Rejoue 1 de tes erreurs") : String(localized: "Rejoue \(count) de tes erreurs")
        case .lesson(let id):
            String(localized: "Leçon : \(LessonCatalog.lesson(id: id)?.title ?? id)")
        case .puzzles(let theme, let count):
            theme.map { String(localized: "\(count) problèmes : \($0.title)") } ?? String(localized: "\(count) problèmes tactiques")
        }
    }

    private var detail: String {
        let minutes = String(localized: "\(step.minutes) min")
        guard let reason = step.reason else { return String(localized: "\(minutes) · entraînement général") }
        return String(localized: "\(minutes) · travaille : \(reason.shortName)")
    }
}

/// Carte d'accès au coach (accueil et onglet Apprendre).
struct CoachCard: View {
    @Environment(CoachStore.self) private var coach

    var body: some View {
        let plan = coach.today.plan
        let done = plan.steps.count { coach.isDone($0) }
        NavigationLink {
            CoachView()
        } label: {
            HStack(spacing: 12) {
                Image(systemName: "figure.mind.and.body")
                    .font(.title2)
                    .foregroundStyle(Theme.onAccent)
                    .frame(width: 48, height: 48)
                    .background(Theme.emerald, in: RoundedRectangle(cornerRadius: 12))
                VStack(alignment: .leading, spacing: 3) {
                    Text("Coach personnel").font(.arenaHeadline).foregroundStyle(Theme.textPrimary)
                    Text(verbatim: headline).font(.footnote).foregroundStyle(Theme.textSecondary).multilineTextAlignment(.leading)
                    Text("Séance du jour : \(plan.totalMinutes) min · \(done) étape(s) sur \(plan.steps.count)")
                        .font(.caption.monospacedDigit())
                        .foregroundStyle(coach.isSessionDone ? Theme.emerald : Theme.gold)
                }
                Spacer(minLength: 4)
                Image(systemName: "chevron.right").font(.caption).foregroundStyle(Theme.textSecondary)
            }
            .card()
        }
        .buttonStyle(.plain)
    }

    private var headline: String {
        if let main = coach.report.weaknesses.first { return main.kind.title }
        if !coach.report.isReliable { return String(localized: "Diagnostic en attente de parties analysées") }
        return String(localized: "Aucune faiblesse marquée sur \(coach.report.gameCount) parties")
    }
}
