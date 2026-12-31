package fr.matthieu_lebihan.echecs.online.push

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import fr.matthieu_lebihan.echecs.online.OnlineServices
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.PushService
import org.unifiedpush.android.connector.UnifiedPush
import org.unifiedpush.android.connector.data.PushEndpoint
import org.unifiedpush.android.connector.data.PushMessage as ReceivedMessage

/**
 * Abonnement Web Push par UnifiedPush et son distributeur embarqué : les messages arrivent par les services
 * Google Play du téléphone, sans projet Firebase ni bibliothèque de Google dans l'application.
 */
internal class UnifiedPushPlatform private constructor(private val context: Context) : PushPlatform {
    private var current: Pair<String, PushSubscription>? = null

    @Volatile private var pending: CompletableDeferred<PushSubscription?>? = null

    override fun notificationsAllowed(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    override suspend fun subscribe(serverKey: String): PushSubscription? {
        current?.let { (key, subscription) -> if (key == serverKey) return subscription }
        val answer = CompletableDeferred<PushSubscription?>()
        pending = answer
        val subscription = runCatching {
            // Le distributeur embarqué est toujours choisi : le serveur n'accepte que les adresses de Google.
            UnifiedPush.saveDistributor(context, context.packageName)
            UnifiedPush.register(context, vapid = serverKey)
        }.fold({ withTimeoutOrNull(TIMEOUT_MS) { answer.await() } }, { null })
        pending = null
        if (subscription != null) current = serverKey to subscription
        return subscription
    }

    override fun unsubscribe() {
        current = null
        runCatching { if (UnifiedPush.getSavedDistributor(context) != null) UnifiedPush.unregister(context) }
    }

    /** Réponse à une demande en cours. Faux si personne ne l'attend : l'adresse a changé d'elle-même. */
    fun answer(subscription: PushSubscription?): Boolean = pending?.complete(subscription) ?: false

    /** L'abonnement n'est plus valable : il sera redemandé au prochain accord avec le serveur. */
    fun forget() {
        current = null
    }

    companion object {
        private const val TIMEOUT_MS = 15_000L

        /** `null` sur un téléphone sans services Google Play : rien ne pourrait y être reçu. */
        fun start(context: Context): UnifiedPushPlatform? =
            UnifiedPushPlatform(context).takeIf {
                runCatching { context.packageName in UnifiedPush.getDistributors(context) }.getOrDefault(false)
            }
    }
}

/**
 * Reçoit les abonnements et les messages déchiffrés. Le serveur n'envoie que des données : la notification
 * est construite par l'application, ce qui permet de la taire quand l'écran concerné est déjà ouvert.
 */
class PushReceiverService : PushService() {
    private val services get() = OnlineServices.get(this)

    override fun onNewEndpoint(endpoint: PushEndpoint, instance: String) {
        val keys = endpoint.pubKeySet
        val subscription = keys?.let { PushSubscription(endpoint.url, it.pubKey, it.auth) }
        if (services.pushPlatform?.answer(subscription) != true && subscription != null) services.push.onNewSubscription(subscription)
    }

    override fun onMessage(message: ReceivedMessage, instance: String) {
        if (message.decrypted) services.receivePush(PushData.decode(message.content.decodeToString()))
    }

    override fun onRegistrationFailed(reason: FailedReason, instance: String) {
        services.pushPlatform?.answer(null)
    }

    override fun onUnregistered(instance: String) {
        services.pushPlatform?.forget()
    }
}

/** Contenu d'un message : un objet JSON dont toutes les valeurs sont des chaînes. */
internal object PushData {
    /** Vide si le contenu est illisible : rien n'est alors affiché. */
    fun decode(text: String): Map<String, String> = runCatching {
        Json.parseToJsonElement(text).jsonObject.mapNotNull { (name, value) -> value.jsonPrimitive.contentOrNull?.let { name to it } }.toMap()
    }.getOrDefault(emptyMap())
}
