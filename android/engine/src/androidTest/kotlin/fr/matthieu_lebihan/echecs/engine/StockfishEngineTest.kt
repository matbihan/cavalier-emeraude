package fr.matthieu_lebihan.echecs.engine

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Le vrai Stockfish, compilé par le NDK, sur l'appareil ou l'émulateur. */
@RunWith(AndroidJUnit4::class)
class StockfishEngineTest {
    private val start = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
    private val engine = StockfishEngine.shared

    @Test
    fun findsMateInOne() = runBlocking {
        // Mat du couloir : Ta8#.
        val result = engine.search("6k1/5ppp/8/8/8/8/8/R5K1 w - - 0 1", limit = SearchLimit.Depth(6))
        assertEquals("a1a8", result.bestMove)
        assertEquals(EngineScore.Mate(1), result.lines.firstOrNull()?.score)
    }

    @Test
    fun returnsSeveralLinesFromStartPosition() = runBlocking {
        val result = engine.search(start, limit = SearchLimit.Depth(8), multiPV = 3)
        assertEquals(3, result.lines.size)
        assertEquals(4, result.bestMove?.length)
    }

    @Test
    fun weakestLevelStillAnswers() = runBlocking {
        val result = engine.search(start, listOf("e2e4"), SearchLimit.Depth(1), skillLevel = 0)
        assertNotNull(result.bestMove)
    }

    @Test
    fun reportsNoMoveWhenMated() = runBlocking {
        val result = engine.search("R5k1/5ppp/8/8/8/8/8/6K1 b - - 0 1", limit = SearchLimit.Depth(2))
        assertNull(result.bestMove)
    }

    @Test
    fun cancellationStopsALongSearchAndLeavesTheEngineUsable() = runBlocking {
        val begin = System.nanoTime()
        val job = async { engine.search(start, limit = SearchLimit.MoveTime(20_000)) }
        delay(300)
        job.cancelAndJoin()
        assertTrue((System.nanoTime() - begin) / 1_000_000 < 5_000)
        // La recherche suivante ne doit pas recevoir le « bestmove » de la recherche annulée.
        val result = engine.search("6k1/5ppp/8/8/8/8/8/R5K1 w - - 0 1", limit = SearchLimit.Depth(6))
        assertEquals("a1a8", result.bestMove)
    }

    @Test
    fun usesTheEmbeddedNetworks() = runBlocking {
        // Sans réseau NNUE chargé, Stockfish 17 refuse de chercher : une évaluation prouve le chargement.
        val result = engine.search(start, limit = SearchLimit.Depth(10))
        assertTrue(result.lines.first().depth >= 10)
        engine.newGame()
    }
}
