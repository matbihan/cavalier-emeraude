package fr.matthieu_lebihan.echecs.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.compose.rememberNavController
import fr.matthieu_lebihan.echecs.common.LocalAppNavigator
import fr.matthieu_lebihan.echecs.common.board.LocalBoardStyle
import fr.matthieu_lebihan.echecs.common.data.CommonServices
import fr.matthieu_lebihan.echecs.common.design.AppearanceMode
import fr.matthieu_lebihan.echecs.common.design.ArenaTheme
import fr.matthieu_lebihan.echecs.learn.LearnServices
import fr.matthieu_lebihan.echecs.online.OnlineServices

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Crée les magasins d'apprentissage dès le lancement : ils s'abonnent à l'historique des parties.
        LearnServices.get(this)
        handleLink(intent)

        setContent {
            val settings = remember { CommonServices.get(this).settings }
            val dark = when (settings.appearance) {
                AppearanceMode.dark -> true
                AppearanceMode.light -> false
                AppearanceMode.system -> isSystemInDarkTheme()
            }
            DisposableEffect(dark) {
                val transparent = Color.Transparent.toArgb()
                val style = if (dark) SystemBarStyle.dark(transparent) else SystemBarStyle.light(transparent, transparent)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose { }
            }
            ArenaTheme(settings.appearance) {
                val nav = rememberNavController()
                val context = LocalContext.current
                val navigator = remember(nav) { NavigatorImpl(context.applicationContext, nav) }
                LifecycleResumeEffect(Unit) {
                    LearnServices.get(context).onForeground()
                    onPauseOrDispose { }
                }
                CompositionLocalProvider(
                    LocalAppNavigator provides navigator,
                    LocalBoardStyle provides settings.boardStyle,
                ) {
                    AppRoot(nav, navigator)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLink(intent)
    }

    /** Intentions entrantes : notification distante touchée, retour de connexion OAuth ou lien d'invitation à une partie. */
    private fun handleLink(intent: Intent?) {
        intent ?: return
        val online = OnlineServices.get(this)
        if (online.handleNotificationIntent(intent)) return
        val uri = intent.data ?: return
        if (!online.handleRedirect(uri) && online.handleInviteLink(uri)) PendingLinks.openPlayTab.value = true
    }
}
