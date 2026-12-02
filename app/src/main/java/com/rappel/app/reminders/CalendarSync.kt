package com.rappel.app.reminders

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.util.Log
import androidx.core.content.ContextCompat
import com.rappel.app.data.Prefs
import com.rappel.app.data.Reminder
import com.rappel.app.parse.Freq
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZoneOffset

/** Copie (facultative) des rappels datés dans l'agenda du téléphone (Google Agenda…). */
object CalendarSync {
    private const val TAG = "RappelCalendar"

    data class Cal(val id: Long, val name: String, val account: String, val primary: Boolean)

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun calendars(context: Context): List<Cal> {
        if (!hasPermission(context)) return emptyList()
        val out = mutableListOf<Cal>()
        val proj = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.IS_PRIMARY,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
        )
        try {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI, proj,
                "${CalendarContract.Calendars.VISIBLE} = 1", null, null,
            )?.use { c ->
                while (c.moveToNext()) {
                    if (c.getInt(4) < CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR) continue
                    out += Cal(c.getLong(0), c.getString(1) ?: "Agenda", c.getString(2) ?: "", c.getInt(3) == 1)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Lecture des agendas impossible", e)
        }
        return out.sortedByDescending { it.primary }
    }

    private fun targetCalendar(context: Context): Long? {
        val wanted = Prefs.calendarId
        val list = calendars(context)
        return list.firstOrNull { it.id == wanted }?.id ?: list.firstOrNull()?.id
    }

    private fun rrule(r: Reminder): String? {
        val rec = r.recurrence
        val interval = if (rec.interval > 1) ";INTERVAL=${rec.interval}" else ""
        return when (rec.freq) {
            Freq.NONE -> null
            Freq.DAILY -> "FREQ=DAILY$interval"
            Freq.WEEKLY -> {
                val days = DayOfWeek.entries.filter { rec.hasDay(it) }
                    .joinToString(",") { it.name.take(2) }
                "FREQ=WEEKLY$interval" + if (days.isNotEmpty()) ";BYDAY=$days" else ""
            }
            Freq.MONTHLY -> "FREQ=MONTHLY$interval" + if (rec.monthDay in 1..31) ";BYMONTHDAY=${rec.monthDay}" else ""
            Freq.YEARLY -> "FREQ=YEARLY$interval"
        }
    }

    /** Crée ou met à jour l'événement. Renvoie son identifiant (ou null). */
    fun upsert(context: Context, r: Reminder): Long? {
        if (!Prefs.calendarSync || !hasPermission(context)) return r.calendarEventId
        val due = r.due
        if (due == null || r.done) {
            if (r.due == null) delete(context, r)
            return if (r.due == null) null else r.calendarEventId
        }
        val calId = targetCalendar(context) ?: return r.calendarEventId
        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, calId)
            put(CalendarContract.Events.TITLE, r.title.ifBlank { "Rappel" })
            put(CalendarContract.Events.DESCRIPTION, (r.note.takeIf { it.isNotBlank() }?.plus("\n\n") ?: "") + "Ajouté avec Rappel")
            put(CalendarContract.Events.HAS_ALARM, 0)
            val rule = rrule(r)
            if (r.allDay) {
                val start = due.toLocalDate().atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
                put(CalendarContract.Events.ALL_DAY, 1)
                put(CalendarContract.Events.EVENT_TIMEZONE, "UTC")
                put(CalendarContract.Events.DTSTART, start)
                if (rule != null) {
                    put(CalendarContract.Events.DURATION, "P1D")
                    put(CalendarContract.Events.RRULE, rule)
                    putNull(CalendarContract.Events.DTEND)
                } else {
                    put(CalendarContract.Events.DTEND, start + 24 * 3600_000L)
                    putNull(CalendarContract.Events.RRULE)
                    putNull(CalendarContract.Events.DURATION)
                }
            } else {
                val zone = ZoneId.systemDefault()
                val start = due.atZone(zone).toInstant().toEpochMilli()
                val minutes = (r.durationMin ?: 30).coerceAtLeast(5)
                put(CalendarContract.Events.ALL_DAY, 0)
                put(CalendarContract.Events.EVENT_TIMEZONE, zone.id)
                put(CalendarContract.Events.DTSTART, start)
                if (rule != null) {
                    put(CalendarContract.Events.DURATION, "PT${minutes}M")
                    put(CalendarContract.Events.RRULE, rule)
                    putNull(CalendarContract.Events.DTEND)
                } else {
                    put(CalendarContract.Events.DTEND, start + minutes * 60_000L)
                    putNull(CalendarContract.Events.RRULE)
                    putNull(CalendarContract.Events.DURATION)
                }
            }
        }
        return try {
            val existing = r.calendarEventId
            if (existing != null) {
                val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, existing)
                val rows = context.contentResolver.update(uri, values, null, null)
                if (rows > 0) return existing
            }
            context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)?.let { ContentUris.parseId(it) }
        } catch (e: Exception) {
            Log.w(TAG, "Synchronisation impossible", e)
            r.calendarEventId
        }
    }

    fun delete(context: Context, r: Reminder) {
        val id = r.calendarEventId ?: return
        if (!hasPermission(context)) return
        try {
            context.contentResolver.delete(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id), null, null)
        } catch (e: Exception) {
            Log.w(TAG, "Suppression impossible", e)
        }
    }
}
