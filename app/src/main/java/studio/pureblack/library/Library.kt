package studio.pureblack.library

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever as Metadata
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.security.MessageDigest

val audioPermission: String get() = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
fun Context.hasAudio() = ContextCompat.checkSelfPermission(this, audioPermission) == PackageManager.PERMISSION_GRANTED

private inline fun <T> Context.metadata(uri: Uri, block: (Metadata) -> T): T {
    val reader = Metadata()
    return try { reader.setDataSource(this, uri); block(reader) } finally { reader.release() }
}

class Artwork(private val context: Context) {
    private val dir = File(context.cacheDir, "covers")
    fun file(key: String) = File(dir, key)
    @Synchronized fun store(bytes: ByteArray): String? {
        val key = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) } + ".jpg"
        dir.mkdirs()
        val target = file(key)
        if (target.exists()) { target.setLastModified(System.currentTimeMillis()); return key }
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth !in 1..32768 || options.outHeight !in 1..32768) return null
        var sample = 1
        while (maxOf(options.outWidth, options.outHeight) / sample > 1024) sample *= 2
        options.inJustDecodeBounds = false
        options.inSampleSize = sample
        val image = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
        val temp = File.createTempFile("cover", ".part", dir)
        try {
            check(temp.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 90, it) })
            check(temp.renameTo(target))
        } finally { image.recycle(); temp.delete() }
        val cached = dir.listFiles().orEmpty()
        var size = cached.sumOf { it.length() }
        if (size <= 64L * 1024 * 1024) return key
        for (old in cached.sortedBy { it.lastModified() }) {
            if (size <= 64L * 1024 * 1024) break
            val count = old.length()
            if (old.delete()) size -= count
        }
        return key
    }
    fun coverMatcher(): (Track, Track) -> Boolean {
        val thumbnails = mutableMapOf<String, IntArray?>()
        fun thumbnail(track: Track): IntArray? {
            val key = track.art ?: return null
            return thumbnails.getOrPut(key) {
                val file = resolve(track) ?: return@getOrPut null
                val bitmap = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = 4 })
                    ?: return@getOrPut null
                val scaled = Bitmap.createScaledBitmap(bitmap, 16, 16, true)
                try {
                    IntArray(256).also { scaled.getPixels(it, 0, 16, 0, 0, 16, 16) }
                } finally {
                    if (scaled !== bitmap) scaled.recycle()
                    bitmap.recycle()
                }
            }
        }
        return compare@{ first, second ->
            if (first.art == second.art) return@compare true
            val left = thumbnail(first) ?: return@compare false
            val right = thumbnail(second) ?: return@compare false
            var difference = 0
            for (i in left.indices) {
                for (shift in 0..16 step 8) {
                    difference += kotlin.math.abs((left[i] shr shift and 255) - (right[i] shr shift and 255))
                }
            }
            difference <= left.size * 3 * 6
        }
    }
    fun resolve(t: Track): File? {
        val f = t.art?.let(::file) ?: return null
        if (!f.exists()) runCatching {
            val uri = Uri.parse(t.uri)
            val bytes = if (t.codec == "MP3") context.metadata(uri) { it.embeddedPicture }
                else context.contentResolver.openInputStream(uri)?.use { Flac.read(it).cover }
            bytes?.let(::store)
        }
        return f.takeIf { it.isFile }?.also { it.setLastModified(System.currentTimeMillis()) }
    }
}

data class ScanState(val busy: Boolean = false, val message: String? = null, val skipped: Int = 0)
private data class Candidate(val uri: Uri, val source: String, val stamp: String, val name: String, val added: Long,
    val title: String? = null, val artist: String? = null, val album: String? = null, val albumArtist: String? = null,
    val ms: Long? = null, val year: String? = null, val track: Int? = null, val genre: String? = null)

class Library(private val context: Context, private val dao: Catalog, private val covers: Artwork, private val scope: CoroutineScope) {
    private val resolver = context.contentResolver
    private val lock = Mutex()
    val state = MutableStateFlow(ScanState())
    private var pending: Job? = null
    private var observing = false
    private var previousAccess: Boolean? = null
    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            pending?.cancel()
            pending = scope.launch { delay(650); refresh() }
        }
    }
    fun observe() {
        val granted = context.hasAudio()
        val needsScan = previousAccess != granted || (granted && !observing)
        previousAccess = granted
        if (granted && !observing) {
            observing = runCatching { resolver.registerContentObserver(Uri.parse("content://media"), true, observer) }.isSuccess
        } else if (!granted && observing) {
            resolver.unregisterContentObserver(observer); observing = false
        }
        if (needsScan) refresh() else scope.launch(Dispatchers.IO) {
            lock.withLock {
                val changes = dao.documents().mapNotNull { doc -> documentStatus(doc).takeIf { it != doc } }
                if (changes.isNotEmpty()) dao.save(changes)
            }
        }
    }
    private fun documentStatus(doc: Track): Track {
        val readable = runCatching { resolver.openFileDescriptor(Uri.parse(doc.uri), "r")?.use { true } == true }.getOrDefault(false)
        return if (readable == doc.available) doc else doc.copy(available = readable)
    }
    fun refresh() = scope.launch(Dispatchers.IO) {
        lock.withLock {
            state.value = state.value.copy(busy = true, message = null)
            try {
                val old = dao.tracks().associateBy { it.uri }
                val found = mutableMapOf<String, Track>()
                var skipped = 0
                var failedVolume = false
                if (context.hasAudio()) {
                    val volumes = if (Build.VERSION.SDK_INT >= 29) MediaStore.getExternalVolumeNames(context) else setOf("external")
                    volumes.forEach { volume ->
                        runCatching { candidates(volume).forEach { c ->
                            val previous = old[c.uri.toString()]
                            val item = if (previous != null && previous.available && previous.stamp == c.stamp) previous
                                else runCatching { read(c) }.getOrNull()
                            if (item == null) skipped++ else found[item.uri] = item
                        } }.onFailure { failedVolume = true }
                    }
                }
                for (doc in old.values.filter { it.source == "document" }) {
                    found[doc.uri] = documentStatus(doc)
                }
                val regrouped = regroupAlbumCredits(found.values.filter(Track::available), covers.coverMatcher())
                regrouped.forEach { found[it.uri] = it }
                val changes = old.values.filter { it.available && it.uri !in found }.map { it.copy(available = false) } +
                    found.values.filter { it != old[it.uri] }
                val indexed = old + changes.associateBy(Track::uri)
                val aliases = movedTrackAliases(indexed.values)
                if (changes.isNotEmpty() || aliases.isNotEmpty()) dao.saveScan(changes, regrouped, old, aliases)
                state.value = ScanState(message = if (failedVolume) "Часть библиотеки временно недоступна" else null, skipped = skipped)
            } catch (e: Exception) {
                state.value = ScanState(message = "Не удалось прочитать каталог: ${e.localizedMessage.orEmpty()}")
            }
        }
    }
    suspend fun forgetDeleted(uris: List<String>) = withContext(Dispatchers.IO) {
        lock.withLock { dao.purgeFiles(uris) }
    }
    suspend fun document(uri: Uri): Track = withContext(Dispatchers.IO) {
        lock.withLock {
            require(uri.scheme == "content")
            val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            } ?: "Аудиофайл.flac"
            val c = Candidate(uri, "document", "", name, System.currentTimeMillis() / 1000)
            val track = read(c)
            val previous = dao.tracks().filter { it.album.trim().equals(track.album.trim(), ignoreCase = true) }
                .associateBy(Track::uri)
            val regrouped = regroupAlbumCredits((previous + (track.uri to track)).values.filter(Track::available), covers.coverMatcher())
            val saved = regrouped.firstOrNull { it.uri == track.uri } ?: track
            dao.saveAlbumGroups(regrouped.filter { it.uri != track.uri } + saved, regrouped, previous)
            saved
        }
    }
    private fun candidates(volume: String): List<Candidate> {
        val base = MediaStore.Audio.Media.getContentUri(volume)
        val columns = mutableListOf("_id", "_display_name", "_size", "date_modified", "date_added", "title", "artist", "album", "duration", "year", "track")
        if (Build.VERSION.SDK_INT >= 30) columns += listOf("album_artist", "genre", "generation_modified")
        return requireNotNull(resolver.query(base, columns.toTypedArray(), "(mime_type LIKE ? OR _display_name LIKE ? OR mime_type = ? OR _display_name LIKE ?)",
            arrayOf("%flac%", "%.flac", "audio/mpeg", "%.mp3"), null)).use { cursor ->
            fun field(key: String): String? = cursor.getColumnIndex(key).takeIf { it >= 0 }?.let { cursor.getString(it) }
                ?.takeIf { it.isNotBlank() && it != "<unknown>" }
            buildList {
                while (cursor.moveToNext()) add(Candidate(ContentUris.withAppendedId(base, cursor.getLong(0)), volume,
                    "${field("_size")}:${field("date_modified")}:${field("generation_modified")}", field("_display_name") ?: "Аудиофайл",
                    field("date_added")?.toLongOrNull() ?: 0, field("title"), field("artist"), field("album"), field("album_artist"),
                    field("duration")?.toLongOrNull(), field("year"), field("track")?.toIntOrNull(), field("genre")))
            }
        }
    }
    private fun readMp3(c: Candidate): Track {
        val extractor = MediaExtractor()
        val format = try {
            extractor.setDataSource(context, c.uri, null)
            (0 until extractor.trackCount).map(extractor::getTrackFormat)
                .first { it.getString(MediaFormat.KEY_MIME) == "audio/mpeg" }
        } finally { extractor.release() }
        return context.metadata(c.uri) { reader ->
            fun tag(key: Int) = reader.extractMetadata(key)?.takeIf { it.isNotBlank() }
            val artist = tag(Metadata.METADATA_KEY_ARTIST) ?: c.artist ?: "Неизвестный исполнитель"
            val album = tag(Metadata.METADATA_KEY_ALBUM) ?: c.album ?: "Без альбома"
            val aa = tag(Metadata.METADATA_KEY_ALBUMARTIST) ?: c.albumArtist ?: artist
            Track(c.uri.toString(), c.source, c.stamp, c.added,
                tag(Metadata.METADATA_KEY_TITLE) ?: c.title ?: c.name.substringBeforeLast('.'), artist,
                album, aa, albumId(album, aa), tag(Metadata.METADATA_KEY_YEAR) ?: c.year,
                tag(Metadata.METADATA_KEY_GENRE) ?: c.genre, ordinal(tag(Metadata.METADATA_KEY_DISC_NUMBER)),
                ordinal(tag(Metadata.METADATA_KEY_CD_TRACK_NUMBER)), tag(Metadata.METADATA_KEY_DURATION)?.toLongOrNull() ?: c.ms,
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE), null, format.getInteger(MediaFormat.KEY_CHANNEL_COUNT),
                reader.embeddedPicture?.let(covers::store), codec = "MP3")
        }
    }
    private fun read(c: Candidate): Track {
        val info = requireNotNull(resolver.openInputStream(c.uri)).buffered().use { input ->
            input.mark(4)
            val flac = java.io.DataInputStream(input).readInt() == 0x664c6143
            input.reset()
            if (flac) Flac.read(input) else null
        } ?: return readMp3(c)
        val t = info.tags
        val artist = t["ARTIST"] ?: c.artist ?: "Неизвестный исполнитель"
        val aa = t["ALBUMARTIST"] ?: t["ALBUM ARTIST"] ?: if (t["COMPILATION"] == "1") "Разные исполнители" else c.albumArtist ?: artist
        val album = t["ALBUM"] ?: c.album ?: "Без альбома"
        val year = (t["DATE"] ?: c.year)?.take(4)?.takeIf { it.toIntOrNull() in 1000..9999 }
        val art = info.cover?.let { runCatching { covers.store(it) }.getOrNull() }
        return Track(c.uri.toString(), c.source, c.stamp, c.added, t["TITLE"] ?: c.title ?: c.name.substringBeforeLast('.'), artist,
            album, aa, albumId(album, aa), year, t["GENRE"] ?: c.genre, ordinal(t["DISCNUMBER"]) ?: c.track?.div(1000)?.takeIf { it > 0 },
            ordinal(t["TRACKNUMBER"]) ?: c.track?.rem(1000)?.takeIf { it > 0 },
            if (info.samples > 0) info.samples * 1000 / info.rate else c.ms?.takeIf { it > 0 }, info.rate, info.bits, info.channels, art, samples = info.samples.takeIf { it > 0 })
    }
}

