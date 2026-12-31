package fr.matthieu_lebihan.echecs.learn

import android.content.Context
import fr.matthieu_lebihan.echecs.common.AppBanner
import fr.matthieu_lebihan.echecs.common.BannerCenter
import fr.matthieu_lebihan.echecs.common.data.CommonServices
import fr.matthieu_lebihan.echecs.common.data.GameStore
import fr.matthieu_lebihan.echecs.common.model.HumanResult
import fr.matthieu_lebihan.echecs.core.EngagementEvent
import fr.matthieu_lebihan.echecs.engine.ChessEngine
import fr.matthieu_lebihan.echecs.engine.SearchLimit
import fr.matthieu_lebihan.echecs.engine.SearchResult
import fr.matthieu_lebihan.echecs.engine.StockfishEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Le moteur partagé, créé seulement à la première recherche. */
private object SharedEngine : ChessEngine {
    override suspend fun search(fen: String, moves: List<String>, limit: SearchLimit, multiPV: Int, skillLevel: Int): SearchResult =
        StockfishEngine.shared.search(fen, moves, limit, multiPV, skillLevel)

    override suspend fun newGame() = StockfishEngine.shared.newGame()
}

/**
 * Services de l'onglet Apprendre : progression, missions et succès, coach, analyse de partie. Un seul exemplaire
 * par processus ; sa création câble les magasins entre eux et à l'historique des parties.
 */
class LearnServices private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val common = CommonServices.get(appContext)
    private val gameStore: GameStore = common.gameStore

    /** Les analyses tournent ici : elles survivent à la recomposition et aux changements d'écran. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val engineName = { StockfishEngine.shared.engineName }

    val analysisCache = AnalysisCache(common.dataDirectory)
    val training = TrainingStore(common.dataDirectory)
    val reminders: ReminderScheduler = ReminderScheduler.get(appContext)
    val engagement = EngagementStore(gameStore, training, common.dataDirectory)
    val coach = CoachStore(gameStore, training, analysisCache, common.dataDirectory, SharedEngine, scope, engineName)

    /** Progression de l'appareil, pour la synchronisation avec le compte en ligne. */
    val progress = StoredProgress(gameStore, training, engagement, analysisCache)

    /** Analyse de la partie affichée par la relecture. */
    val analyzer = GameAnalyzer(SharedEngine, analysisCache, scope, engineName)

    private var pendingDetach: Job? = null
    private var pendingCoachDetach: Job? = null

    init {
        engagement.onRefresh = { done -> reminders.reschedule(done) }
        reminders.reschedule(engagement.state.allDone)

        gameStore.onArchive.add { record ->
            record.humanResult?.let { engagement.handle(EngagementEvent.GameFinished(won = it == HumanResult.win)) }
            coach.refresh()
            announceUnlocks()
            progress.onLocalChange()
        }
        gameStore.onDelete.add { id ->
            if (id == null) analysisCache.removeAll() else analysisCache.remove(id)
            if (id == null || analyzer.gameId == id) analyzer.cancel()
            coach.refresh()
        }
        training.onEvent = { event ->
            engagement.handle(event)
            announceUnlocks()
            progress.onLocalChange()
        }
        progress.onMerged = {
            // Partie retirée depuis un autre appareil : son analyse n'a plus d'objet.
            if (analyzer.gameId?.let(gameStore::game) == null) analyzer.cancel()
            coach.refresh()
            announceUnlocks()
        }
        coach.onAnalysis = { noteAnalysisCompleted() }
        analyzer.onFinished = { noteAnalysisCompleted() }
        announceUnlocks()
    }

    /** À appeler au retour de l'application au premier plan : passe au jour courant et replanifie le rappel. */
    fun onForeground() {
        engagement.refresh()
    }

    /** Un tournoi auquel le joueur a participé est terminé. */
    fun noteTournament(id: String) {
        if (id in engagement.state.tournaments) return
        engagement.noteTournament(id)
        announceUnlocks()
        progress.onLocalChange()
    }

    /** Une analyse de partie vient d'aboutir. */
    private fun noteAnalysisCompleted() {
        engagement.handle(EngagementEvent.AnalysisCompleted)
        coach.refresh()
        announceUnlocks()
        progress.onLocalChange()
    }

    /** Annonce les succès nouvellement obtenus (regroupés s'il y en a plusieurs). */
    private fun announceUnlocks() {
        val unlocked = engagement.takePendingUnlocks()
        if (unlocked.isEmpty()) return
        val single = unlocked.singleOrNull()
        val banner = if (single != null) {
            AppBanner(
                symbol = single.bannerSymbol,
                title = appContext.getString(R.string.learn_banner_unlocked, appContext.getString(single.titleRes)),
                text = appContext.getString(single.detailRes), route = LearnRoutes.achievements,
            )
        } else {
            AppBanner(
                symbol = "star.fill", title = appContext.getString(R.string.learn_banner_unlocked_many, unlocked.size),
                text = unlocked.joinToString(", ") { appContext.getString(it.titleRes) }, route = LearnRoutes.achievements,
            )
        }
        BannerCenter.show(banner)
    }

    /** La relecture d'une partie affiche le bloc d'analyse. */
    internal fun attachAnalysis(id: String, expectedPositions: Int) {
        pendingDetach?.cancel()
        pendingDetach = null
        analyzer.open(id, expectedPositions)
    }

    /**
     * Le bloc d'analyse quitte l'écran : l'analyse en cours est arrêtée pour ne pas occuper le moteur, sauf si
     * le bloc revient aussitôt (rotation de l'écran).
     */
    internal fun detachAnalysis() {
        pendingDetach?.cancel()
        pendingDetach = scope.launch {
            delay(DETACH_GRACE_MILLIS)
            analyzer.cancel()
        }
    }

    /** L'écran du coach s'affiche : met le diagnostic à jour. */
    internal fun attachCoach() {
        pendingCoachDetach?.cancel()
        pendingCoachDetach = null
        coach.refresh()
    }

    /** L'écran du coach est quitté : l'analyse en série s'arrête, sauf s'il revient aussitôt (rotation de l'écran). */
    internal fun detachCoach() {
        pendingCoachDetach?.cancel()
        pendingCoachDetach = scope.launch {
            delay(DETACH_GRACE_MILLIS)
            coach.cancelAnalysis()
        }
    }

    companion object {
        private const val DETACH_GRACE_MILLIS = 1500L

        @Volatile private var instance: LearnServices? = null

        fun get(context: Context): LearnServices =
            instance ?: synchronized(this) { instance ?: LearnServices(context).also { instance = it } }
    }
}
