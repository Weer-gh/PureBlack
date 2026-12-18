package studio.pureblack

import android.content.ContentValues
import android.net.Uri
import android.provider.MediaStore
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import studio.pureblack.library.*

@SdkSuppress(minSdkVersion = 29)
class IndexTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app = inst.targetContext.applicationContext as StudioApp
    private val resolver = app.contentResolver
    private fun insert(collection: Uri, name: String, folder: String, mime: String): Uri {
        val values = ContentValues().apply {
            put("_display_name", name); put("relative_path", folder); put("mime_type", mime); put("is_pending", 1)
        }
        val uri = requireNotNull(resolver.insert(collection, values))
        try {
            inst.context.assets.open(name).use { input -> requireNotNull(resolver.openOutputStream(uri)).use { input.copyTo(it) } }
            resolver.update(uri, ContentValues().apply { put("is_pending", 0) }, null, null)
            return uri
        } catch (e: Exception) { resolver.delete(uri, null, null); throw e }
    }
    @Test fun scanReusesTracksAndKeepsMissingReferences() = runBlocking {
        inst.uiAutomation.grantRuntimePermission(app.packageName, audioPermission)
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val created = mutableListOf<Uri>()
        val mix = Mix(name = "IndexTest")
        try {
            listOf("01-orbit.flac", "03-reprise.flac", "08-damaged.flac").forEach {
                created += insert(collection, it, "Music/StudioIndexCheck/", "audio/flac")
            }
            app.library.refresh().join()
            fun inTest(t: Track) = created.any { it.toString() == t.uri }
            val rows = app.dao.tracks().filter(::inTest).sortedWith(discOrder)
            assertEquals(listOf("Orbit","Реприза"), rows.map { it.title })
            assertEquals(1,rows.distinctBy { it.albumId }.size)
            assertTrue(rows.all { it.available && it.art != null && app.art.file(it.art).exists() })
            app.dao.put(mix); app.dao.append(mix.id, rows.map { it.uri }); app.dao.star(Star(rows.first().uri))
            app.library.refresh().join()
            assertEquals(rows,app.dao.tracks().filter(::inTest).sortedWith(discOrder))
            resolver.delete(created.removeAt(0), null, null)
            app.library.refresh().join()
            assertFalse(app.dao.tracks().first { it.uri == rows.first().uri }.available)
            assertTrue(app.dao.starred(rows.first().uri))
            assertEquals(rows.map { it.uri }, app.dao.entries(mix.id).map { it.uri })
            app.dao.unstar(rows.first().uri)
        } finally { app.dao.delete(mix); created.forEach { resolver.delete(it, null, null) } }
    }
    @Test fun replacingAnIndexedUriRetainsPlaylistAndFavoriteReferences() = runBlocking {
        val token = java.util.UUID.randomUUID().toString()
        val previous = Track("content://test/$token/old", "external_primary", "", 0, token,
            "Artist", "Album", "Artist", albumId("Album", "Artist"), "2026", null,
            1, 1, 1000, 44100, 16, 2, null, samples = 44100)
        val missing = previous.copy(available = false)
        val moved = previous.copy(uri = "content://test/$token/new")
        val mix = Mix(name = token)
        try {
            app.dao.save(listOf(previous))
            app.dao.put(mix)
            app.dao.append(mix.id, listOf(previous.uri))
            app.dao.star(Star(previous.uri))
            val aliases = movedTrackAliases(listOf(missing, moved))
            app.dao.saveScan(listOf(missing, moved), emptyList(), mapOf(previous.uri to previous), aliases)
            assertEquals(listOf(moved.uri), app.dao.entries(mix.id).map { it.uri })
            assertTrue(app.dao.starred(moved.uri))
            assertFalse(app.dao.starred(previous.uri))
            assertFalse(app.dao.tracks().first { it.uri == previous.uri }.available)
        } finally {
            app.dao.delete(mix)
            app.dao.removeStars(listOf(previous.uri, moved.uri))
            app.dao.removeTracks(listOf(previous.uri, moved.uri))
        }
    }

    @Test fun importContentUriAndHandleLossOfFile() = runBlocking {
        val uri = insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            "07-untagged.flac", "Download/StudioIndexCheck/", "application/octet-stream")
        var exists = true
        try {
            val t = app.library.document(uri)
            assertEquals("07-untagged", t.title); assertEquals("document", t.source)
            assertNull(t.art); assertEquals(16, t.bits); assertEquals(44100, t.rate)
            app.library.document(uri)
            assertEquals(1,app.dao.tracks().count { it.uri == uri.toString() })
            resolver.delete(uri, null, null)
            exists = false
            app.library.refresh().join()
            assertFalse(app.dao.tracks().first { it.uri == uri.toString() }.available)
        } finally { if (exists) resolver.delete(uri, null, null) }
    }
}

