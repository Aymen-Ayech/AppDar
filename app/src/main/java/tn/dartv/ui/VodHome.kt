package tn.dartv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Tab as TvTab
import androidx.tv.material3.TabRow
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import tn.dartv.AppViewModel
import tn.dartv.VodTab
import tn.dartv.data.Movie
import tn.dartv.data.Series

/** Couleur du monde « À la demande » (le direct garde le rouge). */
val Gold = Color(0xFFF0AA28)
private val SidePad = 56.dp

/**
 * Bandeau du haut commun aux deux mondes : l'interrupteur DIRECT | À LA DEMANDE et l'heure.
 * OK sur l'autre monde pour y passer.
 */
@Composable
fun WorldBar(live: Boolean, onDirect: () -> Unit, onVod: () -> Unit, account: String = "", onAccount: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(start = SidePad, end = SidePad, top = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .padding(2.dp)
                .height(38.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WorldChip("DIRECT", active = live, activeColor = Accent, onClick = onDirect)
            WorldChip("À LA DEMANDE", active = !live, activeColor = Gold, onClick = onVod)
        }
        Spacer(Modifier.weight(1f))
        // Bouton Utilisateur : fournisseur en cours ; OK pour en changer ou en ajouter un.
        if (onAccount != null) {
            UserChip(account, onAccount)
            Spacer(Modifier.width(18.dp))
        }
        Clock()
    }
}

@Composable
private fun UserChip(label: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0xFF1E2433),
            contentColor = Color(0xFFB4BAC6),
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black,
        ),
    ) {
        Text(
            "👤 " + label.ifEmpty { "Fournisseur" },
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp).widthIn(max = 220.dp),
        )
    }
}

@Composable
private fun WorldChip(label: String, active: Boolean, activeColor: Color, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (active) activeColor else Color(0xFF1E2433),
            contentColor = if (active) Color.White else Color(0xFF9AA3B2),
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black,
        ),
    ) {
        Text(
            label,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
        )
    }
}

/**
 * Monde « À la demande » : Reprendre, Films, Séries, Enfants, Parcourir.
 * Retour (ou DIRECT) ramène aux chaînes. Chaque onglet ne charge son contenu qu'à son ouverture.
 */
@Composable
fun VodHome(vm: AppViewModel) {
    val tab = vm.vodTab
    val tabFocus = remember { FocusRequester() }
    val posterFocus = remember { FocusRequester() }
    val fromMovie = remember { vm.backFromMovie }
    val focusedMovie = remember { mutableStateOf<Movie?>(null) }
    val focusedSeries = remember { mutableStateOf<Series?>(null) }
    val focusedRow = remember { mutableStateOf("") }

    BackHandler { vm.leaveVod() }

    LaunchedEffect(Unit) {
        vm.backFromMovie = false
        if (fromMovie) {
            delay(150)
            // Retour d'un film : on revient sur les affiches.
            if (runCatching { posterFocus.requestFocus() }.isSuccess) return@LaunchedEffect
        }
        runCatching { tabFocus.requestFocus() }
    }
    LaunchedEffect(tab) {
        when (tab) {
            VodTab.FILMS -> vm.loadVod("films")
            VodTab.SERIES -> vm.loadSeries("series")
            VodTab.KIDS -> { vm.loadVod("kids"); vm.loadSeries("kids_series") }
            VodTab.BROWSE -> { vm.loadVodCategories(); vm.loadSeriesCategories() }
            else -> Unit
        }
    }

    Box(Modifier.fillMaxSize()) {
        Backdrop()
        Column(Modifier.fillMaxSize()) {
            WorldBar(live = false, onDirect = vm::leaveVod, onVod = {}, account = vm.activeAccountLabel, onAccount = vm::openAccounts)
            TabRow(
                selectedTabIndex = tab.ordinal,
                modifier = Modifier.padding(start = SidePad, end = SidePad, top = 6.dp),
            ) {
                VodTab.entries.forEach { t ->
                    TvTab(
                        selected = t == tab,
                        onFocus = { vm.vodTab = t; focusedMovie.value = null; focusedSeries.value = null },
                        modifier = if (t == tab) Modifier.focusRequester(tabFocus) else Modifier,
                    ) {
                        Text(
                            t.label,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        )
                    }
                }
            }

            when (tab) {
                VodTab.BROWSE -> VodBrowsePane(vm)
                VodTab.SEARCH -> SearchPane(vm)
                else -> {
                    val m = focusedMovie.value
                    val sr = focusedSeries.value
                    when {
                        m != null -> MovieHero(vm, m, focusedRow.value)
                        sr != null -> SeriesHero(sr, focusedRow.value, vm.resumeOf(sr)?.let { "Reprendre S${it.season} E${it.episode}" })
                        else -> Intro(tab)
                    }
                    PosterRows(
                        vm, tab, posterFocus,
                        onMovie = { movie, row -> focusedSeries.value = null; focusedMovie.value = movie; focusedRow.value = row },
                        onSeries = { series, row -> focusedMovie.value = null; focusedSeries.value = series; focusedRow.value = row },
                    )
                }
            }
        }
    }
}

@Composable
private fun Intro(tab: VodTab) {
    Column(Modifier.fillMaxWidth().height(200.dp).padding(horizontal = SidePad, vertical = 14.dp)) {
        Text("À LA DEMANDE", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp, color = Gold)
        Spacer(Modifier.height(6.dp))
        Text(
            when (tab) {
                VodTab.RESUME -> "Reprendre"
                VodTab.KIDS -> "Pour les enfants"
                VodTab.SERIES -> "Séries"
                else -> "Films"
            },
            fontSize = 34.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Choisissez une affiche : le résumé s'affiche ici.  ·  OK pour regarder  ·  Retour pour revenir au direct",
            fontSize = 14.sp,
            color = Color(0xFFB4BAC6),
        )
    }
}

@Composable
private fun PosterRows(
    vm: AppViewModel,
    tab: VodTab,
    firstFocus: FocusRequester,
    onMovie: (Movie, String) -> Unit,
    onSeries: (Series, String) -> Unit,
) {
    val resume = vm.resumeList
    val seriesResume = vm.seriesResumeList
    val movieRows = when (tab) {
        VodTab.FILMS -> vm.vodRows["films"]
        VodTab.KIDS -> vm.vodRows["kids"]
        else -> emptyList()
    }
    val seriesRows = when (tab) {
        VodTab.SERIES -> vm.seriesRows["series"]
        VodTab.KIDS -> vm.seriesRows["kids_series"]
        else -> emptyList()
    }
    val showMovieResume = (tab == VodTab.FILMS || tab == VodTab.RESUME) && resume.isNotEmpty()
    val showSeriesResume = (tab == VodTab.SERIES || tab == VodTab.RESUME) && seriesResume.isNotEmpty()
    // La première affiche de l'écran reçoit le focus au retour d'un film ou d'une série.
    var focusGiven = false
    fun takeFocus(): FocusRequester? = if (focusGiven) null else { focusGiven = true; firstFocus }

    LazyColumn(contentPadding = PaddingValues(bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (showSeriesResume) {
            val f = takeFocus()
            item(key = "__series_resume__") {
                SeriesRowView(
                    "Séries en cours",
                    seriesResume.map { it.series },
                    progress = { sr -> seriesResume.firstOrNull { it.series.id == sr.id }?.fraction },
                    firstFocus = f,
                    onFocus = { onSeries(it, "Séries en cours") },
                    onClick = vm::openSeries,
                )
            }
        }
        if (showMovieResume) {
            val f = takeFocus()
            item(key = "__resume__") {
                MovieRowView(
                    if (tab == VodTab.RESUME) "Films commencés" else "Reprendre",
                    resume.map { it.movie },
                    progress = { m -> resume.firstOrNull { it.movie.id == m.id }?.fraction },
                    firstFocus = f,
                    onFocus = { onMovie(it, "Reprendre") },
                    onClick = vm::playMovie,
                )
            }
        }
        movieRows.orEmpty().forEach { r ->
            val f = takeFocus()
            item(key = "m_" + r.key) {
                MovieRowView(r.title, r.movies, firstFocus = f, onFocus = { onMovie(it, r.title) }, onClick = vm::playMovie)
            }
        }
        seriesRows.orEmpty().forEach { r ->
            val f = takeFocus()
            item(key = "s_" + r.key) {
                SeriesRowView(r.title, r.items, firstFocus = f, onFocus = { onSeries(it, r.title) }, onClick = vm::openSeries)
            }
        }
        item(key = "__status__") {
            val loading = vm.vodState == AppViewModel.VodState.LOADING || vm.seriesLoading
            val msg = when {
                tab == VodTab.RESUME && resume.isEmpty() && seriesResume.isEmpty() -> "Rien de commencé pour le moment."
                tab == VodTab.RESUME -> null
                tab == VodTab.SERIES && seriesRows == null -> "Chargement des séries…"
                tab == VodTab.SERIES && seriesRows.isNullOrEmpty() && !loading -> "Aucune série trouvée pour votre abonnement."
                tab != VodTab.SERIES && vm.vodState == AppViewModel.VodState.ERROR -> "Films indisponibles pour le moment."
                tab != VodTab.SERIES && vm.vodState == AppViewModel.VodState.EMPTY -> "Votre abonnement ne contient pas de films à la demande."
                movieRows == null || (loading && movieRows.isEmpty() && seriesRows.isNullOrEmpty()) -> "Chargement…"
                else -> null
            }
            if (msg != null) Text(msg, color = Color.Gray, modifier = Modifier.padding(start = SidePad, top = 8.dp))
        }
    }
}

@Composable
private fun Message(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, fontSize = 18.sp, color = Color(0xFFB4BAC6))
    }
}
