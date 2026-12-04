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
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.VideoSize
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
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
import tn.dartv.FAVORITES
import tn.dartv.RECENT
import tn.dartv.Screen
import tn.dartv.Shelf
import tn.dartv.Tab
import tn.dartv.data.EpgEntry
import tn.dartv.data.XtreamApi
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(vm: AppViewModel, state: Screen.Player) {
    val context = LocalContext.current
    // Liste parcourue avec haut / bas : celle d'où vient la chaîne, ou le groupe choisi dans le panneau.
    var channels by remember { mutableStateOf(state.channels) }
    var index by remember { mutableIntStateOf(state.index) }
    val channel = channels[index]

    // Panneau de zapping (Retour pendant la lecture).
    var panel by remember { mutableStateOf(false) }
    var panelKey by remember { mutableIntStateOf(0) }
    var groups by remember { mutableStateOf(emptyList<Shelf>()) }
    var groupIndex by remember { mutableIntStateOf(0) }
    var row by remember { mutableIntStateOf(0) }
    var shelfKey by remember { mutableStateOf(vm.lastShelf) }

    var ext by remember { mutableStateOf(vm.prefs.format) }
    var triedOther by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }      // essais pour la chaîne / le format en cours
    var wasPlaying by remember { mutableStateOf(false) }  // la chaîne a déjà démarré (coupure en cours de route)
    var retryKey by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var buffering by remember { mutableStateOf(true) }
    var overlay by remember { mutableStateOf(true) }
    var overlayKey by remember { mutableIntStateOf(0) }
    var epg by remember { mutableStateOf<List<EpgEntry>>(emptyList()) }
    var startedAt by remember { mutableStateOf(0L) }

    // Résolution reçue (lue par le lecteur) et débit en direct (octets comptés au téléchargement).
    var videoSize by remember { mutableStateOf("") }
    var bitrate by remember { mutableStateOf<String?>(null) }
    val bytesIn = remember { java.util.concurrent.atomic.AtomicLong(0) }

    val player = remember {
        val counter = object : TransferListener {
            override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
            override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
            override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
                bytesIn.addAndGet(bytesTransferred.toLong())
            }
            override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        }
        val http = DefaultHttpDataSource.Factory()
            .setTransferListener(counter)
            .setUserAgent(XtreamApi.USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(12_000)
            .setReadTimeoutMs(15_000)
        val loadControl = DefaultLoadControl.Builder()
            // Démarrage rapide : on lance la lecture dès ~1,5 s en mémoire.
            .setBufferDurationsMs(15_000, 50_000, 1_500, 3_000)
            .build()
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http)))
            .setLoadControl(loadControl)
            .build()
            .apply { playWhenReady = true; volume = vm.playerVolume }
    }

    fun showOverlay() {
        overlay = true
        overlayKey++
    }

    fun resetForChannel() {
        ext = vm.prefs.format
        triedOther = false
        attempt = 0
        wasPlaying = false
        info = null
    }

    fun zap(delta: Int) {
        index = (index + delta).mod(channels.size)
        resetForChannel()
        if (!panel) showOverlay()
    }

    fun rowOfPlaying(g: Shelf) = g.channels.indexOfFirst { it.id == channel.id }.coerceAtLeast(0)

    fun openPanel() {
        var gs = vm.shelves(vm.selectedTab).ifEmpty { vm.shelves(Tab.HOME) }
        var gi = gs.indexOfFirst { g -> g.key == shelfKey && g.channels.any { it.id == channel.id } }
        // Sinon la rangée thématique qui contient la chaîne, avant Favoris et Récents.
        if (gi < 0) gi = gs.indexOfFirst { g -> g.key != FAVORITES && g.key != RECENT && g.channels.any { it.id == channel.id } }
        if (gi < 0) gi = gs.indexOfFirst { g -> g.channels.any { it.id == channel.id } }
        if (gi < 0) {
            gs = listOf(Shelf("__now__", vm.groupLabel(channel.categoryId).ifBlank { "Chaînes" }, channels)) + gs
            gi = 0
        }
        groups = gs
        groupIndex = gi
        row = rowOfPlaying(gs[gi])
        overlay = false
        panel = true
        panelKey++
    }

    fun panelKeys(key: Key): Boolean {
        val g = groups.getOrNull(groupIndex) ?: return false
        when (key) {
            Key.DirectionUp -> row = (row - 1).coerceAtLeast(0)
            Key.DirectionDown -> row = (row + 1).coerceAtMost(g.channels.size - 1)
            Key.DirectionLeft, Key.DirectionRight -> {
                groupIndex = (groupIndex + if (key == Key.DirectionRight) 1 else -1).mod(groups.size)
                row = rowOfPlaying(groups[groupIndex])
            }
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                val pick = g.channels.getOrNull(row) ?: return true
                if (pick.id == channel.id && error == null) {
                    panel = false
                } else {
                    channels = g.channels
                    index = row
                    shelfKey = g.key
                    vm.rememberShelf(g.key)
                    resetForChannel()
                    error = null
                    retryKey++
                }
            }
            Key.ChannelUp -> zap(-1)
            Key.ChannelDown -> zap(1)
            else -> return false
        }
        panelKey++
        return true
    }

    fun retry() {
        attempt++
        retryKey++
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                buffering = playbackState == Player.STATE_BUFFERING || playbackState == Player.STATE_IDLE
                if (playbackState == Player.STATE_READY) {
                    error = null
                    info = null
                    attempt = 0
                    wasPlaying = true
                    vm.onFormatWorked(ext, switched = triedOther)
                    if (startedAt > 0) {
                        vm.reportZap(channels[index].name, ext, System.currentTimeMillis() - startedAt)
                        startedAt = 0
                    }
                }
            }

            override fun onVideoSizeChanged(size: VideoSize) {
                videoSize = describeVideo(size, player.videoFormat)
            }

            override fun onPlayerError(e: PlaybackException) {
                val name = channels[index].name
                when {
                    // Coupure pendant la lecture : on se reconnecte tout seul.
                    wasPlaying && attempt < 5 -> {
                        vm.reportPlaybackError(name, ext, e.errorCodeName, "reconnexion")
                        info = "Reconnexion…"
                        retry()
                    }
                    // Au démarrage : le serveur (1 connexion max) n'a peut-être pas encore libéré
                    // la chaîne précédente → on réessaie le même format avant d'en changer.
                    !wasPlaying && attempt < 2 -> {
                        vm.reportPlaybackError(name, ext, e.errorCodeName, "nouvel essai")
                        retry()
                    }
                    !wasPlaying && !triedOther -> {
                        vm.reportPlaybackError(name, ext, e.errorCodeName, "essai autre format")
                        triedOther = true
                        attempt = 0
                        ext = if (ext == "ts") "m3u8" else "ts"
                    }
                    else -> {
                        vm.reportPlaybackError(name, ext, e.errorCodeName, null)
                        info = null
                        buffering = false
                        error = "Chaîne indisponible pour le moment." +
                            (if (vm.accountInfo?.maxConnections == 1) "\nVotre abonnement n'autorise qu'une connexion : vérifiez que TiviMate est fermé." else "") +
                            "\n↑ / ↓ pour changer de chaîne, OK pour réessayer."
                    }
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    // Quand on quitte DarTV (bouton Accueil), on coupe le flux pour libérer la connexion IPTV ;
    // on le relance au retour.
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> player.stop()
                androidx.lifecycle.Lifecycle.Event.ON_START -> if (player.playbackState == Player.STATE_IDLE) {
                    attempt = 0
                    retryKey++
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // (Re)lance la lecture quand la chaîne, le format ou un nouvel essai le demande.
    LaunchedEffect(channel.id, ext, retryKey) {
        error = null
        buffering = true
        if (attempt > 0) {
            player.stop() // libère la connexion avant de réessayer
            delay(listOf(1_500L, 3_000L, 5_000L, 8_000L, 10_000L)[(attempt - 1).coerceAtMost(4)])
        }
        videoSize = ""
        val item = MediaItem.Builder()
            .setUri(vm.streamUrl(channel, ext))
            .apply { if (ext == "m3u8") setMimeType(MimeTypes.APPLICATION_M3U8) }
            .build()
        player.setMediaItem(item)
        startedAt = System.currentTimeMillis()
        player.prepare()
        vm.prefs.lastChannel = channel.id
        vm.nowPlaying = channel
        vm.markWatched(channel.id)
    }

    LaunchedEffect(channel.id) {
        epg = emptyList()
        delay(400) // évite des requêtes inutiles en zappant vite
        epg = vm.loadEpg(channel.id)
        // Pas de programme pour cette version (souvent la 4K) : celui d'une autre version.
        if (epg.isEmpty()) vm.requestEpg(channel.id)
    }

    LaunchedEffect(overlayKey, overlay) {
        if (overlay) {
            delay(5_000)
            overlay = false
        }
    }

    // Débit : relevé une fois par seconde, seulement quand le bandeau est affiché.
    LaunchedEffect(overlay) {
        bitrate = null
        if (!overlay) return@LaunchedEffect
        var last = bytesIn.get()
        var t = System.nanoTime()
        while (true) {
            delay(1_000)
            val now = System.nanoTime()
            val b = bytesIn.get()
            val mbps = (b - last) * 8.0 / ((now - t) / 1e9) / 1e6
            bitrate = String.format(Locale.FRANCE, "%.1f Mb/s", mbps)
            last = b
            t = now
        }
    }

    // Fermeture automatique du panneau après 10 s sans appui.
    LaunchedEffect(panelKey, panel) {
        if (panel) {
            delay(10_000)
            panel = false
        }
    }

    // Retour : plein écran, puis panneau de zapping, puis accueil.
    BackHandler {
        if (panel) vm.closePlayer(channel.id) else openPanel()
    }

    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focus)
            .focusable()
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                if (panel) return@onKeyEvent panelKeys(e.key)
                when (e.key) {
                    Key.DirectionUp, Key.ChannelUp -> { zap(-1); true }
                    Key.DirectionDown, Key.ChannelDown -> { zap(1); true }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        if (error != null) {
                            resetForChannel()
                            error = null
                            retryKey++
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
        val listWidth = maxWidth * 0.56f
        val videoWidth = maxWidth - listWidth - 48.dp
        val videoHeight = videoWidth * 9f / 16f
        val videoTop = 24.dp
        // Même vue vidéo en plein écran et en petit : le flux n'est pas coupé.
        Box(
            if (panel) {
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = videoTop, end = 24.dp)
                    .size(videoWidth, videoHeight)
                    .border(2.dp, Accent)
            } else {
                Modifier.fillMaxSize()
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

        info?.let {
            Text(
                it,
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 40.dp)
                    .background(Color(0xCC000000), RoundedCornerShape(12.dp))
                    .padding(horizontal = 20.dp, vertical = 10.dp),
            )
        }

        error?.let {
            Text(
                if (panel) "Chaîne indisponible pour le moment." else it,
                style = if (panel) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleLarge,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color(0xCC000000))
                    .padding(if (panel) 10.dp else 24.dp),
            )
        }
        }

        if (panel && groups.isNotEmpty()) {
            ZapPanel(
                vm = vm,
                groups = groups,
                groupIndex = groupIndex,
                row = row,
                playingId = channel.id,
                listWidth = listWidth,
                videoBottom = videoTop + videoHeight,
            )
        }

        if (overlay && !panel) {
            Overlay(
                number = index + 1,
                total = channels.size,
                name = channel.name,
                icon = channel.icon,
                favorite = vm.isFavorite(channel.id),
                epg = epg.ifEmpty { vm.epgCache[channel.id].orEmpty() },
                tech = listOfNotNull(
                    videoSize.takeIf { it.isNotEmpty() }?.let { "Réel : $it" },
                    "Débit : ${bitrate ?: "…"}",
                ).joinToString("      "),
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
    tech: String,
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
                Spacer(Modifier.height(10.dp))
                Text(tech, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Color(0xFFB4BAC6))
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    Hint("↑ ↓  chaîne précédente / suivante")
                    Hint("→  ${if (favorite) "retirer des" else "ajouter aux"} favoris")
                    Hint("Retour  liste des chaînes")
                }
            }
        }
    }
}

/** « 3840×2160 (4K) · 50 i/s · HEVC » d'après ce que le lecteur décode réellement. */
internal fun describeVideo(size: VideoSize, format: Format?): String {
    if (size.width <= 0 || size.height <= 0) return ""
    val h = minOf(size.width, size.height)
    val label = when {
        h >= 2000 -> "4K"
        h >= 1000 -> "Full HD"
        h >= 700 -> "HD"
        else -> "SD"
    }
    val fps = format?.frameRate?.takeIf { it > 0 }?.let { " · ${Math.round(it)} i/s" } ?: ""
    val codec = when (format?.sampleMimeType) {
        MimeTypes.VIDEO_H265 -> " · HEVC"
        MimeTypes.VIDEO_H264 -> " · H.264"
        MimeTypes.VIDEO_MPEG2 -> " · MPEG-2"
        else -> ""
    }
    return "${size.width}×${size.height} ($label)$fps$codec"
}

@Composable
private fun Hint(text: String) {
    Text(text, fontSize = 13.sp, color = Color(0xFF8A93A3))
}
