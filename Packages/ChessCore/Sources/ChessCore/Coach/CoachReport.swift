import Foundation

/// Faiblesse que le coach sait reconnaître. Chacune repose sur un décompte vérifiable.
public enum WeaknessKind: String, Codable, Sendable, CaseIterable, Hashable {
    /// Pièces laissées en prise.
    case hangingPieces
    /// Gains de matériel ou mats forcés non joués.
    case missedTactics
    /// Roi laissé au centre.
    case kingSafety
    /// Positions gagnantes non gagnées.
    case conversion
    /// Phase de jeu nettement plus faible que les autres.
    case opening, middlegame, endgame
    /// Finales de pions.
    case pawnEndings
    /// Erreurs jouées en moins de trois secondes.
    case hastyErrors
    /// Trop de temps dépensé dans les dix premiers coups.
    case openingTime
}

/// Renvoi vers un coup précis d'une partie analysée.
public struct MoveReference: Hashable, Sendable, Codable {
    public var gameID: String
    public var ply: Int

    public init(gameID: String, ply: Int) {
        self.gameID = gameID
        self.ply = ply
    }
}

public struct Weakness: Hashable, Sendable, Identifiable {
    public var kind: WeaknessKind
    /// Gravité de 0 à 1, pour classer les faiblesses entre elles.
    public var severity: Double
    /// Nombre de cas relevés (coups ou parties selon la faiblesse).
    public var occurrences: Int
    /// Taille de l'échantillon auquel `occurrences` se rapporte (parties ou coups).
    public var sample: Int
    /// Mesure propre à la faiblesse : perte moyenne d'espérance par coup pour une phase,
    /// part du temps pour `openingTime`.
    public var measure: Double?
    /// Coups qui illustrent la faiblesse, les plus coûteux d'abord.
    public var examples: [MoveReference]

    public var id: WeaknessKind { kind }
}

/// Diagnostic du coach sur une série de parties analysées.
public struct CoachReport: Hashable, Sendable {
    /// Nombre de parties analysées en dessous duquel aucune faiblesse n'est annoncée.
    public static let minimumGames = 3
    /// Temps de réflexion en dessous duquel une erreur est dite précipitée.
    public static let hastySeconds = 3.0

    public var gameCount: Int
    public var moveCount: Int
    /// Perte moyenne d'espérance de gain par coup, toutes phases confondues.
    public var averageLoss: Double?
    public var lossByPhase: [GamePhase: Double]
    public var movesByPhase: [GamePhase: Int]
    /// Faiblesses relevées, de la plus grave à la moins grave. Vide tant que l'échantillon est trop petit.
    public var weaknesses: [Weakness]
    /// Erreurs du joueur pour lesquelles le moteur proposait un autre coup, les plus coûteuses d'abord.
    public var errors: [MoveReference]

    public var isReliable: Bool { gameCount >= Self.minimumGames }

    public init(games: [CoachGame]) {
        gameCount = games.count
        let all = games.flatMap { game in game.moves.map { (game: game, move: $0) } }
        moveCount = all.count
        averageLoss = all.isEmpty ? nil : all.reduce(0) { $0 + $1.move.expectedLoss } / Double(all.count)

        var lossByPhase: [GamePhase: Double] = [:], movesByPhase: [GamePhase: Int] = [:]
        for phase in GamePhase.allCases {
            let moves = all.filter { $0.move.phase == phase }
            movesByPhase[phase] = moves.count
            if !moves.isEmpty { lossByPhase[phase] = moves.reduce(0) { $0 + $1.move.expectedLoss } / Double(moves.count) }
        }
        self.lossByPhase = lossByPhase
        self.movesByPhase = movesByPhase

        let ranked = all.filter(\.move.isError).sorted { $0.move.expectedLoss > $1.move.expectedLoss }
        func references(_ keep: (CoachMove) -> Bool) -> [MoveReference] {
            ranked.filter { keep($0.move) }.map { MoveReference(gameID: $0.game.id, ply: $0.move.ply) }
        }
        errors = ranked.filter { $0.move.betterMove != nil }.map { MoveReference(gameID: $0.game.id, ply: $0.move.ply) }

        guard games.count >= Self.minimumGames else {
            weaknesses = []
            return
        }
        var found: [Weakness] = []
        let gameTotal = Double(games.count)

        // Pièces en prise, occasions manquées : au moins deux cas et un cas toutes les deux parties.
        let hung = references(\.hungPiece)
        if hung.count >= 2, Double(hung.count) / gameTotal >= 0.5 {
            found.append(Weakness(
                kind: .hangingPieces, severity: min(1, Double(hung.count) / gameTotal / 2),
                occurrences: hung.count, sample: games.count, measure: nil, examples: hung
            ))
        }
        let missed = references { $0.missedCapture || $0.missedMate }
        if missed.count >= 2, Double(missed.count) / gameTotal >= 0.5 {
            found.append(Weakness(
                kind: .missedTactics, severity: min(1, Double(missed.count) / gameTotal / 2),
                occurrences: missed.count, sample: games.count, measure: nil, examples: missed
            ))
        }

        // Roi au centre : parties d'au moins douze coups sans roque avant le douzième.
        let longGames = games.filter { $0.moveCount >= CoachGame.castlingDeadline }
        let uncastled = longGames.filter { ($0.castledAtMove ?? .max) > CoachGame.castlingDeadline }
        if uncastled.count >= 2, Double(uncastled.count) / Double(longGames.count) >= 0.5 {
            let share = Double(uncastled.count) / Double(longGames.count)
            found.append(Weakness(
                kind: .kingSafety, severity: share * 0.8, occurrences: uncastled.count, sample: longGames.count,
                measure: nil, examples: references(\.exposedKing)
            ))
        }

        // Positions gagnantes non gagnées.
        let winning = games.filter(\.hadWinningPosition)
        let spoiled = winning.filter { $0.result != .win }
        if spoiled.count >= 2, Double(spoiled.count) / Double(winning.count) >= 0.4 {
            let ids = Set(spoiled.map(\.id))
            found.append(Weakness(
                kind: .conversion, severity: Double(spoiled.count) / Double(winning.count),
                occurrences: spoiled.count, sample: winning.count, measure: nil,
                examples: ranked.filter { ids.contains($0.game.id) }.map { MoveReference(gameID: $0.game.id, ply: $0.move.ply) }
            ))
        }

        // Phase la plus faible : au moins quinze coups, perte 1,4 fois supérieure à la moyenne et d'au moins 3 %.
        if let average = averageLoss,
           let worst = lossByPhase.filter({ (movesByPhase[$0.key] ?? 0) >= 15 }).max(by: { $0.value < $1.value }),
           worst.value >= 0.03, worst.value >= average * 1.4 {
            let kind: WeaknessKind = switch worst.key {
            case .opening: .opening
            case .middlegame: .middlegame
            case .endgame: .endgame
            }
            found.append(Weakness(
                kind: kind, severity: min(1, worst.value / 0.10), occurrences: all.count { $0.move.phase == worst.key && $0.move.isError },
                sample: movesByPhase[worst.key] ?? 0, measure: worst.value, examples: references { $0.phase == worst.key }
            ))
        }

        // Finales de pions : au moins six coups, deux erreurs, 5 % de perte moyenne.
        let pawnMoves = all.filter(\.move.isPawnEnding)
        let pawnErrors = references(\.isPawnEnding)
        if pawnMoves.count >= 6, pawnErrors.count >= 2 {
            let loss = pawnMoves.reduce(0) { $0 + $1.move.expectedLoss } / Double(pawnMoves.count)
            if loss >= 0.05 {
                found.append(Weakness(
                    kind: .pawnEndings, severity: min(1, loss / 0.10), occurrences: pawnErrors.count,
                    sample: pawnMoves.count, measure: loss, examples: pawnErrors
                ))
            }
        }

        // Erreurs précipitées : parmi les erreurs chronométrées, au moins trois et la moitié jouées en moins de 3 s.
        let timedErrors = ranked.filter { $0.move.seconds != nil }
        let hasty = references { ($0.seconds ?? .infinity) < Self.hastySeconds }
        if hasty.count >= 3, Double(hasty.count) / Double(timedErrors.count) >= 0.5 {
            found.append(Weakness(
                kind: .hastyErrors, severity: Double(hasty.count) / Double(timedErrors.count) * 0.7,
                occurrences: hasty.count, sample: timedErrors.count, measure: nil, examples: hasty
            ))
        }

        // Temps d'ouverture : part du temps initial dépensée sur les dix premiers coups, parties avec pendule.
        let shares: [Double] = games.compactMap { game in
            guard let initial = game.initialSeconds, initial > 0, game.moveCount >= 10,
                  game.moves.allSatisfy({ $0.seconds != nil }) else { return nil }
            return game.moves.prefix(10).reduce(0) { $0 + ($1.seconds ?? 0) } / initial
        }
        if shares.count >= 2 {
            let mean = shares.reduce(0, +) / Double(shares.count)
            if mean >= 0.3 {
                found.append(Weakness(
                    kind: .openingTime, severity: min(1, mean / 0.6), occurrences: shares.count { $0 >= 0.3 },
                    sample: shares.count, measure: mean, examples: []
                ))
            }
        }

        weaknesses = found.sorted { ($0.severity, $1.kind.rawValue) > ($1.severity, $0.kind.rawValue) }
    }
}
