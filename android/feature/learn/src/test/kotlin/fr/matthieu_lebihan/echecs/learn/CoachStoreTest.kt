package fr.matthieu_lebihan.echecs.learn

import fr.matthieu_lebihan.echecs.common.data.GameStore
import fr.matthieu_lebihan.echecs.common.model.GameMode
import fr.matthieu_lebihan.echecs.core.CoachReport
import fr.matthieu_lebihan.echecs.core.PlanActivity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class CoachStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private var day = 50
    private lateinit var games: GameStore
    private lateinit var training: TrainingStore
    private lateinit var cache: AnalysisCache

    @Before
    fun setUp() {
        games = GameStore(folder.root)
        training = TrainingStore(folder.root)
        cache = AnalysisCache(folder.root)
    }

    private fun TestScope.coach(engine: FakeEngine = FakeEngine()) =
        CoachStore(games, training, cache, folder.root, engine, this, { "Faux moteur" }) { day }

    @Test
    fun sansPartie() = runTest {
        val coach = coach()
        assertEquals(0, coach.report.gameCount)
        assertFalse(coach.report.isReliable)
        assertTrue(coach.pending.isEmpty())
        assertTrue(coach.exercises.isEmpty())
        assertTrue("une séance générale est toujours proposée", coach.today.plan.steps.isNotEmpty())
        assertFalse(coach.today.plan.isPersonalized)
        assertEquals(50, coach.today.day)
    }

    @Test
    fun partiesRetenues() = runTest {
        games.archive(savedGame("courte", moves = spanish.take(10)))
        games.archive(savedGame("locale", mode = GameMode.Local))
        games.archive(savedGame("en-cours", outcome = null))
        games.archive(savedGame("bonne"))
        val coach = coach()
        assertEquals(listOf("bonne"), coach.pending.map { it.id })
    }

    @Test
    fun rapportRecalculeApresArchivage() = runTest {
        val engine = FakeEngine()
        val coach = coach(engine)
        // Même câblage que `LearnServices`.
        games.onArchive.add { coach.refresh() }
        games.onDelete.add { id ->
            if (id == null) cache.removeAll() else cache.remove(id)
            coach.refresh()
        }

        repeat(3) { games.archive(savedGame("g$it")) }
        assertEquals(3, coach.pending.size)
        assertEquals(0, coach.report.gameCount)

        var analyses = 0
        coach.onAnalysis = { analyses += 1 }
        coach.analyzePending()
        assertTrue(coach.batch is CoachStore.Batch.Running)
        advanceUntilIdle()

        assertEquals(CoachStore.Batch.Idle, coach.batch)
        assertEquals(3, analyses)
        assertTrue(coach.pending.isEmpty())
        assertEquals(3, coach.report.gameCount)
        assertEquals(30, coach.report.moveCount)
        assertTrue(coach.report.gameCount >= CoachReport.minimumGames && coach.report.isReliable)
        assertEquals(63, engine.searched.size)
        assertEquals("Faux moteur", cache.load("g0")?.engineName)

        // Une nouvelle partie archivée attend son analyse ; une fois en cache, elle entre dans le rapport.
        val fourth = savedGame("g3")
        games.archive(fourth)
        assertEquals(listOf("g3"), coach.pending.map { it.id })
        assertEquals(3, coach.report.gameCount)
        cache.save(cache.load("g0")!!, "g3")
        coach.refresh()
        assertEquals(4, coach.report.gameCount)
        assertTrue(coach.pending.isEmpty())

        // Supprimer une partie la retire du rapport, et son analyse du cache.
        games.delete("g3")
        assertEquals(3, coach.report.gameCount)
        assertNull(cache.load("g3"))
        games.deleteAll()
        assertEquals(0, coach.report.gameCount)
        assertNull(cache.load("g0"))
    }

    @Test
    fun analyseEnSerieAnnulee() = runTest {
        repeat(2) { games.archive(savedGame("g$it")) }
        val engine = FakeEngine(hangAt = 25)
        val coach = coach(engine)
        coach.analyzePending()
        runCurrent()
        assertEquals(CoachStore.Batch.Running(game = 2, of = 2, position = 3, positions = 21), coach.batch)
        assertEquals("la première partie est déjà acquise", 1, coach.report.gameCount)

        coach.cancelAnalysis()
        runCurrent()
        assertTrue(engine.cancelled)
        assertEquals(CoachStore.Batch.Idle, coach.batch)
        assertEquals(1, coach.pending.size)
    }

    @Test
    fun panneDuMoteur() = runTest {
        games.archive(savedGame("g0"))
        val coach = coach(FakeEngine(failAt = 2))
        coach.analyzePending()
        advanceUntilIdle()
        assertEquals(CoachStore.Batch.Failed, coach.batch)
        assertEquals(1, coach.pending.size)
        assertNull(cache.load("g0"))
    }

    @Test
    fun seanceDuJourPersistee() = runTest {
        val coach = coach()
        val step = coach.today.plan.steps.first { it.activity is PlanActivity.Puzzles }
        val target = coach.target(step)
        assertEquals(0, coach.progress(step))
        coach.advance(step)
        assertEquals(1, coach.progress(step))

        val reloaded = coach()
        assertEquals(coach.today, reloaded.today)
        assertEquals(1, reloaded.progress(step))

        repeat(target + 2) { reloaded.advance(step) }
        assertEquals("l'avancement ne dépasse pas l'objectif", target, reloaded.progress(step))
        assertTrue(reloaded.isDone(step))

        // Le lendemain, une nouvelle séance repart de zéro.
        day = 51
        reloaded.refresh()
        assertEquals(51, reloaded.today.day)
        assertTrue(reloaded.today.plan.steps.all { reloaded.progress(it) == 0 || it.activity is PlanActivity.Lesson })
    }

    @Test
    fun leconTermineeCompteDansLaSeance() = runTest {
        val coach = coach()
        val step = coach.today.plan.steps.firstOrNull { it.activity is PlanActivity.Lesson } ?: return@runTest
        val id = (step.activity as PlanActivity.Lesson).id
        assertFalse(coach.isDone(step))
        training.complete(fr.matthieu_lebihan.echecs.core.LessonCatalog.lesson(id)!!)
        assertTrue(coach.isDone(step))
    }
}
