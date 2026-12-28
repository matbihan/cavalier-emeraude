package fr.matthieu_lebihan.echecs.learn

import fr.matthieu_lebihan.echecs.common.data.GameStore
import fr.matthieu_lebihan.echecs.common.model.GameMode
import fr.matthieu_lebihan.echecs.core.EngagementEvent
import fr.matthieu_lebihan.echecs.core.GameOutcome
import fr.matthieu_lebihan.echecs.core.LessonCatalog
import fr.matthieu_lebihan.echecs.core.Mission
import fr.matthieu_lebihan.echecs.core.PieceColor
import fr.matthieu_lebihan.echecs.core.TrainingProgress
import fr.matthieu_lebihan.echecs.core.WinReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EngagementStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private var day = 100
    private lateinit var games: GameStore
    private lateinit var training: TrainingStore

    @Before
    fun setUp() {
        games = GameStore(folder.root)
        training = TrainingStore(folder.root)
    }

    private fun store() = EngagementStore(games, training, folder.root) { day }

    /** Envoie les événements qui accomplissent les missions du jour. */
    private fun completeMissions(store: EngagementStore) {
        for (mission in store.state.missions) {
            repeat(mission.target) {
                store.handle(
                    when (mission.kind) {
                        Mission.Kind.playGame -> EngagementEvent.GameFinished(won = false)
                        Mission.Kind.winGame -> EngagementEvent.GameFinished(won = true)
                        Mission.Kind.solvePuzzles -> EngagementEvent.PuzzleSolved(firstTry = false)
                        Mission.Kind.firstTryPuzzles -> EngagementEvent.PuzzleSolved(firstTry = true)
                        Mission.Kind.completeLesson -> EngagementEvent.LessonCompleted
                        Mission.Kind.analyseGame -> EngagementEvent.AnalysisCompleted
                    }
                )
            }
        }
    }

    @Test
    fun missionsDuJour() {
        val store = store()
        assertEquals(100, store.state.day)
        assertEquals(3, store.state.missions.size)
        assertFalse(store.state.allDone)
        assertTrue(store.state.missions.all { store.state.progress(it) == 0 })

        completeMissions(store)
        assertTrue(store.state.allDone)
        assertTrue(store.state.missions.all { store.state.isDone(it) })
        assertEquals(1, store.state.perfectStreak)
    }

    @Test
    fun nouveauJourEtSerie() {
        val store = store()
        completeMissions(store)

        day = 101
        store.refresh()
        assertEquals(101, store.state.day)
        assertFalse("les compteurs repartent de zéro", store.state.allDone)
        assertTrue(store.state.missions.all { store.state.progress(it) == 0 })
        assertEquals("la série tient tant que la journée n'est pas finie", 1, store.state.perfectStreak)

        completeMissions(store)
        assertEquals(2, store.state.perfectStreak)
        assertEquals(2, store.record.perfectDays)

        day = 103
        store.refresh()
        assertEquals("un jour manqué rompt la série", 0, store.state.perfectStreak)
    }

    @Test
    fun rappelPrevenuDeLEtatDuJour() {
        val store = store()
        val calls = ArrayList<Boolean>()
        store.onRefresh = { calls.add(it) }
        store.refresh()
        completeMissions(store)
        assertEquals(false, calls.first())
        assertEquals(true, calls.last())
    }

    @Test
    fun succesObtenusUneSeuleFois() {
        val store = store()
        assertTrue(store.takePendingUnlocks().isEmpty())
        assertEquals(0, store.unlockedCount)

        games.archive(savedGame("g1"))
        store.handle(EngagementEvent.GameFinished(won = true))
        assertEquals(listOf("first-game", "first-win"), store.takePendingUnlocks().map { it.id })
        assertTrue("annoncés une seule fois", store.takePendingUnlocks().isEmpty())
        assertEquals(1, store.record.games)
        assertEquals(1, store.record.wins)
        assertEquals(3, store.record.strongestOpponentBeaten)

        store.refresh()
        store.handle(EngagementEvent.PuzzleSolved(firstTry = true))
        assertTrue(store.takePendingUnlocks().isEmpty())
        assertEquals(2, store.unlockedCount)

        // Une autre victoire ne redonne pas les mêmes succès.
        games.archive(savedGame("g2"))
        store.handle(EngagementEvent.GameFinished(won = true))
        assertTrue(store.takePendingUnlocks().isEmpty())
        assertEquals(2, store.record.bestWinStreak)
    }

    @Test
    fun succesPersistes() {
        val first = store()
        games.archive(savedGame("g1"))
        first.handle(EngagementEvent.GameFinished(won = true))
        first.handle(EngagementEvent.AnalysisCompleted)
        assertEquals(2, first.takePendingUnlocks().size)

        val second = store()
        assertEquals(first.state, second.state)
        assertEquals(setOf("first-game", "first-win"), second.state.unlocked.keys)
        assertEquals(1, second.state.analyses)
        assertTrue(second.takePendingUnlocks().isEmpty())
    }

    @Test
    fun faitsTiresDeLHistoriqueEtDeLEntrainement() {
        val store = store()
        games.archive(savedGame("local", mode = GameMode.Local))
        games.archive(savedGame("perdue", outcome = GameOutcome.Win(PieceColor.black, WinReason.resignation)))
        games.archive(
            savedGame(
                "mat", moves = foolsMate, mode = GameMode.Online("x"), humanColor = PieceColor.black,
                outcome = GameOutcome.Win(PieceColor.black, WinReason.checkmate),
            )
        )
        training.record(training.puzzles[0], TrainingProgress.PuzzleResult.firstTry)
        training.complete(LessonCatalog.all[0])
        store.refresh()

        val record = store.record
        assertEquals("la partie à deux n'est pas comptée", 2, record.games)
        assertEquals(1, record.wins)
        assertEquals(1, record.winsAsBlack)
        assertEquals(1, record.onlineGames)
        assertEquals(1, record.onlineWins)
        assertEquals(2, record.fastestMate)
        assertEquals(1, record.puzzlesSolved)
        assertEquals(1, record.puzzlesFirstTry)
        assertEquals(1, record.lessonsCompleted)
        assertEquals(LessonCatalog.all.size, record.lessonCount)
        val unlocked = store.takePendingUnlocks().map { it.id }
        assertTrue(unlocked.containsAll(listOf("first-game", "first-win", "black-win", "quick-mate", "online-debut", "first-lesson")))
    }

    @Test
    fun tournoiNoteUneFois() {
        val store = store()
        store.noteTournament("t1")
        store.noteTournament("t1")
        assertEquals(1, store.record.tournaments)
        assertEquals(listOf("tournament"), store.takePendingUnlocks().map { it.id })
    }
}
