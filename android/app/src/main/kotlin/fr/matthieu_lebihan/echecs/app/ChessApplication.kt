package fr.matthieu_lebihan.echecs.app

import android.app.Application
import android.os.Build
import fr.matthieu_lebihan.echecs.common.AppEvents
import fr.matthieu_lebihan.echecs.learn.LearnServices
import fr.matthieu_lebihan.echecs.online.OnlineConfig
import fr.matthieu_lebihan.echecs.online.OnlineServices

class ChessApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        OnlineServices.configure(
            this,
            OnlineConfig(
                apiBaseUrl = BuildConfig.API_BASE_URL,
                // Le pare-feu de l'hébergeur refuse les requêtes sans User-Agent.
                userAgent = "CavalierEmeraude/${BuildConfig.VERSION_NAME} (Android ${Build.VERSION.RELEASE})",
                googleClientId = BuildConfig.GOOGLE_CLIENT_ID,
            ),
            progress = { LearnServices.get(this).progress },
        )
        // Crée les magasins d'apprentissage dès le lancement : ils s'abonnent à l'historique des parties.
        val learn = LearnServices.get(this)
        AppEvents.onTournamentFinished.add { id -> learn.noteTournament(id) }
    }
}
