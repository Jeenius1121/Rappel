package com.rappel.app.data

import com.rappel.app.parse.Freq
import com.rappel.app.parse.Recurrence
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale

/** Mise en forme des dates et heures en français. */
object Fmt {
    private val FR = Locale.FRENCH

    fun time(t: LocalTime): String = if (t.minute == 0) "${t.hour}h" else "${t.hour}h%02d".format(t.minute)

    fun weekday(d: DayOfWeek): String = d.getDisplayName(TextStyle.FULL, FR)

    private fun month(m: Int, short: Boolean): String =
        java.time.Month.of(m).getDisplayName(if (short) TextStyle.SHORT else TextStyle.FULL, FR)

    /** « Aujourd'hui », « Demain », « Lundi », « Lundi 15 décembre », « 3 mars 2027 ». */
    fun day(d: LocalDate, today: LocalDate = LocalDate.now(), short: Boolean = false): String {
        val diff = java.time.temporal.ChronoUnit.DAYS.between(today, d)
        return when {
            diff == 0L -> "Aujourd'hui"
            diff == 1L -> "Demain"
            diff == 2L -> "Après-demain"
            diff == -1L -> "Hier"
            diff in 3..6 -> weekday(d.dayOfWeek).cap()
            else -> {
                val base = "${weekday(d.dayOfWeek).let { if (short) it.take(3) + "." else it }.cap()} ${d.dayOfMonth}" +
                    (if (d.dayOfMonth == 1) "er" else "") + " " + month(d.monthValue, short)
                if (d.year != today.year) "$base ${d.year}" else base
            }
        }
    }

    /** « Demain · 18h », « Aujourd'hui (journée) », « Sans date ». */
    fun whenLabel(r: Reminder, now: LocalDateTime = LocalDateTime.now()): String {
        val due = r.due ?: return "Sans date"
        val d = day(due.toLocalDate(), now.toLocalDate(), short = true)
        return if (r.allDay) "$d · journée" else "$d · ${time(due.toLocalTime())}"
    }

    /** « dans 5 min », « dans 2 h », « il y a 10 min », « maintenant ». */
    fun relative(target: LocalDateTime, now: LocalDateTime = LocalDateTime.now()): String {
        val mins = Duration.between(now, target).toMinutes()
        val abs = kotlin.math.abs(mins)
        val txt = when {
            abs < 1 -> return "maintenant"
            abs < 60 -> "$abs min"
            abs < 24 * 60 -> {
                val h = abs / 60
                val m = abs % 60
                if (m == 0L || h >= 5) "$h h" else "$h h ${"%02d".format(m)}"
            }
            else -> {
                val days = abs / (24 * 60)
                if (days == 1L) "1 jour" else "$days jours"
            }
        }
        return if (mins > 0) "dans $txt" else "il y a $txt"
    }

    fun remindBefore(min: Int): String = when {
        min < 0 -> "Pas de notification"
        min == 0 -> "À l'heure"
        min < 60 -> "$min min avant"
        min == 60 -> "1 h avant"
        min % 1440 == 0 -> if (min == 1440) "La veille" else "${min / 1440} jours avant"
        min % 60 == 0 -> "${min / 60} h avant"
        else -> "${min / 60} h ${min % 60} avant"
    }

    fun duration(min: Int): String = when {
        min < 60 -> "$min min"
        min % 60 == 0 -> "${min / 60} h"
        else -> "${min / 60} h ${"%02d".format(min % 60)}"
    }

    /** « Tous les jours », « Tous les lundis et jeudis », « En semaine », « Tous les mois (le 1er) ». */
    fun recurrence(rec: Recurrence): String {
        val n = rec.interval.coerceAtLeast(1)
        return when (rec.freq) {
            Freq.NONE -> "Une seule fois"
            Freq.DAILY -> if (n == 1) "Tous les jours" else "Tous les $n jours"
            Freq.WEEKLY -> {
                val days = DayOfWeek.entries.filter { rec.hasDay(it) }
                val dayTxt = when {
                    rec.days == Recurrence.WEEKDAYS_MASK -> return if (n == 1) "En semaine" else "En semaine, une semaine sur $n"
                    rec.days == Recurrence.WEEKEND_MASK -> return if (n == 1) "Le week-end" else "Le week-end, une semaine sur $n"
                    rec.days == Recurrence.ALL_DAYS_MASK -> return "Tous les jours"
                    days.isEmpty() -> ""
                    else -> joinFr(days.map { weekday(it) + "s" })
                }
                when {
                    n == 1 && dayTxt.isNotEmpty() -> "Tous les $dayTxt"
                    n == 1 -> "Toutes les semaines"
                    dayTxt.isNotEmpty() -> "Toutes les $n semaines (${joinFr(days.map { d -> weekday(d) })})"
                    else -> "Toutes les $n semaines"
                }
            }
            Freq.MONTHLY -> {
                val d = if (rec.monthDay in 1..31) " (le ${rec.monthDay}${if (rec.monthDay == 1) "er" else ""})" else ""
                (if (n == 1) "Tous les mois" else "Tous les $n mois") + d
            }
            Freq.YEARLY -> if (n == 1) "Tous les ans" else "Tous les $n ans"
        }
    }

    private fun joinFr(items: List<String>): String = when (items.size) {
        0 -> ""
        1 -> items[0]
        else -> items.dropLast(1).joinToString(", ") + " et " + items.last()
    }

    fun String.cap(): String = replaceFirstChar { if (it.isLowerCase()) it.titlecase(FR) else it.toString() }
}
