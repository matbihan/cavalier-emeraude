package fr.matthieu_lebihan.echecs.core

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Portage de EngagementTests.swift. `PlayerRecord` et `EngagementState` sont immuables en Kotlin :
// les affectations de champ du Swift deviennent des `copy(…)`, les `mutating func` des réaffectations.

class AchievementTests {
    @Test
    fun `rien n'est débloqué pour un nouveau joueur`() {
        val record = PlayerRecord()
        assertTrue(Achievement.all.all { !it.isUnlocked(record) })
        assertTrue(Achievement.all.all { it.progress(record) == 0 })
    }

    @Test
    fun `les identifiants sont uniques et les objectifs positifs`() {
        assertEquals(Achievement.all.size, Achievement.all.map { it.id }.toSet().size)
        assertTrue(Achievement.all.all { it.target > 0 })
    }

    @Test
    fun `l'avancement suit les faits et se borne à l'objectif`() {
        var record = PlayerRecord()
        record = record.copy(wins = 4)
        val ten = Achievement.all.first { it.id == "ten-wins" }
        assertEquals(4, ten.progress(record))
        assertFalse(ten.isUnlocked(record))
        record = record.copy(wins = 25)
        assertEquals(10, ten.progress(record))
        assertTrue(ten.isUnlocked(record))
    }

    @Test
    fun `le mat rapide demande vingt coups au plus`() {
        val arguments = listOf(21 to false, 20 to true, 4 to true)
        for ((moves, expected) in arguments) {
            var record = PlayerRecord()
            record = record.copy(fastestMate = moves)
            val quick = Achievement.all.first { it.id == "quick-mate" }
            assertEquals("$moves coups", expected, quick.isUnlocked(record))
        }
    }

    @Test
    fun `toutes les leçons exige un catalogue connu`() {
        val all = Achievement.all.first { it.id == "all-lessons" }
        var record = PlayerRecord()
        assertFalse(all.isUnlocked(record))
        record = record.copy(lessonCount = 11)
        record = record.copy(lessonsCompleted = 10)
        assertFalse(all.isUnlocked(record))
        record = record.copy(lessonsCompleted = 11)
        assertTrue(all.isUnlocked(record))
    }

    @Test
    fun `un succès n'est annoncé qu'une fois`() {
        var state = EngagementState(day = 100)
        var record = PlayerRecord()
        record = record.copy(games = 1)
        record = record.copy(wins = 1)
        val first = state.unlockNew(record)
        state = first.first
        assertEquals(listOf("first-game", "first-win"), first.second.map { it.id })
        val second = state.unlockNew(record)
        state = second.first
        assertTrue(second.second.isEmpty())
        record = record.copy(winsAsBlack = 1)
        val third = state.unlockNew(record)
        state = third.first
        assertEquals(listOf("black-win"), third.second.map { it.id })
        assertEquals(100, state.unlocked["first-win"])
    }
}

class DailyMissionTests {
    @Test
    fun `chaque jour propose trois missions de familles différentes`() {
        for (day in -3 until 40) {
            val missions = DailyMissions.missions(forDay = day)
            assertEquals("jour $day", 3, missions.size)
            assertEquals("jour $day", 3, missions.map { it.kind }.toSet().size)
            assertTrue("jour $day", listOf(Mission.Kind.playGame, Mission.Kind.winGame).contains(missions[0].kind))
            assertTrue("jour $day", listOf(Mission.Kind.solvePuzzles, Mission.Kind.firstTryPuzzles).contains(missions[1].kind))
            assertTrue("jour $day", listOf(Mission.Kind.completeLesson, Mission.Kind.analyseGame).contains(missions[2].kind))
            assertTrue("jour $day", missions.all { it.target > 0 })
            assertEquals("jour $day", missions, DailyMissions.missions(forDay = day))
        }
    }

    @Test
    fun `les missions changent d'un jour à l'autre`() {
        assertNotEquals(DailyMissions.missions(forDay = 11), DailyMissions.missions(forDay = 10))
        assertTrue((0 until 6).map { day -> DailyMissions.missions(forDay = day).joinToString("") { it.id } }.toSet().size >= 4)
    }

    @Test
    fun `les événements font avancer les missions du jour`() {
        // Jour 0 : jouer une partie, résoudre 3 problèmes, terminer une leçon.
        var state = EngagementState(day = 0)
        assertEquals(
            listOf(Mission(Mission.Kind.playGame, 1), Mission(Mission.Kind.solvePuzzles, 3), Mission(Mission.Kind.completeLesson, 1)),
            state.missions,
        )
        state = state.record(EngagementEvent.PuzzleSolved(firstTry = true), day = 0)
        state = state.record(EngagementEvent.PuzzleSolved(firstTry = false), day = 0)
        assertEquals(2, state.progress(of = state.missions[1]))
        assertFalse(state.allDone)
        state = state.record(EngagementEvent.GameFinished(won = false), day = 0)
        state = state.record(EngagementEvent.LessonCompleted, day = 0)
        assertFalse(state.allDone)
        state = state.record(EngagementEvent.PuzzleSolved(firstTry = false), day = 0)
        state = state.record(EngagementEvent.PuzzleSolved(firstTry = false), day = 0)
        assertEquals(3, state.progress(of = state.missions[1]))
        assertTrue(state.allDone)
        assertEquals(setOf(0), state.perfectDays)
    }

    @Test
    fun `une défaite ne valide pas la mission de victoire`() {
        var state = EngagementState(day = 1)
        assertEquals(Mission(Mission.Kind.winGame, 1), state.missions[0])
        state = state.record(EngagementEvent.GameFinished(won = false), day = 1)
        assertFalse(state.isDone(state.missions[0]))
        state = state.record(EngagementEvent.GameFinished(won = true), day = 1)
        assertTrue(state.isDone(state.missions[0]))
    }

    @Test
    fun `les compteurs repartent de zéro le lendemain`() {
        var state = EngagementState(day = 0)
        state = state.record(EngagementEvent.GameFinished(won = true), day = 0)
        state = state.record(EngagementEvent.AnalysisCompleted, day = 0)
        state = state.roll(to = 1)
        assertTrue(state.missions.all { state.progress(of = it) == 0 })
        assertEquals(1, state.analyses)
        state = state.record(EngagementEvent.AnalysisCompleted, day = 3)
        assertEquals(3, state.day)
        assertEquals(2, state.analyses)
    }

    @Test
    fun `la série de jours parfaits tolère la journée en cours`() {
        var state = EngagementState(day = 0)
        for (day in 0 until 3) {
            for (mission in DailyMissions.missions(forDay = day)) {
                for (unused in 0 until mission.target) {
                    state = when (mission.kind) {
                        Mission.Kind.playGame -> state.record(EngagementEvent.GameFinished(won = false), day = day)
                        Mission.Kind.winGame -> state.record(EngagementEvent.GameFinished(won = true), day = day)
                        Mission.Kind.solvePuzzles -> state.record(EngagementEvent.PuzzleSolved(firstTry = false), day = day)
                        Mission.Kind.firstTryPuzzles -> state.record(EngagementEvent.PuzzleSolved(firstTry = true), day = day)
                        Mission.Kind.completeLesson -> state.record(EngagementEvent.LessonCompleted, day = day)
                        Mission.Kind.analyseGame -> state.record(EngagementEvent.AnalysisCompleted, day = day)
                    }
                }
            }
        }
        assertEquals(setOf(0, 1, 2), state.perfectDays)
        assertEquals(3, state.perfectStreak)
        state = state.roll(to = 3)
        assertEquals(3, state.perfectStreak)
        state = state.roll(to = 4)
        assertEquals(0, state.perfectStreak)
    }

    @Test
    fun `l'état se relit après enregistrement`() {
        var state = EngagementState(day = 7)
        state = state.record(EngagementEvent.PuzzleSolved(firstTry = true), day = 7)
        state = state.noteTournament("abc")
        val data = Json.encodeToString(EngagementState.serializer(), state)
        assertEquals(state, Json.decodeFromString(EngagementState.serializer(), data))
    }
}
