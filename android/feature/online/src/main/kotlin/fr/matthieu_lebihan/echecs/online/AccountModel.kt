package fr.matthieu_lebihan.echecs.online

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import fr.matthieu_lebihan.echecs.network.ApiClient
import fr.matthieu_lebihan.echecs.network.AuthResponse
import fr.matthieu_lebihan.echecs.network.JsonBody
import fr.matthieu_lebihan.echecs.network.OnlineApi
import fr.matthieu_lebihan.echecs.network.RatingHistory
import fr.matthieu_lebihan.echecs.network.RemoteUser
import kotlinx.serialization.Serializable

/** Ce que « Se connecter avec Apple » rend à une application, prêt à être envoyé au serveur. */
data class AppleIdentity(val idToken: String, val nonce: String, val name: String, val authorizationCode: String?)

@Serializable
private data class AppleSignInRequest(val idToken: String, val nonce: String, val name: String, val authorizationCode: String?)

/** `POST /auth/apple` : requête absente de `:network`, ajoutée ici par extension. */
suspend fun OnlineApi.apple(identity: AppleIdentity): AuthResponse = client.send(
    "POST", "/auth/apple",
    body = JsonBody.of(AppleSignInRequest(identity.idToken, identity.nonce, identity.name, identity.authorizationCode)),
    token = null,
)

/** Compte en ligne du joueur : session, profil, classements, et appels authentifiés à l'API. */
class AccountModel(
    client: ApiClient,
    private val tokens: TokenStore,
    googleClientId: String = "",
    private val google: GoogleSignIn = GoogleSignIn(),
) {
    var user: RemoteUser? by mutableStateOf(null)
        private set
    private var token: String? by mutableStateOf(tokens.load())

    /** Partie en ligne en cours côté serveur (reprise après fermeture de l'application ou coupure). */
    var activeGameId: String? by mutableStateOf(null)
        private set

    /** Le serveur sait-il envoyer des e-mails ? Inconnu tant qu'il n'a pas répondu : les fonctions concernées restent masquées. */
    var emailAvailable: Boolean by mutableStateOf(false)
        private set
    private var googleEnabledByServer: Boolean by mutableStateOf(false)

    /** Le serveur sait-il envoyer des notifications distantes à Android (`/health`) ? Faux tant qu'il n'a pas répondu. */
    val pushAvailable: Boolean get() = pushServerKey != null

    /** Clé publique du serveur, à présenter pour s'abonner à ses notifications ; `null` s'il ne sait pas en envoyer. */
    var pushServerKey: String? by mutableStateOf(null)
        private set

    /** Appelé avant `POST /auth/logout`, session encore ouverte (retrait de l'appareil des notifications distantes). */
    var beforeSignOut: (suspend () -> Unit)? = null

    /** Le serveur sait-il garder la progression du joueur ? Faux tant qu'il n'a pas répondu. */
    var progressAvailable: Boolean by mutableStateOf(false)
        private set

    /** Le serveur sait-il fermer les autres sessions du compte ? Faux tant qu'il n'a pas répondu. */
    var sessionsAvailable: Boolean by mutableStateOf(false)
        private set

    /** Appelé après la suppression définitive du compte. */
    var afterDeletion: () -> Unit = {}

    private val googleClientId: String? = GoogleSignInConfig.validClientId(googleClientId)

    /** Appels authentifiés. Une session refusée par le serveur (401) déconnecte localement. */
    val api = OnlineApi(client, { token }, { clearSession() })

    val isConfigured: Boolean get() = api.client.isConfigured
    val isSignedIn: Boolean get() = token != null

    /** Le bouton Google n'existe que si l'application a son identifiant client et que le serveur l'accepte. */
    val googleAvailable: Boolean get() = googleEnabledByServer && googleClientId != null

    /** Schéma de l'adresse de retour de Google, à déclarer par l'application hôte ; `null` sans identifiant client. */
    val googleRedirectScheme: String? get() = googleClientId?.let { GoogleSignInConfig.redirectScheme(it) }

    /** Recharge le profil et la partie en cours. Silencieux hors connexion. */
    suspend fun refresh() {
        if (!isSignedIn) return
        attempt { api.me() }?.let { me ->
            user = me.user
            activeGameId = me.activeGameId
        }
    }

    /** Demande au serveur ce qu'il sait faire. Silencieux hors connexion. */
    suspend fun refreshCapabilities() {
        attempt { api.health() }?.let { health ->
            emailAvailable = health.email ?: false
            googleEnabledByServer = health.google ?: false
            progressAvailable = health.progress ?: false
            sessionsAvailable = health.sessions ?: false
            pushServerKey = health.push?.takeIf { it.android }?.webPushKey?.takeIf { it.isNotEmpty() }
        }
    }

    /** Mot de passe oublié : le serveur répond de la même façon que l'adresse soit connue ou non. */
    suspend fun requestPasswordReset(email: String) {
        api.forgotPassword(email)
    }

    /** Choisit un nouveau mot de passe avec le code reçu par e-mail, puis ouvre la session. */
    suspend fun resetPassword(email: String, code: String, password: String) {
        adopt(api.resetPassword(email, code, password))
        refresh()
    }

    suspend fun sendVerificationCode() {
        api.sendVerificationCode()
    }

    suspend fun verifyEmail(code: String) {
        user = api.verifyEmail(code).user
    }

    suspend fun ratingHistory(category: String): RatingHistory = api.ratingHistory(category)

    suspend fun signIn(email: String, password: String) {
        adopt(api.login(email, password))
        refresh()
    }

    suspend fun signUp(email: String, username: String, password: String, avatar: String) {
        adopt(api.register(email, username, password))
        attempt { updateProfile(avatar = avatar) }
    }

    /**
     * Connexion ou création de compte avec Google. `openBrowser` ouvre l'adresse d'autorisation
     * (onglet personnalisé). Lève [GoogleSignInError] ; `cancelled` si la page a été fermée.
     */
    suspend fun signInWithGoogle(avatar: String, openBrowser: (String) -> Unit) {
        val clientId = googleClientId ?: throw GoogleSignInError(cancelled = false)
        val identity = google.signIn(clientId, openBrowser)
        adoptExternal(api.google(identity.idToken, identity.nonce), avatar)
    }

    /** Connexion ou création de compte avec une identité rendue par « Se connecter avec Apple ». */
    suspend fun signInWithApple(identity: AppleIdentity, avatar: String) {
        adoptExternal(api.apple(identity), avatar)
    }

    /** Une connexion avec Google attend-elle encore le retour de la page ? */
    val isWaitingForGoogle: Boolean get() = google.isWaitingForRedirect

    /** Retour de la page de Google, transmis par l'activité hôte. */
    fun completeGoogleSignIn(callbackAddress: String): Boolean = google.complete(callbackAddress)

    /** La page de Google a été fermée sans aboutir. */
    fun cancelGoogleSignIn() = google.cancel()

    suspend fun signOut() {
        attempt { beforeSignOut?.invoke() }
        attempt { api.logout() }
        clearSession()
    }

    /** Ferme toutes les autres sessions du compte ; celle de cet appareil reste ouverte. */
    suspend fun signOutOtherDevices() {
        api.logoutOthers()
    }

    suspend fun updateProfile(username: String? = null, avatar: String? = null) {
        user = api.updateProfile(username, avatar).user
    }

    /** Suppression définitive du compte. Le mot de passe est ignoré par le serveur pour un compte qui n'en a pas. */
    suspend fun deleteAccount(password: String) {
        api.deleteAccount(password)
        clearSession()
        afterDeletion()
    }

    fun noteActiveGame(id: String?) {
        activeGameId = id
    }

    private suspend fun adoptExternal(response: AuthResponse, avatar: String) {
        adopt(response)
        if (response.created == true) attempt { updateProfile(avatar = avatar) }
        refresh()
    }

    private fun adopt(response: AuthResponse) {
        tokens.save(response.token)
        token = response.token
        user = response.user
    }

    private fun clearSession() {
        tokens.delete()
        token = null
        user = null
        activeGameId = null
    }
}
