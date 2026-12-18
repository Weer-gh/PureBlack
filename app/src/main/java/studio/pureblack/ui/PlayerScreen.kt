@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package studio.pureblack.ui
import studio.pureblack.displayLabel
import studio.pureblack.localized

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onSizeChanged
import kotlinx.coroutines.Job
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.launch
import kotlin.math.abs
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import studio.pureblack.*
import studio.pureblack.library.*
import studio.pureblack.playback.*

@Composable private fun MiniTrack(t: Track, modifier: Modifier, cover: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Cover(t, cover.size(48.dp), 7)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            MediaTitle(t.title, lines = 1)
            Label(displayLabel(artistDisplay(t.artist)), size = 12)
        }
    }
}

@Composable fun MiniPlayer(m: StudioModel, p: Playing, t: Track, tracks: Map<String, Track>, open: () -> Unit) {
    val threshold = with(LocalDensity.current) { 44.dp.toPx() }
    val scope = rememberCoroutineScope()
    var width by remember { mutableIntStateOf(1) }
    var distance by remember(p.current?.mediaId) { mutableFloatStateOf(0f) }
    var settle by remember { mutableStateOf<Job?>(null) }
    DisposableEffect(p.current?.mediaId) { onDispose { settle?.cancel() } }
    val wrap = p.repeat == Player.REPEAT_MODE_ALL && p.items.isNotEmpty()
    fun neighbor(forward: Boolean): androidx.media3.common.MediaItem? {
        val index = p.index + if (forward) 1 else -1
        val item = p.items.getOrNull(if (wrap) Math.floorMod(index, p.items.size) else index)
        return item
    }
    val previous = neighbor(false)
    val next = neighbor(true)
    val horizontal = rememberDraggableState { delta ->
        val nextDistance = distance + delta
        val available = if (nextDistance < 0) next != null else previous != null
        distance = (distance + delta * if (available) 1f else .2f).coerceIn(-width.toFloat(), width.toFloat())
    }
    Box(Modifier.fillMaxWidth().draggable(horizontal, Orientation.Horizontal,
        onDragStarted = { settle?.cancel() },
        onDragStopped = { velocity ->
            val forward = distance < 0
            val change = (if (forward) next else previous) != null &&
                (abs(distance) >= threshold || (abs(distance) > threshold / 3 && distance * velocity > 0 && abs(velocity) > threshold * 12))
            settle = scope.launch {
                val target = if (!change) 0f else if (forward) -width.toFloat() else width.toFloat()
                animate(distance, target, animationSpec = tween(if (change) 145 else 175)) { v, _ -> distance = v }
                if (change) {
                    m.skipFromMini(forward)
                    // A queue edit or repeated single item can keep the same occurrence selected.
                    kotlinx.coroutines.delay(160)
                    animate(distance, 0f, animationSpec = tween(140)) { v, _ -> distance = v }
                }
            }
        }).padding(horizontal = 8.dp, vertical = 3.dp).clip(Shape).background(Panel)) {
        Row(Modifier.fillMaxWidth().testTag("mini-player").clickable(
            interactionSource = remember { MutableInteractionSource() }, indication = null,
            onClickLabel = localized("Now playing", "Сейчас играет"), onClick = open)
            .padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).clipToBounds().onSizeChanged { width = it.width.coerceAtLeast(1) }) {
                val preview = if (distance < 0f) next else previous
                val fraction = (abs(distance) / width).coerceAtMost(1f)
                val visible = listOfNotNull(preview.takeIf { distance != 0f }, p.current).distinctBy { it.mediaId }
                visible.forEach { item -> key(item.mediaId) {
                    val active = item.mediaId == p.current?.mediaId
                    val track = if (active) t else tracks[item.sourceUri]
                    if (track != null) MiniTrack(track, Modifier.fillMaxWidth()
                        .then(if (active) Modifier else Modifier.clearAndSetSemantics {})
                        .graphicsLayer {
                            translationX = if (active) distance else (if (distance < 0) 1 else -1) * width * (1f - fraction) * .50f
                            alpha = if (!active) (fraction * 1.45f).coerceAtMost(1f)
                                else if (preview == null) 1f else (1f - fraction * 1.5f).coerceAtLeast(0f)
                        }, if (active) Modifier.artworkSlot(mini = true) else Modifier)
                } }

            }
            Glyph(if (p.showPause) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                if (p.showPause) localized("Pause", "Пауза") else localized("Resume", "Продолжить")) { m.toggle() }
        }
        p.duration?.let { duration ->
            val position by m.position.collectAsStateWithLifecycle()
            LinearProgressIndicator(progress = { (position.toFloat() / duration).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(1.5.dp), color = Soft, trackColor = Line)
        } ?: Spacer(Modifier.height(1.5.dp))
    }
}
@Composable private fun PlayerArtwork(track: Track, size: Dp, modifier: Modifier) {
    val app = LocalContext.current.applicationContext as StudioApp
    val pixels = with(LocalDensity.current) { size.roundToPx() }.coerceAtLeast(1)
    val image by produceState<Bitmap?>(null, track.art, pixels) {
        val file = if (track.art == null) null else withContext(Dispatchers.IO) { app.art.resolve(track) }
        value = file?.let {
            val request = ImageRequest.Builder(app).data(it).size(pixels).allowHardware(false).build()
            (app.imageLoader.execute(request).drawable as? BitmapDrawable)?.bitmap
        }
    }
    val shape = RoundedCornerShape(18.dp)
    Box(modifier.clip(shape).background(Panel).border(.7.dp, Line, shape), contentAlignment = Alignment.Center) {
        Crossfade(image, animationSpec = tween(260), label = "Обложка трека") { bitmap ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (bitmap == null) Disc(Modifier.fillMaxSize(.8f))
                else Image(bitmap.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }
    }
}

@Composable fun PlayerScreen(m: StudioModel, p: Playing, tracks: Map<String, Track>, stars: Set<String>, back: () -> Unit, actions: TrackActions, pages: PagerState, openAlbum: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var details by rememberSaveable { mutableStateOf(false) }
    val t = tracks[p.current?.sourceUri]
    Column(Modifier.fillMaxSize().testTag("full-player")) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Glyph(Icons.Rounded.KeyboardArrowDown, localized("Collapse player", "Свернуть плеер"), click = back)
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.Center) {
                Chip(localized("Now playing", "Сейчас играет"), pages, 0) { scope.launch { pages.animateScrollToPage(0, animationSpec = pageMotion) } }
                Chip(localized("Queue", "Очередь"), pages, 1) { scope.launch { pages.animateScrollToPage(1, animationSpec = pageMotion) } }
            }
        }
        HorizontalPager(pages, Modifier.fillMaxSize().clipToBounds().testTag("player-pages"), pageSpacing = 12.dp,
            overscrollEffect = null, verticalAlignment = Alignment.Top) { page ->
            if (page == 1) {
                // A fresh entry starts at the current occurrence, even during a partial horizontal swipe.
                if (pages.settledPage == 0 && !pages.isScrollInProgress) return@HorizontalPager
                val start = remember(p.items.isEmpty()) { p.index.coerceAtLeast(0) }
                val queue = remember(start) { LazyListState(start) }
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    // Reserve space before the first layout so opening the queue never interrupts a drag.
                    val remainingRows = p.items.drop(start).count { it.sourceUri in tracks }
                    val tail = if (start > 0) (maxHeight - 52.dp * remainingRows).coerceAtLeast(0.dp) else 0.dp
                    LazyColumn(Modifier.fillMaxSize().clipToBounds().background(Ink).testTag("queue-tracks"),
                        state = queue, contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = tail)) {
                        itemsIndexed(p.items, key = { _, item -> item.mediaId }) { index, item ->
                        tracks[item.sourceUri]?.let { row ->
                            val menu = buildList {
                                if (index > 0) add(localized("Move up", "Выше") to { m.move(index, index - 1) })
                                if (index < p.items.lastIndex) add(localized("Move down", "Ниже") to { m.move(index, index + 1) })
                                add(localized("Remove from queue", "Убрать из очереди") to { m.remove(index) })
                                addAll(actions(listOf(row)))
                            }
                            Column(Modifier.animateItem()) {
                                TrackRow(row, index == p.index, (index + 1).toString(), menu) { m.jump(index) }
                            }
                        }
                    } }
                    if (p.items.isEmpty()) Label(localized("Queue is empty", "Очередь пуста"))
                }
            } else if (t != null) {
                BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().background(Ink).padding(horizontal = 18.dp)) {
                    val height = maxHeight
                    val density = LocalDensity.current
                    val metadataHeight = with(density) { 106.sp.toDp() } + 4.dp
                    val formatHeight = maxOf(48.dp, with(density) { 40.sp.toDp() })
                    val seekHeight = 48.dp + with(density) { 18.sp.toDp() }
                    // Fit artwork after reserving the space used by the controls and their padding.
                    val coverBudget = height - metadataHeight - formatHeight - seekHeight - 150.dp
                    val coverSize = minOf(maxWidth, height * .52f, coverBudget.coerceAtLeast(112.dp), 500.dp)
                    val status = p.error ?: localized("Playback finished", "Воспроизведение завершено").takeIf { p.state == Player.STATE_ENDED }
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = height).padding(vertical = 12.dp),
                        verticalArrangement = Arrangement.SpaceBetween) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                            PlayerArtwork(t, coverSize, Modifier.size(coverSize).artworkSlot(mini = false)
                                .testTag("full-player-cover"))
                            if (status != null) Label(status, Modifier.align(Alignment.BottomCenter)
                                .clip(Shape).background(Panel).padding(horizontal = 10.dp, vertical = 6.dp), lines = 3)
                        }
                        Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 14.dp).height(metadataHeight),
                            verticalAlignment = Alignment.Top) {
                            Column(Modifier.weight(1f)) {
                                MediaTitle(t.title, size = 26, weight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                                ArtistCredit(t.artist, Modifier.padding(top = 4.dp), size = 17, lines = 2)
                            }
                            Glyph(if (t.uri in stars) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                if (t.uri in stars) localized("Remove from favorites", "Удалить из избранного") else localized("Add to favorites", "В избранное")) { m.favorite(t.uri) }
                        }
                        Seek(m, p)
                        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Glyph(if (p.repeat == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                                localized("Repeat: ", "Повтор: ") + when (p.repeat) { Player.REPEAT_MODE_ALL -> localized("all", "всё"); Player.REPEAT_MODE_ONE -> localized("one", "один"); else -> localized("off", "выключен") },
                                tint = if (p.repeat == Player.REPEAT_MODE_OFF) Muted else Paper) { m.repeat() }
                            Glyph(Icons.Rounded.SkipPrevious, localized("Previous track", "Предыдущий трек")) { m.previous() }
                            Surface(onClick = m::toggle, shape = CircleShape, color = Paper, modifier = Modifier.size(64.dp)) {
                                Box(contentAlignment = Alignment.Center) { Icon(if (p.showPause) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    if (p.showPause) localized("Pause", "Пауза") else localized("Resume", "Продолжить"), Modifier.size(34.dp), tint = Ink) }
                            }
                            Glyph(Icons.Rounded.SkipNext, localized("Next track", "Следующий трек"), enabled = p.hasNext) { m.next() }
                            Glyph(Icons.Rounded.Shuffle, localized("Shuffle: ", "Перемешивание: ") + if (p.shuffled) localized("on", "включено") else localized("off", "выключено"), tint = if (p.shuffled) Paper else Muted) { m.shuffle() }
                        }
                        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.weight(1f).clip(Shape).background(Panel)
                                .clickable(onClickLabel = localized("Track details", "Сведения о треке")) { details = true }
                                .height(formatHeight).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.GraphicEq, null, Modifier.size(22.dp))
                                Label(formatLine(t.bits, t.rate, t.codec), Modifier.padding(start = 12.dp), Paper, lines = 2)
                            }
                            Actions(fileActions(t, listOf(localized("Open album", "Открыть альбом") to { openAlbum(t.albumId) }) + actions(listOf(t))), tile = true)
                        }
                    }
                }
            } else Label(localized("Queue is empty", "Очередь пуста"), Modifier.padding(16.dp))
        }
    }
    if (details && t != null) {
        val out by m.studio.output.collectAsStateWithLifecycle()
        TrackDetails(t, out) { details = false }
    }
}
@Composable private fun Seek(m: StudioModel, p: Playing) {
    val position by m.position.collectAsStateWithLifecycle()
    var drag by remember(p.current?.mediaId) { mutableStateOf<Float?>(null) }
    val duration = p.duration
    val value = drag ?: (if (duration != null) position.toFloat() / duration else 0f).coerceIn(0f, 1f)
    Column(Modifier.fillMaxWidth()) {
        Slider(value = value, onValueChange = { drag = it }, onValueChangeFinished = {
            if (duration != null) drag?.let { m.seek((it * duration).toLong()) }; drag = null
        }, enabled = duration != null && p.seekable, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics { contentDescription = localized("Playback position", "Позиция воспроизведения") },
            thumb = { Spacer(Modifier.size(13.dp)) }, track = {
                Canvas(Modifier.fillMaxWidth().height(14.dp)) {
                    val rtl = layoutDirection == LayoutDirection.Rtl
                    val start = Offset(if (rtl) size.width else 0f, center.y)
                    val end = Offset(if (rtl) 0f else size.width, center.y)
                    val dot = Offset(start.x + (end.x - start.x) * value, center.y)
                    drawLine(Line, start, end, 3.dp.toPx(), StrokeCap.Round)
                    drawLine(Paper, start, dot, 3.dp.toPx(), StrokeCap.Round)
                    drawCircle(Paper, 6.5.dp.toPx(), dot)
                }
            })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Label(time(if (drag != null && duration != null) (value * duration).toLong() else position), size = 12)
            if (duration != null) Label(time(duration), size = 12)
        }
    }
}

