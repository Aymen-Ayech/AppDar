package tn.dartv.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Un fournisseur IPTV enregistré sur la box. */
data class SavedAccount(val id: String, val label: String, val account: Account)

/**
 * Réglages stockés uniquement sur la box (stockage privé de l'appli).
 *
 * Plusieurs fournisseurs : chacun garde ses favoris, chaînes récentes, groupes masqués,
 * reprises et format (clés préfixées par l'identifiant du fournisseur, par ex. « a1.favs »).
 * L'ancien compte unique est repris tel quel la première fois (mot de passe compris).
 */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("dartv", Context.MODE_PRIVATE)

    init { migrate() }

    // ---------- Fournisseurs ----------

    var accounts: List<SavedAccount>
        get() = parseAccounts(sp.getString("accounts", "[]")!!)
        private set(v) = sp.edit().putString("accounts", accountsToJson(v)).apply()

    /** Identifiant du fournisseur en cours (null : aucun, écran de connexion). */
    var activeId: String?
        get() = sp.getString("activeAccount", null)
        set(v) = sp.edit().apply { if (v == null) remove("activeAccount") else putString("activeAccount", v) }.apply()

    val active: SavedAccount? get() = activeId?.let { id -> accounts.firstOrNull { it.id == id } }

    /** Compte en cours. L'enregistrer ajoute (ou met à jour) le fournisseur et le rend actif. */
    var account: Account?
        get() = active?.account
        set(v) {
            if (v == null) { activeId = null; return }
            val list = accounts.toMutableList()
            // Même serveur et même identifiant : c'est le même compte (mot de passe changé).
            val i = list.indexOfFirst { hostOf(it.account.server) == hostOf(v.server) && it.account.username == v.username }
            val id = if (i >= 0) list[i].id else newId(list)
            if (i >= 0) list[i] = list[i].copy(account = v) else list += SavedAccount(id, "", v)
            accounts = relabel(list)
            activeId = id
        }

    /** Retire un fournisseur et tout ce qu'il avait enregistré sur la box. */
    fun removeAccount(id: String) {
        sp.edit().apply {
            sp.all.keys.filter { it.startsWith("$id.") }.forEach { remove(it) }
        }.apply()
        accounts = relabel(accounts.filter { it.id != id })
        if (activeId == id) activeId = null
    }

    private fun key(k: String) = activeId?.let { "$it.$k" } ?: k

    // ---------- Propres au fournisseur en cours ----------

    /** Identifiants des groupes masqués. */
    var hidden: Set<String>
        get() = sp.getStringSet(key("hidden"), emptySet())!!.toSet()
        set(v) = sp.edit().putStringSet(key("hidden"), v).apply()

    /** Groupes déjà vus (pour appliquer le tri automatique aux nouveaux seulement). */
    var known: Set<String>
        get() = sp.getStringSet(key("known"), emptySet())!!.toSet()
        set(v) = sp.edit().putStringSet(key("known"), v).apply()

    /** Favoris, dans l'ordre d'ajout. */
    var favorites: List<Int>
        get() = sp.getString(key("favs"), "")!!.split(',').mapNotNull { it.toIntOrNull() }
        set(v) = sp.edit().putString(key("favs"), v.joinToString(",")).apply()

    /** Chaînes récemment regardées (la plus récente d'abord). */
    var recent: List<Int>
        get() = sp.getString(key("recent"), "")!!.split(',').mapNotNull { it.toIntOrNull() }
        set(v) = sp.edit().putString(key("recent"), v.take(15).joinToString(",")).apply()

    var lastChannel: Int
        get() = sp.getInt(key("last"), -1)
        set(v) = sp.edit().putInt(key("last"), v).apply()

    /** Format du flux qui fonctionne avec ce serveur : "ts" ou "m3u8". */
    var format: String
        get() = sp.getString(key("format"), "ts")!!
        set(v) = sp.edit().putString(key("format"), v).apply()

    /** Version de l'organisation des rangées déjà appliquée (1 = rangées DarTV). */
    var layoutVersion: Int
        get() = sp.getInt(key("layoutVersion"), 0)
        set(v) = sp.edit().putInt(key("layoutVersion"), v).apply()

    /** Films commencés (pour « Reprendre »), le plus récent d'abord. */
    var vodResume: String
        get() = sp.getString(key("vodResume"), "[]")!!
        set(v) = sp.edit().putString(key("vodResume"), v).apply()

    /** Séries en cours (dernier épisode et position), la plus récente d'abord. */
    var seriesResume: String
        get() = sp.getString(key("seriesResume"), "[]")!!
        set(v) = sp.edit().putString(key("seriesResume"), v).apply()

    /** Heure de la dernière mise à jour complète de la liste. */
    var lastRefresh: Long
        get() = sp.getLong(key("lastRefresh"), 0)
        set(v) = sp.edit().putLong(key("lastRefresh"), v).apply()

    // ---------- Communs à toute la box ----------

    /** Ouvrir directement la dernière chaîne au démarrage. */
    var autoResume: Boolean
        get() = sp.getBoolean("autoResume", false)
        set(v) = sp.edit().putBoolean("autoResume", v).apply()

    /** Affichage des cartes : LIGHT, COMPACT ou LOGOS (ancien réglage « lightMode » repris). */
    var display: String
        get() = sp.getString("display", null) ?: if (sp.getBoolean("lightMode", false)) "LIGHT" else "LOGOS"
        set(v) = sp.edit().putString("display", v).apply()

    /** Code à 6 chiffres de la télécommande web (créé au premier usage). */
    val remotePin: String
        get() = sp.getString("remotePin", null)?.takeIf { it.length == 6 }
            ?: (100_000 + java.security.SecureRandom().nextInt(900_000)).toString()
                .also { sp.edit().putString("remotePin", it).apply() }

    /** Dernier compte utilisé avant « Changer de compte » : pré-rempli sur l'écran de connexion. */
    val previousAccount: Account?
        get() {
            val server = sp.getString("prevServer", null) ?: return null
            return Account(server, sp.getString("prevUser", "")!!, sp.getString("prevPass", "")!!)
        }

    /**
     * « Se déconnecter » : quitte le fournisseur en cours sans l'effacer (il reste dans la liste
     * des fournisseurs) et le pré-remplit sur l'écran de connexion.
     */
    fun logout() {
        val acc = account
        sp.edit().apply {
            if (acc != null) {
                putString("prevServer", acc.server); putString("prevUser", acc.username); putString("prevPass", acc.password)
            }
        }.apply()
        activeId = null
    }

    // ---------- Reprise de l'ancien compte unique ----------

    private fun migrate() {
        if (sp.contains("accounts")) return
        val server = sp.getString("server", null)
        val e = sp.edit()
        if (server != null) {
            val acc = Account(server, sp.getString("user", "")!!, sp.getString("pass", "")!!)
            e.putString("accounts", accountsToJson(relabel(listOf(SavedAccount("a1", "", acc)))))
            e.putString("activeAccount", "a1")
            // Données du compte : déplacées sous « a1. ».
            for (k in PER_ACCOUNT) {
                val v = sp.all[k] ?: continue
                when (v) {
                    is String -> e.putString("a1.$k", v)
                    is Int -> e.putInt("a1.$k", v)
                    is Long -> e.putLong("a1.$k", v)
                    is Boolean -> e.putBoolean("a1.$k", v)
                    is Set<*> -> e.putStringSet("a1.$k", v.map { it.toString() }.toSet())
                }
                e.remove(k)
            }
        } else {
            e.putString("accounts", "[]")
        }
        e.remove("server"); e.remove("user"); e.remove("pass")
        e.apply()
    }

    companion object {
        val PER_ACCOUNT = listOf("hidden", "known", "favs", "recent", "last", "format", "layoutVersion", "vodResume", "seriesResume", "lastRefresh")

        fun hostOf(server: String): String =
            Regex("^(?:https?://)?([^/:?#]+)", RegexOption.IGNORE_CASE).find(server.trim())?.groupValues?.get(1) ?: server.trim()

        /** Nom affiché : l'adresse du serveur, plus l'identifiant si deux comptes ont le même serveur. */
        fun relabel(list: List<SavedAccount>): List<SavedAccount> = list.map { a ->
            val host = hostOf(a.account.server)
            val same = list.count { it !== a && hostOf(it.account.server) == host }
            a.copy(label = if (same > 0) "$host · ${a.account.username}" else host)
        }

        fun newId(list: List<SavedAccount>): String {
            var n = list.size + 1
            while (list.any { it.id == "a$n" }) n++
            return "a$n"
        }

        fun accountsToJson(list: List<SavedAccount>): String = JSONArray().apply {
            list.forEach {
                put(JSONObject().put("id", it.id).put("label", it.label)
                    .put("server", it.account.server).put("user", it.account.username).put("pass", it.account.password))
            }
        }.toString()

        fun parseAccounts(raw: String): List<SavedAccount> = runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                SavedAccount(o.optString("id"), o.optString("label"), Account(o.optString("server"), o.optString("user"), o.optString("pass")))
            }
        }.getOrDefault(emptyList())
    }
}
