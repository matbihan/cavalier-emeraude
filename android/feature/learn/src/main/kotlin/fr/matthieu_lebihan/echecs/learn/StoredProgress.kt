package fr.matthieu_lebihan.echecs.learn

import fr.matthieu_lebihan.echecs.common.data.GameStore
import fr.matthieu_lebihan.echecs.common.data.ProgressVault
import fr.matthieu_lebihan.echecs.common.model.SavedGame
import fr.matthieu_lebihan.echecs.core.DailyMissions
import fr.matthieu_lebihan.echecs.core.EngagementState
import fr.matthieu_lebihan.echecs.core.SyncResponse
import fr.matthieu_lebihan.echecs.core.TrainingProgress

/** Les magasins de l'appareil, vus par la synchronisation. */
class StoredProgress(
    private val store: GameStore,
    private val trainingStore: TrainingStore,
    private val engagementStore: EngagementStore,
    private val analyses: AnalysisCache,
    private val currentDay: () -> Int = { DailyMissions.dayNumber() },
) : ProgressVault {
    override val games: List<SavedGame> get() = store.games
    override val training: TrainingProgress get() = trainingStore.progress
    override val engagement: EngagementState get() = engagementStore.state
    override val today: Int get() = currentDay()

    override var onLocalChange: () -> Unit = {}
    override var onPlayerDelete: (List<SavedGame>) -> Unit = {}

    /** L'historique ou l'entraînement a changé sans action du joueur : écrans et coach sont à rafraîchir. */
    var onMerged: () -> Unit = {}

    init {
        store.onRemoved.add { onPlayerDelete(it) }
    }

    override fun merge(response: SyncResponse, added: List<SavedGame>, removed: Set<String>, requestDay: Int) {
        val trained = trainingStore.merge(response.training)
        store.merge(added, removed).forEach { analyses.remove(it.id) }
        engagementStore.merge(response.engagement, requestDay)
        if (trained || added.isNotEmpty() || removed.isNotEmpty()) onMerged()
    }

    override fun forgetLevelDate() = trainingStore.forgetLevelDate()

    override fun absorbOthers() = engagementStore.absorbOthers()

    override fun clear() {
        store.clear()
        analyses.removeAll()
        trainingStore.reset()
        engagementStore.reset()
        onMerged()
    }
}
