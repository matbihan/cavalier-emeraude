package fr.matthieu_lebihan.echecs.online

import java.net.URI

/**
 * Configuration du jeu en ligne, fournie par l'application hôte (aucune valeur n'est écrite dans ce module).
 *
 * @param apiBaseUrl adresse du serveur, sans `/api/v1` ; vide : le jeu en ligne est annoncé comme non configuré.
 * @param userAgent en-tête `User-Agent` de toutes les requêtes (le pare-feu de l'hébergeur le réclame).
 * @param googleClientId identifiant client OAuth Google (`….apps.googleusercontent.com`) ; vide : pas de bouton Google.
 * @param appleEnabled réservé à « Se connecter avec Apple » ; aucun bouton n'existe tant que le flux web n'est pas configuré.
 * @param push projet Firebase des notifications distantes ; incomplet : aucune notification distante, aucun réglage affiché.
 */
data class OnlineConfig(
    val apiBaseUrl: String,
    val userAgent: String,
    val googleClientId: String = "",
    val appleEnabled: Boolean = false,
    val push: PushConfig = PushConfig(),
)

/**
 * Projet Firebase (Cloud Messaging) de l'application : les quatre valeurs publiques que porterait un
 * `google-services.json`. Si l'une manque, Firebase n'est pas initialisé.
 */
data class PushConfig(
    val projectId: String = "",
    val appId: String = "",
    val apiKey: String = "",
    val senderId: String = "",
) {
    val isComplete: Boolean get() = listOf(projectId, appId, apiKey, senderId).all { it.isNotBlank() }
}

/** Liens d'invitation à une partie amicale, identiques à ceux de l'application iOS : `chessarena://invite/CODE`. */
object InviteLinks {
    const val scheme = "chessarena"

    fun url(code: String): String = "$scheme://invite/$code"

    /**
     * Code contenu dans un lien `chessarena://invite/CODE`, ou dans une adresse `https://<serveur>/…/invite/CODE`
     * quand `serverHost` est l'hôte du serveur configuré. `null` pour toute autre adresse.
     */
    fun code(link: String, serverHost: String? = null): String? {
        val uri = runCatching { URI(link.trim()) }.getOrNull() ?: return null
        val segments = (uri.path ?: "").split('/').filter { it.isNotEmpty() }
        val raw = when {
            uri.scheme.equals(scheme, ignoreCase = true) && uri.host.equals("invite", ignoreCase = true) ->
                segments.singleOrNull()
            uri.scheme.equals("https", ignoreCase = true) && serverHost != null && uri.host.equals(serverHost, ignoreCase = true) ->
                segments.takeLast(2).takeIf { it.size == 2 && it[0] == "invite" }?.get(1)
            else -> null
        } ?: return null
        val code = raw.uppercase()
        return code.takeIf { isValidCode(it) }
    }

    /** Un code fait de 4 à 8 lettres ou chiffres. */
    fun isValidCode(code: String): Boolean = code.length in 4..8 && code.all { it.isLetterOrDigit() }
}
