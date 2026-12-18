package studio.pureblack

import android.content.ContentValues
import android.os.Build
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.*
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.*
import studio.pureblack.library.Track
import studio.pureblack.library.audioPermission
import studio.pureblack.playback.sourceUri
import studio.pureblack.ui.BlackTheme
import studio.pureblack.ui.LibraryScreen

abstract class RussianScreenTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private var original = false

    @Before fun selectRussian() {
        original = Language.russian
        Language.select(context, true)
    }

    @After fun restoreLanguage() {
        Language.select(context, original)
    }
}

class AccessScreenTest : RussianScreenTest() {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    @Test fun longAlbumTitleAtLargeFontStillOpens() {
        val title = "Долгая запись для камерного ансамбля и синтезатора, концертная редакция"
        val t = Track("content://test/album", "test", "", 0, "Трек", "Исполнитель", title, "Исполнитель",
            "long-title", null, null, null, null, null, null, null, null, null)
        var selected = ""
        compose.setContent {
            val density = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides
                androidx.compose.ui.unit.Density(density.density, 1.8f)) {
                MaterialTheme(colorScheme = BlackTheme) {
                    LibraryScreen(viewModel(), listOf(t), true, {}, {}, { selected = it }, { emptyList() })
                }
            }
        }
        compose.waitUntil(5000) { compose.onAllNodesWithTag("library-tabs").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("library-tabs").performScrollToIndex(0)
        compose.onNodeWithText("Альбомы").performClick()
        compose.waitUntil(5000) { compose.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(title).assertIsDisplayed().performClick()
        compose.runOnIdle { Assert.assertEquals("long-title", selected) }
    }
    @Test fun scanningKeepsLibraryContentInPlace() {
        val scan = (compose.activity.application as StudioApp).library.state
        val initial = scan.value
        try {
            scan.value = studio.pureblack.library.ScanState()
            compose.setContent {
                MaterialTheme(colorScheme = BlackTheme) {
                    LibraryScreen(viewModel(), emptyList(), true, {}, null, {}, { emptyList() })
                }
            }
            val pages = compose.onNodeWithTag("library-pages")
            compose.waitUntil(5000) { compose.onAllNodesWithTag("library-pages").fetchSemanticsNodes().isNotEmpty() }
            val before = pages.fetchSemanticsNode().boundsInRoot
            compose.runOnIdle { scan.value = studio.pureblack.library.ScanState(busy = true) }
            compose.onNodeWithTag("library-scan-progress").assertIsDisplayed()
            Assert.assertEquals(before, pages.fetchSemanticsNode().boundsInRoot)
            compose.runOnIdle { scan.value = studio.pureblack.library.ScanState() }
            compose.onNodeWithTag("library-scan-progress").assertDoesNotExist()
            Assert.assertEquals(before, pages.fetchSemanticsNode().boundsInRoot)
        } finally {
            scan.value = initial
        }
    }

    @Test fun settingsRefreshKeepsTheButtonAndAudioSectionInPlace() {
        val scan = (compose.activity.application as StudioApp).library.state
        val initial = scan.value
        try {
            scan.value = studio.pureblack.library.ScanState(skipped = 1)
            compose.setContent {
                MaterialTheme(colorScheme = BlackTheme) {
                    studio.pureblack.ui.SettingsScreen(viewModel(), true, {}, {})
                }
            }
            val button = compose.onNode(hasText("Обновить библиотеку") and hasClickAction())
            val before = button.fetchSemanticsNode().boundsInRoot
            val audio = compose.onNodeWithText("Аудиовывод")
            val audioBefore = audio.fetchSemanticsNode().boundsInRoot
            compose.runOnIdle { scan.value = studio.pureblack.library.ScanState(busy = true, skipped = 1) }
            val working = compose.onNode(hasText("Индексация…") and hasClickAction())
            Assert.assertEquals(before, working.fetchSemanticsNode().boundsInRoot)
            Assert.assertEquals(audioBefore, audio.fetchSemanticsNode().boundsInRoot)
            compose.runOnIdle { scan.value = studio.pureblack.library.ScanState() }
            Assert.assertEquals(before, button.fetchSemanticsNode().boundsInRoot)
            Assert.assertEquals(audioBefore, audio.fetchSemanticsNode().boundsInRoot)
        } finally {
            scan.value = initial
        }
    }

    @Test fun deniedAccessOffersDocumentPicker() {
        var opened = false
        compose.setContent {
            MaterialTheme(colorScheme = BlackTheme) { LibraryScreen(viewModel(), emptyList(), false, {}, { opened = true }, {}, { emptyList() }) }
        }
        compose.onNodeWithText("Разрешить доступ").assertExists()
        compose.onNodeWithText("Открыть аудио").performClick()
        compose.runOnIdle { Assert.assertTrue(opened) }
    }
}

@androidx.test.filters.SdkSuppress(minSdkVersion = 29)
class PlaybackScreenTest : RussianScreenTest() {
    @get:Rule val compose = createEmptyComposeRule()
    @Test fun mediaStoreAlbumPlaybackAndQueue() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        inst.uiAutomation.grantRuntimePermission(ctx.packageName, audioPermission)
        val resolver = ctx.contentResolver
        val collection = if (Build.VERSION.SDK_INT >= 29) MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            else MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val values = ContentValues().apply {
            put("_display_name", "pureblack-ui-test.flac"); put("mime_type", "audio/flac")
            if (Build.VERSION.SDK_INT >= 29) { put("relative_path", "Music/PureBlackTest/"); put("is_pending", 1) }
        }
        val uri = requireNotNull(resolver.insert(collection, values))
        val second = requireNotNull(resolver.insert(collection, ContentValues(values).apply {
            put("_display_name", "pureblack-ui-test-second.flac")
        }))
        val third = requireNotNull(resolver.insert(collection, ContentValues(values).apply {
            put("_display_name", "pureblack-ui-test-third.flac")
        }))
        try {
            for ((item, asset) in listOf(uri to "01-orbit.flac", second to "02-blue-hour.flac", third to "03-reprise.flac")) {
                val bytes = inst.context.assets.open(asset).use { it.readBytes() }
                val name = "Afterlight".toByteArray()
                val offset = (0..bytes.size - name.size).first { p -> name.indices.all { bytes[p + it] == name[it] } }
                "Test Orbit".toByteArray().copyInto(bytes, offset)
                requireNotNull(resolver.openOutputStream(item)).use { it.write(bytes) }
                resolver.update(item, ContentValues().apply { put("is_pending", 0) }, null, null)
            }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                compose.waitUntil(10000) { compose.onAllNodesWithTag("library-pages").fetchSemanticsNodes().isNotEmpty() }
                val dao = (ctx.applicationContext as StudioApp).dao
                val mix = studio.pureblack.library.Mix(name = "Mix Orbit")
                kotlinx.coroutines.runBlocking {
                    dao.put(mix)
                    dao.append(mix.id, listOf(uri.toString(), second.toString()))
                }
                compose.waitUntil(12000) { kotlinx.coroutines.runBlocking { dao.tracks().any { it.uri == second.toString() } } }
                compose.onNodeWithText("Плейлисты").performClick()
                compose.onNodeWithText(mix.name).performClick()
                compose.onNodeWithContentDescription("Добавить треки").performClick()
                compose.onAllNodesWithContentDescription("Добавить Реприза").onFirst().performClick()
                compose.onNodeWithContentDescription("Назад").performClick()
                compose.onNodeWithText("Воспроизвести").performClick()
                compose.onNodeWithText("Пауза").performClick()
                compose.onNodeWithText("Продолжить").performClick()
                compose.onNodeWithContentDescription("Назад").performClick()
                compose.onNodeWithText("Настройки").performClick()
                compose.onNodeWithText("by weer").assertIsDisplayed()
                compose.onNodeWithText("Версия ${BuildConfig.VERSION_NAME}").assertIsDisplayed()
                compose.onNode(hasText("Библиотека") and hasClickAction()).performClick()
                compose.onNodeWithText("Альбомы").performClick()
                compose.onNodeWithTag("library-pages").performTouchInput { swipeLeft() }
                compose.onNodeWithText("Исполнители").assertIsSelected()
                compose.onNodeWithTag("library-pages").performTouchInput { swipeRight() }
                compose.onNodeWithText("Альбомы").assertIsSelected()
                compose.onNodeWithContentDescription("Поиск").performClick()
                compose.onNode(hasSetTextAction()).performTextInput("Test Orbit")
                compose.waitUntil(20000) { compose.onAllNodes(hasText("Test Orbit") and !hasSetTextAction() and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText("Треки").performClick()
                compose.onNodeWithText("Ничего не найдено").assertExists()
                compose.onNodeWithText("Альбомы").performClick()
                compose.onAllNodes(hasText("Test Orbit") and !hasSetTextAction() and hasClickAction()).onFirst().performClick()
                compose.onNodeWithText("·  2026  ·  3").assertIsDisplayed()
                val credit = hasText("Mira Vale") and hasAnyAncestor(hasTestTag("album-tracks")) and hasClickAction()
                compose.onNode(credit).performClick()
                compose.onNodeWithText("Все треки").assertIsSelected()
                compose.onNodeWithText("Воспроизвести").assertIsDisplayed()
                compose.onNodeWithContentDescription("Перемешать треки исполнителя").assertIsDisplayed()
                val artistPages = compose.onNodeWithTag("artist-pages")
                val portrait = compose.onNodeWithTag("artist-portrait")
                val compact = compose.onNodeWithTag("artist-compact-controls")
                val artistName = compose.onNode(hasText("Mira Vale") and !hasAnyAncestor(hasTestTag("artist-pages")) and
                    !hasAnyAncestor(hasTestTag("mini-player")), useUnmergedTree = true)
                portrait.assertIsDisplayed()
                Assert.assertEquals(portrait.fetchSemanticsNode().boundsInRoot.left,
                    artistName.fetchSemanticsNode().boundsInRoot.left, 2f)
                artistPages.performTouchInput { swipeUp() }
                compact.assertIsDisplayed()
                portrait.assertDoesNotExist()
                artistName.assertIsDisplayed()
                val tabsRight = compose.onNodeWithText("Альбомы").fetchSemanticsNode().boundsInRoot.right
                val pageRight = artistPages.fetchSemanticsNode().boundsInRoot.right
                val buttons = compact.fetchSemanticsNode().boundsInRoot
                Assert.assertTrue(buttons.left > tabsRight && buttons.right < pageRight)
                Assert.assertEquals((tabsRight + pageRight) / 2f, buttons.center.x, buttons.width / 8f)
                compose.onNodeWithContentDescription("Воспроизвести").assertIsDisplayed()
                compose.onNodeWithText("Альбомы").performClick()
                compact.assertIsDisplayed()
                // The fixture fits in one grid row. Start both gestures below the cards.
                artistPages.performTouchInput {
                    swipe(start = percentOffset(.18f, .8f), end = percentOffset(.88f, .8f))
                }
                compose.onNodeWithText("Все треки").assertIsSelected()
                compose.onNodeWithText("Альбомы").performClick()
                artistPages.performTouchInput { swipeDown(startY = height * .64f, endY = height * .96f) }
                portrait.assertIsDisplayed()
                compact.assertDoesNotExist()
                compose.onNodeWithText("Test Orbit").performClick()
                compose.onNodeWithText("Воспроизвести").assertIsDisplayed()
                compose.onNodeWithContentDescription("Назад").performClick()
                compose.onNodeWithText("Альбомы").assertIsSelected()
                compose.onNodeWithContentDescription("Назад").performClick()
                lateinit var model: StudioModel
                scenario.onActivity { model = ViewModelProvider(it)[StudioModel::class.java] }
                fun waitForPlayback(check: (Playing) -> Boolean) = compose.waitUntil(5000) { check(model.playing.value) }
                // Exercise a library-sized queue with duplicate source URIs and distinct occurrences.
                val sample = model.tracks.value.first { it.uri == uri.toString() }
                scenario.onActivity { model.play(List(210) { sample }, 208) }
                waitForPlayback { it.items.size == 210 && it.index == 208 && it.running }
                val original = model.playing.value.items.map { it.mediaId }
                repeat(2) {
                    scenario.onActivity { model.shuffle() }
                    waitForPlayback { it.shuffled && it.index == 0 && it.items.size == 210 && it.current?.mediaId == original[208] }
                    scenario.onActivity { model.shuffle() }
                    waitForPlayback { !it.shuffled && it.index == 208 && it.items.map { item -> item.mediaId } == original }
                }
                compose.onNode(hasText(sample.artist) and hasAnyAncestor(hasTestTag("mini-player")), useUnmergedTree = true)
                    .performTouchInput { click() }
                val pages = compose.onNodeWithTag("player-pages")
                pages.performTouchInput {
                    down(percentOffset(.94f, .45f))
                    moveTo(percentOffset(.12f, .45f))
                }
                val queuePage = compose.onNodeWithTag("player-pages").fetchSemanticsNode().boundsInRoot
                val activeRow = compose.onNode(hasContentDescription("Текущий трек") and hasAnyAncestor(hasTestTag("player-pages")))
                Assert.assertEquals(queuePage.top, activeRow.fetchSemanticsNode().boundsInRoot.top, 2f)
                pages.performTouchInput { up() }
                compose.onNodeWithText("Очередь").assertIsSelected()
                pages.performTouchInput {
                    down(percentOffset(.5f, .35f))
                    moveTo(percentOffset(.5f, .55f), delayMillis = 200)
                }
                compose.onNodeWithTag("full-player").assertIsDisplayed()
                compose.onNode(hasText("208") and hasAnyAncestor(hasTestTag("player-pages"))).assertIsDisplayed()
                pages.performTouchInput { up() }
                compose.mainClock.advanceTimeBy(500)
                android.os.ParcelFileDescriptor.AutoCloseInputStream(
                    inst.uiAutomation.executeShellCommand("input keyevent KEYCODE_BACK")
                ).use { it.readBytes() }
                compose.waitUntil(5000) { compose.onAllNodesWithTag("mini-player").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithTag("mini-player").assertIsDisplayed()
                compose.onNodeWithTag("album-tracks").assertIsDisplayed()
                compose.onNodeWithText("Воспроизвести").assertExists()
                repeat(2) {
                    val oldIds = model.playing.value.items.map { it.mediaId }
                    compose.onNodeWithContentDescription("Перемешать альбом").performClick()
                    waitForPlayback { p -> p.shuffled && p.index == 0 && p.items.size == 3 && p.hasNext &&
                        p.items.none { it.mediaId in oldIds } && p.running }
                }
                compose.onNodeWithTag("mini-player").performClick()
                val next = compose.onNodeWithContentDescription("Следующий трек")
                val cover = compose.onNodeWithTag("full-player-cover")
                val slider = compose.onNodeWithContentDescription("Позиция воспроизведения")
                val initialCover = cover.fetchSemanticsNode().boundsInRoot
                val initialSlider = slider.fetchSemanticsNode().boundsInRoot
                cover.performTouchInput { swipeUp() }
                Assert.assertEquals(initialCover, cover.fetchSemanticsNode().boundsInRoot)
                Assert.assertEquals(initialSlider, slider.fetchSemanticsNode().boundsInRoot)
                val order = model.playing.value.items.map { it.mediaId }
                // Let ExoPlayer cross a real file boundary before using the on-screen Next button.
                scenario.onActivity { model.seek(requireNotNull(model.playing.value.duration) - 600L) }
                waitForPlayback { it.current?.mediaId == order[1] && it.running }
                next.assertIsEnabled().performClick()
                waitForPlayback { it.current?.mediaId == order[2] }
                Assert.assertEquals(initialCover, cover.fetchSemanticsNode().boundsInRoot)
                Assert.assertEquals(initialSlider, slider.fetchSemanticsNode().boundsInRoot)
                next.assertIsNotEnabled()
                compose.onNodeWithContentDescription("Перемешивание: включено").performClick()
                val albumOrder = listOf(uri, second, third).map { it.toString() }
                waitForPlayback { !it.shuffled && it.items.map { item -> item.sourceUri } == albumOrder }
                compose.onNodeWithContentDescription("Свернуть плеер").performClick()
                compose.onNodeWithTag("album-tracks").performScrollToNode(hasText("Реприза"))
                compose.onNode(hasText("Реприза") and hasAnyAncestor(hasTestTag("album-tracks"))).performClick()
                waitForPlayback { it.index == 2 && !it.shuffled }
                compose.onNodeWithTag("mini-player").performClick()
                next.assertIsNotEnabled()
                compose.onNodeWithText("Очередь").performClick()
                compose.onNodeWithTag("queue-tracks").performTouchInput {
                    swipeDown(startY = height * .20f, endY = height * .42f)
                }
                compose.onNodeWithTag("full-player").assertIsDisplayed()
                compose.onNode(hasText("2") and hasAnyAncestor(hasTestTag("queue-tracks"))).assertIsDisplayed()
                compose.onNodeWithText("Сейчас играет").performClick()
                val last = model.playing.value.current!!.mediaId
                compose.onNodeWithContentDescription("Перемешивание: выключено").performClick()
                waitForPlayback { it.shuffled && it.index == 0 && it.current?.mediaId == last && it.hasNext }
                next.assertIsEnabled().performClick()
                waitForPlayback { it.index == 1 && it.current?.mediaId != last }
                compose.onNodeWithContentDescription("Свернуть плеер").performClick()
                compose.onNodeWithTag("album-tracks").performScrollToIndex(0)
                val selectedEntry = model.playing.value.current!!.mediaId
                compose.onNodeWithText("Пауза").performClick()
                waitForPlayback { !it.showPause && it.current?.mediaId == selectedEntry }
                compose.onNodeWithText("Продолжить").performClick()
                waitForPlayback { it.running && it.current?.mediaId == selectedEntry }
                val orbitRow = hasText("Orbit") and hasAnyAncestor(hasTestTag("album-tracks"))
                compose.onNodeWithTag("album-tracks").performScrollToNode(orbitRow)
                compose.onNode(orbitRow).performClick()
                waitForPlayback { !it.shuffled && it.index == 0 }
                compose.waitUntil(12000) { compose.onAllNodesWithContentDescription("Пауза").fetchSemanticsNodes().isNotEmpty() }
                val mini = compose.onNodeWithTag("mini-player")
                val inPlayer = hasAnyAncestor(hasTestTag("full-player"))
                mini.performTouchInput { swipeLeft() }
                compose.waitUntil(5000) { compose.onAllNodes(hasTestTag("mini-player") and hasText("Blue Hour")).fetchSemanticsNodes().isNotEmpty() }
                mini.performTouchInput { swipeRight() }
                mini.assert(hasText("Orbit"))
                compose.onNode(hasContentDescription("Текущий трек") and hasText("Orbit")).assertExists()

                val dock = compose.onNodeWithTag("player-dock")
                val dockBounds = dock.fetchSemanticsNode().boundsInRoot
                val start = mini.fetchSemanticsNode().boundsInRoot.center - dockBounds.topLeft
                dock.performTouchInput {
                    down(start)
                    moveBy(Offset(0f, -dockBounds.height * .42f))
                }
                val top = compose.onNodeWithTag("full-player").fetchSemanticsNode().boundsInRoot.top - dockBounds.top
                Assert.assertTrue("Sheet top during drag: $top", top in dockBounds.height * .18f..dockBounds.height * .78f)
                dock.performTouchInput { moveBy(Offset(0f, -dockBounds.height * .38f)); up() }
                compose.onNodeWithText("Сейчас играет").assertIsSelected()
                compose.onNodeWithTag("player-pages").performTouchInput { swipeLeft() }
                compose.onNodeWithText("Очередь").assertIsSelected()
                compose.onNode(hasContentDescription("Текущий трек") and inPlayer).assert(hasText("Orbit"))
                val page = compose.onNodeWithTag("player-pages")
                val numbered = compose.onNode(hasText("2") and inPlayer, useUnmergedTree = true)
                val initialBounds = numbered.fetchSemanticsNode().boundsInRoot
                Assert.assertTrue(initialBounds.left > page.fetchSemanticsNode().boundsInRoot.left)
                page.performTouchInput { down(percentOffset(.8f, .4f)); moveTo(percentOffset(.2f, .4f)) }
                Assert.assertEquals(initialBounds, numbered.fetchSemanticsNode().boundsInRoot)
                page.performTouchInput { up() }
                compose.onNodeWithTag("player-pages").performTouchInput { swipeRight() }
                compose.onNodeWithText("Сейчас играет").assertIsSelected()
                compose.onNode(hasContentDescription("Действия") and inPlayer).performClick()
                compose.onNodeWithText("Добавить в очередь").assertExists()
                inst.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                compose.onNode(hasText("FLAC · 24 bit · 96 kHz") and inPlayer and hasClickAction()).performClick()
                compose.onNodeWithText("Устройство вывода").assertExists()
                compose.onNodeWithText("Альбом").assertExists()
                compose.onNodeWithText("Текущий аудиопоток").assertExists()
                compose.onNodeWithContentDescription("Закрыть сведения").performClick()
                val seek = compose.onNodeWithContentDescription("Позиция воспроизведения")
                val trackTop = seek.fetchSemanticsNode().boundsInRoot.top
                seek.performTouchInput { click(percentOffset(.28f, .5f)) }
                Assert.assertEquals(trackTop, seek.fetchSemanticsNode().boundsInRoot.top, 1f)
                compose.onNode(hasContentDescription("Пауза") and inPlayer).performClick()
                compose.onNodeWithTag("full-player").performTouchInput {
                    swipe(start = percentOffset(.5f, .2f), end = percentOffset(.5f, .94f), durationMillis = 230)
                }
                compose.waitUntil(5000) { compose.onAllNodesWithTag("mini-player").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithTag("mini-player").assertIsDisplayed().performClick()
                compose.onNodeWithText("Сейчас играет").assertIsDisplayed()
                scenario.recreate()
                compose.waitUntil(5000) { compose.onAllNodesWithText("Очередь").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText("Очередь").performClick()
                compose.onNode(hasText("Orbit") and inPlayer).assertExists()
                fun requestDelete() {
                    compose.onAllNodes(hasContentDescription("Действия") and inPlayer).onFirst().performClick()
                    compose.onNodeWithText("Удалить с устройства").performClick()
                }
                requestDelete()
                compose.onNodeWithText("Отмена").performClick()
                requireNotNull(resolver.openInputStream(uri)).use { Assert.assertEquals('f'.code, it.read()) }
                requestDelete()
                compose.onNodeWithText("Удалить файл").performClick()
                val app = ctx.applicationContext as StudioApp
                compose.waitUntil(8000) { kotlinx.coroutines.runBlocking {
                    app.dao.tracks().none { it.uri == uri.toString() } && app.dao.queue().none { it.uri == uri.toString() }
                } }
                Assert.assertTrue(resolver.query(uri, arrayOf("_id"), null, null, null)?.use { it.count == 0 } != false)
            }
        } finally { listOf(uri, second, third).forEach { runCatching { resolver.delete(it, null, null) } } }
    }
}

