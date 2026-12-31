package fr.matthieu_lebihan.echecs.core

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mêmes cas que `ProgressSyncTests.swift`. */
class ProgressSyncTests {
    private fun id(n: Int) = "00000000-0000-4000-8000-%012x".format(n)

    private fun game(n: Int, online: String? = null) = SyncGame(
        key = SyncGame.keyOf(id(n), online), id = id(n), startedAt = 1000L * n,
        mode = if (online == null) SyncGame.Mode.ai else SyncGame.Mode.online, opponent = if (online == null) 3 else null, gameId = online,
        color = SyncGame.Side.black, white = "Séraphine", black = "Élodie", pgn = "1. f3 e5", plies = 2,
        outcome = SyncGame.Outcome.of(GameOutcome.Win(PieceColor.black, WinReason.resignation)),
    )

    private fun response(games: List<SyncGame> = emptyList(), deleted: List<String> = emptyList(), extra: String = ""): SyncResponse {
        val list = Json.encodeToString(ListSerializer(SyncGame.serializer()), games).drop(1)
        val removed = Json.encodeToString(ListSerializer(String.serializer()), deleted)
        return Json { ignoreUnknownKeys = true }.decodeFromString(
            SyncResponse.serializer(),
            """{"revision":7,"more":false,
            "training":{"solved":["b"],"solvedFirstTry":[],"completedLessons":["pin"],"level":3,"streak":1,"levelAt":500},
            "engagement":{"perfectDays":[1],"tournaments":["t"],"unlocked":{"first-game":2},"otherAnalyses":4,"otherCounters":{"playGame":1}},
            "games":[$extra$list,"deleted":$removed,"rejected":[]}""",
        )
    }

    private fun request(ledger: SyncLedger, games: List<SyncGame> = emptyList()) =
        ledger.request(10, TrainingProgress(), EngagementState(day = 10), games.asSequence())

    @Test
    fun `une partie s'ecrit comme sur iOS`() {
        // Chaîne vérifiée par le test Swift du même nom.
        val swift = """{"black":"Élodie","color":"black","gameId":"abc","id":"00000000-0000-4000-8000-000000000001","key":"online-abc","mode":"online","outcome":{"reason":"resignation","winner":"black"},"pgn":"1. f3 e5","plies":2,"startedAt":1000,"white":"Séraphine"}"""
        for (json in listOf(Json, Json { encodeDefaults = true })) {
            assertEquals(json.parseToJsonElement(swift), json.encodeToJsonElement(SyncGame.serializer(), game(1, "abc")))
            assertEquals(game(1, "abc"), json.decodeFromString(SyncGame.serializer(), swift))
        }
    }

    @Test
    fun `le resultat fait l'aller et retour`() {
        val outcomes = WinReason.entries.map { GameOutcome.Win(PieceColor.white, it) } + DrawReason.entries.map { GameOutcome.Draw(it) }
        for (outcome in outcomes) assertEquals(outcome, SyncGame.Outcome.of(outcome).value)
        assertNull(SyncGame.Outcome(null, "futur").value)
    }

    @Test
    fun `une partie illisible n'empeche pas de recevoir les autres`() {
        assertEquals(listOf(game(1)), response(listOf(game(1)), extra = """{"mode":"futur"},""").readableGames)
    }

    @Test
    fun `seules les parties jamais envoyees partent, par pages`() {
        val games = (1..60).map { game(it) }
        val start = SyncLedger().link("alice")
        val first = request(start, games)
        assertEquals(SyncLedger.PAGE, first.games.size)
        val (next, changes) = start.absorb(response(), first, emptySet())
        assertTrue(changes.again)
        val second = request(next, games)
        assertEquals(games.takeLast(10), second.games)
        assertEquals(7L, second.since)
        val (end, last) = next.absorb(response(), second, emptySet())
        assertFalse(last.again)
        assertTrue(request(end, games).games.isEmpty())
    }

    @Test
    fun `les parties recues s'ajoutent une fois et ne repartent pas`() {
        val ledger = SyncLedger().link("alice")
        val known = game(1, "abc")
        val fresh = game(2)
        val (next, changes) = ledger.absorb(response(listOf(game(9, "abc"), fresh)), request(ledger, listOf(known)), setOf(known.key))
        assertEquals(listOf(fresh), changes.added)
        assertTrue(request(next, listOf(known, fresh)).games.isEmpty())
    }

    @Test
    fun `une suppression est transmise puis oubliee`() {
        assertTrue(SyncLedger().noteDeleted(listOf("sans-compte")).deletions.isEmpty())
        val ledger = SyncLedger().link("alice").noteDeleted(listOf("a"))
        val sent = request(ledger)
        assertEquals(listOf("a"), sent.deleted)
        // Supprimée pendant l'échange : elle ne revient pas, et partira au suivant.
        val (next, changes) = ledger.noteDeleted(listOf(id(2))).absorb(response(listOf(game(2))), sent, emptySet())
        assertTrue(changes.added.isEmpty())
        assertEquals(listOf(id(2)), request(next, listOf(game(2))).deleted)
        assertTrue(request(next, listOf(game(2))).games.isEmpty())
        assertEquals(setOf("a"), ledger.absorb(response(deleted = listOf("a", "z")), sent, setOf("a", "b")).second.removed)
    }

    @Test
    fun `l'entrainement s'unit et le niveau le plus recent l'emporte`() {
        val merged = TrainingProgress(solved = setOf("a")).merge(response().training)
        assertEquals(setOf("a", "b"), merged.solved)
        assertEquals(setOf("pin"), merged.completedLessons)
        assertEquals(3 to 500L, merged.level to merged.levelAt)
        assertEquals(2, merged.copy(level = 2, levelAt = 900).merge(response().training).level)
    }

    @Test
    fun `les missions s'additionnent entre appareils sans se melanger`() {
        var state = EngagementState(day = 2)
        assertTrue(Mission(Mission.Kind.playGame, 2) in state.missions)
        for (mission in state.missions.filter { it.kind != Mission.Kind.playGame }) repeat(mission.target) {
            state = state.record(if (mission.kind == Mission.Kind.completeLesson) EngagementEvent.LessonCompleted else EngagementEvent.PuzzleSolved(true), 2)
        }
        state = state.record(EngagementEvent.GameFinished(won = false), 2)
        assertFalse(state.allDone)
        state = state.merge(response().engagement, requestDay = 2)
        assertTrue(state.allDone)
        assertEquals(setOf(1, 2), state.perfectDays)
        assertEquals(4 to 0, state.totalAnalyses to state.syncValue.analyses)
        assertEquals(1, state.syncValue.counters["playGame"])
        assertEquals(mapOf("first-game" to 2), state.unlocked)

        val tomorrow = state.roll(to = 3)
        assertNull(tomorrow.otherCounters)
        assertEquals(4, tomorrow.totalAnalyses)
        // Réponse à une question posée la veille : ses compteurs ne valent pas pour aujourd'hui.
        assertNull(tomorrow.merge(response().engagement, requestDay = 2).otherCounters)

        val alone = state.absorbOthers()
        assertEquals(4 to 2, alone.analyses to alone.counters["playGame"])
        assertNull(alone.otherAnalyses)
        assertNotEquals(SyncLedger().device, SyncLedger().device)
    }
}
