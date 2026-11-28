package tn.dartv.ui

import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import tn.dartv.AppViewModel
import tn.dartv.Screen
import tn.dartv.data.EpgEntry
import tn.dartv.data.XtreamApi
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(vm: AppViewModel, state: Screen.Player) {
    val context = LocalContext.current
    val channels = state.channels
    var index by remember { mutableIntStateOf(state.index) }
    val channel = channels[index]

    var ext by remember { mutableStateOf(vm.prefs.format) }
    var triedOther by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var buffering by remember { mutableStateOf(true) }
    var overlay by remember { mutableStateOf(true) }
    var overlayKey by remember { mutableIntStateOf(0) }
    var epg by remember { mutableStateOf<List<EpgEntry>>(emptyList()) }
    var startedAt by remember { mutableStateOf(0L) }

    val player = remember {
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(XtreamApi.USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
        val loadControl = DefaultLoadControl.Builder()
            // Démarrage rapide : on lance la lecture dès ~1,5 s en mémoire.
            .setBufferDurationsMs(15_000, 50_000, 1_500, 3_000)
            .build()
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http)))
            .setLoadControl(loadControl)
            .build()
            .apply { playWhenReady = true }
    }

    fun showOverlay() {
        overlay = true
        overlayKey++
    }

    fun zap(delta: Int) {
        index = (index + delta).mod(channels.size)
        triedOther = false
        showOverlay()
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                buffering = playbackState == Player.STATE_BUFFERING || playbackState == Player.STATE_IDLE
                if (playbackState == Player.STATE_READY) {
                    error = null
                    vm.prefs.format = ext
                    if (startedAt > 0) {
                        vm.reportZap(channels[index].name, ext, System.currentTimeMillis() - startedAt)
                        startedAt = 0
                    }
                }
            }

            override fun onPlayerError(e: PlaybackException) {
                vm.reportPlaybackError(channels[index].name, ext, e.errorCodeName, final = triedOther)
                if (!triedOther) {
                    // Certains serveurs ne servent que le .ts ou que le .m3u8 : on essaie l'autre.
                    triedOther = true
                    ext = if (ext == "ts") "m3u8" else "ts"
                } else {
                    error = "Chaîne indisponible pour le moment.\n↑ / ↓ pour changer de chaîne, OK pour réessayer."
                    buffering = false
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    // (Re)lance la lecture quand la chaîne ou le format change.
    LaunchedEffect(channel.id, ext) {
        error = null
        buffering = true
        val item = MediaItem.Builder()
            .setUri(vm.streamUrl(channel, ext))
            .apply { if (ext == "m3u8") setMimeType(MimeTypes.APPLICATION_M3U8) }
            .build()
        player.setMediaItem(item)
        startedAt = System.currentTimeMillis()
        player.prepare()
        vm.prefs.lastChannel = channel.id
        vm.markWatched(channel.id)
    }

    LaunchedEffect(channel.id) {
        epg = emptyList()
        delay(400) // évite des requêtes inutiles en zappant vite
        epg = vm.loadEpg(channel.id)
    }

    LaunchedEffect(overlayKey, overlay) {
        if (overlay) {
            delay(5_000)
            overlay = false
        }
    }

    BackHandler {
        if (overlay) overlay = false else vm.closePlayer(channel.id)
    }

    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focus)
            .focusable()
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (e.key) {
                    Key.DirectionUp, Key.ChannelUp -> { zap(-1); true }
                    Key.DirectionDown, Key.ChannelDown -> { zap(1); true }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        if (error != null) {
                            triedOther = false
                            error = null
                            player.prepare()
                        }
                        if (overlay) overlay = false else showOverlay()
                        true
                    }
                    Key.DirectionRight, Key.Menu, Key.Bookmark -> {
                        vm.toggleFavorite(channel.id)
                        showOverlay()
                        true
                    }
                    else -> false
                }
            },
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    useController = false
                    keepScreenOn = true
                    isFocusable = false
                    descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    this.player = player
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        if (buffering && error == null) {
            androidx.compose.material3.CircularProgressIndicator(
                color = Accent,
                modifier = Modifier.align(Alignment.Center).size(56.dp),
            )
        }

        error?.let {
            Text(
                it,
                style = MaterialTheme.typography.titleLarge,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color(0xCC000000))
                    .padding(24.dp),
            )
        }

        if (overlay) {
            Overlay(
                number = index + 1,
                total = channels.size,
                name = channel.name,
                icon = channel.icon,
                favorite = vm.isFavorite(channel.id),
                epg = epg,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

@Composable
internal fun Overlay(
    number: Int,
    total: Int,
    name: String,
    icon: String?,
    favorite: Boolean,
    epg: List<EpgEntry>,
    modifier: Modifier,
) {
    val hm = remember { SimpleDateFormat("HH:mm", Locale.FRANCE) }
    val now = System.currentTimeMillis()
    val current = epg.firstOrNull { now in it.start until it.end } ?: epg.firstOrNull()
    val next = current?.let { c -> epg.firstOrNull { it.start >= c.end } }
    val shape = RoundedCornerShape(26.dp)

    Box(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xAA000000))))
            .padding(horizontal = 48.dp, vertical = 32.dp),
    ) {
        // Carte « verre dépoli »
        Row(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Color(0xD91C1F27))
                .border(1.dp, Color.White.copy(alpha = 0.10f), shape)
                .padding(24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(width = 160.dp, height = 90.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White.copy(alpha = 0.07f)),
                contentAlignment = Alignment.Center,
            ) {
                if (icon != null) {
                    AsyncImage(
                        model = icon,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().padding(12.dp),
                    )
                } else {
                    Text("$number", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Color.White.copy(alpha = 0.6f))
                }
            }
            Spacer(Modifier.width(24.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        name,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (favorite) {
                        Spacer(Modifier.width(10.dp))
                        Text("★", fontSize = 24.sp, color = Color(0xFFFFC94D))
                    }
                    Spacer(Modifier.weight(1f))
                    Text("$number / $total", fontSize = 15.sp, color = Color.Gray)
                }
                if (current != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        current.title,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFFE5E7EB),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(hm.format(Date(current.start)), fontSize = 13.sp, color = Color.Gray)
                        Spacer(Modifier.width(10.dp))
                        ProgressBar(
                            ((now - current.start).toFloat() / (current.end - current.start)).coerceIn(0f, 1f),
                            Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(hm.format(Date(current.end)), fontSize = 13.sp, color = Color.Gray)
                    }
                }
                if (next != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Ensuite · ${hm.format(Date(next.start))}  ${next.title}",
                        fontSize = 14.sp,
                        color = Color.Gray,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    Hint("↑ ↓  chaîne précédente / suivante")
                    Hint("→  ${if (favorite) "retirer des" else "ajouter aux"} favoris")
                    Hint("Retour  accueil")
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, fontSize = 13.sp, color = Color(0xFF8A93A3))
}
