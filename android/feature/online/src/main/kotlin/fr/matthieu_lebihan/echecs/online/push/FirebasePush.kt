package fr.matthieu_lebihan.echecs.online.push

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import fr.matthieu_lebihan.echecs.online.OnlineServices
import fr.matthieu_lebihan.echecs.online.PushConfig
import fr.matthieu_lebihan.echecs.online.R
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Firebase Cloud Messaging, initialisé à la main à partir de la configuration de compilation : le projet
 * n'utilise ni `google-services.json` ni le plugin Gradle de Google, pour se compiler sans projet Firebase.
 */
internal class FirebasePushPlatform private constructor(private val context: Context) : PushPlatform {
    override fun notificationsAllowed(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    override suspend fun token(): String? = suspendCancellableCoroutine { continuation ->
        val task = runCatching { FirebaseMessaging.getInstance().token }.getOrNull()
        if (task == null) {
            continuation.resume(null)
        } else {
            task.addOnCompleteListener { done ->
                if (continuation.isActive) continuation.resume(if (done.isSuccessful) done.result else null)
            }
        }
    }

    override fun setAutoInit(enabled: Boolean) {
        runCatching {
            val messaging = FirebaseMessaging.getInstance()
            if (messaging.isAutoInitEnabled != enabled) messaging.isAutoInitEnabled = enabled
        }
    }

    companion object {
        /** `null` si la configuration est incomplète (Firebase n'est alors pas initialisé) ou si l'initialisation échoue. */
        fun start(context: Context, config: PushConfig): FirebasePushPlatform? {
            if (!config.isComplete) return null
            return runCatching {
                if (FirebaseApp.getApps(context).isEmpty()) {
                    FirebaseApp.initializeApp(
                        context,
                        FirebaseOptions.Builder()
                            .setProjectId(config.projectId)
                            .setApplicationId(config.appId)
                            .setApiKey(config.apiKey)
                            .setGcmSenderId(config.senderId)
                            .build(),
                    )
                }
                FirebasePushPlatform(context)
            }.getOrNull()
        }
    }
}

/**
 * Reçoit les messages FCM. Le serveur n'envoie que des données (`message.data`) : la notification est
 * construite ici, ce qui permet de la taire quand l'écran concerné est déjà ouvert.
 */
class PushMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        OnlineServices.get(this).push.onNewToken(token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        OnlineServices.get(this).receivePush(message.data)
    }
}

/** Affiche les notifications distantes : un canal par famille, un appui ouvre l'écran concerné. */
internal class PushNotifier(private val context: Context) {
    // L'autorisation est vérifiée juste avant (`areNotificationsEnabled`).
    @SuppressLint("MissingPermission")
    fun show(message: PushMessage, text: PushText) {
        val notifications = NotificationManagerCompat.from(context)
        if (!notifications.areNotificationsEnabled()) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val family = message.kind.family
        manager.createNotificationChannel(NotificationChannel(channelId(family), context.getString(channelName(family)), importance(family)))

        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.putExtra(EXTRA_DESTINATION, message.destination.encoded)
        val notification = NotificationCompat.Builder(context, channelId(family))
            .setSmallIcon(R.drawable.online_ic_notification)
            .setContentTitle(text.title)
            .setContentText(text.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text.body))
            .setCategory(if (family == PushFamily.message) NotificationCompat.CATEGORY_MESSAGE else NotificationCompat.CATEGORY_SOCIAL)
            .setPriority(if (family == PushFamily.friend) NotificationCompat.PRIORITY_DEFAULT else NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .apply {
                if (launch != null) {
                    // Le code de requête distingue les intentions : les extras ne comptent pas dans leur comparaison.
                    setContentIntent(
                        PendingIntent.getActivity(
                            context, message.tag.hashCode(), launch,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                        ),
                    )
                }
            }
            .build()
        notifications.notify(message.tag, NOTIFICATION_ID, notification)
    }

    private fun channelId(family: PushFamily): String = "online_${family.rawValue}"

    private fun channelName(family: PushFamily): Int = when (family) {
        PushFamily.message -> R.string.online_push_family_message
        PushFamily.friend -> R.string.online_push_family_friend
        PushFamily.challenge -> R.string.online_push_family_challenge
        PushFamily.yourTurn -> R.string.online_push_family_your_turn
    }

    private fun importance(family: PushFamily): Int =
        if (family == PushFamily.friend) NotificationManager.IMPORTANCE_DEFAULT else NotificationManager.IMPORTANCE_HIGH

    companion object {
        /** Extra de l'intention de lancement : destination encodée ([PushDestination.encoded]). */
        const val EXTRA_DESTINATION = "fr.matthieu_lebihan.echecs.online.PUSH_DESTINATION"
        private const val NOTIFICATION_ID = 4208

        /** Destination portée par l'intention d'une notification touchée ; l'extra est retiré pour ne servir qu'une fois. */
        fun consumeDestination(intent: Intent): PushDestination? {
            val encoded = intent.getStringExtra(EXTRA_DESTINATION) ?: return null
            intent.removeExtra(EXTRA_DESTINATION)
            // Application rouverte depuis les applications récentes : l'ancienne intention ne doit pas rejouer.
            if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
            return PushDestination.decode(encoded)
        }
    }
}
