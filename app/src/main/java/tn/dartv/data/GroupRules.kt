package tn.dartv.data

import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap

/**
 * Tri automatique des groupes : par défaut on n'affiche que
 * France + Tunisie/arabe, en Info, Sport et Films.
 * Le reste est seulement masqué (récupérable dans « Autres groupes »).
 */
object GroupRules {

    private val accents = Regex("\\p{Mn}+")

    private fun norm(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(accents, "").uppercase()

    private fun token(words: String) = Regex("(^|[^A-Z])($words)([^A-Z]|$)")

    private val france = token("FR|FRA|FRANCE|FRANCAIS|FRENCH")
    private val arabe = token("TN|TUN|TUNIS\\w*|TUNISIA|AR|ARAB\\w*|MAGHREB|MAGHRE\\w*")
    private val arabeScript = Regex("عرب|تونس")

    private val infoRx = Regex("INFO|NEWS|ACTU|اخبار|أخبار")
    // « BEIN » seul ne suffit pas : beIN Cinema et beIN Entertainment ne sont pas du sport.
    private val sportRx = Regex("SPORT|FOOT|رياض")
    private val filmsRx = Regex("FILM|CINE|MOVIE|افلام|أفلام")
    private val adultRx = Regex("XXX|ADULT|\\+18|18\\+|PORN")

    /**
     * Classement d'un nom de groupe, calculé une seule fois puis mémorisé :
     * les expressions régulières sont coûteuses sur une petite box et le tri
     * des groupes les appelait des milliers de fois à chaque appui de touche.
     */
    private class Info(val country: Int?, val topic: Int?, val adult: Boolean, val pretty: String)

    private val cache = ConcurrentHashMap<String, Info>()

    private fun classify(name: String): Info = cache.getOrPut(name) {
        val n = norm(name)
        val c = when {
            france.containsMatchIn(n) -> 0
            arabe.containsMatchIn(n) || arabeScript.containsMatchIn(name) -> 1
            else -> null
        }
        val t = when {
            infoRx.containsMatchIn(n) || infoRx.containsMatchIn(name) -> 0
            sportRx.containsMatchIn(n) || sportRx.containsMatchIn(name) -> 1
            filmsRx.containsMatchIn(n) || filmsRx.containsMatchIn(name) -> 2
            else -> null
        }
        val cl = when (c) { 0 -> "France"; 1 -> "Tunisie / arabe"; else -> null }
        val tl = when (t) { 0 -> "Info"; 1 -> "Sport"; 2 -> "Films"; else -> null }
        Info(c, t, adultRx.containsMatchIn(n), if (cl != null && tl != null) "$cl · $tl" else name)
    }

    /** 0 = France, 1 = Tunisie/arabe, null = autre */
    fun country(name: String): Int? = classify(name).country

    /** 0 = Info, 1 = Sport, 2 = Films, null = autre */
    fun topic(name: String): Int? = classify(name).topic

    fun isAdult(name: String) = classify(name).adult

    fun isDefaultVisible(name: String) =
        !isAdult(name) && country(name) != null && topic(name) != null

    /** Nom lisible : « France · Info » quand on reconnaît pays et thème. */
    fun prettyName(name: String): String = classify(name).pretty

    /** Ordre d'affichage : Info → Sport → Films, France avant Tunisie/arabe. */
    fun rank(name: String): Int {
        val i = classify(name)
        return (i.topic ?: 9) * 10 + (i.country ?: 9)
    }
}
