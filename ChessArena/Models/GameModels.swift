import ChessCore
import Foundation

nonisolated enum GameMode: Codable, Hashable, Sendable {
    /// Partie contre un adversaire virtuel (identifiant de 1 à 10).
    case ai(opponentID: Int)
    /// Deux joueurs sur le même appareil.
    case local
    /// Partie en ligne contre un autre joueur (identifiant de la partie sur le serveur).
    case online(gameID: String)

    var isOnline: Bool {
        if case .online = self { true } else { false }
    }
}

/// Aides disponibles contre l'ordinateur.
nonisolated struct Assists: Codable, Hashable, Sendable {
    var hints = true
    var undo = true
    var threats = true
    var explanations = true

    static let none = Assists(hints: false, undo: false, threats: false, explanations: false)
}

/// Paramètres d'une partie, choisis avant de jouer.
struct GameSetup: Codable, Hashable {
    var mode: GameMode
    /// Contre l'ordinateur ou en ligne : couleur du joueur.
    var humanColor: PieceColor = .white
    /// `nil` : partie sans pendule.
    var timeControl: TimeControl?
    var whiteName: String
    var blackName: String
    var assists = Assists()
    /// Partie locale : l'échiquier se retourne vers le joueur au trait.
    var autoFlip = true

    var opponent: Opponent? {
        if case .ai(let id) = mode { Opponent.byID(id) } else { nil }
    }

    nonisolated func name(of color: PieceColor) -> String {
        color == .white ? whiteName : blackName
    }

    /// Même partie, couleurs inversées (revanche).
    var rematch: GameSetup {
        var next = self
        next.humanColor = humanColor.opposite
        next.whiteName = blackName
        next.blackName = whiteName
        return next
    }
}

nonisolated enum HumanResult: Sendable {
    case win, loss, draw
}

/// Partie enregistrée dans l'historique local (ou partie en cours).
struct SavedGame: Codable, Identifiable, Hashable {
    var id = UUID()
    var startedAt = Date()
    var endedAt: Date?
    var setup: GameSetup
    var pgn = ""
    var outcome: GameOutcome?
    var plyCount = 0
    /// Temps de réflexion de chaque demi-coup, en secondes (parties enregistrées depuis la phase 5).
    /// `nil` si la partie n'a pas été chronométrée coup par coup du début à la fin.
    var moveTimes: [Double]?

    /// Résultat du point de vue du joueur (contre l'ordinateur ou en ligne ; indéfini en partie locale).
    nonisolated var humanResult: HumanResult? {
        guard setup.mode != .local, let outcome else { return nil }
        guard let winner = outcome.winner else { return .draw }
        return winner == setup.humanColor ? .win : .loss
    }
}

/// Partie en cours, sauvegardée après chaque coup pour pouvoir la reprendre.
struct GameSnapshot: Codable {
    var record: SavedGame
    var clock: ChessClock?
}

extension GameOutcome {
    /// Titre court : « Victoire des Blancs », « Partie nulle ».
    var title: String {
        switch self {
        case .win(.white, _): String(localized: "Victoire des Blancs")
        case .win(.black, _): String(localized: "Victoire des Noirs")
        case .draw: String(localized: "Partie nulle")
        }
    }

    /// Motif réglementaire de la fin de partie.
    var reasonText: String {
        switch self {
        case .win(_, .checkmate): String(localized: "par échec et mat")
        case .win(_, .resignation): String(localized: "par abandon")
        case .win(_, .timeout): String(localized: "au temps")
        case .draw(.stalemate): String(localized: "par pat")
        case .draw(.insufficientMaterial): String(localized: "position morte : matériel insuffisant")
        case .draw(.fivefoldRepetition): String(localized: "quintuple répétition de la position")
        case .draw(.seventyFiveMoves): String(localized: "règle des 75 coups")
        case .draw(.threefoldRepetition): String(localized: "triple répétition réclamée")
        case .draw(.fiftyMoves): String(localized: "règle des 50 coups réclamée")
        case .draw(.agreement): String(localized: "par accord mutuel")
        case .draw(.timeoutVersusInsufficientMaterial):
            String(localized: "temps écoulé, mais l'adversaire ne peut plus mater")
        }
    }
}

extension TimeControl {
    static let presets: [(category: Category, controls: [TimeControl])] = [
        (.bullet, [TimeControl(minutes: 1, increment: 0), TimeControl(minutes: 2, increment: 1)]),
        (.blitz, [TimeControl(minutes: 3, increment: 0), TimeControl(minutes: 3, increment: 2), TimeControl(minutes: 5, increment: 0)]),
        (.rapid, [TimeControl(minutes: 10, increment: 0), TimeControl(minutes: 15, increment: 10), TimeControl(minutes: 30, increment: 0)]),
        (.classical, [TimeControl(minutes: 60, increment: 30)]),
    ]
}

extension TimeControl.Category {
    nonisolated var frenchName: String {
        switch self {
        case .bullet: String(localized: "Bullet")
        case .blitz: String(localized: "Blitz")
        case .rapid: String(localized: "Rapide")
        case .classical: String(localized: "Classique")
        }
    }

    var symbol: String {
        switch self {
        case .bullet: "bolt.fill"
        case .blitz: "flame.fill"
        case .rapid: "hare.fill"
        case .classical: "hourglass"
        }
    }
}

extension Optional where Wrapped == TimeControl {
    var displayLabel: String {
        switch self {
        case .some(let control) where control.daysPerMove != nil: String(localized: "Correspondance · \(control.daysPerMove ?? 0) j par coup")
        case .some(let control): "\(control.category.frenchName) \(control.label)"
        case .none: String(localized: "Sans pendule")
        }
    }
}
