import ChessCore
import SwiftUI

/// Onglet Apprendre : leçons, problèmes tactiques, analyse et statistiques.
struct LearnView: View {
    @Environment(TrainingStore.self) private var training
    @Environment(GameStore.self) private var store

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Theme.spacing) {
                CoachCard()
                NavigationLink {
                    PuzzleTrainerView()
                } label: {
                    featureCard(
                        symbol: "puzzlepiece.fill", color: Theme.gold, title: "Problèmes tactiques",
                        detail: "\(training.progress.solved.count) résolus sur \(training.puzzles.count) · niveau \(training.progress.level) sur 5"
                    )
                }
                .buttonStyle(.plain)

                HStack(spacing: 12) {
                    NavigationLink {
                        HistoryView()
                    } label: {
                        featureCard(symbol: "chart.xyaxis.line", color: Theme.emerald, title: "Analyser une partie", detail: "\(store.games.count) dans l'historique")
                    }
                    .buttonStyle(.plain)
                    NavigationLink {
                        StatsView()
                    } label: {
                        featureCard(symbol: "chart.bar.fill", color: Theme.emerald, title: "Statistiques", detail: "Ouvertures, cadences, évolution")
                    }
                    .buttonStyle(.plain)
                }
                .fixedSize(horizontal: false, vertical: true)

                ForEach(LessonLevel.allCases, id: \.self) { level in
                    let lessons = LessonCatalog.all.filter { $0.level == level }
                    let done = lessons.count { training.progress.completedLessons.contains($0.id) }
                    HStack {
                        SectionTitle(level == .beginner ? "Leçons pour débuter" : "Leçons de tactique et de finales")
                        Spacer()
                        Text("\(done) / \(lessons.count)").font(.footnote.monospacedDigit()).foregroundStyle(Theme.textSecondary)
                    }
                    VStack(spacing: 10) {
                        ForEach(lessons) { lesson in
                            NavigationLink {
                                LessonView(lesson: lesson)
                            } label: {
                                lessonRow(lesson)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
            }
            .padding(Theme.spacing)
        }
        .arenaBackground()
        .navigationTitle("Apprendre")
        .navigationDestination(for: SavedGame.self) { ReplayView(record: $0) }
    }

    private func featureCard(symbol: String, color: Color, title: LocalizedStringKey, detail: String) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Image(systemName: symbol).font(.title2).foregroundStyle(color)
            Text(title).font(.arenaHeadline).foregroundStyle(Theme.textPrimary)
            Text(verbatim: detail).font(.footnote).foregroundStyle(Theme.textSecondary)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .card()
    }

    private func lessonRow(_ lesson: Lesson) -> some View {
        let done = training.progress.completedLessons.contains(lesson.id)
        return HStack(spacing: 12) {
            Image(systemName: lesson.symbol)
                .font(.headline)
                .foregroundStyle(Theme.onAccent)
                .frame(width: 40, height: 40)
                .background(done ? Theme.emerald : Theme.gold, in: RoundedRectangle(cornerRadius: 10))
            VStack(alignment: .leading, spacing: 3) {
                Text(verbatim: lesson.title).font(.subheadline.weight(.semibold)).foregroundStyle(Theme.textPrimary)
                Text(verbatim: lesson.summary).font(.caption).foregroundStyle(Theme.textSecondary).lineLimit(2)
                    .multilineTextAlignment(.leading)
            }
            Spacer(minLength: 4)
            if done {
                Image(systemName: "checkmark.circle.fill").foregroundStyle(Theme.emerald)
                    .accessibilityLabel(Text("Leçon terminée"))
            } else {
                Image(systemName: "chevron.right").font(.caption).foregroundStyle(Theme.textSecondary)
            }
        }
        .card(padding: 12)
    }
}
