package fr.matthieu_lebihan.echecs.core

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

// Portage de ClockTests.swift. Les temps sont des secondes (`Double`), comparés exactement comme en Swift.

class ClockTests {
    private fun assertSeconds(expected: Double, actual: Double) = assertEquals(expected, actual, 0.0)

    @Test
    fun categories() {
        val arguments = listOf(
            Triple(1, 0, TimeControl.Category.bullet), Triple(2, 1, TimeControl.Category.bullet),
            Triple(3, 0, TimeControl.Category.blitz), Triple(3, 2, TimeControl.Category.blitz),
            Triple(5, 0, TimeControl.Category.blitz), Triple(10, 0, TimeControl.Category.rapid),
            Triple(15, 10, TimeControl.Category.rapid), Triple(30, 0, TimeControl.Category.rapid),
            Triple(60, 30, TimeControl.Category.classical),
        )
        assertEquals(9, arguments.size)
        for ((minutes, increment, expected) in arguments) {
            assertEquals("$minutes+$increment", expected, TimeControl(minutes = minutes, increment = increment).category)
        }
    }

    @Test
    fun countsDownOnlyForActiveSide() {
        val clock = ChessClock(control = TimeControl(minutes = 3, increment = 0))
        assertSeconds(180.0, clock.remaining(PieceColor.white, at = 50.0)) // pas encore démarrée
        clock.start(PieceColor.white, at = 100.0)
        assertSeconds(170.0, clock.remaining(PieceColor.white, at = 110.0))
        assertSeconds(180.0, clock.remaining(PieceColor.black, at = 110.0))
    }

    @Test
    fun pressSwitchesSideAndAddsIncrement() {
        val clock = ChessClock(control = TimeControl(minutes = 3, increment = 2))
        clock.start(PieceColor.white, at = 0.0)
        clock.press(at = 10.0)
        assertSeconds(172.0, clock.remaining(PieceColor.white, at = 30.0)) // 180 - 10 + 2, figé
        assertEquals(PieceColor.black, clock.activeColor)
        assertSeconds(160.0, clock.remaining(PieceColor.black, at = 30.0))
        clock.press(at = 30.0)
        assertSeconds(162.0, clock.remaining(PieceColor.black, at = 99.0))
        assertEquals(PieceColor.white, clock.activeColor)
    }

    @Test
    fun flagFallsAtZeroAndPressNoLongerHelps() {
        val clock = ChessClock(control = TimeControl(minutes = 1, increment = 5))
        clock.start(PieceColor.white, at = 0.0)
        assertNull(clock.flagged(at = 59.9))
        assertEquals(PieceColor.white, clock.flagged(at = 60.0))
        clock.press(at = 61.0) // trop tard : pas d'incrément, pas de changement de camp
        assertEquals(PieceColor.white, clock.activeColor)
        assertSeconds(0.0, clock.remaining(PieceColor.white, at = 61.0))
    }

    @Test
    fun pauseAndResumeDoNotConsumeTime() {
        val clock = ChessClock(control = TimeControl(minutes = 5, increment = 0))
        clock.start(PieceColor.white, at = 0.0)
        clock.pause(at = 20.0)
        assertFalse(clock.isRunning)
        assertSeconds(280.0, clock.remaining(PieceColor.white, at = 500.0))
        clock.resume(at = 500.0)
        assertSeconds(270.0, clock.remaining(PieceColor.white, at = 510.0))
        clock.press(at = 510.0)
        assertSeconds(290.0, clock.remaining(PieceColor.black, at = 520.0))
    }

    @Test
    fun pressWhilePausedKeepsClockPaused() {
        val clock = ChessClock(control = TimeControl(minutes = 5, increment = 0))
        clock.start(PieceColor.white, at = 0.0)
        clock.pause(at = 10.0)
        clock.press(at = 50.0)
        assertEquals(PieceColor.black, clock.activeColor)
        assertSeconds(300.0, clock.remaining(PieceColor.black, at = 999.0))
    }

    @Test
    fun survivesEncodingRoundTrip() {
        val clock = ChessClock(control = TimeControl(minutes = 3, increment = 2))
        clock.start(PieceColor.white, at = 0.0)
        clock.press(at = 12.0)
        clock.pause(at = 20.0)
        val data = Json.encodeToString(ChessClock.serializer(), clock)
        val restored = Json.decodeFromString(ChessClock.serializer(), data)
        assertEquals(clock, restored)
        restored.resume(at = 1000.0)
        assertSeconds(167.0, restored.remaining(PieceColor.black, at = 1005.0))
    }

    @Test
    fun stopFreezesBothSides() {
        val clock = ChessClock(control = TimeControl(minutes = 3, increment = 0))
        clock.start(PieceColor.white, at = 0.0)
        clock.stop(at = 30.0)
        assertSeconds(150.0, clock.remaining(PieceColor.white, at = 900.0))
        assertNull(clock.flagged(at = 900.0))
    }

    @Test
    fun `la correspondance est un delai par coup`() {
        val control = TimeControl.correspondence(daysPerMove = 3)
        assertEquals(3, control.daysPerMove)
        assertEquals("1/259200", control.pgnValue)
        assertEquals(null, TimeControl(minutes = 180, increment = 60).daysPerMove)
        assertEquals("180+2", TimeControl(minutes = 3, increment = 2).pgnValue)
        val expected = mapOf(259_200.0 to "3 j", 190_800.0 to "2 j 5 h", 86_399.0 to "23 h 59 min", 18_720.0 to "5 h 12 min", 7200.0 to "2 h", 720.0 to "12 min", 5.0 to "1 min", -3.0 to "1 min")
        for ((seconds, label) in expected) assertEquals(label, TimeControl.delayLabel(seconds))
    }
}
