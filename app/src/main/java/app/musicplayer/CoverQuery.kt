package app.musicplayer

/** MusicBrainz search queries for finding a cover (pure). */
object CoverQuery {
    /** [s] as a quoted Lucene phrase, with quotes and backslashes escaped. */
    fun phrase(s: String): String = "\"" + s.trim().replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    // Edition and disc notes that the album in MusicBrainz usually doesn't carry.
    private val NOISE = Regex(
        "\\s*[(\\[][^)\\]]*(deluxe|remaster|edition|expanded|anniversary|bonus|version|disc|cd|explicit|mono|stereo)[^)\\]]*[)\\]]" +
            "|\\s*[-–:]?\\s*\\b(disc|cd)\\s*\\d+\\b",
        RegexOption.IGNORE_CASE
    )

    /** [s] without edition and disc notes, such as "(Deluxe Edition)" or "CD 2". */
    fun clean(s: String): String = NOISE.replace(s, "").trim().ifEmpty { s.trim() }

    /** [s] as loose words for Lucene: any of them may match, best matches first. */
    fun words(s: String): String =
        s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.joinToString(" ")

    /**
     * The search to run first: albums by name (and artist) when there's an album, else recordings
     * by title (and artist), whose albums are then used. Null when there's nothing to search by.
     */
    fun of(artist: String, album: String, title: String): Pair<String, String>? = attempts(artist, album, title).firstOrNull()

    /**
     * Searches to run in turn, from strict to loose, until enough albums are found: the exact
     * phrases, then the cleaned-up name as loose words, then the name alone, then the artist's albums.
     */
    fun attempts(artist: String, album: String, title: String): List<Pair<String, String>> {
        val a = artist.trim()
        val (entity, field, name) = when {
            album.isNotBlank() -> Triple("release-group", "releasegroup", album.trim())
            title.isNotBlank() -> Triple("recording", "recording", title.trim())
            else -> return emptyList()
        }
        val loose = words(clean(name))
        val looseArtist = words(a)
        val out = LinkedHashSet<Pair<String, String>>()
        out += entity to (field + ":" + phrase(name) + if (a.isNotEmpty()) " AND artist:${phrase(a)}" else "")
        if (loose.isNotEmpty()) {
            if (looseArtist.isNotEmpty()) out += entity to "$field:($loose) AND artist:($looseArtist)"
            out += entity to "$field:($loose)"
        }
        if (looseArtist.isNotEmpty()) out += "release-group" to "artist:($looseArtist) AND primarytype:album"
        return out.toList()
    }
}
