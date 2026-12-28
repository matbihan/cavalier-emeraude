package fr.matthieu_lebihan.echecs.learn

import android.content.Context
import fr.matthieu_lebihan.echecs.core.Lesson
import fr.matthieu_lebihan.echecs.core.LessonCatalog
import fr.matthieu_lebihan.echecs.core.LessonStep
import fr.matthieu_lebihan.echecs.core.OpeningBook

/**
 * Textes des leçons et noms des ouvertures.
 *
 * Le catalogue du module `:core` porte le texte français d'origine (repris tel quel de l'application iOS).
 * Pour rester traduisibles, ces textes sont aussi dans `res/values/content.xml`, sous des noms calculés ici ;
 * l'écran lit la ressource, et ne retombe sur le texte du catalogue que si elle manque.
 * `ContentTextsTest` vérifie que le fichier de ressources correspond exactement au catalogue.
 */
internal object ContentKeys {
    private fun slug(value: String): String = value.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')

    fun lessonTitle(lessonId: String) = "learn_lesson_${slug(lessonId)}_title"
    fun lessonSummary(lessonId: String) = "learn_lesson_${slug(lessonId)}_summary"
    fun stepText(lessonId: String, index: Int) = "learn_lesson_${slug(lessonId)}_s${index + 1}_text"
    fun stepHint(lessonId: String, index: Int) = "learn_lesson_${slug(lessonId)}_s${index + 1}_hint"
    fun stepSuccess(lessonId: String, index: Int) = "learn_lesson_${slug(lessonId)}_s${index + 1}_success"
    fun opening(entry: OpeningBook.Entry) = "learn_opening_" + entry.moves.joinToString("_") { slug(it) }

    /** Toutes les ressources attendues, dans l'ordre du fichier : nom → texte français d'origine. */
    fun all(): List<Pair<String, String>> = buildList {
        for (lesson in LessonCatalog.all) {
            add(lessonTitle(lesson.id) to lesson.title)
            add(lessonSummary(lesson.id) to lesson.summary)
            lesson.steps.forEachIndexed { index, step ->
                add(stepText(lesson.id, index) to step.text)
                step.hint?.let { add(stepHint(lesson.id, index) to it) }
                step.success?.let { add(stepSuccess(lesson.id, index) to it) }
            }
        }
        for (entry in OpeningBook.entries) add(opening(entry) to entry.name)
    }
}

private fun Context.contentText(key: String, fallback: String): String {
    val id = resources.getIdentifier(key, "string", packageName)
    return if (id != 0) getString(id) else fallback
}

internal fun Lesson.title(context: Context): String = context.contentText(ContentKeys.lessonTitle(id), title)
internal fun Lesson.summary(context: Context): String = context.contentText(ContentKeys.lessonSummary(id), summary)

/** Textes d'une étape, lus dans les ressources. */
internal class StepTexts(val text: String, val hint: String?, val success: String?)

internal fun Lesson.stepTexts(context: Context, index: Int): StepTexts {
    val step: LessonStep = steps[index]
    return StepTexts(
        text = context.contentText(ContentKeys.stepText(id, index), step.text),
        hint = step.hint?.let { context.contentText(ContentKeys.stepHint(id, index), it) },
        success = step.success?.let { context.contentText(ContentKeys.stepSuccess(id, index), it) },
    )
}

internal fun OpeningBook.Entry.localizedName(context: Context): String = context.contentText(ContentKeys.opening(this), name)
