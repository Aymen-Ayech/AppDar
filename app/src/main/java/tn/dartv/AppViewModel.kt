package tn.dartv

import android.app.Application
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import tn.dartv.data.Account
import tn.dartv.data.AccountInfo
import tn.dartv.data.DiagLog
import tn.dartv.data.Category
import tn.dartv.data.Channel
import tn.dartv.data.EpgEntry
import tn.dartv.data.GroupRules
import tn.dartv.data.Matches
import tn.dartv.data.Movie
import tn.dartv.data.MovieInfo
import tn.dartv.data.MovieRow
import tn.dartv.data.Resume
import tn.dartv.data.Episode
import tn.dartv.data.Series
import tn.dartv.data.SeriesData
import tn.dartv.data.SeriesResume
import tn.dartv.data.SeriesRow
import tn.dartv.data.Vod
import tn.dartv.data.Prefs
import tn.dartv.data.Sections
import tn.dartv.data.Updater
import tn.dartv.data.XtreamApi
import tn.dartv.data.XtreamException
import java.io.File

sealed interface Screen {
    data object Login : Screen
    data object Loading : Screen
    data class LoadError(val message: String) : Screen
    data object Home : Screen
    data object Groups : Screen
    data object Diagnostic : Screen
    data object SystemCheck : Screen
    data object RemoteInfo : Screen
    /** Fournisseurs IPTV enregistrés (bouton 👤). */
    data object Accounts : Screen
    data class Player(val channels: List<Channel>, val index: Int) : Screen
    /** [next] : épisodes suivants, lancés à la fin de celui-ci. */
    data class MoviePlayer(val movie: Movie, val startMs: Long, val next: List<Movie> = emptyList()) : Screen
    data class SeriesDetail(val series: Series) : Screen
}

const val FAVORITES = "__fav__"
const val RECENT = "__recent__"

enum class Tab(val label: String) {
    HOME("Accueil"), FRANCE("France"), ARAB("Tunisie · Arabe"), SPORT("Sport"), FILMS("Cinéma"), KIDS("Enfants"),
    MORE("Plus"), GUIDE("Guide"), SETTINGS("Réglages")
}

/** Les deux mondes de DarTV : les chaînes en direct (au démarrage) et la vidéo à la demande. */
enum class World { LIVE, VOD }

/** Onglets du monde « À la demande ». */
enum class VodTab(val label: String) {
    RESUME("Reprendre"), FILMS("Films"), SERIES("Séries"), KIDS("Enfants"), BROWSE("Parcourir"), SEARCH("🔍 Rechercher")
}

/** Affichage des cartes : du plus léger au plus joli. */
enum class DisplayMode(val label: String, val hint: String) {
    LIGHT("Léger", "noms des chaînes, sans logos"),
    COMPACT("Compact", "nom et petit logo"),
    LOGOS("Logos", "grands logos"),
}

/** Filtres du Guide TV (conservés en revenant du lecteur). */
const val GROUPS_VISIBLE = "__visible__"
const val GROUPS_ALL = "__all__"

/** Champ de texte de DarTV actuellement sélectionné, que le téléphone peut remplir. */
class TextTarget(val label: String, val secret: Boolean, val get: () -> String, val set: (String) -> Unit)

/** Une rangée horizontale de chaînes. */
data class Shelf(val key: String, val title: String, val channels: List<Channel>)

class AppViewModel(app: Application) : AndroidViewModel(app) {

    val prefs = Prefs(app)
    private val catFile = File(app.filesDir, "categories.json")
    private val streamFile = File(app.filesDir, "streams.json")
    private var api: XtreamApi? = null

    // Compte déjà enregistré : écran de chargement pendant la lecture de la liste en cache,
    // et non plus l'écran de connexion (qui restait affiché plusieurs secondes à chaque ouverture).
    var screen by mutableStateOf<Screen>(if (prefs.account != null) Screen.Loading else Screen.Login); internal set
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

    // ---------- Diagnostic ----------
    var accountInfo by mutableStateOf<AccountInfo?>(null); private set
    var lastRefreshAt by mutableStateOf(prefs.lastRefresh.takeIf { it > 0 }); private set
    var lastRefreshMs by mutableStateOf<Long?>(null); private set
    var serverPingMs by mutableStateOf<Long?>(null); private set
    var lastZapMs by mutableStateOf<Long?>(null); private set
    var autoResume by mutableStateOf(prefs.autoResume); private set
    /** Affichage des cartes (Léger et Compact : sans halo ni effets, pour les box peu puissantes). */
    var displayMode by mutableStateOf(
        DisplayMode.entries.firstOrNull { it.name == prefs.display } ?: DisplayMode.LIGHT,
    ); private set
    val serverHost: String get() = api?.host ?: "—"

    // ---------- Mise à jour ----------
    private val updater = Updater(app)
    val installedVersion: String = runCatching { updater.installedName }.getOrDefault("?")
    var updateAvailable by mutableStateOf<Updater.Remote?>(null); private set
    var updateProgress by mutableStateOf<Float?>(null); private set
    var updateMessage by mutableStateOf<String?>(null); private set

    init {
        prefs.account?.let {
            api = XtreamApi(it)
            start()
        }
        // La vérification se fait au premier onStart() (voir MainActivity).
    }

    private var lastUpdateCheck = 0L

    /** Au retour dans DarTV : revérifie au plus une fois toutes les 30 minutes. */
    fun checkUpdateIfStale() {
        if (System.currentTimeMillis() - lastUpdateCheck > 30 * 60_000L) checkUpdate(silent = true)
    }

    fun checkUpdate(silent: Boolean = false) {
        lastUpdateCheck = System.currentTimeMillis()
        viewModelScope.launch {
            val remote = withContext(Dispatchers.IO) { runCatching { updater.fetchRemote() }.getOrNull() }
            updateAvailable = remote?.takeIf { it.code > updater.installedCode }
            if (!silent) {
                updateMessage = when {
                    remote == null -> "Impossible de vérifier (Internet ?)"
                    updateAvailable == null -> "DarTV est à jour"
                    else -> null
                }
            }
            if (updateAvailable != null) DiagLog.info("Mise à jour disponible : ${remote?.name}")
        }
    }

    /** Bouton « Mise à jour » : télécharge puis ouvre l'installeur Android. */
    fun startUpdate() {
        if (updateProgress != null) return
        if (updateAvailable == null) {
            checkUpdate()
            return
        }
        if (!updater.canInstall()) {
            updateMessage = "Autorisez DarTV à installer des applis, puis revenez appuyer sur Mise à jour"
            updater.openInstallPermissionSettings()
            return
        }
        updateProgress = 0f
        updateMessage = null
        viewModelScope.launch {
            try {
                val apk = withContext(Dispatchers.IO) {
                    updater.download { p -> viewModelScope.launch { updateProgress = p } }
                }
                updateProgress = null
                updater.install(apk)
            } catch (e: Exception) {
                updateProgress = null
                updateMessage = "Échec : ${e.message}"
                DiagLog.error("Mise à jour : ${e.message}")
            }
        }
    }

    // Listes calculées une fois, puis seulement quand les groupes, les groupes masqués,
    // les favoris ou les récents changent — et non plus à chaque appui de touche.
    private val visibleState = derivedStateOf {
        categories.filter { it.id !in hidden }
            .sortedWith(compareBy({ GroupRules.rank(it.name) }, { it.name.lowercase() }))
    }
    private val hiddenState = derivedStateOf {
        categories.filter { it.id in hidden }.sortedBy { it.name.lowercase() }
    }
    private val categoryById = derivedStateOf { categories.associateBy { it.id } }

    val visibleCategories: List<Category> get() = visibleState.value
    val hiddenCategories: List<Category> get() = hiddenState.value

    fun favoriteChannels(): List<Channel> = favorites.mapNotNull { channelsById[it] }

    fun recentChannels(): List<Channel> = recent.mapNotNull { channelsById[it] }

    private fun shelfOf(c: Category, hiddenTag: Boolean = false) = Shelf(
        c.id,
        GroupRules.prettyName(c.name) + if (hiddenTag) "  ·  masqué" else "",
        channelsByCat[c.id].orEmpty(),
    )

    /** Chaînes de chaque rangée DarTV, recalculées seulement quand la liste ou les groupes masqués changent. */
    private val sectionRows = derivedStateOf {
        Sections.all.associate { s -> s.key to Sections.build(s, categories, channelsByCat, hidden) }
    }

    private fun sectionShelves(pick: (Sections.Section) -> Boolean): List<Shelf> =
        Sections.all.filter(pick).mapNotNull { s ->
            sectionRows.value[s.key]?.takeIf { it.isNotEmpty() }?.let { Shelf(s.key, s.title, it) }
        }

    private val shelfStates = Tab.entries.associateWith { t -> derivedStateOf { buildShelves(t) } }

    fun shelves(tab: Tab): List<Shelf> = shelfStates.getValue(tab).value

    private fun buildShelves(tab: Tab): List<Shelf> = when (tab) {
        Tab.HOME -> buildList {
            favoriteChannels().takeIf { it.isNotEmpty() }?.let { add(Shelf(FAVORITES, "Favoris", it)) }
            recentChannels().takeIf { it.isNotEmpty() }?.let { add(Shelf(RECENT, "Regardées récemment", it)) }
            addAll(sectionShelves { true })
        }
        Tab.FRANCE -> sectionShelves { it.area == Sections.Area.FR }
        Tab.ARAB -> sectionShelves { it.area == Sections.Area.AR }
        Tab.SPORT -> sectionShelves { it.theme == Sections.Theme.SPORT }
        Tab.FILMS -> sectionShelves { it.theme == Sections.Theme.FILMS }
        Tab.KIDS -> sectionShelves { it.theme == Sections.Theme.KIDS }
        // Tout ce qui n'est pas dans une rangée DarTV : groupes affichés, puis masqués.
        Tab.MORE -> visibleCategories.filterNot { Sections.covers(it.name) }.map { shelfOf(it) } +
            hiddenCategories.map { shelfOf(it, hiddenTag = true) }
        Tab.GUIDE, Tab.SETTINGS -> emptyList()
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
                accountInfo = withContext(Dispatchers.IO) { client.login() }
                DiagLog.info("Connexion réussie à ${client.host}")
                prefs.account = account
                addingAccount = null
                loadAccountState()
                api = client
                screen = Screen.Loading
                refresh(initial = true)
            } catch (e: Exception) {
                loginError = e.message ?: "Connexion impossible"
                DiagLog.error("Connexion : ${loginError}")
            } finally {
                loggingIn = false
            }
        }
    }

    // ---------- Plusieurs fournisseurs ----------
    var accountList by mutableStateOf(prefs.accounts); private set
    val activeAccountId: String? get() = prefs.activeId
    val activeAccountLabel: String get() = prefs.active?.label ?: ""
    /** Écran de connexion ouvert pour AJOUTER un fournisseur (Retour revient au précédent). */
    var addingAccount by mutableStateOf<String?>(null); private set

    /** Recharge ce qui est propre au fournisseur en cours (favoris, reprises…). */
    private fun loadAccountState() {
        accountList = prefs.accounts
        hidden = prefs.hidden
        favorites = prefs.favorites
        recent = prefs.recent
        resumeList = Vod.resumeFromJson(prefs.vodResume)
        seriesResumeList = SeriesData.resumeFromJson(prefs.seriesResume)
        lastRefreshAt = prefs.lastRefresh.takeIf { it > 0 }
    }

    fun switchAccount(id: String) {
        val target = prefs.accounts.firstOrNull { it.id == id } ?: return
        if (id == prefs.activeId && api != null && screen != Screen.Login) { screen = Screen.Home; return }
        clearCatalog()
        prefs.activeId = id
        addingAccount = null
        loadAccountState()
        api = XtreamApi(target.account)
        start()
    }

    fun openAccounts() { screen = Screen.Accounts }

    fun addAccount() {
        val from = prefs.activeId
        clearCatalog()
        prefs.activeId = null
        addingAccount = from ?: ""
        loginError = null
        screen = Screen.Login
    }

    /** Retour pendant l'ajout : on revient au fournisseur d'avant. */
    fun cancelAddAccount(): Boolean {
        val back = addingAccount ?: return false
        addingAccount = null
        if (back.isNotEmpty() && prefs.accounts.any { it.id == back }) { switchAccount(back); return true }
        return false
    }

    fun deleteActiveAccount() {
        val id = prefs.activeId ?: return
        clearCatalog()
        prefs.removeAccount(id)
        accountList = prefs.accounts
        val next = accountList.firstOrNull()
        if (next != null) switchAccount(next.id) else { loadAccountState(); screen = Screen.Login }
    }

    fun logout() {
        prefs.logout()
        clearCatalog()
        accountList = prefs.accounts
        screen = Screen.Login
    }

    /** Oublie tout ce qui vient du fournisseur en cours (liste, catalogue, état affiché). */
    private fun clearCatalog() {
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
        // Films : catalogue et reprise propres à ce compte.
        vodDir.listFiles()?.forEach { it.delete() }
        vodRows.clear(); vodRowsAt.clear(); rawVodCategories = emptyList(); vodCategories = emptyList(); resumeList = emptyList()
        seriesRows.clear(); seriesRowsAt.clear(); rawSeriesCategories = emptyList(); seriesCategories = emptyList(); seriesResumeList = emptyList()
        world = World.LIVE
        vodState = VodState.IDLE
        clearSearch()
    }

    // ---------- Chargement ----------

    private fun start() {
        if (catFile.exists() && streamFile.exists()) {
            viewModelScope.launch {
                try {
                    val (c, s) = withContext(Dispatchers.Default) {
                        XtreamApi.parseCategories(catFile.readText()) to XtreamApi.parseChannels(streamFile)
                    }
                    applyData(c, s)
                    screen = Screen.Home
                    resumeIfWanted()
                } catch (e: Exception) {
                    screen = Screen.Loading
                }
                val fresh = System.currentTimeMillis() - prefs.lastRefresh < 6 * 3_600_000L
                if (screen != Screen.Home || !fresh) refresh(initial = screen != Screen.Home)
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
            val t0 = System.currentTimeMillis()
            try {
                // Infos du compte (expiration, connexions) : facultatif.
                runCatching {
                    val p0 = System.currentTimeMillis()
                    accountInfo = withContext(Dispatchers.IO) { client.login() }
                    serverPingMs = System.currentTimeMillis() - p0
                }.onFailure { DiagLog.error("Compte : ${it.message}") }
                // Liste des chaînes : téléchargée dans un fichier temporaire puis lue en flux.
                val tmp = File(streamFile.parentFile, "streams.json.tmp")
                val cj = withContext(Dispatchers.IO) {
                    val cats = client.categoriesJson()
                    client.downloadStreams(tmp)
                    cats
                }
                val (c, s) = withContext(Dispatchers.Default) {
                    XtreamApi.parseCategories(cj) to XtreamApi.parseChannels(tmp)
                }
                withContext(Dispatchers.IO) {
                    catFile.writeText(cj)
                    if (!tmp.renameTo(streamFile)) { tmp.copyTo(streamFile, overwrite = true); tmp.delete() }
                }
                applyData(c, s)
                lastRefreshAt = System.currentTimeMillis()
                prefs.lastRefresh = lastRefreshAt!!
                lastRefreshMs = lastRefreshAt!! - t0
                DiagLog.info("Liste mise à jour : ${s.size} chaînes, ${c.size} groupes en ${lastRefreshMs} ms")
                if (screen == Screen.Loading || screen is Screen.LoadError) {
                    screen = Screen.Home
                    resumeIfWanted()
                }
            } catch (e: Exception) {
                DiagLog.error("Mise à jour de la liste : ${e.message}")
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
        buildSearchIndex(streams)

        // Tri automatique appliqué uniquement aux groupes jamais vus.
        // Passage aux rangées DarTV (une seule fois) : les groupes repris dans une rangée sont ré-affichés.
        if (prefs.layoutVersion < 1 && prefs.known.isNotEmpty()) {
            hidden = hidden.filterNot { id -> categories.firstOrNull { it.id == id }?.let { Sections.covers(it.name) } == true }.toSet()
            prefs.hidden = hidden
        }
        prefs.layoutVersion = 1

        val known = prefs.known
        val newCats = categories.filter { it.id !in known }
        if (newCats.isNotEmpty()) {
            val newHidden = newCats.filterNot { isDefaultVisible(it.name) }.map { it.id }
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
        hidden = categories.filterNot { isDefaultVisible(it.name) }.map { it.id }.toSet()
        prefs.hidden = hidden
    }

    fun isFavorite(id: Int) = id in favorites

    fun toggleFavorite(id: Int) {
        favorites = if (id in favorites) favorites - id else favorites + id
        prefs.favorites = favorites
    }

    // ---------- Navigation ----------

    // ---------- Télécommande web ----------
    /** Chaîne en cours de lecture (pour la télécommande), null hors lecture. */
    var nowPlaying by mutableStateOf<Channel?>(null)
    /** Adresse de la télécommande web (ex. http://192.168.1.20:8080), null si inactive. */
    var remoteUrl by mutableStateOf<String?>(null)
    /** Contrôle de la box (service d'accessibilité) activé ? Mis à jour à chaque retour dans DarTV. */
    var boxControlEnabled by mutableStateOf(false)

    /** Identifiants envoyés depuis le téléphone (serveur, utilisateur, mot de passe). */
    var remoteLogin by mutableStateOf<Triple<String, String, String>?>(null)

    /** Champ texte actif (enregistré quand un champ prend le focus). */
    var textTarget by mutableStateOf<TextTarget?>(null)

    /** Cible par défaut quand aucun champ n'a le focus : la recherche du Guide TV. */
    fun currentTextTarget(): TextTarget? = textTarget ?: if (screen == Screen.Home && selectedTab == Tab.GUIDE) {
        TextTarget("Recherche du Guide TV", false, { guideQuery }, { guideQuery = it })
    } else null

    fun goToTab(t: Tab) {
        world = World.LIVE
        if (screen is Screen.Player || screen is Screen.MoviePlayer || screen is Screen.SeriesDetail || screen == Screen.Groups || screen == Screen.Diagnostic || screen == Screen.SystemCheck || screen == Screen.RemoteInfo) {
            nowPlaying = null
            screen = Screen.Home
        }
        selectedTab = t
    }

    fun playChannel(id: Int): Boolean {
        val ch = channelsById[id] ?: return false
        val list = channelsByCat[ch.categoryId].orEmpty()
        val i = list.indexOfFirst { it.id == id }
        if (i < 0) return false
        play(list, i, ch.categoryId)
        return true
    }

    fun groupLabel(categoryId: String): String =
        categoryById.value[categoryId]?.let { GroupRules.prettyName(it.name) } ?: ""

    /**
     * Recherche dans toutes les chaînes ; groupes affichés d'abord.
     * À appeler hors du thread principal (des dizaines de milliers de chaînes à parcourir).
     */
    fun searchAll(normalizedQuery: String, limit: Int): List<Channel> {
        val hid = hidden
        val hits = channelsById.values.filter { ch -> searchKey(ch).contains(normalizedQuery) }
        return hits.sortedWith(compareBy({ it.categoryId in hid }, { it.name.length }, { it.name })).take(limit)
    }

    fun play(channels: List<Channel>, index: Int, shelfKey: String? = null) {
        if (channels.isEmpty()) return
        lastShelf = shelfKey
        screen = Screen.Player(channels, index.coerceIn(channels.indices))
    }

    /** Rangée choisie dans le panneau de zapping : re-sélectionnée en revenant à l'accueil. */
    fun rememberShelf(key: String) {
        if (key != "__now__") lastShelf = key
    }

    fun markWatched(id: Int) {
        recent = (listOf(id) + recent.filter { it != id }).take(15)
        prefs.recent = recent
    }

    fun closePlayer(lastChannelId: Int) {
        nowPlaying = null
        lastPlayed = lastChannelId
        screen = Screen.Home
    }

    fun openGroups() { screen = Screen.Groups }
    fun openDiagnostic() { screen = Screen.Diagnostic }
    fun openSystemCheck() { screen = Screen.SystemCheck }
    fun openRemoteInfo() { screen = Screen.RemoteInfo }
    fun closeDiagnostic() { screen = Screen.Home }

    /** Groupe affiché par défaut : repris dans une rangée DarTV, ou ancienne règle (France/arabe en Info, Sport, Films). */
    private fun isDefaultVisible(name: String) = Sections.covers(name) || GroupRules.isDefaultVisible(name)

    /** Léger → Compact → Logos → Léger. */
    fun nextDisplayMode() {
        displayMode = DisplayMode.entries[(displayMode.ordinal + 1) % DisplayMode.entries.size]
        prefs.display = displayMode.name
    }

    fun toggleAutoResume() {
        autoResume = !autoResume
        prefs.autoResume = autoResume
    }

    private var resumed = false

    /** Au démarrage : relance la dernière chaîne si l'option est activée (une seule fois). */
    private fun resumeIfWanted() {
        if (resumed || !autoResume) return
        resumed = true
        val ch = channelsById[prefs.lastChannel] ?: return
        val list = channelsByCat[ch.categoryId].orEmpty()
        val i = list.indexOfFirst { it.id == ch.id }
        if (i >= 0) play(list, i, ch.categoryId)
    }

    fun pingServer() {
        val client = api ?: return
        viewModelScope.launch {
            val t0 = System.currentTimeMillis()
            try {
                accountInfo = withContext(Dispatchers.IO) { client.login() }
                serverPingMs = System.currentTimeMillis() - t0
                DiagLog.info("Test serveur OK : $serverPingMs ms")
            } catch (e: Exception) {
                serverPingMs = null
                DiagLog.error("Test serveur : ${e.message}")
            }
        }
    }

    fun reportZap(name: String, ext: String, ms: Long) {
        lastZapMs = ms
        DiagLog.info("« $name » démarrée en $ms ms (${ext.uppercase()})")
    }

    fun reportPlaybackError(name: String, ext: String, code: String, next: String?) {
        DiagLog.error("« $name » ${ext.uppercase()} : $code" + (next?.let { " → $it" } ?: ""))
    }

    private var tsFailStreak = 0

    /**
     * Format qui a marché. On garde TS (bien plus rapide) par défaut ; on ne passe en M3U8
     * pour de bon que si TS échoue sur 3 chaînes d'affilée.
     */
    fun onFormatWorked(ext: String, switched: Boolean) {
        if (ext == "ts") {
            tsFailStreak = 0
            prefs.format = "ts"
        } else if (switched && prefs.format == "ts") {
            tsFailStreak++
            if (tsFailStreak >= 3) {
                prefs.format = "m3u8"
                DiagLog.info("Le serveur préfère M3U8 : format par défaut changé")
            }
        }
    }
    fun closeGroups() { screen = Screen.Home }

    // ---------- Lecture ----------

    fun streamUrl(ch: Channel, ext: String): String = api?.streamUrl(ch.id, ext) ?: ""

    /** Programme brut (diagnostic, télécommande web). Appelé hors du thread principal. */
    fun rawEpg(id: Int): org.json.JSONObject = api?.rawShortEpg(id) ?: org.json.JSONObject()

    /** Catalogue films / séries brut (télécommande web). Appelé hors du thread principal. */
    fun catalogJson(action: String, categoryId: String?): String =
        api?.catalogJson(action, categoryId) ?: "[]"

    suspend fun loadEpg(id: Int): List<EpgEntry> = withContext(Dispatchers.IO) {
        runCatching { api?.shortEpg(id) }.getOrNull().orEmpty()
    }

    // ---------- Guide TV ----------
    var guideCountry by mutableStateOf<Int?>(null)   // null = tous, 0 = France, 1 = Tunisie/arabe, -1 = autres
    var guideTheme by mutableStateOf<Int?>(null)     // null = tous, 0 Info, 1 Sport, 2 Films, -1 autres
    var guideGroup by mutableStateOf(GROUPS_VISIBLE) // GROUPS_VISIBLE, GROUPS_ALL ou id de groupe
    var guideQuery by mutableStateOf("")

    /** Programmes par chaîne (chargés à la demande, ligne par ligne). */
    val epgCache = mutableStateMapOf<Int, List<EpgEntry>>()
    private val epgLoading = mutableSetOf<Int>()
    private val epgFetchedAt = HashMap<Int, Long>()
    private val epgLimiter = Semaphore(4)

    /** Programme d'une chaîne, redemandé au plus toutes les 30 minutes. */
    fun requestEpg(id: Int) {
        val fresh = System.currentTimeMillis() - (epgFetchedAt[id] ?: 0L) < 30 * 60_000L
        if ((id in epgCache && fresh) || !epgLoading.add(id)) return
        viewModelScope.launch {
            suspend fun fetch(sid: Int) = epgLimiter.withPermit {
                withContext(Dispatchers.IO) { runCatching { api?.shortEpg(sid, limit = 12) }.getOrNull().orEmpty() }
            }
            var list = fetch(id)
            // Le fournisseur n'a souvent pas de programme pour la version 4K :
            // on prend celui d'une autre version de la même chaîne (HD, VIP…).
            if (list.isEmpty()) {
                for (alt in otherVersions(id).take(3)) {
                    list = fetch(alt)
                    if (list.isNotEmpty()) break
                }
            }
            epgCache[id] = list
            epgFetchedAt[id] = System.currentTimeMillis()
            epgLoading.remove(id)
        }
    }

    // ---------- Films à la demande ----------
    // Rien n'est chargé tant que l'onglet Films n'est pas ouvert ; listes gardées 6 h sur la box.

    enum class VodState { IDLE, LOADING, READY, EMPTY, ERROR }

    var vodState by mutableStateOf(VodState.IDLE); private set
    /** Rangées par onglet : « films » et « kids ». */
    val vodRows = mutableStateMapOf<String, List<MovieRow>>()
    private val vodRowsAt = HashMap<String, Long>()

    /** Monde affiché : toujours le direct au démarrage (non retenu d'une fois sur l'autre). */
    var world by mutableStateOf(World.LIVE); private set
    var vodTab by mutableStateOf(VodTab.FILMS)

    fun enterVod() {
        world = World.VOD
    }

    /** Retour au direct : la mémoire des affiches est rendue tout de suite. */
    fun leaveVod() {
        world = World.LIVE
        runCatching { coil.Coil.imageLoader(getApplication()).memoryCache?.clear() }
    }
    var vodCategories by mutableStateOf<List<Category>>(emptyList()); private set
    var resumeList by mutableStateOf(Vod.resumeFromJson(prefs.vodResume)); private set
    /** Après un film : l'onglet Films re-sélectionne les rangées de films. */
    var backFromMovie by mutableStateOf(false)
    private var vodLoadedAt = 0L
    private val vodDir = File(app.cacheDir, "vod").apply { mkdirs() }
    private val movieInfos = HashMap<Int, MovieInfo?>()

    /** Réponse du serveur gardée 6 h sur la box ; ancienne copie si le serveur ne répond pas. */
    private suspend fun cached(name: String, fetch: () -> String): String = withContext(Dispatchers.IO) {
        val f = File(vodDir, name)
        if (f.exists() && System.currentTimeMillis() - f.lastModified() < 6 * 3_600_000L) return@withContext f.readText()
        try {
            fetch().also { f.writeText(it) }
        } catch (e: Exception) {
            if (f.exists()) f.readText() else throw e
        }
    }

    private var rawVodCategories: List<Category> = emptyList()

    /** Liste des catégories de films (une fois toutes les 6 h). */
    private suspend fun ensureVodCategories(client: XtreamApi): List<Category> {
        if (rawVodCategories.isNotEmpty() && System.currentTimeMillis() - vodLoadedAt < 6 * 3_600_000L) return rawVodCategories
        val cats = withContext(Dispatchers.Default) {
            XtreamApi.parseCategories(cached("categories.json") { client.vodCategoriesJson() })
        }
        rawVodCategories = cats
        vodCategories = Vod.browseOrder(cats)
        vodLoadedAt = System.currentTimeMillis()
        return cats
    }

    /** Charge les rangées d'un onglet (« films » ou « kids ») quand il s'ouvre ; gardées 6 h. */
    fun loadVod(group: String) {
        val client = api ?: return
        if (vodState == VodState.LOADING) return
        if (vodRows.containsKey(group) && System.currentTimeMillis() - (vodRowsAt[group] ?: 0L) < 6 * 3_600_000L) return
        vodState = VodState.LOADING
        viewModelScope.launch {
            try {
                val cats = ensureVodCategories(client)
                val rows = ArrayList<MovieRow>()
                for ((rule, cat) in Vod.pick(cats, group)) {
                    val movies = runCatching {
                        val raw = cached("cat_${cat.id}.json") { client.vodStreamsJson(cat.id) }
                        withContext(Dispatchers.Default) { Vod.newest(Vod.parseMovies(raw, cat.id), 30) }
                    }.getOrDefault(emptyList())
                    if (movies.isNotEmpty()) {
                        rows += MovieRow(rule.key, rule.title, cat.id, movies)
                        vodRows[group] = rows.toList() // les rangées apparaissent au fur et à mesure
                    }
                }
                if (rows.isEmpty()) vodRows[group] = emptyList()
                vodRowsAt[group] = System.currentTimeMillis()
                vodState = if (rows.isEmpty() && cats.isEmpty()) VodState.EMPTY else VodState.READY
                DiagLog.info("Films ($group) : ${cats.size} catégories, ${rows.size} rangées")
            } catch (e: Exception) {
                vodState = VodState.ERROR
                DiagLog.error("Films : ${e.message}")
            }
        }
    }

    /** Catégories pour « Parcourir » (sans charger de rangées). */
    fun loadVodCategories() {
        val client = api ?: return
        if (vodCategories.isNotEmpty()) return
        viewModelScope.launch { runCatching { ensureVodCategories(client) }.onFailure { vodState = VodState.ERROR } }
    }

    /** Tous les films d'une catégorie (écran « Parcourir »), nouveautés d'abord. */
    suspend fun moviesOf(categoryId: String): List<Movie> {
        val client = api ?: return emptyList()
        return runCatching {
            val raw = cached("cat_$categoryId.json") { client.vodStreamsJson(categoryId) }
            withContext(Dispatchers.Default) { Vod.newest(Vod.parseMovies(raw, categoryId), Int.MAX_VALUE) }
        }.getOrDefault(emptyList())
    }

    /** Résumé, genre, durée : demandés quand on s'arrête sur un film, gardés en mémoire. */
    suspend fun movieInfo(id: Int): MovieInfo? {
        if (movieInfos.containsKey(id)) return movieInfos[id]
        val client = api ?: return null
        val info = withContext(Dispatchers.IO) { runCatching { Vod.parseInfo(client.vodInfoJson(id)) }.getOrNull() }
        if (movieInfos.size > 300) movieInfos.clear()
        movieInfos[id] = info
        return info
    }

    fun movieUrl(m: Movie): String =
        (if (m.seriesId > 0) api?.episodeUrl(m.id, m.ext) else api?.movieUrl(m.id, m.ext)) ?: ""

    // ---------- Séries ----------
    val seriesRows = mutableStateMapOf<String, List<SeriesRow>>()
    private val seriesRowsAt = HashMap<String, Long>()
    var seriesCategories by mutableStateOf<List<Category>>(emptyList()); private set
    private var rawSeriesCategories: List<Category> = emptyList()
    private var seriesCatsAt = 0L
    var seriesLoading by mutableStateOf(false); private set
    var seriesResumeList by mutableStateOf(SeriesData.resumeFromJson(prefs.seriesResume)); private set
    private var currentSeries: Series? = null

    private suspend fun ensureSeriesCategories(client: XtreamApi): List<Category> {
        if (rawSeriesCategories.isNotEmpty() && System.currentTimeMillis() - seriesCatsAt < 6 * 3_600_000L) return rawSeriesCategories
        val cats = withContext(Dispatchers.Default) {
            XtreamApi.parseCategories(cached("series_categories.json") { client.seriesCategoriesJson() })
        }
        rawSeriesCategories = cats
        seriesCategories = Vod.browseOrder(cats)
        seriesCatsAt = System.currentTimeMillis()
        return cats
    }

    /** Rangées de séries d'un onglet (« series » ou « kids_series ») ; gardées 6 h. */
    fun loadSeries(group: String) {
        val client = api ?: return
        if (seriesLoading) return
        if (seriesRows.containsKey(group) && System.currentTimeMillis() - (seriesRowsAt[group] ?: 0L) < 6 * 3_600_000L) return
        seriesLoading = true
        viewModelScope.launch {
            try {
                val cats = ensureSeriesCategories(client)
                val rows = ArrayList<SeriesRow>()
                for ((rule, cat) in Vod.pick(cats, group)) {
                    val items = runCatching {
                        val raw = cached("series_cat_${cat.id}.json") { client.seriesJson(cat.id) }
                        withContext(Dispatchers.Default) { SeriesData.newest(SeriesData.parseList(raw, cat.id), 30) }
                    }.getOrDefault(emptyList())
                    if (items.isNotEmpty()) {
                        rows += SeriesRow(rule.key, rule.title, cat.id, items)
                        seriesRows[group] = rows.toList()
                    }
                }
                if (rows.isEmpty()) seriesRows[group] = emptyList()
                seriesRowsAt[group] = System.currentTimeMillis()
                DiagLog.info("Séries ($group) : ${cats.size} catégories, ${rows.size} rangées")
            } catch (e: Exception) {
                seriesRows[group] = emptyList()
                DiagLog.error("Séries : ${e.message}")
            } finally {
                seriesLoading = false
            }
        }
    }

    fun loadSeriesCategories() {
        val client = api ?: return
        if (seriesCategories.isNotEmpty()) return
        viewModelScope.launch { runCatching { ensureSeriesCategories(client) } }
    }

    /** Toutes les séries d'une catégorie (« Parcourir »). */
    suspend fun seriesOf(categoryId: String): List<Series> {
        val client = api ?: return emptyList()
        return runCatching {
            val raw = cached("series_cat_$categoryId.json") { client.seriesJson(categoryId) }
            withContext(Dispatchers.Default) { SeriesData.newest(SeriesData.parseList(raw, categoryId), Int.MAX_VALUE) }
        }.getOrDefault(emptyList())
    }

    /** Épisodes d'une série (gardés 6 h). */
    suspend fun episodes(s: Series): List<Episode> {
        val client = api ?: return emptyList()
        return runCatching {
            val raw = cached("series_${s.id}.json") { client.seriesInfoJson(s.id) }
            withContext(Dispatchers.Default) { SeriesData.parseEpisodes(raw) }
        }.getOrDefault(emptyList())
    }

    fun openSeries(s: Series) {
        currentSeries = s
        screen = Screen.SeriesDetail(s)
    }

    fun closeSeries() {
        backFromMovie = true
        world = World.VOD
        screen = Screen.Home
    }

    private fun Episode.asMovie(s: Series) = Movie(
        id = id, name = "${s.title} · S$season E$num", icon = image ?: s.cover, rating = null, ext = ext, added = 0L,
        categoryId = s.categoryId, seriesId = s.id, season = season, episode = num,
    )

    /** Lance un épisode ; les suivants s'enchaînent à la fin. */
    fun playEpisode(s: Series, all: List<Episode>, index: Int) {
        currentSeries = s
        val e = all[index]
        val r = seriesResumeList.firstOrNull { it.series.id == s.id && it.episodeId == e.id }
        nowPlaying = null
        screen = Screen.MoviePlayer(e.asMovie(s), r?.positionMs ?: 0L, all.drop(index + 1).take(40).map { it.asMovie(s) })
    }

    /** Fin d'un épisode : on passe au suivant. */
    fun playNext(next: List<Movie>) {
        if (next.isEmpty()) return
        screen = Screen.MoviePlayer(next.first(), 0L, next.drop(1))
    }

    private fun saveSeriesResume(m: Movie, positionMs: Long, durationMs: Long) {
        val s = currentSeries?.takeIf { it.id == m.seriesId }
            ?: seriesResumeList.firstOrNull { it.series.id == m.seriesId }?.series ?: return
        val rest = seriesResumeList.filter { it.series.id != s.id }
        val r = SeriesResume(s, m.id, m.season, m.episode, positionMs.coerceAtLeast(0), durationMs)
        seriesResumeList = (listOf(r) + rest).take(20)
        prefs.seriesResume = SeriesData.resumeToJson(seriesResumeList)
    }

    /** Dernier épisode d'une série terminé : elle sort de « Reprendre ». */
    fun finishSeries(seriesId: Int) {
        seriesResumeList = seriesResumeList.filter { it.series.id != seriesId }
        prefs.seriesResume = SeriesData.resumeToJson(seriesResumeList)
    }

    fun resumeOf(s: Series): SeriesResume? = seriesResumeList.firstOrNull { it.series.id == s.id }

    fun playMovie(m: Movie) {
        val r = resumeList.firstOrNull { it.movie.id == m.id }
        nowPlaying = null
        screen = Screen.MoviePlayer(r?.movie?.copy(name = m.name, icon = m.icon ?: r.movie.icon) ?: m, r?.positionMs ?: 0L)
    }

    /** Position retenue (au-delà de 2 min, avant les 5 dernières %) ; film fini = retiré de « Reprendre ». */
    fun saveResume(m: Movie, positionMs: Long, durationMs: Long) {
        if (m.seriesId > 0) {
            // Série : on retient l'épisode même tout juste commencé, pour reprendre au bon épisode.
            if (durationMs > 0 || positionMs > 0) saveSeriesResume(m, positionMs, durationMs)
            return
        }
        val rest = resumeList.filter { it.movie.id != m.id }
        val keep = durationMs > 0 && positionMs > 120_000 && positionMs < durationMs * 0.95
        resumeList = (if (keep) listOf(Resume(m, positionMs, durationMs)) + rest else rest).take(20)
        prefs.vodResume = Vod.resumeToJson(resumeList)
    }

    fun closeMovie(m: Movie? = null) {
        val s = currentSeries
        if (m != null && m.seriesId > 0 && s != null && s.id == m.seriesId) {
            screen = Screen.SeriesDetail(s)
            return
        }
        backFromMovie = true
        world = World.VOD
        screen = Screen.Home
    }

    // ---------- Recherche de films et de séries ----------
    // Le fournisseur n'a pas de recherche : on télécharge la liste complète des films, puis celle
    // des séries (une seule demande chacune, gardée 6 h sur la box), et on cherche dedans.
    // Jamais de rafale de demandes : après un échec, on attend 10 minutes avant de réessayer.

    private class SearchEntry(val key: String, val movie: Movie?, val series: Series?)

    var searchText by mutableStateOf("")
    var searchMovies by mutableStateOf<List<Movie>>(emptyList()); private set
    var searchSeries by mutableStateOf<List<Series>>(emptyList()); private set
    var searchStatus by mutableStateOf<String?>(null); private set
    var searching by mutableStateOf(false); private set
    private var fullMovies: List<SearchEntry>? = null
    private var fullSeries: List<SearchEntry>? = null
    private val catalogFailedAt = HashMap<String, Long>()
    private var searchJob: kotlinx.coroutines.Job? = null

    private fun clearSearch() {
        searchJob?.cancel()
        fullMovies = null; fullSeries = null; catalogFailedAt.clear()
        searchText = ""; searchMovies = emptyList(); searchSeries = emptyList(); searchStatus = null; searching = false
    }

    fun search(query: String) {
        val client = api ?: return
        val words = searchWords(query)
        searchText = query
        searchJob?.cancel()
        if (words.isEmpty()) { searchMovies = emptyList(); searchSeries = emptyList(); searchStatus = null; return }
        searching = true
        searchJob = viewModelScope.launch {
            try {
                if (fullMovies == null) searchStatus = "Première recherche : téléchargement de la liste des films (une seule fois)…"
                val movies = fullMovies ?: loadCatalog(client, "get_vod_streams").also { fullMovies = it }
                searchMovies = withContext(Dispatchers.Default) { findEntries(movies, words).mapNotNull { it.movie } }
                if (fullSeries == null) searchStatus = "Première recherche : téléchargement de la liste des séries (une seule fois)…"
                val series = fullSeries ?: loadCatalog(client, "get_series").also { fullSeries = it }
                searchSeries = withContext(Dispatchers.Default) { findEntries(series, words).mapNotNull { it.series } }
                searchStatus = if (searchMovies.isEmpty() && searchSeries.isEmpty()) "Aucun film ni série pour « $query »."
                    else "${searchMovies.size} film(s) et ${searchSeries.size} série(s) pour « $query »"
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                searchStatus = e.message ?: "Recherche impossible pour le moment"
                DiagLog.error("Recherche : ${e.message}")
            } finally {
                searching = false
            }
        }
    }

    private fun findEntries(list: List<SearchEntry>, words: List<String>): List<SearchEntry> {
        val out = ArrayList<SearchEntry>()
        for (e in list) {
            if (words.all { e.key.contains(it) }) {
                out += e
                if (out.size >= 150) break
            }
        }
        return out
    }

    /** Liste complète, depuis le fichier gardé 6 h, sinon une seule demande au serveur. */
    private suspend fun loadCatalog(client: XtreamApi, action: String): List<SearchEntry> = withContext(Dispatchers.IO) {
        val f = File(vodDir, "all_$action.json")
        val fresh = f.exists() && System.currentTimeMillis() - f.lastModified() < 6 * 3_600_000L
        if (!fresh) {
            val failed = catalogFailedAt[action] ?: 0L
            if (System.currentTimeMillis() - failed < 10 * 60_000L) {
                if (!f.exists()) throw XtreamException("Liste indisponible pour le moment : réessayez dans quelques minutes.")
            } else {
                val tmp = File(vodDir, "all_$action.json.tmp")
                try {
                    client.downloadCatalog(action, tmp)
                    if (!tmp.renameTo(f)) { tmp.copyTo(f, overwrite = true); tmp.delete() }
                } catch (e: Exception) {
                    catalogFailedAt[action] = System.currentTimeMillis()
                    tmp.delete()
                    if (!f.exists()) throw e // sinon l'ancienne copie suffit
                }
            }
        }
        withContext(Dispatchers.Default) { parseCatalog(f, action == "get_series") }
    }

    /** Lecture en flux : on ne garde que ce qu'il faut pour afficher et lancer. */
    private fun parseCatalog(file: File, series: Boolean): List<SearchEntry> {
        val out = ArrayList<SearchEntry>(40_000)
        android.util.JsonReader(file.bufferedReader(Charsets.UTF_8, 64 * 1024)).use { r ->
            r.beginArray()
            while (r.hasNext()) {
                var id = -1
                var name = ""
                var icon = ""
                var rating = ""
                var ext = ""
                var cat = ""
                var added = 0L
                var plot = ""
                var genre = ""
                var year = ""
                r.beginObject()
                while (r.hasNext()) {
                    val k = r.nextName()
                    val t = r.peek()
                    if (t != android.util.JsonToken.STRING && t != android.util.JsonToken.NUMBER) { r.skipValue(); continue }
                    val v = r.nextString()
                    when (k) {
                        "stream_id", "series_id" -> id = v.toDoubleOrNull()?.toInt() ?: -1
                        "name" -> name = v.trim()
                        "stream_icon", "cover" -> icon = v
                        "rating" -> rating = v
                        "container_extension" -> ext = v
                        "category_id" -> cat = v
                        "added", "last_modified" -> added = v.toLongOrNull() ?: 0L
                        "plot" -> plot = v.take(300)
                        "genre" -> genre = v
                        "releaseDate", "release_date" -> if (year.isEmpty()) year = v.take(4)
                    }
                }
                r.endObject()
                if (id < 0 || name.isEmpty() || GroupRules.isAdult(name)) continue
                val key = " " + searchWords(name).joinToString(" ") + " "
                val img = icon.takeIf { it.startsWith("http") }
                val rate = rating.toDoubleOrNull()?.takeIf { it > 0 }
                out += if (series) {
                    SearchEntry(key, null, Series(id, name, img, rate, added, cat, plot, genre, year.takeIf { it.length == 4 && it.all(Char::isDigit) }))
                } else {
                    SearchEntry(key, Movie(id, name, img, rate, ext.ifBlank { "mp4" }, added, cat), null)
                }
            }
            r.endArray()
        }
        out.trimToSize()
        return out
    }

    private fun searchWords(s: String): List<String> =
        Sections.normalize(s).map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("").split(' ').filter { it.isNotBlank() }


    // ---------- Matchs du jour ----------
    var matches by mutableStateOf<List<Matches.Match>>(emptyList()); private set
    var matchesScanning by mutableStateOf(false); private set
    private var matchesAt = 0L
    private val majorSport = Regex("BEIN|CANAL|RMC|EUROSPORT|EQUIPE|DAZN|SSC|KASS|AD SPORT|ABU DHABI|DUBAI|ON TIME|ARRYADIA|SPORT ?TV|PREMIER|LIGUE|FOOT")

    /**
     * Lit le programme des chaînes de sport (onglet Sport ouvert) et en tire les matchs du jour.
     * Au plus une fois toutes les 10 minutes ; rien ne tourne pendant la lecture d'une chaîne.
     */
    fun scanMatches() {
        val t0 = System.currentTimeMillis()
        if (matchesScanning || t0 - matchesAt < 10 * 60_000L) return
        val rows = sectionRows.value
        // France, Canal+ et arabe en alternance, grands diffuseurs d'abord : aucune rangée
        // n'est laissée de côté par la limite (les beIN arabes passaient après 150 chaînes).
        val lists = listOf("s_fr_sport", "s_canal", "s_ar_sport").map { rows[it].orEmpty() }
        val mixed = ArrayList<Channel>()
        for (i in 0 until (lists.maxOfOrNull { it.size } ?: 0)) lists.forEach { l -> l.getOrNull(i)?.let(mixed::add) }
        val chans = mixed
            .distinctBy { it.id }
            .sortedBy { !majorSport.containsMatchIn(Sections.normalize(it.name)) }
            .take(200)
        if (chans.isEmpty()) return
        matchesScanning = true
        viewModelScope.launch {
            chans.forEach { requestEpg(it.id) }
            val dayEnd = java.util.Calendar.getInstance().apply {
                set(java.util.Calendar.HOUR_OF_DAY, 23); set(java.util.Calendar.MINUTE, 59); set(java.util.Calendar.SECOND, 59)
            }.timeInMillis
            for (round in 0 until 120) {
                delay(1_500)
                val now = System.currentTimeMillis()
                val programmes = chans.map { it to epgCache[it.id].orEmpty() }
                matches = withContext(Dispatchers.Default) { Matches.collect(programmes, now, dayEnd) }
                if (epgLoading.isEmpty()) break
            }
            matchesAt = System.currentTimeMillis()
            matchesScanning = false
        }
    }

    /** Autres versions d'une chaîne (même nom sans qualité, même pays), préparées en arrière-plan. */
    @Volatile private var versions: Map<String, List<Int>> = emptyMap()

    private fun versionKey(ch: Channel): String =
        "${categoryById.value[ch.categoryId]?.let { GroupRules.country(it.name) }}|${Sections.channelKey(ch.name)}"

    private fun otherVersions(id: Int): List<Int> {
        val ch = channelsById[id] ?: return emptyList()
        return versions[versionKey(ch)].orEmpty().filter { it != id }
    }

    private fun matches(code: Int?, value: Int?) = code == null || (code == -1 && value == null) || code == value

    /** Groupes correspondant aux filtres Pays / Thème (pour la liste déroulante « Groupe »). */
    fun guideCategories(visibleOnly: Boolean = guideGroup == GROUPS_VISIBLE): List<Category> = categories
        .filter { matches(guideCountry, GroupRules.country(it.name)) && matches(guideTheme, GroupRules.topic(it.name)) }
        .filter { !visibleOnly || it.id !in hidden }
        .sortedWith(compareBy({ GroupRules.rank(it.name) }, { it.name.lowercase() }))

    /** Noms de chaînes normalisés pour la recherche, préparés en arrière-plan après chaque chargement. */
    @Volatile private var searchKeys: Map<Int, String> = emptyMap()
    private var indexJob: kotlinx.coroutines.Job? = null

    private fun buildSearchIndex(streams: List<Channel>) {
        indexJob?.cancel()
        indexJob = viewModelScope.launch(Dispatchers.Default) {
            val m = HashMap<Int, String>(streams.size * 2)
            for (ch in streams) m[ch.id] = normalize(ch.name)
            searchKeys = m
            val cats = categories.associate { it.id to GroupRules.country(it.name) }
            val v = HashMap<String, MutableList<Int>>()
            for (ch in streams) {
                if (Sections.isSeparator(ch.name)) continue
                v.getOrPut("${cats[ch.categoryId]}|${Sections.channelKey(ch.name)}") { ArrayList(2) }.add(ch.id)
            }
            versions = v
        }
    }

    private fun searchKey(ch: Channel): String = searchKeys[ch.id] ?: normalize(ch.name)

    private val accents = Regex("\\p{Mn}+")

    fun normalize(s: String): String =
        java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
            .replace(accents, "").lowercase()

    /** Chaînes affichées dans le Guide selon tous les filtres. */
    suspend fun guideChannels(): List<Channel> = withContext(Dispatchers.Default) {
        val cats = guideCategories().let { list ->
            if (guideGroup == GROUPS_VISIBLE || guideGroup == GROUPS_ALL) list
            else categories.filter { it.id == guideGroup }
        }
        val q = normalize(guideQuery.trim())
        cats.asSequence()
            .flatMap { channelsByCat[it.id].orEmpty().asSequence() }
            .filter { ch -> q.isEmpty() || searchKey(ch).contains(q) }
            .distinctBy { it.id }
            .toList()
    }
}
