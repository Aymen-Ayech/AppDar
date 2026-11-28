package tn.dartv

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tn.dartv.data.Account
import tn.dartv.data.Category
import tn.dartv.data.Channel
import tn.dartv.data.EpgEntry
import tn.dartv.data.GroupRules
import tn.dartv.data.Prefs
import tn.dartv.data.XtreamApi
import java.io.File

sealed interface Screen {
    data object Login : Screen
    data object Loading : Screen
    data class LoadError(val message: String) : Screen
    data object Home : Screen
    data object Groups : Screen
    data class Player(val channels: List<Channel>, val index: Int) : Screen
}

const val FAVORITES = "__fav__"
const val RECENT = "__recent__"

enum class Tab(val label: String) {
    HOME("Accueil"), INFO("Info"), SPORT("Sport"), FILMS("Films"), MORE("Plus"), SETTINGS("Réglages")
}

/** Une rangée horizontale de chaînes. */
data class Shelf(val key: String, val title: String, val channels: List<Channel>)

class AppViewModel(app: Application) : AndroidViewModel(app) {

    val prefs = Prefs(app)
    private val catFile = File(app.filesDir, "categories.json")
    private val streamFile = File(app.filesDir, "streams.json")
    private var api: XtreamApi? = null

    var screen by mutableStateOf<Screen>(Screen.Login); internal set
    var categories by mutableStateOf(emptyList<Category>()); private set
    var channelsByCat by mutableStateOf(emptyMap<String, List<Channel>>()); private set
    private var channelsById = emptyMap<Int, Channel>()
    var hidden by mutableStateOf(prefs.hidden); private set
    var favorites by mutableStateOf(prefs.favorites); private set
    var recent by mutableStateOf(prefs.recent); private set
    var refreshing by mutableStateOf(false); private set
    var loggingIn by mutableStateOf(false); private set
    var loginError by mutableStateOf<String?>(null); private set

    /** Onglet affiché (conservé en revenant du lecteur). */
    var selectedTab by mutableStateOf(Tab.HOME)
    /** Chaîne et rangée à re-sélectionner en revenant du lecteur. */
    var lastPlayed by mutableStateOf<Int?>(null); private set
    var lastShelf by mutableStateOf<String?>(null); private set

    init {
        prefs.account?.let {
            api = XtreamApi(it)
            start()
        }
    }

    val visibleCategories: List<Category>
        get() = categories.filter { it.id !in hidden }
            .sortedWith(compareBy({ GroupRules.rank(it.name) }, { it.name.lowercase() }))

    val hiddenCategories: List<Category>
        get() = categories.filter { it.id in hidden }.sortedBy { it.name.lowercase() }

    fun favoriteChannels(): List<Channel> = favorites.mapNotNull { channelsById[it] }

    fun recentChannels(): List<Channel> = recent.mapNotNull { channelsById[it] }

    private fun shelfOf(c: Category, hiddenTag: Boolean = false) = Shelf(
        c.id,
        GroupRules.prettyName(c.name) + if (hiddenTag) "  ·  masqué" else "",
        channelsByCat[c.id].orEmpty(),
    )

    fun shelves(tab: Tab): List<Shelf> = when (tab) {
        Tab.HOME -> buildList {
            favoriteChannels().takeIf { it.isNotEmpty() }?.let { add(Shelf(FAVORITES, "Favoris", it)) }
            recentChannels().takeIf { it.isNotEmpty() }?.let { add(Shelf(RECENT, "Regardées récemment", it)) }
            visibleCategories.forEach { add(shelfOf(it)) }
        }
        Tab.INFO -> visibleCategories.filter { GroupRules.topic(it.name) == 0 }.map { shelfOf(it) }
        Tab.SPORT -> visibleCategories.filter { GroupRules.topic(it.name) == 1 }.map { shelfOf(it) }
        Tab.FILMS -> visibleCategories.filter { GroupRules.topic(it.name) == 2 }.map { shelfOf(it) }
        Tab.MORE -> visibleCategories.filter { GroupRules.topic(it.name) == null }.map { shelfOf(it) } +
            hiddenCategories.map { shelfOf(it, hiddenTag = true) }
        Tab.SETTINGS -> emptyList()
    }

    val channelCount: Int get() = channelsById.size

    // ---------- Connexion ----------

    fun login(server: String, user: String, pass: String) {
        if (loggingIn) return
        if (server.isBlank() || user.isBlank() || pass.isBlank()) {
            loginError = "Remplissez les trois champs"
            return
        }
        loggingIn = true
        loginError = null
        viewModelScope.launch {
            val account = Account(server.trim(), user.trim(), pass.trim())
            val client = XtreamApi(account)
            try {
                withContext(Dispatchers.IO) { client.login() }
                prefs.account = account
                api = client
                screen = Screen.Loading
                refresh(initial = true)
            } catch (e: Exception) {
                loginError = e.message ?: "Connexion impossible"
            } finally {
                loggingIn = false
            }
        }
    }

    fun logout() {
        prefs.clearAll()
        catFile.delete()
        streamFile.delete()
        api = null
        categories = emptyList()
        channelsByCat = emptyMap()
        channelsById = emptyMap()
        hidden = emptySet()
        favorites = emptyList()
        recent = emptyList()
        selectedTab = Tab.HOME
        screen = Screen.Login
    }

    // ---------- Chargement ----------

    private fun start() {
        if (catFile.exists() && streamFile.exists()) {
            viewModelScope.launch {
                try {
                    val (c, s) = withContext(Dispatchers.Default) {
                        XtreamApi.parseCategories(catFile.readText()) to XtreamApi.parseChannels(streamFile.readText())
                    }
                    applyData(c, s)
                    screen = Screen.Home
                } catch (e: Exception) {
                    screen = Screen.Loading
                }
                refresh(initial = screen != Screen.Home)
            }
        } else {
            screen = Screen.Loading
            refresh(initial = true)
        }
    }

    fun refresh(initial: Boolean = false) {
        val client = api ?: return
        if (refreshing) return
        refreshing = true
        if (initial) screen = Screen.Loading
        viewModelScope.launch {
            try {
                val (cj, sj) = withContext(Dispatchers.IO) { client.categoriesJson() to client.streamsJson() }
                val (c, s) = withContext(Dispatchers.Default) {
                    XtreamApi.parseCategories(cj) to XtreamApi.parseChannels(sj)
                }
                withContext(Dispatchers.IO) {
                    catFile.writeText(cj)
                    streamFile.writeText(sj)
                }
                applyData(c, s)
                if (screen == Screen.Loading || screen is Screen.LoadError) screen = Screen.Home
            } catch (e: Exception) {
                if (initial || screen == Screen.Loading) {
                    screen = Screen.LoadError(e.message ?: "Chargement impossible")
                }
            } finally {
                refreshing = false
            }
        }
    }

    internal fun applyData(cats: List<Category>, streams: List<Channel>) {
        val byCat = streams.groupBy { it.categoryId }.mapValues { (_, v) -> v.sortedBy { it.num } }
        // On ignore les groupes vides.
        categories = cats.filter { byCat[it.id]?.isNotEmpty() == true }
        channelsByCat = byCat
        channelsById = streams.associateBy { it.id }

        // Tri automatique appliqué uniquement aux groupes jamais vus.
        val known = prefs.known
        val newCats = categories.filter { it.id !in known }
        if (newCats.isNotEmpty()) {
            val newHidden = newCats.filterNot { GroupRules.isDefaultVisible(it.name) }.map { it.id }
            var h = hidden + newHidden
            // Premier chargement : si aucun nom ne correspond, on n'en masque aucun.
            if (known.isEmpty() && newHidden.size == categories.size) h = emptySet()
            hidden = h
            prefs.hidden = h
            prefs.known = known + newCats.map { it.id }
        }
    }

    // ---------- Groupes & favoris ----------

    fun toggleHidden(id: String) {
        hidden = if (id in hidden) hidden - id else hidden + id
        prefs.hidden = hidden
    }

    fun resetAutoGroups() {
        hidden = categories.filterNot { GroupRules.isDefaultVisible(it.name) }.map { it.id }.toSet()
        prefs.hidden = hidden
    }

    fun isFavorite(id: Int) = id in favorites

    fun toggleFavorite(id: Int) {
        favorites = if (id in favorites) favorites - id else favorites + id
        prefs.favorites = favorites
    }

    // ---------- Navigation ----------

    fun play(channels: List<Channel>, index: Int, shelfKey: String? = null) {
        if (channels.isEmpty()) return
        lastShelf = shelfKey
        screen = Screen.Player(channels, index.coerceIn(channels.indices))
    }

    fun markWatched(id: Int) {
        recent = (listOf(id) + recent.filter { it != id }).take(15)
        prefs.recent = recent
    }

    fun closePlayer(lastChannelId: Int) {
        lastPlayed = lastChannelId
        screen = Screen.Home
    }

    fun openGroups() { screen = Screen.Groups }
    fun closeGroups() { screen = Screen.Home }

    // ---------- Lecture ----------

    fun streamUrl(ch: Channel, ext: String): String = api?.streamUrl(ch.id, ext) ?: ""

    suspend fun loadEpg(id: Int): List<EpgEntry> = withContext(Dispatchers.IO) {
        runCatching { api?.shortEpg(id) }.getOrNull().orEmpty()
    }
}
