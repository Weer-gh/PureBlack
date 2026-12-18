package studio.pureblack.ui

import studio.pureblack.displayLabel
import studio.pureblack.localized

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import studio.pureblack.*
import studio.pureblack.library.*

typealias TrackActions = (List<Track>) -> List<Pair<String, () -> Unit>>
private val categories = listOf("Альбомы", "Исполнители", "Треки", "Жанры")
private data class LibraryMatches(
    val tracks: List<Track> = emptyList(),
    val albums: List<List<Track>> = emptyList(),
    val artists: List<LibraryArtist> = emptyList(),
    val genres: Map<String, List<Track>> = emptyMap()
)

@Composable fun LibraryScreen(m: StudioModel, all: List<Track>, access: Boolean, grant: () -> Unit, open: (() -> Unit)?,
                             album: (String) -> Unit, actions: TrackActions,
                             artistIndex: ArtistIndex = remember(all) { ArtistIndex(all) }, artist: (String) -> Unit = {}) {
    val sort by m.sort.collectAsStateWithLifecycle()
    val savedCategory by m.category.collectAsStateWithLifecycle()
    val initial = savedCategory ?: return
    val pager = rememberPagerState(initialPage = categories.indexOf(initial).coerceAtLeast(0)) { categories.size }
    val category = categories[pager.currentPage]
    val scope = rememberCoroutineScope()
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { m.preference("category", categories[it]) }
    }
    val scan by m.studio.library.state.collectAsStateWithLifecycle()
    LaunchedEffect(scan.message) { scan.message?.let { m.notice.value = it } }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var selectedGroup by rememberSaveable { mutableStateOf<String?>(null) }
    var groupTab by rememberSaveable { mutableStateOf("") }
    val group = selectedGroup.takeIf { groupTab == category }
    val catalog by produceState(LibraryMatches(), all, sort, artistIndex) {
        value = withContext(Dispatchers.Default) {
            val tracks = when (sort) {
                "Дата добавления" -> all.sortedByDescending(Track::added)
                "Исполнитель" -> all.sortedWith(compareBy({ it.artist.lowercase() }, { it.title.lowercase() }))
                else -> all.sortedBy { it.title.lowercase() }
            }
            val grouped = all.groupBy(Track::albumId).values.map { it.sortedWith(discOrder) }
            val albums = when (sort) {
                "Дата добавления" -> grouped.sortedByDescending { list -> list.maxOf(Track::added) }
                "Исполнитель" -> grouped.sortedWith(compareBy({ it.first().albumArtist.lowercase() }, { it.first().album.lowercase() }))
                else -> grouped.sortedBy { it.first().album.lowercase() }
            }
            val artists = artistIndex.artists.values.sortedWith(compareByDescending<LibraryArtist> { it.primary }
                .thenByDescending { it.tracks.size }.thenBy { it.key })
            LibraryMatches(tracks, albums, artists, groupGenres(tracks))
        }
    }
    val matches by produceState(catalog, catalog, query) {
        val term = query.trim()
        value = if (term.isEmpty()) catalog else withContext(Dispatchers.Default) {
            val aliases = genresFor(term)
            LibraryMatches(
                catalog.tracks.filter { it.title.contains(term, true) || it.artist.contains(term, true) },
                catalog.albums.filter { album -> album.any { it.album.contains(term, true) ||
                    it.albumArtist.contains(term, true) || it.artist.contains(term, true) } },
                catalog.artists.filter { artist -> artist.name.contains(term, true) || artist.tracks.any { it.title.contains(term, true) } },
                catalog.genres.filterKeys { name -> name.contains(term, true) || aliases.any { it.equals(name, true) } }
            )
        }
    }
    BackHandler(group != null || searching) { if (group != null) selectedGroup = null else { searching = false; query = "" } }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (group != null) Glyph(Icons.Rounded.ArrowBack, localized("Back", "Назад")) { selectedGroup = null }
            if (group != null) Heading(displayLabel(group), Modifier.weight(1f)) else {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text(localized("Library", "Библиотека"), Modifier.weight(1f, fill = false).alignByBaseline(), fontSize = 26.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Label(all.size.toString(), Modifier.alignByBaseline().padding(start = 8.dp).testTag("library-count"), color = Soft, size = 16)
                }
            }
            Glyph(if (searching) Icons.Rounded.Close else Icons.Rounded.Search, if (searching) localized("Close search", "Закрыть поиск") else localized("Search", "Поиск")) {
                searching = !searching; if (!searching) query = ""
            }
            Actions(listOfNotNull(open?.let { localized("Open audio", "Открыть аудио") to it }, localized("Refresh library", "Обновить библиотеку") to { m.studio.library.refresh(); Unit }) +
                listOf("Название", "Исполнитель", "Дата добавления").map { value ->
                    (if (sort == value) "✓ ${displayLabel(value)}" else displayLabel(value)) to { m.preference("sort", value); Unit }
                })
        }
        if (searching) OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(vertical = 6.dp), singleLine = true,
            placeholder = { Text(when (category) {
                "Альбомы" -> localized("Album or artist", "Альбом или исполнитель")
                "Исполнители" -> localized("Artist or track", "Исполнитель или его трек")
                "Жанры" -> localized("Genre name", "Название жанра")
                else -> localized("Track or artist", "Трек или исполнитель")
            }) }, shape = Shape)
        val chipList = rememberLazyListState()
        LaunchedEffect(pager.settledPage) {
            val page = pager.settledPage
            val layout = chipList.layoutInfo
            val chip = layout.visibleItemsInfo.find { it.index == page }
            if (chip == null || chip.offset < layout.viewportStartOffset || chip.offset + chip.size > layout.viewportEndOffset)
                chipList.animateScrollToItem(page)
        }
        Box(Modifier.fillMaxWidth()) {
            LazyRow(Modifier.fillMaxWidth().testTag("library-tabs").padding(vertical = 8.dp),
                state = chipList, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                itemsIndexed(categories) { page, name ->
                    Chip(displayLabel(name), pager, page) {
                        selectedGroup = null
                        scope.launch { pager.animateScrollToPage(page, animationSpec = pageMotion) }
                    }
                }
            }
            if (scan.busy) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.BottomCenter)
                .testTag("library-scan-progress"))
        }
        if (!access && all.isNotEmpty()) TextButton(onClick = grant) { Text(localized("Allow library access", "Разрешить доступ к библиотеке")) }
        HorizontalPager(pager, Modifier.fillMaxSize().testTag("library-pages"), verticalAlignment = Alignment.Top) { page ->
            val category = categories[page]
            val group = selectedGroup.takeIf { groupTab == category }
            val groups = matches.genres
            val trackList = if (group == null) matches.tracks else groups[group].orEmpty()
            if (all.isEmpty()) {
                Column(Modifier.fillMaxSize().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Disc(Modifier.size(124.dp))
                    Spacer(Modifier.height(18.dp))
                    Heading(if (scan.busy) localized("Scanning library", "Читаем библиотеку") else if (!access) localized("Your music", "Ваша музыка") else localized("No albums yet", "Пока нет альбомов"))
                    Spacer(Modifier.height(8.dp))
                    Text(if (!access && open == null) localized("Allow audio access to see albums on this device.", "Разрешите доступ к аудио, чтобы увидеть альбомы на устройстве.")
                        else if (!access) localized("Allow audio access or open a file using the system file picker.", "Разрешите доступ к аудио или откройте аудиофайл через системный проводник.")
                        else localized("Add FLAC or MP3 files to the Music folder and refresh your library.", "Добавьте FLAC или MP3 в папку Music и обновите библиотеку."), color = Soft, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    Spacer(Modifier.height(18.dp))
                    if (!access) WideButton(localized("Allow access", "Разрешить доступ"), Icons.Rounded.LibraryMusic, click = grant)
                    if (open != null) TextButton(onClick = open) { Text(localized("Open audio", "Открыть аудио")) }
                }
            } else if (when (category) {
                "Альбомы" -> matches.albums.isEmpty()
                "Исполнители" -> matches.artists.isEmpty()
                "Жанры" -> if (group == null) groups.isEmpty() else trackList.isEmpty()
                else -> trackList.isEmpty()
            }) {
                Label(localized("No results", "Ничего не найдено"), Modifier.padding(top = 32.dp))
            } else if (category == "Альбомы") {
                AlbumGrid(matches.albums, album, actions)
            } else if (category == "Треки" || group != null) {
                LazyColumn { itemsIndexed(trackList, key = { _, t -> t.uri }) { i, t ->
                    TrackRow(t, null, if (category == "Треки") null else (i + 1).toString(),
                        actions(listOf(t)) + (localized("Favorites", "Избранное") to { m.favorite(t.uri); Unit }), showArtist = true) { m.play(trackList, i) }
                } }
            } else if (category == "Жанры") {
                LazyVerticalGrid(GridCells.Adaptive(142.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                    items(matches.genres.keys.toList(), key = { it }) { name ->
                        val count = matches.genres.getValue(name).size
                        val unit = if (!studio.pureblack.Language.russian) {
                            if (count == 1) "track" else "tracks"
                        } else when {
                            count % 100 in 11..14 -> "треков"
                            count % 10 == 1 -> "трек"
                            count % 10 in 2..4 -> "трека"
                            else -> "треков"
                        }
                        Surface(onClick = { groupTab = category; selectedGroup = name }, shape = Shape, color = Panel) {
                            Column(Modifier.heightIn(min = 82.dp).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(displayLabel(name), color = Paper, fontSize = 16.sp, lineHeight = 20.sp)
                                Label("$count $unit", size = 12)
                            }
                        }
                    }
                }
            } else {
                LazyColumn {
                    items(matches.artists, key = LibraryArtist::key) { entry ->
                        Row(Modifier.fillMaxWidth().clickable { artist(entry.key) }.heightIn(min = 60.dp)
                            .padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Cover(entry.tracks.firstOrNull { it.art != null } ?: entry.tracks.first(), Modifier.size(42.dp), 21)
                            MediaTitle(displayLabel(entry.name), Modifier.weight(1f).padding(horizontal = 12.dp), size = 16)
                            Label(entry.tracks.size.toString(), color = Soft)
                            Icon(Icons.Rounded.ChevronRight, null, Modifier.size(20.dp), tint = Muted)
                        }
                        HorizontalDivider(color = Line, thickness = .5.dp)
                    }
                }
            }
        }
    }
}

@Composable private fun AlbumGrid(albums: List<List<Track>>, album: (String) -> Unit, actions: TrackActions) {
    LazyVerticalGrid(GridCells.Fixed(2), modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(15.dp), contentPadding = PaddingValues(top = 10.dp, bottom = 16.dp)) {
        items(albums, key = { it.first().albumId }) { list ->
            val first = list.firstOrNull { albumId(it.album, it.albumArtist) == it.albumId } ?: list.first()
            Column {
                Box(Modifier.fillMaxWidth().clickable(onClickLabel = localized("Open album", "Открыть альбом")) { album(first.albumId) }) {
                    Cover(list.firstOrNull { it.art != null } ?: first, Modifier.fillMaxWidth().aspectRatio(1f))
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f).clickable { album(first.albumId) }.heightIn(min = 48.dp).padding(start = 3.dp, top = 7.dp)) {
                        MediaTitle(displayLabel(first.album))
                        Label(displayLabel(first.albumArtist), Modifier.padding(top = 2.dp), size = 12)
                    }
                    Actions(listOf(localized("Open album", "Открыть альбом") to { album(first.albumId) }) + actions(list))
                }
            }
        }
    }
}

private fun Modifier.revealHeight(fullHeight: Dp, fraction: () -> Float): Modifier = layout { measurable, constraints ->
    val height = (fullHeight.toPx() * fraction()).roundToInt().coerceIn(constraints.minHeight, constraints.maxHeight)
    val child = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
    layout(child.width, height) { child.placeRelative(0, 0) }
}

@Composable fun ArtistScreen(m: StudioModel, artist: LibraryArtist?, all: List<Track>, back: () -> Unit,
                             album: (String) -> Unit, actions: TrackActions) {
    val pager = rememberPagerState { 2 }
    val scope = rememberCoroutineScope()
    if (artist == null) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            Glyph(Icons.Rounded.ArrowBack, localized("Back", "Назад"), click = back)
            Label(localized("Artist unavailable", "Исполнитель недоступен"))
        }
        return
    }

    val portraitSpace = 148.dp
    val expandedActionsHeight = 60.dp
    val distance = with(LocalDensity.current) { (portraitSpace + expandedActionsHeight).toPx() }
    var collapsed by rememberSaveable(artist.key) { mutableFloatStateOf(0f) }
    val scroll = remember(artist.key, distance) {
        object : NestedScrollConnection {
            private var settling = false

            private fun drag(y: Float): Offset {
                val before = collapsed
                if (!settling) collapsed = (before - y / distance).coerceIn(0f, 1f)
                return Offset(0f, (before - collapsed) * distance)
            }

            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
                if (source == NestedScrollSource.UserInput && available.y < 0f) drag(available.y) else Offset.Zero

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
                if (source == NestedScrollSource.UserInput && available.y > 0f) drag(available.y) else Offset.Zero

            private suspend fun settle(velocity: Velocity): Velocity {
                if (collapsed <= 0f || collapsed >= 1f) return Velocity.Zero
                val target = when {
                    velocity.y < -distance -> 1f
                    velocity.y > distance -> 0f
                    collapsed >= .5f -> 1f
                    else -> 0f
                }
                settling = true
                try {
                    animate(collapsed, target, animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)) { value, _ ->
                        collapsed = value.coerceIn(0f, 1f)
                    }
                } finally {
                    settling = false
                }
                return Velocity(0f, velocity.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity =
                if (available.y <= 0f) settle(available) else Velocity.Zero

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity = settle(available)
        }
    }
    val tracks = remember(artist) { artist.tracks.sortedBy { it.title.lowercase() } }
    val collection = "artist/${artist.key}"
    val portrait = remember(artist) {
        artist.tracks.firstOrNull { it.art != null && artistKey(it.albumArtist) == artist.key }
            ?: artist.tracks.firstOrNull { it.art != null }
    }
    val albums = remember(all, artist) {
        val ids = artist.tracks.mapTo(hashSetOf(), Track::albumId)
        all.filter { it.albumId in ids }.groupBy(Track::albumId).values.map { it.sortedWith(discOrder) }
            .sortedBy { it.first().album.lowercase() }
    }
    val shuffle = { m.play(tracks, random = true, collection = collection) }
    val expandedFraction = { 1f - collapsed }
    val wideAlpha = { 1f - FastOutSlowInEasing.transform((collapsed / .78f).coerceIn(0f, 1f)) }
    val compactAlpha = { FastOutSlowInEasing.transform(((collapsed - .22f) / .78f).coerceIn(0f, 1f)) }
    val showPortrait by remember(artist.key) { derivedStateOf { collapsed < 1f } }
    val showWideActions by remember(artist.key) { derivedStateOf { collapsed < .78f } }
    val showCompactActions by remember(artist.key) { derivedStateOf { collapsed > .22f } }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Box {
            Column {
                Box(Modifier.fillMaxWidth().revealHeight(portraitSpace, expandedFraction).clipToBounds()) {
                    Box(Modifier.offset { IntOffset(0, (44.dp.toPx() * expandedFraction()).roundToInt()) }
                        .wrapContentSize(Alignment.TopStart, unbounded = true).size(92.dp).graphicsLayer {
                            alpha = wideAlpha()
                            transformOrigin = TransformOrigin(0f, 0f)
                            scaleX = .72f + .28f * expandedFraction()
                            scaleY = scaleX
                        }.clip(CircleShape).background(Panel)
                        .then(if (showPortrait) Modifier.testTag("artist-portrait") else Modifier),
                        contentAlignment = Alignment.Center) {
                        if (portrait != null) Cover(portrait, Modifier.fillMaxSize(), 46)
                        else Icon(Icons.Rounded.Person, null, Modifier.size(36.dp), tint = Soft)
                    }
                }
                CollectionHeading(displayLabel(artist.name), artist.tracks.size,
                    Modifier.padding(end = 48.dp).offset { IntOffset((48.dp.toPx() * collapsed).roundToInt(), 0) }
                        .heightIn(min = 48.dp).wrapContentHeight(Alignment.CenterVertically))
                Box(Modifier.fillMaxWidth().revealHeight(expandedActionsHeight, expandedFraction).clipToBounds()) {
                    if (showWideActions) {
                        Row(Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true)
                            .height(expandedActionsHeight).graphicsLayer {
                            alpha = wideAlpha()
                        }, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            CollectionPlayButton(m, tracks, collection, Modifier.weight(1f))
                            GlyphTile(Icons.Rounded.Shuffle, localized("Shuffle artist tracks", "Перемешать треки исполнителя"), click = shuffle)
                        }
                    }
                }
            }
            Glyph(Icons.Rounded.ArrowBack, localized("Back", "Назад"), click = back)
        }
        BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            val controlsWidth = 104.dp
            val tabsMaxWidth = (maxWidth - controlsWidth - 8.dp).coerceAtLeast(0.dp)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.widthIn(max = tabsMaxWidth).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(localized("All tracks", "Все треки"), displayLabel("Альбомы")).forEachIndexed { index, title ->
                        Chip(title, pager, index) { scope.launch { pager.animateScrollToPage(index, animationSpec = pageMotion) } }
                    }
                }
                Box(Modifier.weight(1f).padding(start = 4.dp), contentAlignment = Alignment.Center) {
                    if (showCompactActions) {
                        Row(Modifier.width(controlsWidth).testTag("artist-compact-controls").graphicsLayer {
                            alpha = compactAlpha()
                            translationY = 8.dp.toPx() * (1f - alpha)
                        }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CollectionPlayButton(m, tracks, collection, Modifier, compact = true)
                            GlyphTile(Icons.Rounded.Shuffle, localized("Shuffle artist tracks", "Перемешать треки исполнителя"), click = shuffle)
                        }
                    }
                }
            }
        }
        HorizontalPager(pager, Modifier.fillMaxSize().nestedScroll(scroll).testTag("artist-pages"),
            verticalAlignment = Alignment.Top) { page ->
            if (page == 1) AlbumGrid(albums, album, actions) else LazyColumn(Modifier.fillMaxSize()) {
                itemsIndexed(tracks, key = { _, track -> track.uri }) { i, track ->
                    TrackRow(track, null, (i + 1).toString(), actions(listOf(track)) + (localized("Favorites", "Избранное") to { m.favorite(track.uri); Unit }),
                        showArtist = true) { m.play(tracks, i, collection = collection) }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable fun AlbumScreen(m: StudioModel, list: List<Track>, stars: Set<String>, current: Track?, back: () -> Unit, actions: TrackActions,
                            index: ArtistIndex, openArtist: (String) -> Unit) {
    val first = list.firstOrNull { albumId(it.album, it.albumArtist) == it.albumId } ?: list.firstOrNull()
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Glyph(Icons.Rounded.ArrowBack, localized("Back", "Назад"), click = back)
            if (first != null) Actions(actions(list))
        }
        if (first == null) { Label(localized("Album unavailable", "Альбом недоступен")); return@Column }
        val collection = "album/${first.albumId}"
        val favorite = collection in stars
        val discs = list.groupBy { it.disc ?: 1 }
        LazyColumn(Modifier.testTag("album-tracks"), contentPadding = PaddingValues(bottom = 16.dp)) {
            item {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Cover(list.firstOrNull { it.art != null } ?: first, Modifier.fillMaxWidth(.66f).widthIn(max = 320.dp).aspectRatio(1f), 16)
                }
                Spacer(Modifier.height(10.dp)); MediaTitle(displayLabel(first.album), size = 26, weight = FontWeight.SemiBold)
                FlowRow(verticalArrangement = Arrangement.Center, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    index.names(first.albumArtist).forEach { name ->
                        Label(displayLabel(name), Modifier.clickable(onClickLabel = localized("Open artist", "Открыть исполнителя")) { openArtist(artistKey(name)) }
                            .padding(vertical = 6.dp), size = 17)
                    }
                    val year = list.map { it.year }.distinct().singleOrNull()?.takeIf { it.isNotBlank() }
                    val details = listOfNotNull(year, list.size.toString()).joinToString("  ·  ")
                    Label("·  $details", Modifier.padding(vertical = 6.dp), size = 17)
                }
                Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.GraphicEq, null, Modifier.size(18.dp), tint = Soft)
                    Label(displayLabel(albumFormat(list)).replace("смешанный формат", localized("mixed formats", "смешанный формат")), Modifier.padding(start = 10.dp))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    CollectionPlayButton(m, list, collection, Modifier.weight(1f))
                    GlyphTile(Icons.Rounded.Shuffle, localized("Shuffle album", "Перемешать альбом")) { m.play(list, random = true, collection = collection) }
                    GlyphTile(if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (favorite) localized("Remove album from favorites", "Убрать альбом из избранного") else localized("Add album to favorites", "Добавить альбом в избранное")) { m.favorite("album/${first.albumId}") }
                }
                Spacer(Modifier.height(8.dp))
            }
            discs.forEach { (disc, tracks) ->
                if (discs.size > 1) item { Label(localized("Disc $disc", "Диск $disc"), Modifier.padding(vertical = 12.dp)) }
                items(tracks, key = Track::uri) { t ->
                    TrackRow(t, current?.uri == t.uri, t.number?.toString() ?: "·", actions(listOf(t)) + (localized("Favorites", "Избранное") to { m.favorite(t.uri); Unit })) { m.play(list, list.indexOf(t), collection = collection) }
                }
            }
        }
    }
}

