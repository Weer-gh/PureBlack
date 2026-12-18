package studio.pureblack.ui

import studio.pureblack.localized

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import studio.pureblack.*
import studio.pureblack.library.*
import studio.pureblack.playback.collection
import androidx.activity.compose.BackHandler
import androidx.compose.ui.draw.clip

@Composable private fun NameDialog(title: String, initial: String, dismiss: () -> Unit, save: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = dismiss, containerColor = Panel, title = { Text(title) }, text = {
        OutlinedTextField(name, { name = it }, label = { Text(localized("Title", "Название")) }, singleLine = true)
    }, confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { save(name.trim()); dismiss() }) { Text(localized("Save", "Сохранить")) } },
        dismissButton = { TextButton(onClick = dismiss) { Text(localized("Cancel", "Отмена")) } })
}
@Composable private fun MixCard(name: String, count: Int, cover: Track?, active: Boolean, running: Boolean,
                                click: () -> Unit, menu: List<Pair<String, () -> Unit>> = emptyList()) {
    Row(Modifier.fillMaxWidth().clip(Shape).background(Panel).clickable(onClick = click)
        .heightIn(min = 70.dp).padding(start = 12.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).background(Line, Shape), contentAlignment = Alignment.Center) {
            if (cover?.art != null) Cover(cover, Modifier.fillMaxSize(), 10)
            else Icon(Icons.Rounded.QueueMusic, null, tint = Soft)
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            MediaTitle(name, size = 16)
            Label(localized("Tracks · $count", "Треков · $count"), size = 12)
        }
        if (active) PlayingBars(running, Modifier.size(20.dp))
        if (menu.isNotEmpty()) Actions(menu)
    }
}

private fun favoriteTracks(tracks: Collection<Track>, stars: Set<String>) =
    tracks.filter { it.uri in stars || "album/${it.albumId}" in stars }
        .sortedWith(compareBy<Track> { it.album }.then(discOrder))

@Composable fun Mixes(m: StudioModel, open: (String) -> Unit) {
    val mixes by m.mixes.collectAsStateWithLifecycle()
    val entries by m.entries.collectAsStateWithLifecycle()
    val catalog by m.tracks.collectAsStateWithLifecycle()
    val stars by m.stars.collectAsStateWithLifecycle()
    val favorites = remember(catalog, stars) { favoriteTracks(catalog, stars) }
    val byUri = remember(catalog) { catalog.associateBy(Track::uri) }
    val grouped = remember(entries) { entries.groupBy(MixEntry::mixId) }
    val playing by m.playing.collectAsStateWithLifecycle()
    var create by rememberSaveable { mutableStateOf(false) }
    var rename by remember { mutableStateOf<Mix?>(null) }
    var delete by remember { mutableStateOf<Mix?>(null) }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { Heading(localized("Playlists", "Плейлисты"), Modifier.weight(1f)); Glyph(Icons.Rounded.Add, localized("Create playlist", "Создать плейлист")) { create = true } }
        LazyColumn(contentPadding = PaddingValues(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item(key = "favorites") {
                MixCard(localized("Favorites", "Избранное"), favorites.size, favorites.firstOrNull { it.art != null },
                    playing.current?.collection == "mix/favorites", playing.running, { open("favorites") })
            }
            items(mixes, key = Mix::id) { mix ->
                val rows = grouped[mix.id].orEmpty()
                MixCard(mix.name, rows.size, rows.firstOrNull()?.let { byUri[it.uri] },
                    playing.current?.collection == "mix/${mix.id}", playing.running, { open(mix.id) },
                    listOf(localized("Rename", "Переименовать") to { rename = mix }, localized("Delete playlist", "Удалить плейлист") to { delete = mix }))
            }
        }
    }
    if (create) NameDialog(localized("New playlist", "Новый плейлист"), "", { create = false }) { m.mix(Mix(name = it)) }
    rename?.let { mix -> NameDialog(localized("Rename", "Переименовать"), mix.name, { rename = null }) { m.mix(mix.copy(name = it)) } }
    delete?.let { mix -> AlertDialog(onDismissRequest = { delete = null }, containerColor = Panel, title = { Text(localized("Delete “${mix.name}”?", "Удалить «${mix.name}»?")) },
        text = { Text(localized("Audio files will stay in your library.", "Аудиофайлы сохранятся в библиотеке.")) }, confirmButton = { TextButton(onClick = { m.delete(mix); delete = null }) { Text(localized("Delete", "Удалить")) } },
        dismissButton = { TextButton(onClick = { delete = null }) { Text(localized("Cancel", "Отмена")) } }) }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun AddToMix(m: StudioModel, tracks: List<Track>, dismiss: () -> Unit) {
    val mixes by m.mixes.collectAsStateWithLifecycle()
    val entries by m.entries.collectAsStateWithLifecycle()
    val catalog by m.tracks.collectAsStateWithLifecycle()
    val byUri = remember(catalog) { catalog.associateBy(Track::uri) }
    val grouped = remember(entries) { entries.groupBy(MixEntry::mixId) }
    val playing by m.playing.collectAsStateWithLifecycle()
    var create by rememberSaveable { mutableStateOf(false) }
    if (create) NameDialog(localized("New playlist", "Новый плейлист"), "", dismiss) {
        val mix = Mix(name = it)
        m.createWithTracks(mix, tracks)
    } else ModalBottomSheet(onDismissRequest = dismiss, containerColor = Ink) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Heading(localized("Add to playlist", "В плейлист"))
            Spacer(Modifier.height(12.dp))
            WideButton(localized("Create playlist", "Создать плейлист"), Icons.Rounded.Add, Modifier.fillMaxWidth()) { create = true }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
                items(mixes, key = Mix::id) { mix ->
                    val rows = grouped[mix.id].orEmpty()
                    MixCard(mix.name, rows.size, rows.firstOrNull()?.let { byUri[it.uri] },
                        playing.current?.collection == "mix/${mix.id}", playing.running,
                        { m.append(mix, tracks); dismiss() })
                }
            }
        }
    }
}
@Composable fun Playlist(m: StudioModel, id: String, tracks: Map<String, Track>, stars: Set<String>, back: () -> Unit, actions: TrackActions) {
    val entries by m.entries.collectAsStateWithLifecycle()
    val mixes by m.mixes.collectAsStateWithLifecycle()
    val collection = "mix/$id"
    val fav = id == "favorites"
    val rows = entries.filter { it.mixId == id && it.uri in tracks }
    val list = if (fav) remember(tracks, stars) { favoriteTracks(tracks.values, stars) } else rows.map { tracks.getValue(it.uri) }
    var picking by rememberSaveable(id) { mutableStateOf(false) }
    if (picking && !fav) {
        BackHandler { picking = false }
        val added = remember(rows) { rows.mapTo(hashSetOf(), MixEntry::uri) }
        val choices = remember(tracks) { tracks.values.sortedBy { it.title.lowercase() } }
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Glyph(Icons.Rounded.ArrowBack, localized("Back", "Назад")) { picking = false }
                Heading(localized("Add tracks", "Добавить треки"))
            }
            LazyColumn { items(choices, key = Track::uri) { t ->
                val included = t.uri in added
                Row(Modifier.fillMaxWidth().heightIn(min = 58.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(t, Modifier.size(40.dp), 7)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        MediaTitle(t.title)
                        Label(artistDisplay(t.artist), size = 12)
                    }
                    Glyph(if (included) Icons.Rounded.Check else Icons.Rounded.Add,
                        if (included) localized("Already added", "Уже добавлен") else localized("Add ${t.title}", "Добавить ${t.title}"), enabled = !included) { m.addTrack(id, t.uri) }
                }
                HorizontalDivider(color = Line, thickness = .5.dp)
            } }
        }
        return
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { Glyph(Icons.Rounded.ArrowBack, localized("Back", "Назад"), click = back)
            CollectionHeading(if (fav) localized("Favorites", "Избранное") else mixes.find { it.id == id }?.name.orEmpty(),
                list.size, Modifier.weight(1f)) }
        if (list.isEmpty()) {
            if (!fav) WideButton(localized("Add tracks", "Добавить треки"), Icons.Rounded.Add, Modifier.fillMaxWidth()) { picking = true }
            Label(localized("No tracks yet", "Здесь пока нет треков"), Modifier.padding(top = 24.dp))
        } else {
            Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                CollectionPlayButton(m, list, collection, Modifier.weight(1f))
                if (fav) GlyphTile(Icons.Rounded.Shuffle, localized("Shuffle favorites", "Перемешать избранное"), Modifier.padding(start = 8.dp)) {
                    m.play(list, random = true, collection = collection)
                } else Glyph(Icons.Rounded.Add, localized("Add tracks", "Добавить треки")) { picking = true }
                Actions(actions(list))
            }
            LazyColumn { itemsIndexed(list, key = { i, t -> if (fav) t.uri else rows[i].id }) { i, t ->
                val menu = buildList {
                    addAll(actions(listOf(t)))
                    if (!fav) {
                        val row = rows[i]
                        if (i > 0) add(localized("Move up", "Выше") to { m.move(row, -1); Unit })
                        if (i < list.lastIndex) add(localized("Move down", "Ниже") to { m.move(row, 1); Unit })
                        add(localized("Remove from playlist", "Убрать из плейлиста") to { m.remove(row); Unit })
                    } else {
                        if (t.uri in stars) add(localized("Remove track from favorites", "Убрать трек из избранного") to { m.favorite(t.uri); Unit })
                        if ("album/${t.albumId}" in stars) add(localized("Remove album from favorites", "Убрать альбом из избранного") to { m.favorite("album/${t.albumId}"); Unit })
                    }
                }
                Column(Modifier.animateItem()) {
                    TrackRow(t, null, (i + 1).toString(), menu, showArtist = true, linkArtist = true) { m.play(list, i, collection = collection) }
                }
            } }
        }
    }
}
@Composable fun SettingsScreen(m: StudioModel, access: Boolean, grant: () -> Unit, open: (() -> Unit)?) {
    val output by m.studio.output.collectAsStateWithLifecycle()
    val scan by m.studio.library.state.collectAsStateWithLifecycle()
    LaunchedEffect(scan.message) { scan.message?.let { m.notice.value = it } }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val viewport = maxHeight
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = viewport).padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Heading(localized("Settings", "Настройки"))
                LanguageMenu()
                Text(localized("Library", "Библиотека"), Modifier.padding(top = 16.dp))
                Label(if (access) localized("Audio access granted", "Доступ к аудио разрешён") else localized("Library access denied", "Доступ к медиатеке закрыт"), lines = 2)
                if (!access) WideButton(localized("Allow access", "Разрешить доступ"), Icons.Rounded.LibraryMusic, click = grant)
                if (open != null) WideButton(localized("Open audio", "Открыть аудио"), Icons.Rounded.FolderOpen, click = open)
                WideButton(if (scan.busy) localized("Scanning…", "Индексация…") else localized("Refresh library", "Обновить библиотеку"), Icons.Rounded.Refresh,
                    sizingLabel = localized("Refresh library", "Обновить библиотеку")) {
                    if (!scan.busy) m.studio.library.refresh()
                }
                Label(if (scan.skipped > 0) localized("Skipped files: ${scan.skipped}", "Пропущено файлов: ${scan.skipped}") else "\u00a0")
                HorizontalDivider(color = Line)
                Text(localized("Audio output", "Аудиовывод"))
                Label(localized("Automatic · ${displayLabel(output.route)}", "Автоматически · ${displayLabel(output.route)}"), lines = 2)
            }
            Column(Modifier.fillMaxWidth().padding(top = 32.dp, bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("SONIQ by weer", color = Soft, fontSize = 13.sp, letterSpacing = .6.sp)
                Label(localized("Version ${BuildConfig.VERSION_NAME}", "Версия ${BuildConfig.VERSION_NAME}"), color = Muted, size = 11)
            }
        }
    }
}


@Composable
private fun LanguageMenu() {
    val context = androidx.compose.ui.platform.LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(localized("Language", "Язык"), Modifier.weight(1f), color = Paper)
        BoxWithConstraints(Modifier.fillMaxWidth(0.48f)) {
            val buttonWidth = maxWidth
            Surface(onClick = { expanded = true }, color = Panel, shape = Shape) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(localized("English", "Русский"), Modifier.weight(1f), color = Paper, fontSize = 15.sp)
                    Icon(if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                        null, tint = Soft)
                }
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                modifier = Modifier.width(buttonWidth),
                offset = DpOffset(0.dp, 4.dp),
                shape = Shape,
                containerColor = Panel
            ) {
                listOf(false to "English", true to "Русский").forEach { (russian, name) ->
                    DropdownMenuItem(
                        text = { Text(name, color = Paper, fontSize = 15.sp) },
                        trailingIcon = {
                            if (Language.russian == russian) Icon(Icons.Rounded.Check, null, tint = Paper)
                        },
                        onClick = {
                            expanded = false
                            Language.select(context, russian)
                        }
                    )
                }
            }
        }
    }
}
