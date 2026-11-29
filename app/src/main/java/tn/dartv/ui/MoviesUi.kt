package tn.dartv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import tn.dartv.AppViewModel
import tn.dartv.data.Category
import tn.dartv.data.Movie
import tn.dartv.data.MovieInfo

private val PosterShape = RoundedCornerShape(10.dp)
private val Dim = Color(0xFF9AA3B2)

/** Rangée horizontale d'affiches. */
@Composable
fun MovieRowView(
    title: String,
    movies: List<Movie>,
    progress: (Movie) -> Float? = { null },
    firstFocus: FocusRequester? = null,
    onFocus: (Movie) -> Unit,
    onClick: (Movie) -> Unit,
) {
    Column {
        Text(
            title,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            modifier = Modifier.padding(start = 56.dp, bottom = 4.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 56.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            itemsIndexed(movies, key = { i, m -> "$i-${m.id}" }) { i, m ->
                MovieCard(
                    m,
                    progress(m),
                    modifier = if (i == 0 && firstFocus != null) Modifier.focusRequester(firstFocus) else Modifier,
                    onFocus = { onFocus(m) },
                    onClick = { onClick(m) },
                )
            }
        }
    }
}

@Composable
fun MovieCard(m: Movie, progress: Float?, modifier: Modifier = Modifier, onFocus: () -> Unit, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column(Modifier.width(124.dp)) {
        Card(
            onClick = onClick,
            modifier = modifier
                .width(124.dp)
                .height(186.dp)
                .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocus() },
            shape = CardDefaults.shape(PosterShape),
            scale = CardDefaults.scale(focusedScale = 1.08f),
            border = CardDefaults.border(focusedBorder = Border(BorderStroke(3.dp, Color.White), shape = PosterShape)),
            glow = CardDefaults.glow(),
            colors = CardDefaults.colors(containerColor = Color(0xFF1D2331), focusedContainerColor = Color(0xFF283044)),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                // Titre en dessous de l'affiche : visible tant que l'affiche charge ou si elle manque.
                Text(
                    m.title,
                    fontSize = 13.sp,
                    color = Color.White.copy(alpha = 0.7f),
                    textAlign = TextAlign.Center,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(8.dp),
                )
                if (m.icon != null) {
                    // Affichée à la taille de la carte : Coil la décode petite (léger pour la box).
                    AsyncImage(m.icon, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
                if (progress != null) {
                    Box(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xAA000000)).padding(horizontal = 6.dp, vertical = 5.dp),
                    ) { ProgressBar(progress, Modifier.fillMaxWidth()) }
                }
            }
        }
        Text(
            m.title,
            fontSize = 12.sp,
            fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
            color = if (focused) Color.White else Dim,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 2.dp, top = if (focused) 12.dp else 6.dp),
        )
    }
}

/** Bandeau du haut pour un film : titre, année, note, puis résumé (demandé après une courte pause). */
@Composable
fun MovieHero(vm: AppViewModel, m: Movie, subtitle: String) {
    var info by remember(m.id) { mutableStateOf<MovieInfo?>(null) }
    LaunchedEffect(m.id) {
        delay(600) // on attend que l'utilisateur s'arrête sur un film
        info = vm.movieInfo(m.id)
    }
    Column(Modifier.fillMaxWidth().height(200.dp).padding(horizontal = 56.dp, vertical = 14.dp)) {
        Text(subtitle.uppercase(), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp, color = Accent)
        Spacer(Modifier.height(6.dp))
        Text(m.title, fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(6.dp))
        val facts = listOfNotNull(
            (info?.year?.takeIf { it.isNotBlank() } ?: m.year),
            m.rating?.let { "★ " + String.format(java.util.Locale.FRANCE, "%.1f", it) },
            info?.duration?.takeIf { it.isNotBlank() },
            info?.genre?.takeIf { it.isNotBlank() },
        )
        Text(facts.joinToString("   ·   "), fontSize = 15.sp, color = Color(0xFFE5E7EB), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(8.dp))
        Text(
            info?.plot?.takeIf { it.isNotBlank() } ?: "OK pour regarder",
            fontSize = 14.sp,
            color = Color(0xFFB4BAC6),
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Carte « Parcourir toutes les catégories ». */
@Composable
fun BrowseCard(count: Int, onClick: () -> Unit) {
    Column {
        Text("Tous les films", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Color.White, modifier = Modifier.padding(start = 56.dp, bottom = 4.dp))
        Card(
            onClick = onClick,
            modifier = Modifier.padding(start = 56.dp, top = 12.dp, bottom = 12.dp).width(360.dp).height(90.dp),
            shape = CardDefaults.shape(PosterShape),
            scale = CardDefaults.scale(focusedScale = 1.04f),
            border = CardDefaults.border(focusedBorder = Border(BorderStroke(3.dp, Color.White), shape = PosterShape)),
            colors = CardDefaults.colors(containerColor = Color(0xFF1D2331), focusedContainerColor = Color(0xFF283044)),
        ) {
            Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.Center) {
                Text("Parcourir les $count catégories", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                Text("Français, arabes, plateformes, genres…", fontSize = 13.sp, color = Dim)
            }
        }
    }
}

/**
 * Écran « Parcourir » : catégories à gauche (texte seulement), films de la catégorie choisie à droite.
 * Une seule catégorie est chargée à la fois.
 */
@Composable
fun VodBrowseScreen(vm: AppViewModel) {
    val cats = vm.vodCategories
    var current by remember { mutableStateOf(cats.firstOrNull()) }
    var movies by remember { mutableStateOf<List<Movie>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    val firstFocus = remember { FocusRequester() }

    LaunchedEffect(current?.id) {
        val c = current ?: return@LaunchedEffect
        delay(400) // pas de chargement en descendant vite dans la liste
        loading = true
        movies = vm.moviesOf(c.id)
        loading = false
    }
    LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }
    BackHandler { vm.closeMovie() }

    Row(Modifier.fillMaxSize().background(Background)) {
        LazyColumn(
            Modifier.width(320.dp).fillMaxHeight().background(Panel),
            contentPadding = PaddingValues(vertical = 20.dp),
        ) {
            item {
                Text("Films", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(start = 24.dp, bottom = 12.dp))
            }
            itemsIndexed(cats, key = { _, c -> c.id }) { i, c ->
                CategoryItem(
                    c,
                    selected = c.id == current?.id,
                    modifier = if (i == 0) Modifier.focusRequester(firstFocus) else Modifier,
                    onFocus = { current = c },
                )
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight().padding(start = 28.dp, top = 24.dp, end = 20.dp)) {
            Text(
                (current?.let { prettyCategory(it) } ?: "") + if (!loading && movies.isNotEmpty()) "  ·  ${movies.size} films" else "",
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
            )
            Spacer(Modifier.height(10.dp))
            when {
                loading -> Text("Chargement…", color = Dim)
                movies.isEmpty() -> Text("Aucun film dans cette catégorie.", color = Dim)
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(124.dp),
                    contentPadding = PaddingValues(top = 12.dp, bottom = 40.dp, start = 8.dp, end = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    gridItemsIndexed(movies, key = { i, m -> "$i-${m.id}" }) { _, m ->
                        MovieCard(m, null, onFocus = {}, onClick = { vm.playMovie(m) })
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryItem(c: Category, selected: Boolean, modifier: Modifier, onFocus: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Text(
        prettyCategory(c),
        fontSize = 15.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        color = if (focused || selected) Color.White else Dim,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (focused) Accent else if (selected) Color.White.copy(alpha = 0.08f) else Color.Transparent)
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocus() }
            .focusable()
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}


/** Nom lisible : exposants remis en lettres (« ⁴ᴷ » → « 4K »), espaces réduits. */
private fun prettyCategory(c: Category): String =
    java.text.Normalizer.normalize(c.name, java.text.Normalizer.Form.NFKC).replace(Regex("\\s+"), " ").trim()
