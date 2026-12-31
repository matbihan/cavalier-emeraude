@file:OptIn(ExperimentalSerializationApi::class)

package fr.matthieu_lebihan.echecs.core

import kotlin.math.abs
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

/**
 * Progression du joueur dans les problèmes et les leçons, et niveau adaptatif des problèmes.
 *
 * Valeur immuable : là où le Swift a `mutating func record`, [record] renvoie la nouvelle progression
 * (penser à réaffecter : `progress = progress.record(…)`). Les champs se modifient avec `copy(…)`.
 */
@Serializable
data class TrainingProgress(
    @EncodeDefault val solved: Set<String> = emptySet(),
    @EncodeDefault val solvedFirstTry: Set<String> = emptySet(),
    @EncodeDefault val completedLessons: Set<String> = emptySet(),
    /** Niveau de difficulté proposé, de 1 à 5. */
    @EncodeDefault val level: Int = 1,
    /** Série en cours : positive pour des réussites du premier coup, négative pour des échecs. */
    @EncodeDefault val streak: Int = 0,
    /** Date du dernier changement de niveau ou de série, en millisecondes ; `null` si elle n'est pas connue. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val levelAt: Long? = null,
) {
    enum class PuzzleResult {
        /** Résolu sans erreur ni aide. */
        firstTry,

        /** Résolu après au moins une erreur ou un indice. */
        withHelp,

        /** Solution affichée : le problème reste à résoudre. */
        revealed,
    }

    companion object {
        val levels: IntRange = 1..5

        /** Réussites d'affilée pour monter d'un niveau, échecs d'affilée pour en descendre. */
        const val streakToPromote = 3
        const val streakToDemote = 2
    }

    /** Renvoie la progression après ce résultat (celle-ci n'est pas modifiée). */
    fun record(puzzle: Puzzle, result: PuzzleResult): TrainingProgress {
        val solved = if (result != PuzzleResult.revealed) this.solved + puzzle.id else this.solved
        var solvedFirstTry = this.solvedFirstTry
        var level = this.level
        var streak = this.streak
        if (result == PuzzleResult.firstTry) {
            solvedFirstTry = solvedFirstTry + puzzle.id
            streak = maxOf(streak, 0) + 1
            if (streak >= streakToPromote) {
                level = minOf(levels.last, level + 1)
                streak = 0
            }
        } else {
            streak = minOf(streak, 0) - 1
            if (streak <= -streakToDemote) {
                level = maxOf(levels.first, level - 1)
                streak = 0
            }
        }
        return copy(solved = solved, solvedFirstTry = solvedFirstTry, level = level, streak = streak)
    }

    /** Prochain problème : en priorité un problème non résolu, du niveau le plus proche du niveau courant. */
    fun nextPuzzle(puzzles: List<Puzzle>, theme: PuzzleTheme? = null, after: String? = null): Puzzle? {
        val pool = puzzles.filter { (theme == null || it.theme == theme) && it.id != after }
        val fresh = pool.filter { !solved.contains(it.id) }
        return (fresh.ifEmpty { pool }).minWithOrNull(compareBy<Puzzle> { abs(it.level - level) }.thenBy { it.id })
    }
}
