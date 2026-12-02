package com.rappel.app.data

import com.rappel.app.parse.Freq
import com.rappel.app.parse.Recurrence
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * Un rappel / une tâche de l'agenda.
 *
 * [due] est une heure « murale » locale (18:00 reste 18:00 même en changeant de fuseau).
 */
data class Reminder(
    val id: Long,
    val title: String,
    /** Date et heure de l'événement. null = sans date (liste « À faire »). */
    val due: LocalDateTime? = null,
    /** Seule la date compte : la notification part à l'heure « journée » des réglages. */
    val allDay: Boolean = false,
    /** Minutes avant l'événement pour prévenir. -1 = pas de notification. */
    val remindBeforeMin: Int = 0,
    /** Prévenir aussi la veille, à la même heure. */
    val remindDayBefore: Boolean = false,
    val recurrence: Recurrence = Recurrence.NONE,
    val durationMin: Int? = null,
    val done: Boolean = false,
    val doneAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val note: String = "",
    /** Rappel reporté (« +10 min ») : instant absolu en millisecondes. */
    val snoozedUntil: Long? = null,
    /** Dernière notification affichée (évite les doublons). */
    val lastNotifiedAt: Long? = null,
    /** Identifiant de l'événement dans l'agenda du téléphone, si synchronisé. */
    val calendarEventId: Long? = null,
    /** Phrase dictée d'origine. */
    val spoken: String = "",
) {
    val isRecurring: Boolean get() = recurrence.isRecurring

    /** Heure à laquelle l'événement a lieu (pour un rappel « journée » : l'heure par défaut). */
    fun eventTime(allDayTime: LocalTime): LocalDateTime? =
        due?.let { if (allDay) LocalDateTime.of(it.toLocalDate(), allDayTime) else it }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        due?.let { put("due", it.toString()) }
        put("allDay", allDay)
        put("remindBefore", remindBeforeMin)
        if (remindDayBefore) put("dayBefore", true)
        if (recurrence.isRecurring) {
            put("recFreq", recurrence.freq.name)
            put("recInterval", recurrence.interval)
            put("recDays", recurrence.days)
            put("recMonthDay", recurrence.monthDay)
        }
        durationMin?.let { put("duration", it) }
        put("done", done)
        doneAt?.let { put("doneAt", it) }
        put("createdAt", createdAt)
        if (note.isNotEmpty()) put("note", note)
        snoozedUntil?.let { put("snoozedUntil", it) }
        lastNotifiedAt?.let { put("lastNotifiedAt", it) }
        calendarEventId?.let { put("calendarEventId", it) }
        if (spoken.isNotEmpty()) put("spoken", spoken)
    }

    companion object {
        fun fromJson(o: JSONObject): Reminder = Reminder(
            id = o.getLong("id"),
            title = o.optString("title"),
            due = o.optString("due").takeIf { it.isNotEmpty() }?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() },
            allDay = o.optBoolean("allDay"),
            remindBeforeMin = o.optInt("remindBefore", 0),
            remindDayBefore = o.optBoolean("dayBefore", false),
            recurrence = o.optString("recFreq").takeIf { it.isNotEmpty() }?.let { f ->
                Recurrence(
                    freq = runCatching { Freq.valueOf(f) }.getOrDefault(Freq.NONE),
                    interval = o.optInt("recInterval", 1),
                    days = o.optInt("recDays", 0),
                    monthDay = o.optInt("recMonthDay", 0),
                )
            } ?: Recurrence.NONE,
            durationMin = if (o.has("duration")) o.optInt("duration") else null,
            done = o.optBoolean("done"),
            doneAt = if (o.has("doneAt")) o.optLong("doneAt") else null,
            createdAt = o.optLong("createdAt", System.currentTimeMillis()),
            note = o.optString("note"),
            snoozedUntil = if (o.has("snoozedUntil")) o.optLong("snoozedUntil") else null,
            lastNotifiedAt = if (o.has("lastNotifiedAt")) o.optLong("lastNotifiedAt") else null,
            calendarEventId = if (o.has("calendarEventId")) o.optLong("calendarEventId") else null,
            spoken = o.optString("spoken"),
        )
    }
}

fun LocalDateTime.toEpochMs(): Long = atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

fun Long.toLocalDateTime(): LocalDateTime =
    LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(this), ZoneId.systemDefault())
