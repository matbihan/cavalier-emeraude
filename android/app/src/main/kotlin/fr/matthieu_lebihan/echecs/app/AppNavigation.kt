package fr.matthieu_lebihan.echecs.app

import android.content.Context
import androidx.navigation.NavHostController
import fr.matthieu_lebihan.echecs.common.AppNavigator
import fr.matthieu_lebihan.echecs.common.model.GameSetup
import fr.matthieu_lebihan.echecs.online.OnlineRoutes
import fr.matthieu_lebihan.echecs.play.PlayRoutes
import fr.matthieu_lebihan.echecs.play.PlayServices

/** Routes déclarées par l'application hôte. */
object AppRoutes {
    /** Écran principal à cinq onglets. */
    const val main = "main"
    const val licenses = "app/licenses"
}

/** Implémentation de la passerelle de navigation entre modules. */
class NavigatorImpl(private val context: Context, private val nav: NavHostController) : AppNavigator {
    private val play get() = PlayServices.get(context)

    private val currentRoute: String? get() = nav.currentBackStackEntry?.destination?.route

    override fun startGame(setup: GameSetup) {
        play.start(setup)
        showGame()
    }

    override fun resumeGame() {
        if (play.activeSession != null || play.resume()) showGame()
    }

    private fun showGame() {
        if (currentRoute != PlayRoutes.game) nav.navigate(PlayRoutes.game) { launchSingleTop = true }
    }

    override fun openReplay(gameId: String, initialPly: Int?) {
        nav.navigate(PlayRoutes.replay(gameId, initialPly))
    }

    override fun openOnlineGame(gameId: String) {
        // Comme sur iOS : la partie locale affichée est fermée (elle reste sauvegardée et reprenable).
        play.close()
        // Une partie en ligne déjà affichée est remplacée ; les autres écrans (tournoi, amis) restent dessous.
        if (currentRoute?.startsWith("online/game") == true) nav.popBackStack()
        nav.navigate(OnlineRoutes.game(gameId)) { launchSingleTop = true }
    }

    override fun openAccount() {
        nav.navigate(OnlineRoutes.account) { launchSingleTop = true }
    }

    override fun navigate(route: String) {
        nav.navigate(route) { launchSingleTop = true }
    }

    override fun back() {
        if (!nav.popBackStack()) nav.navigate(AppRoutes.main) { launchSingleTop = true }
    }

    /** Vrai si une partie (locale ou en ligne) est affichée : on n'interrompt pas le joueur par une navigation. */
    val isInGame: Boolean
        get() = currentRoute == PlayRoutes.game || currentRoute?.startsWith("online/game") == true
}
