package tn.dartv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Card
import androidx.tv.material3.ListItem
import androidx.tv.material3.ListItemDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import tn.dartv.AppViewModel
import tn.dartv.FAVORITES
import tn.dartv.data.Channel

@Composable
fun HomeScreen(vm: AppViewModel) {
    var showOthers by remember { mutableStateOf(vm.selectedGroup in vm.hidden) }
    val group = vm.selectedGroup
    val channels = vm.channelsOf(group)
    val returnId = vm.lastPlayed
    val returnIndex = channels.indexOfFirst { it.id == returnId }
    val firstGroupFocus = remember { FocusRequester() }
    val returnFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { if (returnIndex >= 0) returnFocus.requestFocus() else firstGroupFocus.requestFocus() }
    }

    Row(Modifier.fillMaxSize()) {
        // ----- Colonne des groupes -----
        Column(
            Modifier.width(320.dp).fillMaxHeight().background(Panel).padding(vertical = 20.dp),
        ) {
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("DarTV", style = MaterialTheme.typography.headlineMedium, color = Accent)
                if (vm.refreshing) {
                    Spacer(Modifier.width(12.dp))
                    Text("mise à jour…", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                }
            }
            Spacer(Modifier.height(12.dp))
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                item {
                    GroupItem(
                        title = "★  Favoris",
                        count = vm.favorites.size,
                        selected = group == FAVORITES,
                        modifier = Modifier.focusRequester(firstGroupFocus),
                        onFocus = { vm.selectedGroup = FAVORITES },
                    )
                }
                items(vm.visibleCategories, key = { it.id }) { c ->
                    GroupItem(
                        title = c.name,
                        count = vm.channelsByCat[c.id]?.size ?: 0,
                        selected = group == c.id,
                        onFocus = { vm.selectedGroup = c.id },
                    )
                }
                item { SectionLabel("Plus") }
                item {
                    ActionItem(
                        (if (showOthers) "▾  " else "▸  ") + "Autres groupes (${vm.hiddenCategories.size})",
                    ) { showOthers = !showOthers }
                }
                if (showOthers) {
                    items(vm.hiddenCategories, key = { "h" + it.id }) { c ->
                        GroupItem(
                            title = c.name,
                            count = vm.channelsByCat[c.id]?.size ?: 0,
                            selected = group == c.id,
                            dimmed = true,
                            onFocus = { vm.selectedGroup = c.id },
                        )
                    }
                }
                item { ActionItem("⚙  Gérer les groupes") { vm.openGroups() } }
                item { ActionItem("↻  Actualiser la liste") { vm.refresh() } }
                item { ActionItem("⎋  Changer de compte") { vm.logout() } }
            }
        }

        // ----- Grille des chaînes -----
        Column(Modifier.fillMaxSize().padding(start = 28.dp, top = 24.dp, end = 28.dp)) {
            Text(vm.groupName(group), style = MaterialTheme.typography.headlineSmall, maxLines = 1)
            Text(
                "OK : regarder   •   appui long sur OK : ajouter / retirer des favoris",
                style = MaterialTheme.typography.bodySmall,
                color = Color.Gray,
            )
            Spacer(Modifier.height(16.dp))
            if (channels.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        if (group == FAVORITES) "Aucun favori pour l'instant.\nFaites un appui long sur OK sur une chaîne pour l'ajouter."
                        else "Aucune chaîne dans ce groupe.",
                        color = Color.Gray,
                    )
                }
            } else {
                val gridState = rememberLazyGridState(
                    initialFirstVisibleItemIndex = if (returnIndex >= 0) returnIndex else 0,
                )
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4),
                    state = gridState,
                    contentPadding = PaddingValues(bottom = 32.dp, top = 4.dp, start = 4.dp, end = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    itemsIndexed(channels, key = { _, ch -> ch.id }) { index, ch ->
                        ChannelCard(
                            channel = ch,
                            favorite = vm.isFavorite(ch.id),
                            modifier = if (index == returnIndex) Modifier.focusRequester(returnFocus) else Modifier,
                            onClick = { vm.play(channels, index) },
                            onLongClick = { vm.toggleFavorite(ch.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = Color.Gray,
        modifier = Modifier.padding(start = 12.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun GroupItem(
    title: String,
    count: Int,
    selected: Boolean,
    onFocus: () -> Unit,
    modifier: Modifier = Modifier,
    dimmed: Boolean = false,
) {
    ListItem(
        selected = selected,
        onClick = onFocus,
        modifier = modifier.onFocusChanged { if (it.isFocused) onFocus() },
        colors = ListItemDefaults.colors(selectedContainerColor = Accent.copy(alpha = 0.35f)),
        headlineContent = {
            Text(
                title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (dimmed) Color.Gray else Color.Unspecified,
            )
        },
        trailingContent = { Text("$count", style = MaterialTheme.typography.labelMedium, color = Color.Gray) },
    )
}

@Composable
private fun ActionItem(title: String, onClick: () -> Unit) {
    ListItem(
        selected = false,
        onClick = onClick,
        headlineContent = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
    )
}

@Composable
private fun ChannelCard(
    channel: Channel,
    favorite: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Card(onClick = onClick, onLongClick = onLongClick, modifier = modifier.fillMaxWidth()) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color(0xFF1C2638)),
            contentAlignment = Alignment.Center,
        ) {
            if (channel.icon != null) {
                AsyncImage(
                    model = channel.icon,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(14.dp),
                )
            } else {
                Text(
                    channel.name.take(2).uppercase(),
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.Gray,
                )
            }
            if (favorite) {
                Text(
                    "★",
                    color = Color(0xFFFFC94D),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                )
            }
        }
        Text(
            channel.name,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
        )
    }
}
