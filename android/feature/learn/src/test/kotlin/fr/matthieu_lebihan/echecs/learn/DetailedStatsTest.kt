package fr.matthieu_lebihan.echecs.learn

import fr.matthieu_lebihan.echecs.common.model.GameMode
import fr.matthieu_lebihan.echecs.common.model.HumanResult
import fr.matthieu_lebihan.echecs.core.DrawReason
import fr.matthieu_lebihan.echecs.core.GameOutcome
import fr.matthieu_lebihan.echecs.core.PieceColor
import fr.matthieu_lebihan.echecs.core.TimeControl
import fr.matthieu_lebihan.echecs.core.WinReason
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailedStatsTest {
    private val zone = ZoneOffset.UTC

    /** Mercredi 16 décembre 2026 à midi. */
    private val now = millis(LocalDate.of(2026, 12, 16))

    private fun millis(date: LocalDate) = date.atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    private val whiteWins = GameOutcome.Win(PieceColor.white, WinReason.resignation)
    private val blackWins = GameOutcome.Win(PieceColor.black, WinReason.checkmate)

    private val games = listOf(
        // Cette semaine (lundi 14) : victoire avec les Blancs contre l'ordinateur, en blitz.
        savedGame("a", outcome = whiteWins, timeControl = TimeControl(minutes = 5, increment = 0), endedAt = millis(LocalDate.of(2026, 12, 15)), blackName = "Capitaine"),
        // Lundi de cette semaine : défaite avec les Blancs, même adversaire, sans pendule.
        savedGame("b", outcome = blackWins, endedAt = millis(LocalDate.of(2026, 12, 14)), blackName = "Capitaine"),
        // Dimanche précédent : nulle en ligne avec les Noirs, en rapide.
        savedGame(
            "c", mode = GameMode.Online("x"), humanColor = PieceColor.black, outcome = GameOutcome.Draw(DrawReason.stalemate),
            timeControl = TimeControl(minutes = 10, increment = 5), endedAt = millis(LocalDate.of(2026, 12, 13)), whiteName = "Alice", blackName = "Moi",
        ),
        // Il y a sept semaines : victoire en ligne avec les Noirs.
        savedGame(
            "d", moves = foolsMate, mode = GameMode.Online("y"), humanColor = PieceColor.black, outcome = blackWins,
            timeControl = TimeControl(minutes = 10, increment = 5), endedAt = millis(LocalDate.of(2026, 10, 28)), whiteName = "Alice", blackName = "Moi",
        ),
        // Trop ancienne pour la courbe, comptée dans les totaux.
        savedGame("e", outcome = whiteWins, endedAt = millis(LocalDate.of(2026, 6, 1)), blackName = "Novice"),
        // Jamais comptées : partie à deux, partie non terminée.
        savedGame("f", mode = GameMode.Local, outcome = whiteWins, endedAt = millis(LocalDate.of(2026, 12, 15))),
        savedGame("g", outcome = null, endedAt = null),
    )

    private val labels = DetailedStats.Labels(noClock = "Sans pendule", otherOpening = "Autre", cadence = { "cadence-${it.rawValue}" })

    private fun stats(scope: DetailedStats.Scope) = DetailedStats.compute(games, scope, labels, now, zone)

    @Test
    fun totauxEtCouleurs() {
        val stats = stats(DetailedStats.Scope.all)
        assertEquals(ResultTally(wins = 3, draws = 1, losses = 1), stats.overall)
        assertEquals(ResultTally(wins = 2, draws = 0, losses = 1), stats.asWhite)
        assertEquals(ResultTally(wins = 1, draws = 1, losses = 0), stats.asBlack)
        assertEquals(0.6, stats.overall.winRate!!, 1e-9)
        // (20 + 20 + 20 + 4 + 20) demi-coups sur 5 parties.
        assertEquals(8.4, stats.averageMoves!!, 1e-9)
    }

    @Test
    fun groupes() {
        val stats = stats(DetailedStats.Scope.all)
        assertEquals(
            listOf(
                StatsGroup("Sans pendule", ResultTally(wins = 1, losses = 1)),
                StatsGroup("cadence-rapid", ResultTally(wins = 1, draws = 1)),
                StatsGroup("cadence-blitz", ResultTally(wins = 1)),
            ),
            stats.byCadence,
        )
        assertEquals(
            listOf(
                StatsGroup("Alice", ResultTally(wins = 1, draws = 1)),
                StatsGroup("Capitaine", ResultTally(wins = 1, losses = 1)),
                StatsGroup("Novice", ResultTally(wins = 1)),
            ),
            stats.byOpponent,
        )
        assertEquals(5, stats.byOpening.sumOf { it.tally.total })
        assertTrue("l'espagnole est reconnue par le répertoire d'ouvertures", stats.byOpening.first().tally.total == 4)
        assertTrue(stats.byOpening.first().name != "Autre")
    }

    @Test
    fun semaines() {
        val weeks = stats(DetailedStats.Scope.all).weeks
        assertEquals(DetailedStats.weekCount, weeks.size)
        assertTrue(weeks.all { it.start.dayOfWeek == DayOfWeek.MONDAY })
        assertEquals(LocalDate.of(2026, 12, 14), weeks.last().start)
        assertEquals(LocalDate.of(2026, 10, 26), weeks.first().start)
        assertEquals(ResultTally(wins = 1, losses = 1), weeks.last().tally)
        assertEquals("le dimanche appartient à la semaine précédente", ResultTally(draws = 1), weeks[6].tally)
        assertEquals(ResultTally(wins = 1), weeks.first().tally)
        assertEquals("la partie de juin est hors de la courbe", 4, weeks.sumOf { it.tally.total })
    }

    @Test
    fun filtres() {
        val computer = stats(DetailedStats.Scope.computer)
        assertEquals(ResultTally(wins = 2, losses = 1), computer.overall)
        assertTrue(computer.byOpponent.none { it.name == "Alice" })

        val online = stats(DetailedStats.Scope.online)
        assertEquals(ResultTally(wins = 1, draws = 1), online.overall)
        assertEquals(ResultTally(), online.asWhite)
        assertEquals(listOf(StatsGroup("Alice", ResultTally(wins = 1, draws = 1))), online.byOpponent)
    }

    @Test
    fun historiqueVide() {
        val stats = DetailedStats.compute(emptyList(), DetailedStats.Scope.all, labels, now, zone)
        assertEquals(0, stats.overall.total)
        assertNull(stats.overall.winRate)
        assertNull(stats.averageMoves)
        assertTrue(stats.byCadence.isEmpty())
        assertEquals(DetailedStats.weekCount, stats.weeks.size)
    }

    @Test
    fun decompte() {
        val tally = ResultTally().adding(HumanResult.win).adding(HumanResult.draw).adding(HumanResult.loss).adding(HumanResult.win)
        assertEquals(ResultTally(wins = 2, draws = 1, losses = 1), tally)
        assertEquals(4, tally.total)
    }
}
