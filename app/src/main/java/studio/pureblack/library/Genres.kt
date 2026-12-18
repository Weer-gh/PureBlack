package studio.pureblack.library

import java.util.Locale

private val genreAliases = mapOf(
    "rock" to "Рок", "рок" to "Рок", "pop" to "Поп", "поп" to "Поп",
    "pop rock" to "Поп-рок", "pop-rock" to "Поп-рок", "поп рок" to "Поп-рок", "поп-рок" to "Поп-рок",
    "punk" to "Панк", "панк" to "Панк", "jazz" to "Джаз", "джаз" to "Джаз",
    "alternative" to "Альтернатива", "indie" to "Инди", "alternative & indie" to "Альтернатива и инди",
    "hip hop" to "Хип-хоп", "hip-hop" to "Хип-хоп", "хип-хоп" to "Хип-хоп"
)
private val spaces = Regex("\\s+")
fun genresFor(tag: String?): List<String> = tag.orEmpty().split(',', ';', '/', '\u0000')
    .map { it.trim().replace(spaces, " ") }.filter(String::isNotBlank)
    .map { genreAliases[it.lowercase(Locale.ROOT)] ?: it }
    .distinctBy { it.lowercase(Locale.ROOT) }.ifEmpty { listOf("Без жанра") }

fun groupGenres(tracks: List<Track>): Map<String, List<Track>> {
    val order = compareBy<String> { it == "Без жанра" }.then(String.CASE_INSENSITIVE_ORDER)
    val groups = sortedMapOf<String, MutableList<Track>>(order)
    for (track in tracks) {
        for (name in genresFor(track.genre)) groups.getOrPut(name) { mutableListOf() }.add(track)
    }
    return groups
}
