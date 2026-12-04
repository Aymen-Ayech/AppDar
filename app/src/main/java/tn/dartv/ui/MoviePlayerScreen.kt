package tn.dartv.ui

import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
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
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import tn.dartv.AppViewModel
import tn.dartv.Screen
import tn.dartv.data.XtreamApi

/**
 * Lecture d'un film : OK = pause / lecture, ← → = reculer de 10 s / avancer de 30 s,
 * Retour = quitter (la position est retenue pour « Reprendre »).
 */
@OptIn(UnstableApi::class)
@Composable
fun MoviePlayerScreen(vm: AppViewModel, state: Screen.MoviePlayer) {
    val context = LocalContext.current
    val movie = state.movie
    var playing by remember { mutableStateOf(true) }
    var buffering by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var bar by remember { mutableStateOf(true) }
    var barKey by remember { mutableIntStateOf(0) }
    var position by remember { mutableLongStateOf(state.startMs) }
    var duration by remember { mutableLongStateOf(0L) }
    var videoSize by remember { mutableStateOf("") }
    var resumedAt by remember { mutableStateOf(if (state.startMs > 0) state.startMs else -1L) }

    val player = remember {
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(XtreamApi.USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
        // Mémoire tampon bornée en taille : un film 4K ne doit pas remplir la mémoire de la box.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(10_000, 30_000, 2_500, 5_000)
            .setTargetBufferBytes(40 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http)))
            .setLoadControl(loadControl)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(30_000)
            .build()
            .apply {
                setMediaItem(MediaItem.fromUri(vm.movieUrl(movie)), state.startMs)
                playWhenReady = true
                volume = vm.playerVolume
                prepare()
            }
    }

    fun save() {
        val d = player.duration.takeIf { it > 0 } ?: duration
        vm.saveResume(movie, player.currentPosition, d)
    }

    fun showBar() { bar = true; barKey++ }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(s: Int) {
                buffering = s == Player.STATE_BUFFERING
                if (s == Player.STATE_READY) {
                    error = null
                    duration = player.duration.coerceAtLeast(0)
                }
                if (s == Player.STATE_ENDED) {
                    when {
                        // Épisode fini : le suivant démarre tout seul.
                        state.next.isNotEmpty() -> vm.playNext(state.next)
                        movie.seriesId > 0 -> { vm.finishSeries(movie.seriesId); vm.closeMovie(movie) }
                        else -> { vm.saveResume(movie, 0, 0); vm.closeMovie() } // film fini : retiré de « Reprendre »
                    }
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }

            override fun onVideoSizeChanged(size: VideoSize) {
                videoSize = describeVideo(size, player.videoFormat)
            }

            override fun onPlayerError(e: PlaybackException) {
                buffering = false
                error = "Film indisponible pour le moment (${e.errorCodeName}).\nOK pour réessayer, Retour pour quitter."
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    // Sortie de DarTV (bouton Accueil) : on retient la position et on met en pause.
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) {
                save()
                player.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Position affichée : relevée deux fois par seconde seulement quand la barre est visible.
    LaunchedEffect(bar) {
        while (bar) {
            position = player.currentPosition
            duration = player.duration.coerceAtLeast(0)
            delay(500)
        }
    }
    // Barre cachée après 4 s, sauf en pause.
    LaunchedEffect(barKey, playing) {
        if (playing) {
            delay(4_000)
            bar = false
        }
    }
    // Sauvegarde régulière (coupure de courant, box qui redémarre…).
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            if (player.isPlaying) save()
        }
    }
    LaunchedEffect(resumedAt) {
        if (resumedAt > 0) { delay(5_000); resumedAt = -1 }
    }

    BackHandler {
        save()
        vm.closeMovie(movie)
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
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause -> {
                        if (error != null) {
                            error = null
                            player.prepare()
                        } else if (player.isPlaying) {
                            player.pause()
                            save()
                        } else {
                            player.play()
                        }
                        showBar()
                        true
                    }
                    Key.DirectionLeft, Key.MediaRewind -> { player.seekBack(); showBar(); true }
                    Key.DirectionRight, Key.MediaFastForward -> { player.seekForward(); showBar(); true }
                    Key.DirectionUp, Key.DirectionDown -> { showBar(); true }
                    else -> false
                }
            },
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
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
            androidx.compose.material3.CircularProgressIndicator(color = Accent, modifier = Modifier.align(Alignment.Center).size(56.dp))
        }

        if (resumedAt > 0 && error == null) {
            Text(
                "Reprise à ${clock(resumedAt)}",
                fontSize = 18.sp,
                color = Color.White,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 36.dp)
                    .background(Color(0xCC000000), androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                    .padding(horizontal = 20.dp, vertical = 10.dp),
            )
        }

        error?.let {
            Text(
                it,
                fontSize = 20.sp,
                color = Color.White,
                modifier = Modifier.align(Alignment.Center).background(Color(0xCC000000)).padding(24.dp),
            )
        }

        if (bar) {
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000))))
                    .padding(horizontal = 56.dp, vertical = 28.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (playing) "▶" else "❚❚", fontSize = 22.sp, color = Color.White)
                    Spacer(Modifier.width(14.dp))
                    Text(
                        if (movie.seriesId > 0) movie.name else movie.title + (movie.year?.let { "  ($it)" } ?: ""),
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (videoSize.isNotEmpty()) Text(videoSize, fontSize = 14.sp, color = Color(0xFFB4BAC6))
                }
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(clock(position), fontSize = 15.sp, color = Color.White)
                    Spacer(Modifier.width(14.dp))
                    ProgressBar(if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f, Modifier.weight(1f))
                    Spacer(Modifier.width(14.dp))
                    Text(if (duration > 0) clock(duration) else "--:--", fontSize = 15.sp, color = Color.White)
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "OK  pause / lecture     ←  -10 s     →  +30 s     Retour  quitter (reprise retenue)",
                    fontSize = 13.sp,
                    color = Color(0xFF8A93A3),
                )
            }
        }
    }
}

/** 4 521 000 ms → « 1:15:21 ». */
internal fun clock(ms: Long): String {
    val t = (ms / 1000).coerceAtLeast(0)
    val h = t / 3600
    val m = (t % 3600) / 60
    val s = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
