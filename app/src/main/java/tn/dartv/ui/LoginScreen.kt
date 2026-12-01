package tn.dartv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import tn.dartv.TextTarget
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tn.dartv.AppViewModel

@Composable
fun LoginScreen(vm: AppViewModel) {
    // Après « Changer de compte », le compte précédent est pré-rempli : un appui suffit pour revenir.
    // Pour AJOUTER un fournisseur, les champs restent vides.
    val adding = vm.addingAccount != null
    val prev = remember { if (adding) null else vm.prefs.previousAccount }
    // Ajout d'un fournisseur : Retour revient au fournisseur d'avant.
    androidx.activity.compose.BackHandler(enabled = adding) { vm.cancelAddAccount() }
    var server by rememberSaveable { mutableStateOf(prev?.server ?: "http://") }
    var user by rememberSaveable { mutableStateOf(prev?.username ?: "") }
    var pass by rememberSaveable { mutableStateOf(prev?.password ?: "") }
    val focusManager = LocalFocusManager.current
    val first = remember { FocusRequester() }
    val connect = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { (if (prev != null) connect else first).requestFocus() } }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        focusedBorderColor = Accent,
        unfocusedBorderColor = Color.Gray,
        focusedLabelColor = Accent,
        unfocusedLabelColor = Color.Gray,
        cursorColor = Accent,
    )
    val next = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) })
    val fieldMod = Modifier.width(520.dp)

    // Le téléphone (télécommande web) peut écrire dans le champ sélectionné.
    fun target(label: String, secret: Boolean, get: () -> String, set: (String) -> Unit) =
        Modifier.onFocusChanged { if (it.isFocused) vm.textTarget = TextTarget(label, secret, get, set) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { vm.textTarget = null } }
    // Connexion envoyée depuis le téléphone.
    androidx.compose.runtime.LaunchedEffect(vm.remoteLogin) {
        vm.remoteLogin?.let { (s0, u0, p0) ->
            server = s0; user = u0; pass = p0
            vm.remoteLogin = null
            vm.login(s0, u0, p0)
        }
    }

    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("DarTV", style = MaterialTheme.typography.displaySmall, color = Accent)
        Text(
            if (adding) "Ajouter un fournisseur IPTV (Xtream Codes) · Retour pour annuler" else "Connectez votre compte IPTV (Xtream Codes)",
            style = MaterialTheme.typography.titleMedium,
            color = Color.LightGray,
        )
        Spacer(Modifier.height(14.dp))

        OutlinedTextField(
            value = server, onValueChange = { server = it },
            label = { androidx.compose.material3.Text("Serveur (ex. http://exemple.com:80)") },
            singleLine = true, colors = fieldColors,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            keyboardActions = next,
            modifier = fieldMod.focusRequester(first).then(target("Serveur", false, { server }, { server = it })),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = user, onValueChange = { user = it },
            label = { androidx.compose.material3.Text("Nom d'utilisateur") },
            singleLine = true, colors = fieldColors,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            keyboardActions = next,
            modifier = fieldMod.then(target("Nom d'utilisateur", false, { user }, { user = it })),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = pass, onValueChange = { pass = it },
            label = { androidx.compose.material3.Text("Mot de passe") },
            singleLine = true, colors = fieldColors,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { vm.login(server, user, pass) }),
            modifier = fieldMod.then(target("Mot de passe", true, { pass }, { pass = it })),
        )
        Spacer(Modifier.height(14.dp))
        Button(onClick = { vm.login(server, user, pass) }, enabled = !vm.loggingIn, modifier = Modifier.focusRequester(connect)) {
            Text(if (vm.loggingIn) "Connexion…" else "Se connecter")
        }
        if (prev != null && vm.loginError == null && !vm.loggingIn) {
            Spacer(Modifier.height(10.dp))
            Text(
                "Compte précédent pré-rempli : appuyez sur OK pour vous reconnecter.",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.LightGray,
            )
        }
        vm.loginError?.let {
            Spacer(Modifier.height(16.dp))
            Text(it, color = Accent, style = MaterialTheme.typography.titleSmall)
        }
        vm.remoteUrl?.let { url ->
            Spacer(Modifier.height(16.dp))
            androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.foundation.layout.Box(
                    Modifier.size(120.dp).background(Color.White, androidx.compose.foundation.shape.RoundedCornerShape(10.dp)).padding(8.dp),
                ) { QrCode("$url/?pin=${vm.prefs.remotePin}", Modifier.fillMaxSize()) }
                Spacer(Modifier.width(16.dp))
                Column {
                    Text(url.removePrefix("http://"), style = MaterialTheme.typography.titleMedium, color = Color.White)
                    Text("code ${vm.prefs.remotePin.chunked(3).joinToString(" ")}", style = MaterialTheme.typography.titleLarge, color = Accent)
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        Text(
            "Vos identifiants restent uniquement sur cette box." +
                (vm.remoteUrl?.let { "\nPlus simple : scannez le QR code ci-dessous avec votre téléphone (même Wi-Fi)." } ?: ""),
            style = MaterialTheme.typography.bodySmall,
            color = Color.Gray,
        )
    }
}
