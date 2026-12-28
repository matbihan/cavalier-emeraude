import ChessCore
import Foundation
import StockfishKit

/// Contrôle par Stockfish des exercices tactiques des leçons : à chaque coup attendu, le coup de la
/// leçon doit être le premier choix du moteur, ou valoir autant que lui à 30 centipions près.
func verifyLessons() async -> Int {
    let engine = StockfishEngine.shared
    var failures = 0
    for lesson in LessonCatalog.all {
        for (index, step) in lesson.steps.enumerated() {
            guard let line = step.exercise, step.engineChecked else { continue }
            guard var position = try? Position(fen: line.fen) else { failures += 1; continue }
            for (ply, uci) in line.moves.enumerated() {
                guard let move = Move(uci: uci) else { failures += 1; break }
                if ply % 2 == 0 {
                    let analysis = await engine.search(fen: position.fen, limit: .depth(22), multiPV: 3)
                    let best = analysis.lines.first
                    let played = analysis.lines.first { $0.moves.first == uci }
                    let accepted = Set([uci] + (ply == 0 ? line.alternatives : []))
                    let isMateStep = line.endsInMate
                    var ok = false
                    if let best, let played {
                        if isMateStep {
                            ok = played.score == best.score
                        } else {
                            ok = best.score.clampedCentipawns - played.score.clampedCentipawns <= 30
                        }
                    }
                    // Unicité : aucun coup refusé par la leçon ne doit valoir le coup attendu.
                    var rival: EngineLine?
                    if let played, !isMateStep || ply < line.moves.count - 1 {
                        rival = analysis.lines.first { line in
                            guard let first = line.moves.first, !accepted.contains(first) else { return false }
                            if isMateStep {
                                // Dans une suite de mat, seul un mat aussi rapide est un rival.
                                guard case .mate(let mine) = played.score, case .mate(let other) = line.score else { return false }
                                return other > 0 && other <= mine
                            }
                            return played.score.clampedCentipawns - line.score.clampedCentipawns < 100
                        }
                    }
                    let describe = { (line: EngineLine?) in line.map { "\($0.moves.first ?? "?") \($0.score)" } ?? "absent des 3 premiers" }
                    if !ok {
                        failures += 1
                        log("✗ \(lesson.id) étape \(index + 1) coup \(uci) : attendu \(describe(played)), moteur \(describe(best))")
                    } else if let rival {
                        failures += 1
                        log("✗ \(lesson.id) étape \(index + 1) coup \(uci) : le coup \(describe(rival)) vaut presque autant (\(describe(played)))")
                    } else {
                        log("✓ \(lesson.id) étape \(index + 1) coup \(uci) : \(describe(played))")
                    }
                }
                guard position.isLegal(move) else { failures += 1; break }
                position = position.applying(move)
            }
        }
    }
    log(failures == 0 ? "Tous les exercices contrôlés sont confirmés par le moteur." : "\(failures) exercice(s) à corriger.")
    return failures
}
