import ChessCore
import Foundation
import Observation
import StockfishKit

/// Services partagés injectés dans une session de jeu.
struct GameServices {
    let settings: AppSettings
    let store: GameStore
    let feedback: FeedbackPlayer
}

/// Une partie en cours : règles, pendule, adversaire virtuel, aides et sauvegarde.
@Observable
final class GameSession: Identifiable {
    let id: UUID
    let setup: GameSetup

    private(set) var game: Game
    private(set) var clock: ChessClock?
    /// Horloge monotone, rafraîchie dix fois par seconde pour l'affichage des pendules.
    private(set) var now = ProcessInfo.processInfo.systemUptime

    /// Demi-coup consulté dans l'historique ; `nil` : position en direct.
    var viewedPly: Int?
    var showThreats = false
    var showResult = false

    private(set) var premove: Move?
    private(set) var hint: Move?
    private(set) var isLoadingHint = false
    private(set) var isThinking = false
    private(set) var opponentMessage: String?
    private(set) var moveFeedback: MoveFeedback?

    private var record: SavedGame
    private let services: GameServices
    private let engine = StockfishEngine.shared
    private var lowTimeWarned = false
    /// Instant où le camp au trait a commencé à réfléchir (horloge monotone).
    @ObservationIgnored private var turnStartedAt = ProcessInfo.processInfo.systemUptime
    @ObservationIgnored private var pausedAt: Double?
    @ObservationIgnored private var aiTask: Task<Void, Never>?
    @ObservationIgnored private var tickTask: Task<Void, Never>?
    @ObservationIgnored private var analyses: [String: Task<EngineLine?, Never>] = [:]

    // MARK: - Création

    init(setup: GameSetup, services: GameServices) {
        id = UUID()
        self.setup = setup
        self.services = services
        game = Game()
        clock = setup.timeControl.map(ChessClock.init(control:))
        record = SavedGame(setup: setup)
        record.id = id
        record.moveTimes = []
        opponentMessage = setup.opponent?.greeting
        begin()
    }

    /// Reprise d'une partie sauvegardée. Échoue si le PGN enregistré est illisible.
    init?(snapshot: GameSnapshot, services: GameServices) {
        guard let parsed = try? Game.parse(pgn: snapshot.record.pgn), !parsed.game.isOver else { return nil }
        id = snapshot.record.id
        setup = snapshot.record.setup
        self.services = services
        game = parsed.game
        clock = snapshot.clock
        record = snapshot.record
        begin()
    }

    private func begin() {
        let uptime = ProcessInfo.processInfo.systemUptime
        now = uptime
        if clock?.activeColor == nil {
            clock?.start(game.sideToMove, at: uptime)
        } else {
            clock?.resume(at: uptime)
        }
        tickTask = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .milliseconds(100))
                self?.tick()
            }
        }
        Task { await engine.newGame() }
        if isComputerTurn { requestComputerMove() } else { humanTurnBegan() }
    }

    /// À appeler quand l'écran de jeu est fermé.
    func close() {
        tickTask?.cancel()
        aiTask?.cancel()
        analyses.values.forEach { $0.cancel() }
        if !game.isOver { persist() }
    }

    // MARK: - État dérivé

    var isLive: Bool { viewedPly == nil }
    var displayedPly: Int { viewedPly ?? game.moves.count }
    var displayedPosition: Position { game.position(atPly: displayedPly) }
    var displayedMove: PlayedMove? { displayedPly > 0 ? game.moves[displayedPly - 1] : nil }

    private var isAgainstComputer: Bool {
        if case .ai = setup.mode { true } else { false }
    }

    private var isComputerTurn: Bool {
        isAgainstComputer && !game.isOver && game.sideToMove != setup.humanColor
    }

    /// Couleur affichée en bas de l'échiquier.
    var bottomColor: PieceColor {
        if isAgainstComputer { return setup.humanColor }
        guard setup.autoFlip else { return .white }
        // Mat ou pat : on garde le point de vue du joueur qui vient de jouer.
        if game.isOver, displayedPly == game.moves.count, displayedPosition.legalMoves().isEmpty {
            return displayedPosition.sideToMove.opposite
        }
        return displayedPosition.sideToMove
    }

    /// Camp que l'utilisateur peut déplacer maintenant.
    var interactiveColor: PieceColor? {
        guard isLive, !game.isOver, !isComputerTurn else { return nil }
        return game.sideToMove
    }

    /// Camp pour lequel un prémouvement peut être préparé (pendant le tour de l'ordinateur).
    var premoveColor: PieceColor? {
        guard isLive, isComputerTurn, services.settings.premovesEnabled else { return nil }
        return setup.humanColor
    }

    func remaining(_ color: PieceColor) -> Double? {
        clock?.remaining(color, at: now)
    }

    var canUndo: Bool {
        guard !game.isOver, isLive else { return false }
        if isAgainstComputer {
            guard setup.assists.undo else { return false }
            return game.moves.contains { $0.piece.color == setup.humanColor }
        }
        return !game.moves.isEmpty
    }

    var canUseHint: Bool { isAgainstComputer && setup.assists.hints && interactiveColor != nil }
    var canShowThreats: Bool { isAgainstComputer && setup.assists.threats }

    /// Pièces du joueur attaquées et mal défendues (non défendues, ou attaquées par une pièce de moindre valeur).
    var threatenedSquares: Set<Square> {
        guard showThreats, canShowThreats, isLive, !game.isOver else { return [] }
        let position = game.position
        let me = setup.humanColor
        var result: Set<Square> = []
        for (square, piece) in position.pieces(of: me) where piece.kind != .king {
            let attackers = position.attackers(of: square, by: me.opposite)
            guard !attackers.isEmpty else { continue }
            let cheapest = attackers.compactMap { position[$0]?.kind.value }.min() ?? 0
            let isDefended = position.isAttacked(square, by: me)
            if !isDefended || cheapest < piece.kind.value { result.insert(square) }
        }
        return result
    }

    // MARK: - Coups

    /// Coup demandé par l'utilisateur sur l'échiquier.
    func humanPlay(_ move: Move) {
        guard interactiveColor != nil else { return }
        moveFeedback = nil
        let before = game.position
        guard let played = perform(move) else { return }
        if isAgainstComputer, setup.assists.explanations {
            explain(played, from: before)
        }
    }

    /// Enregistre (ou annule) un prémouvement, joué automatiquement dès que c'est possible.
    func setPremove(_ move: Move?) {
        guard premoveColor != nil || move == nil else { return }
        premove = move
        if move != nil { services.feedback.selection() }
    }

    @discardableResult
    private func perform(_ move: Move) -> PlayedMove? {
        guard let played = try? game.play(move) else { return nil }
        let uptime = ProcessInfo.processInfo.systemUptime
        now = uptime
        clock?.press(at: uptime)
        record.moveTimes?.append(max(0, uptime - turnStartedAt))
        turnStartedAt = uptime
        hint = nil
        viewedPly = nil

        if game.isOver {
            // Le son de fin de partie est joué par `finish()`.
        } else if played.isCheck {
            services.feedback.play(.check)
        } else if played.isCastling {
            services.feedback.play(.castle)
        } else if played.captured != nil {
            services.feedback.play(.capture)
        } else {
            services.feedback.play(.move)
        }

        if game.isOver {
            finish()
        } else {
            persist()
            if isComputerTurn { requestComputerMove() } else { humanTurnBegan() }
        }
        return played
    }

    private func humanTurnBegan() {
        guard !game.isOver else { return }
        if let pending = premove {
            premove = nil
            // Promotion en prémouvement : dame par défaut.
            let legal = game.position.legalMoves().filter { $0.from == pending.from && $0.to == pending.to }
            if let move = legal.first(where: { $0.promotion == .queen }) ?? legal.first {
                humanPlay(move)
                return
            }
        }
        if isAgainstComputer, setup.assists.explanations || setup.assists.hints {
            _ = analysis(of: game.position)
        }
    }

    func undo() {
        guard canUndo else { return }
        aiTask?.cancel()
        isThinking = false
        premove = nil
        hint = nil
        moveFeedback = nil
        game.undo()
        if isAgainstComputer, game.sideToMove != setup.humanColor { game.undo() }
        let uptime = ProcessInfo.processInfo.systemUptime
        clock?.start(game.sideToMove, at: uptime)
        if let times = record.moveTimes { record.moveTimes = Array(times.prefix(game.moves.count)) }
        turnStartedAt = uptime
        persist()
        if isComputerTurn { requestComputerMove() } else { humanTurnBegan() }
    }

    // MARK: - Fins de partie décidées par les joueurs

    func resign(_ color: PieceColor) {
        game.resign(color)
        finish()
    }

    func agreeToDraw() {
        game.agreeToDraw()
        finish()
    }

    func claimDraw() {
        guard (try? game.claimDraw()) != nil else { return }
        finish()
    }

    /// Proposition de nulle à l'ordinateur. Il accepte s'il n'est pas mieux d'après l'évaluation
    /// de Stockfish (avantage du joueur ≥ −0,20 pion) et si 20 coups au moins ont été joués.
    func offerDrawToComputer() async {
        guard let opponent = setup.opponent, interactiveColor != nil else { return }
        let position = game.position
        let line = await analysis(of: position).value
        guard game.position == position, !game.isOver else { return }
        if let line, game.moves.count >= 40, line.score.clampedCentipawns >= -20 {
            opponentMessage = String(localized: "J'accepte la nulle.")
            agreeToDraw()
        } else {
            opponentMessage = String(localized: "\(opponent.name) refuse la nulle et préfère continuer.")
        }
    }

    private func finish() {
        guard let outcome = game.outcome else { return }
        let uptime = ProcessInfo.processInfo.systemUptime
        clock?.stop(at: uptime)
        aiTask?.cancel()
        isThinking = false
        premove = nil
        hint = nil
        viewedPly = nil

        record.pgn = currentPGN()
        record.plyCount = game.moves.count
        record.outcome = outcome
        record.endedAt = .now
        services.store.archive(record)
        services.feedback.play(.gameEnd)

        if let opponent = setup.opponent {
            opponentMessage = switch outcome.winner {
            case .none: opponent.onDraw
            case .some(setup.humanColor): opponent.onLoss
            case .some: opponent.onWin
            }
        }
        showResult = true
    }

    // MARK: - Pendule

    private func tick() {
        let uptime = ProcessInfo.processInfo.systemUptime
        now = uptime
        guard let clock, !game.isOver else { return }
        if let flagged = clock.flagged(at: uptime) {
            game.flagFall(flagged)
            finish()
            return
        }
        let watched = isAgainstComputer ? setup.humanColor : game.sideToMove
        if clock.activeColor == watched {
            let left = clock.remaining(watched, at: uptime)
            if left <= 10, !lowTimeWarned {
                lowTimeWarned = true
                services.feedback.play(.lowTime)
            } else if left > 10 {
                lowTimeWarned = false
            }
        }
    }

    /// Suspend ou relance les pendules quand l'application passe en arrière-plan (partie hors ligne).
    func setActive(_ active: Bool) {
        let uptime = ProcessInfo.processInfo.systemUptime
        now = uptime
        guard !game.isOver else { return }
        if active {
            clock?.resume(at: uptime)
            // Le temps passé en arrière-plan n'est pas du temps de réflexion.
            if let pausedAt { turnStartedAt += uptime - pausedAt }
            pausedAt = nil
        } else {
            clock?.pause(at: uptime)
            if pausedAt == nil { pausedAt = uptime }
            persist()
        }
    }

    // MARK: - Sauvegarde

    private func currentPGN() -> String {
        let event = isAgainstComputer ? "Cavalier Émeraude - partie contre l'ordinateur" : "Cavalier Émeraude - partie locale"
        let date = record.startedAt.formatted(.iso8601.year().month().day().dateSeparator(.omitted))
        let dotted = date.count == 8 ? "\(date.prefix(4)).\(date.dropFirst(4).prefix(2)).\(date.suffix(2))" : "????.??.??"
        return game.pgn(tags: [
            PGNTag("Event", event),
            PGNTag("Site", "Cavalier Émeraude iOS"),
            PGNTag("Date", dotted),
            PGNTag("Round", "-"),
            PGNTag("White", setup.whiteName),
            PGNTag("Black", setup.blackName),
            PGNTag("TimeControl", setup.timeControl.map { "\($0.initialSeconds)+\($0.incrementSeconds)" } ?? "-"),
        ])
    }

    private func persist() {
        guard !game.moves.isEmpty, !game.isOver else { return }
        record.pgn = currentPGN()
        record.plyCount = game.moves.count
        var paused = clock
        paused?.pause(at: ProcessInfo.processInfo.systemUptime)
        services.store.saveCurrent(GameSnapshot(record: record, clock: paused))
    }

    // MARK: - Ordinateur

    private func requestComputerMove() {
        guard let opponent = setup.opponent else { return }
        aiTask?.cancel()
        isThinking = true
        let ply = game.moves.count
        aiTask = Task { [weak self] in
            let started = ContinuousClock.now
            guard let self else { return }
            let move = await self.chooseComputerMove(for: opponent)
            // Petit délai minimal pour que le coup de l'ordinateur reste lisible.
            let elapsed = ContinuousClock.now - started
            if elapsed < .milliseconds(450) { try? await Task.sleep(for: .milliseconds(450) - elapsed) }
            guard !Task.isCancelled, self.game.moves.count == ply, !self.game.isOver else { return }
            self.isThinking = false
            if let move { self.perform(move) }
        }
    }

    private func chooseComputerMove(for opponent: Opponent) async -> Move? {
        let position = game.position
        let legal = position.legalMoves()

        // 1. Répertoire d'ouvertures propre à l'adversaire.
        if game.initialPosition == .start {
            let history = game.moves.map { $0.san.filter { !"+#".contains($0) } }
            let candidates = opponent.repertoire
                .filter { $0.count > history.count && Array($0.prefix(history.count)) == history }
                .compactMap { position.move(fromSAN: $0[history.count]) }
            if let pick = candidates.randomElement() { return pick }
        }

        // 2. Stockfish, bridé selon le niveau.
        let level = opponent.level
        let result = await engine.search(
            fen: game.initialPosition.fen,
            moves: game.moves.map(\.move.uci),
            limit: level.limit,
            multiPV: level.deviationChance > 0 ? 4 : 1,
            skillLevel: level.skill
        )
        var choice = result.bestMove
        if level.deviationChance > 0, Double.random(in: 0..<1) < level.deviationChance,
           let alternative = result.lines.dropFirst().randomElement()?.moves.first {
            choice = alternative
        }
        if let choice, let move = Move(uci: choice), legal.contains(move) { return move }
        return legal.randomElement()
    }

    // MARK: - Aides fondées sur Stockfish

    /// Analyse (mise en cache par position) : meilleure ligne de Stockfish à profondeur fixe.
    private func analysis(of position: Position) -> Task<EngineLine?, Never> {
        let fen = position.fen
        if let existing = analyses[fen] { return existing }
        let engine = engine
        let task = Task { await engine.search(fen: fen, limit: .depth(MoveFeedback.analysisDepth)).lines.first }
        analyses[fen] = task
        return task
    }

    func requestHint() async {
        guard canUseHint else { return }
        let position = game.position
        isLoadingHint = true
        let line = await analysis(of: position).value
        isLoadingHint = false
        guard game.position == position, let uci = line?.moves.first, let move = Move(uci: uci) else { return }
        hint = move
    }

    /// Compare le coup joué au meilleur coup de Stockfish et prépare une explication chiffrée.
    private func explain(_ played: PlayedMove, from before: Position) {
        let ply = game.moves.count
        let bestTask = analysis(of: before)
        let afterTask = game.isOver ? nil : analysis(of: played.positionAfter)
        Task { [weak self] in
            guard let best = await bestTask.value else { return }
            var playedScore = best.score
            if best.moves.first != played.move.uci {
                guard let after = await afterTask?.value else { return }
                // L'évaluation « après » est du point de vue de l'adversaire : on l'inverse.
                playedScore = after.score.negated
            }
            guard let self, self.game.moves.count >= ply, self.game.moves[ply - 1] == played else { return }
            let feedback = MoveFeedback(played: played, before: before, best: best, playedScore: playedScore)
            // Ne pas remplacer une explication plus récente.
            guard self.game.moves.last(where: { $0.piece.color == self.setup.humanColor }) == played else { return }
            self.moveFeedback = feedback
            if feedback.grade == .excellent, let opponent = self.setup.opponent, !self.game.isOver, Int.random(in: 0..<3) == 0 {
                self.opponentMessage = opponent.encouragements.randomElement()
            }
        }
    }
}

extension EngineScore {
    var negated: EngineScore {
        switch self {
        case .centipawns(let cp): .centipawns(-cp)
        case .mate(let n): .mate(-n)
        }
    }
}
