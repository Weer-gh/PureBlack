package studio.pureblack

import org.junit.Assert.*
import org.junit.Test
import studio.pureblack.library.*
import studio.pureblack.playback.*

class CollectionTest {
    private fun read(name: String) = requireNotNull(javaClass.classLoader?.getResourceAsStream(name)).use(Flac::read)
    @Test fun highResolutionWithUnicodeAndPicture() {
        val f = read("03-reprise.flac")
        assertEquals(96000, f.rate); assertEquals(24, f.bits); assertEquals(2, f.channels)
        assertEquals(1152000L, f.samples); assertEquals("Реприза", f.tags["TITLE"])
        assertEquals(2, ordinal(f.tags["DISCNUMBER"])); assertTrue(f.cover!!.size > 512)
    }
    @Test fun compactDiscQualityAndUntagged() {
        val f = read("07-untagged.flac")
        assertEquals(44100, f.rate); assertEquals(16, f.bits)
        assertNull(f.tags["TITLE"]); assertNull(f.cover)
    }
    @Test(expected = java.io.EOFException::class) fun truncatedBlockIsRejected() { read("08-damaged.flac") }
    @Test(expected = IllegalArgumentException::class) fun rejectsMislabeledAudio() { Flac.read("RIFFexample".byteInputStream()) }
    @Test fun frontPicturePreferredToOtherTypes() {
        val stream = byteArrayOf(0x66,0x4c,0x61,0x43,0,0,0,34) + ByteArray(34).apply { this[10] = 10 }
        fun picture(kind: Int, data: Byte, last: Boolean): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            java.io.DataOutputStream(out).use { d ->
                d.writeInt(kind); repeat(6) { d.writeInt(0) }; d.writeInt(1); d.writeByte(data.toInt())
            }
            return byteArrayOf((if (last) 134 else 6).toByte(),0,0,out.size().toByte()) + out.toByteArray()
        }
        assertArrayEquals(byteArrayOf(7), Flac.read((stream + picture(4, 2, false) + picture(3, 7, true)).inputStream()).cover)
    }
    private fun track(n: Int?, disc: Int? = 1) = Track("uri-$disc-$n", "v", "", 0, "Title", "Artist", "Album",
        "Artist", "id", null, null, disc, n, null, 96000, 24, 2, null)
    @Test fun guestTracksJoinTheAlbumWithMatchingYearCoverAndTrackNumbers() {
        fun song(number: Int, credit: String, cover: String = "same", title: String = "LOVESONGS") =
            track(number).copy(album = title, albumArtist = credit, albumId = albumId(title, credit),
                art = cover, year = "2024")
        val main = listOf(song(1, "дора"), song(2, "дора"), song(4, "дора"))
        val guests = listOf(song(3, "дора МЭЙБИ БЭЙБИ"), song(12, "дора АКУЛИЧ"))
        val edition = song(5, "дора Guest", "different")
        val compilation = song(6, "дора Guest", title = "The Best Of")
        val duplicateSlot = song(2, "дора Guest Two").copy(uri = "duplicate")
        val merged = regroupAlbumCredits(main + guests + listOf(edition, compilation, duplicateSlot))
        assertEquals(guests.map { it.uri }.toSet(), merged.map { it.uri }.toSet())
        assertTrue(merged.all { it.albumId == main.first().albumId })
        assertEquals(guests.map { it.albumArtist }.toSet(), merged.map { it.albumArtist }.toSet())
    }

    @Test fun guestTrackWithMatchingCoverJoinsAnUndatedAlbum() {
        val album = "Русская мечта. Часть 1"
        val artist = "ПОРНОФИЛЬМЫ"
        val mainId = albumId(album, artist)
        val main = (1..7).map { track(it).copy(album = album, albumArtist = artist, albumId = mainId, art = "cover") }
        val credit = "Порнофильмы Лусинэ Геворкян Дмитрий Спирин"
        val guest = track(8).copy(album = album, albumArtist = credit, albumId = albumId(album, credit), art = "cover")
        assertEquals(listOf(guest.copy(albumId = mainId)), regroupAlbumCredits(main + guest))
        assertEquals(listOf(guest.copy(albumId = mainId)), regroupAlbumCredits(main.map { it.copy(year = "2015") } + guest))
        assertTrue(regroupAlbumCredits(main.map { it.copy(year = "2015") } + guest.copy(year = "2024")).isEmpty())
        assertTrue(regroupAlbumCredits(main + guest.copy(album = "Русская мечта. Часть 2")).isEmpty())
    }

    @Test fun complementaryTracksWithDifferentDuoCreditsAndCoverEncodingsJoin() {
        val album = "ANABIOS"
        val firstCredit = "Miyagi Эндшпиль"
        val secondCredit = "Эндшпиль & MiyaGi"
        val mainId = albumId(album, firstCredit)
        val main = listOf(1, 3, 6, 7, 9).map {
            track(it).copy(album = album, albumArtist = firstCredit, albumId = mainId, art = "jpg-a", year = "2026")
        }
        val other = listOf(2, 4, 5).map {
            track(it).copy(album = album, albumArtist = secondCredit, albumId = albumId(album, secondCredit),
                art = "jpg-b", year = "2026")
        }
        val sameCover: (Track, Track) -> Boolean = { first, second ->
            first.art in setOf("jpg-a", "jpg-b") && second.art in setOf("jpg-a", "jpg-b")
        }
        assertEquals(other.map { it.copy(albumId = mainId) }, regroupAlbumCredits(main + other, sameCover))
        assertTrue(regroupAlbumCredits(main + other).isEmpty())
        assertTrue(regroupAlbumCredits(main + other.map { it.copy(year = "2025") }, sameCover).isEmpty())
        assertTrue(regroupAlbumCredits(main + other.map { it.copy(number = 1) }, sameCover).isEmpty())
    }

    @Test fun movedTracksUseOneAvailableExactMatch() {
        val missing = track(1).copy(available = false, ms = 10000, samples = 960000)
        val moved = missing.copy(uri = "new-uri", available = true)
        assertEquals(mapOf(missing.uri to moved), movedTrackAliases(listOf(missing, moved)))
        assertTrue(movedTrackAliases(listOf(missing, moved.copy(samples = 959999))).isEmpty())
        assertTrue(movedTrackAliases(listOf(missing, moved, moved.copy(uri = "another-uri"))).isEmpty())
    }

    @Test fun slashWithWhitespaceSeparatesArtistsWithoutSplittingBandNames() {
        val duet = track(1).copy(artist = "madk1d/ Nobody")
        val second = track(2).copy(artist = "madk1d / CUPSIZE")
        val band = track(3).copy(artist = "AC/DC")
        val index = ArtistIndex(listOf(duet, second, band))
        assertEquals(listOf(duet, second), index.artists.getValue("madk1d").tracks)
        assertEquals(listOf(duet), index.artists.getValue("nobody").tracks)
        assertEquals(listOf(second), index.artists.getValue("cupsize").tracks)
        assertEquals(listOf(band), index.artists.getValue("ac/dc").tracks)
    }

    @Test fun numericOrderAcrossDiscsAndMissingNumbers() {
        val rows = listOf(track(1,2),track(null),track(12),track(3),track(1))
        assertEquals(listOf(1,3,12,null,1), rows.sortedWith(discOrder).map { it.number })
        assertEquals(3, ordinal("03/12")); assertNull(ordinal("A")); assertNull(ordinal("0"))
    }
    @Test fun genreGroupsMergeAliasesAndCountEachTrackOnce() {
        val first = track(1).copy(genre = "Pop, Rock; рок")
        val second = track(2).copy(genre = "POP/Pop Rock")
        val third = track(3).copy(genre = " R&B ")
        val unknown = track(4)
        val groups = groupGenres(listOf(first, second, third, unknown))
        assertEquals(listOf(first, second), groups["Поп"])
        assertEquals(listOf(first), groups["Рок"])
        assertEquals(listOf(second), groups["Поп-рок"])
        assertEquals(listOf(third), groups["R&B"])
        assertEquals("Без жанра", groups.keys.last())
    }
    @Test fun artistCreditsUnifyCaseAndIndexEachParticipantOnce() {
        val solo = track(1).copy(artist = "Монеточка", albumArtist = "Монеточка")
        val duet = track(2).copy(artist = " монеточка , FOTH; FOTH", albumArtist = "Монеточка")
        val guest = track(3).copy(artist = "MiyaGi feat. FOTH", albumArtist = "MiyaGi")
        val pair = track(4).copy(artist = "Miyagi & Эндшпиль", albumArtist = "Miyagi & Эндшпиль")
        val band = track(5).copy(artist = "Years & Years", albumArtist = "AC/DC")
        val index = ArtistIndex(listOf(solo, duet, guest, pair, band))
        assertEquals(listOf(solo, duet), index.artists.getValue("монеточка").tracks)
        assertEquals(listOf(duet, guest), index.artists.getValue("foth").tracks)
        assertEquals(listOf(guest, pair), index.artists.getValue("miyagi").tracks)
        assertEquals(listOf(pair), index.artists.getValue("эндшпиль").tracks)
        assertEquals(listOf(band), index.artists.getValue("years & years").tracks)
        assertEquals(listOf(band), index.artists.getValue("ac/dc").tracks)
    }
    @Test fun albumIdentityIncludesAlbumArtistAndTitle() {
        assertEquals(albumId(" Orbit ", "MIRA"), albumId("orbit", "Mira"))
        assertNotEquals(albumId("Orbit", "Mira"), albumId("Orbit", "Reed"))
        assertNotEquals(albumId("Orbit", "Mira"), albumId("Orbit (Deluxe)", "Mira"))
    }
    @Test fun mixedAndMissingResolution() {
        val t = track(1)
        assertEquals("FLAC · смешанный формат", albumFormat(listOf(t, t.copy(rate = 44100))))
        assertEquals("FLAC · 24 bit", albumFormat(listOf(t, t.copy(rate = null))))
        assertEquals("FLAC · 16 bit · 44.1 kHz", formatLine(16,44100))
    }
    @Test fun restoreUsesOccurrenceRatherThanTrackUri() {
        val list = listOf(QueueEntry("a","same",0),QueueEntry("b","same",1))
        assertEquals(1, restoreIndex(list, "b")); assertEquals(0, restoreIndex(list, "removed"))
    }
    @Test fun shuffleUndoPreservesInsertionsAndRemovals() {
        assertEquals(listOf("a","c","d"), restoredOrder(listOf("d","c","a"),listOf("a","b","c")))
    }
}

