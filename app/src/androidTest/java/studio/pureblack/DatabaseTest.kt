package studio.pureblack

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import studio.pureblack.library.*

@RunWith(AndroidJUnit4::class)
class DatabaseTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    @get:Rule val migration = MigrationTestHelper(instrumentation, StudioDb::class.java)
    @Test fun queueSourceMigrationKeepsLegacyEntries() {
        val file = "queue-source-check"
        migration.createDatabase(file, 3).use { it.execSQL("INSERT INTO QueueEntry VALUES ('entry','song',2)") }
        migration.runMigrationsAndValidate(file, 4, true, StudioDb.FROM_3).use { db ->
            db.query("SELECT uri,slot,collection FROM QueueEntry WHERE id='entry'").use {
                assertTrue(it.moveToFirst()); assertEquals("song", it.getString(0))
                assertEquals(2, it.getInt(1)); assertTrue(it.isNull(2))
            }
        }
    }
    @Test fun migrationKeepsPlaylistAndPosition() {
        val file = "migration-check"
        migration.createDatabase(file, 1).use { db ->
            db.execSQL("INSERT INTO Mix VALUES ('m','Test')")
            db.execSQL("INSERT INTO MixEntry VALUES ('entry','m','content://sample',4)")
            db.execSQL("INSERT INTO Transport VALUES (0,'entry',9876,0,0,'')")
        }
        migration.runMigrationsAndValidate(file, 2, true, StudioDb.FROM_1).use { db ->
            db.query("SELECT slot FROM MixEntry WHERE id='entry'").use { assertTrue(it.moveToFirst()); assertEquals(4,it.getInt(0)) }
            db.query("SELECT position FROM Transport").use { assertTrue(it.moveToFirst()); assertEquals(9876,it.getInt(0)) }
        }
    }
    @Test fun migrationUnitesAlbumsAcrossYearsAndKeepsFavoritesAndQueue() {
        val file = "album-migration-check"
        migration.createDatabase(file, 2).use { db ->
            fun track(uri: String, artist: String, oldId: String, year: String, number: Int) {
                db.execSQL("""INSERT INTO Track(uri, source, stamp, added, title, artist, album,
                    albumArtist, albumId, year, number, available)
                    VALUES(?, 'external', '', 0, ?, ?, 'Iron Man 2', ?, ?, ?, ?, 1)""",
                    arrayOf(uri, uri, artist, artist, oldId, year, number))
            }
            track("song1", "AC/DC", "old1", "1980", 1)
            track("song2", "AC/DC", "old2", "1978", 2)
            track("song3", "Other", "old3", "1980", 1)
            listOf("album/old1", "album/old2", "song1").forEach {
                db.execSQL("INSERT INTO Star VALUES (?)", arrayOf(it))
            }
            db.execSQL("INSERT INTO QueueEntry VALUES ('entry', 'song2', 0)")
            db.execSQL("INSERT INTO Transport VALUES (0,'entry',9876,0,0,'')")
        }
        migration.runMigrationsAndValidate(file, 3, true, StudioDb.FROM_2).use { db ->
            fun column(query: String) = db.query(query).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
            val merged = albumId("Iron Man 2", "AC/DC")
            assertEquals(listOf(merged, merged, albumId("Iron Man 2", "Other")), column("SELECT albumId FROM Track ORDER BY uri"))
            assertEquals(listOf("1980", "1978", "1980"), column("SELECT year FROM Track ORDER BY uri"))
            assertEquals(setOf("album/$merged", "song1"), column("SELECT `key` FROM Star").toSet())
            assertEquals(listOf("song2"), column("SELECT uri FROM QueueEntry WHERE id='entry'"))
            assertEquals(listOf("9876"), column("SELECT position FROM Transport WHERE entry='entry'"))
        }
    }
    @Test fun deletePurgesOnlyTheSelectedFileAndItsOccurrences() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(instrumentation.targetContext, StudioDb::class.java).build()
        try {
            val dao = db.catalog()
            val a = Track("content://test/a", "test", "", 0, "Song", "Artist", "Album", "Artist",
                "album", null, null, 1, 1, null, null, null, null, null)
            val b = a.copy(uri = "content://test/b")
            dao.save(listOf(a, b))
            dao.put(Mix("mix", "Test"))
            dao.append("mix", listOf(a.uri, b.uri, a.uri))
            dao.star(Star(a.uri)); dao.star(Star(b.uri)); dao.star(Star("album/album"))
            val queue = dao.entries("mix").map { QueueEntry(it.id, it.uri, it.slot) }
            dao.snapshot(queue, Transport(entry = queue[1].id, position = 100, repeat = 0, shuffle = false))
            dao.purgeFiles(listOf(a.uri))
            assertEquals(listOf(b), dao.tracks())
            assertEquals(listOf(b.uri), dao.entries("mix").map { it.uri })
            assertEquals(listOf(queue[1]), dao.queue())
            assertFalse(dao.starred(a.uri)); assertTrue(dao.starred(b.uri)); assertTrue(dao.starred("album/album"))
            dao.purgeFiles(listOf(b.uri))
            assertFalse(dao.starred("album/album"))
        } finally { db.close() }
    }
    @Test fun playlistAndQueueHaveIndependentOrder() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(instrumentation.targetContext, StudioDb::class.java).build()
        try {
            val d = db.catalog()
            d.put(Mix("m", "Test")); d.append("m", listOf("a","b","a"))
            val rows = d.entries("m")
            val queue = rows.map { QueueEntry(it.id,it.uri,it.slot) }
            val state = Transport(entry = queue[2].id, position = 1211, repeat = 2, shuffle = true)
            d.snapshot(queue, state)
            d.move("m", rows[2].id, -1)
            assertEquals(listOf("a","a","b"), d.entries("m").map { it.uri })
            assertEquals(queue, d.queue()); assertEquals(state, d.transport())
            d.delete(Mix("m", "Test"))
            assertTrue(d.entries("m").isEmpty()); assertEquals(3, d.queue().size)
        } finally { db.close() }
    }
}

