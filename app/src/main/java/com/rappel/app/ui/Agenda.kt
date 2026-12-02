package com.rappel.app.ui

import com.rappel.app.data.Fmt
import com.rappel.app.data.Reminder
import com.rappel.app.data.toLocalDateTime
import java.time.LocalDate
import java.time.LocalDateTime

/** Regroupement des rappels pour l'écran « Agenda ». Logique pure, testée. */
object Agenda {

    enum class Kind { OVERDUE, TODAY, TOMORROW, DAY, LATER, NO_DATE, DONE }

    data class Section(val key: String, val kind: Kind, val title: String, val items: List<Reminder>)

    /** Moment affiché d'un rappel : l'heure de report s'il a été repoussé, sinon son échéance. */
    fun shownDue(r: Reminder, nowMs: Long): LocalDateTime? =
        r.snoozedUntil?.takeIf { it > nowMs && r.due == null }?.toLocalDateTime() ?: r.due

    fun sections(items: List<Reminder>, now: LocalDateTime, nowMs: Long, doneLimit: Int = 30): List<Section> {
        val today = now.toLocalDate()
        val tomorrow = today.plusDays(1)
        val weekEnd = today.plusDays(6)

        val overdue = mutableListOf<Reminder>()
        val todayList = mutableListOf<Reminder>()
        val tomorrowList = mutableListOf<Reminder>()
        val days = sortedMapOf<LocalDate, MutableList<Reminder>>()
        val later = mutableListOf<Reminder>()
        val noDate = mutableListOf<Reminder>()

        for (r in items) {
            if (r.done) continue
            val due = shownDue(r, nowMs)
            if (due == null) {
                noDate += r
                continue
            }
            val d = due.toLocalDate()
            when {
                d.isBefore(today) -> overdue += r
                d == today -> todayList += r
                d == tomorrow -> tomorrowList += r
                !d.isAfter(weekEnd) -> days.getOrPut(d) { mutableListOf() } += r
                else -> later += r
            }
        }

        // Dans une même journée : d'abord les rappels « journée », puis par heure.
        val byTime = compareBy<Reminder>({ shownDue(it, nowMs)?.toLocalDate() }, { !it.allDay }, { shownDue(it, nowMs) }, { it.createdAt })

        val out = mutableListOf<Section>()
        if (overdue.isNotEmpty()) out += Section("overdue", Kind.OVERDUE, "En retard", overdue.sortedWith(byTime))
        if (todayList.isNotEmpty()) out += Section("today", Kind.TODAY, "Aujourd'hui", todayList.sortedWith(byTime))
        if (tomorrowList.isNotEmpty()) out += Section("tomorrow", Kind.TOMORROW, "Demain", tomorrowList.sortedWith(byTime))
        for ((d, list) in days) {
            out += Section("day-$d", Kind.DAY, Fmt.day(d, today), list.sortedWith(byTime))
        }
        if (later.isNotEmpty()) out += Section("later", Kind.LATER, "Plus tard", later.sortedWith(byTime))
        if (noDate.isNotEmpty()) out += Section("nodate", Kind.NO_DATE, "À faire (sans date)", noDate.sortedBy { it.createdAt })
        val done = items.filter { it.done }.sortedByDescending { it.doneAt ?: it.createdAt }.take(doneLimit)
        if (done.isNotEmpty()) out += Section("done", Kind.DONE, "Terminé", done)
        return out
    }

    /** Ligne secondaire : « 18h · dans 2 h », « Hier · 18h », « Lun. 15 déc. · journée ». */
    fun subtitle(r: Reminder, kind: Kind, now: LocalDateTime, nowMs: Long): String {
        val due = shownDue(r, nowMs) ?: return ""
        val parts = mutableListOf<String>()
        val time = if (r.allDay) "Toute la journée" else Fmt.time(due.toLocalTime()) +
            (r.durationMin?.let { " – " + Fmt.time(due.toLocalTime().plusMinutes(it.toLong())) } ?: "")
        when (kind) {
            Kind.TODAY, Kind.TOMORROW, Kind.DAY -> parts += time
            else -> parts += Fmt.day(due.toLocalDate(), now.toLocalDate(), short = true) + " · " + time.replaceFirstChar { it.lowercase() }
        }
        if (kind == Kind.TODAY && !r.allDay) parts += Fmt.relative(due, now)
        val snooze = r.snoozedUntil?.takeIf { it > nowMs }
        if (snooze != null) parts += "reporté à " + Fmt.time(snooze.toLocalDateTime().toLocalTime())
        return parts.joinToString(" · ")
    }
}
