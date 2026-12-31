package fr.matthieu_lebihan.echecs.online

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import fr.matthieu_lebihan.echecs.common.AppBanner
import fr.matthieu_lebihan.echecs.common.BannerCenter
import fr.matthieu_lebihan.echecs.common.data.CommonServices
import fr.matthieu_lebihan.echecs.common.data.PreferencesKeyValueStore
import fr.matthieu_lebihan.echecs.common.data.ProgressVault
import fr.matthieu_lebihan.echecs.common.data.SoundEffect
import fr.matthieu_lebihan.echecs.core.TimeControl
import fr.matthieu_lebihan.echecs.network.ApiClient
import fr.matthieu_lebihan.echecs.network.SocialUser
import fr.matthieu_lebihan.echecs.online.push.PushDestination
import fr.matthieu_lebihan.echecs.online.push.PushMessage
import fr.matthieu_lebihan.echecs.online.push.PushModel
import fr.matthieu_lebihan.echecs.online.push.PushNotifier
import fr.matthieu_lebihan.echecs.online.push.PushTexts
import fr.matthieu_lebihan.echecs.online.push.UnifiedPushPlatform
import fr.matthieu_lebihan.echecs.online.push.VisibleScreen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope

/** Routes publiques du jeu en ligne, déclarées par [onlineDestinations]. */
object OnlineRoutes {
    /** Connexion ou création de compte. */
    const val account = "online/account"
    const val friends = "online/friends"
    const val tournaments = "online/tournaments"
    const val correspondence = "online/correspondence"

    fun game(id: String): String = "online/game/${Uri.encode(id)}"
    fun conversation(userId: String): String = "online/conversation/${Uri.encode(userId)}"
    fun tournament(id: String): String = "online/tournament/${Uri.encode(id)}"

    internal const val gamePattern = "online/game/{id}"
    internal const val conversationPattern = "online/conversation/{id}"
    internal const val tournamentPattern = "online/tournament/{id}"
}

/**
 * Services du jeu en ligne : compte, boîte de réception, partie en ligne affichée. Un seul exemplaire par
 * processus. L'application appelle [configure] au démarrage, avant le premier [get] ; sans configuration,
 * le jeu en ligne s'annonce « non configuré » au lieu d'échouer.
 */
class OnlineServices private constructor(context: Context, val config: OnlineConfig, vault: ProgressVault?) {
    private val common = CommonServices.get(context)
    internal val texts: Texts = ResourceTexts(context)
    internal val scope: CoroutineScope = MainScope()

    val account = AccountModel(
        client = ApiClient(config.apiBaseUrl, config.userAgent),
        tokens = KeystoreTokenStore(context),
        googleClientId = config.googleClientId,
    )
    val social = SocialModel(account, texts, onBanner = BannerCenter::show)

    /** Partie en ligne affichée (une seule à la fois). Fermer l'écran ne quitte pas la partie côté serveur. */
    var gameSession: OnlineGameSession? by mutableStateOf(null)
        private set

    /** Code d'un lien d'invitation ouvert, en attente d'être présenté par la section « En ligne ». */
    var pendingInviteCode: String? by mutableStateOf(null)
        internal set

    /** Code de lien d'invitation pour lequel l'écran de connexion a déjà été proposé. */
    internal var invitePromptedFor: String? = null

    private val preferences = PreferencesKeyValueStore(context, "online")

    /** Notifications distantes : réglages et enregistrement de l'appareil. Inactives sans services Google Play. */
    internal val pushPlatform = UnifiedPushPlatform.start(context)
    val push = PushModel(account, preferences, pushPlatform, scope)
    private val notifier = PushNotifier(context)

    /** Progression commune aux appareils du compte ; `null` si l'application n'en fournit pas. */
    val progress: ProgressSync? = vault?.let { ProgressSync(account, it, common.dataDirectory, scope) }

    /** Partie en ligne à l'écran, application au premier plan : ses « à toi de jouer » ne font pas de notification. */
    @Volatile internal var visibleGameId: String? = null

    /** L'application est au premier plan (tenu par `OnlineHost`) : elle signale elle-même messages, demandes d'ami et défis. */
    @Volatile internal var isForeground: Boolean = false

    /** L'application n'est plus visible du tout ; une fenêtre ou un volet par-dessus ne compte pas. */
    private var isInBackground = false

    /** Écran demandé par un appui sur une notification, en attente d'être ouvert par `OnlineHost`. */
    var pendingPushDestination: PushDestination? by mutableStateOf(null)
        internal set

    init {
        account.beforeSignOut = {
            // Dernier envoi tant que la session est ouverte, pour que rien ne manque au compte.
            progress?.synchronize()
            push.unregisterBeforeSignOut()
        }
        account.afterDeletion = { progress?.detach() }
    }

    /** Propose une partie par correspondance ; l'ami répond quand il veut, l'écran n'attend pas. */
    internal suspend fun proposeCorrespondence(friend: SocialUser, daysPerMove: Int) {
        account.api.proposeCorrespondence(friend.id, daysPerMove)
        BannerCenter.show(
            AppBanner(
                symbol = "hourglass",
                title = texts.get(R.string.online_correspondence_sent_title, friend.username),
                text = texts.get(R.string.online_correspondence_sent_text),
                route = OnlineRoutes.correspondence,
            ),
        )
    }

    /** Dernière cadence cherchée en partie classée (3+2 par défaut). */
    internal var lastSeekControl: TimeControl
        get() {
            val initial = preferences.read(KEY_SEEK_INITIAL)?.toIntOrNull() ?: 180
            val increment = preferences.read(KEY_SEEK_INCREMENT)?.toIntOrNull() ?: 2
            return timeControl(initial * 1000, increment * 1000)
        }
        set(value) {
            preferences.write(KEY_SEEK_INITIAL, "${value.initialSeconds}")
            preferences.write(KEY_SEEK_INCREMENT, "${value.incrementSeconds}")
        }

    /** Parties remplacées par une revanche ou une ronde suivante : ancienne → nouvelle. */
    private val successors = HashMap<String, String>()

    private val sessionServices = OnlineGameSession.Services(
        store = common.gameStore,
        feedback = object : GameFeedback {
            override fun play(effect: SoundEffect) = common.feedback.play(effect)
            override fun selection() = common.feedback.selection()
        },
        texts = texts,
        premovesEnabled = { common.settings.premovesEnabled },
    )

    /**
     * Ouvre (ou retrouve) la session de la partie `id`. Si cette partie a été suivie d'une revanche déjà
     * ouverte, c'est la revanche qui est rendue.
     */
    internal fun openGame(id: String): OnlineGameSession {
        val target = resolve(id)
        gameSession?.let { if (it.id == target) return it }
        gameSession?.close()
        return OnlineGameSession(target, account, sessionServices, scope) { next -> replaceGame(target, next) }
            .also {
                gameSession = it
                if (isInBackground) it.pause()
            }
    }

    /** L'application n'est plus visible : la partie ouverte cesse d'interroger le serveur. */
    internal fun enterBackground() {
        isInBackground = true
        gameSession?.pause()
    }

    /** L'application redevient visible : la partie ouverte relit aussitôt l'état du serveur. */
    internal fun leaveBackground() {
        isInBackground = false
        gameSession?.resume()
    }

    /** Remplace la partie affichée par la suivante (revanche acceptée, ronde suivante d'un tournoi). */
    internal fun replaceGame(current: String, next: String) {
        if (current == next || gameSession?.id != current) return
        successors[current] = next
        openGame(next)
    }

    /**
     * Arrête la synchronisation de la partie ouverte par la route `routeId` (ou de celle qui l'a remplacée) ;
     * elle continue côté serveur. Sans effet si une autre partie est affichée.
     */
    internal fun closeGame(routeId: String) {
        val session = gameSession ?: return
        if (session.id != resolve(routeId)) return
        session.close()
        gameSession = null
    }

    private fun resolve(id: String): String {
        var target = id
        while (true) target = successors[target] ?: break
        return target
    }

    /**
     * Retour OAuth (connexion avec Google) : à appeler par l'activité hôte avec l'adresse reçue.
     * Vrai si l'adresse appartient à ce module, qu'une connexion l'attende encore ou non.
     */
    fun handleRedirect(uri: Uri): Boolean {
        val scheme = account.googleRedirectScheme ?: return false
        if (!uri.scheme.equals(scheme, ignoreCase = true)) return false
        account.completeGoogleSignIn(uri.toString())
        return true
    }

    /**
     * Intention reçue par l'activité hôte : si elle vient d'une notification distante touchée, mémorise
     * l'écran à ouvrir. Faux pour toute autre intention.
     */
    fun handleNotificationIntent(intent: Intent): Boolean {
        pendingPushDestination = PushNotifier.consumeDestination(intent) ?: return false
        return true
    }

    /** Message distant reçu (données seules) : affiche la notification, sauf réglage coupé ou signal déjà donné par l'application au premier plan. */
    internal fun receivePush(data: Map<String, String>) {
        val message = PushMessage.parse(data) ?: return
        if (!push.accepts(message, VisibleScreen(isForeground, visibleGameId, onlineGameOpen = gameSession != null))) return
        val text = message.text(PushTexts.resolver(texts)) ?: return
        notifier.show(message, text)
    }

    /**
     * Lien d'invitation (`chessarena://invite/CODE`) : mémorise le code, que la section « En ligne »
     * présente aussitôt, après connexion si nécessaire. Faux si l'adresse n'est pas un lien d'invitation.
     */
    fun handleInviteLink(uri: Uri): Boolean {
        val code = InviteLinks.code(uri.toString(), Uri.parse(config.apiBaseUrl).host) ?: return false
        pendingInviteCode = code
        return true
    }

    companion object {
        private const val KEY_SEEK_INITIAL = "online.seek.initial"
        private const val KEY_SEEK_INCREMENT = "online.seek.increment"

        @Volatile private var configuration: OnlineConfig? = null
        @Volatile private var progressSource: () -> ProgressVault? = { null }
        @Volatile private var instance: OnlineServices? = null

        /** Fixe la configuration. Sans effet une fois les services créés par [get]. */
        fun configure(context: Context, config: OnlineConfig, progress: () -> ProgressVault? = { null }) {
            configuration = config
            progressSource = progress
        }

        fun get(context: Context): OnlineServices = instance ?: synchronized(this) {
            instance ?: OnlineServices(
                context.applicationContext,
                configuration ?: OnlineConfig(apiBaseUrl = "", userAgent = "CavalierEmeraude-Android"),
                progressSource(),
            ).also { instance = it }
        }
    }
}
