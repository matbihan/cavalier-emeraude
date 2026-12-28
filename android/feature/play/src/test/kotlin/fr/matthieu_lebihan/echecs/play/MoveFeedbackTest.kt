package fr.matthieu_lebihan.echecs.play

import fr.matthieu_lebihan.echecs.core.Game
import fr.matthieu_lebihan.echecs.core.Position
import fr.matthieu_lebihan.echecs.core.MoveQuality
import fr.matthieu_lebihan.echecs.engine.EngineLine
import fr.matthieu_lebihan.echecs.engine.EngineScore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoveFeedbackTest {
    private fun cp(value: Int) = EngineScore.Centipawns(value)

    private fun feedback(playedUci: String, best: EngineLine, playedScore: EngineScore): MoveFeedback {
        val game = Game()
        val played = game.play(move(playedUci))
        return MoveFeedback(played, Position.start, best, playedScore)
    }

    @Test
    fun expectedScoreIsLogistic() {
        assertEquals(0.5, MoveFeedback.expectedScore(cp(0)), 1e-12)
        assertEquals(1 / (1 + Math.pow(10.0, -0.25)), MoveFeedback.expectedScore(cp(100)), 1e-12)
        assertEquals(1.0, MoveFeedback.expectedScore(cp(400)) + MoveFeedback.expectedScore(cp(-400)), 1e-12)
        // Un mat annoncé est borné à ±20 pions.
        assertEquals(MoveFeedback.expectedScore(cp(2000)), MoveFeedback.expectedScore(EngineScore.Mate(3)), 0.0)
        assertEquals(MoveFeedback.expectedScore(cp(-2000)), MoveFeedback.expectedScore(EngineScore.Mate(-1)), 0.0)
    }

    @Test
    fun gradeThresholds() {
        // Depuis une position égale : pertes d'espérance de 2 %, 5 %, 10 % et 20 %.
        assertEquals(MoveQuality.excellent, MoveFeedback.grade(cp(0), cp(0)))
        assertEquals(MoveQuality.excellent, MoveFeedback.grade(cp(0), cp(-13)))
        assertEquals(MoveQuality.good, MoveFeedback.grade(cp(0), cp(-14)))
        assertEquals(MoveQuality.good, MoveFeedback.grade(cp(0), cp(-34)))
        assertEquals(MoveQuality.inaccuracy, MoveFeedback.grade(cp(0), cp(-35)))
        assertEquals(MoveQuality.inaccuracy, MoveFeedback.grade(cp(0), cp(-70)))
        assertEquals(MoveQuality.mistake, MoveFeedback.grade(cp(0), cp(-71)))
        assertEquals(MoveQuality.mistake, MoveFeedback.grade(cp(0), cp(-147)))
        assertEquals(MoveQuality.blunder, MoveFeedback.grade(cp(0), cp(-148)))
        // Un coup jugé meilleur que le « meilleur » (bruit de recherche) reste excellent.
        assertEquals(MoveQuality.excellent, MoveFeedback.grade(cp(0), cp(50)))
    }

    @Test
    fun bestMoveIsExcellentWhateverTheScores() {
        val feedback = feedback("e2e4", line(30, "e2e4", "e7e5", depth = 12), cp(-500))
        assertEquals(MoveQuality.excellent, feedback.grade)
        assertNull(feedback.bestSAN)
        assertEquals("e4", feedback.playedSAN)
        assertEquals(MoveFeedback.MessageKind.firstChoice, feedback.messageKind)
        assertFalse(feedback.isCostlyInDecidedPosition)
        assertEquals(12, feedback.depth)
    }

    @Test
    fun engineLineIsConvertedToFrenchNotationWithoutAdditions() {
        // Le dernier coup est illisible : la variante s'arrête là, rien n'est inventé.
        val feedback = feedback("a2a3", line(40, "g1f3", "g8f6", "b1c3", "zzzz", "e2e4", "e7e5", depth = 14), cp(10))
        assertEquals(listOf("Cf3", "Cf6", "Cc3"), feedback.bestLine)
        assertEquals("Cf3", feedback.bestSAN)
        assertEquals("a3", feedback.playedSAN)
        assertEquals(14, feedback.depth)
        assertEquals(0.4, feedback.evaluationBefore, 1e-9)
        assertEquals(0.3, feedback.pawnLoss, 1e-9)
    }

    @Test
    fun lineIsLimitedToFiveMoves() {
        val feedback = feedback("a2a3", line(0, "e2e4", "e7e5", "g1f3", "b8c6", "f1b5", "a7a6", "b5a4"), cp(0))
        assertEquals(listOf("e4", "e5", "Cf3", "Cc6", "Fb5"), feedback.bestLine)
    }

    @Test
    fun messageKinds() {
        val close = feedback("a2a3", line(20, "e2e4"), cp(10))
        assertEquals(MoveQuality.excellent, close.grade)
        assertEquals(MoveFeedback.MessageKind.close, close.messageKind)

        val costly = feedback("a2a3", line(20, "e2e4"), cp(-200))
        assertEquals(MoveQuality.blunder, costly.grade)
        assertEquals(MoveFeedback.MessageKind.costly, costly.messageKind)
        assertEquals(2.2, costly.pawnLoss, 1e-9)

        // Trois pions perdus dans une position déjà gagnée : l'espérance de gain ne bouge presque pas.
        val decided = feedback("a2a3", line(1500, "e2e4"), cp(1200))
        assertEquals(MoveQuality.excellent, decided.grade)
        assertTrue(decided.isCostlyInDecidedPosition)
        assertEquals(MoveFeedback.MessageKind.decided, decided.messageKind)
        assertEquals(3.0, decided.pawnLoss, 1e-9)
    }

    @Test
    fun pawnLossIsNeverNegative() {
        val feedback = feedback("a2a3", line(0, "e2e4"), cp(80))
        assertEquals(0.0, feedback.pawnLoss, 0.0)
    }

    @Test
    fun negatedScore() {
        assertEquals(cp(-35), cp(35).negated)
        assertEquals(EngineScore.Mate(-2), EngineScore.Mate(2).negated)
    }
}
