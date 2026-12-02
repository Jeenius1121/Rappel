package com.rappel.app.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import com.rappel.app.RappelApp
import com.rappel.app.data.Prefs
import com.rappel.app.data.Reminder
import com.rappel.app.data.Repo
import com.rappel.app.data.toEpochMs
import com.rappel.app.data.toLocalDateTime
import com.rappel.app.triggers.MicWidgetProvider
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.LocalTime

/** Prochaine notification à envoyer pour un rappel. */
data class Trigger(val atMs: Long, val occurrence: LocalDateTime?, val snooze: Boolean)

/** Logique métier des rappels : enregistrement, alarmes, notifications, répétitions. */
object ReminderManager {
    private const val TAG = "Rappel"
    const val ACTION_ALARM = "com.rappel.app.ALARM"
    const val EXTRA_ID = "id"

    private const val GRACE_MS = 2 * 60_000L
    private const val MISSED_WINDOW_MS = 6 * 3600_000L
    private const val DAY_MIN = 24 * 60

    /** Rappel de la veille : pas pour un rappel quotidien (doublon), ni juste après sa création. */
    private fun dayBeforeTrigger(r: Reminder, base: LocalDateTime, nowMs: Long): Long? {
        if (!r.remindDayBefore || r.remindBeforeMin >= DAY_MIN) return null
        if (r.recurrence.freq == com.rappel.app.parse.Freq.DAILY && r.recurrence.interval == 1) return null
        val trigMs = base.minusMinutes(DAY_MIN.toLong()).toEpochMs()
        if (trigMs < r.createdAt + 60 * 60_000L || trigMs < nowMs - GRACE_MS) return null
        return trigMs
    }

    /**
     * Calcule le prochain déclenchement. Logique pure (testable) : ne dépend que des arguments.
     * @param includeMissed notifier aussi un rappel manqué récemment (téléphone éteint, etc.).
     */
    fun nextTrigger(r: Reminder, nowMs: Long, allDayTime: LocalTime, includeMissed: Boolean = false): Trigger? {
        if (r.done) return null
        r.snoozedUntil?.let { if (it >= nowMs - GRACE_MS) return Trigger(maxOf(it, nowMs + 1000), r.due, true) }
        if (r.remindBeforeMin < 0) return null
        var occ = r.due ?: return null
        val last = r.lastNotifiedAt ?: Long.MIN_VALUE
        repeat(1500) {
            val base = if (r.allDay) LocalDateTime.of(occ.toLocalDate(), allDayTime) else occ
            val baseMs = base.toEpochMs()
            val trigMs = base.minusMinutes(r.remindBeforeMin.toLong()).toEpochMs()
            dayBeforeTrigger(r, base, nowMs)?.let { early ->
                if (last < early - 1000) return Trigger(maxOf(early, nowMs + 1000), occ, false)
            }
            val notified = last >= trigMs - 1000
            if (!notified) {
                if (trigMs >= nowMs - GRACE_MS) return Trigger(maxOf(trigMs, nowMs + 1000), occ, false)
                if (baseMs > nowMs) return Trigger(nowMs + 2000, occ, false)
                if (includeMissed && trigMs >= nowMs - MISSED_WINDOW_MS) return Trigger(nowMs + 2000, occ, false)
            }
            if (!r.isRecurring) return null
            occ = r.recurrence.next(occ)
        }
        return null
    }

    /** Fait passer un rappel récurrent à l'occurrence suivante une fois la précédente passée. */
    fun rolledOver(r: Reminder, now: LocalDateTime, allDayTime: LocalTime): Reminder {
        if (!r.isRecurring || r.done) return r
        var due = r.due ?: return r
        val last = r.lastNotifiedAt ?: Long.MIN_VALUE
        repeat(1500) {
            val end = if (r.allDay) due.toLocalDate().atTime(23, 59) else due.plusMinutes((r.durationMin ?: 0).toLong())
            if (!end.isBefore(now)) return if (due == r.due) r else r.copy(due = due)
            val base = if (r.allDay) LocalDateTime.of(due.toLocalDate(), allDayTime) else due
            val trigMs = base.minusMinutes(r.remindBeforeMin.coerceAtLeast(0).toLong()).toEpochMs()
            val notifiedOrStale = r.remindBeforeMin < 0 || last >= trigMs - 1000 || end.isBefore(now.minusHours(1))
            if (!notifiedOrStale) return if (due == r.due) r else r.copy(due = due)
            due = r.recurrence.next(due)
        }
        return r.copy(due = due)
    }

    // --- Actions ---------------------------------------------------------------------------------

    fun save(context: Context, reminder: Reminder): Reminder {
        val old = Repo.get(reminder.id)
        var r = reminder
        if (old == null || old.due != r.due || old.allDay != r.allDay || old.remindBeforeMin != r.remindBeforeMin ||
            old.recurrence != r.recurrence
        ) {
            r = r.copy(lastNotifiedAt = null, snoozedUntil = null)
        }
        r = rolledOver(r, LocalDateTime.now(), Prefs.allDayTime)
        Repo.upsert(r)
        schedule(context, r)
        afterChange(context)
        syncCalendar(context, r.id)
        return r
    }

    fun delete(context: Context, id: Long) {
        val r = Repo.delete(id) ?: return
        cancelAlarm(context, id)
        Notifications.cancelReminder(context, id)
        afterChange(context)
        if (r.calendarEventId != null) {
            RappelApp.scope.launch { CalendarSync.delete(context, r) }
        }
    }

    /** Restaure un rappel supprimé (annulation). */
    fun restore(context: Context, r: Reminder) {
        Repo.upsert(r.copy(calendarEventId = null))
        schedule(context, r)
        afterChange(context)
        syncCalendar(context, r.id)
    }

    /**
     * Coche / décoche. Pour un rappel récurrent : passe à l'occurrence suivante.
     * @param occurrence occurrence concernée (depuis une notification), pour ne pas sauter la suivante.
     */
    fun toggleDone(context: Context, id: Long, occurrence: LocalDateTime? = null) {
        val r = Repo.get(id) ?: return
        val now = System.currentTimeMillis()
        val updated = if (r.isRecurring && !r.done) {
            val due = r.due
            if (due == null || (occurrence != null && occurrence != due)) {
                Notifications.cancelReminder(context, id)
                return
            }
            Repo.update(id) { it.copy(due = it.recurrence.next(due), snoozedUntil = null, lastNotifiedAt = null) }
        } else {
            Repo.update(id) { it.copy(done = !it.done, doneAt = if (!it.done) now else null, snoozedUntil = null) }
        } ?: return
        Notifications.cancelReminder(context, id)
        schedule(context, updated)
        afterChange(context)
    }

    fun snooze(context: Context, id: Long, minutes: Int) {
        val until = System.currentTimeMillis() + minutes * 60_000L
        val updated = Repo.update(id) { it.copy(snoozedUntil = until, done = false) } ?: return
        Notifications.cancelReminder(context, id)
        schedule(context, updated)
        afterChange(context)
    }

    /** Appelé par l'alarme. */
    fun onAlarm(context: Context, id: Long) {
        val r = Repo.get(id) ?: return
        val nowMs = System.currentTimeMillis()
        val trigger = nextTrigger(r, nowMs, Prefs.allDayTime, includeMissed = true)
        if (trigger == null) return
        if (trigger.atMs > nowMs + 60_000) {
            // Alarme périmée (rappel modifié entre-temps) : on reprogramme simplement.
            schedule(context, r)
            return
        }
        Notifications.showReminder(context, r, trigger.occurrence)
        val updated = Repo.update(id) { cur ->
            rolledOver(
                cur.copy(lastNotifiedAt = nowMs, snoozedUntil = if (trigger.snooze) null else cur.snoozedUntil),
                LocalDateTime.now().plusSeconds(1),
                Prefs.allDayTime,
            )
        } ?: return
        schedule(context, updated)
        afterChange(context)
    }

    /** Reprogramme toutes les alarmes (démarrage, mise à jour, changement d'heure). */
    fun rescheduleAll(context: Context, includeMissed: Boolean = false) {
        val now = LocalDateTime.now()
        Repo.updateAll { rolledOver(it, now, Prefs.allDayTime) }
        val nowMs = System.currentTimeMillis()
        for (r in Repo.items.value) {
            schedule(context, r, includeMissed, nowMs)
        }
        afterChange(context)
    }

    // --- Alarmes ---------------------------------------------------------------------------------

    private fun alarmIntent(context: Context, id: Long, create: Boolean): PendingIntent? {
        val intent = Intent(context, ReminderReceiver::class.java)
            .setAction(ACTION_ALARM)
            .setData(Uri.parse("rappel://reminder/$id"))
            .putExtra(EXTRA_ID, id)
        val flags = PendingIntent.FLAG_IMMUTABLE or
            if (create) PendingIntent.FLAG_UPDATE_CURRENT else PendingIntent.FLAG_NO_CREATE
        return PendingIntent.getBroadcast(context, Notifications.notifId(id), intent, flags)
    }

    fun schedule(context: Context, r: Reminder, includeMissed: Boolean = false, nowMs: Long = System.currentTimeMillis()) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val trigger = nextTrigger(r, nowMs, Prefs.allDayTime, includeMissed)
        if (trigger == null) {
            cancelAlarm(context, r.id)
            return
        }
        val pi = alarmIntent(context, r.id, true) ?: return
        try {
            if (canExact(context)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger.atMs, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger.atMs, pi)
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Alarme exacte refusée, alarme approximative", e)
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger.atMs, pi)
        }
    }

    fun canExact(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 31) return true
        return context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true
    }

    private fun cancelAlarm(context: Context, id: Long) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        alarmIntent(context, id, false)?.let {
            am.cancel(it)
            it.cancel()
        }
    }

    private fun afterChange(context: Context) {
        MicWidgetProvider.refresh(context)
    }

    private fun syncCalendar(context: Context, id: Long) {
        if (!Prefs.calendarSync) return
        RappelApp.scope.launch {
            val r = Repo.get(id) ?: return@launch
            val eventId = CalendarSync.upsert(context, r)
            if (eventId != null && eventId != r.calendarEventId) {
                Repo.update(id) { it.copy(calendarEventId = eventId) }
            }
        }
    }

    /** Pour l'affichage : occurrence à venir d'un rappel. */
    fun displayDue(r: Reminder): LocalDateTime? = r.snoozedUntil?.takeIf { it > System.currentTimeMillis() }
        ?.toLocalDateTime()?.takeIf { r.due == null } ?: r.due
}
