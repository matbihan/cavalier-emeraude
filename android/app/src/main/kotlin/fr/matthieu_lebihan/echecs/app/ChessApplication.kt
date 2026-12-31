package fr.matthieu_lebihan.echecs.app

import android.app.Application
import android.os.Build
import fr.matthieu_lebihan.echecs.common.AppEvents
import fr.matthieu_lebihan.echecs.learn.LearnServices
import fr.matthieu_lebihan.echecs.online.OnlineConfig
import fr.matthieu_lebihan.echecs.online.OnlineServices
import fr.matthieu_lebihan.echecs.online.PushConfig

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
                // Vide tant que le projet Firebase n'existe pas : les notifications distantes restent absentes.
                push = PushConfig(
                    projectId = BuildConfig.FIREBASE_PROJECT_ID,
                    appId = BuildConfig.FIREBASE_APP_ID,
                    apiKey = BuildConfig.FIREBASE_API_KEY,
                    senderId = BuildConfig.FIREBASE_SENDER_ID,
                ),
            ),
        )
        // Crée les magasins d'apprentissage dès le lancement : ils s'abonnent à l'historique des parties.
        val learn = LearnServices.get(this)
        AppEvents.onTournamentFinished.add { id -> learn.engagement.noteTournament(id) }
    }
}
