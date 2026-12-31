package fr.matthieu_lebihan.echecs.learn

import fr.matthieu_lebihan.echecs.common.model.GameMode
import fr.matthieu_lebihan.echecs.common.model.HumanResult
import fr.matthieu_lebihan.echecs.common.model.SavedGame
import fr.matthieu_lebihan.echecs.core.Game
import fr.matthieu_lebihan.echecs.core.OpeningBook
import fr.matthieu_lebihan.echecs.core.PieceColor
import fr.matthieu_lebihan.echecs.core.TimeControl
import fr.matthieu_lebihan.echecs.core.parse
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** Décompte de résultats du point de vue du joueur. */
data class ResultTally(val wins: Int = 0, val draws: Int = 0, val losses: Int = 0) {
    val total: Int get() = wins + draws + losses
    val winRate: Double? get() = if (total == 0) null else wins.toDouble() / total

    fun adding(result: HumanResult): ResultTally = when (result) {
        HumanResult.win -> copy(wins = wins + 1)
        HumanResult.draw -> copy(draws = draws + 1)
        HumanResult.loss -> copy(losses = losses + 1)
    }
}

data class StatsGroup(val name: String, val tally: ResultTally)

/** Résultats d'une semaine ; `start` est son lundi. */
data class WeekTally(val start: LocalDate, val tally: ResultTally)

/**
 * Statistiques détaillées, calculées sur l'appareil à partir de l'historique des parties
 * contre l'ordinateur et en ligne (les parties à deux sur le même appareil n'ont pas de « joueur »).
 */
data class DetailedStats(
    val overall: ResultTally,
    val asWhite: ResultTally,
    val asBlack: ResultTally,
    val byCadence: List<StatsGroup>,
    val byOpponent: List<StatsGroup>,
    val byOpening: List<StatsGroup>,
    /** Les huit dernières semaines, de la plus ancienne à la semaine en cours. */
    val weeks: List<WeekTally>,
    /** Longueur moyenne des parties, en coups complets. */
    val averageMoves: Double?,
) {
    enum class Scope { all, computer, online }

    /** Libellés traduits des groupes qui n'ont pas de nom propre. */
    data class Labels(
        val noClock: String,
        val correspondence: String = "",
        val otherOpening: String,
        val cadence: (TimeControl.Category) -> String = { it.rawValue },
        val opening: (OpeningBook.Entry) -> String = { it.name },
    )

    companion object {
        const val weekCount = 8

        fun compute(
            games: List<SavedGame>,
            scope: Scope,
            labels: Labels,
            now: Long = System.currentTimeMillis(),
            zone: ZoneId = ZoneId.systemDefault(),
        ): DetailedStats {
            val thisWeek = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            val weekStarts = (weekCount - 1 downTo 0).map { thisWeek.minusWeeks(it.toLong()) }
            val weekTallies = Array(weekCount) { ResultTally() }

            var overall = ResultTally(); var asWhite = ResultTally(); var asBlack = ResultTally()
            val cadences = LinkedHashMap<String, ResultTally>()
            val opponents = LinkedHashMap<String, ResultTally>()
            val openings = LinkedHashMap<String, ResultTally>()
            fun MutableMap<String, ResultTally>.add(key: String, result: HumanResult) {
                this[key] = (this[key] ?: ResultTally()).adding(result)
            }
            var plies = 0
            for (game in games) {
                val result = game.humanResult ?: continue
                val mode = game.setup.mode
                if (scope == Scope.computer && mode is GameMode.Online) continue
                if (scope == Scope.online && mode is GameMode.Ai) continue
                overall = overall.adding(result)
                if (game.setup.humanColor == PieceColor.white) asWhite = asWhite.adding(result) else asBlack = asBlack.adding(result)
                plies += game.plyCount

                cadences.add(game.setup.timeControl?.let { if (it.daysPerMove != null) labels.correspondence else labels.cadence(it.category) } ?: labels.noClock, result)
                opponents.add(game.setup.name(game.setup.humanColor.opposite), result)
                val opening = runCatching { Game.parse(game.pgn).game }.getOrNull()?.let { OpeningBook.entry(it) }?.let(labels.opening)
                openings.add(opening ?: labels.otherOpening, result)

                val end = game.endedAt ?: continue
                val day = Instant.ofEpochMilli(end).atZone(zone).toLocalDate()
                val index = weekStarts.indexOfLast { !it.isAfter(day) }
                if (index >= 0 && day.isBefore(weekStarts[index].plusWeeks(1))) {
                    weekTallies[index] = weekTallies[index].adding(result)
                }
            }
            // Les groupes les plus fournis d'abord ; à égalité, par ordre alphabétique.
            fun sorted(groups: Map<String, ResultTally>): List<StatsGroup> =
                groups.map { StatsGroup(it.key, it.value) }
                    .sortedWith(compareByDescending<StatsGroup> { it.tally.total }.thenBy { it.name })
            return DetailedStats(
                overall = overall, asWhite = asWhite, asBlack = asBlack,
                byCadence = sorted(cadences), byOpponent = sorted(opponents), byOpening = sorted(openings),
                weeks = weekStarts.mapIndexed { index, start -> WeekTally(start, weekTallies[index]) },
                averageMoves = if (overall.total == 0) null else plies.toDouble() / 2 / overall.total,
            )
        }
    }
}
