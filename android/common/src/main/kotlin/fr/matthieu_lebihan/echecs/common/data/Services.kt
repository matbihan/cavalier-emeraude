package fr.matthieu_lebihan.echecs.common.data

import android.content.Context
import fr.matthieu_lebihan.echecs.common.R
import java.io.File

/**
 * Services partagés par tous les écrans (préférences, historique, sons). Un seul exemplaire par processus,
 * créé à la première demande ; les tests construisent directement les classes avec un dossier temporaire.
 */
class CommonServices private constructor(context: Context) {
    /** Dossier privé des données de l'application (historique, progression, caches d'analyse). */
    val dataDirectory: File = File(context.filesDir, "ChessArena").apply { mkdirs() }
    val settings = AppSettings(PreferencesKeyValueStore(context, "settings"), context.getString(R.string.default_player_name))
    val gameStore = GameStore(dataDirectory)
    val feedback by lazy { FeedbackPlayer(context, settings) }

    companion object {
        @Volatile private var instance: CommonServices? = null

        fun get(context: Context): CommonServices =
            instance ?: synchronized(this) { instance ?: CommonServices(context.applicationContext).also { instance = it } }
    }
}
