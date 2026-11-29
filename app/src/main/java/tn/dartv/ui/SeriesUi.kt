package tn.dartv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import tn.dartv.AppViewModel
import tn.dartv.data.Episode
import tn.dartv.data.Series
import tn.dartv.data.SeriesData

private val Dim = Color(0xFF9AA3B2)
private val Soft = Color(0xFFB4BAC6)

/** Rangée horizontale d'affiches de séries. */
@Composable
fun SeriesRowView(
    title: String,
    items: List<Series>,
    progress: (Series) -> Float? = { null },
    firstFocus: FocusRequester? = null,
    onFocus: (Series) -> Unit,
    onClick: (Series) -> Unit,
) {
    Column {
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Color.White, modifier = Modifier.padding(start = 56.dp, bottom = 4.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 56.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            itemsIndexed(items, key = { i, s -> "$i-${s.id}" }) { i, s ->
                PosterCard(
                    s.title,
                    s.cover,
                    progress(s),
                    modifier = if (i == 0 && firstFocus != null) Modifier.focusRequester(firstFocus) else Modifier,
                    onFocus = { onFocus(s) },
                    onClick = { onClick(s) },
                )
            }
        }
    }
}

/** Bandeau du haut pour une série : tout vient de la liste, aucun appel en plus. */
@Composable
fun SeriesHero(s: Series, subtitle: String, extra: String? = null) {
    Column(Modifier.fillMaxWidth().height(200.dp).padding(horizontal = 56.dp, vertical = 14.dp)) {
        Text(subtitle.uppercase(), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp, color = Accent)
        Spacer(Modifier.height(6.dp))
        Text(s.title, fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(6.dp))
        val facts = listOfNotNull(
            s.year,
            s.rating?.let { "★ " + String.format(java.util.Locale.FRANCE, "%.1f", it) },
            s.genre.takeIf { it.isNotBlank() },
            extra,
        )
        Text(facts.joinToString("   ·   "), fontSize = 15.sp, color = Color(0xFFE5E7EB), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(8.dp))
        Text(s.plot.ifBlank { "OK pour voir les épisodes" }, fontSize = 14.sp, color = Soft, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Écran d'une série : affiche et résumé à gauche, saisons en haut, épisodes en liste.
 * OK sur un épisode le lance ; les suivants s'enchaînent. Retour = onglet Séries.
 */
@Composable
fun SeriesScreen(vm: AppViewModel, s: Series) {
    var episodes by remember { mutableStateOf<List<Episode>?>(null) }
    val resume = vm.resumeOf(s)
    val seasons = remember(episodes) { episodes.orEmpty().map { it.season }.distinct() }
    var season by remember { mutableIntStateOf(resume?.season ?: 0) }
    val episodeFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()

    BackHandler { vm.closeSeries() }
    LaunchedEffect(s.id) { episodes = vm.episodes(s) }
    LaunchedEffect(seasons) {
        if (seasons.isNotEmpty() && season !in seasons) season = seasons.first()
    }
    val shown = episodes.orEmpty().filter { it.season == season }
    // Ouverture : on se place sur l'épisode en cours (ou le premier).
    val startIndex = shown.indexOfFirst { it.id == resume?.episodeId }.coerceAtLeast(0)
    LaunchedEffect(shown.isNotEmpty()) {
        if (shown.isNotEmpty()) {
            listState.scrollToItem((startIndex - 1).coerceAtLeast(0))
            delay(120)
            runCatching { episodeFocus.requestFocus() }
        }
    }

    Box(Modifier.fillMaxSize().background(Background)) {
        Row(Modifier.fillMaxSize().padding(start = 48.dp, top = 28.dp, end = 32.dp)) {
            // ---------- Affiche et résumé ----------
            Column(Modifier.width(260.dp).fillMaxHeight()) {
                Box(Modifier.width(220.dp).height(330.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF1D2331))) {
                    if (s.cover != null) AsyncImage(s.cover, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
                Spacer(Modifier.height(14.dp))
                Text(s.title, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(s.year, s.rating?.let { "★ " + String.format(java.util.Locale.FRANCE, "%.1f", it) }, s.genre.takeIf { it.isNotBlank() }).joinToString(" · "),
                    fontSize = 13.sp, color = Dim, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(8.dp))
                Text(s.plot, fontSize = 13.sp, color = Soft, maxLines = 6, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(28.dp))
            // ---------- Saisons et épisodes ----------
            Column(Modifier.weight(1f).fillMaxHeight()) {
                when {
                    episodes == null -> Text("Chargement des épisodes…", color = Dim)
                    episodes!!.isEmpty() -> Text("Aucun épisode disponible pour cette série.", color = Dim)
                    else -> {
                        if (seasons.size > 1) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 6.dp)) {
                                itemsIndexed(seasons) { _, n ->
                                    SeasonChip("Saison $n", n == season) { season = n }
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                        } else {
                            Text("Saison $season", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                            Spacer(Modifier.height(10.dp))
                        }
                        LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 40.dp)) {
                            itemsIndexed(shown, key = { _, e -> e.id }) { i, e ->
                                val r = resume?.takeIf { it.episodeId == e.id }
                                EpisodeItem(
                                    e, s, r?.fraction,
                                    modifier = if (i == startIndex) Modifier.focusRequester(episodeFocus) else Modifier,
                                ) {
                                    val all = episodes.orEmpty()
                                    vm.playEpisode(s, all, all.indexOfFirst { it.id == e.id })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SeasonChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Gold else Color(0xFF1E2433),
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black,
        ),
    ) {
        Text(label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp))
    }
}

@Composable
private fun EpisodeItem(e: Episode, s: Series, progress: Float?, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0xFF1A2030),
            contentColor = Color.White,
            focusedContainerColor = Color(0xFF2B3550),
            focusedContentColor = Color.White,
        ),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${e.num}", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Gold, modifier = Modifier.width(44.dp))
                Text(SeriesData.episodeTitle(e, s), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (e.duration.isNotBlank()) Text(e.duration, fontSize = 13.sp, color = Dim)
            }
            if (e.plot.isNotBlank()) {
                Text(e.plot, fontSize = 13.sp, color = Soft, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 44.dp, top = 2.dp))
            }
            if (progress != null) {
                Spacer(Modifier.height(6.dp))
                ProgressBar(progress, Modifier.padding(start = 44.dp).fillMaxWidth())
            }
        }
    }
}
