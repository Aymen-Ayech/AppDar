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
    var refreshing by mutableStateOf(false); private set
    var loggingIn by mutableStateOf(false); private set
    var loginError by mutableStateOf<String?>(null); private set

    /** Groupe sélectionné dans la colonne de gauche (conservé en revenant du lecteur). */
    var selectedGroup by mutableStateOf(FAVORITES)
    /** Chaîne à re-sélectionner en revenant du lecteur. */
    var lastPlayed by mutableStateOf<Int?>(null); private set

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

    fun channelsOf(group: String): List<Channel> =
        if (group == FAVORITES) favoriteChannels() else channelsByCat[group].orEmpty()

    fun groupName(group: String): String =
        if (group == FAVORITES) "Favoris" else categories.firstOrNull { it.id == group }?.name ?: ""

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
        selectedGroup = FAVORITES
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
        if (selectedGroup != FAVORITES && categories.none { it.id == selectedGroup }) selectedGroup = FAVORITES
        if (selectedGroup == FAVORITES && favorites.isEmpty()) {
            visibleCategories.firstOrNull()?.let { selectedGroup = it.id }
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

    fun play(channels: List<Channel>, index: Int) {
        if (channels.isEmpty()) return
        screen = Screen.Player(channels, index.coerceIn(channels.indices))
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
