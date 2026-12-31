package fr.matthieu_lebihan.echecs.learn

import fr.matthieu_lebihan.echecs.common.data.GameStore
import fr.matthieu_lebihan.echecs.common.data.syncKey
import fr.matthieu_lebihan.echecs.common.model.GameMode
import fr.matthieu_lebihan.echecs.common.model.GameSetup
import fr.matthieu_lebihan.echecs.common.model.SavedGame
import fr.matthieu_lebihan.echecs.core.DrawReason
import fr.matthieu_lebihan.echecs.core.GameOutcome
import fr.matthieu_lebihan.echecs.core.SyncResponse
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StoredProgressTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var games: GameStore
    private lateinit var training: TrainingStore
    private lateinit var engagement: EngagementStore
    private lateinit var progress: StoredProgress

    @Before
    fun setUp() {
        games = GameStore(folder.root)
        training = TrainingStore(folder.root)
        engagement = EngagementStore(games, training, folder.root) { 5 }
        progress = StoredProgress(games, training, engagement, AnalysisCache(folder.root)) { 5 }
    }

    private fun game(end: Long) = SavedGame(
        startedAt = end - 1, endedAt = end, setup = GameSetup(GameMode.Ai(1), whiteName = "A", blackName = "B"),
        outcome = GameOutcome.Draw(DrawReason.agreement), plyCount = 2,
    )

    private val response = Json.decodeFromString(
        SyncResponse.serializer(),
        """{"revision":1,"more":false,"training":{"solved":["x"],"solvedFirstTry":[],"completedLessons":[],"level":4,"streak":0,"levelAt":9},
        "engagement":{"perfectDays":[1],"tournaments":[],"unlocked":{"first-game":3},"otherAnalyses":2,"otherCounters":{"playGame":1}},"games":[],"deleted":[]}""",
    )

    @Test
    fun `les parties recues se rangent par date sans compter pour les missions`() {
        val archived = ArrayList<SavedGame>()
        val deleted = ArrayList<SavedGame>()
        games.onArchive.add { archived.add(it) }
        progress.onPlayerDelete = { deleted.addAll(it) }
        val old = game(1000)
        val gone = game(2000)
        val recent = game(3000)
        games.archive(old)
        games.archive(gone)
        games.archive(recent)
        val middle = game(1500)
        progress.merge(response, listOf(middle), setOf(gone.syncKey), requestDay = 5)

        assertEquals(listOf(recent, middle, old), games.games)
        assertEquals(games.games, GameStore(folder.root).games)
        assertEquals(3, archived.size)
        assertTrue("une suppression reçue n'est pas à retransmettre", deleted.isEmpty())
        assertEquals(4, training.progress.level)
        assertEquals(2, engagement.record.analyses)
        assertNull(engagement.state.counters["playGame"])
        assertEquals(3, engagement.state.unlocked["first-game"])

        games.delete(old.id)
        assertEquals(listOf(old), deleted)
        games.deleteAll()
        assertEquals(listOf(old, recent, middle), deleted)
    }

    @Test
    fun `un succes obtenu ailleurs n'est pas annonce ici`() {
        progress.merge(response, listOf(game(1000)), emptySet(), requestDay = 5)
        assertTrue(engagement.takePendingUnlocks().none { it.id == "first-game" })
    }

    @Test
    fun `tout effacer ne laisse rien et ne signale aucune suppression`() {
        val deleted = ArrayList<SavedGame>()
        progress.onPlayerDelete = { deleted.addAll(it) }
        games.archive(game(1000))
        progress.merge(response, emptyList(), emptySet(), requestDay = 5)
        progress.clear()
        assertTrue(games.games.isEmpty() && deleted.isEmpty())
        assertTrue(training.progress.solved.isEmpty() && engagement.state.unlocked.isEmpty())
    }
}
