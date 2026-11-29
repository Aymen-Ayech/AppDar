package tn.dartv.data

import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap

/**
 * Rangées de DarTV. Chaque rangée réunit un ou plusieurs groupes du fournisseur
 * (par ex. « Sport arabe » = tous les groupes « AR| … SPORT … »), et ne garde
 * qu'une version de chaque chaîne : la meilleure qualité.
 *
 * Les expressions portent sur les noms normalisés : majuscules, sans accents, et les
 * lettres en exposant (ᴴᴰ, ᴿᴬᵂ…) remises en lettres normales (HD, RAW…).
 */
object Sections {

    enum class Area { FR, AR }
    enum class Theme { GENERAL, SPORT, KIDS, FILMS, NEWS, ENTERTAINMENT, DOCS }

    /**
     * Une source : les groupes dont le nom correspond à [group].
     * Avec [channel], on n'y prend que les chaînes dont le nom correspond (extrait d'un groupe) ;
     * sans, on prend tout le groupe, et ce groupe compte comme « rangé » dans DarTV.
     */
    class Source(group: String, channel: String? = null, exceptGroup: String? = null) {
        private val groupRx = Regex(group)
        private val exceptRx = exceptGroup?.let { Regex(it) }
        val channelRx = channel?.let { Regex(it) }
        val wholeGroup get() = channelRx == null
        fun matchesGroup(normalizedName: String) =
            groupRx.containsMatchIn(normalizedName) && exceptRx?.containsMatchIn(normalizedName) != true
    }

    class Section(val key: String, val title: String, val area: Area, val theme: Theme, val sources: List<Source>)

    /** Ordre de l'accueil. */
    val all: List<Section> = listOf(
        Section("s_fr_general", "Général France", Area.FR, Theme.GENERAL, listOf(
            Source("^FR\\|\\s*GENERAL"),
        )),
        Section("s_fr_sport", "Sport France", Area.FR, Theme.SPORT, listOf(
            Source("^FR\\|\\s*(SPORT|FRANCE SPORT|EURO ?SPORT)"),
            Source("^CA\\|\\s*SPORTS? FR"),
        )),
        Section("s_fr_kids", "Enfants France", Area.FR, Theme.KIDS, listOf(
            Source("^FR\\|\\s*(ENFANTS|KIDS|JEUNESSE)"),
        )),
        Section("s_canal", "Canal+", Area.FR, Theme.GENERAL, listOf(
            Source("^FR\\|\\s*(GENERAL|SPORT|FRANCE SPORT|CINEMA|FRANCE VIP|FRANCE HEVC)", channel = "CANAL\\s*\\+|CANAL PLUS"),
        )),
        Section("s_ar_sport", "Sport arabe", Area.AR, Theme.SPORT, listOf(
            Source("^AR\\|.*SPORT"),
        )),
        Section("s_tn", "Tunisie", Area.AR, Theme.GENERAL, listOf(
            Source("^AR\\|\\s*TUNISIA", exceptGroup = "\\+\\s*\\d+\\s*H"),
        )),
        Section("s_ar_kids", "Enfants arabe", Area.AR, Theme.KIDS, listOf(
            Source("^AR\\|\\s*KIDS"),
            Source("^AR\\|\\s*STC EXCLUSIVE", channel = "SPACETOON"),
            Source("^AR\\|\\s*MBC 4K", channel = "MBC ?3\\b"),
        )),
        Section("s_fr_films", "Films France", Area.FR, Theme.FILMS, listOf(
            Source("^FR\\|\\s*(CINEMA|24/7 BEIN CINEMA)"),
            Source("^CA\\|\\s*CINEMA FR"),
            Source("^FR\\|\\s*GENERAL", channel = "\\bOCS\\b"),
        )),
        Section("s_ar_films", "Films arabe", Area.AR, Theme.FILMS, listOf(
            Source("^AR\\|\\s*(SHAHID\\.? ?CINEMA|NETFLIX MOVIES|CINE 24|ROTANA)"),
            Source("^AR\\|\\s*MBC 4K", channel = "MBC ?(2|MAX|ACTION|BOLLYWOOD)\\b"),
        )),
        Section("s_ar_news", "Info arabe", Area.AR, Theme.NEWS, listOf(
            Source("^AR\\|\\s*NEWS"),
        )),
        Section("s_ar_ent", "Divertissement arabe", Area.AR, Theme.ENTERTAINMENT, listOf(
            Source("^AR\\|\\s*BEIN (ENTERTAINMENT|OD)"),
            Source("^AR\\|\\s*MBC 4K", channel = "MBC ?(1|4|5|DRAMA|MASR)\\b"),
        )),
        Section("s_fr_docs", "Documentaires", Area.FR, Theme.DOCS, listOf(
            Source("^FR\\|\\s*DOCUMENTAIRE"),
        )),
    )

    private val marks = Regex("\\p{Mn}+")
    private val normCache = ConcurrentHashMap<String, String>()

    /** Majuscules, sans accents, exposants remis en lettres normales. */
    fun normalize(s: String): String = normCache.getOrPut(s) {
        Normalizer.normalize(s, Normalizer.Form.NFKD).replace(marks, "").uppercase()
    }

    /** Ce groupe est-il entièrement repris dans une rangée ? (affiché par défaut, absent de « Plus ») */
    fun covers(groupName: String): Boolean {
        val n = normalize(groupName)
        return all.any { s -> s.sources.any { it.wholeGroup && it.matchesGroup(n) } }
    }

    // ---------- Une seule version par chaîne ----------

    private val prefix = Regex("^([A-Z0-9+]{1,5}\\s*){1,2}[:|]\\s*")
    private val quality = Regex(
        "\\b(8K|4K|UHD|FHD|HD|SD|LQ|HQ|HEVC|H ?265|RAW|VIP|PLUS VIP|\\d{2}FPS|\\d{3,4}P|BACKUP|MULTI ?AUDIO|MULTI|LIVE|TV)\\b",
    )
    private val junk = Regex("[^A-Z0-9+&\\p{IsArabic} ]")
    private val spaces = Regex("\\s+")
    private val keyCache = ConcurrentHashMap<String, String>()

    /** Nom sans préfixe pays ni mentions de qualité : « VIP: CANAL+ SPORT 1 ᴴᴰ » → « CANAL+ SPORT 1 ». */
    fun channelKey(name: String): String = keyCache.getOrPut(name) {
        val n = bare(name)
        n.replace(junk, " ").replace(quality, " ").replace(spaces, " ").trim()
    }

    /** Plus c'est haut, meilleure est la qualité. HEVC passe après, car plus lourd à décoder. */
    /** Nom normalisé sans préfixe (« 8K: », « VIP: »…), ballon remis en O (« beIN SP⚽RTS »). */
    private fun bare(name: String): String = normalize(name).replace("⚽", "O").replace(prefix, "")

    private val q4k = Regex("\\b(8K|4K|UHD|2160P|3840P)\\b")
    private val qFhd = Regex("\\b(FHD|1080P)\\b")
    private val qHd = Regex("\\bHD\\b|720P")
    private val qSd = Regex("\\bSD\\b")
    private val qLq = Regex("\\bLQ\\b")
    private val qHevc = Regex("\\b(HEVC|H ?265)\\b")

    private fun tagScore(n: String): Int? = when {
        q4k.containsMatchIn(n) -> 8
        qFhd.containsMatchIn(n) -> 6
        qHd.containsMatchIn(n) -> 4
        qSd.containsMatchIn(n) -> 2
        qLq.containsMatchIn(n) -> 0
        else -> null
    }

    /** Qualité lue dans le nom de la chaîne, sinon dans celui de son groupe (« AR| NEWS LQ »). */
    fun qualityScore(name: String, groupName: String = ""): Int {
        // Sans le préfixe : « 8K: beIN SPORTS 1 SD » est une chaîne SD, pas 8K.
        val n = bare(name)
        val base = tagScore(n) ?: tagScore(normalize(groupName)) ?: 3
        return base - if (qHevc.containsMatchIn(n) || qHevc.containsMatchIn(normalize(groupName))) 1 else 0
    }

    /** Lignes de séparation du fournisseur (« ####### SPORTS FR ####### »). */
    fun isSeparator(name: String): Boolean = name.contains("###") || channelKey(name).isEmpty()

    /**
     * Chaînes d'une rangée, dans l'ordre du fournisseur, une version par chaîne.
     * Les groupes masqués sont ignorés pour les sources « groupe entier » ;
     * les extraits (Canal+, Spacetoon…) sont pris même dans un groupe masqué.
     */
    fun build(
        section: Section,
        categories: List<Category>,
        channelsByCat: Map<String, List<Channel>>,
        hidden: Set<String>,
    ): List<Channel> {
        val out = ArrayList<Channel>()
        val scores = ArrayList<Int>()
        val slot = HashMap<String, Int>()
        for (src in section.sources) {
            for (cat in categories) {
                if (!src.matchesGroup(normalize(cat.name))) continue
                if (src.wholeGroup && cat.id in hidden) continue
                for (ch in channelsByCat[cat.id].orEmpty()) {
                    if (isSeparator(ch.name)) continue
                    if (src.channelRx != null && !src.channelRx.containsMatchIn(normalize(ch.name))) continue
                    val key = channelKey(ch.name)
                    val score = qualityScore(ch.name, cat.name)
                    val at = slot[key]
                    if (at == null) {
                        slot[key] = out.size
                        out += ch
                        scores += score
                    } else if (score > scores[at]) {
                        out[at] = ch
                        scores[at] = score
                    }
                }
            }
        }
        return out
    }
}
