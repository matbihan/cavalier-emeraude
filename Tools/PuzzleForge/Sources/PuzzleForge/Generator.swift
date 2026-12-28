import ChessCore
import Foundation
import StockfishKit

/// Fabrique des problèmes à partir de parties jouées par Stockfish bridé contre lui-même :
/// chaque erreur d'un camp est une occasion tactique pour l'autre, retenue seulement si
/// Stockfish à pleine force y trouve un coup nettement supérieur à tous les autres.
struct Generator {
    let engine = StockfishEngine.shared
    /// Profondeur du premier tri, puis de la confirmation.
    let scanDepth = 12
    let confirmDepth = 18
    /// Avantage minimal du meilleur coup, écart minimal avec le deuxième, plafond du deuxième (centipions).
    let winThreshold = 300
    let gapThreshold = 250
    let secondCeiling = 150

    var quotas: [PuzzleTheme: Int]
    var found: [Puzzle] = []
    var seen: Set<String> = []

    var isComplete: Bool { quotas.values.allSatisfy { $0 <= 0 } }

    mutating func run(maxGames: Int) async {
        var gameIndex = 0
        while !isComplete, gameIndex < maxGames {
            gameIndex += 1
            await playGame()
            let left = quotas.filter { $0.value > 0 }.map { "\($0.key.rawValue):\($0.value)" }.sorted().joined(separator: " ")
            log("partie \(gameIndex) — \(found.count) problèmes — reste \(left)")
        }
    }

    // MARK: - Partie source

    private mutating func playGame() async {
        await engine.newGame()
        var game = Game()
        let skills = [Int.random(in: 0...6), Int.random(in: 0...6)]
        while !game.isOver, game.moves.count < 140 {
            let ply = game.moves.count
            let opening = ply < 8
            let result = await engine.search(
                fen: game.initialPosition.fen,
                moves: game.moves.map(\.move.uci),
                limit: .depth(opening ? 6 : Int.random(in: 2...5)),
                multiPV: opening ? 4 : 1,
                skillLevel: opening ? 20 : skills[ply % 2]
            )
            // Ouvertures variées : un des quatre premiers choix, tant qu'il reste jouable.
            let choices = opening
                ? result.lines.filter { $0.score.clampedCentipawns > -80 }.compactMap(\.moves.first)
                : []
            guard let uci = choices.randomElement() ?? result.bestMove,
                  let move = Move(uci: uci), (try? game.play(move)) != nil
            else { break }
            if ply >= 10, !game.isOver, !isComplete {
                await examine(game.position)
            }
        }
    }

    // MARK: - Détection

    private func classify(_ lines: [EngineLine]) -> PuzzleTheme? {
        guard lines.count >= 2 else { return nil }
        let best = lines[0].score, second = lines[1].score
        if case .mate(let n) = best, (1...3).contains(n) {
            if case .mate(let m) = second, m > 0, m <= n { return nil }
            return n == 1 ? .mateIn1 : n == 2 ? .mateIn2 : .mateIn3
        }
        guard case .centipawns(let cp) = best, cp >= winThreshold else { return nil }
        let other = second.clampedCentipawns
        return other <= secondCeiling && cp - other >= gapThreshold ? .advantage : nil
    }

    private mutating func examine(_ position: Position) async {
        let key = position.fen.split(separator: " ").prefix(2).joined(separator: " ")
        guard !seen.contains(key) else { return }
        let scan = await engine.search(fen: position.fen, limit: .depth(scanDepth), multiPV: 2)
        guard let theme = classify(scan.lines), quotas[theme, default: 0] > 0 else { return }
        seen.insert(key)
        guard let moves = await solution(from: position, theme: theme) else { return }

        let puzzle = Puzzle(id: "", fen: position.fen, moves: moves, theme: theme, level: level(position, moves: moves, theme: theme))
        guard (try? puzzle.validate()) != nil else { return }
        found.append(puzzle)
        quotas[theme, default: 0] -= 1
    }

    /// Construit la solution en exigeant, à chaque coup du joueur, un coup unique à la profondeur de confirmation.
    private func solution(from start: Position, theme: PuzzleTheme) async -> [String]? {
        var position = start
        var moves: [String] = []
        let maxSolverMoves = theme.mateLength ?? 3
        for step in 0..<maxSolverMoves {
            let analysis = await engine.search(fen: position.fen, limit: .depth(confirmDepth), multiPV: 2)
            guard let best = analysis.lines.first, let uci = best.moves.first, let move = Move(uci: uci) else { return nil }

            if let length = theme.mateLength {
                // Le mat doit rester de la longueur annoncée, sans autre mat aussi rapide.
                guard best.score == .mate(length - step) else { return nil }
                if analysis.lines.count > 1, case .mate(let m) = analysis.lines[1].score, m > 0, m <= length - step {
                    // Au dernier coup, plusieurs mats sont admis : l'application les accepte tous.
                    if step < length - 1 { return nil }
                }
            } else {
                let unique = analysis.lines.count == 1 || classify(analysis.lines) == .advantage
                if !unique {
                    // La suite n'est plus forcée : le problème s'arrête au coup précédent.
                    return step == 0 ? nil : Array(moves.dropLast())
                }
            }

            position = position.applying(move)
            moves.append(uci)
            if position.legalMoves().isEmpty || step == maxSolverMoves - 1 { break }

            // Meilleure défense selon le moteur.
            let defence = await engine.search(fen: position.fen, limit: .depth(confirmDepth))
            guard let replyUCI = defence.bestMove, let reply = Move(uci: replyUCI) else { break }
            position = position.applying(reply)
            moves.append(replyUCI)
            if position.legalMoves().isEmpty { return nil }
        }
        if moves.count % 2 == 0 { moves.removeLast() }
        return moves.isEmpty ? nil : moves
    }

    /// Difficulté estimée : longueur de la solution, et premier coup discret (ni prise ni échec) plus dur à voir.
    private func level(_ position: Position, moves: [String], theme: PuzzleTheme) -> Int {
        guard let first = Move(uci: moves[0]) else { return 3 }
        let quiet = position.capturedPiece(by: first) == nil && !position.applying(first).isCheck
        let solverMoves = (moves.count + 1) / 2
        let base = switch theme {
        case .mateIn1: 1
        case .mateIn2: 2
        case .mateIn3: 4
        case .advantage: solverMoves + 1
        }
        return min(5, base + (quiet ? 1 : 0))
    }
}

func log(_ message: String) {
    FileHandle.standardError.write(Data((message + "\n").utf8))
}
