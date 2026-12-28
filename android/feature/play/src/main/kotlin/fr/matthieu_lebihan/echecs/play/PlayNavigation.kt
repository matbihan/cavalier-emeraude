package fr.matthieu_lebihan.echecs.play

import androidx.compose.runtime.Composable
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import fr.matthieu_lebihan.echecs.common.model.SavedGame
import fr.matthieu_lebihan.echecs.core.Game

/**
 * Destinations du module : partie en cours ([PlayRoutes.game]), historique ([PlayRoutes.history])
 * et relecture ([PlayRoutes.replay]).
 *
 * @param analysisSection section d'analyse affichée sous la relecture ; `onSelectPly` affiche le demi-coup
 * choisi sur l'échiquier et remonte en haut de l'écran.
 */
fun NavGraphBuilder.playDestinations(
    analysisSection: @Composable (record: SavedGame, game: Game, ply: Int, onSelectPly: (Int) -> Unit) -> Unit,
) {
    composable(PlayRoutes.game) { GameRoute() }
    composable(PlayRoutes.history) { HistoryRoute() }
    composable(
        route = PlayRoutes.replayPattern,
        arguments = listOf(
            navArgument(PlayRoutes.replayGameId) { type = NavType.StringType },
            navArgument(PlayRoutes.replayPly) {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
        ),
    ) { entry ->
        ReplayRoute(
            gameId = entry.arguments?.getString(PlayRoutes.replayGameId).orEmpty(),
            initialPly = entry.arguments?.getString(PlayRoutes.replayPly)?.toIntOrNull(),
            analysisSection = analysisSection,
        )
    }
}
