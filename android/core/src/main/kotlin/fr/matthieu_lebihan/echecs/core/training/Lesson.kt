package fr.matthieu_lebihan.echecs.core

enum class LessonLevel {
    beginner, intermediate;

    val rawValue: Int get() = ordinal
}

/** Étape d'une leçon : une explication illustrée, ou un exercice à résoudre sur l'échiquier. */
data class LessonStep(
    val text: String,
    val fen: String,
    /** Cases mises en valeur (notation algébrique). */
    val marks: List<String>,
    /** Flèche illustrant un coup (UCI), sans obligation qu'il soit joué. */
    val arrow: String?,
    /** Suite à trouver ; `null` pour une simple explication. */
    val exercise: TrainingLine?,
    /** L'exercice a une solution objective, contrôlée par Stockfish (Tools/PuzzleForge verify-lessons). */
    val engineChecked: Boolean,
    val hint: String?,
    val success: String?,
) {
    companion object {
        fun explain(text: String, fen: String, marks: List<String> = emptyList(), arrow: String? = null): LessonStep =
            LessonStep(
                text = text, fen = fen, marks = marks, arrow = arrow, exercise = null,
                engineChecked = false, hint = null, success = null,
            )

        fun exercise(
            text: String, fen: String, moves: List<String>, mate: Boolean = false,
            alternatives: List<String> = emptyList(), checked: Boolean = true, marks: List<String> = emptyList(),
            hint: String? = null, success: String? = null,
        ): LessonStep =
            LessonStep(
                text = text, fen = fen, marks = marks, arrow = null,
                exercise = TrainingLine(fen = fen, moves = moves, endsInMate = mate, alternatives = alternatives),
                engineChecked = checked, hint = hint, success = success,
            )
    }
}

data class Lesson(
    val id: String,
    val title: String,
    val summary: String,
    /** Nom de symbole SF Symbols (identifiant conservé tel quel ; l'application Android le traduit en icône). */
    val symbol: String,
    val level: LessonLevel,
    val steps: List<LessonStep>,
) {
    val exerciseCount: Int get() = steps.count { it.exercise != null }
}
