import ChessCore
import Observation
import SwiftUI

/// Racine de l'état applicatif : services partagés et partie affichée.
@Observable
final class AppModel {
    let settings: AppSettings
    let store: GameStore
    let feedback: FeedbackPlayer
    let account = AccountModel()
    let training = TrainingStore()
    let engagement: EngagementStore
    let social: SocialModel
    let coach: CoachStore
    let push: PushModel
    let sync: ProgressSync

    /// Partie affichée en plein écran, le cas échéant.
    var activeSession: GameSession?
    /// Partie en ligne affichée en plein écran, le cas échéant.
    var onlineSession: OnlineGameSession?
    var selectedTab = AppTab.home
    /// Code reçu par un lien d'invitation, en attente de traitement par l'onglet Jouer.
    var pendingInviteCode: String?
    /// Écrans empilés dans l'onglet Jouer (amis, conversation, tournois).
    var playPath: [PlayRoute] = []
    /// Bannières en attente d'affichage, la première étant visible.
    private(set) var banners: [AppBanner] = []

    init() {
        let settings = AppSettings()
        self.settings = settings
        let store = GameStore()
        self.store = store
        feedback = FeedbackPlayer(settings: settings)
        let engagement = EngagementStore(store: store, training: training)
        self.engagement = engagement
        social = SocialModel(account: account)
        let push = PushModel(account: account)
        self.push = push
        let sync = ProgressSync(account: account, store: store, training: training, engagement: engagement)
        self.sync = sync
        account.beforeSignOut = {
            // Dernier envoi tant que la session est ouverte, pour que rien ne manque au compte.
            await sync.synchronize()
            await push.removeDevice()
        }
        account.afterDeletion = { sync.detach() }
        let coach = CoachStore(store: store, training: training)
        self.coach = coach

        store.onArchive = { [weak self] record in
            if let result = record.humanResult { engagement.handle(.gameFinished(won: result == .win)) }
            coach.refresh()
            self?.announceUnlocks()
            sync.schedule()
        }
        store.onDelete = { removed in
            coach.refresh()
            sync.noteDeleted(removed)
        }
        training.onEvent = { [weak self] event in
            engagement.handle(event)
            self?.announceUnlocks()
            sync.schedule()
        }
        sync.onChange = { [weak self] in
            coach.refresh()
            self?.announceUnlocks()
        }
        coach.onAnalysis = { [weak self] in self?.noteAnalysisCompleted() }
        social.onBanner = { [weak self] in self?.banners.append($0) }
        announceUnlocks()
    }

    /// Une analyse de partie vient d'aboutir.
    func noteAnalysisCompleted() {
        engagement.handle(.analysisCompleted)
        coach.refresh()
        announceUnlocks()
        sync.schedule()
    }

    /// Annonce les succès nouvellement obtenus (regroupés s'il y en a plusieurs).
    func announceUnlocks() {
        let unlocked = engagement.pendingUnlocks
        guard !unlocked.isEmpty else { return }
        engagement.pendingUnlocks = []
        if unlocked.count == 1, let achievement = unlocked.first {
            banners.append(AppBanner(symbol: achievement.symbol, title: String(localized: "Succès obtenu : \(achievement.title)"), text: achievement.detail))
        } else {
            banners.append(AppBanner(
                symbol: "rosette", title: String(localized: "\(unlocked.count) succès obtenus"),
                text: unlocked.map(\.title).joined(separator: ", ")
            ))
        }
    }

    func show(_ banner: AppBanner) {
        banners.append(banner)
    }

    func dismiss(_ banner: AppBanner) {
        banners.removeAll { $0.id == banner.id }
    }

    /// Appui sur une bannière : ouvre l'écran concerné, ou la liste des succès.
    func open(_ banner: AppBanner) {
        dismiss(banner)
        guard activeSession == nil, onlineSession == nil else { return }
        if let route = banner.route {
            selectedTab = .play
            playPath = route == .friends || route == .correspondence ? [route] : [.friends, route]
        } else {
            selectedTab = .profile
            showAchievements = true
        }
    }

    /// Demande à l'onglet Profil d'afficher les succès.
    var showAchievements = false

    private var services: GameServices {
        GameServices(settings: settings, store: store, feedback: feedback)
    }

    /// Démarre une nouvelle partie. Une éventuelle partie en cours non terminée est remplacée.
    func start(_ setup: GameSetup) {
        activeSession?.close()
        store.clearCurrent()
        settings.lastSetup = setup
        activeSession = GameSession(setup: setup, services: services)
    }

    /// Reprend la partie sauvegardée.
    func resume() {
        guard let snapshot = store.current else { return }
        if let session = GameSession(snapshot: snapshot, services: services) {
            activeSession = session
        } else {
            store.clearCurrent()
        }
    }

    func closeGame() {
        activeSession?.close()
        activeSession = nil
    }

    // MARK: - Parties en ligne

    /// Ouvre (ou rouvre) une partie en ligne ; elle continue côté serveur si l'écran est fermé.
    func openOnlineGame(_ id: String) {
        guard onlineSession?.id != id else { return }
        closeGame()
        onlineSession?.close()
        onlineSession = OnlineGameSession(id: id, account: account, services: services) { [weak self] next in
            self?.openOnlineGame(next)
        }
    }

    func closeOnlineGame() {
        onlineSession?.close()
        onlineSession = nil
        Task {
            await account.refresh()
            await social.refresh()
        }
    }

    // MARK: - Notifications distantes

    /// Ce qui est à l'écran, pour taire une notification qui n'apprendrait rien au joueur.
    var pushForegroundContext: PushForegroundContext {
        PushForegroundContext(openConversationUserID: social.openConversationID, visibleOnlineGameID: onlineSession?.id)
    }

    /// Le joueur a touché une notification distante : ouvre l'écran concerné.
    /// Une partie affichée en plein écran n'est fermée que pour ouvrir une autre partie en ligne.
    func open(_ payload: PushPayload) async {
        guard account.isSignedIn else { return }
        switch payload.destination {
        case .onlineGame(let gameID):
            openOnlineGame(gameID)
        case .friends:
            showPlay([.friends])
            // Un défi reçu se présente de lui-même dès que la boîte de réception est à jour.
            await social.refresh()
        case .correspondence:
            showPlay([.correspondence])
            await social.refresh()
        case .conversation(let userID):
            if case .conversation(let open)? = playPath.last, open.id == userID {
                selectedTab = .play
            } else if let friend = await friend(userID) {
                showPlay([.friends, .conversation(friend)])
            } else {
                showPlay([.friends])
            }
        }
    }

    private func showPlay(_ path: [PlayRoute]) {
        selectedTab = .play
        if playPath != path { playPath = path }
    }

    /// L'ami `id`, d'après la boîte de réception ou, à défaut, la liste d'amis du serveur.
    private func friend(_ id: String) async -> SocialUser? {
        if let known = social.inbox?.unread.first(where: { $0.from.id == id })?.from { return known }
        let response: FriendsResponse? = try? await account.request("GET", "/friends")
        return response?.friends.first { $0.id == id }
    }

    func handle(url: URL) {
        guard let code = ServerConfig.inviteCode(from: url) else { return }
        pendingInviteCode = code
        selectedTab = .play
    }
}

enum AppTab: Hashable {
    case home, play, learn, leaderboard, profile
}

@main
struct ChessArenaApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var delegate

    var body: some Scene {
        let model = delegate.model
        WindowGroup {
            RootView()
                .environment(model)
                .environment(model.settings)
                .environment(model.store)
                .environment(model.account)
                .environment(model.training)
                .environment(model.engagement)
                .environment(model.coach)
                .preferredColorScheme(model.settings.appearance.colorScheme)
                .tint(Theme.emerald)
                .onOpenURL { model.handle(url: $0) }
                .task { await model.account.refresh() }
        }
    }
}

struct RootView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.scenePhase) private var scenePhase

    private var canPresentChallenge: Bool { model.activeSession == nil && model.onlineSession == nil }

    var body: some View {
        @Bindable var model = model
        TabView(selection: $model.selectedTab) {
            NavigationStack { HomeView() }
                .tabItem { Label("Accueil", systemImage: "house.fill") }
                .tag(AppTab.home)
            NavigationStack(path: $model.playPath) { PlayView() }
                .tabItem { Label("Jouer", systemImage: "gamecontroller.fill") }
                .badge(model.social.badgeCount + model.social.correspondenceBadge)
                .tag(AppTab.play)
            NavigationStack { LearnView() }
                .tabItem { Label("Apprendre", systemImage: "book.fill") }
                .tag(AppTab.learn)
            NavigationStack { LeaderboardView() }
                .tabItem { Label("Classement", systemImage: "trophy.fill") }
                .tag(AppTab.leaderboard)
            NavigationStack { ProfileView() }
                .tabItem { Label("Profil", systemImage: "person.crop.circle.fill") }
                .tag(AppTab.profile)
        }
        .fullScreenCover(item: $model.activeSession) { session in
            GameView(session: session)
                .environment(model)
                .environment(model.settings)
                .environment(model.store)
                .preferredColorScheme(model.settings.appearance.colorScheme)
        }
        .fullScreenCover(item: $model.onlineSession) { session in
            OnlineGameView(session: session)
                .environment(model)
                .environment(model.settings)
                .environment(model.store)
                .environment(model.account)
                .preferredColorScheme(model.settings.appearance.colorScheme)
                .overlay { BannerOverlay().environment(model) }
        }
        .overlay { BannerOverlay() }
        .alert(
            "Défi reçu",
            isPresented: Binding(
                get: { model.social.incomingChallenge != nil && canPresentChallenge },
                set: { _ in }
            ),
            presenting: model.social.incomingChallenge
        ) { challenge in
            Button("Accepter") { Task { await answer(challenge, accept: true) } }
            Button("Refuser", role: .cancel) { Task { await answer(challenge, accept: false) } }
        } message: { challenge in
            let control = TimeControl(initialMs: challenge.initialMs, incrementMs: challenge.incrementMs)
            Text("\(challenge.from.username) te propose une partie amicale en \(control.category.frenchName) \(control.label).")
        }
        .task(id: "\(model.account.isSignedIn)-\(scenePhase == .active)") {
            guard scenePhase == .active else { return }
            await model.social.run()
        }
        .task(id: "\(model.account.isSignedIn)-\(scenePhase == .active)") {
            // Appareil réenregistré à chaque lancement connecté ; sans effet si le joueur n'a rien activé.
            guard scenePhase == .active else { return }
            await model.push.synchronize()
        }
        .task(id: "\(model.account.isSignedIn)-\(scenePhase == .active)") {
            guard scenePhase == .active else { return }
            await model.sync.synchronize()
        }
        .onChange(of: scenePhase) {
            model.activeSession?.setActive(scenePhase == .active)
            if scenePhase == .active {
                model.onlineSession?.resync()
                model.engagement.refresh()
                Task { await model.account.refresh() }
            } else if scenePhase == .background {
                model.onlineSession?.pause()
            }
        }
    }

    private func answer(_ challenge: RemoteChallenge, accept: Bool) async {
        model.social.markChallengeHandled(challenge.id)
        do {
            if accept {
                let envelope: ChallengeEnvelope = try await model.account.request("POST", "/challenges/\(challenge.id)/accept")
                if let gameID = envelope.challenge.gameId { model.openOnlineGame(gameID) }
            } else {
                let _: OKResponse = try await model.account.request("DELETE", "/challenges/\(challenge.id)")
            }
        } catch {
            model.show(AppBanner(symbol: "exclamationmark.triangle.fill", title: String(localized: "Défi"), text: describe(error)))
        }
        await model.social.refresh()
    }
}
