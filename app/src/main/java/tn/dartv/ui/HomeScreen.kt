package tn.dartv.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Glow
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Tab as TvTab
import androidx.tv.material3.TabRow
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import tn.dartv.AppViewModel
import tn.dartv.Tab
import tn.dartv.data.Channel
import tn.dartv.data.EpgEntry
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val SidePad = 56.dp
private val CardShape = RoundedCornerShape(14.dp)

@Composable
fun HomeScreen(vm: AppViewModel) {
    val tab = vm.selectedTab
    val shelves = vm.shelves(tab)

    // Lus seulement par le bandeau du haut : changer de carte ne redessine plus tout l'écran.
    val focused = remember { mutableStateOf<Channel?>(null) }
    val focusedShelf = remember { mutableStateOf("") }
    val focusedMovie = remember { mutableStateOf<tn.dartv.data.Movie?>(null) }
    val films = tab == Tab.FILMS
    val movieFocus = remember { FocusRequester() }
    val fromMovie = remember { films && vm.backFromMovie }

    // Retour du lecteur : on re-sélectionne la chaîne regardée.
    val returnShelf = shelves.indexOfFirst { it.key == vm.lastShelf }
        .takeIf { it >= 0 && vm.lastPlayed != null }
    val returnCard = returnShelf?.let { s -> shelves[s].channels.indexOfFirst { it.id == vm.lastPlayed } }
        ?.takeIf { it >= 0 }
    val initialFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        // Retour d'un film : on revient sur les affiches, pas sur les chaînes.
        if (fromMovie) {
            vm.backFromMovie = false
            delay(100)
            if (runCatching { movieFocus.requestFocus() }.isSuccess) return@LaunchedEffect
        }
        runCatching { initialFocus.requestFocus() }
    }
    // Onglet Films : catalogue chargé seulement maintenant (et gardé 6 h).
    LaunchedEffect(tab) { if (films) vm.loadVod() }
    // Onglet Sport : on cherche les matchs du jour dans le programme (au plus toutes les 10 min).
    LaunchedEffect(tab) { if (tab == Tab.SPORT) vm.scanMatches() }

    Box(Modifier.fillMaxSize()) {
        Backdrop()

        Column(Modifier.fillMaxSize()) {
            TopBar(vm, tab, focusFirst = shelves.isEmpty() || tab == Tab.SETTINGS || tab == Tab.GUIDE, initialFocus)

            if (tab == Tab.GUIDE) {
                GuidePane(vm)
                return@Column
            }

            if (tab == Tab.SETTINGS) {
                SettingsPane(vm)
                return@Column
            }

            val first = shelves.firstOrNull { it.channels.isNotEmpty() }
            val movie = focusedMovie.value
            if (films && movie != null) MovieHero(vm, movie, focusedShelf.value)
            else FocusedHero(vm, focused, focusedShelf, first)

            if (shelves.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "Aucun groupe ici.\nAffichez-en dans Réglages → Gérer les groupes.",
                        color = Color.Gray,
                    )
                }
                return@Column
            }

            val withMatches = tab == Tab.SPORT
            val resume = if (films) vm.resumeList else emptyList()
            val movieRows = if (films) vm.movieRows else emptyList()
            // Éléments placés avant les rangées de chaînes (pour retrouver la bonne position au retour).
            val extra = when {
                withMatches -> 1
                films -> (if (resume.isNotEmpty()) 1 else 0) + movieRows.size + 3
                else -> 0
            }
            val columnState = rememberLazyListState(
                initialFirstVisibleItemIndex = if (fromMovie) 0 else returnShelf?.let { it + extra } ?: 0,
            )
            // Les rangées de films arrivent après l'ouverture de l'onglet : on remonte en haut pour
            // les montrer (sinon la liste reste calée sur les chaînes, insérées avant elles).
            val firstRowKey = movieRows.firstOrNull()?.key
            LaunchedEffect(firstRowKey) {
                if (films && firstRowKey != null && focusedMovie.value == null && focused.value == null) columnState.scrollToItem(0)
            }
            val onMovieFocus: (tn.dartv.data.Movie, String) -> Unit = { m, row ->
                focusedMovie.value = m
                focusedShelf.value = row
            }
            LazyColumn(
                state = columnState,
                contentPadding = PaddingValues(bottom = 48.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (withMatches) {
                    item(key = "__matches__") {
                        MatchesRow(vm) { ch -> focused.value = ch; focusedShelf.value = "Matchs du jour" }
                    }
                }
                if (films) {
                    if (resume.isNotEmpty()) {
                        item(key = "__resume__") {
                            MovieRowView(
                                "Reprendre",
                                resume.map { it.movie },
                                progress = { m -> resume.firstOrNull { it.movie.id == m.id }?.fraction },
                                firstFocus = movieFocus,
                                onFocus = { onMovieFocus(it, "Reprendre") },
                                onClick = vm::playMovie,
                            )
                        }
                    }
                    itemsIndexed(movieRows, key = { _, r -> r.key }) { i, r ->
                        MovieRowView(
                            r.title,
                            r.movies,
                            firstFocus = if (i == 0 && resume.isEmpty()) movieFocus else null,
                            onFocus = { onMovieFocus(it, r.title) },
                            onClick = vm::playMovie,
                        )
                    }
                    item(key = "__vod_status__") {
                        val msg = when {
                            vm.vodState == AppViewModel.VodState.LOADING && movieRows.isEmpty() -> "Chargement des films…"
                            vm.vodState == AppViewModel.VodState.ERROR -> "Films indisponibles pour le moment."
                            vm.vodState == AppViewModel.VodState.EMPTY -> "Votre abonnement ne contient pas de films à la demande."
                            else -> null
                        }
                        if (msg != null) Text(msg, color = Color.Gray, modifier = Modifier.padding(start = SidePad, top = 8.dp))
                    }
                    item(key = "__vod_browse__") {
                        if (vm.vodCategories.isNotEmpty()) BrowseCard(vm.vodCategories.size, vm::openVodBrowse)
                    }
                    item(key = "__live_header__") {
                        Text(
                            "Chaînes cinéma en direct",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            modifier = Modifier.padding(start = SidePad, top = 18.dp),
                        )
                    }
                }
                itemsIndexed(shelves, key = { _, s -> s.key }) { shelfIndex, shelf ->
                    ShelfRow(
                        title = shelf.title,
                        channels = shelf.channels,
                        initialIndex = if (shelfIndex == returnShelf) returnCard ?: 0 else 0,
                        focusIndex = when {
                            returnShelf != null -> if (shelfIndex == returnShelf) returnCard ?: 0 else -1
                            shelfIndex == 0 -> 0
                            else -> -1
                        },
                        focusRequester = initialFocus,
                        isFavorite = vm::isFavorite,
                        mode = vm.displayMode,
                        onFocus = { ch -> focused.value = ch; focusedShelf.value = shelf.title; focusedMovie.value = null },
                        onClick = { i -> vm.play(shelf.channels, i, shelf.key) },
                        onLongClick = { ch -> vm.toggleFavorite(ch.id) },
                    )
                }
            }
        }
    }
}

/**
 * Fond fixe en dégradé. (L'ancien fond — logo plein écran très flou, recalculé à chaque
 * déplacement — était l'effet le plus lourd pour le processeur graphique de la box.)
 */
@Composable
private fun Backdrop() {
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().background(
                Brush.radialGradient(
                    listOf(Accent.copy(alpha = 0.18f), Color.Transparent),
                    center = androidx.compose.ui.geometry.Offset(1600f, 0f),
                    radius = 1400f,
                ),
            ),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.45f to Background.copy(alpha = 0.85f),
                    1f to Background,
                ),
            ),
        )
    }
}

@Composable
private fun TopBar(vm: AppViewModel, tab: Tab, focusFirst: Boolean, focus: FocusRequester) {
    Row(
        Modifier.fillMaxWidth().padding(start = SidePad, end = SidePad, top = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Pas de titre « DarTV » ici : les 9 onglets et l'heure tiennent ainsi sur une ligne.
        TabRow(selectedTabIndex = tab.ordinal, modifier = Modifier.weight(1f)) {
            Tab.entries.forEach { t ->
                TvTab(
                    selected = t == tab,
                    onFocus = { vm.selectedTab = t },
                    modifier = if (t == tab && focusFirst) Modifier.focusRequester(focus) else Modifier,
                ) {
                    Text(
                        t.label + if (t == Tab.SETTINGS && vm.updateAvailable != null) "  ●" else "",
                        // 9 onglets : texte un peu plus petit pour tenir sur une ligne.
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                    )
                }
            }
        }
        Clock()
    }
}

@Composable
private fun Clock() {
    val fmt = remember { SimpleDateFormat("HH:mm", Locale.FRANCE) }
    var now by remember { mutableStateOf(fmt.format(Date())) }
    LaunchedEffect(Unit) {
        while (true) {
            now = fmt.format(Date())
            delay(15_000)
        }
    }
    Text(now, fontSize = 22.sp, fontWeight = FontWeight.Medium, color = Color.White)
}

/** Lit la chaîne sélectionnée ici seulement, pour que seul le bandeau se redessine. */
@Composable
private fun FocusedHero(
    vm: AppViewModel,
    focused: androidx.compose.runtime.State<Channel?>,
    focusedShelf: androidx.compose.runtime.State<String>,
    first: tn.dartv.Shelf?,
) {
    Hero(
        vm,
        focused.value ?: first?.channels?.first(),
        focusedShelf.value.ifEmpty { first?.title ?: "" },
    )
}

/** Grande zone en haut : la chaîne sélectionnée et son programme. */
@Composable
private fun Hero(vm: AppViewModel, channel: Channel?, shelfTitle: String) {
    var epg by remember { mutableStateOf<List<EpgEntry>>(emptyList()) }
    LaunchedEffect(channel?.id) {
        epg = emptyList()
        if (channel != null) {
            delay(500) // on attend que l'utilisateur s'arrête sur une chaîne
            epg = vm.loadEpg(channel.id)
            // Pas de programme pour cette version (souvent la 4K) : celui d'une autre version.
            if (epg.isEmpty()) vm.requestEpg(channel.id)
        }
    }
    val shown = epg.ifEmpty { channel?.let { vm.epgCache[it.id] }.orEmpty() }
    val now = System.currentTimeMillis()
    val current = shown.firstOrNull { now in it.start until it.end }
    val next = current?.let { c -> shown.firstOrNull { it.start >= c.end } }
    val hm = remember { SimpleDateFormat("HH:mm", Locale.FRANCE) }

    Row(
        Modifier.fillMaxWidth().height(200.dp).padding(horizontal = SidePad, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                shelfTitle.uppercase(),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.5.sp,
                color = Accent,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                channel?.name ?: "",
                fontSize = 40.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(10.dp))
            if (current != null) {
                Text(
                    current.title,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color(0xFFE5E7EB),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(hm.format(Date(current.start)), fontSize = 13.sp, color = Color.Gray)
                    Spacer(Modifier.width(10.dp))
                    ProgressBar(
                        fraction = ((now - current.start).toFloat() / (current.end - current.start)).coerceIn(0f, 1f),
                        modifier = Modifier.width(260.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(hm.format(Date(current.end)), fontSize = 13.sp, color = Color.Gray)
                }
                if (next != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Ensuite · ${hm.format(Date(next.start))}  ${next.title}",
                        fontSize = 14.sp,
                        color = Color.Gray,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else if (channel != null) {
                Text(
                    "OK pour regarder  ·  appui long pour ${if (vm.isFavorite(channel.id)) "retirer des" else "ajouter aux"} favoris",
                    fontSize = 15.sp,
                    color = Color.Gray,
                )
            }
        }
        if (channel != null && vm.displayMode == tn.dartv.DisplayMode.LOGOS) {
            Box(
                Modifier
                    .height(150.dp)
                    .aspectRatio(16f / 9f)
                    .clip(CardShape)
                    .background(Color.White.copy(alpha = 0.06f)),
                contentAlignment = Alignment.Center,
            ) {
                ChannelArt(channel, big = true)
            }
        }
    }
}

@Composable
fun ProgressBar(fraction: Float, modifier: Modifier = Modifier) {
    Box(modifier.height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.2f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(Color.White))
    }
}

@Composable
private fun ShelfRow(
    title: String,
    channels: List<Channel>,
    initialIndex: Int,
    focusIndex: Int,
    focusRequester: FocusRequester,
    isFavorite: (Int) -> Boolean,
    mode: tn.dartv.DisplayMode,
    onFocus: (Channel) -> Unit,
    onClick: (Int) -> Unit,
    onLongClick: (Channel) -> Unit,
) {
    Column {
        Text(
            title,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            modifier = Modifier.padding(start = SidePad, bottom = 4.dp),
        )
        val rowState = rememberLazyListState(initialFirstVisibleItemIndex = initialIndex)
        LazyRow(
            state = rowState,
            contentPadding = PaddingValues(horizontal = SidePad, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            itemsIndexed(channels, key = { _, c -> c.id }) { i, ch ->
                ChannelCard(
                    channel = ch,
                    favorite = isFavorite(ch.id),
                    mode = mode,
                    modifier = if (i == focusIndex) Modifier.focusRequester(focusRequester) else Modifier,
                    onFocus = { onFocus(ch) },
                    onClick = { onClick(i) },
                    onLongClick = { onLongClick(ch) },
                )
            }
        }
    }
}

@Composable
private fun ChannelCard(
    channel: Channel,
    favorite: Boolean,
    mode: tn.dartv.DisplayMode,
    modifier: Modifier,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    var isFocused by remember { mutableStateOf(false) }
    val light = mode != tn.dartv.DisplayMode.LOGOS
    Column(Modifier.width(196.dp)) {
        Card(
            onClick = onClick,
            onLongClick = onLongClick,
            modifier = modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .onFocusChanged {
                    isFocused = it.isFocused
                    if (it.isFocused) onFocus()
                },
            shape = CardDefaults.shape(CardShape),
            scale = CardDefaults.scale(focusedScale = 1.1f),
            border = CardDefaults.border(
                focusedBorder = Border(BorderStroke(3.dp, Color.White), shape = CardShape),
            ),
            // Halo lumineux : joli mais coûteux, retiré en affichage léger.
            glow = if (light) CardDefaults.glow() else CardDefaults.glow(focusedGlow = Glow(Color.White.copy(alpha = 0.35f), 20.dp)),
            colors = CardDefaults.colors(
                containerColor = Color(0xFF1D2331),
                focusedContainerColor = Color(0xFF283044),
            ),
        ) {
            Box(
                if (light) Modifier.fillMaxSize() else Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.06f), Color.Transparent)),
                ),
                contentAlignment = Alignment.Center,
            ) {
                when (mode) {
                    tn.dartv.DisplayMode.LIGHT -> ChannelLabel(channel)
                    tn.dartv.DisplayMode.COMPACT -> CompactLabel(channel)
                    tn.dartv.DisplayMode.LOGOS -> ChannelArt(channel, big = false)
                }
                if (favorite) {
                    Text(
                        "★",
                        fontSize = 18.sp,
                        color = Color(0xFFFFC94D),
                        modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                    )
                }
            }
        }
        Text(
            channel.name,
            fontSize = 14.sp,
            fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Normal,
            color = if (isFocused) Color.White else Color(0xFF9AA3B2),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 4.dp, top = if (isFocused) 14.dp else 8.dp),
        )
    }
}

/** Affichage léger : le nom de la chaîne en texte, sans image à télécharger ni décoder. */
@Composable
private fun ChannelLabel(channel: Channel) {
    Text(
        channel.name.substringAfter(": ").ifBlank { channel.name },
        fontSize = 17.sp,
        fontWeight = FontWeight.SemiBold,
        color = Color.White.copy(alpha = 0.85f),
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = Modifier.padding(horizontal = 12.dp),
    )
}

/** Affichage compact : petit logo (léger à décoder) au-dessus du nom. */
@Composable
private fun CompactLabel(channel: Channel) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (channel.icon != null) {
            AsyncImage(
                model = channel.icon,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(44.dp),
            )
            Spacer(Modifier.height(6.dp))
        }
        Text(
            channel.name.substringAfter(": ").ifBlank { channel.name },
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White.copy(alpha = 0.85f),
            maxLines = if (channel.icon != null) 2 else 3,
            overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.padding(horizontal = 10.dp),
        )
    }
}

/** Logo de la chaîne, ou ses initiales si le fournisseur n'en donne pas. */
@Composable
private fun ChannelArt(channel: Channel, big: Boolean) {
    if (channel.icon != null) {
        AsyncImage(
            model = channel.icon,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().padding(if (big) 22.dp else 16.dp),
        )
    } else {
        val initials = channel.name.split(' ', '-', '+')
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString("") { it.take(1) }
            .uppercase()
        Text(
            initials,
            fontSize = if (big) 44.sp else 30.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White.copy(alpha = 0.55f),
        )
    }
}

@Composable
private fun SettingsPane(vm: AppViewModel) {
    val upd = vm.updateAvailable
    // Grille de tuiles qui défile verticalement (focus à la télécommande).
    androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
        columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(3),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = SidePad, end = SidePad, top = 24.dp, bottom = 40.dp),
        horizontalArrangement = Arrangement.spacedBy(22.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(3) }) {
            Column {
                Text("Réglages", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text(
                    "${vm.channelCount} chaînes · ${vm.visibleCategories.size} groupes affichés · " +
                        "${vm.hiddenCategories.size} masqués (dans l'onglet Plus)",
                    fontSize = 15.sp,
                    color = Color.Gray,
                )
            }
        }
        item {
            SettingTile(
                "⬇",
                if (upd != null) "Installer la ${upd.name}" else "Mise à jour",
                vm.updateProgress?.let { "Téléchargement ${(it * 100).toInt()} %" }
                    ?: vm.updateMessage
                    ?: if (upd != null) "Version ${vm.installedVersion} installée" else "Version ${vm.installedVersion} · vérifier",
                highlight = upd != null,
            ) { vm.startUpdate() }
        }
        item {
            SettingTile(
                "📱",
                "Télécommande téléphone",
                if (vm.remoteUrl != null) "OK : afficher le QR code et le code" else "Inactive (pas de Wi-Fi ?)",
            ) { vm.openRemoteInfo() }
        }
        item {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            SettingTile(
                "🖱",
                "Contrôle de la box",
                if (vm.boxControlEnabled) "Activé : pilotez toute la box depuis le téléphone"
                else "Désactivé · OK pour l'activer (Accessibilité → DarTV)",
                highlight = !vm.boxControlEnabled,
            ) { tn.dartv.data.SystemCheck.openAccessibility(ctx) }
        }
        item {
            SettingTile(
                "▦",
                "Affichage",
                "${vm.displayMode.label} : ${vm.displayMode.hint} · OK pour changer",
            ) { vm.nextDisplayMode() }
        }
        item { SettingTile("☰", "Gérer les groupes", "Afficher ou masquer") { vm.openGroups() } }
        item {
            SettingTile("▶", "Reprise au démarrage", if (vm.autoResume) "Activée : ouvre la dernière chaîne" else "Désactivée") {
                vm.toggleAutoResume()
            }
        }
        item { SettingTile("↻", "Actualiser", if (vm.refreshing) "Mise à jour…" else "Recharger la liste") { vm.refresh() } }
        item { SettingTile("ⓘ", "Diagnostic", "Infos et erreurs") { vm.openDiagnostic() } }
        item { SettingTile("🔧", "Mode développeur", "Pourquoi il ne s'active pas ?") { vm.openSystemCheck() } }
        item {
            // Deux appuis nécessaires : un appui par erreur ne déconnecte plus.
            var confirm by remember { mutableStateOf(false) }
            LaunchedEffect(confirm) { if (confirm) { kotlinx.coroutines.delay(5_000); confirm = false } }
            SettingTile(
                "⇄",
                "Changer de compte",
                if (confirm) "Appuyez encore pour vous déconnecter" else "Se déconnecter",
            ) { if (confirm) vm.logout() else confirm = true }
        }
    }
}

@Composable
private fun SettingTile(
    icon: String,
    title: String,
    subtitle: String,
    highlight: Boolean = false,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(130.dp),
        shape = CardDefaults.shape(RoundedCornerShape(18.dp)),
        scale = CardDefaults.scale(focusedScale = 1.06f),
        border = CardDefaults.border(
            focusedBorder = Border(BorderStroke(3.dp, Color.White), shape = RoundedCornerShape(18.dp)),
        ),
        colors = CardDefaults.colors(
            containerColor = if (highlight) Accent.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.07f),
            focusedContainerColor = if (highlight) Accent.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.16f),
        ),
    ) {
        Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Text(icon, fontSize = 30.sp, color = Color.White)
            Column {
                Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                Text(subtitle, fontSize = 13.sp, color = if (highlight) Color.White else Color.Gray, maxLines = 2)
            }
        }
    }
}
