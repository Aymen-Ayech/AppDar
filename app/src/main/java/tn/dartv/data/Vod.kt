package tn.dartv.data

import org.json.JSONArray
import org.json.JSONObject

/** Un film du catalogue du fournisseur (seulement ce qu'il faut pour l'afficher et le lancer). */
data class Movie(
    val id: Int,
    val name: String,
    val icon: String?,
    val rating: Double?,
    val ext: String,
    val added: Long,
    val categoryId: String,
    /** Épisode de série : série, saison et numéro (0 pour un film). */
    val seriesId: Int = 0,
    val season: Int = 0,
    val episode: Int = 0,
) {
    /** « FR - Warrior Kid (2026) » → « Warrior Kid ». */
    val title: String get() = Vod.cleanTitle(name)
    val year: String? get() = Vod.year(name)
}

/** Détails demandés seulement quand on s'arrête sur un film. */
data class MovieInfo(val plot: String, val genre: String, val duration: String, val year: String)

data class MovieRow(val key: String, val title: String, val categoryId: String, val movies: List<Movie>)

/** Film commencé : de quoi l'afficher dans « Reprendre » et repartir au bon endroit. */
data class Resume(val movie: Movie, val positionMs: Long, val durationMs: Long) {
    val fraction: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

object Vod {

    /**
     * Rangées de l'onglet Films, dans l'ordre. Chaque règle prend la première catégorie du
     * fournisseur dont le nom correspond, en évitant les versions 4K / Dolby (lourdes pour la box).
     * Les noms sont comparés normalisés (majuscules, sans accents ni hamza).
     */
    class Rule(val key: String, val title: String, pattern: String, val group: String = "films") {
        val rx = Regex(pattern)
    }

    val rules = listOf(
        Rule("v_new", "Nouveautés", "^FR - (LE )?D[ER]+NIER AJOUT"),
        Rule("v_box", "Box-office", "^FR - BOX OFFICE"),
        Rule("v_excl", "Exclusivités", "^FR - EXCLUSIVIT"),
        Rule("v_tn", "Films tunisiens", "افلام تونسي"),
        Rule("v_ar", "Films arabes récents", "افلام عربية حديث"),
        Rule("v_eg", "Films égyptiens", "افلام مصري"),
        Rule("v_netflix", "Netflix", "^FR - NETFLIX FILMS"),
        Rule("v_comedy", "Comédies", "^FR - COMEDIE"),
        Rule("v_action", "Action", "^FR - ACTION"),
        // Onglet Enfants
        Rule("k_fr", "Films pour enfants", "^FR - ENFANTS", "kids"),
        Rule("k_anim", "Animation", "^FR - ANIMEE", "kids"),
        Rule("k_ar_dub", "Dessins animés en arabe", "افلام اطفال مدبلج", "kids"),
        Rule("k_netflix", "Netflix Kids", "^NETFLIX KIDS", "kids"),
        Rule("k_disney", "Disney+", "^DISNEY\\+ KIDS MOVIES", "kids"),
        Rule("k_ar_sub", "Enfants (arabe sous-titré)", "افلام اطفال مترجم", "kids"),
        // Onglet Séries (catégories de séries du fournisseur)
        Rule("s_fr_new", "Nouveaux épisodes", "^FRANCE DERNIER AJOUT", "series"),
        Rule("s_fr", "Séries françaises", "^FRANCE SERIES", "series"),
        Rule("s_tn", "Séries tunisiennes", "مسلسلات تونسي", "series"),
        Rule("s_ar_now", "En ce moment (arabe)", "يعرض الان عربي", "series"),
        Rule("s_ramadan", "Ramadan : Tunisie, Algérie, Libye", "رمضانك تونسي", "series"),
        Rule("s_tr_dub", "Séries turques (doublées)", "مسلسلات تركية مدبلج", "series"),
        Rule("s_tr_now", "Turques en ce moment (sous-titrées)", "يعرض الان تركي مترجم", "series"),
        Rule("s_eg", "Séries égyptiennes", "مسلسلات مصري", "series"),
        Rule("s_netflix", "Netflix", "^FRANCE NETFLIX", "series"),
        Rule("s_doc", "Documentaires", "^FRANCE DOCUMENTAIRE", "series"),
        // Onglet Enfants : séries
        Rule("ks_fr", "Séries pour enfants", "^FRANCE ENFANTS", "kids_series"),
        Rule("ks_ar", "Dessins animés en arabe (séries)", "مسلسلات اطفال مدبلج", "kids_series"),
        Rule("ks_tn", "Séries enfants tunisiennes", "مسلسلات اطفال تونسي", "kids_series"),
    )

    private val heavy = Regex("4K|3840|DOLBY|HDR|UHD")
    private val adult = Regex("ADULT|XXX|\\+18|18\\+|PORN")

    /** Règle → catégorie du fournisseur, pour les règles qui trouvent une catégorie. */
    fun pick(categories: List<Category>, group: String = "films"): List<Pair<Rule, Category>> = rules.filter { it.group == group }.mapNotNull { r ->
        categories.firstOrNull { c ->
            val n = Sections.normalize(c.name)
            r.rx.containsMatchIn(n) && !heavy.containsMatchIn(n)
        }?.let { r to it }
    }

    /** Catégories à parcourir : françaises, puis arabes, puis le reste ; sans les catégories adultes. */
    fun browseOrder(categories: List<Category>): List<Category> = categories
        .filterNot { adult.containsMatchIn(Sections.normalize(it.name)) }
        .sortedBy { c ->
            val n = Sections.normalize(c.name)
            when {
                n.startsWith("FR") -> 0
                n.contains("افلام") || n.contains("مسلسلات") || n.contains("مسرحي") || n.contains("يعرض") || n.contains("رمضان") -> 1
                else -> 2
            }
        }

    private val prefix = Regex("^\\s*[A-Z0-9]{1,4}(?:-[A-Z0-9]{1,4}){0,2}\\s*[-:|]\\s+")
    private val yearRx = Regex("\\((\\d{4})\\)")
    private val trailing = Regex("\\s*\\((?:\\d{4}|[A-Z]{2})\\)")

    fun cleanTitle(name: String): String =
        name.replace(prefix, "").replace(trailing, "").trim().ifBlank { name.trim() }

    fun year(name: String): String? = yearRx.find(name)?.groupValues?.get(1)

    /** Nouveautés d'abord ; on n'en garde que [limit] pour une rangée. */
    fun newest(movies: List<Movie>, limit: Int): List<Movie> = movies.sortedByDescending { it.added }.take(limit)

    fun parseMovies(raw: String, categoryId: String): List<Movie> {
        val arr = JSONArray(raw)
        val out = ArrayList<Movie>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("stream_id").toDoubleOrNull()?.toInt() ?: continue
            out += Movie(
                id = id,
                name = o.optString("name").trim(),
                icon = o.optString("stream_icon").takeIf { it.startsWith("http") },
                rating = o.optString("rating").toDoubleOrNull()?.takeIf { it > 0 },
                ext = o.optString("container_extension").ifBlank { "mp4" },
                added = o.optString("added").toLongOrNull() ?: 0L,
                categoryId = categoryId,
            )
        }
        return out
    }

    fun parseInfo(raw: String): MovieInfo? {
        val info = runCatching { JSONObject(raw).optJSONObject("info") }.getOrNull() ?: return null
        fun s(k: String) = info.optString(k).takeUnless { it == "null" }.orEmpty().trim()
        return MovieInfo(
            plot = s("plot").ifBlank { s("description") },
            genre = s("genre"),
            duration = s("duration"),
            year = s("releasedate").take(4).ifBlank { s("year") },
        )
    }

    // ---------- Reprise ----------

    fun resumeToJson(list: List<Resume>): String = JSONArray().apply {
        list.forEach { r ->
            put(
                JSONObject()
                    .put("id", r.movie.id).put("name", r.movie.name).put("icon", r.movie.icon ?: "")
                    .put("ext", r.movie.ext).put("cat", r.movie.categoryId)
                    .put("pos", r.positionMs).put("dur", r.durationMs),
            )
        }
    }.toString()

    fun resumeFromJson(raw: String): List<Resume> = runCatching {
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            Resume(
                Movie(o.getInt("id"), o.optString("name"), o.optString("icon").ifBlank { null }, null, o.optString("ext", "mp4"), 0L, o.optString("cat")),
                o.optLong("pos"),
                o.optLong("dur"),
            )
        }
    }.getOrDefault(emptyList())
}
