package tn.dartv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import tn.dartv.AppViewModel

/**
 * Fournisseurs IPTV enregistrés sur la box : passer de l'un à l'autre, en ajouter, en retirer.
 * Chacun garde ses favoris, chaînes récentes et reprises.
 */
@Composable
fun AccountsScreen(vm: AppViewModel) {
    BackHandler { vm.closeDiagnostic() }
    val current = vm.activeAccountId
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(confirmDelete) { if (confirmDelete) { kotlinx.coroutines.delay(5_000); confirmDelete = false } }

    Column(Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 36.dp)) {
        Text("👤 Fournisseur IPTV", fontSize = 32.sp, fontWeight = FontWeight.Bold, color = Color.White)
        Text(
            "Chaque fournisseur garde ses favoris, ses chaînes récentes et ses reprises. Les identifiants restent sur cette box.",
            fontSize = 15.sp,
            color = Color.Gray,
        )
        LazyColumn(
            Modifier.width(720.dp).padding(top = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 40.dp),
        ) {
            items(vm.accountList, key = { it.id }) { a ->
                val on = a.id == current
                AccountRow(
                    (if (on) "✓  " else "     ") + a.label,
                    if (on) "En cours" else "OK pour passer à ce fournisseur",
                    highlight = on,
                    modifier = if (on || (current == null && a == vm.accountList.first())) Modifier.focusRequester(first) else Modifier,
                ) { vm.switchAccount(a.id) }
            }
            item {
                AccountRow(
                    "＋  Ajouter un fournisseur",
                    "Adresse du serveur, identifiant et mot de passe (Retour pour annuler)",
                    modifier = if (vm.accountList.isEmpty()) Modifier.focusRequester(first) else Modifier,
                ) { vm.addAccount() }
            }
            if (current != null) {
                item {
                    AccountRow(
                        "🗑  Retirer « ${vm.activeAccountLabel} » de la box",
                        if (confirmDelete) "Appuyez encore pour confirmer : identifiants, favoris et reprises seront effacés"
                        else "Efface ses identifiants, favoris et reprises de cette box",
                        danger = true,
                    ) { if (confirmDelete) vm.deleteActiveAccount() else confirmDelete = true }
                }
            }
        }
    }
}

@Composable
private fun AccountRow(
    title: String,
    subtitle: String,
    highlight: Boolean = false,
    danger: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().height(78.dp),
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(3.dp, Color.White), shape = shape)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = when {
                highlight -> Gold.copy(alpha = 0.35f)
                danger -> Color(0xFF3A1C22)
                else -> Color.White.copy(alpha = 0.07f)
            },
            focusedContainerColor = when {
                danger -> Color(0xFF6B2A33)
                else -> Color.White.copy(alpha = 0.18f)
            },
            contentColor = Color.White,
            focusedContentColor = Color.White,
        ),
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 22.dp), verticalArrangement = Arrangement.Center) {
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1)
            Text(subtitle, fontSize = 13.sp, color = Color(0xFFB4BAC6), maxLines = 1)
        }
    }
}
