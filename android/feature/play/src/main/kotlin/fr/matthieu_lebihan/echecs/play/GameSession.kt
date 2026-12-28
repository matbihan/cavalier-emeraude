package fr.matthieu_lebihan.echecs.play

import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import fr.matthieu_lebihan.echecs.common.data.AppSettings
import fr.matthieu_lebihan.echecs.common.data.GameStore
import fr.matthieu_lebihan.echecs.common.data.SoundEffect
import fr.matthieu_lebihan.echecs.common.model.GameMode
import fr.matthieu_lebihan.echecs.common.model.GameSetup
import fr.matthieu_lebihan.echecs.common.model.GameSnapshot
import fr.matthieu_lebihan.echecs.common.model.Opponent
import fr.matthieu_lebihan.echecs.common.model.SavedGame
import fr.matthieu_lebihan.echecs.common.model.nowSeconds
import fr.matthieu_lebihan.echecs.core.ChessClock
import fr.matthieu_lebihan.echecs.core.Game
import fr.matthieu_lebihan.echecs.core.GameError
import fr.matthieu_lebihan.echecs.core.Move
import fr.matthieu_lebihan.echecs.core.PGNTag
import fr.matthieu_lebihan.echecs.core.PieceColor
import fr.matthieu_lebihan.echecs.core.PieceKind
import fr.matthieu_lebihan.echecs.core.PlayedMove
import fr.matthieu_lebihan.echecs.core.Position
import fr.matthieu_lebihan.echecs.core.Square
import fr.matthieu_lebihan.echecs.core.move
import fr.matthieu_lebihan.echecs.core.parse
import fr.matthieu_lebihan.echecs.core.pgn
import fr.matthieu_lebihan.echecs.core.MoveQuality
import fr.matthieu_lebihan.echecs.engine.ChessEngine
import fr.matthieu_lebihan.echecs.engine.EngineLine
import fr.matthieu_lebihan.echecs.engine.SearchLimit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max
import kotlin.random.Random

/** Sons et retours haptiques déclenchés par une partie (en production : `FeedbackPlayer`). */
interface GameSounds {
    fun play(effect: SoundEffect)

    /** Retour léger quand une pièce est sélectionnée ou un prémouvement enregistré. */
    fun selection()
}

/**
 * Services injectés dans une session de jeu.
 *
 * @param engine moteur partagé ; ses recherches sont sérialisées.
 * @param scope portée des coroutines de la session ; toutes s'exécutent sur son répartiteur (le fil principal en production).
 * @param now horloge des pendules, en secondes.
 * @param random source d'aléa des écarts volontaires, du répertoire et des encouragements.
 */
class GameServices(
    val engine: ChessEngine,
    val store: GameStore,
    val settings: AppSettings,
    val sounds: GameSounds,
    val scope: CoroutineScope,
    val now: () -> Double = ::nowSeconds,
    val random: Random = Random.Default,
    /** En-têtes PGN lisibles (« Event », « Site »), fournis par les ressources de l'application. */
    val pgnLabels: () -> PgnLabels = { PgnLabels() },
)

/** Valeurs des en-têtes PGN d'une partie locale ; « ? » est la valeur « inconnue » du format PGN. */
data class PgnLabels(val eventComputer: String = "?", val eventLocal: String = "?", val site: String = "?")

/** Texte à afficher, désigné par sa ressource pour rester traduisible et testable sans Android. */
data class GameMessage(@StringRes val id: Int, val args: List<String> = emptyList())

/**
 * Une partie en cours : règles, pendule, adversaire virtuel, aides et sauvegarde.
 * L'état lu par l'interface est observable par Compose. Non synchronisée : à utiliser depuis le fil de `scope`.
 */
class GameSession private constructor(
    private var record: SavedGame,
    private val liveGame: Game,
    private val clock: ChessClock?,
    greeting: GameMessage?,
    private val services: GameServices,
) {
    /** Nouvelle partie. */
    constructor(setup: GameSetup, services: GameServices) : this(
        record = SavedGame(setup = setup, moveTimes = emptyList()),
        liveGame = Game(),
        clock = setup.timeControl?.let { ChessClock(it) },
        greeting = setup.opponent?.let { GameMessage(it.greeting) },
        services = services,
    )

    val id: String = record.id
    val setup: GameSetup = record.setup

    /** Incrémenté à chaque modification de la partie ou de la pendule, qui ne sont pas observables par elles-mêmes. */
    private var revision by mutableIntStateOf(0)

    /** La partie. Sa lecture est observée par Compose : toute modification passe par [changed]. */
    val game: Game
        get() {
            observe()
            return liveGame
        }

    /** Horloge des pendules, rafraîchie dix fois par seconde pour l'affichage. */
    var now by mutableDoubleStateOf(services.now())
        private set

    /** Demi-coup consulté dans l'historique ; `null` : position en direct. */
    var viewedPly: Int? by mutableStateOf(null)
    var showThreats by mutableStateOf(false)
    var showResult by mutableStateOf(false)

    private var pendingPremove: Move? by mutableStateOf(null)

    /** Prémouvement en attente, modifié par [setPremove]. */
    val premove: Move? get() = pendingPremove
    var hint: Move? by mutableStateOf(null)
        private set
    var isLoadingHint by mutableStateOf(false)
        private set
    var isThinking by mutableStateOf(false)
        private set

    /** Vrai pendant que l'ordinateur évalue une proposition de nulle. */
    var isConsideringDraw by mutableStateOf(false)
        private set
    var opponentMessage: GameMessage? by mutableStateOf(greeting)
        private set
    var moveFeedback: MoveFeedback? by mutableStateOf(null)
        private set

    private val job = SupervisorJob(services.scope.coroutineContext[Job])
    private val scope = services.scope + job
    private var closed = false
    private var lowTimeWarned = false

    /** Instant où le camp au trait a commencé à réfléchir. */
    private var turnStartedAt = services.now()
    private var pausedAt: Double? = null
    private var aiJob: Job? = null

    /** Ouverte pendant que l'ordinateur a besoin du moteur : les analyses d'aide attendent sa fermeture. */
    private var computerGate: CompletableJob? = null
    private val analyses = HashMap<String, Deferred<EngineLine?>>()

    /** Recherches d'aide confiées au moteur (en cours ou en file d'attente). */
    private val helpSearches = HashSet<Job>()

    init {
        val time = services.now()
        now = time
        if (clock != null) {
            if (clock.activeColor == null) clock.start(liveGame.sideToMove, time) else clock.resume(time)
        }
        scope.launch {
            while (isActive) {
                delay(100)
                tick()
            }
        }
        scope.launch {
            try {
                services.engine.newGame()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // Moteur indisponible : la première recherche échouera à son tour et sera traitée là.
            }
        }
        if (isComputerTurn) requestComputerMove() else humanTurnBegan()
    }

    /** À appeler quand l'écran de jeu est fermé : arrête la session et sauvegarde la partie non terminée. */
    fun close() {
        if (closed) return
        if (!liveGame.isOver) persist()
        closed = true
        job.cancel()
    }

    // État dérivé

    val isLive: Boolean get() = viewedPly == null
    val displayedPly: Int get() = viewedPly ?: game.moves.size
    val displayedPosition: Position get() = game.position(atPly = displayedPly)
    val displayedMove: PlayedMove? get() = displayedPly.let { if (it > 0) game.moves[it - 1] else null }

    val isAgainstComputer: Boolean get() = setup.mode is GameMode.Ai

    private val isComputerTurn: Boolean
        get() = isAgainstComputer && !game.isOver && game.sideToMove != setup.humanColor

    /** Couleur affichée en bas de l'échiquier. */
    val bottomColor: PieceColor
        get() {
            if (isAgainstComputer) return setup.humanColor
            if (!setup.autoFlip) return PieceColor.white
            val position = displayedPosition
            // Mat ou pat : on garde le point de vue du joueur qui vient de jouer.
            if (game.isOver && displayedPly == game.moves.size && position.legalMoves().isEmpty()) {
                return position.sideToMove.opposite
            }
            return position.sideToMove
        }

    /** Camp que l'utilisateur peut déplacer maintenant. */
    val interactiveColor: PieceColor?
        get() = if (isLive && !game.isOver && !isComputerTurn) game.sideToMove else null

    /** Camp pour lequel un prémouvement peut être préparé (pendant le tour de l'ordinateur). */
    val premoveColor: PieceColor?
        get() = if (isLive && isComputerTurn && services.settings.premovesEnabled) setup.humanColor else null

    /** Temps restant de `color`, ou `null` sans pendule. */
    fun remaining(color: PieceColor): Double? {
        observe()
        return clock?.remaining(color, now)
    }

    val canUndo: Boolean
        get() {
            if (game.isOver || !isLive) return false
            if (isAgainstComputer) {
                if (!setup.assists.undo) return false
                return game.moves.any { it.piece.color == setup.humanColor }
            }
            return game.moves.isNotEmpty()
        }

    val canUseHint: Boolean get() = isAgainstComputer && setup.assists.hints && interactiveColor != null
    val canShowThreats: Boolean get() = isAgainstComputer && setup.assists.threats

    /** Pièces du joueur attaquées et mal défendues (non défendues, ou attaquées par une pièce de moindre valeur). */
    val threatenedSquares: Set<Square>
        get() {
            if (!showThreats || !canShowThreats || !isLive || game.isOver) return emptySet()
            val position = game.position
            val me = setup.humanColor
            val result = HashSet<Square>()
            for ((square, piece) in position.pieces(of = me)) {
                if (piece.kind == PieceKind.king) continue
                val attackers = position.attackers(of = square, by = me.opposite)
                if (attackers.isEmpty()) continue
                val cheapest = attackers.mapNotNull { position[it]?.kind?.value }.minOrNull() ?: 0
                val isDefended = position.isAttacked(square, by = me)
                if (!isDefended || cheapest < piece.kind.value) result.add(square)
            }
            return result
        }

    // Coups

    /** Coup demandé par l'utilisateur sur l'échiquier. */
    fun humanPlay(move: Move) {
        if (interactiveColor == null) return
        moveFeedback = null
        val before = liveGame.position
        val played = perform(move) ?: return
        if (isAgainstComputer && setup.assists.explanations) explain(played, before)
    }

    /** Enregistre (ou annule) un prémouvement, joué automatiquement dès que c'est possible. */
    fun setPremove(move: Move?) {
        if (premoveColor == null && move != null) return
        pendingPremove = move
        if (move != null) services.sounds.selection()
    }

    /** Retour haptique d'une sélection de pièce sur l'échiquier. */
    fun noteSelection() = services.sounds.selection()

    private fun perform(move: Move): PlayedMove? {
        val played = try {
            liveGame.play(move)
        } catch (_: GameError) {
            return null
        }
        val time = services.now()
        now = time
        clock?.press(time)
        record = record.copy(moveTimes = record.moveTimes?.plus(max(0.0, time - turnStartedAt)))
        turnStartedAt = time
        hint = null
        viewedPly = null
        changed()

        if (liveGame.isOver) {
            // Le son de fin de partie est joué par `finish()`.
            finish()
        } else {
            services.sounds.play(
                when {
                    played.isCheck -> SoundEffect.check
                    played.isCastling -> SoundEffect.castle
                    played.captured != null -> SoundEffect.capture
                    else -> SoundEffect.move
                },
            )
            persist()
            if (isComputerTurn) requestComputerMove() else humanTurnBegan()
        }
        return played
    }

    private fun humanTurnBegan() {
        if (liveGame.isOver) return
        val pending = pendingPremove
        if (pending != null) {
            pendingPremove = null
            // Promotion en prémouvement : dame par défaut.
            val legal = liveGame.position.legalMoves().filter { it.from == pending.from && it.to == pending.to }
            val move = legal.firstOrNull { it.promotion == PieceKind.queen } ?: legal.firstOrNull()
            if (move != null) {
                humanPlay(move)
                return
            }
        }
        if (isAgainstComputer && (setup.assists.explanations || setup.assists.hints)) {
            analysis(liveGame.position)
        }
    }

    /** Annule le dernier coup ; contre l'ordinateur, revient au dernier tour du joueur (deux demi-coups s'il a répondu). */
    fun undo() {
        if (!canUndo) return
        cancelComputerMove()
        isThinking = false
        pendingPremove = null
        hint = null
        moveFeedback = null
        liveGame.undo()
        if (isAgainstComputer && liveGame.sideToMove != setup.humanColor) liveGame.undo()
        val time = services.now()
        now = time
        clock?.start(liveGame.sideToMove, time)
        record = record.copy(moveTimes = record.moveTimes?.take(liveGame.moves.size))
        turnStartedAt = time
        changed()
        // Plus aucun coup : il n'y a plus rien à reprendre.
        if (liveGame.moves.isEmpty()) services.store.clearCurrent() else persist()
        if (isComputerTurn) requestComputerMove() else humanTurnBegan()
    }

    // Fins de partie décidées par les joueurs

    fun resign(color: PieceColor) {
        liveGame.resign(color)
        finish()
    }

    fun agreeToDraw() {
        liveGame.agreeToDraw()
        finish()
    }

    /** Réclame la nulle (triple répétition ou 50 coups) si elle est réclamable. */
    fun claimDraw() {
        try {
            liveGame.claimDraw()
        } catch (_: GameError) {
            return
        }
        finish()
    }

    /**
     * Proposition de nulle à l'ordinateur. Il accepte s'il n'est pas mieux d'après l'évaluation
     * de Stockfish (avantage du joueur ≥ −0,20 pion) et si 20 coups au moins ont été joués.
     */
    fun offerDrawToComputer() {
        val opponent = setup.opponent ?: return
        if (interactiveColor == null || isConsideringDraw) return
        val position = liveGame.position
        isConsideringDraw = true
        scope.launch {
            val line = try {
                analysis(position).await()
            } finally {
                isConsideringDraw = false
            }
            if (liveGame.position != position || liveGame.isOver) return@launch
            if (line != null && liveGame.moves.size >= 40 && line.score.clampedCentipawns >= -20) {
                opponentMessage = GameMessage(R.string.play_game_draw_accepted)
                agreeToDraw()
            } else {
                opponentMessage = GameMessage(R.string.play_game_draw_declined_format, listOf(opponent.name))
            }
        }
    }

    private fun finish() {
        val outcome = liveGame.outcome ?: return
        if (record.outcome != null) return
        val time = services.now()
        now = time
        clock?.stop(time)
        cancelComputerMove()
        isThinking = false
        pendingPremove = null
        hint = null
        viewedPly = null

        record = record.copy(
            pgn = currentPGN(),
            plyCount = liveGame.moves.size,
            outcome = outcome,
            endedAt = System.currentTimeMillis(),
        )
        services.store.archive(record)
        services.sounds.play(SoundEffect.gameEnd)

        val opponent = setup.opponent
        if (opponent != null) {
            opponentMessage = GameMessage(
                when (outcome.winner) {
                    null -> opponent.onDraw
                    setup.humanColor -> opponent.onLoss
                    else -> opponent.onWin
                },
            )
        }
        showResult = true
        changed()
    }

    // Pendule

    private fun tick() {
        val time = services.now()
        now = time
        if (clock == null || liveGame.isOver) return
        val flagged = clock.flagged(time)
        if (flagged != null) {
            liveGame.flagFall(flagged)
            finish()
            return
        }
        val watched = if (isAgainstComputer) setup.humanColor else liveGame.sideToMove
        if (clock.isRunning && clock.activeColor == watched) {
            val left = clock.remaining(watched, time)
            if (left <= 10 && !lowTimeWarned) {
                lowTimeWarned = true
                services.sounds.play(SoundEffect.lowTime)
            } else if (left > 10) {
                lowTimeWarned = false
            }
        }
    }

    /** Suspend ou relance les pendules quand l'écran de jeu quitte le premier plan ou y revient. */
    fun setActive(active: Boolean) {
        if (closed) return
        val time = services.now()
        now = time
        if (liveGame.isOver) return
        if (active) {
            clock?.resume(time)
            // Le temps passé en arrière-plan n'est pas du temps de réflexion.
            pausedAt?.let { turnStartedAt += time - it }
            pausedAt = null
        } else {
            clock?.pause(time)
            if (pausedAt == null) pausedAt = time
            persist()
        }
        changed()
    }

    // Sauvegarde

    private fun currentPGN(): String {
        val labels = services.pgnLabels()
        val event = if (isAgainstComputer) labels.eventComputer else labels.eventLocal
        val date = Instant.ofEpochMilli(record.startedAt).atZone(ZoneId.systemDefault()).toLocalDate().format(pgnDate)
        return liveGame.pgn(
            listOf(
                PGNTag("Event", event),
                PGNTag("Site", labels.site),
                PGNTag("Date", date),
                PGNTag("Round", "-"),
                PGNTag("White", setup.whiteName),
                PGNTag("Black", setup.blackName),
                PGNTag("TimeControl", setup.timeControl?.let { "${it.initialSeconds}+${it.incrementSeconds}" } ?: "-"),
            ),
        )
    }

    private fun persist() {
        if (closed || liveGame.moves.isEmpty() || liveGame.isOver) return
        record = record.copy(pgn = currentPGN(), plyCount = liveGame.moves.size)
        val paused = clock?.copy()?.also { it.pause(services.now()) }
        services.store.saveCurrent(GameSnapshot(record, paused))
    }

    // Ordinateur

    private fun requestComputerMove() {
        val opponent = setup.opponent ?: return
        cancelComputerMove()
        isThinking = true
        val ply = liveGame.moves.size
        val book = repertoireMove(opponent)
        var gate: CompletableJob? = null
        if (book == null) {
            // Le coup à jouer passe avant les aides : le moteur est libéré pour l'adversaire.
            gate = Job()
            computerGate = gate
            helpSearches.toList().forEach { it.cancel() }
        }
        aiJob = scope.launch {
            val started = services.now()
            val move = book ?: try {
                searchComputerMove(opponent)
            } finally {
                gate?.complete()
            }
            // Petit délai minimal pour que le coup de l'ordinateur reste lisible.
            val elapsed = services.now() - started
            if (elapsed < MINIMUM_THINKING_SECONDS) delay(((MINIMUM_THINKING_SECONDS - elapsed) * 1000).toLong())
            if (!isActive || liveGame.moves.size != ply || liveGame.isOver) return@launch
            isThinking = false
            if (move != null) perform(move)
        }
    }

    private fun cancelComputerMove() {
        aiJob?.cancel()
        aiJob = null
        computerGate?.complete()
        computerGate = null
    }

    /** Coup du répertoire d'ouvertures propre à l'adversaire, tant que la partie le suit. */
    private fun repertoireMove(opponent: Opponent): Move? {
        if (liveGame.initialPosition != Position.start) return null
        val position = liveGame.position
        val history = liveGame.moves.map { played -> played.san.filterNot { it == '+' || it == '#' } }
        val candidates = opponent.repertoire
            .filter { it.size > history.size && it.take(history.size) == history }
            .mapNotNull { position.move(fromSAN = it[history.size]) }
        return candidates.randomOrNull(services.random)
    }

    /** Stockfish, bridé selon le niveau : force, limite de recherche et écarts volontaires parmi les lignes MultiPV. */
    private suspend fun searchComputerMove(opponent: Opponent): Move? {
        val legal = liveGame.position.legalMoves()
        val level = opponent.level
        val result = try {
            services.engine.search(
                fen = liveGame.initialPosition.fen,
                moves = liveGame.moves.map { it.move.uci },
                limit = level.limit,
                multiPV = if (level.deviationChance > 0) 4 else 1,
                skillLevel = level.skill,
            )
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
        var choice = result?.bestMove
        if (result != null && level.deviationChance > 0 && services.random.nextDouble() < level.deviationChance) {
            result.lines.drop(1).randomOrNull(services.random)?.moves?.firstOrNull()?.let { choice = it }
        }
        val move = choice?.let { Move(it) }
        return if (move != null && legal.contains(move)) move else legal.randomOrNull(services.random)
    }

    // Aides fondées sur Stockfish

    /** Analyse (mise en cache par position) : meilleure ligne de Stockfish à profondeur fixe. */
    private fun analysis(position: Position): Deferred<EngineLine?> {
        val fen = position.fen
        analyses[fen]?.let { return it }
        val task = scope.async { runAnalysis(fen) }
        analyses[fen] = task
        return task
    }

    /**
     * Mène l'analyse à son terme en laissant passer l'ordinateur : une recherche interrompue parce qu'il
     * doit jouer est relancée dès qu'il a rendu le moteur.
     */
    private suspend fun runAnalysis(fen: String): EngineLine? {
        while (true) {
            while (true) {
                val gate = computerGate
                if (gate == null || gate.isCompleted) break
                gate.join()
            }
            val result = coroutineScope {
                val attempt = async {
                    try {
                        Result.success(services.engine.search(fen = fen, limit = SearchLimit.Depth(MoveFeedback.analysisDepth)).lines.firstOrNull())
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        Result.failure(error)
                    }
                }
                helpSearches.add(attempt)
                try {
                    attempt.await()
                } catch (_: CancellationException) {
                    // Annulation de la session : on s'arrête. Sinon la recherche a cédé la place à l'ordinateur.
                    ensureActive()
                    null
                } finally {
                    helpSearches.remove(attempt)
                }
            }
            if (result != null) {
                // Un échec du moteur n'est pas mis en cache : la prochaine demande réessaiera.
                if (result.isFailure) analyses.remove(fen)
                return result.getOrNull()
            }
        }
    }

    /** Demande le meilleur coup de Stockfish pour la position courante et le montre sur l'échiquier. */
    fun requestHint() {
        if (!canUseHint || isLoadingHint) return
        val position = liveGame.position
        isLoadingHint = true
        scope.launch {
            val line = try {
                analysis(position).await()
            } finally {
                isLoadingHint = false
            }
            if (liveGame.position != position) return@launch
            hint = line?.moves?.firstOrNull()?.let { Move(it) }
        }
    }

    /** Compare le coup joué au meilleur coup de Stockfish et prépare une explication chiffrée. */
    private fun explain(played: PlayedMove, before: Position) {
        val ply = liveGame.moves.size
        val bestTask = analysis(before)
        val afterTask = if (liveGame.isOver) null else analysis(played.positionAfter)
        scope.launch {
            val best = bestTask.await() ?: return@launch
            var playedScore = best.score
            if (best.moves.firstOrNull() != played.move.uci) {
                val after = afterTask?.await() ?: return@launch
                // L'évaluation « après » est du point de vue de l'adversaire : on l'inverse.
                playedScore = after.score.negated
            }
            if (liveGame.moves.size < ply || liveGame.moves[ply - 1] != played) return@launch
            val feedback = MoveFeedback(played, before, best, playedScore)
            // Ne pas remplacer une explication plus récente.
            if (liveGame.moves.lastOrNull { it.piece.color == setup.humanColor } != played) return@launch
            moveFeedback = feedback
            val opponent = setup.opponent
            if (feedback.grade == MoveQuality.excellent && opponent != null && !liveGame.isOver && services.random.nextInt(3) == 0) {
                opponentMessage = GameMessage(opponent.encouragements.random(services.random))
            }
        }
    }

    private fun observe(): Int = revision

    private fun changed() {
        revision += 1
    }

    companion object {
        private const val MINIMUM_THINKING_SECONDS = 0.45
        private val pgnDate = DateTimeFormatter.ofPattern("uuuu.MM.dd", Locale.ROOT)

        /** Reprise d'une partie sauvegardée. Renvoie `null` si le PGN enregistré est illisible ou la partie terminée. */
        fun resume(snapshot: GameSnapshot, services: GameServices): GameSession? {
            val game = try {
                Game.parse(snapshot.record.pgn).game
            } catch (_: Exception) {
                return null
            }
            if (game.isOver) return null
            return GameSession(snapshot.record, game, snapshot.clock?.copy(), greeting = null, services = services)
        }
    }
}
