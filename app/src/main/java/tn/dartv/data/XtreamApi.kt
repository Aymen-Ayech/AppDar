package tn.dartv.data

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import android.util.JsonReader
import android.util.JsonToken
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Compte Xtream Codes saisi par l'utilisateur sur la box (jamais dans le code). */
data class Account(val server: String, val username: String, val password: String) {
    val base: String
        get() {
            var s = server.trim().trimEnd('/')
            if (!s.startsWith("http://", true) && !s.startsWith("https://", true)) s = "http://$s"
            return s
        }
}

data class Category(val id: String, val name: String)

data class Channel(
    val id: Int,
    val num: Int,
    val name: String,
    val icon: String?,
    val categoryId: String,
)

/** Infos du compte renvoyées par le serveur (pour l'écran Diagnostic). */
data class AccountInfo(
    val status: String,
    val expiresAt: Long?,
    val maxConnections: Int?,
    val activeConnections: Int?,
    val trial: Boolean,
)

data class EpgEntry(val title: String, val start: Long, val end: Long, val description: String = "")

class XtreamException(message: String) : Exception(message)

/** Client minimal de l'API Xtream Codes (player_api.php). */
class XtreamApi(private val account: Account) {

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun apiUrl(action: String?, extra: String = ""): String {
        val sb = StringBuilder(account.base)
            .append("/player_api.php?username=").append(enc(account.username))
            .append("&password=").append(enc(account.password))
        if (action != null) sb.append("&action=").append(action)
        return sb.append(extra).toString()
    }

    private fun fetch(url: String): String {
        val c = try {
            URL(url).openConnection() as HttpURLConnection
        } catch (e: Exception) {
            throw XtreamException("Adresse du serveur invalide")
        }
        c.connectTimeout = 15_000
        c.readTimeout = 90_000
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", USER_AGENT)
        try {
            val code = try {
                c.responseCode
            } catch (e: Exception) {
                throw XtreamException("Serveur injoignable. Vérifiez l'adresse et Internet.")
            }
            if (code == 401 || code == 403) throw XtreamException("Accès refusé par le serveur ($code)")
            if (code !in 200..299) throw XtreamException("Erreur du serveur ($code)")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    /** Vérifie les identifiants ; lève une XtreamException lisible sinon. */
    fun login(): AccountInfo {
        val json = try {
            JSONObject(fetch(apiUrl(null)))
        } catch (e: XtreamException) {
            throw e
        } catch (e: Exception) {
            throw XtreamException("Réponse du serveur invalide")
        }
        rememberZone(json)
        val info = json.optJSONObject("user_info") ?: throw XtreamException("Identifiants incorrects")
        if (info.optInt("auth", 0) != 1) throw XtreamException("Identifiants incorrects")
        val status = info.optString("status", "Active")
        if (!status.equals("Active", ignoreCase = true)) throw XtreamException("Compte : $status")
        return AccountInfo(
            status = status,
            expiresAt = info.optString("exp_date").toLongOrNull()?.times(1000),
            maxConnections = info.optString("max_connections").toIntOrNull(),
            activeConnections = info.optString("active_cons").toIntOrNull(),
            trial = info.optString("is_trial") == "1",
        )
    }

    /** Hôte du serveur seul (jamais les identifiants). */
    val host: String get() = runCatching { URL(account.base).host }.getOrDefault(account.base)

    fun categoriesJson(): String = fetch(apiUrl("get_live_categories"))

    fun streamsJson(): String = fetch(apiUrl("get_live_streams"))

    /**
     * Télécharge la liste des chaînes directement dans un fichier, sans la garder en mémoire
     * (57 000 chaînes = plusieurs dizaines de Mo : la charger d'un bloc fait ramer la box).
     */
    fun downloadStreams(target: File) = downloadAction("get_live_streams", target)

    /**
     * Liste complète des films (« get_vod_streams ») ou des séries (« get_series ») dans un fichier,
     * pour la recherche : UNE seule demande, comme IPTV Smarters (jamais catégorie par catégorie,
     * ce qui avait fait bloquer la connexion de la maison par le serveur).
     */
    fun downloadCatalog(action: String, target: File) {
        require(action == "get_vod_streams" || action == "get_series") { "Action non permise" }
        downloadAction(action, target)
    }

    private fun downloadAction(action: String, target: File) {
        val c = URL(apiUrl(action)).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 90_000
        c.setRequestProperty("User-Agent", USER_AGENT)
        try {
            val code = try { c.responseCode } catch (e: Exception) {
                throw XtreamException("Serveur injoignable. Vérifiez l'adresse et Internet.")
            }
            if (code !in 200..299) throw XtreamException("Erreur du serveur ($code)")
            c.inputStream.use { input -> target.outputStream().use { input.copyTo(it, 64 * 1024) } }
        } finally {
            c.disconnect()
        }
    }

    /** Fuseau du serveur (pour corriger les horodatages du programme, voir [EpgTime]). */
    @Volatile private var serverZone: java.util.TimeZone? = null
    @Volatile private var zoneKnown = false

    private fun rememberZone(json: JSONObject) {
        val id = json.optJSONObject("server_info")?.optString("timezone").orEmpty()
        if (id.isNotBlank()) serverZone = java.util.TimeZone.getTimeZone(id)
        zoneKnown = true
    }

    private fun zone(): java.util.TimeZone? {
        if (!zoneKnown) runCatching { rememberZone(JSONObject(fetch(apiUrl(null)))) }.onFailure { zoneKnown = true }
        return serverZone
    }

    fun shortEpg(streamId: Int, limit: Int = 3): List<EpgEntry> {
        val json = JSONObject(fetch(apiUrl("get_short_epg", "&stream_id=$streamId&limit=$limit")))
        val arr = json.optJSONArray("epg_listings") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val title = decode(o.optString("title"))
            val start = o.optString("start_timestamp").toLongOrNull() ?: return@mapNotNull null
            val end = o.optString("stop_timestamp").toLongOrNull() ?: return@mapNotNull null
            val z = zone()
            EpgEntry(
                title,
                EpgTime.fix(start * 1000, o.optString("start"), z),
                EpgTime.fix(end * 1000, o.optString("end").ifBlank { o.optString("stop") }, z),
                decode(o.optString("description")),
            )
        }
    }

    /**
     * Programme brut d'une chaîne, pour le diagnostic : heures en texte et horodatages tels que
     * reçus, plus l'heure et le fuseau du serveur (jamais l'identifiant ni le mot de passe).
     */
    fun rawShortEpg(streamId: Int, limit: Int = 8): JSONObject {
        val arr = JSONObject(fetch(apiUrl("get_short_epg", "&stream_id=$streamId&limit=$limit"))).optJSONArray("epg_listings") ?: JSONArray()
        val list = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.put(
                JSONObject()
                    .put("title", decode(o.optString("title")))
                    .put("start", o.optString("start"))
                    .put("end", o.optString("end"))
                    .put("start_timestamp", o.optString("start_timestamp"))
                    .put("stop_timestamp", o.optString("stop_timestamp"))
                    .put("epg_id", o.optString("epg_id"))
                    .put("channel_id", o.optString("channel_id")),
            )
        }
        val server = runCatching { JSONObject(fetch(apiUrl(null))).optJSONObject("server_info") }.getOrNull()
        return JSONObject()
            .put("box_now", System.currentTimeMillis() / 1000)
            .put("box_timezone", java.util.TimeZone.getDefault().id)
            .put("server_timezone", server?.optString("timezone"))
            .put("server_time_now", server?.optString("time_now"))
            .put("server_timestamp_now", server?.optString("timestamp_now"))
            .put("listings", list)
    }

    /**
     * Catalogue films / séries tel que renvoyé par le serveur (diagnostic, télécommande web).
     * Actions en lecture seule uniquement ; la réponse ne contient pas les identifiants.
     */
    fun catalogJson(action: String, categoryId: String?): String {
        require(action in CATALOG_ACTIONS) { "Action non permise" }
        val extra = categoryId?.takeIf { it.all(Char::isLetterOrDigit) }?.let { "&category_id=$it" } ?: ""
        return fetch(apiUrl(action, extra))
    }

    // ---------- Films à la demande ----------
    fun vodCategoriesJson(): String = fetch(apiUrl("get_vod_categories"))

    fun vodStreamsJson(categoryId: String): String =
        fetch(apiUrl("get_vod_streams", "&category_id=${enc(categoryId)}"))

    fun vodInfoJson(id: Int): String = fetch(apiUrl("get_vod_info", "&vod_id=$id"))

    // ---------- Séries ----------
    fun seriesCategoriesJson(): String = fetch(apiUrl("get_series_categories"))

    fun seriesJson(categoryId: String): String = fetch(apiUrl("get_series", "&category_id=${enc(categoryId)}"))

    fun seriesInfoJson(id: Int): String = fetch(apiUrl("get_series_info", "&series_id=$id"))

    fun episodeUrl(id: Int, ext: String) =
        "${account.base}/series/${account.username}/${account.password}/$id.$ext"

    fun movieUrl(id: Int, ext: String) =
        "${account.base}/movie/${account.username}/${account.password}/$id.$ext"

    fun streamUrl(id: Int, ext: String) =
        "${account.base}/live/${account.username}/${account.password}/$id.$ext"

    private fun decode(s: String): String = try {
        String(Base64.decode(s, Base64.DEFAULT), Charsets.UTF_8).trim()
    } catch (e: Exception) {
        s
    }

    companion object {
        val CATALOG_ACTIONS = setOf("get_vod_categories", "get_series_categories", "get_vod_streams", "get_series")

        const val USER_AGENT = "DarTV/1.0"

        fun parseCategories(raw: String): List<Category> {
            val arr = JSONArray(raw)
            return (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = o.optString("category_id").ifEmpty { return@mapNotNull null }
                Category(id, o.optString("category_name").trim())
            }
        }

        /** Lecture en flux du fichier des chaînes : mémoire minimale. */
        fun parseChannels(file: File): List<Channel> {
            val out = ArrayList<Channel>(60_000)
            JsonReader(file.bufferedReader(Charsets.UTF_8, 64 * 1024)).use { r ->
                r.beginArray()
                var i = 0
                while (r.hasNext()) {
                    var id = -1; var num = i + 1; var name = ""; var icon: String? = null; var cat = ""
                    r.beginObject()
                    while (r.hasNext()) {
                        val key = r.nextName()
                        if (r.peek() == JsonToken.NULL) { r.nextNull(); continue }
                        when (key) {
                            "stream_id" -> id = readInt(r) ?: -1
                            "num" -> num = readInt(r) ?: num
                            "name" -> name = readString(r).trim()
                            "stream_icon" -> icon = readString(r).takeIf { it.startsWith("http") }
                            "category_id" -> cat = readString(r)
                            else -> r.skipValue()
                        }
                    }
                    r.endObject()
                    if (id >= 0) out += Channel(id, num, name, icon, cat)
                    i++
                }
                r.endArray()
            }
            out.trimToSize()
            return out
        }

        private fun readString(r: JsonReader): String = when (r.peek()) {
            JsonToken.STRING, JsonToken.NUMBER -> r.nextString()
            JsonToken.BOOLEAN -> r.nextBoolean().toString()
            else -> { r.skipValue(); "" }
        }

        private fun readInt(r: JsonReader): Int? = readString(r).toDoubleOrNull()?.toInt()

        fun parseChannels(raw: String): List<Channel> {
            val arr = JSONArray(raw)
            return (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = o.optInt("stream_id", -1).takeIf { it >= 0 } ?: return@mapNotNull null
                Channel(
                    id = id,
                    num = o.optInt("num", i + 1),
                    name = o.optString("name").trim(),
                    icon = o.optString("stream_icon").takeIf { it.startsWith("http") },
                    categoryId = o.optString("category_id"),
                )
            }
        }
    }
}
