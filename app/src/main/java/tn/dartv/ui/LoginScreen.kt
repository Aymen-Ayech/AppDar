package tn.dartv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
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
    var server by rememberSaveable { mutableStateOf("http://") }
    var user by rememberSaveable { mutableStateOf("") }
    var pass by rememberSaveable { mutableStateOf("") }
    val focusManager = LocalFocusManager.current
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }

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

    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("DarTV", style = MaterialTheme.typography.displayMedium, color = Accent)
        Text(
            "Connectez votre compte IPTV (Xtream Codes)",
            style = MaterialTheme.typography.titleMedium,
            color = Color.LightGray,
        )
        Spacer(Modifier.height(32.dp))

        OutlinedTextField(
            value = server, onValueChange = { server = it },
            label = { androidx.compose.material3.Text("Serveur (ex. http://exemple.com:80)") },
            singleLine = true, colors = fieldColors,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            keyboardActions = next,
            modifier = fieldMod.focusRequester(first),
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = user, onValueChange = { user = it },
            label = { androidx.compose.material3.Text("Nom d'utilisateur") },
            singleLine = true, colors = fieldColors,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            keyboardActions = next,
            modifier = fieldMod,
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = pass, onValueChange = { pass = it },
            label = { androidx.compose.material3.Text("Mot de passe") },
            singleLine = true, colors = fieldColors,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { vm.login(server, user, pass) }),
            modifier = fieldMod,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = { vm.login(server, user, pass) }, enabled = !vm.loggingIn) {
            Text(if (vm.loggingIn) "Connexion…" else "Se connecter")
        }
        vm.loginError?.let {
            Spacer(Modifier.height(16.dp))
            Text(it, color = Accent, style = MaterialTheme.typography.titleSmall)
        }
        Spacer(Modifier.height(24.dp))
        Text(
            "Vos identifiants restent uniquement sur cette box.",
            style = MaterialTheme.typography.bodySmall,
            color = Color.Gray,
        )
    }
}
