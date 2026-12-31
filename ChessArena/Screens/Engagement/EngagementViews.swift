import ChessCore
import SwiftUI

/// Carte « Missions du jour » de l'accueil.
struct MissionsCard: View {
    @Environment(EngagementStore.self) private var engagement

    var body: some View {
        let state = engagement.state
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                SectionTitle("Missions du jour")
                if state.perfectStreak > 0 {
                    Label("\(state.perfectStreak) j", systemImage: "calendar.badge.checkmark")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(Theme.gold)
                        .accessibilityLabel(Text("\(state.perfectStreak) jour(s) parfait(s) de suite"))
                }
            }
            ForEach(state.missions) { mission in
                let done = state.isDone(mission)
                HStack(spacing: 12) {
                    Image(systemName: done ? "checkmark.circle.fill" : mission.symbol)
                        .font(.title3)
                        .foregroundStyle(done ? Theme.emerald : Theme.gold)
                        .frame(width: 28)
                    VStack(alignment: .leading, spacing: 5) {
                        Text(verbatim: mission.title)
                            .font(.subheadline)
                            .foregroundStyle(done ? Theme.textSecondary : Theme.textPrimary)
                            .strikethrough(done)
                        ProgressView(value: Double(state.progress(of: mission)), total: Double(mission.target))
                            .tint(Theme.emerald)
                    }
                    Text(verbatim: "\(state.progress(of: mission)) / \(mission.target)")
                        .font(.caption.weight(.semibold).monospacedDigit())
                        .foregroundStyle(Theme.textSecondary)
                }
                .accessibilityElement(children: .combine)
            }
            Text(state.allDone
                ? "Bravo, les trois missions sont accomplies. De nouvelles missions arrivent demain."
                : "Trois objectifs renouvelés chaque jour à minuit, réalisables hors connexion.")
                .font(.caption)
                .foregroundStyle(Theme.textSecondary)
        }
        .card()
    }
}

/// Succès : obtenus et à obtenir, avec leur avancement réel.
struct AchievementsView: View {
    @Environment(EngagementStore.self) private var engagement

    var body: some View {
        ScrollView {
            VStack(spacing: Theme.spacing) {
                HStack(spacing: 12) {
                    Image(systemName: "rosette").font(.largeTitle).foregroundStyle(Theme.gold)
                    VStack(alignment: .leading, spacing: 2) {
                        Text("\(engagement.unlockedCount) succès sur \(Achievement.all.count)")
                            .font(.arenaTitle)
                            .foregroundStyle(Theme.textPrimary)
                        Text("Calculés à partir de tes parties, de tes problèmes et de tes leçons sur cet appareil.")
                            .font(.footnote)
                            .foregroundStyle(Theme.textSecondary)
                    }
                }
                .card()
                ForEach(Achievement.Category.allCases, id: \.self) { category in
                    VStack(alignment: .leading, spacing: 12) {
                        SectionTitle(LocalizedStringKey(category.title))
                        ForEach(Achievement.all.filter { $0.category == category }) { row($0) }
                    }
                    .card()
                }
            }
            .padding(Theme.spacing)
        }
        .arenaBackground()
        .navigationTitle("Succès")
        .navigationBarTitleDisplayMode(.inline)
        .onAppear { engagement.refresh() }
    }

    private func row(_ achievement: Achievement) -> some View {
        let unlocked = engagement.state.unlocked[achievement.id] != nil
        let progress = achievement.progress(engagement.record)
        return HStack(spacing: 12) {
            Image(systemName: achievement.symbol)
                .font(.system(size: 18, weight: .semibold))
                .foregroundStyle(unlocked ? Theme.onAccent : Theme.textSecondary)
                .frame(width: 40, height: 40)
                .background(unlocked ? Theme.gold : Theme.surfaceRaised, in: Circle())
            VStack(alignment: .leading, spacing: 4) {
                Text(verbatim: achievement.title).font(.subheadline.weight(.semibold)).foregroundStyle(Theme.textPrimary)
                Text(verbatim: achievement.detail).font(.caption).foregroundStyle(Theme.textSecondary)
                if !unlocked, achievement.target > 1 {
                    ProgressView(value: Double(progress), total: Double(achievement.target)).tint(Theme.gold)
                }
            }
            Spacer(minLength: 8)
            if unlocked {
                Image(systemName: "checkmark.seal.fill").foregroundStyle(Theme.emerald)
                    .accessibilityLabel(Text("Obtenu"))
            } else if achievement.target > 1 {
                Text(verbatim: "\(progress) / \(achievement.target)")
                    .font(.caption.weight(.semibold).monospacedDigit())
                    .foregroundStyle(Theme.textSecondary)
            } else {
                Image(systemName: "lock.fill").font(.caption).foregroundStyle(Theme.textSecondary)
                    .accessibilityLabel(Text("À obtenir"))
            }
        }
        .accessibilityElement(children: .combine)
    }
}

/// Réglages des notifications (section de l'écran Profil).
struct NotificationSettingsSection: View {
    @Environment(EngagementStore.self) private var engagement
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL
    @State private var pending: Int?

    var body: some View {
        let reminders = engagement.reminders
        let push = model.push
        Section {
            if push.isAvailable {
                Toggle("Notifications du jeu en ligne", isOn: Binding(
                    get: { push.isEnabled },
                    set: { enabled in Task { await push.setEnabled(enabled) } }
                ))
                if push.isEnabled {
                    ForEach(PushFamily.allCases, id: \.self) { family in
                        Toggle(isOn: Binding(
                            get: { push.families.contains(family) },
                            set: { enabled in Task { await push.setFamily(family, enabled: enabled) } }
                        )) {
                            Label(family.title, systemImage: family.symbol)
                        }
                    }
                    if push.registrationFailed {
                        Text("Apple n'a pas délivré d'identifiant de notification à cet appareil : rien ne peut lui être envoyé pour l'instant.")
                            .font(.footnote)
                            .foregroundStyle(Theme.textSecondary)
                    }
                }
            }
            Toggle("Rappel des missions du jour", isOn: Binding(
                get: { reminders.isEnabled },
                set: { enabled in Task {
                    await reminders.setEnabled(enabled)
                    pending = await reminders.pendingCount()
                } }
            ))
            if reminders.isEnabled {
                DatePicker("Heure du rappel", selection: Binding(
                    get: { reminders.time },
                    set: { date in Task {
                        await reminders.setTime(date)
                        pending = await reminders.pendingCount()
                    } }
                ), displayedComponents: .hourAndMinute)
                if let pending {
                    Text("\(pending) rappel(s) planifié(s) sur les 7 prochains jours.")
                        .font(.footnote)
                        .foregroundStyle(Theme.textSecondary)
                }
            }
            if reminders.isDenied || (push.isAvailable && push.isDenied) {
                Button("Autoriser les notifications dans Réglages") {
                    if let url = URL(string: UIApplication.openNotificationSettingsURLString) { openURL(url) }
                }
            }
        } header: {
            Text("Notifications")
        } footer: {
            VStack(alignment: .leading, spacing: 6) {
                Text("Le rappel est une notification locale, planifiée sur l'appareil : il ne sonne pas le jour où tes missions sont déjà faites, et se replanifie à chaque ouverture de l'application.")
                if push.isAvailable {
                    Text("Les notifications du jeu en ligne sont envoyées par le serveur quand l'application est fermée ; « À toi de jouer » ne part que si tu as quitté la partie.")
                } else {
                    Text("Les messages, demandes d'ami et défis ne sont signalés que lorsque l'application est ouverte.")
                }
            }
        }
        .task { pending = await reminders.pendingCount() }
    }
}

private extension PushFamily {
    var title: LocalizedStringKey {
        switch self {
        case .message: "Messages"
        case .friend: "Demandes d'ami"
        case .challenge: "Défis"
        case .yourTurn: "À toi de jouer"
        }
    }

    var symbol: String {
        switch self {
        case .message: "bubble.left.fill"
        case .friend: "person.badge.plus"
        case .challenge: "flag.2.crossed.fill"
        case .yourTurn: "clock.fill"
        }
    }
}

/// Bannière brève en haut de l'écran ; un appui ouvre l'écran concerné.
struct BannerOverlay: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        VStack {
            if let banner = model.banners.first {
                Button {
                    model.open(banner)
                } label: {
                    HStack(spacing: 12) {
                        Image(systemName: banner.symbol).font(.title3).foregroundStyle(Theme.gold).frame(width: 28)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(verbatim: banner.title).font(.subheadline.weight(.semibold)).foregroundStyle(Theme.textPrimary)
                            Text(verbatim: banner.text).font(.footnote).foregroundStyle(Theme.textSecondary).lineLimit(2)
                        }
                        Spacer(minLength: 0)
                    }
                    .padding(14)
                    .background(Theme.surfaceRaised, in: RoundedRectangle(cornerRadius: Theme.radius, style: .continuous))
                    .overlay(RoundedRectangle(cornerRadius: Theme.radius, style: .continuous).strokeBorder(Theme.gold.opacity(0.5), lineWidth: 1))
                    .shadow(color: .black.opacity(0.25), radius: 12, y: 6)
                }
                .buttonStyle(.plain)
                .padding(.horizontal, Theme.spacing)
                .padding(.top, 6)
                .transition(.move(edge: .top).combined(with: .opacity))
                .id(banner.id)
                .task {
                    try? await Task.sleep(for: .seconds(4))
                    guard !Task.isCancelled else { return }
                    model.dismiss(banner)
                }
            }
            Spacer()
        }
        .animation(Theme.quick, value: model.banners.first?.id)
    }
}
