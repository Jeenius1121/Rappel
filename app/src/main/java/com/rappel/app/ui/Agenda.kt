package com.rappel.app.ui

import com.rappel.app.data.Fmt
import com.rappel.app.data.Fmt.cap
import com.rappel.app.data.Reminder
import com.rappel.app.data.toLocalDateTime
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Mise en forme de l'agenda : prochains événements, jour par jour. Logique pure, testée. */
object Agenda {

    /** Jusqu'où on déplie les rappels répétés (un rappel ponctuel s'affiche quelle que soit sa date). */
    const val HORIZON_DAYS = 120L

    /** Nombre maximal d'occurrences affichées pour un même rappel répété. */
    const val MAX_PER_SERIES = 10

    /** Une ligne de l'agenda : un rappel à une date (un rappel répété en donne plusieurs). */
    data class Entry(
        val reminder: Reminder,
        /** Date et heure de cette occurrence (minuit pour un rappel « journée »). */
        val at: LocalDateTime,
        /** Prochaine occurrence du rappel : la seule qu'on peut cocher. */
        val first: Boolean,
    ) {
        val key: String get() = "${reminder.id}@$at"
        val allDay: Boolean get() = reminder.allDay
        val date: LocalDate get() = at.toLocalDate()
    }

    data class Day(val date: LocalDate, val entries: List<Entry>)

    data class Plan(
        /** Rappels non faits dont le jour est passé. */
        val overdue: List<Entry>,
        /** Aujourd'hui et la suite, dans l'ordre chronologique. */
        val days: List<Day>,
        /** Tâches sans date. */
        val todo: List<Reminder>,
        /** Terminés, du plus récent au plus ancien. */
        val done: List<Reminder>,
    ) {
        val isEmpty: Boolean get() = overdue.isEmpty() && days.isEmpty()

        /** Prochain événement qui n'est pas encore passé. */
        fun next(now: LocalDateTime): Entry? = days.asSequence().flatMap { it.entries }.firstOrNull { !isPast(it, now) }
    }

    /** Moment affiché d'un rappel : l'heure de report s'il a été repoussé, sinon son échéance. */
    fun shownDue(r: Reminder, nowMs: Long): LocalDateTime? =
        r.snoozedUntil?.takeIf { it > nowMs && r.due == null }?.toLocalDateTime() ?: r.due

    fun plan(items: List<Reminder>, now: LocalDateTime, nowMs: Long, doneLimit: Int = 50): Plan {
        val today = now.toLocalDate()
        val horizon = today.plusDays(HORIZON_DAYS)
        val overdue = mutableListOf<Entry>()
        val byDay = sortedMapOf<LocalDate, MutableList<Entry>>()
        val todo = mutableListOf<Reminder>()

        for (r in items) {
            if (r.done) continue
            val due = shownDue(r, nowMs)
            if (due == null) {
                todo += r
                continue
            }
            var at: LocalDateTime = due
            var shown = 0
            var guard = 0
            while (guard++ < 1000) {
                val d = at.toLocalDate()
                if (d.isBefore(today)) {
                    // Seule l'occurrence en cours compte comme « en retard ».
                    if (at == due) overdue += Entry(r, at, first = true)
                } else {
                    if (shown > 0 && (d.isAfter(horizon) || shown >= MAX_PER_SERIES)) break
                    byDay.getOrPut(d) { mutableListOf() } += Entry(r, at, first = at == due)
                    shown++
                }
                if (!r.isRecurring) break
                val next = r.recurrence.next(at)
                if (!next.isAfter(at)) break
                at = next
            }
        }

        // Dans une même journée : d'abord les rappels « journée », puis dans l'ordre des heures.
        val order = compareBy<Entry>({ it.date }, { !it.allDay }, { it.at }, { it.reminder.createdAt })
        return Plan(
            overdue = overdue.sortedWith(order),
            days = byDay.map { (d, list) -> Day(d, list.sortedWith(order)) },
            todo = todo.sortedBy { it.createdAt },
            done = items.filter { it.done }.sortedByDescending { it.doneAt ?: it.createdAt }.take(doneLimit),
        )
    }

    /** Un événement de la journée déjà passé (les rappels « journée » ne le sont jamais aujourd'hui). */
    fun isPast(e: Entry, now: LocalDateTime): Boolean =
        if (e.allDay) e.date.isBefore(now.toLocalDate()) else e.at.isBefore(now)

    fun daysUntil(date: LocalDate, today: LocalDate): Long = ChronoUnit.DAYS.between(today, date)

    /** « Aujourd'hui », « Demain », « Dans 5 jours ». */
    fun countdown(date: LocalDate, today: LocalDate): String = when (val n = daysUntil(date, today)) {
        0L -> "Aujourd'hui"
        1L -> "Demain"
        else -> if (n < 0) "Il y a ${-n} jour" + (if (n < -1) "s" else "") else "Dans $n jours"
    }

    /** Compte à rebours du prochain événement : « Dans 2 h 15 », « Demain », « Dans 5 jours ». */
    fun countdownLong(e: Entry, now: LocalDateTime): String {
        val today = now.toLocalDate()
        if (e.date != today) return countdown(e.date, today)
        if (e.allDay) return "Aujourd'hui"
        if (!e.at.isAfter(now)) return "Maintenant"
        return Fmt.relative(e.at, now).cap()
    }

    /** « 14h30 – 15h30 », « Toute la journée ». */
    fun timeLabel(e: Entry): String {
        if (e.allDay) return "Toute la journée"
        val t = e.at.toLocalTime()
        return Fmt.time(t) + (e.reminder.durationMin?.let { " – " + Fmt.time(t.plusMinutes(it.toLong())) } ?: "")
    }

    /** Précision ajoutée à l'heure : « dans 2 h » (aujourd'hui), « reporté à 10h40 ». */
    fun hint(e: Entry, now: LocalDateTime, nowMs: Long): String? {
        val snooze = e.reminder.snoozedUntil?.takeIf { it > nowMs && e.first }
        if (snooze != null) return "reporté à " + Fmt.time(snooze.toLocalDateTime().toLocalTime())
        if (e.allDay || e.date != now.toLocalDate()) return null
        return Fmt.relative(e.at, now)
    }

    /** Pour un rappel en retard : « Hier · 18h30 », « Lun. 30 nov. · journée ». */
    fun overdueLabel(e: Entry, today: LocalDate): String =
        Fmt.day(e.date, today, short = true) + " · " + if (e.allDay) "journée" else Fmt.time(e.at.toLocalTime())

    /** « MER », « JEU »… */
    fun weekdayShort(d: LocalDate): String =
        d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.FRENCH).removeSuffix(".").take(3).uppercase(Locale.FRENCH)

    /** « Décembre », « Janvier 2027 » (l'année seulement si ce n'est pas l'année en cours). */
    fun monthLabel(month: YearMonth, today: LocalDate): String {
        val name = month.month.getDisplayName(TextStyle.FULL, Locale.FRENCH).cap()
        return if (month.year == today.year) name else "$name ${month.year}"
    }

    /** « Mercredi 2 décembre ». */
    fun fullDate(d: LocalDate): String =
        Fmt.weekday(d.dayOfWeek).cap() + " " + d.dayOfMonth + (if (d.dayOfMonth == 1) "er" else "") + " " +
            d.month.getDisplayName(TextStyle.FULL, Locale.FRENCH)
}
