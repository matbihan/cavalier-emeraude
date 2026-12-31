@file:OptIn(ExperimentalSerializationApi::class)

package fr.matthieu_lebihan.echecs.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

/** Ce que le joueur vient de faire, compté pour les missions du jour. */
sealed interface EngagementEvent {
    data class GameFinished(val won: Boolean) : EngagementEvent
    data class PuzzleSolved(val firstTry: Boolean) : EngagementEvent
    data object LessonCompleted : EngagementEvent
    data object AnalysisCompleted : EngagementEvent
}

@Serializable
data class Mission(val kind: Kind, val target: Int) {
    @Serializable
    enum class Kind {
        playGame, winGame, solvePuzzles, firstTryPuzzles, completeLesson, analyseGame;

        val rawValue: String get() = name

        companion object {
            operator fun invoke(rawValue: String): Kind? = entries.firstOrNull { it.name == rawValue }
        }
    }

    val id: String get() = kind.rawValue
}

object DailyMissions {
    /**
     * Trois missions par jour : une de jeu, une de tactique, une d'étude. Le choix ne dépend que du jour,
     * toutes sont réalisables hors connexion.
     */
    fun missions(forDay: Int): List<Mission> {
        val play = listOf(Mission(Mission.Kind.playGame, 1), Mission(Mission.Kind.winGame, 1), Mission(Mission.Kind.playGame, 2))
        val tactics = listOf(
            Mission(Mission.Kind.solvePuzzles, 3), Mission(Mission.Kind.firstTryPuzzles, 2), Mission(Mission.Kind.solvePuzzles, 5),
        )
        val study = listOf(Mission(Mission.Kind.completeLesson, 1), Mission(Mission.Kind.analyseGame, 1))
        val index = ((forDay % 6) + 6) % 6
        return listOf(play[index % 3], tactics[(index / 2 + index) % 3], study[index % 2])
    }

    private val referenceDay: LocalDate = LocalDate.of(2026, 1, 1)

    /**
     * Numéro du jour calendaire local, compté depuis le 1er janvier 2026 (0 ce jour-là, négatif avant).
     *
     * Ce calcul n'est pas dans le paquet Swift ChessCore mais dans l'application iOS
     * (`EngagementStore.dayNumber`, avec `Calendar.current`) ; il est reproduit ici pour que les deux
     * applications numérotent les jours de la même façon : nombre de jours calendaires entre le
     * 1er janvier 2026 et la date locale de l'instant donné, dans le fuseau de l'appareil
     * (calendrier grégorien ; les changements d'heure ne décalent rien).
     *
     * @param epochMillis instant en millisecondes depuis 1970 (UTC), par défaut maintenant.
     * @param zone fuseau horaire, par défaut celui de l'appareil.
     */
    fun dayNumber(epochMillis: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): Int =
        ChronoUnit.DAYS.between(referenceDay, Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate()).toInt()
}

/**
 * Avancement des missions et compteurs durables de l'engagement. Le « jour » est un numéro de jour
 * calendaire fourni par l'appelant, ce qui rend la logique testable sans horloge.
 *
 * Valeur immuable : là où le Swift a des `mutating func`, [roll], [record] et [noteTournament] renvoient
 * le nouvel état, et [unlockNew] renvoie le nouvel état avec les succès obtenus
 * (penser à réaffecter : `state = state.record(…)`).
 */
@Serializable
data class EngagementState(
    val day: Int,
    @EncodeDefault val counters: Map<String, Int> = emptyMap(),
    /** Jours où les trois missions ont été accomplies. */
    @EncodeDefault val perfectDays: Set<Int> = emptySet(),
    @EncodeDefault val analyses: Int = 0,
    /** Tournois terminés auxquels le joueur a participé. */
    @EncodeDefault val tournaments: Set<String> = emptySet(),
    /** Succès déjà annoncés au joueur, avec le jour de leur obtention. */
    @EncodeDefault val unlocked: Map<String, Int> = emptyMap(),
    /** Compteurs du jour et analyses des autres appareils du joueur ; `null` sans synchronisation. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val otherCounters: Map<String, Int>? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val otherAnalyses: Int? = null,
) {
    val missions: List<Mission> get() = DailyMissions.missions(forDay = day)

    fun progress(of: Mission): Int =
        minOf(of.target, (counters[of.kind.rawValue] ?: 0) + (otherCounters?.get(of.kind.rawValue) ?: 0))

    fun isDone(mission: Mission): Boolean = progress(of = mission) >= mission.target

    /** Analyses menées sur tous les appareils du joueur. */
    val totalAnalyses: Int get() = analyses + (otherAnalyses ?: 0)

    val allDone: Boolean get() = missions.all { isDone(it) }

    /** Jours parfaits consécutifs jusqu'à aujourd'hui (ou hier si la journée n'est pas finie). */
    val perfectStreak: Int
        get() {
            var cursor = if (perfectDays.contains(day)) day else day - 1
            var streak = 0
            while (perfectDays.contains(cursor)) {
                streak += 1
                cursor -= 1
            }
            return streak
        }

    /** Passe au jour indiqué : les compteurs du jour repartent de zéro. */
    fun roll(to: Int): EngagementState = if (to == day) this else copy(day = to, counters = emptyMap(), otherCounters = null)

    fun record(event: EngagementEvent, day: Int): EngagementState {
        val rolled = roll(to = day)
        val counters = LinkedHashMap(rolled.counters)
        var analyses = rolled.analyses
        fun add(kind: Mission.Kind) {
            counters[kind.rawValue] = (counters[kind.rawValue] ?: 0) + 1
        }
        when (event) {
            is EngagementEvent.GameFinished -> {
                add(Mission.Kind.playGame)
                if (event.won) add(Mission.Kind.winGame)
            }
            is EngagementEvent.PuzzleSolved -> {
                add(Mission.Kind.solvePuzzles)
                if (event.firstTry) add(Mission.Kind.firstTryPuzzles)
            }
            EngagementEvent.LessonCompleted -> add(Mission.Kind.completeLesson)
            EngagementEvent.AnalysisCompleted -> {
                add(Mission.Kind.analyseGame)
                analyses += 1
            }
        }
        val next = rolled.copy(counters = counters, analyses = analyses)
        return if (next.allDone) next.copy(perfectDays = next.perfectDays + next.day) else next
    }

    fun noteTournament(id: String): EngagementState = copy(tournaments = tournaments + id)

    /**
     * Enregistre les succès nouvellement obtenus et les renvoie, dans l'ordre du catalogue :
     * `val (state, fresh) = state.unlockNew(record)`.
     */
    fun unlockNew(record: PlayerRecord): Pair<EngagementState, List<Achievement>> {
        val fresh = Achievement.all.filter { unlocked[it.id] == null && it.isUnlocked(record) }
        if (fresh.isEmpty()) return this to fresh
        return copy(unlocked = unlocked + fresh.associate { it.id to day }) to fresh
    }
}
