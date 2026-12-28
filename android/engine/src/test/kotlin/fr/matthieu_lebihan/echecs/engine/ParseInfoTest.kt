package fr.matthieu_lebihan.echecs.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ParseInfoTest {
    @Test
    fun parsesInfoLine() {
        val line = "info depth 12 seldepth 18 multipv 2 score cp -34 nodes 1000 nps 5 time 3 pv e7e5 g1f3 b8c6"
        assertEquals(
            EngineLine(2, 12, EngineScore.Centipawns(-34), listOf("e7e5", "g1f3", "b8c6")),
            StockfishEngine.parseInfo(line),
        )
        assertNull(StockfishEngine.parseInfo("info depth 3 score cp 10 lowerbound pv e2e4"))
        assertEquals(EngineScore.Mate(2), StockfishEngine.parseInfo("info depth 5 score mate 2 pv a1a8")?.score)
    }

    @Test
    fun clampsScores() {
        assertEquals(2000, EngineScore.Mate(3).clampedCentipawns)
        assertEquals(-2000, EngineScore.Mate(-1).clampedCentipawns)
        assertEquals(-2000, EngineScore.Centipawns(-5000).clampedCentipawns)
        assertEquals(42, EngineScore.Centipawns(42).clampedCentipawns)
    }
}
