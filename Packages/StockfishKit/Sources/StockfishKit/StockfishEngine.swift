import CStockfish
import Foundation

/// Évaluation renvoyée par le moteur, du point de vue du camp au trait.
public enum EngineScore: Sendable, Hashable, Codable {
    case centipawns(Int)
    /// Mat en `n` coups (négatif : le camp au trait se fait mater).
    case mate(Int)

    /// Valeur en centipions bornée, pratique pour comparer deux évaluations.
    public var clampedCentipawns: Int {
        switch self {
        case .centipawns(let cp): max(-2000, min(2000, cp))
        case .mate(let n): n > 0 ? 2000 : -2000
        }
    }
}

/// Une variante principale calculée par le moteur.
public struct EngineLine: Sendable, Hashable {
    /// Rang MultiPV (1 = meilleure ligne).
    public var rank: Int
    public var depth: Int
    public var score: EngineScore
    /// Coups en notation UCI.
    public var moves: [String]
}

public struct SearchResult: Sendable {
    /// Coup choisi par le moteur (UCI), `nil` s'il n'y a aucun coup légal.
    public var bestMove: String?
    /// Variantes à la plus grande profondeur atteinte, triées par rang.
    public var lines: [EngineLine]
}

public enum SearchLimit: Sendable, Hashable {
    case depth(Int)
    case moveTime(milliseconds: Int)
}

/// Accès asynchrone au moteur Stockfish embarqué (protocole UCI). Une seule recherche à la fois ;
/// les appels concurrents sont mis en file d'attente.
public actor StockfishEngine {
    public static let shared = StockfishEngine()

    private var isStarted = false
    private var isBusy = false
    private var queue: [CheckedContinuation<Void, Never>] = []
    private var readyWaiter: CheckedContinuation<Void, Never>?
    private var searchWaiter: CheckedContinuation<SearchResult, Never>?
    private var currentLines: [Int: EngineLine] = [:]
    public private(set) var engineName: String = "Stockfish"

    private init() {}

    // MARK: - Démarrage

    private func startIfNeeded() async {
        guard !isStarted else { return }
        isStarted = true

        let (stream, continuation) = AsyncStream<String>.makeStream()
        Thread.detachNewThread {
            while let cString = sf_read_line() {
                continuation.yield(String(cString: cString))
                free(cString)
            }
            continuation.finish()
        }
        Task { [weak self] in
            for await line in stream { await self?.receive(line) }
        }
        sf_start()

        send("uci")
        if let big = Bundle.module.path(forResource: "nn-1c0000000000", ofType: "nnue"),
           let small = Bundle.module.path(forResource: "nn-37f18f62d772", ofType: "nnue") {
            send("setoption name EvalFile value \(big)")
            send("setoption name EvalFileSmall value \(small)")
        }
        send("setoption name Threads value \(max(1, min(4, ProcessInfo.processInfo.activeProcessorCount - 2)))")
        send("setoption name Hash value 32")
        await waitUntilReady()
    }

    private func waitUntilReady() async {
        await withCheckedContinuation { continuation in
            readyWaiter = continuation
            send("isready")
        }
    }

    private nonisolated func send(_ command: String) {
        sf_send(command)
    }

    // MARK: - Recherche

    /// Lance une recherche sur la position donnée.
    /// - Parameters:
    ///   - fen: position de départ.
    ///   - moves: coups UCI joués depuis `fen` (permet au moteur de voir les répétitions).
    ///   - skillLevel: option « Skill Level » de Stockfish, de 0 (faible) à 20 (pleine force).
    public func search(
        fen: String,
        moves: [String] = [],
        limit: SearchLimit,
        multiPV: Int = 1,
        skillLevel: Int = 20
    ) async -> SearchResult {
        await acquire()
        defer { release() }
        await startIfNeeded()

        send("setoption name MultiPV value \(max(1, multiPV))")
        send("setoption name Skill Level value \(max(0, min(20, skillLevel)))")
        send("position fen \(fen)" + (moves.isEmpty ? "" : " moves " + moves.joined(separator: " ")))
        currentLines = [:]

        return await withTaskCancellationHandler {
            await withCheckedContinuation { continuation in
                searchWaiter = continuation
                switch limit {
                case .depth(let depth): send("go depth \(max(1, depth))")
                case .moveTime(let ms): send("go movetime \(max(10, ms))")
                }
            }
        } onCancel: {
            sf_send("stop")
        }
    }

    /// Vide la table de transposition : à appeler entre deux parties.
    public func newGame() async {
        await acquire()
        defer { release() }
        await startIfNeeded()
        send("ucinewgame")
        await waitUntilReady()
    }

    private func acquire() async {
        if isBusy {
            await withCheckedContinuation { queue.append($0) }
        } else {
            isBusy = true
        }
    }

    private func release() {
        if queue.isEmpty {
            isBusy = false
        } else {
            queue.removeFirst().resume()
        }
    }

    // MARK: - Lecture de la sortie UCI

    private func receive(_ line: String) {
        if line == "readyok" {
            readyWaiter?.resume()
            readyWaiter = nil
        } else if line.hasPrefix("id name ") {
            engineName = String(line.dropFirst(8))
        } else if line.hasPrefix("info "), let parsed = Self.parseInfo(line) {
            currentLines[parsed.rank] = parsed
        } else if line.hasPrefix("bestmove") {
            let parts = line.split(separator: " ")
            let best = parts.count > 1 && parts[1] != "(none)" ? String(parts[1]) : nil
            let lines = currentLines.values.sorted { $0.rank < $1.rank }
            searchWaiter?.resume(returning: SearchResult(bestMove: best, lines: lines))
            searchWaiter = nil
        }
    }

    /// Analyse une ligne « info depth … multipv … score cp|mate … pv … ».
    static func parseInfo(_ line: String) -> EngineLine? {
        let tokens = line.split(separator: " ")
        // Les bornes (fail-high / fail-low) ne sont pas des évaluations exactes.
        guard !tokens.contains("upperbound"), !tokens.contains("lowerbound") else { return nil }
        var depth: Int?, rank = 1, score: EngineScore?, moves: [String] = []
        var i = 1
        while i < tokens.count {
            switch tokens[i] {
            case "depth" where i + 1 < tokens.count:
                depth = Int(tokens[i + 1]); i += 2
            case "multipv" where i + 1 < tokens.count:
                rank = Int(tokens[i + 1]) ?? 1; i += 2
            case "score" where i + 2 < tokens.count:
                if let value = Int(tokens[i + 2]) {
                    score = tokens[i + 1] == "mate" ? .mate(value) : .centipawns(value)
                }
                i += 3
            case "pv":
                moves = tokens[(i + 1)...].map(String.init)
                i = tokens.count
            default:
                i += 1
            }
        }
        guard let depth, let score, !moves.isEmpty else { return nil }
        return EngineLine(rank: rank, depth: depth, score: score, moves: moves)
    }
}
