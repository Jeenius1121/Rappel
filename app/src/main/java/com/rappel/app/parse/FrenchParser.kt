package com.rappel.app.parse

import java.text.Normalizer
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** Moments vagues de la journée (« ce soir », « demain matin »…) et l'heure retenue par défaut. */
enum class Period(val hour: Int, val approx: Boolean, val pmHint: Boolean) {
    MATIN(9, true, false),
    FIN_MATINEE(11, true, false),
    MIDI(12, false, false),
    APRES_MIDI(14, true, true),
    FIN_APRES_MIDI(17, true, true),
    FIN_JOURNEE(18, true, true),
    SOIR(19, true, true),
    NUIT(22, true, true),
}

/** Résultat de l'analyse d'une phrase dictée. */
data class ParseResult(
    /** Ce qu'il faut faire, débarrassé des indications de date (« Faire les courses »). */
    val title: String,
    /** Date comprise (null si aucune). */
    val date: LocalDate?,
    /** Heure comprise (null si aucune). */
    val time: LocalTime?,
    /** L'heure vient d'un moment vague (« ce soir » → 19:00) : à proposer d'ajuster. */
    val timeApproximate: Boolean = false,
    val recurrence: Recurrence = Recurrence.NONE,
    /** « préviens-moi 10 minutes avant » → 10. */
    val remindBeforeMin: Int? = null,
    /** « de 14h à 16h », « pendant 2 heures ». */
    val durationMin: Int? = null,
    /** L'utilisateur a dit explicitement « sans date ». */
    val noDate: Boolean = false,
    /** « toute la journée ». */
    val allDay: Boolean = false,
) {
    val dateTime: LocalDateTime? get() = if (date != null && time != null) LocalDateTime.of(date, time) else null
    val hasWhen: Boolean get() = date != null || time != null
}

/**
 * Analyseur de phrases en français, entièrement hors-ligne.
 *
 * Exemples : « faire les courses demain à 18h », « rappelle-moi d'appeler maman dans 2 heures »,
 * « tous les lundis à 9h réunion », « dentiste le 15 mars à 14h30 », « ce soir sortir les poubelles ».
 */
object FrenchParser {
    fun parse(input: String, now: LocalDateTime = LocalDateTime.now()): ParseResult =
        Parser(input, now.withSecond(0).withNano(0)).run()

    /** Ne garde que la partie « quand » (pour la réponse à « Pour quand ? »). */
    fun parseWhen(input: String, now: LocalDateTime = LocalDateTime.now()): ParseResult = parse(input, now)
}

// ---------------------------------------------------------------------------------------------
// Tokenisation
// ---------------------------------------------------------------------------------------------

private class Tok(val text: String, val norm: String, val start: Int, val end: Int)

private val TOKEN_RE = Regex(
    "aujourd'hui|" +
        "\\d{1,2}[/.]\\d{1,2}(?:[/.]\\d{2,4})?(?!\\d)|" +
        "\\d{1,2}[hH:]\\d{2}(?!\\d)|" +
        "\\d{1,2}[hH](?![\\p{L}\\d])|" +
        "\\d+(?:er|ère|ere|re|ème|eme|e)(?![\\p{L}\\d])|" +
        "\\d+|" +
        "(?:jusqu|lorsqu|puisqu|qu|[ldjmnstcLDJMNSTC])'|" +
        "\\p{L}+(?:-\\p{L}+)*|" +
        "\\S",
    RegexOption.IGNORE_CASE,
)

private val MARKS_RE = Regex("\\p{Mn}+")

internal fun normalizeFr(s: String): String {
    val lower = s.lowercase(Locale.FRENCH).replace('’', '\'').replace("œ", "oe").replace("æ", "ae")
    return MARKS_RE.replace(Normalizer.normalize(lower, Normalizer.Form.NFD), "")
}

private val HM_RE = Regex("^(\\d{1,2})[h:](\\d{2})?$")
private val DATE_RE = Regex("^(\\d{1,2})[/.](\\d{1,2})(?:[/.](\\d{2,4}))?$")
private val ORDINAL_RE = Regex("^(\\d+)(?:er|ere|re|eme|e)?$")

private val UNITS = mapOf(
    "zero" to 0, "un" to 1, "une" to 1, "deux" to 2, "trois" to 3, "quatre" to 4, "cinq" to 5,
    "six" to 6, "sept" to 7, "huit" to 8, "neuf" to 9, "dix" to 10, "onze" to 11, "douze" to 12,
    "treize" to 13, "quatorze" to 14, "quinze" to 15, "seize" to 16,
)
private val TENS = mapOf("vingt" to 20, "trente" to 30, "quarante" to 40, "cinquante" to 50, "soixante" to 60)

internal fun wordNumber(s: String): Int? {
    s.toIntOrNull()?.let { return it }
    UNITS[s]?.let { return it }
    TENS[s]?.let { return it }
    val parts = s.split('-').filter { it.isNotEmpty() && it != "et" }
    if (parts.size == 2) {
        val (a, b) = parts
        val u = UNITS[b]
        if (a == "dix" && u != null && u in 7..9) return 10 + u
        val t = TENS[a]
        if (t != null && u != null && u in 1..9) return t + u
        if (a == "soixante" && b == "dix") return 70
    }
    return null
}

private val WEEKDAYS = mapOf(
    "lundi" to DayOfWeek.MONDAY, "mardi" to DayOfWeek.TUESDAY, "mercredi" to DayOfWeek.WEDNESDAY,
    "jeudi" to DayOfWeek.THURSDAY, "vendredi" to DayOfWeek.FRIDAY, "samedi" to DayOfWeek.SATURDAY,
    "dimanche" to DayOfWeek.SUNDAY,
)
private val WEEKDAYS_PLURAL = WEEKDAYS.mapKeys { it.key + "s" }

private val MONTHS = mapOf(
    "janvier" to 1, "janv" to 1, "fevrier" to 2, "fevr" to 2, "fev" to 2, "mars" to 3, "avril" to 4, "avr" to 4,
    "mai" to 5, "juin" to 6, "juillet" to 7, "juil" to 7, "aout" to 8, "septembre" to 9, "sept" to 9,
    "octobre" to 10, "oct" to 10, "novembre" to 11, "nov" to 11, "decembre" to 12, "dec" to 12,
)

private val MIN_UNITS = arrayOf("minute", "minutes", "min", "mins", "mn")
private val HOUR_UNITS = arrayOf("heure", "heures", "h")
private val DAY_UNITS = arrayOf("jour", "jours")
private val WEEK_UNITS = arrayOf("semaine", "semaines")
private val MONTH_UNITS = arrayOf("mois")
private val YEAR_UNITS = arrayOf("an", "ans", "annee", "annees")
private val QUANTITY_NOUNS = setOf(
    "jour", "jours", "semaine", "semaines", "mois", "an", "ans", "annee", "annees", "heure", "heures", "h",
    "minute", "minutes", "min", "fois", "euro", "euros", "€", "personne", "personnes", "kilo", "kilos", "kg",
    "km", "litre", "litres", "%",
)

private enum class Qual { AM, PM, NIGHT }

private class Dur(val minutes: Long = 0, val days: Long = 0, val months: Long = 0)

private class TimeCore(val h: Int, val m: Int, val end: Int)

// ---------------------------------------------------------------------------------------------
// Analyse
// ---------------------------------------------------------------------------------------------

private class Parser(input: String, private val now: LocalDateTime) {
    private val text = input.replace('’', '\'').replace('‘', '\'').replace('`', '\'')
    private val toks: List<Tok> = TOKEN_RE.findAll(text)
        .map { Tok(it.value, normalizeFr(it.value), it.range.first, it.range.last + 1) }
        .toList()
    private val used = BooleanArray(toks.size)

    // Informations collectées
    private var relMinutes: Long? = null
    private var relDays: Long? = null
    private var relMonths: Long? = null
    private var dayOffset: Long? = null
    private var fixedDate: LocalDate? = null
    private var weekday: DayOfWeek? = null
    private var weekdayMode = 0 // 0 : prochain, 1 : « ce lundi » (aujourd'hui possible), 2 : « en huit »
    private var expDay: Int? = null
    private var expMonth: Int? = null
    private var expYear: Int? = null
    private var hour: Int? = null
    private var minute = 0
    private var qualifier: Qual? = null
    private var endHour: Int? = null
    private var endMinute = 0
    private var period: Period? = null
    private var periodToday = false
    private var durationMin: Int? = null
    private var remindBefore: Int? = null
    private var recurrence = Recurrence.NONE
    private var noDate = false
    private var allDay = false

    // --- Outils ----------------------------------------------------------------------------

    private fun n(i: Int): String = if (i in toks.indices) toks[i].norm else ""
    private fun free(i: Int): Boolean = i in toks.indices && !used[i]
    private fun w(i: Int, vararg words: String): Boolean = free(i) && n(i) in words

    private fun scan(matcher: (Int) -> Int) {
        var i = 0
        while (i < toks.size) {
            if (!used[i]) {
                val end = matcher(i)
                if (end > i) {
                    for (k in i until end) used[k] = true
                    i = end
                    continue
                }
            }
            i++
        }
    }

    /** Nombre en chiffres ou en lettres, éventuellement sur deux ou trois mots. */
    private fun number(i: Int): Pair<Int, Int>? {
        if (!free(i)) return null
        val t = n(i)
        val v = wordNumber(t) ?: return null
        if (t in TENS && free(i + 1)) {
            if (n(i + 1) == "et" && w(i + 2, "un", "une")) return Pair(v + 1, i + 3)
            val u = UNITS[n(i + 1)]
            if (u != null && u in 1..9) return Pair(v + u, i + 2)
        }
        if (t == "dix" && free(i + 1)) {
            val u = UNITS[n(i + 1)]
            if (u != null && u in 7..9) return Pair(10 + u, i + 2)
        }
        return Pair(v, i + 1)
    }

    private fun isQuantityNoun(i: Int) = free(i) && n(i) in QUANTITY_NOUNS

    // --- Durées ----------------------------------------------------------------------------

    private fun duration(j: Int): Pair<Dur, Int>? {
        if (!free(j)) return null
        HM_RE.matchEntire(n(j))?.let { m ->
            if (n(j).contains(':')) return null
            val h = m.groupValues[1].toLong()
            val mm = m.groupValues[2].ifEmpty { "0" }.toLong()
            return Pair(Dur(minutes = h * 60 + mm), j + 1)
        }
        var k = j
        if (w(k, "un", "une")) k++
        if (w(k, "demi-heure")) return Pair(Dur(minutes = 30), k + 1)
        if (w(k, "demi") && w(k + 1, "heure")) return Pair(Dur(minutes = 30), k + 2)
        if (w(k, "quart") && w(k + 1, "d'") && w(k + 2, "heure")) return Pair(Dur(minutes = 15), k + 3)
        if (w(j, "trois") && w(j + 1, "quarts", "quart") && w(j + 2, "d'") && w(j + 3, "heure")) {
            return Pair(Dur(minutes = 45), j + 4)
        }
        val (v, e) = number(j) ?: return null
        val value = v.toLong()
        return when {
            w(e, *MIN_UNITS) -> Pair(Dur(minutes = value), e + 1)
            w(e, *HOUR_UNITS) -> {
                var mins = value * 60
                var end = e + 1
                if (w(end, "et") && w(end + 1, "demie", "demi")) {
                    mins += 30; end += 2
                } else if (w(end, "et") && w(end + 1, "quart")) {
                    mins += 15; end += 2
                } else {
                    val extra = number(end)
                    if (extra != null && extra.first in 1..59 && !isQuantityNoun(extra.second)) {
                        mins += extra.first
                        end = extra.second
                    } else if (extra != null && extra.first in 1..59 && w(extra.second, *MIN_UNITS)) {
                        mins += extra.first
                        end = extra.second + 1
                    }
                }
                Pair(Dur(minutes = mins), end)
            }
            w(e, *DAY_UNITS) -> Pair(Dur(days = value), e + 1)
            w(e, *WEEK_UNITS) -> Pair(Dur(days = 7 * value), e + 1)
            w(e, *MONTH_UNITS) -> Pair(Dur(months = value), e + 1)
            w(e, *YEAR_UNITS) -> Pair(Dur(months = 12 * value), e + 1)
            else -> null
        }
    }

    // --- Heures ----------------------------------------------------------------------------

    private fun timeCore(i: Int): TimeCore? {
        if (!free(i)) return null
        val t = n(i)
        HM_RE.matchEntire(t)?.let { m ->
            val h = m.groupValues[1].toInt()
            val mm = m.groupValues[2].ifEmpty { null }?.toInt()
            if (h > 24 || (mm != null && mm > 59)) return null
            return if (mm == null) minutesAfterHour(h, i + 1) else TimeCore(h, mm, i + 1)
        }
        if (t == "midi") return minutesAfterHour(12, i + 1)
        if (t == "minuit") return minutesAfterHour(0, i + 1)
        val (v, e) = number(i) ?: return null
        if (v > 24) return null
        if (w(e, *HOUR_UNITS)) return minutesAfterHour(v, e + 1)
        return null
    }

    private fun minutesAfterHour(h: Int, j: Int): TimeCore {
        if (w(j, "et") && w(j + 1, "demie", "demi")) return TimeCore(h, 30, j + 2)
        if (w(j, "et") && w(j + 1, "quart")) return TimeCore(h, 15, j + 2)
        if (w(j, "moins") && w(j + 1, "le") && w(j + 2, "quart")) return TimeCore((h + 23) % 24, 45, j + 3)
        if (w(j, "moins") && w(j + 1, "quart")) return TimeCore((h + 23) % 24, 45, j + 2)
        if (w(j, "moins")) {
            val x = number(j + 1)
            if (x != null && x.first in 1..30) {
                val end = if (w(x.second, *MIN_UNITS)) x.second + 1 else x.second
                return TimeCore((h + 23) % 24, 60 - x.first, end)
            }
        }
        val x = number(j)
        if (x != null && x.first in 0..59 && !w(x.second, *HOUR_UNITS) && n(x.second) !in MONTHS) {
            if (w(x.second, *MIN_UNITS)) return TimeCore(h, x.first, x.second + 1)
            if (!isQuantityNoun(x.second)) return TimeCore(h, x.first, x.second)
        }
        return TimeCore(h, 0, j)
    }

    private fun qualifierAt(j: Int): Pair<Qual, Int>? = when {
        w(j, "du") && w(j + 1, "matin") -> Pair(Qual.AM, j + 2)
        w(j, "du") && w(j + 1, "soir") -> Pair(Qual.PM, j + 2)
        w(j, "de") && w(j + 1, "l'") && w(j + 2, "apres-midi", "aprem") -> Pair(Qual.PM, j + 3)
        w(j, "de") && w(j + 1, "l'") && w(j + 2, "apres") && w(j + 3, "midi") -> Pair(Qual.PM, j + 4)
        w(j, "de") && w(j + 1, "la") && w(j + 2, "nuit") -> Pair(Qual.NIGHT, j + 3)
        else -> null
    }

    private fun tryTime(i: Int): Int {
        var j = i
        var isRange = false
        when {
            w(j, "a", "vers", "pour", "des", "avant", "sur", "de") && timeCore(j + 1) != null -> {
                if (n(j) == "de") isRange = true
                j += 1
            }
            w(j, "entre") && timeCore(j + 1) != null -> { isRange = true; j += 1 }
            w(j, "aux") && w(j + 1, "alentours") && w(j + 2, "de") && timeCore(j + 3) != null -> j += 3
            w(j, "autour") && w(j + 1, "de") && timeCore(j + 2) != null -> j += 2
            w(j, "jusqu'") && w(j + 1, "a") && timeCore(j + 2) != null && hour != null -> {
                val tc = timeCore(j + 2)!!
                endHour = tc.h; endMinute = tc.m
                return tc.end
            }
        }
        val tc = timeCore(j) ?: return -1
        var end = tc.end
        var q: Qual? = null
        qualifierAt(end)?.let { q = it.first; end = it.second }
        if (w(end, "pile", "precise", "precises")) end++
        // Plage horaire : « de 14h à 16h », « entre 14h et 16h », « 14h-16h »
        if (w(end, "a", "et", "-") || (isRange && w(end, "a", "et"))) {
            val tc2 = timeCore(end + 1)
            if (tc2 != null) {
                endHour = tc2.h; endMinute = tc2.m
                end = tc2.end
                qualifierAt(end)?.let { if (q == null) q = it.first; end = it.second }
            }
        }
        hour = tc.h
        minute = tc.m
        if (q != null) qualifier = q
        return end
    }

    // --- Moments de la journée ---------------------------------------------------------------

    private fun periodWord(j: Int): Pair<Period, Int>? = when {
        w(j, "matin", "matinee") -> Pair(Period.MATIN, j + 1)
        w(j, "midi") -> Pair(Period.MIDI, j + 1)
        w(j, "apres-midi", "aprem") -> Pair(Period.APRES_MIDI, j + 1)
        w(j, "apres") && w(j + 1, "midi") -> Pair(Period.APRES_MIDI, j + 2)
        w(j, "soir", "soiree") -> Pair(Period.SOIR, j + 1)
        w(j, "nuit") -> Pair(Period.NUIT, j + 1)
        w(j, "fin") && w(j + 1, "de") && w(j + 2, "matinee") -> Pair(Period.FIN_MATINEE, j + 3)
        w(j, "fin") && w(j + 1, "d'") && w(j + 2, "apres-midi", "aprem") -> Pair(Period.FIN_APRES_MIDI, j + 3)
        w(j, "fin") && w(j + 1, "de") && w(j + 2, "l'") && w(j + 3, "apres-midi") -> Pair(Period.FIN_APRES_MIDI, j + 4)
        w(j, "fin") && w(j + 1, "de") && w(j + 2, "journee") -> Pair(Period.FIN_JOURNEE, j + 3)
        w(j, "debut") && w(j + 1, "de") && w(j + 2, "matinee") -> Pair(Period.MATIN, j + 3)
        w(j, "debut") && w(j + 1, "d'") && w(j + 2, "apres-midi", "aprem") -> Pair(Period.APRES_MIDI, j + 3)
        w(j, "debut") && w(j + 1, "de") && w(j + 2, "soiree") -> Pair(Period.SOIR, j + 3)
        w(j, "milieu") && w(j + 1, "de") && w(j + 2, "journee") -> Pair(Period.MIDI, j + 3)
        else -> null
    }

    /** « ce soir », « cet après-midi », « dans la matinée », « en fin de journée »… */
    private fun tryPeriodWithDeterminer(i: Int): Int {
        var j = i
        var today = false
        when {
            w(j, "ce", "cet", "cette") -> { today = true; j++ }
            w(j, "dans") && w(j + 1, "la", "l'") -> j += 2
            w(j, "en") -> j++
            else -> return -1
        }
        val (p, end) = periodWord(j) ?: return -1
        if (period == null || today) period = p
        if (today) periodToday = true
        return end
    }

    /** « matin », « le soir », « l'après-midi » (après un jour : « demain matin »). */
    private fun tryPeriodBare(i: Int): Int {
        if (period != null) return -1
        var j = i
        if (w(j, "le", "la", "l'", "au")) j++
        val (p, end) = periodWord(j) ?: return -1
        period = p
        return end
    }

    // --- Jours -------------------------------------------------------------------------------

    private fun weekendAt(j: Int): Int = when {
        w(j, "week-end", "weekend", "week-ends", "weekends") -> j + 1
        w(j, "week") && w(j + 1, "end", "ends") -> j + 2
        else -> -1
    }

    private fun tryDayWord(i: Int): Int {
        val today = now.toLocalDate()
        when {
            w(i, "aujourd'hui", "aujourdhui") -> { dayOffset = 0; return i + 1 }
            w(i, "apres-demain") -> { dayOffset = 2; return i + 1 }
            w(i, "apres") && w(i + 1, "demain") -> { dayOffset = 2; return i + 2 }
            w(i, "demain") -> { dayOffset = 1; return i + 1 }
            w(i, "ce", "cette") && weekendAt(i + 1) > 0 -> {
                fixedDate = upcomingSaturday(today)
                return weekendAt(i + 1)
            }
            w(i, "le") && weekendAt(i + 1) > 0 && w(weekendAt(i + 1), "prochain") -> {
                fixedDate = upcomingSaturday(today).plusWeeks(1)
                return weekendAt(i + 1) + 1
            }
            w(i, "le") && weekendAt(i + 1) > 0 -> {
                fixedDate = upcomingSaturday(today)
                return weekendAt(i + 1)
            }
            w(i, "la") && w(i + 1, "semaine") && w(i + 2, "prochaine") -> {
                fixedDate = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
                return i + 3
            }
            w(i, "le") && w(i + 1, "mois") && w(i + 2, "prochain") -> {
                fixedDate = today.plusMonths(1).withDayOfMonth(1)
                return i + 3
            }
            w(i, "dans") && w(i + 1, "la") && w(i + 2, "journee") -> { dayOffset = 0; return i + 3 }
            w(i, "toute") && w(i + 1, "la") && w(i + 2, "journee") -> { allDay = true; return i + 3 }
            w(i, "sans", "aucune") && w(i + 1, "date", "heure", "echeance") -> { noDate = true; return i + 2 }
            w(i, "pas") && w(i + 1, "de") && w(i + 2, "date", "heure", "echeance") -> { noDate = true; return i + 3 }
            w(i, "n'importe") && w(i + 1, "quand") -> { noDate = true; return i + 2 }
            w(i, "peu") && w(i + 1, "importe") -> { noDate = true; return i + 2 }
        }
        return -1
    }

    private fun upcomingSaturday(today: LocalDate): LocalDate = when (today.dayOfWeek) {
        DayOfWeek.SATURDAY, DayOfWeek.SUNDAY -> today
        else -> today.with(TemporalAdjusters.next(DayOfWeek.SATURDAY))
    }

    /** « le 15 », « le 1er mars », « 15 mars 2027 », « le lundi 15 décembre », « 15/03 ». */
    private fun tryDate(i: Int): Int {
        var j = i
        var hadArticle = false
        if (w(j, "le", "du", "au")) { j++; hadArticle = true }
        var hadWeekday = false
        if (free(j) && WEEKDAYS.containsKey(n(j))) { j++; hadWeekday = true }
        if (!free(j)) return -1
        DATE_RE.matchEntire(n(j))?.let { m ->
            val d = m.groupValues[1].toInt()
            val mo = m.groupValues[2].toInt()
            val y = m.groupValues[3].ifEmpty { null }?.toInt()
            if (d !in 1..31 || mo !in 1..12) return -1
            expDay = d; expMonth = mo
            expYear = y?.let { if (it < 100) 2000 + it else it }
            return j + 1
        }
        val dayAndEnd: Pair<Int, Int> = ORDINAL_RE.matchEntire(n(j))?.let { Pair(it.groupValues[1].toInt(), j + 1) }
            ?: if (w(j, "premier", "premiere")) Pair(1, j + 1) else number(j) ?: return -1
        val (day, afterDay) = dayAndEnd
        if (day !in 1..31) return -1
        var k = afterDay
        val month = if (free(k)) MONTHS[n(k)] else null
        if (month != null) {
            k++
            var year: Int? = null
            if (free(k)) n(k).toIntOrNull()?.let { if (it in 2000..2100) { year = it; k++ } }
            expDay = day; expMonth = month; expYear = year
            return k
        }
        // Sans mois : il faut « le » ou un jour de semaine, et pas « le 3 jours… »
        if (!hadArticle && !hadWeekday) return -1
        if (isQuantityNoun(k) || w(j, "un", "une", "premier", "premiere")) return -1
        if (n(j).toIntOrNull() == null && ORDINAL_RE.matchEntire(n(j)) == null) return -1
        expDay = day; expMonth = null; expYear = null
        return k
    }

    /** « lundi », « mardi prochain », « ce jeudi », « vendredi en huit ». */
    private fun tryWeekday(i: Int): Int {
        var j = i
        var mode = 0
        if (w(j, "ce", "cette")) { mode = 1; j++ } else if (w(j, "le", "d'ici")) j++
        if (!free(j)) return -1
        val wd = WEEKDAYS[n(j)] ?: return -1
        j++
        when {
            w(j, "prochain", "prochaine") -> { mode = 0; j++ }
            w(j, "qui") && w(j + 1, "vient") -> j += 2
            w(j, "en") && w(j + 1, "huit") -> { mode = 2; j += 2 }
            w(j, "d'") && w(j + 1, "apres") -> { mode = 2; j += 2 }
        }
        weekday = wd
        weekdayMode = mode
        return j
    }

    // --- « dans 2 heures », « d'ici 10 minutes » --------------------------------------------

    private fun tryRelative(i: Int): Int {
        val j = when {
            w(i, "dans") -> i + 1
            w(i, "d'") && w(i + 1, "ici") -> i + 2
            else -> return -1
        }
        val (d, end) = duration(j) ?: return -1
        if (w(end, "avant", "plus")) return -1
        if (d.minutes > 0) relMinutes = d.minutes
        if (d.days > 0) relDays = d.days
        if (d.months > 0) relMonths = d.months
        return end
    }

    /** « pendant 2 heures ». */
    private fun tryDuration(i: Int): Int {
        if (!w(i, "pendant", "durant")) return -1
        val (d, end) = duration(i + 1) ?: return -1
        if (d.minutes <= 0) return -1
        durationMin = d.minutes.toInt()
        return end
    }

    /** « préviens-moi 10 minutes avant », « une heure avant », « la veille ». */
    private fun tryOffset(i: Int): Int {
        var j = i
        if (w(j, "et")) j++
        when {
            w(j, "rappelle-moi", "previens-moi", "alerte-moi", "notifie-moi", "rappelez-moi", "prevenez-moi") -> j++
            w(j, "rappelle", "previens", "alerte") && w(j + 1, "moi") -> j += 2
            w(j, "me") && w(j + 1, "prevenir", "rappeler", "avertir", "alerter") -> j += 2
            w(j, "prevenir", "avertir", "alerter", "rappeler", "sonner", "avertis-moi", "avertissez-moi") -> j++
            w(j, "avec") && w(j + 1, "un") && w(j + 2, "rappel") -> j += 3
        }
        if (w(j, "la") && w(j + 1, "veille")) {
            remindBefore = 24 * 60
            var e = j + 2
            if (w(e, "au") && w(e + 1, "soir")) e += 2
            return e
        }
        val (d, end) = duration(j) ?: return -1
        if (!w(end, "avant")) return -1
        val mins = d.minutes + d.days * 24 * 60
        if (mins <= 0) return -1
        remindBefore = mins.toInt()
        return end + 1
    }

    // --- Répétitions -------------------------------------------------------------------------

    private fun weekdayListAt(j0: Int): Pair<Int, Int>? {
        var j = j0
        var mask = 0
        while (true) {
            if (!free(j)) break
            val d = WEEKDAYS_PLURAL[n(j)] ?: WEEKDAYS[n(j)] ?: break
            mask = mask or Recurrence.maskOf(d)
            j++
            if (w(j, "et", ",")) {
                var k = j + 1
                if (w(k, "les", "le")) k++
                if (free(k) && (WEEKDAYS_PLURAL.containsKey(n(k)) || WEEKDAYS.containsKey(n(k)))) {
                    j = k
                    continue
                }
            }
            break
        }
        return if (mask == 0) null else Pair(mask, j)
    }

    private fun periodPluralAt(j: Int): Pair<Period, Int>? = when {
        w(j, "matins", "matin") -> Pair(Period.MATIN, j + 1)
        w(j, "midis", "midi") -> Pair(Period.MIDI, j + 1)
        w(j, "soirs", "soir") -> Pair(Period.SOIR, j + 1)
        w(j, "nuits", "nuit") -> Pair(Period.NUIT, j + 1)
        w(j, "apres-midi", "aprems") -> Pair(Period.APRES_MIDI, j + 1)
        else -> null
    }

    private fun tryRecurrence(i: Int): Int {
        // Formes figées
        when {
            w(i, "un") && w(i + 1, "jour") && w(i + 2, "sur") && w(i + 3, "deux", "2") -> {
                recurrence = Recurrence(Freq.DAILY, interval = 2); return i + 4
            }
            w(i, "une") && w(i + 1, "semaine") && w(i + 2, "sur") && w(i + 3, "deux", "2") -> {
                recurrence = Recurrence(Freq.WEEKLY, interval = 2); return i + 4
            }
            w(i, "en") && w(i + 1, "semaine") -> {
                recurrence = Recurrence(Freq.WEEKLY, days = Recurrence.WEEKDAYS_MASK); return i + 2
            }
            w(i, "du") && w(i + 1, "lundi") && w(i + 2, "au") && w(i + 3, "vendredi") -> {
                recurrence = Recurrence(Freq.WEEKLY, days = Recurrence.WEEKDAYS_MASK); return i + 4
            }
            w(i, "les") && w(i + 1, "jours") && w(i + 2, "de") && w(i + 3, "semaine") -> {
                recurrence = Recurrence(Freq.WEEKLY, days = Recurrence.WEEKDAYS_MASK); return i + 4
            }
            w(i, "les") && w(i + 1, "jours") && w(i + 2, "ouvres", "ouvrables") -> {
                recurrence = Recurrence(Freq.WEEKLY, days = Recurrence.WEEKDAYS_MASK); return i + 3
            }
            w(i, "une") && w(i + 1, "fois") && w(i + 2, "par") -> {
                val f = when {
                    w(i + 3, "jour") -> Freq.DAILY
                    w(i + 3, "semaine") -> Freq.WEEKLY
                    w(i + 3, "mois") -> Freq.MONTHLY
                    w(i + 3, "an") -> Freq.YEARLY
                    else -> return -1
                }
                recurrence = Recurrence(f); return i + 4
            }
            w(i, "quotidiennement") -> { recurrence = Recurrence(Freq.DAILY); return i + 1 }
            w(i, "hebdomadairement") -> { recurrence = Recurrence(Freq.WEEKLY); return i + 1 }
            w(i, "mensuellement") -> { recurrence = Recurrence(Freq.MONTHLY); return i + 1 }
            w(i, "annuellement") -> { recurrence = Recurrence(Freq.YEARLY); return i + 1 }
        }
        // « le 15 de chaque mois », « le 1er de tous les mois »
        if (w(i, "le")) {
            val day = ORDINAL_RE.matchEntire(n(i + 1))?.groupValues?.get(1)?.toInt()
                ?: if (w(i + 1, "premier")) 1 else null
            if (day != null && day in 1..31 && free(i + 1)) {
                if (w(i + 2, "de") && w(i + 3, "chaque") && w(i + 4, "mois")) {
                    recurrence = Recurrence(Freq.MONTHLY, monthDay = day); return i + 5
                }
                if (w(i + 2, "de") && w(i + 3, "tous") && w(i + 4, "les") && w(i + 5, "mois")) {
                    recurrence = Recurrence(Freq.MONTHLY, monthDay = day); return i + 6
                }
            }
        }
        // « les lundis », « les week-ends »
        if (w(i, "les")) {
            weekdayListAt(i + 1)?.let { (mask, e) ->
                if (free(i + 1) && WEEKDAYS_PLURAL.containsKey(n(i + 1))) {
                    recurrence = Recurrence(Freq.WEEKLY, days = mask)
                    var end = e
                    periodPluralAt(end)?.let { (p, pe) -> period = p; end = pe }
                    return end
                }
            }
            if (w(i + 1, "week-ends", "weekends")) {
                recurrence = Recurrence(Freq.WEEKLY, days = Recurrence.WEEKEND_MASK); return i + 2
            }
        }
        // « tous les … », « toutes les … », « chaque … »
        val j = when {
            w(i, "tous", "toutes") && w(i + 1, "les") -> i + 2
            w(i, "chaque") -> i + 1
            else -> return -1
        }
        // tous les 2 jours / toutes les 3 semaines / tous les 15 jours / tous les 15 du mois
        number(j)?.let { (v, e) ->
            if (v >= 1) {
                when {
                    w(e, *DAY_UNITS) -> {
                        recurrence = when (v) {
                            15, 14 -> Recurrence(Freq.WEEKLY, interval = 2)
                            8, 7 -> Recurrence(Freq.WEEKLY)
                            else -> Recurrence(Freq.DAILY, interval = v)
                        }
                        return e + 1
                    }
                    w(e, *WEEK_UNITS) -> { recurrence = Recurrence(Freq.WEEKLY, interval = v); return e + 1 }
                    w(e, *MONTH_UNITS) -> { recurrence = Recurrence(Freq.MONTHLY, interval = v); return e + 1 }
                    w(e, *YEAR_UNITS) -> { recurrence = Recurrence(Freq.YEARLY, interval = v); return e + 1 }
                    w(e, "du") && w(e + 1, "mois") && v in 1..31 -> {
                        recurrence = Recurrence(Freq.MONTHLY, monthDay = v); return e + 2
                    }
                }
            }
        }
        if (w(j, "jours", "jour")) {
            if (w(j + 1, "de") && w(j + 2, "la") && w(j + 3, "semaine")) {
                recurrence = Recurrence(Freq.WEEKLY, days = Recurrence.WEEKDAYS_MASK); return j + 4
            }
            if (w(j + 1, "ouvres", "ouvrables")) {
                recurrence = Recurrence(Freq.WEEKLY, days = Recurrence.WEEKDAYS_MASK); return j + 2
            }
            recurrence = Recurrence(Freq.DAILY); return j + 1
        }
        periodPluralAt(j)?.let { (p, e) ->
            recurrence = Recurrence(Freq.DAILY)
            period = p
            return e
        }
        if (w(j, "semaines", "semaine")) { recurrence = Recurrence(Freq.WEEKLY); return j + 1 }
        if (w(j, "mois")) { recurrence = Recurrence(Freq.MONTHLY); return j + 1 }
        if (w(j, "ans", "annees", "annee", "an")) { recurrence = Recurrence(Freq.YEARLY); return j + 1 }
        if (weekendAt(j) > 0) {
            recurrence = Recurrence(Freq.WEEKLY, days = Recurrence.WEEKEND_MASK); return weekendAt(j)
        }
        weekdayListAt(j)?.let { (mask, e) ->
            recurrence = Recurrence(Freq.WEEKLY, days = mask)
            var end = e
            periodPluralAt(end)?.let { (p, pe) -> period = p; end = pe }
            return end
        }
        return -1
    }

    // --- Titre -------------------------------------------------------------------------------

    private val leadingCommands: List<List<String>> = listOf(
        listOf("peux-tu", "me", "rappeler"), listOf("peux", "tu", "me", "rappeler"),
        listOf("tu", "peux", "me", "rappeler"), listOf("pourrais-tu", "me", "rappeler"),
        listOf("rappelle-moi"), listOf("rappelles-moi"), listOf("rappelez-moi"), listOf("rappelle", "moi"),
        listOf("rapelle-moi"), listOf("rappel-moi"), listOf("previens-moi"), listOf("previens", "moi"),
        listOf("n'", "oublie", "pas"), listOf("ne", "pas", "oublier"), listOf("oublie", "pas"), listOf("noublie", "pas"),
        listOf("pense", "a"), listOf("penser", "a"), listOf("pense", "bien", "a"),
        listOf("ajoute", "un", "rappel"), listOf("ajouter", "un", "rappel"), listOf("cree", "un", "rappel"),
        listOf("creer", "un", "rappel"), listOf("mets", "un", "rappel"), listOf("mettre", "un", "rappel"),
        listOf("programme", "un", "rappel"), listOf("nouveau", "rappel"), listOf("un", "rappel"),
        listOf("ajoute", "une", "tache"), listOf("nouvelle", "tache"), listOf("une", "tache"),
    )

    /** Formules suivies d'un infinitif : « je dois appeler… » → « Appeler… ». */
    private val infinitiveCommands: List<List<String>> = listOf(
        listOf("il", "faut"), listOf("faut"), listOf("je", "dois"), listOf("je", "devrais"), listOf("je", "vais"),
        listOf("il", "faudrait"), listOf("rappel"), listOf("ajoute"), listOf("ajouter"), listOf("note"),
        listOf("noter"), listOf("programme"), listOf("planifie"),
    )

    /** « il faut que j'aille… » → « Aller… ». */
    private val subjunctiveCommands: List<List<String>> = listOf(
        listOf("il", "faut", "que", "je"), listOf("il", "faut", "que", "j'"), listOf("faut", "que", "je"),
        listOf("faut", "que", "j'"), listOf("il", "faudrait", "que", "je"), listOf("il", "faudrait", "que", "j'"),
    )

    private val subjunctiveToInfinitive = mapOf(
        "aille" to "aller", "fasse" to "faire", "appelle" to "appeler", "rappelle" to "rappeler",
        "achete" to "acheter", "recupere" to "récupérer", "envoie" to "envoyer", "nettoie" to "nettoyer",
        "paie" to "payer", "paye" to "payer", "prenne" to "prendre", "sorte" to "sortir", "finisse" to "finir",
        "voie" to "voir", "ecrive" to "écrire", "rende" to "rendre", "mette" to "mettre", "reponde" to "répondre",
        "remplisse" to "remplir", "parte" to "partir", "lise" to "lire", "dise" to "dire", "vienne" to "venir",
        "revienne" to "revenir", "attende" to "attendre", "descende" to "descendre", "vende" to "vendre",
        "conduise" to "conduire", "dorme" to "dormir", "boive" to "boire", "choisisse" to "choisir",
        "reflechisse" to "réfléchir", "inscrive" to "inscrire", "promene" to "promener", "leve" to "lever",
        "emmene" to "emmener", "ramene" to "ramener", "jette" to "jeter",
    )

    private fun looksInfinitive(word: String): Boolean =
        word.length >= 4 && (word.endsWith("er") || word.endsWith("ir") || word.endsWith("re") || word.endsWith("oir"))

    private val afterCommand = setOf("de", "d'", "que", "qu'", "pour", "a", ":", ",", "-")

    private fun buildTitle(): String {
        val kept = toks.indices.filter { !used[it] }.toMutableList()
        var replacedFirst: String? = null
        fun nk(idx: Int) = toks[kept[idx]].norm

        // Mots parasites et formules de politesse
        val fillers = setOf("euh", "heu", "hum", "hmm", "bon", "stp", "svp", "ok", "okay", "alors")
        run {
            var p = 0
            while (p < kept.size) {
                val t = nk(p)
                if (t in fillers && (t != "bon" && t != "alors" && t != "ok" && t != "okay" || p == 0)) {
                    kept.removeAt(p); continue
                }
                if (t == "s'" && p + 3 < kept.size && nk(p + 1) == "il" && nk(p + 2) in setOf("te", "vous") &&
                    nk(p + 3) in setOf("plait", "plais")
                ) {
                    repeat(4) { kept.removeAt(p) }
                    continue
                }
                p++
            }
        }
        fun dropLeadingPunct() {
            while (kept.isNotEmpty() && nk(0).length == 1 && !nk(0)[0].isLetterOrDigit()) kept.removeAt(0)
        }
        dropLeadingPunct()
        // Commande en tête de phrase (« rappelle-moi de… »)
        var changed = true
        while (changed && kept.isNotEmpty()) {
            changed = false
            for (cmd in leadingCommands) {
                if (cmd.size <= kept.size && cmd.indices.all { nk(it) == cmd[it] }) {
                    // « note » seul ne doit pas manger un vrai titre d'un seul mot
                    if (cmd.size == 1 && kept.size == 1) continue
                    repeat(cmd.size) { kept.removeAt(0) }
                    while (kept.isNotEmpty() && nk(0) in afterCommand) kept.removeAt(0)
                    dropLeadingPunct()
                    changed = true
                    break
                }
            }
            // « rappel : … », « rappel pour … »
            if (!changed && kept.size >= 2 && nk(0) == "rappel" && nk(1) in afterCommand) {
                kept.removeAt(0)
                while (kept.isNotEmpty() && nk(0) in afterCommand) kept.removeAt(0)
                changed = true
            }
            if (!changed) {
                for (cmd in infinitiveCommands) {
                    if (cmd.size < kept.size && cmd.indices.all { nk(it) == cmd[it] } && looksInfinitive(nk(cmd.size))) {
                        repeat(cmd.size) { kept.removeAt(0) }
                        changed = true
                        break
                    }
                }
            }
            if (!changed) {
                for (cmd in subjunctiveCommands) {
                    if (cmd.size < kept.size && cmd.indices.all { nk(it) == cmd[it] }) {
                        val verb = nk(cmd.size)
                        val inf = subjunctiveToInfinitive[verb]
                            ?: if (verb.endsWith("e") && verb.length >= 4) toks[kept[cmd.size]].text.lowercase(Locale.FRENCH) + "r" else null
                        if (inf != null) {
                            repeat(cmd.size) { kept.removeAt(0) }
                            replacedFirst = inf
                            changed = true
                        }
                        break
                    }
                }
            }
        }
        // Mots orphelins en fin / début de titre après retrait des dates
        val danglingEnd = setOf(
            "a", "au", "aux", "le", "la", "les", "de", "du", "des", "d'", "l'", "pour", "et", "vers", "ce", "cet",
            "cette", "dans", "en", "un", "une", "sur", "jusqu'", "entre", "par", "puis", "dès", "des", "avant",
            "apres", "ou", "mais", "donc", ",", ";", ":", "-", ".", "!", "?", "merci",
        )
        val danglingStart = setOf("et", "puis", "pour", "a", ",", ";", ":", "-", ".", "alors", "donc", "mais", "ou")
        var trimmed = true
        while (trimmed) {
            trimmed = false
            while (kept.isNotEmpty() && nk(kept.size - 1) in danglingEnd) { kept.removeAt(kept.size - 1); trimmed = true }
            while (kept.isNotEmpty() && nk(0) in danglingStart) { kept.removeAt(0); trimmed = true }
        }
        // Reconstitution avec les espaces d'origine
        val sb = StringBuilder()
        var prev = -1
        val firstKept = kept.firstOrNull()
        for (k in kept) {
            val tok = toks[k]
            if (prev >= 0) {
                if (prev == k - 1) sb.append(text, toks[prev].end, tok.start)
                else if (!toks[prev].text.endsWith("'")) sb.append(' ')
            }
            sb.append(if (k == firstKept && replacedFirst != null) replacedFirst else tok.text)
            prev = k
        }
        val s = sb.toString().replace(Regex("\\s+"), " ").replace(" ,", ",").trim()
        return s.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.FRENCH) else it.toString() }
    }

    // --- Résolution ----------------------------------------------------------------------------

    fun run(): ParseResult {
        scan(::tryRecurrence)
        scan(::tryOffset)
        scan(::tryRelative)
        scan(::tryDuration)
        scan(::tryPeriodWithDeterminer)
        scan(::tryDayWord)
        scan(::tryDate)
        scan(::tryWeekday)
        scan(::tryTime)
        scan(::tryPeriodBare)
        val title = buildTitle()
        return resolve(title)
    }

    private fun resolveExplicitDate(today: LocalDate): LocalDate? {
        val d = expDay ?: return null
        val m = expMonth
        val y = expYear
        if (m == null) {
            var base = today.withDayOfMonth(1)
            repeat(13) {
                if (d <= base.lengthOfMonth()) {
                    val c = base.withDayOfMonth(d)
                    if (!c.isBefore(today)) return c
                }
                base = base.plusMonths(1)
            }
            return null
        }
        if (y != null) return runCatching { LocalDate.of(y, m, d) }.getOrNull()
        val c = runCatching { LocalDate.of(today.year, m, d) }.getOrNull()
        if (c != null && !c.isBefore(today)) return c
        return runCatching { LocalDate.of(today.year + 1, m, d) }.getOrNull()
            ?: runCatching { LocalDate.of(today.year + 4, m, d) }.getOrNull()
    }

    private fun resolveWeekday(today: LocalDate): LocalDate {
        val wd = weekday!!
        var diff = ((wd.value - today.dayOfWeek.value) + 7) % 7
        if (diff == 0 && weekdayMode != 1) diff = 7
        if (weekdayMode == 2) diff += 7
        return today.plusDays(diff.toLong())
    }

    private fun adjustHour(h0: Int): Int {
        var h = if (h0 == 24) 0 else h0
        val pm = qualifier == Qual.PM || (qualifier == null && period?.pmHint == true && period != Period.NUIT)
        if (pm && h in 1..11) h += 12
        if ((qualifier == Qual.NIGHT || period == Period.NUIT) && h in 7..11) h += 12
        if (period == Period.MIDI && qualifier == null && h in 1..3) h += 12
        return h
    }

    private fun resolve(title: String): ParseResult {
        val today = now.toLocalDate()
        var date: LocalDate? = null
        var time: LocalTime? = null
        var approx = false

        if (relMinutes != null) {
            val dt = now.plusMinutes(relMinutes!!)
            date = dt.toLocalDate()
            time = dt.toLocalTime()
        } else {
            date = when {
                expDay != null -> resolveExplicitDate(today)
                fixedDate != null -> fixedDate
                weekday != null -> resolveWeekday(today)
                dayOffset != null -> today.plusDays(dayOffset!!)
                relDays != null || relMonths != null -> today.plusDays(relDays ?: 0L).plusMonths(relMonths ?: 0L)
                else -> null
            }
            val h = hour
            if (h != null) {
                val hh = adjustHour(h)
                time = LocalTime.of(hh, minute)
                // « cette nuit à 3h » → le lendemain
                if ((period == Period.NUIT || qualifier == Qual.NIGHT) && hh < 6 && periodToday && date == null) {
                    date = today.plusDays(1)
                }
            } else if (period != null) {
                val p = period!!
                time = LocalTime.of(p.hour, 0)
                approx = p.approx
            }
        }

        // Répétitions : ancrer la première occurrence
        var rec = recurrence
        if (rec.isRecurring && expDay == null && relMinutes == null) {
            val from = date ?: today
            var first = rec.firstOnOrAfter(from)
            if (time != null && first == today && !LocalDateTime.of(first, time).isAfter(now)) {
                first = when (rec.freq) {
                    Freq.DAILY -> today.plusDays(1)
                    else -> rec.firstOnOrAfter(today.plusDays(1))
                }
            }
            date = first
        }

        if (date == null && periodToday) date = today
        if (date == null && time != null) {
            date = today
            if (!LocalDateTime.of(today, time).isAfter(now)) {
                val h = hour
                val canPm = h != null && qualifier == null && period == null && h in 1..7 &&
                    endHour == null && !rec.isRecurring
                if (canPm && LocalDateTime.of(today, time.plusHours(12)).isAfter(now)) {
                    time = time.plusHours(12)
                } else {
                    date = today.plusDays(1)
                }
            }
        } else if (date == today && time != null && approx && !LocalDateTime.of(today, time).isAfter(now)) {
            // « ce soir » dit à 20h30 → dans un moment plutôt qu'au passé
            val soon = now.plusMinutes(45)
            val rounded = soon.withMinute(0).plusMinutes(if (soon.minute == 0) 0L else if (soon.minute <= 30) 30L else 60L)
            if (rounded.toLocalDate() == today) time = rounded.toLocalTime()
        }

        if (rec.freq == Freq.WEEKLY && rec.days == 0) rec = rec.copy(days = Recurrence.maskOf((date ?: today).dayOfWeek))
        if (rec.freq == Freq.MONTHLY && rec.monthDay == 0) rec = rec.copy(monthDay = (date ?: today).dayOfMonth)
        if (rec.isRecurring && date == null) date = today

        var dur = durationMin
        val eh = endHour
        if (eh != null && time != null) {
            var end = LocalTime.of(if (eh == 24) 0 else eh, endMinute)
            if (end.isBefore(time) && eh in 1..11 && end.plusHours(12).isAfter(time)) end = end.plusHours(12)
            var mins = (end.toSecondOfDay() - time.toSecondOfDay()) / 60
            if (mins <= 0) mins += 24 * 60
            dur = mins
        }

        return ParseResult(
            title = title,
            date = date,
            time = time,
            timeApproximate = approx,
            recurrence = rec,
            remindBeforeMin = remindBefore,
            durationMin = dur,
            noDate = noDate && date == null,
            allDay = allDay,
        )
    }
}
