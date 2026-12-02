package com.rappel.app.reminders

import com.rappel.app.data.Reminder
import com.rappel.app.data.toEpochMs
import com.rappel.app.parse.Freq
import com.rappel.app.parse.Recurrence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.LocalTime

/** « Maintenant » : mercredi 2 décembre 2026, 10:00. */
class ReminderManagerTest {
    private val now = LocalDateTime.of(2026, 12, 2, 10, 0)
    private val nowMs = now.toEpochMs()
    private val nine = LocalTime.of(9, 0)

    private fun r(due: LocalDateTime?, before: Int = 0, block: Reminder.() -> Reminder = { this }) =
        Reminder(id = 1, title = "Test", due = due, remindBeforeMin = before).block()

    @Test fun futurALHeure() {
        val t = ReminderManager.nextTrigger(r(now.plusHours(2)), nowMs, nine)
        assertEquals(now.plusHours(2).toEpochMs(), t!!.atMs)
        assertFalse(t.snooze)
    }

    @Test fun prevenirAvant() {
        val t = ReminderManager.nextTrigger(r(now.plusHours(2), before = 10), nowMs, nine)
        assertEquals(now.plusHours(2).minusMinutes(10).toEpochMs(), t!!.atMs)
    }

    @Test fun sansNotification() = assertNull(ReminderManager.nextTrigger(r(now.plusHours(2), before = -1), nowMs, nine))

    @Test fun termine() = assertNull(ReminderManager.nextTrigger(r(now.plusHours(2)) { copy(done = true) }, nowMs, nine))

    @Test fun sansDate() = assertNull(ReminderManager.nextTrigger(r(null), nowMs, nine))

    @Test fun avertissementDepasseMaisEvenementAVenir() {
        // Prévenir 1 h avant un événement dans 30 min : on prévient tout de suite.
        val t = ReminderManager.nextTrigger(r(now.plusMinutes(30), before = 60), nowMs, nine)
        assertEquals(nowMs + 2000, t!!.atMs)
    }

    @Test fun manqueRattrapeSeulementSiDemande() {
        val missed = r(now.minusHours(2))
        assertNull(ReminderManager.nextTrigger(missed, nowMs, nine, includeMissed = false))
        assertNotNull(ReminderManager.nextTrigger(missed, nowMs, nine, includeMissed = true))
        // Trop ancien (plus de 6 h) : on ne rattrape plus.
        assertNull(ReminderManager.nextTrigger(r(now.minusHours(8)), nowMs, nine, includeMissed = true))
    }

    @Test fun dejaNotifie() {
        val due = now.plusMinutes(1)
        assertNull(ReminderManager.nextTrigger(r(due) { copy(lastNotifiedAt = due.toEpochMs()) }, nowMs, nine))
    }

    @Test fun recurrentPasseALOccurrenceSuivante() {
        val today9 = now.withHour(9)
        val daily = r(today9) { copy(recurrence = Recurrence(Freq.DAILY), lastNotifiedAt = today9.toEpochMs()) }
        val t = ReminderManager.nextTrigger(daily, nowMs, nine)
        assertEquals(today9.plusDays(1), t!!.occurrence)
        assertEquals(today9.plusDays(1).toEpochMs(), t.atMs)
    }

    @Test fun journeeEntiereALHeureChoisie() {
        val t = ReminderManager.nextTrigger(r(LocalDateTime.of(2026, 12, 3, 0, 0)) { copy(allDay = true) }, nowMs, nine)
        assertEquals(LocalDateTime.of(2026, 12, 3, 9, 0).toEpochMs(), t!!.atMs)
    }

    @Test fun reporte() {
        val until = now.plusMinutes(10).toEpochMs()
        val t = ReminderManager.nextTrigger(r(now.minusMinutes(5)) { copy(snoozedUntil = until) }, nowMs, nine)
        assertEquals(until, t!!.atMs)
        assertTrue(t.snooze)
    }

    @Test fun recurrentNotifieAvanceALaSemaineSuivante() {
        val monday = LocalDateTime.of(2026, 11, 30, 18, 0)
        val weekly = r(monday) {
            copy(
                recurrence = Recurrence(Freq.WEEKLY, days = Recurrence.maskOf(DayOfWeek.MONDAY)),
                lastNotifiedAt = monday.toEpochMs(),
            )
        }
        val rolled = ReminderManager.rolledOver(weekly, now, nine)
        assertEquals(LocalDateTime.of(2026, 12, 7, 18, 0), rolled.due)
    }

    @Test fun recurrentNonNotifieMaisPerimeAvance() {
        val yesterday = now.minusDays(1).withHour(8)
        val daily = r(yesterday) { copy(recurrence = Recurrence(Freq.DAILY)) }
        val rolled = ReminderManager.rolledOver(daily, now, nine)
        assertEquals(LocalDateTime.of(2026, 12, 3, 8, 0), rolled.due)
    }

    @Test fun recurrentEnCoursNeBougePas() {
        // Réunion d'1 h commencée il y a 30 min et pas encore notifiée : on la garde.
        val start = now.minusMinutes(30)
        val daily = r(start) { copy(recurrence = Recurrence(Freq.DAILY), durationMin = 60) }
        assertEquals(start, ReminderManager.rolledOver(daily, now, nine).due)
    }

    // --- Rappel la veille ------------------------------------------------------------------------
    private val longAgo = now.minusDays(10).toEpochMs()

    @Test fun veilleALaMemeHeurePuisLeJourJ() {
        val due = now.plusDays(2).withHour(19)
        val rem = r(due) { copy(remindDayBefore = true, createdAt = longAgo) }
        val t1 = ReminderManager.nextTrigger(rem, nowMs, nine)!!
        assertEquals(due.minusDays(1).toEpochMs(), t1.atMs)
        val t2 = ReminderManager.nextTrigger(rem.copy(lastNotifiedAt = t1.atMs), t1.atMs + 1000, nine)!!
        assertEquals(due.toEpochMs(), t2.atMs)
    }

    @Test fun veilleDejaPasseeOnGardeLeJourJ() {
        val due = now.plusHours(20)
        val rem = r(due) { copy(remindDayBefore = true, createdAt = longAgo) }
        assertEquals(due.toEpochMs(), ReminderManager.nextTrigger(rem, nowMs, nine)!!.atMs)
    }

    @Test fun pasDeVeilleJusteApresLaCreation() {
        val due = now.plusDays(1).plusMinutes(20)
        val rem = r(due) { copy(remindDayBefore = true, createdAt = nowMs) }
        assertEquals(due.toEpochMs(), ReminderManager.nextTrigger(rem, nowMs, nine)!!.atMs)
    }

    @Test fun pasDeVeillePourUnRappelQuotidien() {
        val due = now.plusDays(3)
        val rem = r(due) { copy(remindDayBefore = true, createdAt = longAgo, recurrence = Recurrence(Freq.DAILY)) }
        assertEquals(due.toEpochMs(), ReminderManager.nextTrigger(rem, nowMs, nine)!!.atMs)
    }

    @Test fun veilleJourneeEntiereALHeureChoisie() {
        val due = now.plusDays(3).toLocalDate().atStartOfDay()
        val rem = r(due) { copy(allDay = true, remindDayBefore = true, createdAt = longAgo) }
        assertEquals(due.minusDays(1).with(nine).toEpochMs(), ReminderManager.nextTrigger(rem, nowMs, nine)!!.atMs)
    }

    @Test fun veilleRecurrenteHebdo() {
        val due = now.plusDays(7).withHour(18)
        val rem = r(due) { copy(remindDayBefore = true, createdAt = longAgo, recurrence = Recurrence(Freq.WEEKLY)) }
        assertEquals(due.minusDays(1).toEpochMs(), ReminderManager.nextTrigger(rem, nowMs, nine)!!.atMs)
    }
}
