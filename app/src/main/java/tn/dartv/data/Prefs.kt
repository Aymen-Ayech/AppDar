package tn.dartv.data

import android.content.Context

/** Réglages stockés uniquement sur la box (stockage privé de l'appli). */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("dartv", Context.MODE_PRIVATE)

    var account: Account?
        get() {
            val server = sp.getString("server", null) ?: return null
            return Account(server, sp.getString("user", "")!!, sp.getString("pass", "")!!)
        }
        set(v) {
            sp.edit().apply {
                if (v == null) {
                    remove("server"); remove("user"); remove("pass")
                } else {
                    putString("server", v.server); putString("user", v.username); putString("pass", v.password)
                }
            }.apply()
        }

    /** Identifiants des groupes masqués. */
    var hidden: Set<String>
        get() = sp.getStringSet("hidden", emptySet())!!.toSet()
        set(v) = sp.edit().putStringSet("hidden", v).apply()

    /** Groupes déjà vus (pour appliquer le tri automatique aux nouveaux seulement). */
    var known: Set<String>
        get() = sp.getStringSet("known", emptySet())!!.toSet()
        set(v) = sp.edit().putStringSet("known", v).apply()

    /** Favoris, dans l'ordre d'ajout. */
    var favorites: List<Int>
        get() = sp.getString("favs", "")!!.split(',').mapNotNull { it.toIntOrNull() }
        set(v) = sp.edit().putString("favs", v.joinToString(",")).apply()

    /** Chaînes récemment regardées (la plus récente d'abord). */
    var recent: List<Int>
        get() = sp.getString("recent", "")!!.split(',').mapNotNull { it.toIntOrNull() }
        set(v) = sp.edit().putString("recent", v.take(15).joinToString(",")).apply()

    var lastChannel: Int
        get() = sp.getInt("last", -1)
        set(v) = sp.edit().putInt("last", v).apply()

    /** Format du flux qui fonctionne avec ce serveur : "ts" ou "m3u8". */
    var format: String
        get() = sp.getString("format", "ts")!!
        set(v) = sp.edit().putString("format", v).apply()

    /** Ouvrir directement la dernière chaîne au démarrage. */
    var autoResume: Boolean
        get() = sp.getBoolean("autoResume", false)
        set(v) = sp.edit().putBoolean("autoResume", v).apply()

    /** Affichage léger (cartes texte, sans logos ni effets). */
    var lightMode: Boolean
        get() = sp.getBoolean("lightMode", false)
        set(v) = sp.edit().putBoolean("lightMode", v).apply()

    /** Heure de la dernière mise à jour complète de la liste. */
    var lastRefresh: Long
        get() = sp.getLong("lastRefresh", 0)
        set(v) = sp.edit().putLong("lastRefresh", v).apply()

    /** Code à 6 chiffres de la télécommande web (créé au premier usage). */
    val remotePin: String
        get() = sp.getString("remotePin", null)?.takeIf { it.length == 6 }
            ?: (100_000 + java.security.SecureRandom().nextInt(900_000)).toString()
                .also { sp.edit().putString("remotePin", it).apply() }

    fun clearAll() = sp.edit().clear().apply()
}
