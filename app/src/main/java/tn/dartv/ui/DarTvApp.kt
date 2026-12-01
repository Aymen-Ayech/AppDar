package tn.dartv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.tv.material3.darkColorScheme
import tn.dartv.AppViewModel
import tn.dartv.Screen

val Accent = Color(0xFFE63946)
val Background = Color(0xFF0B111C)
val Panel = Color(0xFF131C2B)

private val colors = darkColorScheme(
    primary = Accent,
    onPrimary = Color.White,
    background = Background,
    surface = Panel,
    onSurface = Color(0xFFEDEFF3),
    onBackground = Color(0xFFEDEFF3),
)

@Composable
fun DarTvApp(vm: AppViewModel) {
    MaterialTheme(colorScheme = colors) {
      CompositionLocalProvider(LocalContentColor provides colors.onBackground) {
        Box(Modifier.fillMaxSize().background(Background)) {
            when (val s = vm.screen) {
                Screen.Login -> LoginScreen(vm)
                Screen.Loading -> LoadingScreen()
                is Screen.LoadError -> ErrorScreen(s.message, onRetry = { vm.refresh(initial = true) }, onLogout = vm::logout)
                Screen.Home -> HomeScreen(vm)
                Screen.Groups -> GroupsScreen(vm)
                Screen.Diagnostic -> DiagnosticScreen(vm)
                Screen.SystemCheck -> SystemCheckScreen(vm)
                Screen.RemoteInfo -> RemoteInfoScreen(vm)
                Screen.Accounts -> AccountsScreen(vm)
                is Screen.Player -> PlayerScreen(vm, s)
                // Un lecteur neuf par film / épisode (l'épisode suivant remplace le précédent).
                is Screen.MoviePlayer -> androidx.compose.runtime.key(s.movie.id) { MoviePlayerScreen(vm, s) }
                is Screen.SeriesDetail -> androidx.compose.runtime.key(s.series.id) { SeriesScreen(vm, s.series) }
            }
        }
      }
    }
}

@Composable
fun LoadingScreen() {
    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(color = Accent)
        Spacer(Modifier.height(24.dp))
        Text("Chargement des chaînes…", style = MaterialTheme.typography.titleLarge)
        Text(
            "La première fois peut prendre quelques secondes.",
            style = MaterialTheme.typography.bodyMedium,
            color = Color.Gray,
        )
    }
}

@Composable
fun ErrorScreen(message: String, onRetry: () -> Unit, onLogout: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Column(
        Modifier.fillMaxSize().padding(48.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Oups", style = MaterialTheme.typography.displaySmall, color = Accent)
        Spacer(Modifier.height(12.dp))
        Text(message, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(32.dp))
        Row {
            Button(onClick = onRetry, modifier = Modifier.focusRequester(focus)) { Text("Réessayer") }
            Spacer(Modifier.width(16.dp))
            // Deux appuis nécessaires, comme dans les Réglages.
            var confirm by remember { mutableStateOf(false) }
            LaunchedEffect(confirm) { if (confirm) { kotlinx.coroutines.delay(5_000); confirm = false } }
            Button(onClick = { if (confirm) onLogout() else confirm = true }) {
                Text(if (confirm) "Appuyez encore pour confirmer" else "Changer de compte")
            }
        }
    }
}
