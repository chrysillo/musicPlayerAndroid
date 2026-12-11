package app.musicplayer

/** MusicBrainz search queries for finding a cover (pure). */
object CoverQuery {
    /** [s] as a quoted Lucene phrase, with quotes and backslashes escaped. */
    fun phrase(s: String): String = "\"" + s.trim().replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    /**
     * The search to run: albums by name (and artist) when there's an album, else recordings by title
     * (and artist), whose albums are then used. Null when there's nothing to search by.
     */
    fun of(artist: String, album: String, title: String): Pair<String, String>? {
        val a = artist.trim()
        val withArtist = if (a.isNotEmpty()) " AND artist:${phrase(a)}" else ""
        return when {
            album.isNotBlank() -> "release-group" to "releasegroup:${phrase(album)}$withArtist"
            title.isNotBlank() -> "recording" to "recording:${phrase(title)}$withArtist"
            else -> null
        }
    }
}
