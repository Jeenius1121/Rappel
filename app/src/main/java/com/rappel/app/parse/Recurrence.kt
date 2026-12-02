package com.rappel.app.parse

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

enum class Freq { NONE, DAILY, WEEKLY, MONTHLY, YEARLY }

/**
 * Règle de répétition d'un rappel.
 *
 * @param days   pour [Freq.WEEKLY] : masque des jours (bit `DayOfWeek.value - 1`).
 * @param monthDay pour [Freq.MONTHLY] : jour du mois visé (1..31).
 */
data class Recurrence(
    val freq: Freq = Freq.NONE,
    val interval: Int = 1,
    val days: Int = 0,
    val monthDay: Int = 0,
) {
    val isRecurring: Boolean get() = freq != Freq.NONE

    fun hasDay(d: DayOfWeek): Boolean = days and (1 shl (d.value - 1)) != 0

    /**
     * Prochaine occurrence strictement après [current] (qui est une occurrence valide).
     */
    fun next(current: LocalDateTime): LocalDateTime {
        val step = interval.coerceAtLeast(1).toLong()
        return when (freq) {
            Freq.NONE -> current
            Freq.DAILY -> current.plusDays(step)
            Freq.WEEKLY -> {
                val mask = if (days == 0) maskOf(current.dayOfWeek) else days
                val currentWeek = current.toLocalDate().with(DayOfWeek.MONDAY)
                var d = current.toLocalDate().plusDays(1)
                repeat(7 * (step.toInt() + 1)) {
                    val week = d.with(DayOfWeek.MONDAY)
                    val weeks = ChronoUnit.WEEKS.between(currentWeek, week)
                    if (mask and (1 shl (d.dayOfWeek.value - 1)) != 0 && weeks % step == 0L) {
                        return LocalDateTime.of(d, current.toLocalTime())
                    }
                    d = d.plusDays(1)
                }
                current.plusWeeks(step)
            }
            Freq.MONTHLY -> {
                val anchor = if (monthDay in 1..31) monthDay else current.dayOfMonth
                val m = current.toLocalDate().withDayOfMonth(1).plusMonths(step)
                LocalDateTime.of(m.withDayOfMonth(minOf(anchor, m.lengthOfMonth())), current.toLocalTime())
            }
            Freq.YEARLY -> current.plusYears(step)
        }
    }

    /** Première occurrence ≥ [from] (date seule) compatible avec la règle. */
    fun firstOnOrAfter(from: LocalDate): LocalDate {
        if (freq == Freq.WEEKLY && days != 0) {
            var d = from
            repeat(7) {
                if (hasDay(d.dayOfWeek)) return d
                d = d.plusDays(1)
            }
        }
        if (freq == Freq.MONTHLY && monthDay in 1..31) {
            var m = from.withDayOfMonth(1)
            repeat(3) {
                val c = m.withDayOfMonth(minOf(monthDay, m.lengthOfMonth()))
                if (!c.isBefore(from)) return c
                m = m.plusMonths(1)
            }
        }
        return from
    }

    companion object {
        val NONE = Recurrence()
        const val WEEKDAYS_MASK = 0b0011111
        const val WEEKEND_MASK = 0b1100000
        const val ALL_DAYS_MASK = 0b1111111

        fun maskOf(vararg d: DayOfWeek): Int = d.fold(0) { acc, day -> acc or (1 shl (day.value - 1)) }
    }
}
