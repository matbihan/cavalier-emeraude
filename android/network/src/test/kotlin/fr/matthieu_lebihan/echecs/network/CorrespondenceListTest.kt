package fr.matthieu_lebihan.echecs.network

import org.junit.Assert.assertEquals
import org.junit.Test

class CorrespondenceListTest {
    private fun game(id: String, you: String, running: String?, leftMs: Long, status: String = "active") = RemoteGame(
        id = id,
        white = RemotePlayer("u1", "alice", "crown.fill", 1500), black = RemotePlayer("u2", "bruno", "star.fill", 1500),
        you = you, initialMs = 259_200_000, incrementMs = 0, daysPerMove = 3, category = "correspondence", rated = false, status = status,
        moves = emptyList(), whiteMs = if (running == "w") leftMs else 259_200_000, blackMs = if (running == "b") leftMs else 259_200_000,
        running = running, version = 1, createdAt = 0,
    )

    @Test
    fun `les parties sont rangees par trait puis par urgence`() {
        val list = CorrespondenceList(
            games = listOf(
                game("a", "w", "w", 9000), game("b", "b", "b", 5000), game("c", "w", "b", 1000),
                game("d", "w", null, 0, "finished"), game("e", "b", null, 0, "aborted"),
            ),
            received = emptyList(), sent = emptyList(),
        )
        assertEquals(listOf("b", "a"), list.myTurn.map { it.id })
        assertEquals(listOf("c"), list.theirTurn.map { it.id })
        assertEquals(listOf("d", "e"), list.finished.map { it.id })
        assertEquals(listOf("bruno", "alice"), list.myTurn.reversed().map { it.opponent.username })
    }
}
