package fr.matthieu_lebihan.echecs.engine

import kotlin.concurrent.thread
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Accès asynchrone au moteur Stockfish embarqué (protocole UCI). Une seule recherche à la fois ;
 * les appels concurrents attendent leur tour. Une recherche annulée envoie `stop` et attend la
 * réponse du moteur avant de rendre la main, pour que la suivante ne lise pas un `bestmove` périmé.
 */
class StockfishEngine internal constructor(
    private val transport: UciTransport,
    private val threads: Int,
) : ChessEngine {
    private val mutex = Mutex()
    private val stateLock = Any()
    private var started = false
    private var readyWaiter: CompletableDeferred<Unit>? = null
    private var searchWaiter: CompletableDeferred<SearchResult>? = null
    private var currentLines = HashMap<Int, EngineLine>()

    @Volatile
    var engineName: String = "Stockfish"
        private set

    private suspend fun startIfNeeded() {
        if (started) return
        started = true
        thread(name = "stockfish-reader", isDaemon = true) {
            while (true) {
                val line = transport.readLine() ?: break
                receive(line)
            }
        }
        transport.start()
        transport.send("uci")
        transport.send("setoption name Threads value $threads")
        transport.send("setoption name Hash value 32")
        waitUntilReady()
    }

    private suspend fun waitUntilReady() {
        val waiter = CompletableDeferred<Unit>()
        synchronized(stateLock) { readyWaiter = waiter }
        transport.send("isready")
        withContext(NonCancellable) { waiter.await() }
    }

    /**
     * Lance une recherche sur la position donnée.
     * @param moves coups UCI joués depuis `fen` (permet au moteur de voir les répétitions).
     * @param skillLevel option « Skill Level » de Stockfish, de 0 (faible) à 20 (pleine force).
     */
    override suspend fun search(
        fen: String,
        moves: List<String>,
        limit: SearchLimit,
        multiPV: Int,
        skillLevel: Int,
    ): SearchResult = mutex.withLock {
        startIfNeeded()
        transport.send("setoption name MultiPV value ${multiPV.coerceAtLeast(1)}")
        transport.send("setoption name Skill Level value ${skillLevel.coerceIn(0, 20)}")
        transport.send("position fen $fen" + if (moves.isEmpty()) "" else " moves " + moves.joinToString(" "))
        val waiter = CompletableDeferred<SearchResult>()
        synchronized(stateLock) {
            currentLines = HashMap()
            searchWaiter = waiter
        }
        when (limit) {
            is SearchLimit.Depth -> transport.send("go depth ${limit.depth.coerceAtLeast(1)}")
            is SearchLimit.MoveTime -> transport.send("go movetime ${limit.milliseconds.coerceAtLeast(10)}")
        }
        try {
            waiter.await()
        } catch (e: CancellationException) {
            transport.send("stop")
            withContext(NonCancellable) { waiter.await() }
            throw e
        }
    }

    /** Vide la table de transposition : à appeler entre deux parties. */
    override suspend fun newGame() = mutex.withLock {
        startIfNeeded()
        transport.send("ucinewgame")
        waitUntilReady()
    }

    private fun receive(line: String) {
        when {
            line == "readyok" -> synchronized(stateLock) {
                readyWaiter?.complete(Unit)
                readyWaiter = null
            }
            line.startsWith("id name ") -> engineName = line.removePrefix("id name ")
            line.startsWith("info ") -> parseInfo(line)?.let { parsed ->
                synchronized(stateLock) { currentLines[parsed.rank] = parsed }
            }
            line.startsWith("bestmove") -> {
                val parts = line.split(' ').filter { it.isNotEmpty() }
                val best = parts.getOrNull(1)?.takeIf { it != "(none)" }
                synchronized(stateLock) {
                    val lines = currentLines.values.sortedBy { it.rank }
                    searchWaiter?.complete(SearchResult(best, lines))
                    searchWaiter = null
                }
            }
        }
    }

    companion object {
        /** Moteur natif partagé par toute l'application (Stockfish ne tourne qu'une fois par processus). */
        val shared: StockfishEngine by lazy {
            StockfishEngine(NativeBridge, (Runtime.getRuntime().availableProcessors() - 2).coerceIn(1, 4))
        }

        /** Analyse une ligne « info depth … multipv … score cp|mate … pv … ». */
        fun parseInfo(line: String): EngineLine? {
            val tokens = line.split(' ').filter { it.isNotEmpty() }
            // Les bornes (fail-high / fail-low) ne sont pas des évaluations exactes.
            if ("upperbound" in tokens || "lowerbound" in tokens) return null
            var depth: Int? = null
            var rank = 1
            var score: EngineScore? = null
            var moves: List<String> = emptyList()
            var i = 1
            while (i < tokens.size) {
                when {
                    tokens[i] == "depth" && i + 1 < tokens.size -> {
                        depth = tokens[i + 1].toIntOrNull(); i += 2
                    }
                    tokens[i] == "multipv" && i + 1 < tokens.size -> {
                        rank = tokens[i + 1].toIntOrNull() ?: 1; i += 2
                    }
                    tokens[i] == "score" && i + 2 < tokens.size -> {
                        tokens[i + 2].toIntOrNull()?.let { value ->
                            score = if (tokens[i + 1] == "mate") EngineScore.Mate(value) else EngineScore.Centipawns(value)
                        }
                        i += 3
                    }
                    tokens[i] == "pv" -> {
                        moves = tokens.subList(i + 1, tokens.size).toList()
                        i = tokens.size
                    }
                    else -> i += 1
                }
            }
            val d = depth ?: return null
            val s = score ?: return null
            if (moves.isEmpty()) return null
            return EngineLine(rank, d, s, moves)
        }
    }
}
