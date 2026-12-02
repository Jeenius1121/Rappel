package com.rappel.app.ui

import com.rappel.app.data.Reminder
import com.rappel.app.data.toEpochMs
import com.rappel.app.parse.Freq
import com.rappel.app.parse.Recurrence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth

/** « Maintenant » : mercredi 2 décembre 2026, 10:00. */
class AgendaTest {
    private val now = LocalDateTime.of(2026, 12, 2, 10, 0)
    private val nowMs = now.toEpochMs()
    private val today = now.toLocalDate()
    private var nextId = 1L

    private fun r(
        title: String,
        due: LocalDateTime?,
        allDay: Boolean = false,
        done: Boolean = false,
        rec: Recurrence = Recurrence.NONE,
        duration: Int? = null,
    ) = Reminder(
        id = nextId++, title = title, due = due, allDay = allDay, done = done,
        doneAt = if (done) nowMs else null, recurrence = rec, durationMin = duration,
    )

    private fun titles(day: Agenda.Day) = day.entries.map { it.reminder.title }

    @Test fun ordreChronologiqueJourParJour() {
        val items = listOf(
            r("Plus tard", now.plusDays(10)),
            r("Hier", now.minusDays(1)),
            r("Ce soir", now.withHour(19)),
            r("Ce matin (passé)", now.withHour(8)),
            r("Demain", now.plusDays(1)),
            r("Samedi", now.plusDays(3)),
            r("Sans date", null),
            r("Fini", now, done = true),
            r("Journée", today.atStartOfDay(), allDay = true),
        )
        val p = Agenda.plan(items, now, nowMs)
        assertEquals(listOf("Hier"), p.overdue.map { it.reminder.title })
        assertEquals(listOf(today, today.plusDays(1), today.plusDays(3), today.plusDays(10)), p.days.map { it.date })
        // Les rappels « journée » d'abord, puis dans l'ordre des heures.
        assertEquals(listOf("Journée", "Ce matin (passé)", "Ce soir"), titles(p.days[0]))
        assertEquals(listOf("Sans date"), p.todo.map { it.title })
        assertEquals(listOf("Fini"), p.done.map { it.title })
        // Le prochain n'est pas celui de ce matin (passé).
        assertEquals("Journée", p.next(now)!!.reminder.title)
    }

    @Test fun rappelRepeteAfficheAChaqueDate() {
        val sport = r("Sport", LocalDateTime.of(2026, 12, 8, 19, 0), rec = Recurrence(Freq.WEEKLY))
        val p = Agenda.plan(listOf(sport), now, nowMs)
        val entries = p.days.flatMap { it.entries }
        assertEquals(Agenda.MAX_PER_SERIES, entries.size)
        assertEquals(listOf(LocalDate.of(2026, 12, 8), LocalDate.of(2026, 12, 15)), p.days.take(2).map { it.date })
        // Seule la prochaine occurrence se coche.
        assertTrue(entries.first().first)
        assertTrue(entries.drop(1).none { it.first })
    }

    @Test fun repetitionLimiteeAuxQuatreProchainsMois() {
        val loyer = r("Loyer", LocalDateTime.of(2026, 12, 8, 9, 0), rec = Recurrence(Freq.MONTHLY))
        val dates = Agenda.plan(listOf(loyer), now, nowMs).days.map { it.date }
        assertEquals(listOf(LocalDate.of(2026, 12, 8), LocalDate.of(2027, 1, 8), LocalDate.of(2027, 2, 8), LocalDate.of(2027, 3, 8)), dates)
    }

    @Test fun evenementLointainToujoursAffiche() {
        val p = Agenda.plan(listOf(r("Mariage", now.plusDays(300))), now, nowMs)
        assertEquals(listOf(today.plusDays(300)), p.days.map { it.date })
    }

    @Test fun rienAVenir() {
        val p = Agenda.plan(listOf(r("Sans date", null), r("Fini", now, done = true)), now, nowMs)
        assertTrue(p.isEmpty)
        assertNull(p.next(now))
    }

    @Test fun joursRestants() {
        assertEquals("Aujourd'hui", Agenda.countdown(today, today))
        assertEquals("Demain", Agenda.countdown(today.plusDays(1), today))
        assertEquals("Dans 5 jours", Agenda.countdown(today.plusDays(5), today))
        assertEquals("Dans 45 jours", Agenda.countdown(today.plusDays(45), today))

        val dentiste = r("Dentiste", now.plusHours(2).plusMinutes(15))
        assertEquals("Dans 2 h 15", Agenda.countdownLong(Agenda.Entry(dentiste, dentiste.due!!, true), now))
        val loin = r("Loin", now.plusDays(12))
        assertEquals("Dans 12 jours", Agenda.countdownLong(Agenda.Entry(loin, loin.due!!, true), now))
        val journee = r("Journée", today.atStartOfDay(), allDay = true)
        assertEquals("Aujourd'hui", Agenda.countdownLong(Agenda.Entry(journee, journee.due!!, true), now))
    }

    @Test fun libelles() {
        val reunion = r("Réunion", now.withHour(14).withMinute(30), duration = 60)
        val e = Agenda.Entry(reunion, reunion.due!!, true)
        assertEquals("14h30 – 15h30", Agenda.timeLabel(e))
        assertEquals("dans 4 h 30", Agenda.hint(e, now, nowMs))
        val demain = r("Demain", now.plusDays(1))
        assertNull(Agenda.hint(Agenda.Entry(demain, demain.due!!, true), now, nowMs))
        val hier = r("Hier", now.minusDays(1).withHour(18).withMinute(30))
        assertEquals("Hier · 18h30", Agenda.overdueLabel(Agenda.Entry(hier, hier.due!!, true), today))
        assertEquals("MER", Agenda.weekdayShort(today))
        assertEquals("Décembre", Agenda.monthLabel(YearMonth.of(2026, 12), today))
        assertEquals("Janvier 2027", Agenda.monthLabel(YearMonth.of(2027, 1), today))
        assertEquals("Mercredi 2 décembre", Agenda.fullDate(today))
        assertEquals("Mardi 1er décembre", Agenda.fullDate(today.minusDays(1)))
    }

    @Test fun limiteDesTermines() {
        val items = (1..60).map { r("Fini $it", now, done = true) }
        assertEquals(50, Agenda.plan(items, now, nowMs).done.size)
    }
}
