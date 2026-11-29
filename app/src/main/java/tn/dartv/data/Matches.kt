package tn.dartv.data

import java.util.concurrent.ConcurrentHashMap

/**
 * Matchs du jour, repérés dans le programme TV des chaînes de sport
 * (titres du type « PSG – Marseille », « Ligue 1 : Lens / Lille », « الهلال × النصر »).
 * Aucun service extérieur : marche avec le programme de n'importe quel fournisseur.
 */
object Matches {

    data class Teams(val home: String, val away: String, val competition: String?)

    data class Match(
        val home: String,
        val away: String,
        val competition: String?,
        val start: Long,
        val end: Long,
        /** Chaînes qui le diffusent, dans l'ordre des rangées (France d'abord). */
        val channels: List<Channel>,
    ) {
        fun isLive(now: Long) = now in start until end
    }

    // Autres sports et émissions autour du match (pas un match en direct).
    private val excluded = Regex(
        "\\b(BASKET\\w*|NBA|EUROLEAGUE|EUROCUP|BETCLIC|HAND\\w*|STARLIGUE|RUGBY|TOP 14|TENNIS|NFL|VOLLEY\\w*|HOCKEY|NHL|FORMULE ?1|F1|MOTO ?GP|GOLF|BOXE|UFC|MMA|" +
            "CYCLISME|SNOOKER|DARTS|FLECHETTES|WWE|CATCH|NATATION|ATHLETISME|SKI|BIATHLON|CRICKET|BASEBALL|MLB|PADEL|E-?SPORT|" +
            "MAGAZINE|RESUME|RESUMES|REPLAY|HIGHLIGHTS|REDIFFUSION|DIFFERE|AVANT-MATCH|AVANT MATCH|APRES-MATCH|APRES MATCH|DEBRIEF|" +
            "PLATEAU|TALK|JOURNAL|BEST OF|DOCUMENTAIRE)\\b|إعادة|ملخص|كرة السلة|كرة اليد|التنس",
    )
    private val separator = Regex("\\s+(?:/|-|–|—|VS\\.?|V|X|×|CONTRE|ضد)\\s+", RegexOption.IGNORE_CASE)
    private val noise = Regex("(?i)^\\s*(?:\\(?(?:EN )?DIRECT\\b\\)?|LIVE\\b|EXCLU\\w*)\\s*[:\\-–]?\\s*|\\s*[\\(\\[][^)\\]]*[\\)\\]]\\s*$|\\s*[-–]\\s*(?:EN )?DIRECT\\s*$|\\s*\\bLIVE\\s*$")
    private val letter = Regex("\\p{L}")
    private val cache = ConcurrentHashMap<String, Any>()
    private object None

    /** Équipes et compétition lues dans un titre, ou null si ce n'est pas un match. */
    fun parse(title: String, description: String = ""): Teams? {
        val hit = cache.getOrPut(title + "\u0000" + description.take(200)) { doParse(title, description) ?: None }
        return hit as? Teams
    }

    private fun doParse(title: String, description: String): Teams? {
        val norm = Sections.normalize(title)
        if (excluded.containsMatchIn(norm) || excluded.containsMatchIn(Sections.normalize(description.take(200)))) return null
        var t = title.trim()
        repeat(3) { t = t.replace(noise, "").trim() }
        // « Ligue 1 : PSG - Marseille » → compétition avant les deux-points.
        var competition: String? = null
        val colon = t.indexOf(':')
        if (colon in 1 until t.length - 1) {
            competition = t.substring(0, colon).trim()
            t = t.substring(colon + 1).trim()
        }
        val home: String
        val away: String
        val versus = strong.find(t)
        if (versus != null) {
            // « Arsenal vs Manchester City - English Premier League 2026/2027 - Week 1 » (beIN arabe) :
            // « vs » sépare les équipes, les « - » qui suivent donnent la compétition.
            home = t.substring(0, versus.range.first).trim()
            val rest = t.substring(versus.range.last + 1).split(dash)
            away = rest[0].trim()
            if (competition == null && rest.size > 1) competition = rest[1].replace(season, "").trim()
        } else {
            val parts = t.split(separator)
            if (parts.size < 2 || parts.size > 3) return null
            home = parts[0].trim()
            away = parts[1].trim()
            // Un troisième morceau est en général la compétition (« PSG - OM - Ligue 1 »).
            if (parts.size == 3 && competition == null) competition = parts[2].trim()
        }
        if (!looksLikeTeam(home) || !looksLikeTeam(away)) return null
        return Teams(home, away, competition?.takeIf { it.isNotBlank() && it.length <= 40 })
    }

    private val strong = Regex("\\s+(?:VS\\.?|V|X|×|CONTRE|ضد)\\s+", RegexOption.IGNORE_CASE)
    private val dash = Regex("\\s+[-–—]\\s+")
    private val season = Regex("\\s*\\b\\d{4}\\s*/\\s*\\d{2,4}\\b")

    private fun looksLikeTeam(s: String) =
        s.length in 2..32 && letter.containsMatchIn(s) && s.split(' ').size <= 5 && !s.first().isDigit()

    private fun teamKey(t: Teams) = Sections.normalize(t.home).filter { it.isLetterOrDigit() } + "|" +
        Sections.normalize(t.away).filter { it.isLetterOrDigit() }

    /**
     * Matchs pas encore finis qui commencent avant [dayEnd]. Un match diffusé plusieurs fois
     * dans la journée (rediffusion) n'est gardé qu'à sa première diffusion.
     */
    fun collect(programmes: List<Pair<Channel, List<EpgEntry>>>, now: Long, dayEnd: Long): List<Match> {
        class Acc(var teams: Teams, var start: Long, var end: Long, val channels: LinkedHashMap<Int, Channel>, val starts: HashMap<Int, Long>)
        val byKey = LinkedHashMap<String, Acc>()
        for ((ch, list) in programmes) {
            for (e in list) {
                if (e.end <= now || e.start >= dayEnd || e.end - e.start > 5 * 3_600_000L) continue
                val teams = parse(e.title, e.description) ?: continue
                val key = teamKey(teams)
                val acc = byKey[key]
                when {
                    acc == null -> byKey[key] = Acc(teams, e.start, e.end, linkedMapOf(ch.id to ch), hashMapOf(ch.id to e.start))
                    e.start < acc.start - 45 * 60_000L -> {
                        // Diffusion plus tôt : elle devient la référence.
                        acc.start = e.start; acc.end = e.end
                        acc.channels.keys.retainAll { (acc.starts[it] ?: 0L) - e.start < 45 * 60_000L }
                        acc.channels[ch.id] = ch; acc.starts[ch.id] = e.start
                    }
                    e.start <= acc.start + 45 * 60_000L -> {
                        acc.channels.putIfAbsent(ch.id, ch); acc.starts.putIfAbsent(ch.id, e.start)
                        if (acc.teams.competition == null && teams.competition != null) acc.teams = teams
                    }
                }
            }
        }
        return byKey.values
            .map { Match(it.teams.home, it.teams.away, it.teams.competition, it.start, it.end, it.channels.values.toList()) }
            .sortedWith(compareBy({ !it.isLive(now) }, { it.start }))
    }

}
