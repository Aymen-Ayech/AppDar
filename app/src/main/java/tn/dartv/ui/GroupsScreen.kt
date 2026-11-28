package tn.dartv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tn.dartv.AppViewModel

/** Afficher / masquer chaque groupe. Rien n'est jamais supprimé. */
@Composable
fun GroupsScreen(vm: AppViewModel) {
    BackHandler { vm.closeGroups() }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    // Ordre figé à l'ouverture pour que la liste ne saute pas quand on coche.
    val ordered = remember { vm.visibleCategories + vm.hiddenCategories }

    Column(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 28.dp)) {
        Text("Gérer les groupes", style = MaterialTheme.typography.headlineMedium)
        Text(
            "OK pour afficher ou masquer un groupe. Les groupes masqués restent dans « Autres groupes ».",
            style = MaterialTheme.typography.bodyMedium,
            color = Color.Gray,
        )
        Spacer(Modifier.height(16.dp))
        Row {
            Button(onClick = { vm.closeGroups() }, modifier = Modifier.focusRequester(focus)) { Text("Terminé") }
            Spacer(Modifier.width(16.dp))
            Button(onClick = { vm.resetAutoGroups() }) { Text("Sélection auto : France + Tunisie/arabe, Info/Sport/Films") }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            "${vm.visibleCategories.size} affichés • ${vm.hiddenCategories.size} masqués",
            style = MaterialTheme.typography.labelLarge,
            color = Color.Gray,
        )
        Spacer(Modifier.height(8.dp))
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            contentPadding = PaddingValues(bottom = 32.dp),
        ) {
            items(ordered, key = { it.id }) { c ->
                val shown = c.id !in vm.hidden
                ListItem(
                    selected = false,
                    onClick = { vm.toggleHidden(c.id) },
                    headlineContent = {
                        Text(
                            c.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (shown) Color.Unspecified else Color.Gray,
                        )
                    },
                    supportingContent = {
                        Text("${vm.channelsByCat[c.id]?.size ?: 0} chaînes", color = Color.Gray)
                    },
                    trailingContent = {
                        Text(
                            if (shown) "✓ Affiché" else "Masqué",
                            color = if (shown) Accent else Color.Gray,
                            style = MaterialTheme.typography.titleSmall,
                        )
                    },
                )
            }
        }
    }
}
