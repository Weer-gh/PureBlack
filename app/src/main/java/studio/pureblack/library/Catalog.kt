package studio.pureblack.library

import androidx.room.*
import kotlinx.coroutines.flow.Flow
import java.util.Locale
import java.util.UUID

@Entity(indices = [Index("albumId"), Index("artist"), Index("title"), Index("source")])
data class Track(@PrimaryKey val uri: String, val source: String, val stamp: String, val added: Long,
    val title: String, val artist: String, val album: String, val albumArtist: String, val albumId: String,
    val year: String?, val genre: String?, val disc: Int?, val number: Int?, val ms: Long?,
    val rate: Int?, val bits: Int?, val channels: Int?, val art: String?, val available: Boolean = true, val samples: Long? = null,
    @ColumnInfo(defaultValue = "'FLAC'") val codec: String = "FLAC")

fun albumId(title: String, artist: String): String {
    val normalized = listOf(title, artist).joinToString("\u0000") { it.trim().lowercase(Locale.ROOT) }
    return UUID.nameUUIDFromBytes(normalized.toByteArray()).toString()
}
private val creditWords = Regex("[^\\p{L}\\p{N}]+")

private fun albumCreditWords(credit: String): Set<String> =
    artistKey(credit).split(creditWords).filter(String::isNotBlank).toSet()

// Keep editions separate unless their credits, artwork and numbered positions agree.
internal fun regroupAlbumCredits(
    tracks: Collection<Track>,
    sameCover: (Track, Track) -> Boolean = { first, second -> first.art == second.art }
): List<Track> {
    val editions = tracks.groupBy { artistKey(it.album) }
    val changes = mutableListOf<Track>()
    for (edition in editions.values) {
        val groups = edition.groupBy { it.albumArtist.trim().lowercase(Locale.ROOT) }
        if (groups.size < 2) continue
        val ordered = groups.entries.sortedWith(compareByDescending<Map.Entry<String, List<Track>>> { it.value.size }
            .thenBy { it.key })
        val main = ordered.first()
        val mainTrack = main.value.first()
        val primaryWords = albumCreditWords(main.key)
        if (primaryWords.isEmpty()) continue
        val covers = main.value.filter { it.art != null }.distinctBy(Track::art)
        val cover = covers.firstOrNull() ?: continue
        if (covers.any { !sameCover(cover, it) }) continue
        val years = main.value.mapNotNull(Track::year).toMutableSet()
        if (years.size > 1) continue
        if (years.isEmpty() && edition.asSequence().filter { it.year != null && it.art != null && sameCover(cover, it) }
                .mapNotNull(Track::year).distinct().take(2).count() > 1) continue
        val slots = main.value.mapNotNull { track -> track.number?.let { (track.disc ?: 1) to it } }.toMutableSet()
        if (slots.size != main.value.size) continue
        val canonical = albumId(mainTrack.album, mainTrack.albumArtist)
        for ((guest, guestTracks) in ordered.drop(1)) {
            val guestWords = albumCreditWords(guest)
            if (guestWords.isEmpty() || (!guestWords.containsAll(primaryWords) && !primaryWords.containsAll(guestWords))) continue
            if (guestWords != primaryWords && (main.value.size < 2 || guestTracks.size == main.value.size)) continue
            val guestCovers = guestTracks.filter { it.art != null }.distinctBy(Track::art)
            if (guestCovers.isEmpty() || guestCovers.any { !sameCover(cover, it) }) continue
            val guestYears = guestTracks.mapNotNull(Track::year)
            if ((years + guestYears).size > 1) continue
            val guestSlots = guestTracks.mapNotNull { track -> track.number?.let { (track.disc ?: 1) to it } }.toSet()
            if (guestSlots.size != guestTracks.size || guestSlots.any { it in slots }) continue
            slots += guestSlots
            years += guestYears
            changes += guestTracks.filter { it.albumId != canonical }.map { it.copy(albumId = canonical) }
        }
    }
    return changes
}

private data class TrackIdentity(
    val title: String, val artist: String, val album: String, val albumArtist: String,
    val disc: Int, val number: Int?, val duration: Long, val samples: Long?,
    val codec: String, val rate: Int?, val bits: Int?, val channels: Int?
)

internal fun movedTrackAliases(tracks: Collection<Track>): Map<String, Track> {
    if (tracks.none { !it.available }) return emptyMap()
    fun identity(track: Track): TrackIdentity? {
        val duration = track.ms?.takeIf { it > 0 } ?: return null
        return TrackIdentity(artistKey(track.title), artistKey(artistDisplay(track.artist)),
            artistKey(track.album), artistKey(artistDisplay(track.albumArtist)), track.disc ?: 1,
            track.number, duration, track.samples, track.codec, track.rate, track.bits, track.channels)
    }
    val available = tracks.filter(Track::available).mapNotNull { track ->
        identity(track)?.let { it to track }
    }.groupBy({ it.first }, { it.second })
    return buildMap {
        for (track in tracks) {
            if (track.available) continue
            available[identity(track)]?.singleOrNull()?.let { put(track.uri, it) }
        }
    }
}

fun ordinal(value: String?) = value?.substringBefore('/')?.trim()?.toIntOrNull()?.takeIf { it > 0 }
val discOrder = compareBy<Track>({ it.disc ?: 1 }, { it.number ?: Int.MAX_VALUE }, { it.title.lowercase(Locale.ROOT) }, { it.uri })
fun formatLine(bits: Int?, rate: Int?, codec: String = "FLAC") = listOfNotNull(codec, bits?.let { "$it bit" }, rate?.let {
    "${java.math.BigDecimal.valueOf(it.toLong(), 3).stripTrailingZeros().toPlainString()} kHz"
}).joinToString(" · ")
fun albumFormat(tracks: List<Track>): String {
    val codec = tracks.firstOrNull()?.codec ?: "FLAC"
    if (tracks.any { it.codec != codec }) return "Смешанный формат"
    if (tracks.mapNotNull { it.bits }.distinct().size > 1 || tracks.mapNotNull { it.rate }.distinct().size > 1)
        return "$codec · смешанный формат"
    return formatLine(tracks.map { it.bits }.distinct().singleOrNull(), tracks.map { it.rate }.distinct().singleOrNull(), codec)
}

@Entity data class Star(@PrimaryKey val key: String)
@Entity data class Mix(@PrimaryKey val id: String = UUID.randomUUID().toString(), val name: String)
@Entity(indices = [Index("mixId"), Index("uri")], foreignKeys = [ForeignKey(entity = Mix::class,
    parentColumns = ["id"], childColumns = ["mixId"], onDelete = ForeignKey.CASCADE)])
data class MixEntry(@PrimaryKey val id: String = UUID.randomUUID().toString(), val mixId: String, val uri: String, val slot: Int)
@Entity(indices = [Index("slot")]) data class QueueEntry(@PrimaryKey val id: String, val uri: String, val slot: Int, val collection: String? = null)
@Entity data class Transport(@PrimaryKey val key: Int = 0, val entry: String?, val position: Long, val repeat: Int, val shuffle: Boolean,
    val baseOrder: String = "")

@Dao
abstract class Catalog {
    @Query("SELECT * FROM Track") abstract fun observeTracks(): Flow<List<Track>>
    @Query("SELECT * FROM Track") abstract suspend fun tracks(): List<Track>
    @Query("SELECT * FROM Track WHERE source = 'document'") abstract suspend fun documents(): List<Track>
    @Upsert abstract suspend fun save(tracks: List<Track>)
    @Query("DELETE FROM Track WHERE uri IN (:uris)") abstract suspend fun removeTracks(uris: List<String>)
    @Query("DELETE FROM MixEntry WHERE uri IN (:uris)") abstract suspend fun removeMixReferences(uris: List<String>)
    @Query("DELETE FROM QueueEntry WHERE uri IN (:uris)") abstract suspend fun removeQueueReferences(uris: List<String>)
    @Query("DELETE FROM Star WHERE `key` IN (:uris)") abstract suspend fun removeStars(uris: List<String>)
    @Query("SELECT DISTINCT albumId FROM Track WHERE uri IN (:uris)") abstract suspend fun albumIds(uris: List<String>): List<String>
    @Query("SELECT EXISTS(SELECT 1 FROM Track WHERE albumId = :id)") abstract suspend fun hasAlbum(id: String): Boolean
    @Transaction open suspend fun purgeFiles(uris: List<String>) {
        val albums = albumIds(uris)
        removeMixReferences(uris)
        removeQueueReferences(uris)
        removeStars(uris)
        removeTracks(uris)
        albums.filterNot { hasAlbum(it) }.forEach { unstar("album/$it") }
    }
    @Transaction open suspend fun saveAlbumGroups(changes: List<Track>, regrouped: List<Track>, previous: Map<String, Track>) {
        save(changes)
        for ((oldId, replacements) in regrouped.groupBy { previous[it.uri]?.albumId }) {
            if (oldId == null) continue
            val target = replacements.map(Track::albumId).distinct().singleOrNull() ?: continue
            if (target == oldId || hasAlbum(oldId) || !starred("album/$oldId")) continue
            star(Star("album/$target"))
            unstar("album/$oldId")
        }
    }
    @Query("UPDATE MixEntry SET uri = :to WHERE uri = :from")
    abstract suspend fun relinkMixes(from: String, to: String)

    @Query("UPDATE QueueEntry SET uri = :to WHERE uri = :from")
    abstract suspend fun relinkQueue(from: String, to: String)

    @Transaction open suspend fun saveScan(
        changes: List<Track>, regrouped: List<Track>, previous: Map<String, Track>, aliases: Map<String, Track>
    ) {
        if (changes.isNotEmpty()) saveAlbumGroups(changes, regrouped, previous)
        for ((from, track) in aliases) {
            relinkMixes(from, track.uri)
            relinkQueue(from, track.uri)
            if (starred(from)) {
                star(Star(track.uri))
                unstar(from)
            }
        }
    }
    @Query("SELECT * FROM Star") abstract fun stars(): Flow<List<Star>>
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun star(s: Star)
    @Query("DELETE FROM Star WHERE `key` = :key") abstract suspend fun unstar(key: String)
    @Query("SELECT EXISTS(SELECT 1 FROM Star WHERE `key` = :key)") abstract suspend fun starred(key: String): Boolean
    @Transaction open suspend fun toggle(key: String) { if (starred(key)) unstar(key) else star(Star(key)) }
    @Query("SELECT * FROM Mix ORDER BY name COLLATE NOCASE") abstract fun mixes(): Flow<List<Mix>>
    @Upsert abstract suspend fun put(mix: Mix)
    @Delete abstract suspend fun delete(mix: Mix)
    @Query("SELECT * FROM MixEntry ORDER BY slot") abstract fun entries(): Flow<List<MixEntry>>
    @Query("SELECT * FROM MixEntry WHERE mixId = :id ORDER BY slot") abstract suspend fun entries(id: String): List<MixEntry>
    @Upsert abstract suspend fun putEntries(entries: List<MixEntry>)
    @Query("DELETE FROM MixEntry WHERE id=:id") abstract suspend fun removeEntry(id: String)
    @Query("SELECT COALESCE(MAX(slot), -1) + 1 FROM MixEntry WHERE mixId = :id")
    abstract suspend fun nextSlot(id: String): Int

    @Query("SELECT EXISTS(SELECT 1 FROM MixEntry WHERE mixId = :id AND uri = :uri)")
    abstract suspend fun containsTrack(id: String, uri: String): Boolean

    @Transaction open suspend fun addOnce(id: String, uri: String) {
        if (!containsTrack(id, uri)) append(id, listOf(uri))
    }
    @Transaction open suspend fun append(id: String, uris: List<String>) {
        val start = nextSlot(id)
        putEntries(uris.mapIndexed { i, uri -> MixEntry(mixId = id, uri = uri, slot = start + i) })
    }
    @Transaction open suspend fun move(mix: String, entry: String, delta: Int) {
        val rows = entries(mix).toMutableList()
        val from = rows.indexOfFirst { it.id == entry }
        if (from < 0 || from + delta !in rows.indices) return
        rows.add(from + delta, rows.removeAt(from))
        putEntries(rows.mapIndexed { i, row -> row.copy(slot = i) })
    }
    @Query("SELECT * FROM QueueEntry ORDER BY slot") abstract suspend fun queue(): List<QueueEntry>
    @Query("SELECT * FROM Transport LIMIT 1") abstract suspend fun transport(): Transport?
    @Query("DELETE FROM QueueEntry") abstract suspend fun clearQueue()
    @Insert abstract suspend fun insertQueue(rows: List<QueueEntry>)
    @Upsert abstract suspend fun saveTransport(state: Transport)
    @Transaction open suspend fun snapshot(rows: List<QueueEntry>, state: Transport) {
        clearQueue(); insertQueue(rows); saveTransport(state)
    }
}
@Database(entities = [Track::class, Star::class, Mix::class, MixEntry::class, QueueEntry::class, Transport::class], version = 5)
abstract class StudioDb : RoomDatabase() {
    abstract fun catalog(): Catalog
    companion object {
        val FROM_4 = object : androidx.room.migration.Migration(4, 5) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE Track ADD COLUMN codec TEXT NOT NULL DEFAULT 'FLAC'")
            }
        }
        val FROM_3 = object : androidx.room.migration.Migration(3, 4) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE QueueEntry ADD COLUMN collection TEXT")
            }
        }
        val FROM_2 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                val keys = buildMap {
                    db.query("SELECT DISTINCT albumId, album, albumArtist FROM Track").use { rows ->
                        while (rows.moveToNext()) put(rows.getString(0), albumId(rows.getString(1), rows.getString(2)))
                    }
                }
                for ((old, new) in keys) {
                    if (old == new) continue
                    db.execSQL("UPDATE Track SET albumId=? WHERE albumId=?", arrayOf(new, old))
                    db.execSQL("INSERT OR IGNORE INTO Star SELECT ? FROM Star WHERE `key`=?", arrayOf("album/$new", "album/$old"))
                    db.execSQL("DELETE FROM Star WHERE `key`=?", arrayOf("album/$old"))
                }
            }
        }
        val FROM_1 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE Track ADD COLUMN samples INTEGER")
            }
        }
    }
}

