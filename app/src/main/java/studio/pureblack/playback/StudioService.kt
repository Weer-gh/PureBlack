package studio.pureblack.playback

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.*
import androidx.media3.session.*
import androidx.media3.exoplayer.ExoPlayer
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import studio.pureblack.*
import studio.pureblack.library.*
import java.io.File
import java.util.UUID

const val SHUFFLE = "studio.pureblack.SHUFFLE"
const val SHUFFLED = "shuffled"
private const val SHUFFLE_ALBUM = "shuffleAlbum"
fun Track.item(coverDir: File, entry: String = UUID.randomUUID().toString(), shuffleAlbum: Boolean = false, collection: String? = null): MediaItem {
    val data = Bundle().apply { putString("uri", uri); putString("collection", collection) }
    val meta = MediaMetadata.Builder().setTitle(title).setArtist(artist).setAlbumTitle(album)
        .setArtworkUri(art?.let { Uri.fromFile(File(coverDir, it)) }).setExtras(data).build()
    val item = MediaItem.Builder().setMediaId(entry).setUri(uri).setMimeType(if (codec == "MP3") "audio/mpeg" else "audio/flac").setMediaMetadata(meta)
    if (shuffleAlbum) item.setRequestMetadata(MediaItem.RequestMetadata.Builder()
        .setExtras(Bundle().apply { putBoolean(SHUFFLE_ALBUM, true) }).build())
    return item.build()
}
val MediaItem.sourceUri: String get() = mediaMetadata.extras?.getString("uri").orEmpty()
val MediaItem.collection: String? get() = mediaMetadata.extras?.getString("collection")
fun restoreIndex(rows: List<QueueEntry>, current: String?) = rows.indexOfFirst { it.id == current }.coerceAtLeast(0)
fun restoredOrder(active: List<String>, original: List<String>): List<String> {
    val keep = active.toHashSet()
    val before = original.filter { it in keep }
    val known = before.toHashSet()
    return before + active.filterNot { it in known }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class StudioService : MediaSessionService() {
    private val app get() = application as StudioApp
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var player: ExoPlayer
    private lateinit var session: MediaSession
    private lateinit var route: Route
    private var catalog: Map<String, Track> = emptyMap()
    private var shuffled = false
    private var original = emptyList<String>()
    private val writes = Channel<Pair<List<QueueEntry>, Transport>>(Channel.CONFLATED)
    private var savedTimeline: Timeline? = null
    private var savedRows = emptyList<QueueEntry>()
    private var initialized = false
    private var writer: Job? = null
    override fun onCreate() {
        super.onCreate()
        app.ready.value = false
        route = Route(this) { player.pause() }
        player = ExoPlayer.Builder(this, route.renderers)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_LOCAL).build()
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, player).setSessionActivity(open).setCallback(Callback()).build()
        scope.launch {
            app.dao.observeTracks().collect { tracks ->
                val updated = tracks.associateBy(Track::uri)
                val deleted = catalog.keys - updated.keys
                catalog = updated
                val replacements = movedTrackAliases(tracks)
                if (replacements.isNotEmpty()) {
                    for (index in 0 until player.mediaItemCount) {
                        val item = player.getMediaItemAt(index)
                        val replacement = replacements[item.sourceUri] ?: continue
                        val position = player.currentPosition.takeIf { player.currentMediaItemIndex == index }
                        player.replaceMediaItem(index, replacement.item(File(cacheDir, "covers"), item.mediaId, collection = item.collection))
                        if (position != null) player.seekTo(index, position)
                    }
                }
                if (deleted.isNotEmpty()) {
                    for (index in player.mediaItemCount - 1 downTo 0) {
                        if (player.getMediaItemAt(index).sourceUri in deleted) player.removeMediaItem(index)
                    }
                }
            }
        }
        val priorWriter = lastWriter
        writer = app.scope.launch {
            priorWriter?.join()
            var last: List<QueueEntry>? = null
            for ((rows, state) in writes) {
                if (rows == last) app.dao.saveTransport(state) else app.dao.snapshot(rows, state)
                last = rows
            }
        }
        lastWriter = writer
        scope.launch {
            priorWriter?.join()
            val tracks = app.dao.tracks().associateBy(Track::uri)
            val replacements = movedTrackAliases(tracks.values)
            val rows = app.dao.queue().filter { it.uri in tracks }.map { row ->
                replacements[row.uri]?.let { row.copy(uri = it.uri) } ?: row
            }
            val state = app.dao.transport()
            if (rows.isNotEmpty()) {
                player.setMediaItems(rows.map { tracks.getValue(it.uri).item(File(cacheDir, "covers"), it.id, collection = it.collection) },
                    restoreIndex(rows, state?.entry), state?.position ?: 0L)
                player.repeatMode = state?.repeat ?: Player.REPEAT_MODE_OFF
                shuffled = state?.shuffle ?: false
                original = state?.baseOrder.orEmpty().split(',').filter(String::isNotEmpty)
                publishShuffle()
                player.prepare()
            }
            initialized = true
            app.ready.value = true
            player.addListener(object : Player.Listener {
                override fun onEvents(p: Player, events: Player.Events) { save(); updateOutput() }
            })
            var ticks = 0
            while (isActive) {
                delay(500)
                updateOutput()
                if (++ticks % 10 == 0 && player.isPlaying) save()
            }
        }
    }
    private fun updateOutput() {
        app.output.value = route.update(player.isPlaying, catalog[player.currentMediaItem?.sourceUri])
    }
    private fun save() {
        if (!initialized) return
        val timeline = player.currentTimeline
        if (savedTimeline !== timeline) {
            savedTimeline = timeline
            savedRows = (0 until player.mediaItemCount).map { i ->
                val item = player.getMediaItemAt(i)
                QueueEntry(item.mediaId, item.sourceUri, i, item.collection)
            }
        }
        writes.trySend(savedRows to Transport(entry = player.currentMediaItem?.mediaId, position = player.currentPosition.coerceAtLeast(0),
            repeat = player.repeatMode, shuffle = shuffled, baseOrder = original.joinToString(",")))
    }
    private fun publishShuffle() { session.setSessionExtras(Bundle().apply { putBoolean(SHUFFLED, shuffled) }) }
    private fun toggleShuffle() {
        val ids = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }
        if (ids.isEmpty()) return
        val order = if (!shuffled) {
            original = ids
            val current = player.currentMediaItemIndex
            listOf(ids[current]) + ids.filterIndexed { i, _ -> i != current }.shuffled()
        } else restoredOrder(ids, original)
        // Leave the playing MediaSource attached while replacing both sides in batches.
        val current = player.currentMediaItemIndex
        val byId = (0 until player.mediaItemCount).associate { index ->
            val item = player.getMediaItemAt(index)
            item.mediaId to item
        }
        val pivot = order.indexOf(ids[current])
        val reordered = order.map(byId::getValue)
        if (current + 1 < ids.size) player.removeMediaItems(current + 1, ids.size)
        if (current > 0) player.removeMediaItems(0, current)
        if (pivot > 0) player.addMediaItems(0, reordered.subList(0, pivot))
        if (pivot + 1 < reordered.size) player.addMediaItems(reordered.subList(pivot + 1, reordered.size))
        shuffled = !shuffled
        if (!shuffled) original = emptyList()
        publishShuffle(); save()
    }
    private inner class Callback : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            val own = controller.uid == android.os.Process.myUid()
            if (!own && !controller.isTrusted) return MediaSession.ConnectionResult.reject()
            val commands = if (own) MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
                .remove(Player.COMMAND_SET_SHUFFLE_MODE).build() else Player.Commands.Builder().addAll(
                Player.COMMAND_PLAY_PAUSE, Player.COMMAND_PREPARE, Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_METADATA,
                Player.COMMAND_GET_TIMELINE, Player.COMMAND_STOP).build()
            val extra = SessionCommands.Builder().apply { if (own) add(SessionCommand(SHUFFLE, Bundle.EMPTY)) }.build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session).setAvailablePlayerCommands(commands)
                .setAvailableSessionCommands(extra).build()
        }
        override fun onCustomCommand(session: MediaSession, controller: MediaSession.ControllerInfo, command: SessionCommand, args: Bundle): ListenableFuture<SessionResult> {
            if (command.customAction != SHUFFLE || controller.uid != android.os.Process.myUid())
                return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
            toggleShuffle()
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
        override fun onSetMediaItems(session: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: List<MediaItem>,
                                     startIndex: Int, startPositionMs: Long): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val items = resolveItems(mediaItems)
            shuffled = items.firstOrNull()?.requestMetadata?.extras?.getBoolean(SHUFFLE_ALBUM) == true
            original = if (shuffled) items.map { it.mediaId } else emptyList()
            publishShuffle()
            val result = if (shuffled) MediaSession.MediaItemsWithStartPosition(items.shuffled(), 0, 0L)
                else MediaSession.MediaItemsWithStartPosition(items, startIndex, startPositionMs)
            return Futures.immediateFuture(result)
        }
        override fun onAddMediaItems(session: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: List<MediaItem>): ListenableFuture<List<MediaItem>> =
            Futures.immediateFuture(resolveItems(mediaItems))

        private fun resolveItems(items: List<MediaItem>) = items.filter { Uri.parse(it.sourceUri).scheme == "content" }
            .map { it.buildUpon().setUri(it.sourceUri).build() }
    }
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session
    override fun onDestroy() {
        save(); writes.close(); app.ready.value = false
        scope.cancel(); route.close(); app.output.value = OutputState()
        session.release(); player.release()
        super.onDestroy()
    }
    companion object { private var lastWriter: Job? = null }
}

