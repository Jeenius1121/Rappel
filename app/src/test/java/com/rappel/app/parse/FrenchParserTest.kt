package com.rappel.app.parse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** « Maintenant » fixé au mercredi 2 décembre 2026, 10:00. */
class FrenchParserTest {
    private val now = LocalDateTime.of(2026, 12, 2, 10, 0)

    private fun p(s: String) = FrenchParser.parse(s, now)
    private fun d(m: Int, day: Int, y: Int = 2026) = LocalDate.of(y, m, day)
    private fun t(h: Int, m: Int = 0) = LocalTime.of(h, m)

    private fun check(input: String, title: String, date: LocalDate?, time: LocalTime?) {
        val r = p(input)
        assertEquals("titre de « $input »", title, r.title)
        assertEquals("date de « $input »", date, r.date)
        assertEquals("heure de « $input »", time, r.time)
    }

    @Test fun titreSeul() = check("faire les courses", "Faire les courses", null, null)

    @Test fun demainAHeure() = check("faire les courses demain à 18h", "Faire les courses", d(12, 3), t(18))

    @Test fun rappelleMoiDe() =
        check("Rappelle-moi de faire les courses demain à 18 heures", "Faire les courses", d(12, 3), t(18))

    @Test fun dateEnTete() = check("demain 10h dentiste", "Dentiste", d(12, 3), t(10))

    @Test fun lundiProchain() = check(
        "rendez-vous chez le médecin lundi prochain à 14h30", "Rendez-vous chez le médecin", d(12, 7), t(14, 30),
    )

    @Test fun dansDeuxHeures() = check("appeler maman dans 2 heures", "Appeler maman", d(12, 2), t(12))

    @Test fun dansDixMinutesEnTete() =
        check("dans 10 minutes sortir le gâteau du four", "Sortir le gâteau du four", d(12, 2), t(10, 10))

    @Test fun tousLesJours() {
        val r = p("tous les jours à 8h prendre mes médicaments")
        assertEquals("Prendre mes médicaments", r.title)
        assertEquals(Freq.DAILY, r.recurrence.freq)
        assertEquals(d(12, 3), r.date) // 8h est déjà passé aujourd'hui
        assertEquals(t(8), r.time)
    }

    @Test fun chaqueLundi() {
        val r = p("chaque lundi à 9h réunion d'équipe")
        assertEquals("Réunion d'équipe", r.title)
        assertEquals(Freq.WEEKLY, r.recurrence.freq)
        assertEquals(Recurrence.maskOf(DayOfWeek.MONDAY), r.recurrence.days)
        assertEquals(d(12, 7), r.date)
        assertEquals(t(9), r.time)
    }

    @Test fun dateSansHeure() = check("anniversaire de Paul le 15 décembre", "Anniversaire de Paul", d(12, 15), null)

    @Test fun dateEnChiffres() = check("le 15/01 payer le loyer", "Payer le loyer", d(1, 15, 2027), null)

    @Test fun ceSoir() {
        val r = p("ce soir appeler Julie")
        assertEquals("Appeler Julie", r.title)
        assertEquals(d(12, 2), r.date)
        assertEquals(t(19), r.time)
        assertTrue(r.timeApproximate)
    }

    @Test fun aMidi() = check("à midi déjeuner avec Marc", "Déjeuner avec Marc", d(12, 2), t(12))

    @Test fun demainMatin() = check("demain matin courir", "Courir", d(12, 3), t(9))

    @Test fun jeudi() = check("jeudi aller chercher le colis", "Aller chercher le colis", d(12, 3), null)

    @Test fun memeJourDeSemaine() = check("mercredi réunion", "Réunion", d(12, 9), null)

    @Test fun ceMercredi() = check("ce mercredi à 18h apéro", "Apéro", d(12, 2), t(18))

    @Test fun uneHeureEtDemie() = check("dans une heure et demie appeler le garage", "Appeler le garage", d(12, 2), t(11, 30))

    @Test fun quartDHeure() = check("dans un quart d'heure", "", d(12, 2), t(10, 15))

    @Test fun moinsLeQuart() = check("à 9h moins le quart", "", d(12, 3), t(8, 45))

    @Test fun heureAmbigueApresMidi() = check("rdv à 6h", "Rdv", d(12, 2), t(18))

    @Test fun ceSoirAHuitHeures() = check("ce soir à 8h", "", d(12, 2), t(20))

    @Test fun deLApresMidi() = check("à 3h de l'après-midi", "", d(12, 2), t(15))

    @Test fun lundisEtJeudis() {
        val r = p("tous les lundis et jeudis à 18h sport")
        assertEquals("Sport", r.title)
        assertEquals(Recurrence.maskOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY), r.recurrence.days)
        assertEquals(d(12, 3), r.date)
        assertEquals(t(18), r.time)
    }

    @Test fun enSemaine() {
        val r = p("en semaine à 7h30 réveil")
        assertEquals("Réveil", r.title)
        assertEquals(Recurrence.WEEKDAYS_MASK, r.recurrence.days)
        assertEquals(d(12, 3), r.date)
        assertEquals(t(7, 30), r.time)
    }

    @Test fun premierDeChaqueMois() {
        val r = p("le 1er de chaque mois payer le loyer")
        assertEquals("Payer le loyer", r.title)
        assertEquals(Freq.MONTHLY, r.recurrence.freq)
        assertEquals(1, r.recurrence.monthDay)
        assertEquals(d(1, 1, 2027), r.date)
    }

    @Test fun tousLesQuinzeJours() {
        val r = p("tous les 15 jours arroser les plantes")
        assertEquals("Arroser les plantes", r.title)
        assertEquals(Freq.WEEKLY, r.recurrence.freq)
        assertEquals(2, r.recurrence.interval)
        assertEquals(d(12, 2), r.date)
    }

    @Test fun plageHoraire() {
        val r = p("réunion de 14h à 16h")
        assertEquals("Réunion", r.title)
        assertEquals(t(14), r.time)
        assertEquals(120, r.durationMin)
    }

    @Test fun entreEt() {
        val r = p("entre 14h et 16h livraison")
        assertEquals("Livraison", r.title)
        assertEquals(t(14), r.time)
        assertEquals(120, r.durationMin)
    }

    @Test fun prevenirAvant() {
        val r = p("dentiste demain à 15h, préviens-moi une heure avant")
        assertEquals("Dentiste", r.title)
        assertEquals(60, r.remindBeforeMin)
        assertEquals(d(12, 3), r.date)
        assertEquals(t(15), r.time)
    }

    @Test fun laVeille() {
        val r = p("anniversaire de maman le 20 décembre, rappelle-moi la veille")
        assertEquals("Anniversaire de maman", r.title)
        assertEquals(24 * 60, r.remindBeforeMin)
        assertEquals(d(12, 20), r.date)
    }

    @Test fun noubliePas() = check("n'oublie pas d'acheter du pain", "Acheter du pain", null, null)

    @Test fun subjonctif() =
        check("il faut que j'aille chez le coiffeur samedi", "Aller chez le coiffeur", d(12, 5), null)

    @Test fun jeDois() = check("je dois appeler le plombier après-demain", "Appeler le plombier", d(12, 4), null)

    @Test fun pourDimanche() = check("faire une tarte pour dimanche", "Faire une tarte", d(12, 6), null)

    @Test fun heuresEnLettres() = check("demain à dix-huit heures trente cinéma", "Cinéma", d(12, 3), t(18, 30))

    @Test fun dansDeuxJours() = check("dans deux jours", "", d(12, 4), null)

    @Test fun ceWeekEnd() = check("ce week-end ranger le garage", "Ranger le garage", d(12, 5), null)

    @Test fun noel() = check("le 25 décembre à midi repas de Noël", "Repas de Noël", d(12, 25), t(12))

    @Test fun semaineProchaine() = check("la semaine prochaine voir le banquier", "Voir le banquier", d(12, 7), null)

    @Test fun cetteNuit() = check("cette nuit à 3h", "", d(12, 3), t(3))

    @Test fun dansTroisJoursAHeure() = check("dans 3 jours à 18h", "", d(12, 5), t(18))

    @Test fun touteLaJournee() {
        val r = p("toute la journée")
        assertTrue(r.allDay)
    }

    @Test fun pasDeDate() {
        val r = p("pas de date")
        assertTrue(r.noDate)
        assertFalse(r.hasWhen)
    }

    @Test fun annuel() {
        val r = p("tous les ans le 15 mars anniversaire de Paul")
        assertEquals("Anniversaire de Paul", r.title)
        assertEquals(Freq.YEARLY, r.recurrence.freq)
        assertEquals(d(3, 15, 2027), r.date)
    }

    @Test fun jourEtDate() = check("lundi 14 décembre à 10h", "", d(12, 14), t(10))

    @Test fun samediMatin() = check("samedi matin marché", "Marché", d(12, 5), t(9))

    @Test fun heureSeule() = check("à 18h30", "", d(12, 2), t(18, 30))

    @Test fun heureAvecDeuxPoints() = check("18:45 appeler Paul", "Appeler Paul", d(12, 2), t(18, 45))

    @Test fun mercrediProchain() = check("mercredi prochain à 10h", "", d(12, 9), t(10))

    @Test fun enHuit() = check("vendredi en huit", "", d(12, 11), null)

    @Test fun duSoir() = check("à 8h du soir", "", d(12, 2), t(20))

    @Test fun dansCinqMinDe() = check("rappelle-moi dans 5 min de sortir le linge", "Sortir le linge", d(12, 2), t(10, 5))

    @Test fun tousLesMatins() {
        val r = p("tous les matins méditer")
        assertEquals("Méditer", r.title)
        assertEquals(Freq.DAILY, r.recurrence.freq)
        assertEquals(d(12, 3), r.date)
        assertEquals(t(9), r.time)
    }

    @Test fun midiEtDemi() = check("midi et demi", "", d(12, 2), t(12, 30))

    @Test fun politesse() =
        check("s'il te plaît rappelle-moi de payer la facture demain", "Payer la facture", d(12, 3), null)

    @Test fun demainSoir() {
        val r = p("Faire le plein d'essence demain soir")
        assertEquals("Faire le plein d'essence", r.title)
        assertEquals(d(12, 3), r.date)
        assertEquals(t(19), r.time)
        assertTrue(r.timeApproximate)
    }

    @Test fun penserA() = check("Penser à appeler Sophie jeudi à 14 heures", "Appeler Sophie", d(12, 3), t(14))

    @Test fun articlesNonManges() = check("faire une tarte aux pommes", "Faire une tarte aux pommes", null, null)

    @Test fun motRappelSeul() = check("rappel vaccin", "Rappel vaccin", null, null)

    @Test fun rappelPuisInfinitif() = check("rappel faire les courses", "Faire les courses", null, null)

    @Test fun neufHeuresPasseeVaAuLendemain() = check("à 9h appeler le bureau", "Appeler le bureau", d(12, 3), t(9))

    @Test fun leWeekEnd() = check("laver la voiture le week-end", "Laver la voiture", d(12, 5), null)

    @Test fun dateAvecAnnee() = check("le 3 mars 2027 contrôle technique", "Contrôle technique", d(3, 3, 2027), null)

    @Test fun pendant() {
        val r = p("sport demain à 18h pendant une heure")
        assertEquals("Sport", r.title)
        assertEquals(60, r.durationMin)
    }

    @Test fun sansHeurePasDeRegression() {
        val r = p("acheter 2 baguettes")
        assertEquals("Acheter 2 baguettes", r.title)
        assertNull(r.date)
        assertNull(r.time)
    }

    @Test fun prevenirAvantInfinitif() {
        val r = p("Faire les courses ce soir, prévenir 30 minutes avant")
        assertEquals("Faire les courses", r.title)
        assertEquals(30, r.remindBeforeMin)
        assertEquals(t(19), r.time)
    }
}

class RecurrenceTest {
    @Test fun hebdoPlusieursJours() {
        val r = Recurrence(Freq.WEEKLY, days = Recurrence.maskOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY))
        assertEquals(LocalDateTime.of(2026, 12, 7, 18, 0), r.next(LocalDateTime.of(2026, 12, 3, 18, 0)))
        assertEquals(LocalDateTime.of(2026, 12, 10, 18, 0), r.next(LocalDateTime.of(2026, 12, 7, 18, 0)))
    }

    @Test fun uneSemaineSurDeux() {
        val r = Recurrence(Freq.WEEKLY, interval = 2, days = Recurrence.maskOf(DayOfWeek.WEDNESDAY))
        assertEquals(LocalDateTime.of(2026, 12, 16, 9, 0), r.next(LocalDateTime.of(2026, 12, 2, 9, 0)))
    }

    @Test fun mensuelFinDeMois() {
        val r = Recurrence(Freq.MONTHLY, monthDay = 31)
        val feb = r.next(LocalDateTime.of(2027, 1, 31, 9, 0))
        assertEquals(LocalDateTime.of(2027, 2, 28, 9, 0), feb)
        assertEquals(LocalDateTime.of(2027, 3, 31, 9, 0), r.next(feb))
    }

    @Test fun quotidienTousLesDeuxJours() {
        val r = Recurrence(Freq.DAILY, interval = 2)
        assertEquals(LocalDateTime.of(2026, 12, 4, 8, 0), r.next(LocalDateTime.of(2026, 12, 2, 8, 0)))
    }
}
