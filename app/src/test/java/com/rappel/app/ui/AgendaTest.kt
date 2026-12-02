package com.rappel.app.ui

import com.rappel.app.data.Reminder
import com.rappel.app.data.toEpochMs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/** « Maintenant » : mercredi 2 décembre 2026, 10:00. */
class AgendaTest {
    private val now = LocalDateTime.of(2026, 12, 2, 10, 0)
    private val nowMs = now.toEpochMs()
    private var nextId = 1L

    private fun r(title: String, due: LocalDateTime?, allDay: Boolean = false, done: Boolean = false) =
        Reminder(id = nextId++, title = title, due = due, allDay = allDay, done = done, doneAt = if (done) nowMs else null)

    @Test fun regroupement() {
        val items = listOf(
            r("Plus tard", now.plusDays(10)),
            r("Hier", now.minusDays(1)),
            r("Ce soir", now.withHour(19)),
            r("Ce matin (passé)", now.withHour(8)),
            r("Demain", now.plusDays(1)),
            r("Samedi", now.plusDays(3)),
            r("Sans date", null),
            r("Fini", now, done = true),
            r("Journée", now.toLocalDate().atStartOfDay(), allDay = true),
        )
        val s = Agenda.sections(items, now, nowMs)
        assertEquals(
            listOf("En retard", "Aujourd'hui", "Demain", "Samedi", "Plus tard", "À faire (sans date)", "Terminé"),
            s.map { it.title },
        )
        val today = s.first { it.kind == Agenda.Kind.TODAY }.items.map { it.title }
        // Les rappels « journée » d'abord, puis dans l'ordre des heures.
        assertEquals(listOf("Journée", "Ce matin (passé)", "Ce soir"), today)
    }

    @Test fun sousTitre() {
        val soir = r("Ce soir", now.withHour(19))
        assertEquals("19h · dans 9 h", Agenda.subtitle(soir, Agenda.Kind.TODAY, now, nowMs))
        val hier = r("Hier", now.minusDays(1).withHour(18).withMinute(30))
        assertEquals("Hier · 18h30", Agenda.subtitle(hier, Agenda.Kind.OVERDUE, now, nowMs))
        val journee = r("Journée", now.plusDays(1).toLocalDate().atStartOfDay(), allDay = true)
        assertEquals("Toute la journée", Agenda.subtitle(journee, Agenda.Kind.TOMORROW, now, nowMs))
        val loin = r("Loin", LocalDateTime.of(2026, 12, 15, 14, 0))
        assertTrue(Agenda.subtitle(loin, Agenda.Kind.LATER, now, nowMs).endsWith("· 14h"))
    }

    @Test fun limiteDesTermines() {
        val items = (1..50).map { r("Fini $it", now, done = true) }
        assertEquals(30, Agenda.sections(items, now, nowMs).single().items.size)
    }
}
