package tn.dartv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Button
import androidx.tv.material3.Text
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import tn.dartv.AppViewModel

/** Grand écran : adresse, code lisible et QR code pour ouvrir la télécommande sur le téléphone. */
@Composable
fun RemoteInfoScreen(vm: AppViewModel) {
    BackHandler { vm.closeDiagnostic() }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val url = vm.remoteUrl
    val pin = vm.prefs.remotePin

    Column(Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 32.dp)) {
        Text("Télécommande téléphone", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Color.White)
        Spacer(Modifier.height(24.dp))
        if (url == null) {
            Text(
                "Inactive : la box n'est pas connectée au Wi-Fi (ou au réseau local).",
                fontSize = 20.sp,
                color = Color.Gray,
            )
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // QR code : ouvre la page déjà connectée (le code est inclus).
                Box(
                    Modifier.size(260.dp).clip(RoundedCornerShape(18.dp)).background(Color.White).padding(14.dp),
                ) {
                    QrCode("$url/?pin=$pin", Modifier.fillMaxSize())
                }
                Spacer(Modifier.width(40.dp))
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Step("1", "Connectez le téléphone au même Wi-Fi que la box.")
                    Step("2", "Scannez le QR code avec l'appareil photo du téléphone.")
                    Text("ou ouvrez dans le navigateur :", fontSize = 16.sp, color = Color.Gray)
                    Text(url, fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text("puis entrez le code :", fontSize = 16.sp, color = Color.Gray)
                    Text(
                        pin.chunked(3).joinToString("  "),
                        fontSize = 48.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 4.sp,
                        color = Accent,
                    )
                }
            }
        }
        Spacer(Modifier.height(28.dp))
        Button(onClick = { vm.closeDiagnostic() }, modifier = Modifier.focusRequester(focus)) { Text("Retour") }
    }
}

@Composable
private fun Step(n: String, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(34.dp).clip(RoundedCornerShape(50)).background(Accent), contentAlignment = Alignment.Center) {
            Text(n, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
        Spacer(Modifier.width(14.dp))
        Text(text, fontSize = 19.sp, color = Color.White)
    }
}

@Composable
fun QrCode(content: String, modifier: Modifier = Modifier) {
    val matrix = remember(content) {
        QRCodeWriter().encode(
            content, BarcodeFormat.QR_CODE, 0, 0,
            mapOf(EncodeHintType.MARGIN to 0, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M),
        )
    }
    Canvas(modifier) {
        val cell = size.minDimension / matrix.width
        for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
            if (matrix[x, y]) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
        }
    }
}
