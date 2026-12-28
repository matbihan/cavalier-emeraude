import ChessCore
import Foundation
import StockfishKit
import SwiftUI

/// Qualité d'un coup, d'après la perte d'espérance de gain mesurée par Stockfish.
/// Méthode documentée dans docs/ARCHITECTURE.md, « Explication des erreurs ».
typealias MoveGrade = MoveQuality

extension MoveQuality {
    var title: String {
        switch self {
        case .excellent: String(localized: "Excellent")
        case .good: String(localized: "Bon")
        case .inaccuracy: String(localized: "Imprécision")
        case .mistake: String(localized: "Erreur")
        case .blunder: String(localized: "Erreur majeure")
        }
    }

    var color: Color {
        switch self {
        case .excellent: Theme.emerald
        case .good: Theme.textSecondary
        case .inaccuracy: Theme.gold
        case .mistake: Color(hex: 0xE0803A)
        case .blunder: Theme.danger
        }
    }

    var symbol: String {
        switch self {
        case .excellent: "star.fill"
        case .good: "checkmark.circle.fill"
        case .inaccuracy: "questionmark.circle.fill"
        case .mistake: "exclamationmark.triangle.fill"
        case .blunder: "xmark.octagon.fill"
        }
    }
}

struct MoveFeedback: Equatable {
    /// Profondeur de recherche utilisée pour les deux évaluations comparées.
    static let analysisDepth = 12

    let grade: MoveGrade
    /// Coup joué, en notation française.
    let playedSAN: String
    /// Meilleur coup selon Stockfish, s'il diffère du coup joué.
    let bestSAN: String?
    /// Début de la variante principale de Stockfish (notation française), tel que renvoyé par le moteur.
    let bestLine: [String]
    /// Écart d'évaluation en pions entre le meilleur coup et le coup joué (≥ 0).
    let pawnLoss: Double
    /// Évaluation avant le coup, en pions, du point de vue du joueur (bornée à ±20).
    let evaluationBefore: Double
    let depth: Int

    /// Espérance de gain (entre 0 et 1) associée à une évaluation en centipions : courbe logistique
    /// de même forme que la formule Elo, 1 / (1 + 10^(−cp / 400)).
    static func expectedScore(_ score: EngineScore) -> Double {
        1 / (1 + pow(10, -Double(score.clampedCentipawns) / 400))
    }

    static func grade(best: EngineScore, played: EngineScore) -> MoveGrade {
        MoveQuality(expectedLoss: expectedScore(best) - expectedScore(played))
    }

    init(played: PlayedMove, before: Position, best: EngineLine, playedScore: EngineScore) {
        let isBest = best.moves.first == played.move.uci
        grade = isBest ? .excellent : Self.grade(best: best.score, played: playedScore)
        playedSAN = frenchSAN(played.san)
        depth = best.depth
        evaluationBefore = Double(best.score.clampedCentipawns) / 100
        pawnLoss = max(0, Double(best.score.clampedCentipawns - playedScore.clampedCentipawns) / 100)

        // Conversion de la variante UCI du moteur en notation lisible, sans rien y ajouter.
        var line: [String] = []
        var game = Game(position: before)
        for uci in best.moves.prefix(5) {
            guard let move = Move(uci: uci), let step = try? game.play(move) else { break }
            line.append(frenchSAN(step.san))
        }
        bestLine = line
        bestSAN = isBest ? nil : line.first
    }

    /// Vrai quand le coup coûte au moins un pion d'évaluation sans presque changer l'espérance de gain :
    /// la partie était déjà décidée (gagnée ou perdue), la qualité « Bon » serait trompeuse.
    var isCostlyInDecidedPosition: Bool {
        bestSAN != nil && pawnLoss >= 1 && (grade == .excellent || grade == .good)
    }

    var title: String {
        isCostlyInDecidedPosition ? String(localized: "Partie déjà décidée") : grade.title
    }

    var message: String {
        guard let bestSAN else {
            return String(localized: "\(playedSAN) est le premier choix de Stockfish.")
        }
        let loss = pawnLoss.formatted(.number.precision(.fractionLength(1)))
        if isCostlyInDecidedPosition {
            return String(localized: "\(playedSAN) coûte environ \(loss) pion(s) d'évaluation, mais l'espérance de gain change peu : la partie était déjà décidée. Stockfish préférait \(bestSAN).")
        }
        switch grade {
        case .excellent, .good:
            return String(localized: "\(playedSAN) est presque aussi fort que \(bestSAN), le premier choix de Stockfish.")
        case .inaccuracy, .mistake, .blunder:
            return String(localized: "\(playedSAN) coûte environ \(loss) pion(s) d'évaluation. Stockfish préférait \(bestSAN).")
        }
    }
}
