package fr.matthieu_lebihan.echecs.learn

import fr.matthieu_lebihan.echecs.common.data.SoundEffect
import fr.matthieu_lebihan.echecs.core.EngagementEvent
import fr.matthieu_lebihan.echecs.core.LessonCatalog
import fr.matthieu_lebihan.echecs.core.Move
import fr.matthieu_lebihan.echecs.core.PuzzleLibrary
import fr.matthieu_lebihan.echecs.core.PuzzleTheme
import fr.matthieu_lebihan.echecs.core.TrainingProgress
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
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
class TrainingStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private val puzzles = PuzzleLibrary.bundled

    @Test
    fun recueilFourni() {
        assertTrue(puzzles.isNotEmpty())
        assertTrue(PuzzleTheme.entries.all { theme -> puzzles.any { it.theme == theme } })
    }

    @Test
    fun progressionPersistee() {
        val store = TrainingStore(folder.root)
        assertTrue(store.progress.solved.isEmpty())
        store.record(puzzles[0], TrainingProgress.PuzzleResult.firstTry)
        store.record(puzzles[1], TrainingProgress.PuzzleResult.withHelp)
        store.complete(LessonCatalog.all[0])

        val reloaded = TrainingStore(folder.root)
        assertEquals(setOf(puzzles[0].id, puzzles[1].id), reloaded.progress.solved)
        assertEquals(setOf(puzzles[0].id), reloaded.progress.solvedFirstTry)
        assertEquals(setOf(LessonCatalog.all[0].id), reloaded.progress.completedLessons)
        assertEquals(store.progress, reloaded.progress)
    }

    @Test
    fun evenementsEmis() {
        val store = TrainingStore(folder.root)
        val events = ArrayList<EngagementEvent>()
        store.onEvent = { events.add(it) }

        store.record(puzzles[0], TrainingProgress.PuzzleResult.firstTry)
        store.record(puzzles[1], TrainingProgress.PuzzleResult.withHelp)
        store.record(puzzles[2], TrainingProgress.PuzzleResult.revealed)
        assertEquals(
            listOf<EngagementEvent>(EngagementEvent.PuzzleSolved(firstTry = true), EngagementEvent.PuzzleSolved(firstTry = false)),
            events,
        )
        assertFalse("une solution montrée ne compte pas comme résolue", store.progress.solved.contains(puzzles[2].id))

        events.clear()
        store.complete(LessonCatalog.all[0])
        store.complete(LessonCatalog.all[0])
        assertEquals(listOf<EngagementEvent>(EngagementEvent.LessonCompleted, EngagementEvent.LessonCompleted), events)
        assertEquals(1, store.progress.completedLessons.size)
    }

    @Test
    fun remiseAZero() {
        val store = TrainingStore(folder.root)
        store.record(puzzles[0], TrainingProgress.PuzzleResult.firstTry)
        store.reset()
        assertEquals(TrainingProgress(), store.progress)
        assertEquals(TrainingProgress(), TrainingStore(folder.root).progress)
    }

    @Test
    fun suiteJoueeJusquAuBout() = runTest {
        val puzzle = puzzles.first { it.moves.size >= 3 }
        val player = LinePlayer.create(puzzle.line)!!
        val sounds = ArrayList<SoundEffect>()
        assertEquals(LinePlayer.Status.waiting, player.status)

        for (index in puzzle.moves.indices step 2) {
            assertNotNull(player.interactiveColor)
            player.play(Move(puzzle.moves[index])!!, this) { sounds.add(it) }
            if (index < puzzle.moves.size - 1) {
                assertEquals(LinePlayer.Status.replying, player.status)
                assertNull("pas de coup pendant la réponse adverse", player.interactiveColor)
            }
            advanceUntilIdle()
        }
        assertEquals(LinePlayer.Status.solved, player.status)
        assertFalse(player.usedHelp)
        assertEquals(player.solverMoveCount, player.solvedMoveCount)
        assertTrue(sounds.isNotEmpty())
    }

    @Test
    fun mauvaisCoupPuisAides() = runTest {
        val puzzle = puzzles.first { it.theme == PuzzleTheme.mateIn1 }
        val player = LinePlayer.create(puzzle.line)!!
        val start = player.position
        val wrong = start.legalMoves().first { candidate -> !start.applying(candidate).let { it.isCheck && it.legalMoves().isEmpty() } }
        player.play(wrong, this)
        assertEquals(LinePlayer.Status.wrong, player.status)
        assertEquals(start.fen, player.position.fen)
        assertTrue(player.usedHelp)

        player.showHint()
        assertEquals(Move(puzzle.moves[0])!!.from, player.hintSquare)
        player.showSolution()
        assertEquals(Move(puzzle.moves[0]), player.arrow)
        assertTrue(player.solutionShown)

        player.play(Move(puzzle.moves[0])!!, this)
        advanceUntilIdle()
        assertEquals(LinePlayer.Status.solved, player.status)
    }

    @Test
    fun suiteInvalideRefusee() {
        assertNull(LinePlayer.create(puzzles[0].line.copy(fen = "pas une position")))
        assertNull(LinePlayer.create(puzzles[0].line.copy(moves = listOf("a1a8"))))
    }
}
