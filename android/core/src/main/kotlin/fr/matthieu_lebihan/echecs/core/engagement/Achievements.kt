package fr.matthieu_lebihan.echecs.core

/**
 * Faits cumulés sur le joueur, calculés à partir de ses données réelles (historique, entraînement).
 * Valeur immuable : les champs se modifient avec `copy(…)`.
 */
data class PlayerRecord(
    /** Parties terminées contre l'ordinateur ou en ligne (les parties à deux sur l'appareil ne comptent pas). */
    val games: Int = 0,
    val wins: Int = 0,
    val winsAsBlack: Int = 0,
    val bestWinStreak: Int = 0,
    /** Niveau (1 à 10) du plus fort adversaire virtuel battu ; 0 si aucun. */
    val strongestOpponentBeaten: Int = 0,
    /** Nombre de coups de la victoire par mat la plus rapide. */
    val fastestMate: Int? = null,
    val onlineGames: Int = 0,
    val onlineWins: Int = 0,
    val puzzlesSolved: Int = 0,
    val puzzlesFirstTry: Int = 0,
    val lessonsCompleted: Int = 0,
    val lessonCount: Int = 0,
    val analyses: Int = 0,
    val perfectDays: Int = 0,
    val tournaments: Int = 0,
)

/**
 * Succès : un objectif chiffré, mesuré sur `PlayerRecord`. Rien n'est attribué sans avoir été accompli.
 * Deux succès sont égaux s'ils ont le même identifiant.
 */
class Achievement internal constructor(
    val id: String,
    val category: Category,
    val target: Int,
    private val measure: (PlayerRecord) -> Int,
) {
    enum class Category {
        play, online, training;

        val rawValue: String get() = name

        companion object {
            operator fun invoke(rawValue: String): Category? = entries.firstOrNull { it.name == rawValue }
        }
    }

    /** Avancement borné à l'objectif. */
    fun progress(record: PlayerRecord): Int = minOf(target, maxOf(0, measure(record)))

    fun isUnlocked(record: PlayerRecord): Boolean = measure(record) >= target

    override fun equals(other: Any?): Boolean = other is Achievement && id == other.id

    override fun hashCode(): Int = id.hashCode()

    override fun toString(): String = "Achievement($id)"

    companion object {
        val all: List<Achievement> = listOf(
            Achievement("first-game", Category.play, target = 1) { it.games },
            Achievement("first-win", Category.play, target = 1) { it.wins },
            Achievement("ten-wins", Category.play, target = 10) { it.wins },
            Achievement("fifty-games", Category.play, target = 50) { it.games },
            Achievement("streak-3", Category.play, target = 3) { it.bestWinStreak },
            Achievement("black-win", Category.play, target = 1) { it.winsAsBlack },
            Achievement("quick-mate", Category.play, target = 1) { if ((it.fastestMate ?: Int.MAX_VALUE) <= 20) 1 else 0 },
            Achievement("level-5", Category.play, target = 5) { it.strongestOpponentBeaten },
            Achievement("level-8", Category.play, target = 8) { it.strongestOpponentBeaten },
            Achievement("online-debut", Category.online, target = 1) { it.onlineGames },
            Achievement("online-wins-5", Category.online, target = 5) { it.onlineWins },
            Achievement("tournament", Category.online, target = 1) { it.tournaments },
            Achievement("puzzles-10", Category.training, target = 10) { it.puzzlesSolved },
            Achievement("puzzles-50", Category.training, target = 50) { it.puzzlesSolved },
            Achievement("first-try-10", Category.training, target = 10) { it.puzzlesFirstTry },
            Achievement("first-lesson", Category.training, target = 1) { it.lessonsCompleted },
            // Objectif fixé sur le catalogue livré ; sans leçon connue, le succès reste verrouillé.
            Achievement("all-lessons", Category.training, target = 1) {
                if (it.lessonCount > 0 && it.lessonsCompleted >= it.lessonCount) 1 else 0
            },
            Achievement("analyst", Category.training, target = 3) { it.analyses },
            Achievement("perfect-week", Category.training, target = 7) { it.perfectDays },
        )
    }
}
