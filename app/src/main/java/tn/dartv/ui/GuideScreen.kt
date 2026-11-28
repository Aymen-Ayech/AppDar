package tn.dartv.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ListItem
import androidx.tv.material3.ListItemDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import tn.dartv.AppViewModel
import tn.dartv.GROUPS_ALL
import tn.dartv.GROUPS_VISIBLE
import tn.dartv.data.Channel
import tn.dartv.data.EpgEntry
import tn.dartv.data.GroupRules
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val HALF_HOUR = 30 * 60_000L
private val DpPerMinute = 5.dp
private val ChannelCol = 250.dp
private val RowHeight = 58.dp

/** Onglet « Guide TV » : filtres (listes déroulantes + recherche) et grille des programmes. */
@Composable
fun GuidePane(vm: AppViewModel) {
    var channels by remember { mutableStateOf<List<Channel>?>(null) }

    // Recalcule la liste quand un filtre change (la recherche attend une petite pause de frappe).
    LaunchedEffect(vm.guideCountry, vm.guideTheme, vm.guideGroup, vm.guideQuery, vm.categories, vm.hidden) {
        delay(250)
        channels = vm.guideChannels()
    }

    val floorNow = remember { System.currentTimeMillis() / HALF_HOUR * HALF_HOUR }
    var windowStart by remember { mutableLongStateOf(floorNow) }
    var focused by remember { mutableStateOf<Channel?>(null) }

    Column(Modifier.fillMaxSize().padding(top = 10.dp)) {
        FilterBar(vm, count = channels?.size)
        ProgramInfo(vm, focused, cursorTime = maxOf(System.currentTimeMillis(), windowStart))

        val list = channels
        when {
            list == null -> Text("Chargement…", color = Color.Gray, modifier = Modifier.padding(start = 56.dp, top = 20.dp))
            list.isEmpty() -> Text(
                "Aucune chaîne ne correspond. Changez les filtres ou la recherche.",
                color = Color.Gray,
                modifier = Modifier.padding(start = 56.dp, top = 20.dp),
            )
            else -> BoxWithConstraints(Modifier.fillMaxSize().padding(start = 40.dp, end = 24.dp)) {
                val gridWidth = maxWidth - ChannelCol
                val minutes = (gridWidth / DpPerMinute).toInt()
                Column {
                    TimeHeader(windowStart, minutes)
                    val listState = rememberLazyListState()
                    LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 40.dp)) {
                        itemsIndexed(list, key = { _, c -> c.id }) { i, ch ->
                            GuideRow(
                                vm = vm,
                                channel = ch,
                                windowStart = windowStart,
                                minutes = minutes,
                                onFocus = { focused = ch },
                                onPlay = { vm.play(list, i, "guide") },
                                onShift = { delta ->
                                    windowStart = (windowStart + delta * HALF_HOUR)
                                        .coerceIn(floorNow, floorNow + 24 * HALF_HOUR)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Filtres

@Composable
private fun FilterBar(vm: AppViewModel, count: Int?) {
    val focusManager = LocalFocusManager.current
    Row(
        Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Dropdown(
            label = "Pays",
            options = listOf(null to "Tous", 0 to "France", 1 to "Tunisie / arabe", -1 to "Autres"),
            selected = vm.guideCountry,
            onSelect = { vm.guideCountry = it; vm.guideGroup = GROUPS_VISIBLE },
        )
        Dropdown(
            label = "Thème",
            options = listOf(null to "Tous", 0 to "Info", 1 to "Sport", 2 to "Films", -1 to "Autres"),
            selected = vm.guideTheme,
            onSelect = { vm.guideTheme = it; vm.guideGroup = GROUPS_VISIBLE },
        )
        val groupOptions = remember(vm.guideCountry, vm.guideTheme, vm.categories, vm.hidden) {
            val all = vm.guideCategories(visibleOnly = false)
            listOf(GROUPS_VISIBLE to "Groupes affichés", GROUPS_ALL to "Tous (${all.size})") +
                all.map { it.id to (GroupRules.prettyName(it.name).takeIf { p -> p != it.name }?.let { p -> "$p  (${it.name})" } ?: it.name) }
        }
        Dropdown(
            label = "Groupe",
            options = groupOptions,
            selected = vm.guideGroup,
            onSelect = { vm.guideGroup = it },
            maxValueWidth = 220.dp,
        )
        OutlinedTextField(
            value = vm.guideQuery,
            onValueChange = { vm.guideQuery = it },
            placeholder = { androidx.compose.material3.Text("🔍  Rechercher une chaîne") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedBorderColor = Color.White,
                unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                cursorColor = Accent,
                focusedPlaceholderColor = Color.Gray,
                unfocusedPlaceholderColor = Color.Gray,
            ),
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier.width(300.dp).height(54.dp).onFocusChanged {
                if (it.isFocused) vm.textTarget = tn.dartv.TextTarget("Recherche du Guide TV", false, { vm.guideQuery }, { q -> vm.guideQuery = q })
                else if (vm.textTarget?.label == "Recherche du Guide TV") vm.textTarget = null
            },
            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 15.sp),
        )
        Spacer(Modifier.weight(1f))
        if (count != null) Text("$count chaînes", fontSize = 14.sp, color = Color.Gray)
    }
}

/** Bouton qui ouvre une liste de choix (liste déroulante adaptée à la télécommande). */
@Composable
private fun <T> Dropdown(
    label: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    maxValueWidth: Dp = 160.dp,
) {
    var open by remember { mutableStateOf(false) }
    val current = options.firstOrNull { it.first == selected }?.second ?: options.first().second
    Button(onClick = { open = true }) {
        Text("$label : ", fontSize = 15.sp, color = Color.Gray)
        Text(
            current,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(end = 6.dp).then(Modifier.width(IntrinsicMax(current, maxValueWidth))),
        )
        Text("▾", fontSize = 15.sp)
    }
    if (open) {
        Dialog(onDismissRequest = { open = false }) {
            val selIndex = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)
            val focus = remember { FocusRequester() }
            val state = rememberLazyListState(initialFirstVisibleItemIndex = (selIndex - 3).coerceAtLeast(0))
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            Column(
                Modifier
                    .width(520.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color(0xFF1B2030))
                    .padding(18.dp),
            ) {
                Text(label, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Spacer(Modifier.height(10.dp))
                androidx.compose.foundation.lazy.LazyColumn(
                    state = state,
                    modifier = Modifier.height(380.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    itemsIndexed(options) { i, (value, text) ->
                        ListItem(
                            selected = value == selected,
                            onClick = { onSelect(value); open = false },
                            modifier = if (i == selIndex) Modifier.focusRequester(focus) else Modifier,
                            colors = ListItemDefaults.colors(selectedContainerColor = Accent.copy(alpha = 0.35f)),
                            headlineContent = { Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            trailingContent = { if (value == selected) Text("✓", color = Color.White) },
                        )
                    }
                }
            }
        }
    }
}

/** Largeur du texte de valeur : courte pour les petits libellés, plafonnée sinon. */
private fun IntrinsicMax(text: String, max: Dp): Dp = (text.length * 9).dp.coerceIn(30.dp, max)

// ---------------------------------------------------------------- Détails du programme

@Composable
private fun ProgramInfo(vm: AppViewModel, channel: Channel?, cursorTime: Long) {
    val hm = remember { SimpleDateFormat("HH:mm", Locale.FRANCE) }
    val epg = channel?.let { vm.epgCache[it.id] }
    val prog = epg?.firstOrNull { cursorTime in it.start until it.end }
    Row(
        Modifier.fillMaxWidth().height(78.dp).padding(horizontal = 56.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                channel?.name ?: "Choisissez une chaîne avec ↑ ↓ · ← → pour avancer dans le temps · OK pour regarder",
                fontSize = 14.sp,
                color = Accent,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            when {
                channel == null -> Unit
                epg == null -> Text("Chargement du guide…", fontSize = 18.sp, color = Color.Gray)
                prog == null -> Text("Pas de programme pour ce créneau", fontSize = 18.sp, color = Color.Gray)
                else -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            prog.title,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(14.dp))
                        Text("${hm.format(Date(prog.start))} – ${hm.format(Date(prog.end))}", fontSize = 15.sp, color = Color.Gray)
                    }
                    if (prog.description.isNotBlank()) {
                        Text(prog.description, fontSize = 14.sp, color = Color(0xFFB8C0CC), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Grille

@Composable
private fun TimeHeader(windowStart: Long, minutes: Int) {
    val hm = remember { SimpleDateFormat("HH:mm", Locale.FRANCE) }
    Row(Modifier.fillMaxWidth().height(30.dp)) {
        Box(Modifier.width(ChannelCol)) {
            Text("◀ ▶ changer l'heure", fontSize = 12.sp, color = Color.Gray, modifier = Modifier.padding(start = 16.dp, top = 6.dp))
        }
        Box(Modifier.fillMaxSize()) {
            var t = windowStart
            while ((t - windowStart) / 60_000 < minutes) {
                Text(
                    hm.format(Date(t)),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFFCFD5DE),
                    modifier = Modifier.offset(x = DpPerMinute * ((t - windowStart) / 60_000f) + 6.dp, y = 6.dp),
                )
                t += HALF_HOUR
            }
            NowLine(windowStart, minutes, Modifier.fillMaxHeight())
        }
    }
}

@Composable
private fun NowLine(windowStart: Long, minutes: Int, modifier: Modifier) {
    val now = System.currentTimeMillis()
    val offsetMin = (now - windowStart) / 60_000f
    if (offsetMin in 0f..minutes.toFloat()) {
        Box(modifier.offset(x = DpPerMinute * offsetMin).width(2.dp).background(Accent))
    }
}

@Composable
private fun GuideRow(
    vm: AppViewModel,
    channel: Channel,
    windowStart: Long,
    minutes: Int,
    onFocus: () -> Unit,
    onPlay: () -> Unit,
    onShift: (Int) -> Unit,
) {
    // Charge le guide de la chaîne quand sa ligne reste à l'écran un instant.
    LaunchedEffect(channel.id) {
        delay(300)
        vm.requestEpg(channel.id)
    }
    var isFocused by remember { mutableStateOf(false) }
    val windowEnd = windowStart + minutes * 60_000L
    val cursor = maxOf(System.currentTimeMillis(), windowStart)
    val shape = RoundedCornerShape(10.dp)

    Surface(
        onClick = onPlay,
        modifier = Modifier
            .fillMaxWidth()
            .height(RowHeight)
            .padding(vertical = 3.dp)
            .onFocusChanged {
                isFocused = it.isFocused
                if (it.isFocused) onFocus()
            }
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.DirectionLeft -> { onShift(-1); windowStart > System.currentTimeMillis() / HALF_HOUR * HALF_HOUR }
                    Key.DirectionRight -> { onShift(1); true }
                    else -> false
                }
            },
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            focusedContainerColor = Color.White.copy(alpha = 0.10f),
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(2.dp, Color.White), shape = shape),
        ),
    ) {
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            // Colonne chaîne
            Row(Modifier.width(ChannelCol).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(width = 64.dp, height = 36.dp).clip(RoundedCornerShape(6.dp)).background(Color.White.copy(alpha = 0.06f)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (channel.icon != null) {
                        AsyncImage(channel.icon, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(4.dp))
                    }
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    channel.name,
                    fontSize = 14.sp,
                    fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isFocused) Color.White else Color(0xFFCFD5DE),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // Programmes
            Box(Modifier.fillMaxSize().padding(vertical = 4.dp)) {
                val epg = vm.epgCache[channel.id]
                if (epg.isNullOrEmpty()) {
                    Box(
                        Modifier.fillMaxSize().padding(end = 4.dp).clip(RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = 0.04f)),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            if (epg == null) "…" else "Pas de guide",
                            fontSize = 13.sp,
                            color = Color.Gray,
                            modifier = Modifier.padding(start = 12.dp),
                        )
                    }
                } else {
                    epg.filter { it.end > windowStart && it.start < windowEnd }.forEach { p ->
                        val from = maxOf(p.start, windowStart)
                        val to = minOf(p.end, windowEnd)
                        val x = DpPerMinute * ((from - windowStart) / 60_000f)
                        val w = (DpPerMinute * ((to - from) / 60_000f) - 4.dp).coerceAtLeast(2.dp)
                        val active = isFocused && cursor in p.start until p.end
                        Box(
                            Modifier
                                .offset(x = x)
                                .width(w)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    when {
                                        active -> Accent.copy(alpha = 0.75f)
                                        System.currentTimeMillis() in p.start until p.end -> Color.White.copy(alpha = 0.13f)
                                        else -> Color.White.copy(alpha = 0.06f)
                                    },
                                ),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Text(
                                p.title,
                                fontSize = 13.sp,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 10.dp),
                            )
                        }
                    }
                }
                NowLine(windowStart, minutes, Modifier.fillMaxHeight())
            }
        }
    }
}
