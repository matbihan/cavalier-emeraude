@file:OptIn(ExperimentalSerializationApi::class)

package fr.matthieu_lebihan.echecs.core

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * Activité d'une séance d'entraînement. Les cas Swift `.mistakes(count:)`, `.lesson(id:)` et
 * `.puzzles(theme:count:)` sont ici [Mistakes], [Lesson] et [Puzzles].
 * JSON identique à celui du Swift : `{"mistakes":{"count":4}}`, `{"lesson":{"id":"fork"}}`,
 * `{"puzzles":{"theme":"mateIn2","count":6}}` (`theme` absent quand il est nul).
 */
@Serializable(with = PlanActivitySerializer::class)
sealed interface PlanActivity {
    /** Rejouer ses propres erreurs : retrouver le coup que le moteur préférait. */
    @Serializable
    data class Mistakes(val count: Int) : PlanActivity

    @Serializable
    data class Lesson(val id: String) : PlanActivity

    @Serializable
    data class Puzzles(
        @EncodeDefault(EncodeDefault.Mode.NEVER) val theme: PuzzleTheme? = null,
        val count: Int,
    ) : PlanActivity
}

@Serializable
private class PlanActivitySurrogate(
    @EncodeDefault(EncodeDefault.Mode.NEVER) val mistakes: PlanActivity.Mistakes? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val lesson: PlanActivity.Lesson? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val puzzles: PlanActivity.Puzzles? = null,
)

internal object PlanActivitySerializer : KSerializer<PlanActivity> {
    override val descriptor: SerialDescriptor =
        SerialDescriptor("fr.matthieu_lebihan.echecs.core.PlanActivity", PlanActivitySurrogate.serializer().descriptor)

    override fun serialize(encoder: Encoder, value: PlanActivity) {
        val surrogate = when (value) {
            is PlanActivity.Mistakes -> PlanActivitySurrogate(mistakes = value)
            is PlanActivity.Lesson -> PlanActivitySurrogate(lesson = value)
            is PlanActivity.Puzzles -> PlanActivitySurrogate(puzzles = value)
        }
        encoder.encodeSerializableValue(PlanActivitySurrogate.serializer(), surrogate)
    }

    override fun deserialize(decoder: Decoder): PlanActivity {
        val surrogate = decoder.decodeSerializableValue(PlanActivitySurrogate.serializer())
        return surrogate.mistakes ?: surrogate.lesson ?: surrogate.puzzles
            ?: throw SerializationException("PlanActivity : ni « mistakes », ni « lesson », ni « puzzles »")
    }
}

@Serializable
data class PlanStep(
    val id: String,
    val activity: PlanActivity,
    val minutes: Int,
    /** Faiblesse que l'étape travaille ; `null` pour un entraînement général. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val reason: WeaknessKind? = null,
)

/**
 * Séance du jour : 10 à 15 minutes, construite à partir du diagnostic.
 * Se construit avec `TrainingPlan(report, progress, day, reviewableErrors)`.
 */
@Serializable
data class TrainingPlan(val steps: List<PlanStep>) {
    val totalMinutes: Int get() = steps.sumOf { it.minutes }

    /** Faux : aucune faiblesse n'est établie, le programme est un entraînement général. */
    val isPersonalized: Boolean get() = steps.any { it.reason != null }

    companion object {
        val minutes: IntRange = 10..15
        const val lessonMinutes = 5
        const val maximumMistakes = 4

        /** Leçons qui travaillent une faiblesse, par ordre de priorité. */
        fun lessons(kind: WeaknessKind): List<String> = when (kind) {
            WeaknessKind.hangingPieces -> listOf("values", "fork", "pin")
            WeaknessKind.missedTactics, WeaknessKind.middlegame -> listOf("fork", "pin", "skewer", "discovery")
            WeaknessKind.kingSafety -> listOf("opening-principles", "special-moves")
            WeaknessKind.conversion -> listOf("basic-mates", "check-and-mate")
            WeaknessKind.opening, WeaknessKind.openingTime -> listOf("opening-principles")
            WeaknessKind.endgame, WeaknessKind.pawnEndings -> listOf("pawn-endings", "basic-mates")
            WeaknessKind.hastyErrors -> emptyList()
        }

        /** Thèmes de problèmes qui travaillent une faiblesse. */
        fun themes(kind: WeaknessKind): List<PuzzleTheme> = when (kind) {
            WeaknessKind.hangingPieces, WeaknessKind.missedTactics, WeaknessKind.middlegame, WeaknessKind.hastyErrors ->
                listOf(PuzzleTheme.advantage, PuzzleTheme.mateIn2)
            WeaknessKind.kingSafety -> listOf(PuzzleTheme.mateIn1, PuzzleTheme.mateIn2)
            WeaknessKind.conversion, WeaknessKind.endgame, WeaknessKind.pawnEndings ->
                listOf(PuzzleTheme.mateIn2, PuzzleTheme.mateIn3)
            WeaknessKind.opening, WeaknessKind.openingTime -> emptyList()
        }

        /**
         * @param day numéro du jour, pour faire tourner les thèmes d'un jour à l'autre.
         * @param reviewableErrors nombre d'erreurs du joueur qui peuvent être rejouées.
         */
        operator fun invoke(report: CoachReport, progress: TrainingProgress, day: Int, reviewableErrors: Int): TrainingPlan {
            val steps = ArrayList<PlanStep>()
            val main = report.weaknesses.firstOrNull()
            val second = report.weaknesses.drop(1).firstOrNull()

            val mistakes = minOf(maximumMistakes, reviewableErrors)
            if (mistakes > 0) {
                steps.add(PlanStep(id = "mistakes", activity = PlanActivity.Mistakes(count = mistakes), minutes = mistakes, reason = main?.kind))
            }

            // Une leçon : la première non terminée parmi celles de la faiblesse principale, puis de la deuxième,
            // sinon la suivante du cursus.
            val open = { id: String -> !progress.completedLessons.contains(id) && LessonCatalog.lesson(id = id) != null }
            var lesson: Pair<String, WeaknessKind?>? = null
            for (weakness in listOfNotNull(main, second)) {
                if (lesson != null) continue
                lessons(weakness.kind).firstOrNull(open)?.let { lesson = it to weakness.kind }
            }
            if (lesson == null && main == null) {
                LessonCatalog.all.firstOrNull { open(it.id) }?.let { lesson = it.id to null }
            }
            lesson?.let { (id, reason) ->
                steps.add(PlanStep(id = "lesson-$id", activity = PlanActivity.Lesson(id = id), minutes = lessonMinutes, reason = reason))
            }

            // Des problèmes pour compléter jusqu'à 12 minutes environ, une minute par problème, au moins trois.
            val source = listOfNotNull(main, second).firstOrNull { themes(it.kind).isNotEmpty() }
            val rotation = source?.let { themes(it.kind) } ?: emptyList()
            val theme = if (rotation.isEmpty()) null else rotation[((day % rotation.size) + rotation.size) % rotation.size]
            val used = steps.sumOf { it.minutes }
            val count = maxOf(3, minOf(minutes.last - used, 12 - used))
            steps.add(
                PlanStep(
                    id = "puzzles-${theme?.rawValue ?: "all"}", activity = PlanActivity.Puzzles(theme = theme, count = count),
                    minutes = count, reason = source?.kind,
                )
            )
            return TrainingPlan(steps)
        }
    }
}
