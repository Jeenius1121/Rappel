package com.rappel.app.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.rappel.app.BuildConfig
import com.rappel.app.data.Prefs
import com.rappel.app.triggers.HotwordService
import com.rappel.app.update.UpdateWorker
import java.time.LocalDateTime

/** Alarme d'un rappel → notification. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ReminderManager.ACTION_ALARM) return
        val id = intent.getLongExtra(ReminderManager.EXTRA_ID, -1L)
        if (id < 0) return
        ReminderManager.onAlarm(context, id)
    }
}

/** Boutons des notifications : « Fait », « +10 min », « +1 h ». */
class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(ReminderManager.EXTRA_ID, -1L)
        if (id < 0) return
        when (intent.action) {
            Notifications.ACTION_DONE -> {
                val occ = intent.getStringExtra(Notifications.EXTRA_OCCURRENCE)
                    ?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
                ReminderManager.toggleDone(context, id, occ)
            }
            Notifications.ACTION_SNOOZE -> {
                val minutes = intent.getIntExtra(Notifications.EXTRA_MINUTES, 10).coerceAtLeast(1)
                ReminderManager.snooze(context, id, minutes)
            }
        }
    }
}

/** Redémarrage du téléphone, mise à jour de l'appli, changement d'heure : on reprogramme tout. */
class SystemEventsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, "android.intent.action.QUICKBOOT_POWERON" -> {
                ReminderManager.rescheduleAll(context, includeMissed = true)
                UpdateWorker.schedule(context)
                if (Prefs.hotwordEnabled) HotwordService.startOrNotify(context)
            }
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                ReminderManager.rescheduleAll(context, includeMissed = true)
                UpdateWorker.schedule(context)
                Notifications.cancel(context, Notifications.ID_UPDATE)
                Notifications.simple(
                    context, Notifications.ID_UPDATE, Notifications.CH_UPDATES,
                    "Rappel est à jour",
                    "Version ${BuildConfig.VERSION_NAME} installée automatiquement.",
                    Notifications.openAppIntent(context),
                )
                if (Prefs.hotwordEnabled) HotwordService.startOrNotify(context)
            }
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_DATE_CHANGED -> {
                ReminderManager.rescheduleAll(context)
            }
        }
    }
}
