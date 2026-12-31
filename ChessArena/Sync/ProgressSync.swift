import ChessCore
import Foundation
import Observation

/// Synchronise la progression (problèmes, leçons, missions, succès, historique) avec le compte en ligne.
/// Contrat et règles de fusion : docs/SYNCHRONISATION.md.
///
/// Sans compte, rien n'est envoyé ni retenu. Hors connexion, tout reste sur l'appareil et part à la prochaine occasion.
@Observable
final class ProgressSync {
    enum Status: Equatable {
        /// Pas encore d'échange depuis le lancement.
        case waiting
        case syncing
        case done(Date)
        case failed
        /// La progression de cet appareil appartient à un autre compte : le joueur doit choisir.
        case otherAccount
    }

    private(set) var status = Status.waiting

    @ObservationIgnored private let account: AccountModel
    @ObservationIgnored private let store: GameStore
    @ObservationIgnored private let training: TrainingStore
    @ObservationIgnored private let engagement: EngagementStore
    @ObservationIgnored private let url: URL
    @ObservationIgnored private var ledger: SyncLedger
    @ObservationIgnored private var isRunning = false
    @ObservationIgnored private var runAgain = false
    @ObservationIgnored private var pending: Task<Void, Never>?
    /// L'historique ou l'entraînement a changé sans passer par une action du joueur.
    @ObservationIgnored var onChange: () -> Void = {}

    init(account: AccountModel, store: GameStore, training: TrainingStore, engagement: EngagementStore, directory: URL? = nil) {
        self.account = account
        self.store = store
        self.training = training
        self.engagement = engagement
        let base = directory ?? URL.applicationSupportDirectory.appending(path: "ChessArena", directoryHint: .isDirectory)
        url = base.appending(path: "sync.json")
        ledger = (try? Data(contentsOf: url)).flatMap { try? JSONDecoder().decode(SyncLedger.self, from: $0) } ?? SyncLedger()
    }

    /// L'état ne s'affiche que pour un compte ouvert sur un serveur qui sait synchroniser.
    var isAvailable: Bool { account.user != nil && account.progressAvailable }

    /// Une suppression sur cet appareil vaut-elle pour tout le compte ?
    var isLinked: Bool { ledger.owner != nil }

    /// Demande une synchronisation après un changement local ; plusieurs changements rapprochés n'en font qu'une.
    func schedule() {
        guard account.isSignedIn else { return }
        pending?.cancel()
        pending = Task {
            try? await Task.sleep(for: .seconds(2))
            guard !Task.isCancelled else { return }
            // Détachée : un changement suivant annule l'attente, jamais un échange commencé.
            Task { await synchronize() }
        }
    }

    func noteDeleted(_ games: [SavedGame]) {
        ledger.noteDeleted(games.map(\.syncKey))
        save()
        schedule()
    }

    func synchronize() async {
        guard account.isSignedIn else { return }
        if !account.progressAvailable { await account.refreshCapabilities() }
        if account.user == nil { await account.refresh() }
        guard account.progressAvailable, let user = account.user?.id else { return }
        guard !isRunning else {
            runAgain = true
            return
        }
        if ledger.owner == nil {
            // Une progression née sans compte n'impose pas son niveau à celui, daté, du compte.
            training.forgetLevelDate()
            ledger.link(to: user)
            save()
        }
        guard ledger.owner == user else {
            status = .otherAccount
            return
        }

        isRunning = true
        status = .syncing
        defer { isRunning = false }
        do {
            // Borne de sécurité : un historique plein tient en cent échanges dans chaque sens.
            for _ in 0..<250 {
                runAgain = false
                guard try await exchange(for: user) || runAgain else { break }
            }
            status = .done(.now)
        } catch {
            status = account.isSignedIn ? .failed : .waiting
        }
    }

    /// Un aller-retour. Vrai s'il en faut un autre.
    private func exchange(for user: String) async throws -> Bool {
        let request = ledger.request(
            day: EngagementStore.dayNumber(), training: training.progress, engagement: engagement.state,
            games: store.games.filter { !ledger.isSent($0.syncKey) }.compactMap(\.syncValue)
        )
        let response: SyncResponse = try await account.request("POST", "/me/progress", body: request, timeout: 20)
        // Le compte ou le choix du joueur a changé pendant l'échange : la réponse ne concerne plus cet appareil.
        guard account.user?.id == user, ledger.owner == user, ledger.device == request.device else { throw CancellationError() }

        let changes = ledger.absorb(response, to: request, localKeys: Set(store.games.map(\.syncKey)))
        let trained = training.merge(response.training)
        store.merge(added: changes.added.compactMap(SavedGame.init), removed: changes.removed)
        engagement.merge(response.engagement, requestDay: request.day)
        // Écrit après l'historique : interrompue entre les deux, l'application redemanderait les mêmes parties.
        save()
        if trained || !changes.added.isEmpty || !changes.removed.isEmpty { onChange() }
        // Les progressions réunies ont pu débloquer un succès ou finir les missions : le compte doit le savoir.
        let gained = engagement.state.unlocked.keys.contains { response.engagement.unlocked[$0] == nil && request.engagement.unlocked[$0] == nil }
            || engagement.state.perfectDays.contains { !response.engagement.perfectDays.contains($0) && !request.engagement.perfectDays.contains($0) }
        return changes.again || gained
    }

    // MARK: - Changement de compte

    /// La progression de cet appareil rejoint aussi le compte ouvert.
    func addToCurrentAccount() async {
        detach()
        await synchronize()
    }

    /// Efface la progression de cet appareil et la remplace par celle du compte ouvert.
    func replaceWithCurrentAccount() async {
        ledger.unlink()
        save()
        store.clear()
        training.reset()
        engagement.reset()
        onChange()
        await synchronize()
    }

    /// Le compte n'existe plus : la progression reste sur l'appareil, sans propriétaire.
    func detach() {
        engagement.absorbOthers()
        ledger.unlink()
        status = .waiting
        save()
    }

    private func save() {
        try? JSONEncoder().encode(ledger).write(to: url, options: .atomic)
    }
}

// MARK: - Format commun

extension SavedGame {
    var syncKey: String {
        if case .online(let gameID) = setup.mode { SyncGame.key(id: id, onlineGameID: gameID) } else { SyncGame.key(id: id, onlineGameID: nil) }
    }

    /// `nil` pour une partie sans résultat.
    var syncValue: SyncGame? {
        guard let outcome else { return nil }
        let mode: SyncGame.Mode
        var opponent: Int?
        var onlineGameID: String?
        switch setup.mode {
        case .ai(let id): (mode, opponent) = (.ai, id)
        case .local: mode = .local
        case .online(let id): (mode, onlineGameID) = (.online, id)
        }
        return SyncGame(
            id: id, startedAt: startedAt, endedAt: endedAt, mode: mode, opponent: opponent, onlineGameID: onlineGameID, color: setup.humanColor,
            white: setup.whiteName, black: setup.blackName, pgn: pgn, plies: plyCount, outcome: outcome,
            clock: setup.timeControl.map { SyncGame.Clock(initial: $0.initialSeconds, increment: $0.incrementSeconds) }, moveTimes: moveTimes,
            assists: SyncGame.Assists(hints: setup.assists.hints, undo: setup.assists.undo, threats: setup.assists.threats, explanations: setup.assists.explanations)
        )
    }

    /// `nil` pour une partie que cette version de l'application ne sait pas représenter.
    init?(_ game: SyncGame) {
        guard let id = UUID(uuidString: game.id), let outcome = game.outcome.value else { return nil }
        let mode: GameMode
        switch game.mode {
        case .ai:
            guard let opponent = game.opponent, Opponent.all.contains(where: { $0.id == opponent }) else { return nil }
            mode = .ai(opponentID: opponent)
        case .local: mode = .local
        case .online:
            guard let gameID = game.gameId else { return nil }
            mode = .online(gameID: gameID)
        }
        var setup = GameSetup(mode: mode, humanColor: game.color.color, whiteName: game.white, blackName: game.black)
        if let clock = game.clock {
            var control = TimeControl(minutes: 0, increment: clock.increment)
            control.initialSeconds = clock.initial
            setup.timeControl = control
        }
        if let assists = game.assists {
            setup.assists = Assists(hints: assists.hints, undo: assists.undo, threats: assists.threats, explanations: assists.explanations)
        }
        self.init(
            id: id, startedAt: SyncGame.date(game.startedAt), endedAt: game.endedAt.map(SyncGame.date), setup: setup,
            pgn: game.pgn, outcome: outcome, plyCount: game.plies, moveTimes: game.moveTimes
        )
    }
}
