import ChessCore
import Foundation
import Observation

/// Une partie en ligne. Le serveur fait autorité : cette session affiche son état,
/// joue les coups de façon optimiste et se resynchronise après toute coupure.
@Observable
final class OnlineGameSession: Identifiable {
    enum Connection {
        case connected, reconnecting
    }

    let id: String

    private(set) var remote: RemoteGame?
    private(set) var game = Game()
    private(set) var connection = Connection.connected
    /// Horloge monotone, rafraîchie dix fois par seconde pour les pendules.
    private(set) var now = ProcessInfo.processInfo.systemUptime
    private(set) var premove: Move?
    private(set) var isBusy = false
    /// Erreur bloquante : partie introuvable ou session expirée.
    private(set) var failure: String?
    var notice: String?
    var viewedPly: Int?
    var showResult = false

    private let account: AccountModel
    private let services: GameServices
    private let onNextGame: (String) -> Void
    private var receivedAt = ProcessInfo.processInfo.systemUptime
    /// Demi-coup joué localement et pas encore confirmé par le serveur.
    private var pendingPly: Int?
    private var lowTimeWarned = false
    @ObservationIgnored private var moveTimes: [Double]? = []
    @ObservationIgnored private var lastMoveAt = ProcessInfo.processInfo.systemUptime
    @ObservationIgnored private var pollTask: Task<Void, Never>?
    @ObservationIgnored private var tickTask: Task<Void, Never>?

    init(id: String, account: AccountModel, services: GameServices, onNextGame: @escaping (String) -> Void) {
        self.id = id
        self.account = account
        self.services = services
        self.onNextGame = onNextGame
        start()
    }

    private func start() {
        pollTask = Task { [weak self] in await self?.pollLoop() }
        tickTask = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .milliseconds(100))
                self?.tick()
            }
        }
    }

    func close() {
        pollTask?.cancel()
        tickTask?.cancel()
    }

    /// Suspend la synchronisation (app en arrière-plan) : le serveur doit voir le joueur absent pour lui
    /// notifier « à toi de jouer ». `resync()` la relance.
    func pause() {
        pollTask?.cancel()
    }

    /// Relance immédiatement la synchronisation (retour de l'app au premier plan).
    func resync() {
        pollTask?.cancel()
        pollTask = Task { [weak self] in await self?.pollLoop() }
    }

    // MARK: - État dérivé

    var myColor: PieceColor { remote?.you == "b" ? .black : .white }
    var isActive: Bool { remote?.isActive ?? false }
    var isCorrespondence: Bool { remote?.daysPerMove != nil }
    var isLive: Bool { viewedPly == nil }
    var displayedPly: Int { min(viewedPly ?? game.moves.count, game.moves.count) }
    var displayedPosition: Position { game.position(atPly: displayedPly) }
    var displayedMove: PlayedMove? { displayedPly > 0 ? game.moves[displayedPly - 1] : nil }

    var timeControl: TimeControl? {
        guard let remote else { return nil }
        var control = TimeControl(minutes: 0, increment: remote.incrementMs / 1000)
        control.initialSeconds = remote.initialMs / 1000
        return control
    }

    func player(_ color: PieceColor) -> RemotePlayer? {
        color == .white ? remote?.white : remote?.black
    }

    var interactiveColor: PieceColor? {
        guard isLive, isActive, pendingPly == nil, !game.isOver, game.sideToMove == myColor else { return nil }
        return myColor
    }

    var premoveColor: PieceColor? {
        // Par correspondance, un coup anticipé serait perdu dès l'écran fermé : le serveur ne le connaît pas.
        guard isLive, isActive, !isCorrespondence, !game.isOver, services.settings.premovesEnabled,
              game.sideToMove != myColor || pendingPly != nil
        else { return nil }
        return myColor
    }

    func remaining(_ color: PieceColor) -> Double {
        guard let remote else { return 0 }
        var milliseconds = Double(color == .white ? remote.whiteMs : remote.blackMs)
        // Tant qu'un coup n'est pas confirmé par le serveur, la pendule de son auteur tourne encore.
        if remote.isActive, remote.running == color.wireValue {
            milliseconds -= (now - receivedAt) * 1000
        }
        return max(0, milliseconds / 1000)
    }

    func isClockRunning(_ color: PieceColor) -> Bool {
        isActive && remote?.running == color.wireValue
    }

    /// Secondes restantes pour jouer le premier coup avant annulation automatique.
    var startCountdown: Int? {
        guard let remote, remote.isActive, let deadline = remote.startDeadlineMs else { return nil }
        return max(0, Int((Double(deadline) / 1000 - (now - receivedAt)).rounded(.up)))
    }

    var drawOfferedToMe: Bool { isActive && remote?.drawOfferBy == myColor.opposite.wireValue }
    var drawOfferedByMe: Bool { isActive && remote?.drawOfferBy == myColor.wireValue }
    var tournamentID: String? { remote?.tournamentId }
    var rematchOfferedToMe: Bool { remote?.rematchOfferBy == myColor.opposite.wireValue }
    var rematchOfferedByMe: Bool { remote?.rematchOfferBy == myColor.wireValue }
    /// Avant le premier coup de chaque camp, quitter annule la partie sans effet sur le classement.
    /// En tournoi une partie n'est jamais annulée : quitter tôt compte comme un abandon.
    var canAbort: Bool { isActive && game.moves.count < 2 && tournamentID == nil }

    /// Issue réglementaire, telle que décidée par le serveur.
    var outcome: GameOutcome? {
        guard let remote, remote.status == "finished", let result = remote.result else { return nil }
        switch (result, remote.reason) {
        case ("1-0", "checkmate"): return .win(.white, .checkmate)
        case ("0-1", "checkmate"): return .win(.black, .checkmate)
        case ("1-0", "resignation"): return .win(.white, .resignation)
        case ("0-1", "resignation"): return .win(.black, .resignation)
        case ("1-0", _): return .win(.white, .timeout)
        case ("0-1", _): return .win(.black, .timeout)
        case (_, "stalemate"): return .draw(.stalemate)
        case (_, "insufficient_material"): return .draw(.insufficientMaterial)
        case (_, "fifty_moves"): return .draw(.fiftyMoves)
        case (_, "repetition"): return .draw(.threefoldRepetition)
        case (_, "timeout_insufficient_material"): return .draw(.timeoutVersusInsufficientMaterial)
        default: return .draw(.agreement)
        }
    }

    var myResult: HumanResult? {
        guard let outcome else { return nil }
        guard let winner = outcome.winner else { return .draw }
        return winner == myColor ? .win : .loss
    }

    /// Motif de fin en français. En ligne, répétition et 50 coups sont appliqués automatiquement.
    var reasonText: String {
        switch remote?.reason {
        case "checkmate": String(localized: "Par échec et mat")
        case "resignation": String(localized: "Par abandon")
        case "timeout": String(localized: "Au temps")
        case "stalemate": String(localized: "Par pat")
        case "insufficient_material": String(localized: "Matériel insuffisant pour mater")
        case "fifty_moves": String(localized: "Règle des 50 coups")
        case "repetition": String(localized: "Triple répétition de la position")
        case "agreement": String(localized: "Par accord mutuel")
        case "timeout_insufficient_material": String(localized: "Temps écoulé, mais l'adversaire ne peut plus mater")
        case "forfeit": String(localized: "Par forfait : le premier coup n'a pas été joué à temps")
        case "aborted": String(localized: "Partie annulée avant le premier coup de chaque camp. Le classement ne change pas.")
        default: ""
        }
    }

    /// Classement du joueur avant et après la partie (parties classées terminées).
    var ratingChange: (before: Int, after: Int)? {
        guard let me = player(myColor), let after = me.ratingAfter else { return nil }
        return (me.rating, after)
    }

    // MARK: - Synchronisation

    private func pollLoop() async {
        var failures = 0
        while !Task.isCancelled {
            let since = remote?.version
            let started = ContinuousClock.now
            do {
                let query = since.map { ["since": "\($0)", "wait": "20"] } ?? [:]
                let envelope: GameEnvelope = try await account.request("GET", "/games/\(id)", query: query, timeout: 35)
                failures = 0
                connection = .connected
                apply(envelope.game)
                // Serveur en interrogation courte : on espace les appels nous-mêmes.
                if envelope.game.version == since, ContinuousClock.now - started < .milliseconds(800) {
                    try await Task.sleep(for: .seconds(1))
                }
            } catch is CancellationError {
                return
            } catch let error as APIError where !error.isNetworkFailure && error.status < 500 {
                failure = error.message
                return
            } catch {
                failures += 1
                connection = .reconnecting
                try? await Task.sleep(for: .seconds(Double(min(5, failures))))
            }
        }
    }

    private func apply(_ new: RemoteGame) {
        if let remote, new.version < remote.version { return }
        // Une réponse partie avant notre coup ne doit pas l'effacer de l'écran.
        if let pendingPly, new.moves.count <= pendingPly, new.isActive { return }
        let previous = remote
        if previous == nil {
            if new.moves.isEmpty { lastMoveAt = ProcessInfo.processInfo.systemUptime } else { moveTimes = nil }
        }
        remote = new
        receivedAt = ProcessInfo.processInfo.systemUptime
        now = receivedAt
        pendingPly = nil
        syncMoves(new.moves, audible: previous != nil)

        if !new.isActive {
            premove = nil
            viewedPly = nil
            game.restoreOutcome(outcome)
            if !isCorrespondence { account.noteActiveGame(nil) }
            if previous?.isActive ?? true {
                if previous != nil { services.feedback.play(.gameEnd) }
                archive()
                showResult = true
            }
        } else {
            if !isCorrespondence { account.noteActiveGame(id) }
            playPremoveIfPossible()
        }
        if let next = new.nextGameId, previous?.nextGameId == nil {
            onNextGame(next)
        }
    }

    /// Chronomètre les coups vus en direct, un par un. Une partie rejointe en cours de route, ou dont
    /// plusieurs coups arrivent d'un bloc, n'est pas chronométrée : aucun temps n'est inventé.
    private func timeMoves() {
        guard var times = moveTimes else { return }
        let count = game.moves.count
        if count == times.count { return }
        let uptime = ProcessInfo.processInfo.systemUptime
        guard count == times.count + 1 else {
            moveTimes = nil
            return
        }
        times.append(max(0, uptime - lastMoveAt))
        moveTimes = times
        lastMoveAt = uptime
    }

    private func syncMoves(_ moves: [String], audible: Bool) {
        let local = game.moves.map(\.move.uci)
        if local == moves { return }
        var added: [PlayedMove] = []
        if moves.count > local.count, Array(moves.prefix(local.count)) == local {
            for uci in moves.dropFirst(local.count) {
                guard let move = Move(uci: uci), let played = try? game.play(move) else { break }
                added.append(played)
            }
        } else {
            var rebuilt = Game()
            for uci in moves {
                guard let move = Move(uci: uci), (try? rebuilt.play(move)) != nil else { break }
            }
            game = rebuilt
        }
        if audible, let last = added.last { playSound(for: last) }
    }

    private func playSound(for played: PlayedMove) {
        if played.isCheck {
            services.feedback.play(.check)
        } else if played.isCastling {
            services.feedback.play(.castle)
        } else if played.captured != nil {
            services.feedback.play(.capture)
        } else {
            services.feedback.play(.move)
        }
    }

    // MARK: - Coups

    func humanPlay(_ move: Move) {
        guard interactiveColor != nil, let played = try? game.play(move) else { return }
        let ply = game.moves.count - 1
        pendingPly = ply
        notice = nil
        playSound(for: played)
        Task { [weak self] in await self?.submit(move, ply: ply) }
    }

    /// Envoie le coup, en réessayant tant que le réseau est coupé : le serveur ignore les doublons.
    private func submit(_ move: Move, ply: Int) async {
        while pendingPly == ply, !Task.isCancelled {
            do {
                let envelope: GameEnvelope = try await account.request("POST", "/games/\(id)/move", body: MoveRequest(uci: move.uci, ply: ply))
                connection = .connected
                apply(envelope.game)
                return
            } catch let error as APIError where error.isNetworkFailure {
                connection = .reconnecting
                try? await Task.sleep(for: .seconds(1.5))
            } catch {
                // Coup refusé : on revient à l'état du serveur.
                pendingPly = nil
                if let remote { syncMoves(remote.moves, audible: false) }
                notice = (error as? APIError)?.message
                resync()
                return
            }
        }
    }

    func setPremove(_ move: Move?) {
        guard premoveColor != nil || move == nil else { return }
        premove = move
        if move != nil { services.feedback.selection() }
    }

    private func playPremoveIfPossible() {
        guard let pending = premove, interactiveColor != nil else { return }
        premove = nil
        let legal = game.position.legalMoves().filter { $0.from == pending.from && $0.to == pending.to }
        if let move = legal.first(where: { $0.promotion == .queen }) ?? legal.first { humanPlay(move) }
    }

    // MARK: - Actions

    func resign() async { await act("resign") }
    func offerDraw() async { await act("draw/offer") }
    func answerDraw(accept: Bool) async { await act(accept ? "draw/accept" : "draw/decline") }
    func requestRematch() async { await act("rematch") }

    private func act(_ action: String) async {
        guard !isBusy else { return }
        isBusy = true
        defer { isBusy = false }
        do {
            let envelope: GameEnvelope = try await account.request("POST", "/games/\(id)/\(action)")
            notice = nil
            apply(envelope.game)
        } catch is CancellationError {
        } catch {
            notice = (error as? APIError)?.message ?? APIError.unreachable.message
        }
    }

    // MARK: - Pendule et archive

    private func tick() {
        now = ProcessInfo.processInfo.systemUptime
        timeMoves()
        guard isActive, isClockRunning(myColor) else { return }
        let left = remaining(myColor)
        if left <= 10, !lowTimeWarned {
            lowTimeWarned = true
            services.feedback.play(.lowTime)
        } else if left > 10 {
            lowTimeWarned = false
        }
    }

    /// Partie archivée dans l'historique local, si elle y figure.
    var archivedRecord: SavedGame? {
        services.store.games.first { $0.setup.mode == .online(gameID: id) }
    }

    private func archive() {
        guard let remote, let outcome, archivedRecord == nil else { return }
        let setup = GameSetup(
            mode: .online(gameID: id),
            humanColor: myColor,
            timeControl: timeControl,
            whiteName: remote.white.username,
            blackName: remote.black.username,
            assists: .none
        )
        var record = SavedGame(setup: setup)
        record.startedAt = Date(timeIntervalSince1970: Double(remote.createdAt) / 1000)
        record.endedAt = .now
        record.outcome = outcome
        record.plyCount = game.moves.count
        timeMoves()
        record.moveTimes = moveTimes?.count == game.moves.count ? moveTimes : nil
        let date = record.startedAt.formatted(.iso8601.year().month().day().dateSeparator(.dash)).replacingOccurrences(of: "-", with: ".")
        record.pgn = game.pgn(tags: [
            PGNTag("Event", remote.rated ? "Cavalier Émeraude - partie classée" : "Cavalier Émeraude - partie amicale"),
            PGNTag("Site", "Cavalier Émeraude"),
            PGNTag("Date", date),
            PGNTag("Round", "-"),
            PGNTag("White", remote.white.username),
            PGNTag("Black", remote.black.username),
        ] + (isCorrespondence ? [] : [
            PGNTag("WhiteElo", "\(remote.white.rating)"),
            PGNTag("BlackElo", "\(remote.black.rating)"),
        ]) + [
            PGNTag("TimeControl", TimeControl(initialMs: remote.initialMs, incrementMs: remote.incrementMs).pgnValue),
        ])
        services.store.archive(record)
    }
}

extension PieceColor {
    /// Lettre utilisée par l'API : « w » ou « b ».
    var wireValue: String { self == .white ? "w" : "b" }
}
