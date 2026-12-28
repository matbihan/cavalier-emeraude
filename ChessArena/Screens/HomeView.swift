import ChessCore
import SwiftUI

struct HomeView: View {
    @Environment(AppModel.self) private var model
    @Environment(AppSettings.self) private var settings
    @Environment(GameStore.self) private var store
    @Environment(AccountModel.self) private var account

    var body: some View {
        let stats = store.stats
        ScrollView {
            VStack(spacing: Theme.spacing) {
                profileHeader(stats)
                quickPlay
                if let gameID = account.activeGameID { onlineResumeCard(gameID) }
                if let current = store.current { resumeCard(current) }
                MissionsCard()
                CoachCard()
                weeklyProgress
                recentGames
            }
            .padding(Theme.spacing)
        }
        .arenaBackground()
        .navigationTitle("Cavalier Émeraude")
        .navigationBarTitleDisplayMode(.inline)
        .navigationDestination(for: SavedGame.self) { ReplayView(record: $0) }
    }

    private func profileHeader(_ stats: LocalStats) -> some View {
        HStack(spacing: 14) {
            AvatarView(symbol: settings.avatarSymbol, color: Color(hex: settings.avatarColorHex), size: 60)
            VStack(alignment: .leading, spacing: 4) {
                Text(settings.displayName).font(.arenaTitle).foregroundStyle(Theme.textPrimary)
                Text("\(stats.total) partie(s) jouée(s) sur cet appareil")
                    .font(.footnote)
                    .foregroundStyle(Theme.textSecondary)
            }
            Spacer()
            VStack(spacing: 2) {
                HStack(spacing: 4) {
                    Image(systemName: "flame.fill").foregroundStyle(Theme.gold)
                    Text("\(stats.winStreak)").font(.arenaNumber).foregroundStyle(Theme.textPrimary)
                }
                Text("Série de victoires")
                    .font(.caption2)
                    .foregroundStyle(Theme.textSecondary)
            }
            .accessibilityElement(children: .combine)
        }
        .card()
    }

    private var quickPlay: some View {
        let setup = settings.quickPlaySetup()
        return VStack(alignment: .leading, spacing: 10) {
            Button {
                model.start(setup)
            } label: {
                Label("Jouer maintenant", systemImage: "play.fill")
            }
            .buttonStyle(PrimaryButtonStyle())
            Text(quickPlayDescription(setup))
                .font(.footnote)
                .foregroundStyle(Theme.textSecondary)
        }
    }

    private func quickPlayDescription(_ setup: GameSetup) -> String {
        if let opponent = setup.opponent {
            return String(localized: "Contre \(opponent.name) (niveau \(opponent.id)) · \(setup.timeControl.displayLabel)")
        }
        return String(localized: "Partie locale à deux joueurs · \(setup.timeControl.displayLabel)")
    }

    private func resumeCard(_ snapshot: GameSnapshot) -> some View {
        let record = snapshot.record
        return Button {
            model.resume()
        } label: {
            HStack(spacing: 12) {
                Image(systemName: "arrow.clockwise.circle.fill")
                    .font(.title)
                    .foregroundStyle(Theme.gold)
                VStack(alignment: .leading, spacing: 3) {
                    Text("Reprendre la partie en cours").font(.arenaHeadline).foregroundStyle(Theme.textPrimary)
                    Text("\(record.setup.whiteName) – \(record.setup.blackName) · \((record.plyCount + 1) / 2) coup(s)")
                        .font(.footnote)
                        .foregroundStyle(Theme.textSecondary)
                }
                Spacer()
                Image(systemName: "chevron.right").foregroundStyle(Theme.textSecondary)
            }
            .card()
        }
        .buttonStyle(.plain)
    }

    private func onlineResumeCard(_ gameID: String) -> some View {
        Button {
            model.openOnlineGame(gameID)
        } label: {
            HStack(spacing: 12) {
                Image(systemName: "globe")
                    .font(.title)
                    .foregroundStyle(Theme.emerald)
                VStack(alignment: .leading, spacing: 3) {
                    Text("Partie en ligne en cours").font(.arenaHeadline).foregroundStyle(Theme.textPrimary)
                    Text("Ta pendule continue de tourner : reviens vite à l'échiquier.")
                        .font(.footnote)
                        .foregroundStyle(Theme.textSecondary)
                }
                Spacer()
                Image(systemName: "chevron.right").foregroundStyle(Theme.textSecondary)
            }
            .card()
        }
        .buttonStyle(.plain)
    }

    private var weeklyProgress: some View {
        let counts = store.gamesPerDayThisWeek()
        let peak = max(1, counts.max() ?? 1)
        let labels = ["L", "M", "M", "J", "V", "S", "D"]
        return VStack(alignment: .leading, spacing: 12) {
            HStack {
                SectionTitle("Progression hebdomadaire")
                Text("\(counts.reduce(0, +)) partie(s)")
                    .font(.footnote.weight(.semibold))
                    .foregroundStyle(Theme.emerald)
                    .fixedSize()
            }
            HStack(alignment: .bottom, spacing: 8) {
                ForEach(0..<7, id: \.self) { day in
                    VStack(spacing: 6) {
                        RoundedRectangle(cornerRadius: 5, style: .continuous)
                            .fill(counts[day] > 0 ? Theme.emerald : Theme.surfaceRaised)
                            .frame(height: 8 + 44 * CGFloat(counts[day]) / CGFloat(peak))
                        Text(labels[day]).font(.caption2).foregroundStyle(Theme.textSecondary)
                    }
                    .frame(maxWidth: .infinity)
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel(Text("Jour \(day + 1) : \(counts[day]) partie(s)"))
                }
            }
            .frame(height: 76, alignment: .bottom)
        }
        .card()
    }

    private var recentGames: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                SectionTitle("Dernières parties")
                if !store.games.isEmpty {
                    NavigationLink("Tout voir") { HistoryView() }
                        .font(.footnote.weight(.semibold))
                        .fixedSize()
                }
            }
            if store.games.isEmpty {
                Text("Tes parties terminées apparaîtront ici.")
                    .font(.footnote)
                    .foregroundStyle(Theme.textSecondary)
            }
            ForEach(store.games.prefix(4)) { record in
                NavigationLink(value: record) { GameRow(record: record) }
                    .buttonStyle(.plain)
            }
        }
        .card()
    }
}

/// Ligne résumant une partie de l'historique.
struct GameRow: View {
    let record: SavedGame

    private var badge: (text: String, color: Color) {
        switch record.humanResult {
        case .win: (String(localized: "Victoire"), Theme.emerald)
        case .loss: (String(localized: "Défaite"), Theme.danger)
        case .draw: (String(localized: "Nulle"), Theme.textSecondary)
        case nil: (record.outcome?.pgnResult.replacingOccurrences(of: "1/2-1/2", with: "½-½") ?? "*", Theme.gold)
        }
    }

    var body: some View {
        HStack(spacing: 12) {
            if let opponent = record.setup.opponent {
                AvatarView(symbol: opponent.symbol, color: opponent.color, size: 36)
            } else if record.setup.mode.isOnline {
                AvatarView(symbol: "globe", color: Theme.emerald, size: 36)
            } else {
                AvatarView(symbol: "person.2.fill", color: Color(hex: 0x3D4C7D), size: 36)
            }
            VStack(alignment: .leading, spacing: 2) {
                Text("\(record.setup.whiteName) – \(record.setup.blackName)")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(Theme.textPrimary)
                    .lineLimit(1)
                Text("\(record.setup.timeControl.displayLabel) · \((record.plyCount + 1) / 2) coup(s) · \((record.endedAt ?? record.startedAt).formatted(date: .abbreviated, time: .omitted))")
                    .font(.caption)
                    .foregroundStyle(Theme.textSecondary)
                    .lineLimit(1)
            }
            Spacer(minLength: 4)
            Text(badge.text)
                .font(.caption.weight(.bold))
                .foregroundStyle(badge.color)
        }
        .contentShape(Rectangle())
    }
}

struct HistoryView: View {
    @Environment(GameStore.self) private var store

    var body: some View {
        List {
            ForEach(store.games) { record in
                // Lien direct : cet écran est lui-même ouvert par un lien direct, et un lien
                // par valeur résolu à la racine de la pile se refermait aussitôt.
                NavigationLink { ReplayView(record: record) } label: { GameRow(record: record) }
                    .listRowBackground(Theme.surface)
            }
            .onDelete { offsets in
                for id in offsets.map({ store.games[$0].id }) { store.delete(id) }
            }
        }
        .scrollContentBackground(.hidden)
        .arenaBackground()
        .overlay {
            if store.games.isEmpty {
                ContentUnavailableView("Aucune partie", systemImage: "clock", description: Text("Tes parties terminées apparaîtront ici."))
            }
        }
        .navigationTitle("Historique")
        .toolbar { EditButton() }
    }
}
