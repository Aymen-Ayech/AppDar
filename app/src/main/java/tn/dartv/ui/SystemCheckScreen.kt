package tn.dartv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import tn.dartv.data.SystemCheck

/** Bilan « pourquoi le mode développeur ne s'active pas » (lecture seule). */
@Composable
fun SystemCheckScreen(vm: AppViewModel) {
    BackHandler { vm.closeDiagnostic() }
    val ctx = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    val report = remember(refresh) { SystemCheck.run(ctx) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    Column(Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 20.dp)) {
        Text("Mode développeur", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Color.White)
        Text("Bilan de la box : ce qui peut empêcher l'activation. Rien n'est modifié.", fontSize = 15.sp, color = Color.Gray)
        Spacer(Modifier.height(16.dp))

        Text(
            report.verdict,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Accent.copy(alpha = 0.35f)).padding(horizontal = 16.dp, vertical = 10.dp),
        )
        Spacer(Modifier.height(16.dp))

        Row {
            Button(onClick = { SystemCheck.openDeveloperSettings(ctx) }, modifier = Modifier.focusRequester(focus)) {
                Text("Ouvrir les options développeur")
            }
            Spacer(Modifier.width(12.dp))
            Button(onClick = { SystemCheck.openAbout(ctx) }) { Text("Ouvrir « À propos »") }
            Spacer(Modifier.width(12.dp))
            Button(onClick = { refresh++ }) { Text("Revérifier") }
            Spacer(Modifier.width(12.dp))
            Button(onClick = { vm.closeDiagnostic() }) { Text("Retour") }
        }
        Spacer(Modifier.height(12.dp))

        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = 0.06f)).padding(horizontal = 18.dp, vertical = 10.dp),
        ) {
            report.items.forEach { item ->
                Row(Modifier.padding(vertical = 2.dp)) {
                    Text(item.label, fontSize = 14.sp, color = Color.Gray, modifier = Modifier.width(280.dp))
                    Text(
                        (if (item.problem) "⚠  " else "") + item.value,
                        fontSize = 14.sp,
                        fontWeight = if (item.problem) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (item.problem) Color(0xFFFF8A8A) else Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
