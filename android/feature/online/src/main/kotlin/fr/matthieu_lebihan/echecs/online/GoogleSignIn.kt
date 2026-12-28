package fr.matthieu_lebihan.echecs.online

import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Identifiant client OAuth Google de l'application. Ce n'est pas un secret : une application installée
 * n'en a pas, l'échange du code est protégé par PKCE.
 */
object GoogleSignInConfig {
    private const val SUFFIX = ".apps.googleusercontent.com"

    /** L'identifiant nettoyé s'il a la forme attendue, sinon `null` (bouton Google absent). */
    fun validClientId(raw: String): String? {
        val value = raw.trim()
        val name = value.removeSuffix(SUFFIX)
        val valid = value.endsWith(SUFFIX) && name.isNotEmpty() &&
            name.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' }
        return value.takeIf { valid }
    }

    /** Schéma de retour propre au client : l'identifiant écrit à l'envers. */
    fun redirectScheme(clientId: String): String = "com.googleusercontent.apps." + clientId.removeSuffix(SUFFIX)
}

/** Jeton d'identité rendu par Google, et le nonce qui l'accompagne pour le serveur. */
data class GoogleIdentity(val idToken: String, val nonce: String)

/** Échec de la connexion avec Google. `cancelled` : la personne a fermé la page, rien à afficher. */
class GoogleSignInError(val cancelled: Boolean) : Exception(if (cancelled) "cancelled" else "failed")

/** Demande d'autorisation OAuth 2.0 avec PKCE : valeurs aléatoires, adresse à ouvrir et lecture du retour. */
data class GoogleAuthorizationRequest(
    val clientId: String,
    val verifier: String = random(),
    val state: String = random(),
    val nonce: String = random(),
) {
    val redirectUri: String get() = GoogleSignInConfig.redirectScheme(clientId) + ":/oauth2redirect"

    val challenge: String
        get() = base64Url(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

    val authorizationUrl: String
        get() = "https://accounts.google.com/o/oauth2/v2/auth?" + form(
            "client_id" to clientId,
            "redirect_uri" to redirectUri,
            "response_type" to "code",
            "scope" to "openid email profile",
            "code_challenge" to challenge,
            "code_challenge_method" to "S256",
            "state" to state,
            "nonce" to nonce,
        )

    /** Code d'autorisation contenu dans l'adresse de retour, si elle répond bien à cette demande. */
    fun code(callback: String): String? {
        val items = queryItems(callback)
        if (items["state"] != state) return null
        return items["code"]?.takeIf { it.isNotEmpty() }
    }

    /** Vrai si Google signale que la personne a refusé l'accès. */
    fun isDenied(callback: String): Boolean = queryItems(callback)["error"] == "access_denied"

    /** Corps de l'échange du code contre le jeton d'identité. */
    fun tokenRequestBody(code: String): String = form(
        "grant_type" to "authorization_code",
        "code" to code,
        "client_id" to clientId,
        "redirect_uri" to redirectUri,
        "code_verifier" to verifier,
    )

    companion object {
        fun random(): String = base64Url(ByteArray(32).also { SecureRandom().nextBytes(it) })

        fun base64Url(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

        private fun form(vararg items: Pair<String, String>): String = items.joinToString("&") { (name, value) ->
            name + "=" + URLEncoder.encode(value, "UTF-8").replace("+", "%20")
        }

        private fun queryItems(address: String): Map<String, String> {
            val query = runCatching { URI(address).rawQuery }.getOrNull() ?: return emptyMap()
            return query.split('&').mapNotNull { item ->
                val name = item.substringBefore('=')
                val value = item.substringAfter('=', "")
                runCatching { URLDecoder.decode(name, "UTF-8") to URLDecoder.decode(value, "UTF-8") }.getOrNull()
            }.toMap()
        }
    }
}

/**
 * Connexion avec Google sans bibliothèque tierce : la page de Google s'ouvre dans un onglet personnalisé,
 * Google renvoie vers le schéma inversé du client avec un code, échangé ensuite contre le jeton d'identité.
 *
 * Android ne prévient pas quand l'onglet est fermé : l'écran appelle [cancel] s'il revient au premier plan
 * sans que [complete] ait été appelé.
 */
class GoogleSignIn(private val tokenEndpoint: String = "https://oauth2.googleapis.com/token") {
    private class Pending(val request: GoogleAuthorizationRequest, val callback: CompletableDeferred<String>)

    private var pending: Pending? = null

    /** Vrai tant que la page de Google est ouverte et que le retour n'est pas arrivé. */
    val isWaitingForRedirect: Boolean get() = pending?.callback?.isCompleted == false

    /** Ouvre la page de Google avec `openBrowser` et attend le retour. Lève [GoogleSignInError]. */
    suspend fun signIn(clientId: String, openBrowser: (String) -> Unit): GoogleIdentity {
        pending?.callback?.completeExceptionally(GoogleSignInError(cancelled = true))
        val request = GoogleAuthorizationRequest(clientId)
        val callback = CompletableDeferred<String>()
        pending = Pending(request, callback)
        try {
            try {
                openBrowser(request.authorizationUrl)
            } catch (e: Exception) {
                throw GoogleSignInError(cancelled = false)
            }
            val address = callback.await()
            if (request.isDenied(address)) throw GoogleSignInError(cancelled = true)
            val code = request.code(address) ?: throw GoogleSignInError(cancelled = false)
            return GoogleIdentity(exchange(code, request), request.nonce)
        } finally {
            if (pending?.callback === callback) pending = null
        }
    }

    /** Transmet l'adresse de retour reçue par l'activité. Faux si aucune connexion ne l'attendait. */
    fun complete(callbackAddress: String): Boolean = pending?.callback?.complete(callbackAddress) ?: false

    /** La page a été fermée sans aboutir. */
    fun cancel() {
        pending?.callback?.completeExceptionally(GoogleSignInError(cancelled = true))
    }

    private suspend fun exchange(code: String, request: GoogleAuthorizationRequest): String = withContext(Dispatchers.IO) {
        try {
            val connection = URL(tokenEndpoint).openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "POST"
                connection.connectTimeout = 15_000
                connection.readTimeout = 15_000
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                connection.outputStream.use { it.write(request.tokenRequestBody(code).toByteArray(Charsets.UTF_8)) }
                if (connection.responseCode != 200) throw GoogleSignInError(cancelled = false)
                val text = connection.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
                Json.parseToJsonElement(text).jsonObject["id_token"]?.jsonPrimitive?.content?.takeIf { it.isNotEmpty() }
                    ?: throw GoogleSignInError(cancelled = false)
            } finally {
                connection.disconnect()
            }
        } catch (e: GoogleSignInError) {
            throw e
        } catch (e: Exception) {
            throw GoogleSignInError(cancelled = false)
        }
    }
}
