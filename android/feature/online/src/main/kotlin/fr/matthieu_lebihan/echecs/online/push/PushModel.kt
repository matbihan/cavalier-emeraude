package fr.matthieu_lebihan.echecs.online.push

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import fr.matthieu_lebihan.echecs.common.data.KeyValueStore
import fr.matthieu_lebihan.echecs.online.AccountModel
import fr.matthieu_lebihan.echecs.online.attempt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Abonnement Web Push de l'appareil : adresse où le serveur envoie, et clés qui chiffrent pour ce seul appareil. */
data class PushSubscription(val endpoint: String, val publicKey: String, val authSecret: String)

/** Ce que les notifications distantes demandent au système et à UnifiedPush ; remplacé par un faux dans les tests. */
interface PushPlatform {
    /** Les notifications de l'application sont autorisées par le système. */
    fun notificationsAllowed(): Boolean

    /** Abonne l'appareil aux envois signés par la clé publique du serveur ; `null` si l'abonnement n'a pas abouti. */
    suspend fun subscribe(serverKey: String): PushSubscription?

    /** Met fin à l'abonnement ; sans effet s'il n'y en a pas. */
    fun unsubscribe()
}

/**
 * Notifications distantes du compte en ligne : réglages du joueur (gardés sur l'appareil) et enregistrement
 * de l'appareil auprès du serveur (`PUT` / `DELETE /me/devices`).
 *
 * `platform` est `null` sur un téléphone sans services Google Play : rien n'est proposé, demandé ni envoyé.
 */
class PushModel(
    private val account: AccountModel,
    private val store: KeyValueStore,
    private val platform: PushPlatform?,
    private val scope: CoroutineScope,
) {
    /** L'application a de quoi recevoir des notifications distantes (services Google Play présents). */
    val isConfigured: Boolean get() = platform != null

    /** Le réglage n'est proposé qu'à un joueur connecté, quand l'application et le serveur savent tous deux faire. */
    val isOffered: Boolean get() = platform != null && account.isSignedIn && account.pushAvailable

    /** Interrupteur général, coupé tant que le joueur ne l'a pas activé lui-même. */
    var isEnabled: Boolean by mutableStateOf(store.read(KEY_ENABLED) == "true")
        private set

    /** Familles activées (toutes par défaut). */
    var families: Set<PushFamily> by mutableStateOf(readFamilies())
        private set

    /** Activé par le joueur, mais les notifications sont refusées dans les réglages du système. */
    var isDenied: Boolean by mutableStateOf(false)
        private set

    /** Adresse du dernier abonnement enregistré auprès du serveur pour le compte ouvert. */
    private var registeredEndpoint: String?
        get() = store.read(KEY_ENDPOINT)
        set(value) = store.write(KEY_ENDPOINT, value)

    private val mutex = Mutex()

    /** Active ou coupe tout. L'autorisation du système doit avoir été demandée avant l'activation. */
    suspend fun changeEnabled(enabled: Boolean) {
        val refused = enabled && platform?.notificationsAllowed() != true
        isEnabled = enabled && !refused
        store.write(KEY_ENABLED, isEnabled.toString())
        sync()
        // Après `sync`, qui ne connaît plus la demande une fois l'interrupteur resté coupé.
        if (refused && platform != null) isDenied = true
    }

    suspend fun changeFamily(family: PushFamily, enabled: Boolean) {
        families = if (enabled) families + family else families - family
        store.write(KEY_FAMILIES, families.joinToString(",") { it.rawValue })
        sync()
    }

    /**
     * Met le serveur d'accord avec les réglages : enregistre l'appareil avec ses familles, ou le retire quand
     * tout est coupé (ou que le système refuse les notifications). À appeler au lancement connecté, après
     * une connexion, à chaque nouvel abonnement et à chaque changement de réglage. Silencieux hors connexion.
     */
    suspend fun sync(fresh: PushSubscription? = null) {
        val platform = platform ?: return
        mutex.withLock {
            if (!account.isSignedIn) {
                // Session fermée (ou refusée par le serveur) : plus rien à retirer avec ce compte.
                registeredEndpoint = null
                platform.unsubscribe()
                return
            }
            val allowed = platform.notificationsAllowed()
            isDenied = isEnabled && !allowed
            val wanted = isEnabled && allowed && families.isNotEmpty()
            if (!wanted) {
                unregister()
                platform.unsubscribe()
                return
            }
            val serverKey = account.pushServerKey ?: return
            val subscription = fresh ?: platform.subscribe(serverKey) ?: return
            val enabledFamilies = PushFamily.entries.filter { it in families }.map { it.rawValue }
            if (attempt { account.api.registerDevice(subscription.endpoint, subscription.publicKey, subscription.authSecret, enabledFamilies) } != null) {
                registeredEndpoint = subscription.endpoint
            }
        }
    }

    /** Avant la déconnexion, session encore ouverte : le serveur oublie cet appareil. */
    suspend fun unregisterBeforeSignOut() {
        val platform = platform ?: return
        mutex.withLock {
            unregister()
            registeredEndpoint = null
            platform.unsubscribe()
        }
    }

    /** L'adresse de l'abonnement a changé d'elle-même. */
    fun onNewSubscription(subscription: PushSubscription) {
        scope.launch { sync(subscription) }
    }

    /** Faut-il afficher ce message ? Non si tout est coupé, si sa famille l'est, ou si l'application le signale déjà elle-même. */
    fun accepts(message: PushMessage, screen: VisibleScreen): Boolean =
        platform != null && account.isSignedIn && isEnabled && message.kind.family in families && !message.isSilencedBy(screen)

    private suspend fun unregister() {
        val endpoint = registeredEndpoint ?: return
        if (attempt { account.api.unregisterDevice(endpoint) } != null) registeredEndpoint = null
    }

    private fun readFamilies(): Set<PushFamily> {
        val stored = store.read(KEY_FAMILIES) ?: return PushFamily.entries.toSet()
        val names = stored.split(',')
        return PushFamily.entries.filter { it.rawValue in names }.toSet()
    }

    private companion object {
        const val KEY_ENABLED = "online.push.enabled"
        const val KEY_FAMILIES = "online.push.families"
        const val KEY_ENDPOINT = "online.push.registeredEndpoint"
    }
}
