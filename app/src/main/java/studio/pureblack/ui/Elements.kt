package studio.pureblack.ui

import studio.pureblack.displayLabel
import studio.pureblack.localized

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.selection.selectableGroup
import kotlin.math.abs
import androidx.compose.foundation.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import kotlin.math.PI
import kotlin.math.sin
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.*
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import studio.pureblack.StudioModel
import studio.pureblack.playback.collection
import studio.pureblack.StudioApp
import studio.pureblack.library.Track
import studio.pureblack.library.artistDisplay
import java.io.File

val Ink = Color.Black
val Paper = Color(0xfff6f5f3)
val Soft = Color(0xffaeadaa)
val Muted = Color(0xff838383)
val Panel = Color(0xff171717)
val Line = Color(0xff292929)
val Shape = RoundedCornerShape(14.dp)
val BlackTheme = darkColorScheme(primary = Paper, onPrimary = Ink, secondary = Paper, background = Ink,
    onBackground = Paper, surface = Ink, onSurface = Paper, surfaceVariant = Panel, onSurfaceVariant = Soft,
    primaryContainer = Panel, onPrimaryContainer = Paper, outline = Muted)
fun time(ms: Long?) = ms?.coerceAtLeast(0)?.div(1000)?.let { "%d:%02d".format(it / 60, it % 60) } ?: "—"

@Composable fun Glyph(icon: ImageVector, title: String, enabled: Boolean = true, tint: Color = Paper, click: () -> Unit) {
    IconButton(onClick = click, enabled = enabled, modifier = Modifier.size(48.dp)) {
        Icon(icon, title, tint = if (enabled) tint else Line)
    }
}
@Composable internal fun GlyphTile(icon: ImageVector, title: String, modifier: Modifier = Modifier, click: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val background by animateColorAsState(
        if (pressed || focused) lerp(Panel, Paper, if (pressed) .15f else .09f) else Panel,
        animationSpec = tween(if (pressed) 75 else 150), label = "Подсветка кнопки"
    )
    Box(modifier.size(48.dp).clip(Shape).background(background)
        .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = click),
        contentAlignment = Alignment.Center) {
        Icon(icon, title, tint = Paper)
    }
}
@Composable fun Heading(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold)
}
internal val LocalMediaTitleMarquee = compositionLocalOf { true }

@Composable internal fun MediaTitle(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Paper,
    size: Int = 15,
    weight: FontWeight? = null,
    lines: Int = 2,
    fillWidth: Boolean = true
) {
    val iterations = if (LocalMediaTitleMarquee.current) Int.MAX_VALUE else 0
    if (lines == 1) {
        Text(remember(text) { text.replace('\n', ' ').replace('\r', ' ') },
            modifier.fillMaxWidth().basicMarquee(iterations = iterations), color = color, fontSize = size.sp,
            lineHeight = (size + 4).sp, fontWeight = weight, softWrap = false, maxLines = 1)
        return
    }
    var width by remember { mutableIntStateOf(0) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val direction = androidx.compose.ui.platform.LocalLayoutDirection.current
    var marquee by remember(text, width, density, direction, size, weight, lines) { mutableStateOf(false) }
    val singleLine = remember(text) { text.replace('\n', ' ').replace('\r', ' ') }
    Text(if (marquee) singleLine else text, modifier.then(if (fillWidth) Modifier.fillMaxWidth() else Modifier).layout { measurable, constraints ->
            width = constraints.maxWidth
            val placeable = measurable.measure(constraints)
            layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
        }.then(if (marquee) Modifier.basicMarquee(iterations = iterations) else Modifier),
        color = color, fontSize = size.sp, lineHeight = (size + if (size == 26) 6 else 4).sp,
        fontWeight = weight, softWrap = !marquee, maxLines = if (marquee) 1 else lines,
        overflow = if (marquee) TextOverflow.Clip else TextOverflow.Ellipsis,
        onTextLayout = { if (!marquee) marquee = it.hasVisualOverflow })
}

@Composable internal fun CollectionHeading(title: String, count: Int, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MediaTitle(title, Modifier.weight(1f, fill = false).alignByBaseline(), size = 26,
            weight = FontWeight.SemiBold, fillWidth = false)
        Label(count.toString(), Modifier.alignByBaseline(), size = 16)
    }
}

@Composable fun Label(text: String, modifier: Modifier = Modifier, color: Color = Soft, size: Int = 14, lines: Int = 1) {
    Text(text, modifier, color = color, fontSize = size.sp, lineHeight = (size + 4).sp, maxLines = lines, overflow = TextOverflow.Ellipsis)
}
internal val LocalArtistIndex = staticCompositionLocalOf<studio.pureblack.library.ArtistIndex?> { null }
internal val LocalOpenArtist = staticCompositionLocalOf<(String) -> Unit> { {} }

@Composable internal fun ArtistCredit(credit: String, modifier: Modifier = Modifier, size: Int = 12, lines: Int = 1) {
    val index = LocalArtistIndex.current
    val open = LocalOpenArtist.current
    val names = remember(index, credit) { index?.names(credit) ?: listOf(credit) }
    val label = androidx.compose.ui.text.buildAnnotatedString {
        names.forEachIndexed { i, name ->
            if (i > 0) append(", ")
            withLink(LinkAnnotation.Clickable(name) { open(studio.pureblack.library.artistKey(name)) }) { append(name) }
        }
    }
    Text(label, modifier, color = Soft, fontSize = size.sp, lineHeight = (size + 4).sp,
        maxLines = lines, overflow = TextOverflow.Ellipsis)
}

@Composable fun Disc(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val r = size.minDimension * .43f
        drawCircle(Color(0xff242424), r)
        for (i in 2..15) drawCircle(Color(0xff333333), r * i / 16, style = Stroke(r * .009f))
        drawCircle(Color(0xff494949), r * .32f)
        drawCircle(Color(0xff111111), r * .085f)
        drawLine(Color(0x40888888), Offset(center.x - r * .83f, center.y + r * .4f),
            Offset(center.x - r * .36f, center.y + r * .18f), r * .035f)
    }
}
@Composable fun Cover(t: Track?, modifier: Modifier = Modifier, radius: Int = 12, softened: Boolean = false) {
    val app = LocalContext.current.applicationContext as StudioApp
    val file by produceState<File?>(null, t?.art, t?.uri) {
        value = withContext(Dispatchers.IO) { t?.let(app.art::resolve) }
    }
    val shape = RoundedCornerShape(radius.dp)
    Box(modifier.clip(shape).background(Color(0xff121212)).border(0.7.dp, Line, shape), contentAlignment = Alignment.Center) {
        val artLayer = if (softened && Build.VERSION.SDK_INT >= 31) Modifier.blur(2.dp) else Modifier
        Box(Modifier.fillMaxSize().then(artLayer), contentAlignment = Alignment.Center) {
            Disc(Modifier.fillMaxSize(.80f))
            file?.let { cover ->
                val model = remember(cover, softened) {
                    if (softened && Build.VERSION.SDK_INT < 31) ImageRequest.Builder(app).data(cover)
                        .size(14, 14).precision(Precision.EXACT).build() else cover
                }
                AsyncImage(model, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }
    }
}
internal val pageMotion = tween<Float>(220, easing = FastOutSlowInEasing)

@Composable fun Chip(text: String, pager: PagerState, page: Int, click: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val amount = (1f - abs(pager.getOffsetDistanceInPages(page))).coerceIn(0f, 1f)
    Box(Modifier.heightIn(min = 48.dp).selectable(pager.currentPage == page, interactionSource = interaction,
        indication = null, role = Role.Tab, onClick = click), contentAlignment = Alignment.Center) {
        Box(Modifier.clip(CircleShape).background(lerp(Color(0xff121212), Color(0xff323135), amount))
            .indication(interaction, ripple()).padding(horizontal = 12.dp, vertical = 8.dp)) {
            Label(text, color = lerp(Soft, Paper, amount), size = 13)
        }
    }
}

internal val homeTabs get() = listOf(Triple("library", localized("Library", "Библиотека"), Icons.Rounded.Home),
    Triple("mixes", localized("Playlists", "Плейлисты"), Icons.Rounded.QueueMusic), Triple("settings", localized("Settings", "Настройки"), Icons.Rounded.Settings))

@Composable fun BottomTabs(current: String?, navigate: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().selectableGroup().padding(horizontal = 8.dp)) {
        homeTabs.forEach { (route, label, icon) ->
            val selected = route == current
            val interaction = remember { MutableInteractionSource() }
            val tint by animateColorAsState(if (selected) Paper else Muted, tween(150), label = "Цвет раздела")
            val fill by animateColorAsState(if (selected) Panel else Ink, tween(150), label = "Фон раздела")
            Column(Modifier.weight(1f).heightIn(min = 58.dp).selectable(selected, interactionSource = interaction,
                indication = null, role = Role.Tab, onClick = { if (!selected) navigate(route) }).padding(vertical = 3.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Box(Modifier.size(48.dp, 26.dp).clip(CircleShape).background(fill).indication(interaction, ripple()),
                    contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(21.dp), tint = tint) }
                Spacer(Modifier.height(2.dp))
                Label(label, size = 11, color = tint)
            }
        }
    }
}

@Composable fun Actions(items: List<Pair<String, () -> Unit>>, tile: Boolean = false) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        if (tile) GlyphTile(Icons.Rounded.MoreVert, localized("More options", "Действия")) { expanded = true }
        else Glyph(Icons.Rounded.MoreVert, localized("More options", "Действия")) { expanded = true }
        DropdownMenu(expanded, { expanded = false }, shape = RoundedCornerShape(18.dp), containerColor = Panel,
            tonalElevation = 0.dp, shadowElevation = 6.dp, border = BorderStroke(1.dp, Line)) {
            items.forEach { (name, action) ->
                DropdownMenuItem(text = { Text(name, color = Paper, fontSize = 15.sp, lineHeight = 20.sp) },
                    modifier = Modifier.padding(horizontal = 5.dp).clip(RoundedCornerShape(12.dp)),
                    contentPadding = PaddingValues(horizontal = 13.dp),
                    onClick = { expanded = false; action() })
            }
        }
    }
}
@Composable fun fileActions(t: Track, actions: List<Pair<String, () -> Unit>>): List<Pair<String, () -> Unit>> {
    val delete = LocalDeleteTrack.current
    return if (t.available && delete != null) actions + (localized("Delete from device", "Удалить с устройства") to { delete(t) }) else actions
}
data class PlayingMark(val uri: String?, val running: Boolean)
val LocalPlayingMark = compositionLocalOf { PlayingMark(null, false) }

@Composable internal fun PlayingBars(running: Boolean, modifier: Modifier = Modifier) {
    val phase = if (running) rememberInfiniteTransition(label = "Индикатор трека").animateFloat(
        0f, (2 * PI).toFloat(), infiniteRepeatable(tween(1050, easing = LinearEasing)), label = "Высота полос"
    ) else null
    Canvas(modifier.semantics {
        contentDescription = localized("Current track", "Текущий трек")
        stateDescription = if (running) localized("Playing", "Воспроизводится") else localized("Paused", "На паузе")
    }) {
        val w = size.width / 7f
        val bottom = size.height * .90f
        repeat(3) { i ->
            val height = size.height * if (phase == null) (.36f + i * .12f)
                else (.54f + .28f * sin(phase.value * (if (i == 1) 2 else 1) + i * 2.1f))
            drawRoundRect(Paper, Offset(w * (1 + i * 2), bottom - height), Size(w, height), CornerRadius(w / 2))
        }
    }
}

@Composable fun TrackRow(t: Track, current: Boolean?, prefix: String?, actions: List<Pair<String, () -> Unit>>, showArtist: Boolean = prefix == null, linkArtist: Boolean = false, onClick: () -> Unit) {
    val mark = LocalPlayingMark.current
    val active = current ?: (mark.uri == t.uri)
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        if (prefix != null) {
            Box(Modifier.width(44.dp).padding(end = 6.dp), contentAlignment = Alignment.Center) {
                if (active) PlayingBars(mark.running, Modifier.size(20.dp)) else Label(prefix)
            }
        } else {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
                Cover(t, Modifier.fillMaxSize(), 6, softened = active)
                if (active) PlayingBars(mark.running, Modifier.fillMaxSize().background(Ink.copy(alpha = .45f)).padding(3.dp))
            }
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f).padding(vertical = 7.dp)) {
            MediaTitle(t.title, color = if (t.available) Paper else Muted)
            if (!t.available) Label(localized("File unavailable", "Файл недоступен"), size = 12) else if (showArtist) {
                if (linkArtist) ArtistCredit(t.artist) else Label(displayLabel(artistDisplay(t.artist)), size = 12)
            }
        }
        Label(time(t.ms), Modifier.padding(start = 6.dp), size = 13)
        Actions(fileActions(t, actions))
    }
    HorizontalDivider(color = Line, thickness = .5.dp)
}
@Composable fun WideButton(label: String, icon: ImageVector, modifier: Modifier = Modifier, sizingLabel: String? = null, click: () -> Unit) {
    Surface(onClick = click, color = Panel, shape = Shape, modifier = modifier.heightIn(min = 48.dp)) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(21.dp))
            Spacer(Modifier.width(7.dp))
            Box {
                if (sizingLabel != null && sizingLabel != label) {
                    Text(sizingLabel, Modifier.graphicsLayer { alpha = 0f }.clearAndSetSemantics {}, fontSize = 14.sp)
                }
                Text(label, fontSize = 14.sp)
            }
        }
    }
}

@Composable fun CollectionPlayButton(m: StudioModel, list: List<Track>, collection: String, modifier: Modifier, compact: Boolean = false) {
    val playing by m.playing.collectAsStateWithLifecycle()
    val selected = playing.current?.collection == collection && playing.state != Player.STATE_ENDED
    val pause = selected && playing.showPause
    val label = when {
        pause -> localized("Pause", "Пауза")
        selected -> localized("Resume", "Продолжить")
        else -> localized("Play", "Воспроизвести")
    }
    val icon = if (pause) Icons.Rounded.Pause else Icons.Rounded.PlayArrow
    val play = { if (selected) m.toggle() else m.play(list, collection = collection) }
    if (compact) GlyphTile(icon, label, modifier, click = play)
    else WideButton(label, icon, modifier, click = play)
}
