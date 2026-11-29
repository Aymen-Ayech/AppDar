package tn.dartv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import tn.dartv.AppViewModel
import tn.dartv.Shelf
import tn.dartv.data.Channel
import tn.dartv.data.EpgEntry
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Dim = Color(0xFF8A93A3)
private val Soft = Color(0xFFE5E7EB)

/** Programme en cours et suivant, d'après la liste reçue du fournisseur. */
private fun nowNext(epg: List<EpgEntry>?, now: Long): Pair<EpgEntry?, EpgEntry?> {
    if (epg.isNullOrEmpty()) return null to null
    val cur = epg.firstOrNull { now in it.start until it.end }
    val next = epg.firstOrNull { it.start >= (cur?.end ?: now) }
    return cur to next
}

private fun shortName(ch: Channel) = ch.name.substringAfter(": ").ifBlank { ch.name }

/**
 * Panneau de zapping : la chaîne continue en petit à droite (dessinée par le lecteur),
 * la liste du groupe avec son programme TV à gauche, et le détail de la chaîne sélectionnée
 * sous la petite image.
 */
@Composable
fun ZapPanel(
    vm: AppViewModel,
    groups: List<Shelf>,
    groupIndex: Int,
    row: Int,
    playingId: Int,
    listWidth: Dp,
    videoBottom: Dp,
) {
    val group = groups[groupIndex]
    val selected = group.channels.getOrNull(row)
    val now = remember(groupIndex, row) { System.currentTimeMillis() }
    val hm = remember { SimpleDateFormat("HH:mm", Locale.FRANCE) }

    Row(Modifier.fillMaxSize()) {
        // ---------- Liste ----------
        Column(
            Modifier
                .width(listWidth)
                .fillMaxHeight()
                .background(Color(0xF2131C2B))
                .padding(start = 20.dp, end = 16.dp, top = 18.dp),
        ) {
            val strip = rememberLazyListState()
            LaunchedEffect(groupIndex) { strip.scrollToItem((groupIndex - 1).coerceAtLeast(0)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("‹", fontSize = 22.sp, color = Dim)
                LazyRow(
                    state = strip,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                ) {
                    itemsIndexed(groups) { i, s ->
                        val cur = i == groupIndex
                        Text(
                            s.title,
                            fontSize = 15.sp,
                            fontWeight = if (cur) FontWeight.Bold else FontWeight.Normal,
                            color = if (cur) Color.White else Dim,
                            maxLines = 1,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (cur) Accent else Color.Transparent)
                                .padding(horizontal = 12.dp, vertical = 5.dp),
                        )
                    }
                }
                Text("›", fontSize = 22.sp, color = Dim)
            }
            Spacer(Modifier.height(10.dp))

            val list = rememberLazyListState()
            LaunchedEffect(groupIndex, row) { list.scrollToItem((row - 2).coerceAtLeast(0)) }
            LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                itemsIndexed(group.channels) { i, ch ->
                    ZapRow(vm, ch, selected = i == row, playing = ch.id == playingId, now = now, hm = hm)
                }
            }
        }

        // ---------- Détail sous la petite image ----------
        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(start = 24.dp, end = 28.dp, top = videoBottom + 14.dp, bottom = 20.dp),
        ) {
            if (selected != null) {
                val (cur, next) = nowNext(vm.epgCache[selected.id], now)
                Text(
                    shortName(selected) + if (selected.id == playingId) "  ·  en cours" else "",
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (cur != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(cur.title, fontSize = 16.sp, color = Soft, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("${hm.format(Date(cur.start))} – ${hm.format(Date(cur.end))}", fontSize = 13.sp, color = Dim)
                    if (cur.description.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(cur.description, fontSize = 13.sp, color = Color(0xFFB4BAC6), maxLines = 4, overflow = TextOverflow.Ellipsis)
                    }
                } else {
                    Spacer(Modifier.height(6.dp))
                    Text("Pas de programme", fontSize = 14.sp, color = Dim)
                }
                if (next != null) {
                    Spacer(Modifier.height(6.dp))
                    Text("Ensuite · ${hm.format(Date(next.start))}  ${next.title}", fontSize = 13.sp, color = Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.weight(1f))
            Text(
                "OK : regarder  ·  OK à nouveau : plein écran  ·  ‹ › : groupes  ·  Retour : accueil",
                fontSize = 12.sp,
                color = Dim,
            )
        }
    }
}

@Composable
private fun ZapRow(vm: AppViewModel, ch: Channel, selected: Boolean, playing: Boolean, now: Long, hm: SimpleDateFormat) {
    // Programme demandé seulement pour les lignes à l'écran, et pas en défilant vite.
    LaunchedEffect(ch.id) {
        delay(250)
        vm.requestEpg(ch.id)
    }
    val (cur, next) = nowNext(vm.epgCache[ch.id], now)
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) Color(0xFF243044) else Color.Transparent)
            .then(if (selected) Modifier.border(2.dp, Accent, shape) else Modifier)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(width = 48.dp, height = 32.dp).clip(RoundedCornerShape(6.dp)).background(Color.White.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center,
        ) {
            if (ch.icon != null) {
                AsyncImage(model = ch.icon, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(3.dp))
            } else {
                Text(
                    shortName(ch).split(' ', '-').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1) }.uppercase(),
                    fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Dim,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    (if (playing) "▶ " else "") + shortName(ch),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (cur != null) {
                    Text("${hm.format(Date(cur.start))}–${hm.format(Date(cur.end))}", fontSize = 12.sp, color = Dim)
                }
            }
            Text(
                cur?.title ?: if (vm.epgCache.containsKey(ch.id)) "Pas de programme" else "…",
                fontSize = 13.sp,
                color = if (cur != null) Soft else Dim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (cur != null) {
                Spacer(Modifier.height(3.dp))
                ProgressBar(((now - cur.start).toFloat() / (cur.end - cur.start)).coerceIn(0f, 1f), Modifier.fillMaxWidth())
                if (next != null) {
                    Spacer(Modifier.height(2.dp))
                    Text("${hm.format(Date(next.start))}  ${next.title}", fontSize = 12.sp, color = Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
