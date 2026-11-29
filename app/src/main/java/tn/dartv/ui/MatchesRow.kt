package tn.dartv.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import tn.dartv.AppViewModel
import tn.dartv.data.Channel
import tn.dartv.data.Matches
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val MatchShape = RoundedCornerShape(14.dp)
private val Dim = Color(0xFF9AA3B2)

/** Rangée « Matchs du jour » de l'onglet Sport : en direct d'abord, puis la suite de la journée. */
@Composable
fun MatchesRow(vm: AppViewModel, onFocus: (Channel) -> Unit) {
    val list = vm.matches
    val now = System.currentTimeMillis()
    val live = list.count { it.isLive(now) }
    Column {
        Text(
            when {
                list.isEmpty() && vm.matchesScanning -> "Matchs du jour  ·  recherche dans le programme…"
                list.isEmpty() -> "Matchs du jour  ·  aucun match trouvé dans le programme"
                live > 0 -> "Matchs du jour  ·  $live en direct"
                else -> "Matchs du jour"
            },
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            modifier = Modifier.padding(start = 56.dp, bottom = 4.dp),
        )
        if (list.isEmpty()) return@Column
        LazyRow(
            contentPadding = PaddingValues(horizontal = 56.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            itemsIndexed(list) { _, m ->
                MatchCard(
                    m,
                    now,
                    onFocus = { onFocus(m.channels.first()) },
                    // La liste du lecteur = les chaînes du match : ↑ ↓ passe de l'une à l'autre.
                    onClick = { vm.play(m.channels, 0, null) },
                )
            }
        }
    }
}

@Composable
private fun MatchCard(m: Matches.Match, now: Long, onFocus: () -> Unit, onClick: () -> Unit) {
    val hm = remember { SimpleDateFormat("HH:mm", Locale.FRANCE) }
    val live = m.isLive(now)
    Card(
        onClick = onClick,
        modifier = Modifier
            .width(300.dp)
            .height(150.dp)
            .onFocusChanged { if (it.isFocused) onFocus() },
        shape = CardDefaults.shape(MatchShape),
        scale = CardDefaults.scale(focusedScale = 1.06f),
        border = CardDefaults.border(focusedBorder = Border(BorderStroke(3.dp, Color.White), shape = MatchShape)),
        glow = CardDefaults.glow(),
        colors = CardDefaults.colors(containerColor = Color(0xFF1D2331), focusedContainerColor = Color(0xFF283044)),
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (live) {
                    Text(
                        "EN DIRECT",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(Accent).padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                } else {
                    Text(hm.format(Date(m.start)), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
                Spacer(Modifier.width(8.dp))
                Text(m.competition ?: "", fontSize = 12.sp, color = Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(6.dp))
            Text(m.home, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(m.away, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.weight(1f))
            if (live) {
                ProgressBar(((now - m.start).toFloat() / (m.end - m.start)).coerceIn(0f, 1f), Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                m.channels.take(4).forEach { ch ->
                    Box(
                        Modifier.size(width = 40.dp, height = 24.dp).clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha = 0.08f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (ch.icon != null) {
                            AsyncImage(ch.icon, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(2.dp))
                        } else {
                            Text(ch.name.substringAfter(": ").take(3), fontSize = 10.sp, color = Dim)
                        }
                    }
                }
                val more = m.channels.size - 4
                Text(
                    if (more > 0) "+$more" else if (m.channels.size == 1) m.channels[0].name.substringAfter(": ") else "",
                    fontSize = 12.sp,
                    color = Dim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
