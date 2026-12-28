package fr.matthieu_lebihan.echecs.learn

import fr.matthieu_lebihan.echecs.core.Evaluation
import fr.matthieu_lebihan.echecs.core.PieceColor
import fr.matthieu_lebihan.echecs.engine.EngineScore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class GameAnalyzerTest {
    @get:Rule val folder = TemporaryFolder()

    private val game = gameOf(spanish)

    private fun TestScope.analyzer(engine: FakeEngine, cache: AnalysisCache = AnalysisCache(folder.root)) =
        GameAnalyzer(engine, cache, this) { "Faux moteur" }

    @Test
    fun analyseComplete() = runTest {
        val engine = FakeEngine(centipawns = 30)
        val cache = AnalysisCache(folder.root)
        val analyzer = analyzer(engine, cache)
        var finished = 0
        analyzer.onFinished = { finished += 1 }
        analyzer.open("g1", game.moves.size + 1)
        assertNull(analyzer.analysis)

        analyzer.start(game, "g1")
        assertTrue(analyzer.isRunning)
        assertEquals(GameAnalyzer.Phase.Running(done = 0, total = 21), analyzer.phase)
        advanceUntilIdle()

        val analysis = analyzer.analysis!!
        assertFalse(analyzer.isRunning)
        assertEquals(GameAnalyzer.Phase.Idle, analyzer.phase)
        assertEquals(1, finished)
        assertEquals(21, engine.searched.size)
        assertEquals("chaque position est demandée à la profondeur affichée", setOf(GameAnalysis.searchDepth), engine.depths)
        assertEquals(21, analysis.evaluations.size)
        assertEquals(21, analysis.lines.size)
        assertEquals(GameAnalysis.searchDepth, analysis.depth)
        assertEquals("Faux moteur", analysis.engineName)
        // Le moteur évalue pour le camp au trait : ramené au point de vue des Blancs.
        assertEquals(Evaluation.Centipawns(30), analysis.evaluations[0])
        assertEquals(Evaluation.Centipawns(-30), analysis.evaluations[1])
        assertEquals(game.position(atPly = 3).fen, engine.searched[3])
        assertEquals(analysis, cache.load("g1"))

        val review = analysis.review(game)
        assertEquals(20, review.moves.size)
        assertEquals(10, review.summary(PieceColor.white).moveCount)
    }

    @Test
    fun cacheRecharge() = runTest {
        val cache = AnalysisCache(folder.root)
        val first = analyzer(FakeEngine(), cache)
        first.start(game, "g1")
        advanceUntilIdle()

        val engine = FakeEngine()
        val second = analyzer(engine, AnalysisCache(folder.root))
        second.open("g1", game.moves.size + 1)
        assertEquals(first.analysis, second.analysis)
        assertEquals("g1", second.gameId)
        assertTrue("aucune recherche pour une analyse déjà faite", engine.searched.isEmpty())

        // Une analyse qui ne correspond pas à la partie (nombre de positions) est ignorée.
        val third = analyzer(engine, cache)
        third.open("g1", game.moves.size + 3)
        assertNull(third.analysis)

        // Changer de partie oublie l'analyse affichée.
        second.open("g2", 5)
        assertNull(second.analysis)
        assertEquals("g2", second.gameId)

        cache.remove("g1")
        assertNull(cache.load("g1"))
    }

    @Test
    fun annulation() = runTest {
        val engine = FakeEngine(hangAt = 4)
        val cache = AnalysisCache(folder.root)
        val analyzer = analyzer(engine, cache)
        var finished = 0
        analyzer.onFinished = { finished += 1 }

        analyzer.start(game, "g1")
        runCurrent()
        assertEquals(GameAnalyzer.Phase.Running(done = 3, total = 21), analyzer.phase)
        assertTrue(analyzer.isRunning)

        analyzer.cancel()
        runCurrent()
        assertTrue("la recherche en cours est interrompue", engine.cancelled)
        assertFalse(analyzer.isRunning)
        assertEquals(GameAnalyzer.Phase.Idle, analyzer.phase)
        assertNull(analyzer.analysis)
        assertNull("rien de partiel n'est conservé", cache.load("g1"))
        assertEquals(0, finished)
        assertEquals(4, engine.searched.size)

        // L'analyse peut être relancée ensuite.
        val retry = analyzer(FakeEngine(), cache)
        retry.start(game, "g1")
        advanceUntilIdle()
        assertNotNull(retry.analysis)
    }

    @Test
    fun changementDePartiePendantLAnalyse() = runTest {
        val engine = FakeEngine(hangAt = 2)
        val cache = AnalysisCache(folder.root)
        val analyzer = analyzer(engine, cache)
        analyzer.start(game, "g1")
        runCurrent()

        analyzer.open("g2", 5)
        runCurrent()
        assertTrue(engine.cancelled)
        assertFalse(analyzer.isRunning)
        assertEquals(GameAnalyzer.Phase.Idle, analyzer.phase)
        assertEquals("g2", analyzer.gameId)
        assertNull(analyzer.analysis)
        assertNull(cache.load("g1"))
    }

    @Test
    fun panneDuMoteur() = runTest {
        val analyzer = analyzer(FakeEngine(failAt = 5))
        var finished = 0
        analyzer.onFinished = { finished += 1 }
        analyzer.start(game, "g1")
        advanceUntilIdle()
        assertEquals(GameAnalyzer.Phase.Failed, analyzer.phase)
        assertNull(analyzer.analysis)
        assertFalse(analyzer.isRunning)
        assertEquals(0, finished)
    }

    @Test
    fun positionFinaleSansMoteur() = runTest {
        val engine = FakeEngine()
        val mate = gameOf(foolsMate)
        val analysis = GameAnalysis.compute(mate, engine, { "Faux moteur" })!!
        assertEquals("la position de mat n'est pas soumise au moteur", 4, engine.searched.size)
        assertEquals(Evaluation.Finished(0.0), analysis.evaluations.last())
        assertTrue(analysis.lines.last().isEmpty())
    }

    @Test
    fun evaluationRameneeAuxBlancs() {
        assertEquals(Evaluation.Centipawns(-45), GameAnalysis.evaluation(EngineScore.Centipawns(45), PieceColor.black))
        assertEquals(Evaluation.Mate(3), GameAnalysis.evaluation(EngineScore.Mate(3), PieceColor.white))
        assertEquals(Evaluation.Mate(2), GameAnalysis.evaluation(EngineScore.Mate(-2), PieceColor.black))
    }

    @Test
    fun cacheVide() {
        val cache = AnalysisCache(folder.root)
        val analysis = GameAnalysis(12, "x", listOf(Evaluation.Centipawns(1)), listOf(listOf("e2e4")))
        cache.save(analysis, "a")
        cache.save(analysis, "b/../c")
        assertEquals(analysis, cache.load("b/../c"))
        cache.removeAll()
        assertNull(cache.load("a"))
        assertNull(cache.load("b/../c"))
    }
}
