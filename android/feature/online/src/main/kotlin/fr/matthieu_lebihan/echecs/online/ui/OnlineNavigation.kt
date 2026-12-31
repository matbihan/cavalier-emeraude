package fr.matthieu_lebihan.echecs.online.ui

import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import fr.matthieu_lebihan.echecs.online.OnlineRoutes

/**
 * Destinations du jeu en ligne, à déclarer dans le graphe de navigation de l'application :
 * compte, partie en ligne, amis, conversation, parties par correspondance, tournois.
 */
fun NavGraphBuilder.onlineDestinations() {
    val id = listOf(navArgument("id") { type = NavType.StringType })
    composable(OnlineRoutes.account) { AccountScreen() }
    composable(OnlineRoutes.friends) { FriendsScreen() }
    composable(OnlineRoutes.correspondence) { CorrespondenceScreen() }
    composable(OnlineRoutes.tournaments) { TournamentsScreen() }
    composable(OnlineRoutes.gamePattern, id) { entry -> OnlineGameScreen(entry.arguments?.getString("id").orEmpty()) }
    composable(OnlineRoutes.conversationPattern, id) { entry -> ConversationScreen(entry.arguments?.getString("id").orEmpty()) }
    composable(OnlineRoutes.tournamentPattern, id) { entry -> TournamentScreen(entry.arguments?.getString("id").orEmpty()) }
}
