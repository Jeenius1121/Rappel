package com.rappel.app.reminders

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.rappel.app.R
import com.rappel.app.data.Fmt
import com.rappel.app.data.Prefs
import com.rappel.app.data.Reminder
import com.rappel.app.data.toEpochMs
import com.rappel.app.ui.MainActivity
import java.time.LocalDateTime
import java.time.ZoneId

object Notifications {
    const val CH_REMINDERS = "reminders"
    const val CH_UPDATES = "updates"
    const val CH_LISTEN = "listen"
    const val CH_ALERTS = "alerts"

    const val ID_UPDATE = 1
    const val ID_HOTWORD = 2
    const val ID_CAPTURE = 3
    const val ID_HOTWORD_PAUSED = 4

    const val ACTION_DONE = "com.rappel.app.DONE"
    const val ACTION_SNOOZE = "com.rappel.app.SNOOZE"
    const val EXTRA_MINUTES = "minutes"
    const val EXTRA_OCCURRENCE = "occurrence"

    fun notifId(id: Long): Int = 1000 + ((id xor (id ushr 32)).toInt() and 0x3fffffff)

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val reminders = NotificationChannel(CH_REMINDERS, "Rappels", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Les rappels de ton agenda, à l'heure prévue"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 300, 150, 300)
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }
        val updates = NotificationChannel(CH_UPDATES, "Mises à jour", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Installation des nouvelles versions de Rappel"
        }
        val listen = NotificationChannel(CH_LISTEN, "Écoute du mot-clé", NotificationManager.IMPORTANCE_MIN).apply {
            description = "Indique que le mode mains libres écoute le mot-clé"
            setShowBadge(false)
        }
        val alerts = NotificationChannel(CH_ALERTS, "Dictée", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Raccourcis pour lancer la dictée"
            setSound(null, null)
        }
        nm.createNotificationChannels(listOf(reminders, updates, listen, alerts))
    }

    fun canPost(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun openAppIntent(context: Context, reminderId: Long? = null): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (reminderId != null) {
            intent.putExtra(MainActivity.EXTRA_HIGHLIGHT, reminderId)
            intent.data = Uri.parse("rappel://open/$reminderId")
        }
        return PendingIntent.getActivity(
            context, reminderId?.let { notifId(it) } ?: 0, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun actionIntent(context: Context, r: Reminder, action: String, minutes: Int = 0, occurrence: LocalDateTime?): PendingIntent {
        val intent = Intent(context, NotificationActionReceiver::class.java)
            .setAction(action)
            .setData(Uri.parse("rappel://action/${r.id}/$action/$minutes"))
            .putExtra(ReminderManager.EXTRA_ID, r.id)
            .putExtra(EXTRA_MINUTES, minutes)
        occurrence?.let { intent.putExtra(EXTRA_OCCURRENCE, it.toString()) }
        return PendingIntent.getBroadcast(
            context, notifId(r.id) + action.hashCode() + minutes, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    fun showReminder(context: Context, r: Reminder, occurrence: LocalDateTime?) {
        if (!canPost(context)) return
        val now = LocalDateTime.now()
        val event = (occurrence ?: r.due)?.let { if (r.allDay) it.toLocalDate().atTime(Prefs.allDayTime) else it }
        val whenText = when {
            event == null -> "À faire"
            r.allDay -> Fmt.day(event.toLocalDate()) + " · toute la journée"
            else -> {
                val rel = Fmt.relative(event, now)
                val t = Fmt.time(event.toLocalTime())
                when {
                    rel == "maintenant" || event.isBefore(now) -> "Maintenant · $t"
                    // Rappel de la veille : « Demain · 19h » plutôt que « Dans 1 jour ».
                    event.toLocalDate().isAfter(now.toLocalDate()) -> Fmt.day(event.toLocalDate()) + " · " + t
                    else -> "${rel.replaceFirstChar { it.uppercase() }} · $t"
                }
            }
        }
        val details = buildString {
            append(whenText)
            if (r.isRecurring) append("\n🔁 ").append(Fmt.recurrence(r.recurrence))
            r.durationMin?.let { append("\n⏱ ").append(Fmt.duration(it)) }
            if (r.note.isNotBlank()) append("\n").append(r.note)
        }
        val builder = NotificationCompat.Builder(context, CH_REMINDERS)
            .setSmallIcon(R.drawable.ic_stat_bell)
            .setColor(ContextCompat.getColor(context, R.color.brand))
            .setContentTitle(r.title.ifBlank { "Rappel" })
            .setContentText(whenText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(details))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(context, r.id))
            .addAction(0, "✓ Fait", actionIntent(context, r, ACTION_DONE, occurrence = occurrence))
            .addAction(0, "+10 min", actionIntent(context, r, ACTION_SNOOZE, 10, occurrence))
            .addAction(0, "+1 h", actionIntent(context, r, ACTION_SNOOZE, 60, occurrence))
        event?.let { builder.setWhen(it.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()).setShowWhen(true) }
        try {
            NotificationManagerCompat.from(context).notify(notifId(r.id), builder.build())
        } catch (_: SecurityException) {
        }
    }

    fun cancelReminder(context: Context, id: Long) {
        NotificationManagerCompat.from(context).cancel(notifId(id))
    }

    fun simple(
        context: Context,
        id: Int,
        channel: String,
        title: String,
        text: String,
        intent: PendingIntent?,
        ongoing: Boolean = false,
    ) {
        if (!canPost(context)) return
        val b = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_bell)
            .setColor(ContextCompat.getColor(context, R.color.brand))
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(!ongoing)
            .setOngoing(ongoing)
        intent?.let { b.setContentIntent(it) }
        try {
            NotificationManagerCompat.from(context).notify(id, b.build())
        } catch (_: SecurityException) {
        }
    }

    fun cancel(context: Context, id: Int) = NotificationManagerCompat.from(context).cancel(id)

    @Suppress("unused")
    private fun Reminder.epoch(): Long? = due?.toEpochMs()
}
