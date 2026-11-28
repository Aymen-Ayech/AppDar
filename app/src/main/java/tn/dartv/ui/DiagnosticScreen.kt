package tn.dartv.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Button
import androidx.tv.material3.Text
import tn.dartv.AppViewModel
import tn.dartv.data.DiagLog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Tout ce qu'il faut pour comprendre un problème à partir d'une simple photo de l'écran.
 * N'affiche jamais le nom d'utilisateur ni le mot de passe.
 */
@Composable
fun DiagnosticScreen(vm: AppViewModel) {
    BackHandler { vm.closeDiagnostic() }
    val context = LocalContext.current
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    val day = remember { SimpleDateFormat("dd/MM/yyyy", Locale.FRANCE) }
    val time = remember { SimpleDateFormat("HH:mm:ss", Locale.FRANCE) }
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
            .getOrNull() ?: "?"
    }
    val network = remember { networkSummary(context) }
    val acc = vm.accountInfo

    Column(Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 28.dp)) {
        Row {
            Column(Modifier.weight(1f)) {
                Text("Diagnostic", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text(
                    "Prenez cet écran en photo pour signaler un problème.",
                    fontSize = 15.sp,
                    color = Color.Gray,
                )
            }
            Button(onClick = { vm.pingServer() }, modifier = Modifier.focusRequester(focus)) {
                Text("Tester le serveur")
            }
            Spacer(Modifier.width(12.dp))
            Button(onClick = { vm.refresh() }) { Text(if (vm.refreshing) "Mise à jour…" else "Actualiser") }
            Spacer(Modifier.width(12.dp))
            Button(onClick = { vm.closeDiagnostic() }) { Text("Retour") }
        }
        Spacer(Modifier.height(20.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            InfoCard(
                "Appareil",
                listOf(
                    "DarTV" to version,
                    "Box" to "${Build.MANUFACTURER} ${Build.MODEL}",
                    "Android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                    "Réseau" to network,
                    "Mémoire libre" to memorySummary(context),
                    "Télécommande" to (vm.remoteUrl?.removePrefix("http://") ?: "inactive"),
                ),
                Modifier.weight(1f),
            )
            InfoCard(
                "Compte IPTV",
                listOf(
                    "Serveur" to vm.serverHost,
                    "Statut" to (acc?.status ?: "—") + if (acc?.trial == true) " (essai)" else "",
                    "Expire le" to (acc?.expiresAt?.let { day.format(Date(it)) } ?: "—"),
                    "Connexions" to if (acc?.maxConnections != null) "${acc.activeConnections ?: 0} / ${acc.maxConnections}" else "—",
                ),
                Modifier.weight(1f),
            )
            InfoCard(
                "Performances",
                listOf(
                    "Réponse serveur" to (vm.serverPingMs?.let { "$it ms" } ?: "—"),
                    "Chargement liste" to (vm.lastRefreshMs?.let { "$it ms" } ?: "—") +
                        (vm.lastRefreshAt?.let { " à ${time.format(Date(it))}" } ?: ""),
                    "Dernier zapping" to (vm.lastZapMs?.let { "$it ms" } ?: "—"),
                    "Format flux" to vm.prefs.format.uppercase(),
                    "Chaînes" to "${vm.channelCount} · ${vm.visibleCategories.size} groupes affichés",
                ),
                Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(20.dp))
        Text("Derniers évènements", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
        Spacer(Modifier.height(8.dp))
        if (DiagLog.entries.isEmpty()) {
            Text("Aucun évènement pour l'instant.", color = Color.Gray, fontSize = 14.sp)
        }
        LazyColumn(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.05f)),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(DiagLog.entries) { e ->
                Row {
                    Text(time.format(Date(e.time)), fontSize = 13.sp, color = Color.Gray)
                    Spacer(Modifier.width(14.dp))
                    Text(
                        (if (e.error) "✕  " else "✓  ") + e.message,
                        fontSize = 13.sp,
                        color = if (e.error) Color(0xFFFF8A8A) else Color(0xFFCFD5DE),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoCard(title: String, rows: List<Pair<String, String>>, modifier: Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White.copy(alpha = 0.07f))
            .padding(18.dp),
    ) {
        Text(title.uppercase(), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp, color = Accent)
        Spacer(Modifier.height(10.dp))
        rows.forEach { (k, v) ->
            Row(Modifier.padding(vertical = 3.dp)) {
                Text(k, fontSize = 14.sp, color = Color.Gray, modifier = Modifier.width(130.dp))
                Text(v, fontSize = 14.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private fun memorySummary(context: Context): String = runCatching {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
    val mi = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
    val rt = Runtime.getRuntime()
    val app = (rt.totalMemory() - rt.freeMemory()) / 1_048_576
    "${mi.availMem / 1_048_576} / ${mi.totalMem / 1_048_576} Mo" + (if (mi.lowMemory) " ⚠ faible" else "") + " · DarTV $app Mo"
}.getOrDefault("—")

private fun networkSummary(context: Context): String = runCatching {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return "Hors ligne"
    val type = when {
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Câble"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
        else -> "Autre"
    }
    val mbps = caps.linkDownstreamBandwidthKbps / 1000
    if (mbps > 0) "$type · ~$mbps Mbit/s" else type
}.getOrDefault("Inconnu")
