package fr.matthieu_lebihan.echecs.online

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.setValue
import fr.matthieu_lebihan.echecs.common.data.GameStore
import fr.matthieu_lebihan.echecs.common.data.SoundEffect
import fr.matthieu_lebihan.echecs.common.model.Assists
import fr.matthieu_lebihan.echecs.common.model.GameMode
import fr.matthieu_lebihan.echecs.common.model.GameSetup
import fr.matthieu_lebihan.echecs.common.model.HumanResult
import fr.matthieu_lebihan.echecs.common.model.SavedGame
import fr.matthieu_lebihan.echecs.core.DrawReason
import fr.matthieu_lebihan.echecs.core.Game
import fr.matthieu_lebihan.echecs.core.GameOutcome
import fr.matthieu_lebihan.echecs.core.Move
import fr.matthieu_lebihan.echecs.core.PGNTag
import fr.matthieu_lebihan.echecs.core.PieceColor
import fr.matthieu_lebihan.echecs.core.PieceKind
import fr.matthieu_lebihan.echecs.core.PlayedMove
import fr.matthieu_lebihan.echecs.core.Position
import fr.matthieu_lebihan.echecs.core.TimeControl
import fr.matthieu_lebihan.echecs.core.WinReason
import fr.matthieu_lebihan.echecs.core.pgn
import fr.matthieu_lebihan.echecs.network.ApiError
import fr.matthieu_lebihan.echecs.network.RemoteGame
import fr.matthieu_lebihan.echecs.network.RemotePlayer
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Sons et retours haptiques d'une partie ; l'application fournit `FeedbackPlayer`, les tests un faux. */
interface GameFeedback {
    fun play(effect: SoundEffect)
    fun selection()
}

/** Lettre utilisée par l'API : « w » ou « b ». */
val PieceColor.wireValue: String get() = if (this == PieceColor.white) "w" else "b"

/** Cadence décrite en millisecondes par le serveur. */
fun timeControl(initialMs: Int, incrementMs: Int): TimeControl =
    TimeControl(minutes = 0, increment = incrementMs / 1000).copy(initialSeconds = initialMs / 1000)

/**
 * Une partie en ligne. Le serveur fait autorité : cette session affiche son état, joue les coups de façon
 * optimiste et se resynchronise après toute coupure. À utiliser depuis le fil de `scope` uniquement.
 */
class OnlineGameSession(
    val id: String,
    private val account: AccountModel,
    private val services: Services,
    private val scope: CoroutineScope,
    private val onNextGame: (String) -> Unit,
) {
    /** Ce dont la session a besoin autour d'elle. */
    class Services(
        val store: GameStore,
        val feedback: GameFeedback,
        val texts: Texts,
        val premovesEnabled: () -> Boolean,
        /** Horloge monotone, en secondes. */
        val clock: () -> Double = { System.nanoTime() / 1e9 },
        val timing: Timing = Timing(),
    )

    /** Délais de la synchronisation, en millisecondes (raccourcis dans les tests). */
    class Timing(
        val tick: Long = 100,
        /** Attente après un échec réseau de l'interrogation longue, multipliée par le nombre d'échecs (5 au plus). */
        val pollBackoff: Long = 1000,
        /** Pause quand le serveur répond aussitôt sans changement (interrogation courte). */
        val shortPollPause: Long = 1000,
        val submitRetry: Long = 1500,
    )

    enum class Connection { connected, reconnecting }

    var remote: RemoteGame? by mutableStateOf(null)
        private set

    /** Partie locale, remplacée (jamais modifiée) à chaque coup pour que l'interface la voie changer. */
    var game: Game by mutableStateOf(Game(), neverEqualPolicy())
        private set
    var connection: Connection by mutableStateOf(Connection.connected)
        private set

    /** Horloge monotone, rafraîchie dix fois par seconde pour les pendules. */
    var now: Double by mutableStateOf(services.clock())
        private set
    var premove: Move? by mutableStateOf(null)
        private set
    var isBusy: Boolean by mutableStateOf(false)
        private set

    /** Erreur bloquante : partie introuvable ou session expirée. */
    var failure: String? by mutableStateOf(null)
        private set
    var notice: String? by mutableStateOf(null)
    var viewedPly: Int? by mutableStateOf(null)
    var showResult: Boolean by mutableStateOf(false)

    private var receivedAt = services.clock()

    /** Demi-coup joué localement et pas encore confirmé par le serveur. */
    private var pendingPly: Int? by mutableStateOf(null)
    private var lowTimeWarned = false
    private var moveTimes: MutableList<Double>? = ArrayList()
    private var lastMoveAt = services.clock()
    private var pollJob: Job? = null
    private var tickJob: Job? = null
    private var isPaused = false

    init {
        pollJob = scope.launch { pollLoop() }
        tickJob = scope.launch {
            while (true) {
                delay(services.timing.tick)
                tick()
            }
        }
    }

    /** Arrête la synchronisation. La partie continue côté serveur. */
    fun close() {
        pollJob?.cancel()
        tickJob?.cancel()
    }

    /**
     * Suspend la synchronisation (application en arrière-plan) : le serveur doit voir le joueur absent pour lui
     * notifier « à toi de jouer ». Un coup en cours d'envoi continue de l'être.
     */
    fun pause() {
        isPaused = true
        pollJob?.cancel()
    }

    /** Reprend la synchronisation après [pause]. */
    fun resume() {
        isPaused = false
        resync()
    }

    /** Relance immédiatement la synchronisation (retour à l'écran, bouton « Réessayer ») ; sans effet pendant une [pause]. */
    fun resync() {
        if (isPaused) return
        pollJob?.cancel()
        failure = null
        pollJob = scope.launch { pollLoop() }
    }

    // État dérivé

    val myColor: PieceColor get() = if (remote?.you == "b") PieceColor.black else PieceColor.white
    val isActive: Boolean get() = remote?.isActive ?: false
    val isCorrespondence: Boolean get() = remote?.daysPerMove != null
    val isLive: Boolean get() = viewedPly == null
    val displayedPly: Int get() = min(viewedPly ?: game.moves.size, game.moves.size)
    val displayedPosition: Position get() = game.position(atPly = displayedPly)
    val displayedMove: PlayedMove? get() = if (displayedPly > 0) game.moves[displayedPly - 1] else null

    val timeControl: TimeControl? get() = remote?.let { timeControl(it.initialMs, it.incrementMs) }

    fun player(color: PieceColor): RemotePlayer? = if (color == PieceColor.white) remote?.white else remote?.black

    val interactiveColor: PieceColor?
        get() = myColor.takeIf { isLive && isActive && pendingPly == null && !game.isOver && game.sideToMove == myColor }

    val premoveColor: PieceColor?
        get() = myColor.takeIf {
            // Par correspondance, un coup anticipé serait perdu dès l'écran fermé : le serveur ne le connaît pas.
            isLive && isActive && !isCorrespondence && !game.isOver && services.premovesEnabled() && (game.sideToMove != myColor || pendingPly != null)
        }

    /** Temps restant d'un camp, en secondes. */
    fun remaining(color: PieceColor): Double {
        val remote = remote ?: return 0.0
        var milliseconds = (if (color == PieceColor.white) remote.whiteMs else remote.blackMs).toDouble()
        // Tant qu'un coup n'est pas confirmé par le serveur, la pendule de son auteur tourne encore.
        if (remote.isActive && remote.running == color.wireValue) milliseconds -= (now - receivedAt) * 1000
        return max(0.0, milliseconds / 1000)
    }

    fun isClockRunning(color: PieceColor): Boolean = isActive && remote?.running == color.wireValue

    /** Secondes restantes pour jouer le premier coup avant annulation automatique. */
    val startCountdown: Int?
        get() {
            val remote = remote ?: return null
            val deadline = remote.startDeadlineMs ?: return null
            if (!remote.isActive) return null
            return max(0, ceil(deadline / 1000.0 - (now - receivedAt)).toInt())
        }

    val drawOfferedToMe: Boolean get() = isActive && remote?.drawOfferBy == myColor.opposite.wireValue
    val drawOfferedByMe: Boolean get() = isActive && remote?.drawOfferBy == myColor.wireValue
    val tournamentId: String? get() = remote?.tournamentId
    val rematchOfferedToMe: Boolean get() = remote?.rematchOfferBy == myColor.opposite.wireValue
    val rematchOfferedByMe: Boolean get() = remote?.rematchOfferBy == myColor.wireValue

    /**
     * Avant le premier coup de chaque camp, quitter annule la partie sans effet sur le classement.
     * En tournoi une partie n'est jamais annulée : quitter tôt compte comme un abandon.
     */
    val canAbort: Boolean get() = isActive && game.moves.size < 2 && tournamentId == null

    /** Issue réglementaire, telle que décidée par le serveur. */
    val outcome: GameOutcome?
        get() {
            val remote = remote ?: return null
            val result = remote.result ?: return null
            if (remote.status != "finished") return null
            return when {
                result == "1-0" || result == "0-1" -> {
                    val winner = if (result == "1-0") PieceColor.white else PieceColor.black
                    val reason = when (remote.reason) {
                        "checkmate" -> WinReason.checkmate
                        "resignation" -> WinReason.resignation
                        else -> WinReason.timeout
                    }
                    GameOutcome.Win(winner, reason)
                }
                remote.reason == "stalemate" -> GameOutcome.Draw(DrawReason.stalemate)
                remote.reason == "insufficient_material" -> GameOutcome.Draw(DrawReason.insufficientMaterial)
                remote.reason == "fifty_moves" -> GameOutcome.Draw(DrawReason.fiftyMoves)
                remote.reason == "repetition" -> GameOutcome.Draw(DrawReason.threefoldRepetition)
                remote.reason == "timeout_insufficient_material" -> GameOutcome.Draw(DrawReason.timeoutVersusInsufficientMaterial)
                else -> GameOutcome.Draw(DrawReason.agreement)
            }
        }

    val myResult: HumanResult?
        get() {
            val outcome = outcome ?: return null
            val winner = outcome.winner ?: return HumanResult.draw
            return if (winner == myColor) HumanResult.win else HumanResult.loss
        }

    /** Motif de fin en français. En ligne, répétition et 50 coups sont appliqués automatiquement. */
    val reasonText: String
        get() {
            val id = when (remote?.reason) {
                "checkmate" -> R.string.online_reason_checkmate
                "resignation" -> R.string.online_reason_resignation
                "timeout" -> R.string.online_reason_timeout
                "stalemate" -> R.string.online_reason_stalemate
                "insufficient_material" -> R.string.online_reason_insufficient_material
                "fifty_moves" -> R.string.online_reason_fifty_moves
                "repetition" -> R.string.online_reason_repetition
                "agreement" -> R.string.online_reason_agreement
                "timeout_insufficient_material" -> R.string.online_reason_timeout_insufficient
                "forfeit" -> R.string.online_reason_forfeit
                "aborted" -> R.string.online_reason_aborted
                else -> return ""
            }
            return services.texts.get(id)
        }

    /** Classement du joueur avant et après la partie (parties classées terminées). */
    val ratingChange: Pair<Int, Int>?
        get() {
            val me = player(myColor) ?: return null
            val after = me.ratingAfter ?: return null
            return me.rating to after
        }

    /** Pièces de couleur `color` capturées jusqu'à la position affichée. */
    fun capturedPieces(color: PieceColor): List<PieceKind> = game.capturedPieces(of = color, upToPly = displayedPly)

    // Synchronisation

    private suspend fun pollLoop() {
        var failures = 0
        while (true) {
            val since = remote?.version
            val started = services.clock()
            try {
                val received = account.api.game(id, since).game
                failures = 0
                connection = Connection.connected
                applyRemote(received)
                // Serveur en interrogation courte : on espace les appels nous-mêmes.
                if (received.version == since && services.clock() - started < 0.8) delay(services.timing.shortPollPause)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is ApiError && !isTransient(e)) {
                    failure = services.texts.describe(e)
                    return
                }
                // Reconnexion automatique, avec une attente qui s'allonge jusqu'à cinq fois le délai de base.
                failures += 1
                connection = Connection.reconnecting
                delay(services.timing.pollBackoff * min(5, failures))
            }
        }
    }

    /** Panne réseau, serveur en erreur ou limitation de débit : à réessayer. Le reste est définitif (404, 401…). */
    private fun isTransient(error: ApiError): Boolean =
        error.isNetworkFailure || error.status >= 500 || error.status == 429 || error.status == 408

    private fun applyRemote(new: RemoteGame) {
        val previous = remote
        if (previous != null && new.version < previous.version) return
        // Une réponse partie avant notre coup ne doit pas l'effacer de l'écran.
        pendingPly?.let { if (new.moves.size <= it && new.isActive) return }
        if (previous == null) {
            if (new.moves.isEmpty()) lastMoveAt = services.clock() else moveTimes = null
        }
        remote = new
        receivedAt = services.clock()
        now = receivedAt
        pendingPly = null
        syncMoves(new.moves, audible = previous != null)

        if (!new.isActive) {
            premove = null
            viewedPly = null
            val decided = outcome
            game = game.copy().also { it.restoreOutcome(decided) }
            if (!isCorrespondence) account.noteActiveGame(null)
            if (previous?.isActive ?: true) {
                if (previous != null) services.feedback.play(SoundEffect.gameEnd)
                archive()
                showResult = true
            }
        } else {
            if (!isCorrespondence) account.noteActiveGame(id)
            playPremoveIfPossible()
        }
        val next = new.nextGameId
        if (next != null && previous?.nextGameId == null) onNextGame(next)
    }

    /**
     * Chronomètre les coups vus en direct, un par un. Une partie rejointe en cours de route, ou dont
     * plusieurs coups arrivent d'un bloc, n'est pas chronométrée : aucun temps n'est inventé.
     */
    private fun timeMoves() {
        val times = moveTimes ?: return
        val count = game.moves.size
        if (count == times.size) return
        val uptime = services.clock()
        if (count != times.size + 1) {
            moveTimes = null
            return
        }
        times.add(max(0.0, uptime - lastMoveAt))
        lastMoveAt = uptime
    }

    private fun syncMoves(moves: List<String>, audible: Boolean) {
        val local = game.moves.map { it.move.uci }
        if (local == moves) return
        val added = ArrayList<PlayedMove>()
        if (moves.size > local.size && moves.subList(0, local.size) == local) {
            val extended = game.copy()
            for (uci in moves.drop(local.size)) {
                added.add(play(extended, uci) ?: break)
            }
            game = extended
        } else {
            val rebuilt = Game()
            for (uci in moves) {
                play(rebuilt, uci) ?: break
            }
            game = rebuilt
        }
        if (audible) added.lastOrNull()?.let { playSound(it) }
    }

    private fun play(game: Game, uci: String): PlayedMove? {
        val move = Move(uci) ?: return null
        return runCatching { game.play(move) }.getOrNull()
    }

    private fun playSound(played: PlayedMove) {
        services.feedback.play(
            when {
                played.isCheck -> SoundEffect.check
                played.isCastling -> SoundEffect.castle
                played.captured != null -> SoundEffect.capture
                else -> SoundEffect.move
            },
        )
    }

    // Coups

    fun humanPlay(move: Move) {
        if (interactiveColor == null) return
        val next = game.copy()
        val played = play(next, move.uci) ?: return
        game = next
        val ply = next.moves.size - 1
        pendingPly = ply
        notice = null
        playSound(played)
        scope.launch { submit(move, ply) }
    }

    /** Envoie le coup, en réessayant tant que le réseau est coupé : le serveur ignore les doublons. */
    private suspend fun submit(move: Move, ply: Int) {
        while (pendingPly == ply) {
            try {
                val received = account.api.move(id, move.uci, ply).game
                connection = Connection.connected
                applyRemote(received)
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is ApiError && e.isNetworkFailure) {
                    connection = Connection.reconnecting
                    delay(services.timing.submitRetry)
                } else {
                    // Coup refusé : on revient à l'état du serveur.
                    pendingPly = null
                    remote?.let { syncMoves(it.moves, audible = false) }
                    notice = services.texts.describe(e)
                    resync()
                    return
                }
            }
        }
    }

    fun choosePremove(move: Move?) {
        if (premoveColor == null && move != null) return
        premove = move
        if (move != null) services.feedback.selection()
    }

    private fun playPremoveIfPossible() {
        val pending = premove ?: return
        if (interactiveColor == null) return
        premove = null
        val legal = game.position.legalMoves().filter { it.from == pending.from && it.to == pending.to }
        (legal.firstOrNull { it.promotion == PieceKind.queen } ?: legal.firstOrNull())?.let { humanPlay(it) }
    }

    // Actions

    suspend fun resign() = act("resign")
    suspend fun offerDraw() = act("draw/offer")
    suspend fun answerDraw(accept: Boolean) = act(if (accept) "draw/accept" else "draw/decline")
    suspend fun requestRematch() = act("rematch")

    private suspend fun act(action: String) {
        if (isBusy) return
        isBusy = true
        try {
            val received = account.api.gameAction(id, action).game
            notice = null
            applyRemote(received)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            notice = services.texts.describe(e)
        } finally {
            isBusy = false
        }
    }

    // Pendule et archive

    private fun tick() {
        now = services.clock()
        timeMoves()
        if (!isActive || !isClockRunning(myColor)) return
        val left = remaining(myColor)
        if (left <= 10 && !lowTimeWarned) {
            lowTimeWarned = true
            services.feedback.play(SoundEffect.lowTime)
        } else if (left > 10) {
            lowTimeWarned = false
        }
    }

    /** Partie archivée dans l'historique local, si elle y figure. */
    val archivedRecord: SavedGame?
        get() = services.store.games.firstOrNull { it.setup.mode == GameMode.Online(id) }

    private fun archive() {
        val remote = remote ?: return
        val outcome = outcome ?: return
        if (archivedRecord != null) return
        timeMoves()
        val setup = GameSetup(
            mode = GameMode.Online(id),
            humanColor = myColor,
            timeControl = timeControl,
            whiteName = remote.white.username,
            blackName = remote.black.username,
            assists = Assists.none,
        )
        val date = DateTimeFormatter.ofPattern("yyyy.MM.dd").withZone(ZoneOffset.UTC).format(Instant.ofEpochMilli(remote.createdAt))
        val event = services.texts.get(if (remote.rated) R.string.online_pgn_event_rated else R.string.online_pgn_event_casual)
        val pgn = game.pgn(
            listOfNotNull(
                PGNTag("Event", event),
                PGNTag("Site", services.texts.get(R.string.online_pgn_site)),
                PGNTag("Date", date),
                PGNTag("Round", "-"),
                PGNTag("White", remote.white.username),
                PGNTag("Black", remote.black.username),
                PGNTag("WhiteElo", "${remote.white.rating}").takeIf { !isCorrespondence },
                PGNTag("BlackElo", "${remote.black.rating}").takeIf { !isCorrespondence },
                PGNTag("TimeControl", timeControl(remote.initialMs, remote.incrementMs).pgnValue),
            ),
        )
        services.store.archive(
            SavedGame(
                startedAt = remote.createdAt,
                endedAt = System.currentTimeMillis(),
                setup = setup,
                pgn = pgn,
                outcome = outcome,
                plyCount = game.moves.size,
                moveTimes = moveTimes?.takeIf { it.size == game.moves.size }?.toList(),
            ),
        )
    }
}
