import Foundation

/// Évaluation d'une position du point de vue des Blancs.
public enum Evaluation: Hashable, Sendable, Codable {
    case centipawns(Int)
    /// Mat forcé en `n` coups : `n > 0` pour les Blancs, `n < 0` pour les Noirs.
    case mate(Int)
    /// Partie terminée sur l'échiquier : 1 (mat des Blancs), 0,5 (pat ou position morte), 0.
    case finished(whiteScore: Double)

    /// Valeur en centipions bornée à ±`limit`.
    public func centipawns(limit: Int) -> Int {
        switch self {
        case .centipawns(let cp): max(-limit, min(limit, cp))
        case .mate(let n): n > 0 ? limit : -limit
        case .finished(let score): score > 0.5 ? limit : score < 0.5 ? -limit : 0
        }
    }

    /// Espérance de gain des Blancs, entre 0 et 1 : courbe logistique 1 / (1 + 10^(−cp / 400)),
    /// l'évaluation étant bornée à ±2000 centipions.
    public var whiteExpectedScore: Double {
        if case .finished(let score) = self { return score }
        return 1 / (1 + pow(10, -Double(centipawns(limit: 2000)) / 400))
    }

    public func expectedScore(for color: PieceColor) -> Double {
        color == .white ? whiteExpectedScore : 1 - whiteExpectedScore
    }
}

/// Qualité d'un coup, d'après la perte d'espérance de gain qu'il entraîne.
public enum MoveQuality: Int, Comparable, Codable, Sendable, CaseIterable, Hashable {
    case excellent, good, inaccuracy, mistake, blunder

    public static func < (lhs: MoveQuality, rhs: MoveQuality) -> Bool { lhs.rawValue < rhs.rawValue }

    /// Seuils : moins de 2 % d'espérance perdue, 5 %, 10 %, 20 %, au-delà.
    public init(expectedLoss: Double) {
        self = switch expectedLoss {
        case ..<0.02: .excellent
        case ..<0.05: .good
        case ..<0.10: .inaccuracy
        case ..<0.20: .mistake
        default: .blunder
        }
    }
}

public struct MoveReview: Hashable, Sendable, Codable {
    /// Rang du coup dans la partie (0 = premier demi-coup).
    public var ply: Int
    public var mover: PieceColor
    /// Espérance de gain perdue par ce coup (≥ 0).
    public var expectedLoss: Double
    /// Perte en centipions, évaluations bornées à ±1000 (≥ 0).
    public var centipawnLoss: Int
    public var quality: MoveQuality
    /// Le coup joué est le premier choix du moteur.
    public var isBest: Bool
}

public struct SideSummary: Hashable, Sendable {
    public var moveCount = 0
    public var counts: [MoveQuality: Int] = [:]
    /// Perte moyenne en centipions par coup, `nil` si aucun coup.
    public var averageCentipawnLoss: Double?

    public func count(_ quality: MoveQuality) -> Int { counts[quality] ?? 0 }
}

/// Bilan d'une partie à partir des évaluations du moteur, position par position.
public struct GameReview: Hashable, Sendable {
    public var moves: [MoveReview]

    /// - Parameters:
    ///   - evaluations: une évaluation par position, de la position initiale à la position finale
    ///     (donc un élément de plus que de coups).
    ///   - firstMover: camp qui joue le premier coup.
    ///   - playedBest: pour chaque coup, vrai s'il est le premier choix du moteur ; sa perte est alors
    ///     nulle par définition, ce qui évite le bruit entre deux recherches de profondeur égale.
    public init(evaluations: [Evaluation], firstMover: PieceColor, playedBest: [Bool]) {
        var reviews: [MoveReview] = []
        var mover = firstMover
        for ply in 0..<max(0, evaluations.count - 1) {
            let before = evaluations[ply], after = evaluations[ply + 1]
            let isBest = ply < playedBest.count && playedBest[ply]
            let sign = mover == .white ? 1 : -1
            let loss = isBest ? 0 : max(0, before.expectedScore(for: mover) - after.expectedScore(for: mover))
            let cpLoss = isBest ? 0 : max(0, sign * (before.centipawns(limit: 1000) - after.centipawns(limit: 1000)))
            reviews.append(MoveReview(
                ply: ply, mover: mover, expectedLoss: loss, centipawnLoss: cpLoss,
                quality: MoveQuality(expectedLoss: loss), isBest: isBest
            ))
            mover = mover.opposite
        }
        moves = reviews
    }

    public func summary(for color: PieceColor) -> SideSummary {
        var summary = SideSummary()
        var totalLoss = 0
        for move in moves where move.mover == color {
            summary.moveCount += 1
            summary.counts[move.quality, default: 0] += 1
            totalLoss += move.centipawnLoss
        }
        if summary.moveCount > 0 {
            summary.averageCentipawnLoss = Double(totalLoss) / Double(summary.moveCount)
        }
        return summary
    }

    /// Coups clés : les erreurs et erreurs majeures les plus coûteuses, dans l'ordre de la partie.
    public func keyMoments(limit: Int = 5) -> [MoveReview] {
        moves
            .filter { $0.quality >= .mistake }
            .sorted { $0.expectedLoss > $1.expectedLoss }
            .prefix(limit)
            .sorted { $0.ply < $1.ply }
    }
}
