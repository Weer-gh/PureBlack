package studio.pureblack

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.*
import studio.pureblack.library.*
import studio.pureblack.playback.sourceUri
import studio.pureblack.ui.*

class MainActivity : ComponentActivity() {
    private val model by viewModels<StudioModel>()
    private var access by mutableStateOf(false)
    override fun onResume() {
        super.onResume()
        access = hasAudio()
        (application as StudioApp).library.observe()
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(androidx.activity.SystemBarStyle.dark(android.graphics.Color.BLACK),
            androidx.activity.SystemBarStyle.dark(android.graphics.Color.BLACK))
        val pickerAvailable = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*").resolveActivity(packageManager) != null
        setContent {
            val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                access = hasAudio(); model.studio.library.observe()
            }
            val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null) {
                    persistDocumentAccess(contentResolver, uri)
                    model.document(uri)
                }
            }
            MaterialTheme(colorScheme = BlackTheme) {
                TrackDeletionHost { Studio(model, access, {
                    if (!access && getPreferences(MODE_PRIVATE).getBoolean("asked", false) && !shouldShowRequestPermissionRationale(audioPermission)) {
                        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                    } else {
                        getPreferences(MODE_PRIVATE).edit().putBoolean("asked", true).apply()
                        request.launch(audioPermission)
                    }
                }, if (pickerAvailable) ({
                    try { open.launch(arrayOf("audio/*", "application/octet-stream", "application/flac")) }
                    catch (_: android.content.ActivityNotFoundException) { model.notice.value = localized("System file picker unavailable", "Системный проводник недоступен") }
                }) else null) }
            }
        }
    }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun Studio(m: StudioModel, access: Boolean, grant: () -> Unit, open: (() -> Unit)?) {
    val nav = rememberNavController()
    val tracks by m.tracks.collectAsStateWithLifecycle()
    val stars by m.stars.collectAsStateWithLifecycle()
    val playing by m.playing.collectAsStateWithLifecycle()
    val byUri = remember(tracks) { tracks.associateBy(Track::uri) }
    val artistIndex by produceState(remember { ArtistIndex(emptyList()) }, tracks) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { ArtistIndex(tracks) }
    }
    val current = byUri[playing.current?.sourceUri]
    val back by nav.currentBackStackEntryAsState()
    val dest = back?.destination?.route
    var adding by remember { mutableStateOf<List<Track>?>(null) }
    val notice by m.notice.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(notice) { notice?.let { snack.showSnackbar(it); m.notice.value = null } }
    val home = remember { homeTabs.map { it.first } }
    fun openArtist(key: String) { nav.navigate("artist/${Uri.encode(key)}") { launchSingleTop = true } }
    fun tab(route: String) {
        nav.navigate(route) { popUpTo(nav.graph.startDestinationId) { saveState = true }; launchSingleTop = true; restoreState = true }
    }
    val actions: (List<Track>) -> List<Pair<String, () -> Unit>> = { items ->
        listOf(localized("Play next", "Играть следующим") to { m.enqueue(items, true) }, localized("Add to queue", "Добавить в очередь") to { m.enqueue(items) },
            localized("Add to playlist", "В плейлист") to { adding = items })
    }
    CompositionLocalProvider(LocalArtistIndex provides artistIndex, LocalOpenArtist provides ::openArtist, LocalPlayingMark provides PlayingMark(current?.uri, playing.running)) {
        Surface(Modifier.fillMaxSize(), color = Ink) {
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))) {
                PlayerDock(current, dest in home,
                    mini = { openPlayer -> current?.let { MiniPlayer(m, playing, it, byUri, openPlayer) } },
                    player = { close, pages ->
                        CompositionLocalProvider(LocalOpenArtist provides { key -> close(); openArtist(key) }) {
                            PlayerScreen(m, playing, byUri, stars, close, actions, pages) { id ->
                                close()
                                nav.navigate("album/$id") { launchSingleTop = true }
                            }
                        }
                    },
                    navigation = { BottomTabs(dest, ::tab) }) { pad ->
                    NavHost(nav, "library", Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad).imePadding(),
                        enterTransition = {
                            val from = home.indexOf(initialState.destination.route)
                            val to = home.indexOf(targetState.destination.route)
                            val direction = if (to in 0 until from) -1 else 1
                            fadeIn(tween(180)) + slideInHorizontally(tween(210)) { direction * it / 18 }
                        },
                        exitTransition = { fadeOut(tween(110)) },
                        popEnterTransition = { fadeIn(tween(160)) + slideInHorizontally(tween(190)) { -it / 20 } },
                        popExitTransition = { fadeOut(tween(120)) + slideOutHorizontally(tween(160)) { it / 18 } }) {
                        composable("library") { LibraryScreen(m, tracks, access, grant, open, { nav.navigate("album/$it") }, actions, artistIndex, ::openArtist) }
                        composable("album/{id}") { entry ->
                            val id = entry.arguments?.getString("id").orEmpty()
                            val albumTracks = remember(tracks, id) { tracks.filter { it.albumId == id }.sortedWith(discOrder) }
                            AlbumScreen(m, albumTracks, stars, current, { nav.popBackStack() }, actions, artistIndex, ::openArtist)
                        }
                        composable("artist/{key}") { entry ->
                            ArtistScreen(m, artistIndex.artists[entry.arguments?.getString("key")], tracks,
                                { nav.popBackStack() }, { nav.navigate("album/$it") }, actions)
                        }
                        composable("mixes") { Mixes(m, { nav.navigate("mix/$it") }) }
                        composable("mix/{id}") { entry ->
                            Playlist(m, entry.arguments?.getString("id").orEmpty(), byUri, stars, { nav.popBackStack() }, actions)
                        }
                        composable("settings") { SettingsScreen(m, access, grant, open) }
                    }
                }
                SnackbarHost(snack, Modifier.align(Alignment.BottomCenter))
            }
            adding?.let { AddToMix(m, it) { adding = null } }
        }
    }
}
