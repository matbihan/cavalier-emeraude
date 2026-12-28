package fr.matthieu_lebihan.echecs.play

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import fr.matthieu_lebihan.echecs.common.data.CommonServices
import fr.matthieu_lebihan.echecs.common.data.SoundEffect
import fr.matthieu_lebihan.echecs.common.model.GameSetup
import fr.matthieu_lebihan.echecs.engine.StockfishEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Routes des écrans du module « Jouer ». */
object PlayRoutes {
    /** Partie active ([PlayServices.activeSession]) ; l'écran revient en arrière s'il n'y en a pas. */
    const val game = "play/game"
    const val history = "play/history"

    internal const val replayGameId = "gameId"
    internal const val replayPly = "ply"
    internal const val replayPattern = "play/replay/{$replayGameId}?$replayPly={$replayPly}"

    /** Relecture d'une partie de l'historique, éventuellement ouverte à un demi-coup donné. */
    fun replay(gameId: String, initialPly: Int? = null): String =
        "play/replay/$gameId" + if (initialPly != null) "?$replayPly=$initialPly" else ""
}

/**
 * Services du module « Jouer » : la partie locale active (à deux ou contre l'ordinateur).
 * Un seul exemplaire par processus, à utiliser depuis le fil principal.
 */
class PlayServices private constructor(context: Context) {
    private val common = CommonServices.get(context)

    private val gameServices = GameServices(
        engine = StockfishEngine.shared,
        store = common.gameStore,
        settings = common.settings,
        sounds = object : GameSounds {
            override fun play(effect: SoundEffect) = common.feedback.play(effect)
            override fun selection() = common.feedback.selection()
        },
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        // Horloge monotone : un changement d'heure du téléphone ne fausse pas les pendules.
        now = { SystemClock.elapsedRealtimeNanos() / 1e9 },
        pgnLabels = {
            val app = context.applicationContext
            PgnLabels(
                eventComputer = app.getString(R.string.play_pgn_event_computer),
                eventLocal = app.getString(R.string.play_pgn_event_local),
                site = app.getString(R.string.play_pgn_site),
            )
        },
    )

    /** Partie affichée par [PlayRoutes.game], ou `null`. État observable par Compose. */
    var activeSession: GameSession? by mutableStateOf(null)
        private set

    /** Démarre une nouvelle partie ; l'éventuelle partie en cours est abandonnée sans être archivée. */
    fun start(setup: GameSetup) {
        activeSession?.close()
        common.gameStore.clearCurrent()
        common.settings.lastSetup = setup
        activeSession = GameSession(setup, gameServices)
    }

    /** Reprend la partie sauvegardée. Renvoie `false` (et efface la sauvegarde illisible) si c'est impossible. */
    fun resume(): Boolean {
        // La partie affichée est d'abord fermée : sa sauvegarde est alors la plus récente.
        close()
        val snapshot = common.gameStore.current ?: return false
        val session = GameSession.resume(snapshot, gameServices)
        activeSession = session
        if (session == null) common.gameStore.clearCurrent()
        return session != null
    }

    /** Ferme la partie active ; si elle n'est pas terminée, elle reste sauvegardée et reprenable. */
    fun close() {
        activeSession?.close()
        activeSession = null
    }

    companion object {
        @Volatile private var instance: PlayServices? = null

        fun get(context: Context): PlayServices =
            instance ?: synchronized(this) { instance ?: PlayServices(context.applicationContext).also { instance = it } }
    }
}
