package studio.pureblack

import androidx.room.withTransaction
import android.app.Application
import android.content.ComponentName
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.*
import androidx.media3.session.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import studio.pureblack.library.*
import studio.pureblack.playback.*
import java.io.File

data class Playing(val items: List<MediaItem> = emptyList(), val index: Int = -1, val running: Boolean = false,
    val state: Int = Player.STATE_IDLE, val duration: Long? = null, val seekable: Boolean = false,
    val repeat: Int = Player.REPEAT_MODE_OFF, val shuffled: Boolean = false, val error: String? = null, val showPause: Boolean = false,
    val hasNext: Boolean = false) {
    val current get() = items.getOrNull(index)
}
class StudioModel(val studio: StudioApp) : AndroidViewModel(studio) {
    // AndroidViewModelFactory looks up the Application constructor.
    constructor(application: Application) : this(application as StudioApp)
    private fun <T> Flow<T>.live(initial: T) = stateIn(viewModelScope, SharingStarted.Eagerly, initial)
    val tracks = studio.dao.observeTracks().map { rows ->
        val aliases = movedTrackAliases(rows)
        rows.filterNot { it.uri in aliases }
    }.live(emptyList())
    val stars = studio.dao.stars().map { list -> list.map(Star::key).toSet() }.live(emptySet())
    val mixes = studio.dao.mixes().live(emptyList())
    val entries = studio.dao.entries().live(emptyList())
    val sort = studio.settings.data.map { it[stringPreferencesKey("sort")] ?: "Название" }.live("Название")
    val category: StateFlow<String?> = studio.settings.data.map { it[stringPreferencesKey("category")] ?: "Альбомы" }.live(null)
    val notice = MutableStateFlow<String?>(null)
    val playing = MutableStateFlow(Playing())
    val position = MutableStateFlow(0L)
    private var control: MediaController? = null
    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            update(refreshQueue = events.contains(Player.EVENT_TIMELINE_CHANGED))
            if (events.contains(Player.EVENT_PLAYER_ERROR)) playing.value.error?.let { notice.value = it }
        }
    }
    private val future = MediaController.Builder(studio, SessionToken(studio, ComponentName(studio, StudioService::class.java)))
        .setListener(object : MediaController.Listener {
            override fun onExtrasChanged(controller: MediaController, extras: Bundle) { update(refreshQueue = false) }
        }).buildAsync()
    init {
        future.addListener({
            runCatching { future.get() }.onSuccess {
                control = it; it.addListener(listener); update()
            }.onFailure { notice.value = localized("Could not connect to the playback service", "Не удалось подключиться к сервису воспроизведения") }
        }, ContextCompat.getMainExecutor(studio))
        viewModelScope.launch {
            while (isActive) { position.value = control?.currentPosition?.coerceAtLeast(0) ?: 0L; delay(300) }
        }
    }
    private fun update(refreshQueue: Boolean = true) {
        val p = control ?: return
        val error = p.playerError?.let { when (it.errorCode) {
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND, PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> localized("File access denied", "Нет доступа к файлу")
            PlaybackException.ERROR_CODE_DECODING_FAILED, PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED -> localized("Could not decode audio", "Не удалось декодировать аудио")
            else -> localized("Playback error · ${it.errorCodeName}", "Ошибка воспроизведения · ${it.errorCodeName}")
        } }
        val items = if (refreshQueue) (0 until p.mediaItemCount).map(p::getMediaItemAt) else playing.value.items
        playing.value = Playing(items, p.currentMediaItemIndex, p.isPlaying,
            p.playbackState, p.duration.takeIf { it > 0 }, p.isCurrentMediaItemSeekable, p.repeatMode,
            p.sessionExtras.getBoolean(SHUFFLED), error, p.playWhenReady && p.playbackState != Player.STATE_ENDED && error == null,
            p.hasNextMediaItem())
        position.value = p.currentPosition.coerceAtLeast(0)
    }
    private fun player(action: (MediaController) -> Unit) {
        val p = control
        if (p == null || !studio.ready.value) notice.value = localized("Starting playback service", "Сервис воспроизведения загружается") else action(p)
    }
    fun play(list: List<Track>, index: Int = 0, random: Boolean = false, collection: String? = null) {
        if (list.isEmpty() || index !in list.indices) return
        player { p ->
            val coverDir = File(studio.cacheDir, "covers")
            val items = list.mapIndexed { i, track -> track.item(coverDir, shuffleAlbum = random && i == 0, collection = collection) }
            p.setMediaItems(items, index, 0)
            p.prepare(); p.play()
        }
    }
    fun enqueue(list: List<Track>, next: Boolean = false) = player { p ->
        val at = if (next && p.mediaItemCount > 0) p.currentMediaItemIndex + 1 else p.mediaItemCount
        p.addMediaItems(at, list.map { it.item(File(studio.cacheDir, "covers")) })
        notice.value = if (next) localized("Playing next", "Добавлено после текущего трека") else localized("Added to queue", "Добавлено в очередь")
    }
    fun toggle() = player { p ->
        if (p.playWhenReady && p.playbackState != Player.STATE_ENDED && p.playerError == null) p.pause() else {
            if (p.playbackState == Player.STATE_ENDED) p.seekToDefaultPosition()
            if (p.playbackState == Player.STATE_IDLE) p.prepare()
            p.play()
        }
    }
    fun seek(ms: Long) = player { it.seekTo(ms) }
    fun jump(index: Int) = player { if (index in 0 until it.mediaItemCount) { it.seekToDefaultPosition(index); it.prepare(); it.play() } }
    fun next() = player { if (it.hasNextMediaItem()) { it.seekToNextMediaItem(); if (it.playbackState == Player.STATE_IDLE) it.prepare(); it.play() } }
    fun skipFromMini(forward: Boolean) = player { p ->
        if (forward && p.hasNextMediaItem()) p.seekToNextMediaItem()
        else if (!forward && p.hasPreviousMediaItem()) p.seekToPreviousMediaItem()
        if (p.playbackState == Player.STATE_IDLE && p.currentMediaItem != null) p.prepare()
    }
    fun previous() = player { it.seekToPrevious() }
    fun repeat() = player { it.repeatMode = when(it.repeatMode) { Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL; Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE; else -> Player.REPEAT_MODE_OFF } }
    fun shuffle() = player { it.sendCustomCommand(SessionCommand(SHUFFLE, Bundle.EMPTY), Bundle.EMPTY) }
    fun remove(index: Int) = player { if (index in 0 until it.mediaItemCount) it.removeMediaItem(index) }
    fun move(from: Int, to: Int) = player { if (from in 0 until it.mediaItemCount && to in 0 until it.mediaItemCount) it.moveMediaItem(from, to) }
    fun favorite(key: String) = viewModelScope.launch { studio.dao.toggle(key) }
    fun preference(key: String, v: String) = viewModelScope.launch { studio.settings.edit { it[stringPreferencesKey(key)] = v } }
    fun mix(m: Mix) = viewModelScope.launch { studio.dao.put(m) }
    fun createWithTracks(m: Mix, tracks: List<Track>) = viewModelScope.launch {
        studio.db.withTransaction {
            studio.dao.put(m)
            studio.dao.append(m.id, tracks.map(Track::uri))
        }
    }
    fun delete(m: Mix) = viewModelScope.launch { studio.dao.delete(m) }
    fun append(m: Mix, items: List<Track>) = viewModelScope.launch {
        studio.dao.append(m.id, items.map { it.uri }); notice.value = localized("Added to “${m.name}”", "Добавлено в «${m.name}»")
    }
    fun addTrack(id: String, uri: String) = viewModelScope.launch { studio.dao.addOnce(id, uri) }
    fun move(e: MixEntry, delta: Int) = viewModelScope.launch { studio.dao.move(e.mixId, e.id, delta) }
    fun remove(e: MixEntry) = viewModelScope.launch { studio.dao.removeEntry(e.id) }
    fun document(uri: Uri) = viewModelScope.launch {
        runCatching { studio.library.document(uri) }.onSuccess { play(listOf(it)) }
            .onFailure { notice.value = localized("Could not open audio. Check the file and its permissions.", "Не удалось открыть аудио. Проверьте файл и доступ к нему.") }
    }
    override fun onCleared() { control?.removeListener(listener); MediaController.releaseFuture(future) }
}

