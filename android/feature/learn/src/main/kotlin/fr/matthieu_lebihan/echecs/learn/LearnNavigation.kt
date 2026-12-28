package fr.matthieu_lebihan.echecs.learn

import android.net.Uri
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument

/** Routes du module Apprendre, à ouvrir par `LocalAppNavigator.current.navigate(route)`. */
object LearnRoutes {
    const val puzzles = "learn/puzzles"
    const val stats = "learn/stats"
    const val achievements = "learn/achievements"
    const val coach = "learn/coach"

    /** Choix de la partie à analyser, dans l'historique local. */
    const val games = "learn/games"

    internal const val lessonPattern = "learn/lesson/{id}"
    internal const val coachStepPattern = "learn/coach/step/{stepId}"

    fun lesson(id: String): String = "learn/lesson/${Uri.encode(id)}"

    /** Étape de la séance du jour du coach (erreurs à rejouer, problèmes). */
    fun coachStep(stepId: String): String = "learn/coach/step/${Uri.encode(stepId)}"
}

/** Écrans du module Apprendre, à déclarer dans le graphe de navigation de l'application. */
fun NavGraphBuilder.learnDestinations() {
    composable(LearnRoutes.puzzles) { PuzzleTrainerScreen() }
    composable(LearnRoutes.stats) { StatsScreen() }
    composable(LearnRoutes.achievements) { AchievementsScreen() }
    composable(LearnRoutes.coach) { CoachScreen() }
    composable(LearnRoutes.games) { GamePickerScreen() }
    composable(LearnRoutes.lessonPattern, arguments = listOf(navArgument("id") { type = NavType.StringType })) { entry ->
        LessonScreen(entry.arguments?.getString("id").orEmpty())
    }
    composable(LearnRoutes.coachStepPattern, arguments = listOf(navArgument("stepId") { type = NavType.StringType })) { entry ->
        CoachStepScreen(entry.arguments?.getString("stepId").orEmpty())
    }
}
