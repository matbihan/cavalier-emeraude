package fr.matthieu_lebihan.echecs.common

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.staticCompositionLocalOf
import fr.matthieu_lebihan.echecs.common.model.GameSetup
import java.util.UUID

/**
 * Passerelle de navigation entre modules : chaque fonctionnalité déclare ses propres écrans,
 * et passe par cette interface (implémentée par `:app`) pour ouvrir ceux d'un autre module.
 */
interface AppNavigator {
    /** Démarre une partie locale ou contre l'ordinateur et l'affiche. Une partie en cours non terminée est remplacée. */
    fun startGame(setup: GameSetup)

    /** Reprend la partie locale sauvegardée, s'il y en a une. */
    fun resumeGame()

    /** Ouvre la relecture d'une partie de l'historique local, éventuellement à un demi-coup donné. */
    fun openReplay(gameId: String, initialPly: Int? = null)

    /** Ouvre (ou rouvre) une partie en ligne. */
    fun openOnlineGame(gameId: String)

    /** Ouvre l'écran de connexion ou de création de compte. */
    fun openAccount()

    /** Ouvre une destination déclarée dans le graphe de navigation (routes publiques des modules). */
    fun navigate(route: String)

    /** Revient à l'écran précédent. */
    fun back()
}

val LocalAppNavigator = staticCompositionLocalOf<AppNavigator> { error("AppNavigator non fourni") }

/** Bannière d'information affichée par-dessus l'écran courant (succès obtenu, message reçu…). */
data class AppBanner(
    /** Nom de symbole, voir `symbolIcon`. */
    val symbol: String,
    val title: String,
    val text: String,
    /** Destination ouverte par un appui, ou `null`. */
    val route: String? = null,
    val id: String = UUID.randomUUID().toString(),
)

/** File des bannières en attente, la première étant visible. Dessinée par `:app`. */
object BannerCenter {
    val banners = mutableStateListOf<AppBanner>()

    fun show(banner: AppBanner) {
        banners.add(banner)
    }

    fun dismiss(banner: AppBanner) {
        banners.removeAll { it.id == banner.id }
    }
}

/** Événements publiés par un module et écoutés par un autre, câblés par `:app`. */
object AppEvents {
    /** Un tournoi auquel le joueur participait est terminé (identifiant du tournoi). Peut être émis plusieurs fois. */
    val onTournamentFinished = ArrayList<(String) -> Unit>()

    fun tournamentFinished(id: String) = onTournamentFinished.toList().forEach { it(id) }
}
