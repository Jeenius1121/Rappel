package com.rappel.app.capture

import com.rappel.app.data.Fmt
import com.rappel.app.data.Prefs
import com.rappel.app.data.Reminder
import com.rappel.app.parse.ParseResult
import com.rappel.app.parse.Period
import com.rappel.app.parse.Recurrence
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

/** Rappel en cours de saisie (dictée ou édition). */
data class Draft(
    val id: Long? = null,
    val title: String = "",
    val date: LocalDate? = null,
    val time: LocalTime? = null,
    val allDay: Boolean = false,
    val approx: Boolean = false,
    val recurrence: Recurrence = Recurrence.NONE,
    val remindBefore: Int = Prefs.defaultRemindBefore,
    val dayBefore: Boolean = Prefs.defaultDayBefore,
    val durationMin: Int? = null,
    val noDate: Boolean = false,
    val note: String = "",
    val spoken: String = "",
) {
    val needsWhat: Boolean get() = title.isBlank()
    val needsWhen: Boolean get() = date == null && time == null && !noDate
    val needsTime: Boolean get() = date != null && time == null && !allDay
    val complete: Boolean get() = !needsWhat && !needsWhen && !needsTime

    /** Intègre les informations de date comprises dans une phrase. */
    fun mergeWhen(r: ParseResult): Draft {
        var d = this
        if (r.date != null) d = d.copy(date = r.date, noDate = false)
        if (r.time != null) d = d.copy(time = r.time, allDay = false, approx = r.timeApproximate, noDate = false)
        if (r.allDay) d = d.copy(allDay = true, date = d.date ?: LocalDate.now(), noDate = false)
        if (r.noDate && r.date == null && r.time == null) d = d.copy(noDate = true, date = null, time = null)
        if (r.recurrence.isRecurring) d = d.copy(recurrence = r.recurrence)
        r.remindBeforeMin?.let { d = d.copy(remindBefore = it) }
        r.durationMin?.let { d = d.copy(durationMin = it) }
        return d
    }

    fun toReminder(id: Long, existing: Reminder?): Reminder {
        val due = when {
            noDate || date == null -> null
            allDay || time == null -> LocalDateTime.of(date, LocalTime.MIDNIGHT)
            else -> LocalDateTime.of(date, time)
        }
        val base = existing ?: Reminder(id = id, title = "")
        return base.copy(
            title = title.trim().replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() },
            due = due,
            allDay = due != null && (allDay || time == null),
            remindBeforeMin = remindBefore,
            remindDayBefore = dayBefore,
            recurrence = if (due == null) Recurrence.NONE else recurrence,
            durationMin = durationMin,
            note = note,
            spoken = spoken.ifEmpty { base.spoken },
            done = false,
            doneAt = null,
        )
    }

    /** « Demain · 18h », « Sans date ». */
    fun whenLabel(): String {
        val today = LocalDate.now()
        return when {
            noDate || date == null -> "Sans date"
            allDay || time == null -> Fmt.day(date, today) + " · toute la journée"
            else -> Fmt.day(date, today) + " · " + Fmt.time(time)
        }
    }

    /** Phrase à prononcer pour confirmer : « demain à 18 heures ». */
    fun spokenWhen(): String {
        val today = LocalDate.now()
        val d = date ?: return "sans date"
        val day = Fmt.day(d, today).lowercase().replace("aujourd'hui", "aujourd'hui")
        val t = time
        return if (allDay || t == null) day else {
            val h = if (t.hour == 0) "minuit" else if (t.hour == 12) "midi" else "${t.hour} heures"
            "$day à $h" + if (t.minute > 0) " ${t.minute}" else ""
        }
    }

    companion object {
        fun from(r: ParseResult, spoken: String): Draft = Draft(
            title = r.title,
            date = r.date,
            time = r.time,
            allDay = r.allDay,
            approx = r.timeApproximate,
            recurrence = r.recurrence,
            remindBefore = r.remindBeforeMin ?: Prefs.defaultRemindBefore,
            durationMin = r.durationMin,
            noDate = r.noDate,
            spoken = spoken,
        )

        fun of(r: Reminder): Draft = Draft(
            id = r.id,
            title = r.title,
            date = r.due?.toLocalDate(),
            time = if (r.allDay) null else r.due?.toLocalTime(),
            allDay = r.allDay,
            recurrence = r.recurrence,
            remindBefore = r.remindBeforeMin,
            dayBefore = r.remindDayBefore,
            durationMin = r.durationMin,
            noDate = r.due == null,
            note = r.note,
            spoken = r.spoken,
        )
    }
}

/** Raccourci proposé sous la question « Pour quand ? ». */
data class WhenChip(val label: String, val apply: (Draft) -> Draft)

object Chips {
    private fun roundUp(dt: LocalDateTime, step: Int = 5): LocalDateTime {
        val m = dt.minute
        val add = (step - m % step) % step
        return dt.plusMinutes(add.toLong()).withSecond(0).withNano(0)
    }

    fun forWhen(now: LocalDateTime = LocalDateTime.now()): List<WhenChip> {
        val today = now.toLocalDate()
        val tomorrow = today.plusDays(1)
        val chips = mutableListOf<WhenChip>()
        val inOneHour = roundUp(now.plusHours(1))
        chips += WhenChip("Dans 1 h") { it.copy(date = inOneHour.toLocalDate(), time = inOneHour.toLocalTime(), allDay = false, approx = false, noDate = false) }
        if (now.hour < 18) {
            chips += WhenChip("Ce soir 19h") { it.copy(date = today, time = LocalTime.of(19, 0), allDay = false, approx = false, noDate = false) }
        }
        chips += WhenChip("Demain 9h") { it.copy(date = tomorrow, time = LocalTime.of(9, 0), allDay = false, approx = false, noDate = false) }
        chips += WhenChip("Demain 18h") { it.copy(date = tomorrow, time = LocalTime.of(18, 0), allDay = false, approx = false, noDate = false) }
        val saturday = today.with(TemporalAdjusters.next(DayOfWeek.SATURDAY))
        if (today.dayOfWeek != DayOfWeek.FRIDAY) {
            chips += WhenChip("Samedi 10h") { it.copy(date = saturday, time = LocalTime.of(10, 0), allDay = false, approx = false, noDate = false) }
        }
        chips += WhenChip("Sans date") { it.copy(date = null, time = null, allDay = false, noDate = true) }
        return chips
    }

    fun forTime(date: LocalDate, now: LocalDateTime = LocalDateTime.now()): List<WhenChip> {
        val hours = listOf(8, 9, 12, 14, 17, 18, 20)
        val list = hours.filter { date != now.toLocalDate() || it > now.hour }.map { h ->
            WhenChip("${h}h") { it.copy(time = LocalTime.of(h, 0), allDay = false, approx = false) }
        }.toMutableList()
        list += WhenChip("Toute la journée") { it.copy(time = null, allDay = true, approx = false) }
        return list
    }

    /** Ajustement rapide d'une heure approximative (« ce soir » → 18h, 19h, 20h, 21h). */
    fun around(time: LocalTime): List<WhenChip> {
        val period = Period.entries.firstOrNull { it.hour == time.hour && time.minute == 0 }
        val hours = when (period) {
            Period.MATIN -> listOf(7, 8, 9, 10, 11)
            Period.FIN_MATINEE -> listOf(10, 11, 12)
            Period.APRES_MIDI -> listOf(13, 14, 15, 16)
            Period.FIN_APRES_MIDI -> listOf(16, 17, 18)
            Period.FIN_JOURNEE -> listOf(17, 18, 19)
            Period.SOIR -> listOf(18, 19, 20, 21)
            Period.NUIT -> listOf(21, 22, 23)
            else -> listOf((time.hour - 1).coerceAtLeast(0), time.hour, (time.hour + 1).coerceAtMost(23))
        }
        return hours.map { h -> WhenChip("${h}h") { it.copy(time = LocalTime.of(h, 0), approx = false) } }
    }
}
