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

    /**
     * Affichage des cartes : LIGHT, COMPACT ou LOGOS. Léger par défaut : c'est le seul vraiment
     * fluide sur les télés à 1 Go de mémoire (Telefunken : 68 % d'images en retard en Logos).
     */
    var display: String
        get() = sp.getString("display", null) ?: "LIGHT"
        set(v) = sp.edit().putString("display", v).apply()

    /** Volume propre à DarTV, en % (baisse le son avant la télé : les petits crans deviennent plus doux). */
    var volume: Int
        get() = sp.getInt("volume", 100)
        set(v) = sp.edit().putInt("volume", v).apply()

    /** Version de l'organisation des rangées déjà appliquée (1 = rangées DarTV). */
    var layoutVersion: Int
        get() = sp.getInt("layoutVersion", 0)
        set(v) = sp.edit().putInt("layoutVersion", v).apply()

    /** Films commencés (pour « Reprendre »), le plus récent d'abord. */
    var vodResume: String
        get() = sp.getString("vodResume", "[]")!!
        set(v) = sp.edit().putString("vodResume", v).apply()

    /** Séries en cours (dernier épisode et position), la plus récente d'abord. */
    var seriesResume: String
        get() = sp.getString("seriesResume", "[]")!!
        set(v) = sp.edit().putString("seriesResume", v).apply()

    /** Heure de la dernière mise à jour complète de la liste. */
    var lastRefresh: Long
        get() = sp.getLong("lastRefresh", 0)
        set(v) = sp.edit().putLong("lastRefresh", v).apply()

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
     * Déconnexion : efface la liste et les préférences du compte, mais garde le compte
     * de côté pour pouvoir se reconnecter d'un appui, ainsi que le code de la télécommande
     * et l'affichage choisi.
     */
    fun logout() {
        val acc = account
        val pin = sp.getString("remotePin", null)
        val display = display
        sp.edit().clear().apply {
            if (acc != null) {
                putString("prevServer", acc.server); putString("prevUser", acc.username); putString("prevPass", acc.password)
            }
            if (pin != null) putString("remotePin", pin)
            putString("display", display)
        }.apply()
    }
}
