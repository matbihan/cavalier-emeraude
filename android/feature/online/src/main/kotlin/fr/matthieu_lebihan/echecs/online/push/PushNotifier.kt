package fr.matthieu_lebihan.echecs.online.push

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import fr.matthieu_lebihan.echecs.online.R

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
