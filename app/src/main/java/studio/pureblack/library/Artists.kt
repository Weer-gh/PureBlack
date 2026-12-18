package studio.pureblack.library

import java.text.Normalizer
import java.util.Locale

private val whitespace = Regex("[\\p{Z}\\s]+")
private val spacedSlash = Regex("""(?:\s+/\s*|\s*/\s+)""")
internal fun artistDisplay(credit: String): String = spacedSlash.replace(credit, ", ")

private val creditSeparator = Regex("""\s*[,;]\s*|\s+(?:feat(?:uring)?\.?|ft\.?)\s+""", RegexOption.IGNORE_CASE)

private fun cleanCredit(text: String) = whitespace.replace(Normalizer.normalize(text, Normalizer.Form.NFC), " ").trim()
fun artistKey(name: String) = cleanCredit(name).lowercase(Locale.ROOT)

data class LibraryArtist(val key: String, val name: String, val tracks: List<Track>, val primary: Boolean)

class ArtistIndex(all: List<Track>) {
    // An ampersand may belong to a band's name. Split only when a member also has a separate credit.
    private val standalone = all.asSequence().flatMap { sequenceOf(it.artist, it.albumArtist) }
        .flatMap { artistDisplay(cleanCredit(it)).split(creditSeparator).asSequence() }.map(::artistKey).toSet()

    fun names(credit: String): List<String> = artistDisplay(cleanCredit(credit)).split(creditSeparator).flatMap { name ->
        val members = name.split(" & ")
        if (members.size > 1 && members.any { artistKey(it) in standalone }) members else listOf(name)
    }.filter(String::isNotBlank).distinctBy(::artistKey)

    val artists: Map<String, LibraryArtist> = buildMap {
        val rows = sortedMapOf<String, MutableList<Track>>()
        val primary = hashSetOf<String>()
        val spellings = mutableMapOf<String, MutableMap<String, Int>>()
        for (track in all) {
            val performers = names(track.artist)
            val albumArtists = names(track.albumArtist)
            listOfNotNull(performers.firstOrNull(), albumArtists.firstOrNull()).mapTo(primary, ::artistKey)
            val credits = (performers + albumArtists).distinctBy(::artistKey)
            for (name in credits) {
                val key = artistKey(name)
                rows.getOrPut(key) { mutableListOf() }.add(track)
                val variants = spellings.getOrPut(key) { mutableMapOf() }
                variants[name] = (variants[name] ?: 0) + 1
            }
        }
        for ((key, tracks) in rows) {
            val name = spellings.getValue(key).entries.sortedWith(
                compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }
            ).first().key
            put(key, LibraryArtist(key, name, tracks, key in primary))
        }
    }
}
