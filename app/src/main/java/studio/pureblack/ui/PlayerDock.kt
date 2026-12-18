@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package studio.pureblack.ui

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.zIndex
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.clipToBounds
import studio.pureblack.library.Track
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Both artwork slots are measured in the moving sheet's coordinates, including scroll offsets. */
internal class DockArtwork(val progress: () -> Float) {
    var origin: LayoutCoordinates? = null
    var small by mutableStateOf<Rect?>(null)
    var large by mutableStateOf<Rect?>(null)
    val moving by derivedStateOf {
        progress() > .001f && progress() < .999f && small != null && large != null
    }

    fun measure(slot: LayoutCoordinates, mini: Boolean) {
        val root = origin?.takeIf { it.isAttached && slot.isAttached } ?: return
        val top = root.localPositionOf(slot, Offset.Zero)
        val bounds = Rect(top.x, top.y, top.x + slot.size.width, top.y + slot.size.height)
        if (mini) small = bounds else large = bounds.takeIf { it.left >= -1 && it.right <= root.size.width + 1 && it.top >= 0 }
    }
}

internal val LocalDockArtwork = staticCompositionLocalOf<DockArtwork?> { null }

@Composable internal fun Modifier.artworkSlot(mini: Boolean): Modifier {
    val art = LocalDockArtwork.current ?: return this
    if (!mini) DisposableEffect(art) { onDispose { art.large = null } }
    return this.onGloballyPositioned { art.measure(it, mini) }.graphicsLayer { alpha = if (art.moving) 0f else 1f }
}

/** The mini bar and expanded player share the same draggable sheet and vertical offset. */
@Composable fun PlayerDock(
    track: Track?,
    hasNavigation: Boolean,
    mini: @Composable (() -> Unit) -> Unit,
    navigation: @Composable () -> Unit,
    player: @Composable (() -> Unit, PagerState) -> Unit,
    body: @Composable (PaddingValues) -> Unit
) {
    val hasTrack = track != null
    val pages = rememberPagerState { 2 }
    val sheet = rememberStandardBottomSheetState()
    var previouslyHadTrack by remember { mutableStateOf(hasTrack) }
    LaunchedEffect(hasTrack) {
        if (previouslyHadTrack && !hasTrack && sheet.currentValue == SheetValue.Expanded) sheet.partialExpand()
        previouslyHadTrack = hasTrack
    }
    val scaffold = rememberBottomSheetScaffoldState(bottomSheetState = sheet)
    val scope = rememberCoroutineScope()
    val backOwner = checkNotNull(LocalOnBackPressedDispatcherOwner.current)
    val lifecycleOwner = LocalLifecycleOwner.current
    val inactiveBackOwner = remember(lifecycleOwner) {
        object : OnBackPressedDispatcherOwner {
            override val lifecycle = lifecycleOwner.lifecycle
            override val onBackPressedDispatcher = OnBackPressedDispatcher()
        }
    }
    val density = LocalDensity.current
    var miniHeight by remember { mutableStateOf(68.dp) }
    var navHeight by remember { mutableStateOf(58.dp) }
    val peek = (if (hasTrack) miniHeight else 0.dp) + (if (hasNavigation) navHeight else 0.dp)
    val close: () -> Unit = { scope.launch { sheet.partialExpand() } }
    LaunchedEffect(sheet, pages) {
        snapshotFlow { sheet.currentValue }.collect { value ->
            if (value == SheetValue.PartiallyExpanded && pages.currentPage != 0) pages.scrollToPage(0)
        }
    }
    val playerCanDrag by remember(pages, hasTrack) {
        derivedStateOf {
            hasTrack && pages.settledPage == 0 && pages.currentPage == 0 && pages.targetPage == 0 &&
                pages.currentPageOffsetFraction <= .001f
        }
    }
    val playerHandlesBack = hasTrack &&
        (sheet.currentValue == SheetValue.Expanded || sheet.targetValue == SheetValue.Expanded)
    BackHandler(playerHandlesBack, onBack = close)
    BoxWithConstraints(Modifier.fillMaxSize().testTag("player-dock")) {
        val fullHeight = maxHeight
        val artworkSize = minOf(maxWidth - 36.dp, 500.dp).coerceAtLeast(1.dp)
        val travel = with(density) { (fullHeight - peek).toPx().coerceAtLeast(1f) }
        val progressState = remember(sheet, travel) {
            derivedStateOf {
                val offset = runCatching { sheet.requireOffset() }.getOrDefault(travel)
                (1f - offset / travel).coerceIn(0f, 1f)
            }
        }
        val progress by progressState
        val showFull by remember(progressState) { derivedStateOf { progress > .001f } }
        val showMini by remember(progressState) { derivedStateOf { progress < .20f } }
        val currentProgress = rememberUpdatedState(progressState)
        val art = remember(sheet) { DockArtwork { currentProgress.value.value } }
        CompositionLocalProvider(LocalDockArtwork provides art) {
            BottomSheetScaffold(scaffoldState = scaffold, sheetPeekHeight = peek, sheetMaxWidth = Dp.Unspecified, sheetDragHandle = null,
                sheetSwipeEnabled = playerCanDrag, sheetShape = RectangleShape, sheetContainerColor = Ink,
                sheetContentColor = Paper, containerColor = Ink, contentColor = Paper, sheetContent = {
                    Box(Modifier.fillMaxWidth().then(if (hasTrack) Modifier.height(fullHeight) else Modifier)
                        .clipToBounds().onGloballyPositioned { art.origin = it }) {
                        if (hasTrack && showFull) Box(Modifier.fillMaxSize().graphicsLayer { alpha = FastOutSlowInEasing.transform(((progress - .20f) / .55f).coerceIn(0f, 1f)) }) {
                            CompositionLocalProvider(LocalMediaTitleMarquee provides
                                (sheet.currentValue == SheetValue.Expanded && sheet.targetValue == SheetValue.Expanded)) {
                                player(close, pages)
                            }
                        }
                        Column(Modifier.fillMaxWidth().zIndex(if (showMini) 1f else -1f)
                            .then(if (!showMini) Modifier.clearAndSetSemantics {} else Modifier).graphicsLayer {
                            alpha = if (hasTrack) 1f - FastOutSlowInEasing.transform((progress / .20f).coerceIn(0f, 1f)) else 1f
                        }) {
                            if (hasTrack) Box(Modifier.onSizeChanged { miniHeight = with(density) { it.height.toDp() } }) {
                                CompositionLocalProvider(LocalMediaTitleMarquee provides
                                    (sheet.currentValue == SheetValue.PartiallyExpanded && sheet.targetValue == SheetValue.PartiallyExpanded && !showFull)) {
                                    mini { scope.launch { sheet.expand() } }
                                }
                            }
                            if (hasNavigation) Box(Modifier.onSizeChanged { navHeight = with(density) { it.height.toDp() } }) { navigation() }
                        }
                        if (track != null) {
                            // Keep the full-resolution image ready when the user's finger first moves.
                            Cover(track, Modifier.size(artworkSize).zIndex(2f).graphicsLayer {
                                val start = art.small
                                val end = art.large
                                alpha = if (art.moving) 1f else 0f
                                if (start != null && end != null) {
                                    val fraction = progress
                                    val side = start.width + (end.width - start.width) * fraction
                                    transformOrigin = TransformOrigin(0f, 0f)
                                    scaleX = side / this.size.width.coerceAtLeast(1f)
                                    scaleY = side / this.size.height.coerceAtLeast(1f)
                                    translationX = start.left + (end.left - start.left) * fraction
                                    translationY = start.top + (end.top - start.top) * fraction
                                }
                            }, 18)
                        }
                    }
                }, content = { padding ->
                    Box(if (playerHandlesBack) Modifier.clearAndSetSemantics {} else Modifier) {
                        // Only the visible layer can receive system Back.
                        CompositionLocalProvider(LocalOnBackPressedDispatcherOwner provides
                            if (playerHandlesBack) inactiveBackOwner else backOwner) {
                            body(padding)
                        }
                    }
                })
        }
    }
}
