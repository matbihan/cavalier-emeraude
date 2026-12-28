package fr.matthieu_lebihan.echecs.learn

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import fr.matthieu_lebihan.echecs.common.data.KeyValueStore
import fr.matthieu_lebihan.echecs.common.data.PreferencesKeyValueStore
import java.time.Instant
import java.time.ZoneId

/** Ce que le rappel demande au système ; remplacé par un faux dans les tests. */
interface ReminderPlatform {
    /** Les notifications de l'application sont autorisées. */
    fun notificationsAllowed(): Boolean

    /** Programme (ou remplace) le prochain réveil. */
    fun schedule(atMillis: Long)

    fun cancel()

    /** Affiche la notification de rappel. */
    fun notifyReminder()
}

/**
 * Rappel quotidien des missions, par notification locale. Aucune notification distante n'est envoyée :
 * l'application ne peut prévenir que de ce qu'elle sait sans réseau.
 *
 * Comme sur iOS, un rappel par jour est prévu sur une semaine, celui du jour sautant si les missions sont
 * faites. Android n'ayant pas de file de notifications datées, les heures prévues sont conservées et un seul
 * réveil inexact (`AlarmManager`) est armé à la fois : à chaque déclenchement, [fire] arme le suivant.
 */
class ReminderScheduler(
    private val store: KeyValueStore,
    private val platform: ReminderPlatform,
    private val now: () -> Long = { System.currentTimeMillis() },
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) {
    var isEnabled: Boolean by mutableStateOf(store.read(KEY_ENABLED) == "true")
        private set

    /** Heure du rappel, en minutes depuis minuit. */
    var minutes: Int by mutableStateOf(store.read(KEY_MINUTES)?.toIntOrNull()?.takeIf { it in 0 until 24 * 60 } ?: 19 * 60)
        private set

    /** L'autorisation a été refusée dans les réglages du système. */
    var isDenied: Boolean by mutableStateOf(false)
        private set

    /** Rappels actuellement planifiés (pour l'écran de réglage). */
    var pendingCount: Int by mutableStateOf(0)
        private set

    private var doneToday = false

    init {
        pendingCount = storedTimes().count { it > now() }
    }

    /** Active ou coupe le rappel. L'autorisation du système doit avoir été demandée avant l'activation. */
    fun changeEnabled(enabled: Boolean) {
        if (enabled && !platform.notificationsAllowed()) {
            isDenied = true
            storeEnabled(false)
            reschedule(doneToday)
            return
        }
        if (enabled) isDenied = false
        storeEnabled(enabled)
        reschedule(doneToday)
    }

    fun changeTime(hour: Int, minute: Int) {
        minutes = (hour.coerceIn(0, 23)) * 60 + minute.coerceIn(0, 59)
        store.write(KEY_MINUTES, minutes.toString())
        reschedule(doneToday)
    }

    /** Planifie un rappel par jour sur une semaine ; celui du jour saute si les missions sont faites. */
    fun reschedule(doneToday: Boolean) {
        this.doneToday = doneToday
        platform.cancel()
        var times = emptyList<Long>()
        if (isEnabled) {
            if (platform.notificationsAllowed()) {
                isDenied = false
                times = fireTimes(now(), zone(), minutes, doneToday)
            } else {
                isDenied = true
            }
        }
        storeTimes(times)
        times.firstOrNull()?.let { platform.schedule(it) }
    }

    /** Le réveil a sonné : affiche le rappel dû, puis arme le suivant. */
    fun fire() {
        val current = now()
        val (due, later) = storedTimes().partition { it <= current + FIRE_TOLERANCE_MILLIS }
        if (due.isNotEmpty() && isEnabled && platform.notificationsAllowed()) platform.notifyReminder()
        storeTimes(later)
        later.firstOrNull()?.let { platform.schedule(it) }
    }

    /** Après un redémarrage de l'appareil, les réveils sont perdus : réarme le prochain. */
    fun rearm() {
        val later = storedTimes().filter { it > now() }
        storeTimes(later)
        if (isEnabled) later.firstOrNull()?.let { platform.schedule(it) }
    }

    private fun storeEnabled(enabled: Boolean) {
        isEnabled = enabled
        store.write(KEY_ENABLED, enabled.toString())
    }

    private fun storedTimes(): List<Long> =
        store.read(KEY_TIMES)?.split(',')?.mapNotNull { it.toLongOrNull() }?.sorted() ?: emptyList()

    private fun storeTimes(times: List<Long>) {
        store.write(KEY_TIMES, times.joinToString(","))
        pendingCount = times.size
    }

    companion object {
        private const val KEY_ENABLED = "chessarena.reminder.enabled"
        private const val KEY_MINUTES = "chessarena.reminder.minutes"
        private const val KEY_TIMES = "chessarena.reminder.times"
        const val daysAhead = 7

        /** Un réveil livré un peu avant l'heure prévue compte comme dû. */
        private const val FIRE_TOLERANCE_MILLIS = 60_000L

        /** Instants des rappels à venir : un par jour sur [daysAhead] jours, sans celui du jour s'il est passé ou inutile. */
        fun fireTimes(now: Long, zone: ZoneId, minutes: Int, doneToday: Boolean): List<Long> {
            val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            return (0 until daysAhead).mapNotNull { offset ->
                val fire = today.plusDays(offset.toLong()).atTime(minutes / 60, minutes % 60).atZone(zone).toInstant().toEpochMilli()
                if (fire > now && !(offset == 0 && doneToday)) fire else null
            }
        }

        @Volatile private var instance: ReminderScheduler? = null

        /** Exemplaire unique du processus (écran de réglage et récepteur de réveil). */
        fun get(context: Context): ReminderScheduler =
            instance ?: synchronized(this) {
                instance ?: ReminderScheduler(
                    PreferencesKeyValueStore(context.applicationContext, "learn_reminders"),
                    AndroidReminderPlatform(context.applicationContext),
                ).also { instance = it }
            }
    }
}

/** Réveils inexacts et notification du rappel sur Android. */
internal class AndroidReminderPlatform(private val context: Context) : ReminderPlatform {
    private val alarms: AlarmManager? get() = context.getSystemService(AlarmManager::class.java)

    private fun pendingIntent(): PendingIntent = PendingIntent.getBroadcast(
        context, REQUEST_CODE,
        Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION_FIRE),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    override fun notificationsAllowed(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    override fun schedule(atMillis: Long) {
        alarms?.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pendingIntent())
    }

    override fun cancel() {
        alarms?.cancel(pendingIntent())
    }

    // L'autorisation est vérifiée par l'appelant (`notificationsAllowed`) juste avant.
    @SuppressLint("MissingPermission")
    override fun notifyReminder() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.learn_reminder_channel), NotificationManager.IMPORTANCE_DEFAULT)
        )
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.learn_ic_notification)
            .setContentTitle(context.getString(R.string.learn_reminder_notification_title))
            .setContentText(context.getString(R.string.learn_reminder_notification_text))
            .setStyle(NotificationCompat.BigTextStyle().bigText(context.getString(R.string.learn_reminder_notification_text)))
            .setAutoCancel(true)
            .apply {
                if (launch != null) {
                    setContentIntent(
                        PendingIntent.getActivity(context, REQUEST_CODE, launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                    )
                }
            }
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }

    private companion object {
        const val CHANNEL = "learn_missions"
        const val REQUEST_CODE = 4107
        const val NOTIFICATION_ID = 4107
    }
}

/** Reçoit le réveil du rappel (et le redémarrage de l'appareil, pour réarmer le réveil). */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val scheduler = ReminderScheduler.get(context)
        when (intent.action) {
            ACTION_FIRE -> scheduler.fire()
            Intent.ACTION_BOOT_COMPLETED -> scheduler.rearm()
        }
    }

    companion object {
        const val ACTION_FIRE = "fr.matthieu_lebihan.echecs.learn.REMINDER"
    }
}
