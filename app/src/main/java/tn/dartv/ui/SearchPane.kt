package tn.dartv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Button
import androidx.tv.material3.Text
import tn.dartv.AppViewModel
import tn.dartv.TextTarget

/**
 * Onglet « 🔍 Rechercher » : un titre de film ou de série, puis OK.
 * La première recherche télécharge la liste complète (une demande pour les films, une pour
 * les séries) ; les suivantes cherchent directement dans la box.
 */
@Composable
fun SearchPane(vm: AppViewModel) {
    var text by remember { mutableStateOf(vm.searchText) }
    val colors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        focusedBorderColor = Gold,
        unfocusedBorderColor = Color.Gray,
        focusedLabelColor = Gold,
        unfocusedLabelColor = Color.Gray,
        cursorColor = Gold,
    )
    // Le téléphone (télécommande web) peut écrire dans le champ.
    DisposableEffect(Unit) { onDispose { vm.textTarget = null } }

    Column {
        Row(
            Modifier.fillMaxWidth().padding(start = 56.dp, end = 56.dp, top = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { androidx.compose.material3.Text("Titre d'un film ou d'une série") },
                singleLine = true,
                colors = colors,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { vm.search(text) }, onDone = { vm.search(text) }),
                modifier = Modifier.width(620.dp).onFocusChanged {
                    if (it.isFocused) vm.textTarget = TextTarget("Recherche", false, { text }, { v -> text = v; vm.search(v) })
                },
            )
            Spacer(Modifier.width(16.dp))
            Button(onClick = { vm.search(text) }, enabled = !vm.searching) {
                Text(if (vm.searching) "Recherche…" else "Rechercher")
            }
        }
        Text(
            vm.searchStatus ?: "La première recherche prend un peu de temps (liste complète, une seule fois) ; les suivantes sont immédiates.",
            fontSize = 14.sp,
            color = Color(0xFFB4BAC6),
            modifier = Modifier.padding(start = 56.dp, top = 10.dp, bottom = 6.dp),
        )
        LazyColumn(contentPadding = PaddingValues(bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (vm.searchMovies.isNotEmpty()) {
                item(key = "q_films") {
                    MovieRowView("Films trouvés (${vm.searchMovies.size})", vm.searchMovies, onFocus = {}, onClick = vm::playMovie)
                }
            }
            if (vm.searchSeries.isNotEmpty()) {
                item(key = "q_series") {
                    SeriesRowView("Séries trouvées (${vm.searchSeries.size})", vm.searchSeries, onFocus = {}, onClick = vm::openSeries)
                }
            }
            item { Spacer(Modifier.height(1.dp)) }
        }
    }
}
