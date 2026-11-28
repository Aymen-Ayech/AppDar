package tn.dartv.data

import java.text.Normalizer

/**
 * Tri automatique des groupes : par défaut on n'affiche que
 * France + Tunisie/arabe, en Info, Sport et Films.
 * Le reste est seulement masqué (récupérable dans « Autres groupes »).
 */
object GroupRules {

    private fun norm(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").uppercase()

    private fun token(words: String) = Regex("(^|[^A-Z])($words)([^A-Z]|$)")

    private val france = token("FR|FRA|FRANCE|FRANCAIS|FRENCH")
    private val arabe = token("TN|TUN|TUNIS\\w*|TUNISIA|AR|ARAB\\w*|MAGHREB|MAGHRE\\w*")
    private val arabeScript = Regex("عرب|تونس")

    private val info = Regex("INFO|NEWS|ACTU|اخبار|أخبار")
    private val sport = Regex("SPORT|BEIN|FOOT|EUROSPORT|رياض")
    private val films = Regex("FILM|CINE|MOVIE|افلام|أفلام")
    private val adult = Regex("XXX|ADULT|\\+18|18\\+|PORN")

    /** 0 = France, 1 = Tunisie/arabe, null = autre */
    fun country(name: String): Int? {
        val n = norm(name)
        return when {
            france.containsMatchIn(n) -> 0
            arabe.containsMatchIn(n) || arabeScript.containsMatchIn(name) -> 1
            else -> null
        }
    }

    /** 0 = Info, 1 = Sport, 2 = Films, null = autre */
    fun topic(name: String): Int? {
        val n = norm(name)
        return when {
            info.containsMatchIn(n) || info.containsMatchIn(name) -> 0
            sport.containsMatchIn(n) || sport.containsMatchIn(name) -> 1
            films.containsMatchIn(n) || films.containsMatchIn(name) -> 2
            else -> null
        }
    }

    fun isAdult(name: String) = adult.containsMatchIn(norm(name))

    fun isDefaultVisible(name: String) =
        !isAdult(name) && country(name) != null && topic(name) != null

    /** Nom lisible : « France · Info » quand on reconnaît pays et thème. */
    fun prettyName(name: String): String {
        val c = when (country(name)) { 0 -> "France"; 1 -> "Tunisie / arabe"; else -> null }
        val t = when (topic(name)) { 0 -> "Info"; 1 -> "Sport"; 2 -> "Films"; else -> null }
        return if (c != null && t != null) "$c · $t" else name
    }

    /** Ordre d'affichage : Info → Sport → Films, France avant Tunisie/arabe. */
    fun rank(name: String): Int {
        val t = topic(name) ?: 9
        val c = country(name) ?: 9
        return t * 10 + c
    }
}
