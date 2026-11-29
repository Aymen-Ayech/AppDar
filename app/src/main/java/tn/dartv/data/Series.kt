package tn.dartv.data

import org.json.JSONArray
import org.json.JSONObject

/** Une série du catalogue (la liste donne déjà résumé, genre et année : pas d'appel en plus). */
data class Series(
    val id: Int,
    val name: String,
    val cover: String?,
    val rating: Double?,
    val modified: Long,
    val categoryId: String,
    val plot: String = "",
    val genre: String = "",
    val year: String? = null,
) {
    val title: String get() = Vod.cleanTitle(name)
}

data class Episode(
    val id: Int,
    val season: Int,
    val num: Int,
    val title: String,
    val ext: String,
    val duration: String,
    val plot: String,
    val image: String?,
)

data class SeriesRow(val key: String, val title: String, val categoryId: String, val items: List<Series>)

/** Où on en est dans une série : dernier épisode regardé et position. */
data class SeriesResume(val series: Series, val episodeId: Int, val season: Int, val episode: Int, val positionMs: Long, val durationMs: Long) {
    val fraction: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

object SeriesData {

    fun parseList(raw: String, categoryId: String): List<Series> {
        val arr = JSONArray(raw)
        val out = ArrayList<Series>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("series_id").toDoubleOrNull()?.toInt() ?: continue
            fun s(k: String) = o.optString(k).takeUnless { it == "null" }.orEmpty().trim()
            out += Series(
                id = id,
                name = s("name"),
                cover = s("cover").takeIf { it.startsWith("http") },
                rating = s("rating").toDoubleOrNull()?.takeIf { it > 0 },
                modified = s("last_modified").toLongOrNull() ?: 0L,
                categoryId = categoryId,
                plot = s("plot"),
                genre = s("genre"),
                year = (s("releaseDate").ifBlank { s("release_date") }).take(4).takeIf { it.length == 4 && it.all(Char::isDigit) }
                    ?: Vod.year(s("name")),
            )
        }
        return out
    }

    /** Séries mises à jour récemment d'abord (nouveaux épisodes). */
    fun newest(list: List<Series>, limit: Int): List<Series> = list.sortedByDescending { it.modified }.take(limit)

    /** Épisodes de toutes les saisons, dans l'ordre (saison puis numéro). */
    fun parseEpisodes(raw: String): List<Episode> {
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyList()
        val out = ArrayList<Episode>()
        fun add(seasonKey: Int, arr: JSONArray) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id").toDoubleOrNull()?.toInt() ?: continue
                val info = o.optJSONObject("info")
                fun inf(k: String) = info?.optString(k)?.takeUnless { it == "null" }.orEmpty().trim()
                out += Episode(
                    id = id,
                    season = o.optString("season").toIntOrNull() ?: seasonKey,
                    num = o.optString("episode_num").toIntOrNull() ?: (i + 1),
                    title = o.optString("title").trim(),
                    ext = o.optString("container_extension").ifBlank { "mp4" },
                    duration = inf("duration"),
                    plot = inf("plot"),
                    image = inf("movie_image").takeIf { it.startsWith("http") },
                )
            }
        }
        when (val eps = root.opt("episodes")) {
            is JSONObject -> eps.keys().forEach { k -> eps.optJSONArray(k)?.let { add(k.toIntOrNull() ?: 0, it) } }
            is JSONArray -> for (i in 0 until eps.length()) eps.optJSONArray(i)?.let { add(i + 1, it) }
        }
        return out.sortedWith(compareBy({ it.season }, { it.num }))
    }

    /** « Ma Série - S01E03 - Le retour » → « Le retour » ; sinon le titre tel quel. */
    fun episodeTitle(e: Episode, series: Series): String {
        var t = e.title
        val sxe = Regex("(?i)S\\d{1,2}\\s*E\\d{1,3}\\s*[-:]?\\s*")
        sxe.find(t)?.let { m -> t = t.substring(m.range.last + 1) }
        if (t.startsWith(series.name)) t = t.removePrefix(series.name)
        t = t.trim(' ', '-', ':', '·')
        return t.ifBlank { "Épisode ${e.num}" }
    }

    // ---------- Reprise ----------

    fun resumeToJson(list: List<SeriesResume>): String = JSONArray().apply {
        list.forEach { r ->
            put(
                JSONObject()
                    .put("id", r.series.id).put("name", r.series.name).put("cover", r.series.cover ?: "")
                    .put("cat", r.series.categoryId).put("plot", r.series.plot.take(400)).put("genre", r.series.genre)
                    .put("year", r.series.year ?: "")
                    .put("ep", r.episodeId).put("s", r.season).put("e", r.episode)
                    .put("pos", r.positionMs).put("dur", r.durationMs),
            )
        }
    }.toString()

    fun resumeFromJson(raw: String): List<SeriesResume> = runCatching {
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            SeriesResume(
                Series(
                    o.getInt("id"), o.optString("name"), o.optString("cover").ifBlank { null }, null, 0L, o.optString("cat"),
                    o.optString("plot"), o.optString("genre"), o.optString("year").ifBlank { null },
                ),
                o.optInt("ep"), o.optInt("s"), o.optInt("e"), o.optLong("pos"), o.optLong("dur"),
            )
        }
    }.getOrDefault(emptyList())
}
