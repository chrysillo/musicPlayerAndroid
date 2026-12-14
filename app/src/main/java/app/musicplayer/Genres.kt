package app.musicplayer

/**
 * Genre suggestions for the tag editor: placeholder genres count as none, and spellings that differ
 * only in case, spaces or punctuation ("Alternative-Rock", "alternative rock") are one genre.
 */
object Genres {
    private val JUNK = setOf("", "unknown", "other", "genre", "default", "misc", "none", "general", "<unknown>")

    /** [g] trimmed, or "" when it's a placeholder or an old ID3v1 number such as "(17)". */
    fun clean(g: String?): String {
        val v = g.orEmpty().trim()
        return if (v.lowercase() in JUNK || Regex("\\(?\\d+\\)?").matches(v)) "" else v
    }

    /** What two spellings of one genre share. */
    fun key(g: String): String = g.lowercase().filter { it.isLetterOrDigit() }

    /** The genres of the songs in a folder, most common first, each once in its most common spelling. */
    fun ofFolder(genres: List<String>): List<String> =
        genres.map(::clean).filter { it.isNotEmpty() }.groupBy(::key).values
            .sortedByDescending { it.size }
            .map { same -> same.groupingBy { it }.eachCount().maxByOrNull { it.value }!!.key }
}
