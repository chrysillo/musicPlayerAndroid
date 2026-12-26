package app.musicplayer

/**
 * Playlists as extended M3U (UTF-8, ".m3u8"): "#EXTM3U", the name on a "#PLAYLIST:" line, then for
 * each song an "#EXTINF:seconds,Artist - Title" line and its absolute file path. Reading accepts
 * plain M3U too: any non-comment line is a path; relative paths are dropped.
 */
object M3u {
    data class Entry(val path: String, val title: String = "", val artist: String = "", val durationMs: Long = 0)
    data class Playlist(val name: String, val entries: List<Entry>)

    fun encode(p: Playlist): String = buildString {
        append("#EXTM3U\n")
        append("#PLAYLIST:").append(clean(p.name)).append('\n')
        p.entries.forEach { e ->
            val secs = if (e.durationMs > 0) (e.durationMs / 1000).toString() else "-1"
            val label = listOf(e.artist, e.title).map(::clean).filter { it.isNotEmpty() }.joinToString(" - ")
            append("#EXTINF:").append(secs).append(',').append(label).append('\n')
            append(clean(e.path)).append('\n')
        }
    }

    /** [fallbackName] is used when the file has no "#PLAYLIST:" line, usually its file name. */
    fun decode(text: String, fallbackName: String): Playlist {
        var name = fallbackName
        val out = ArrayList<Entry>()
        text.removePrefix("\uFEFF").lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
            when {
                line.startsWith("#PLAYLIST:") -> line.substring(10).trim().takeIf { it.isNotEmpty() }?.let { name = it }
                line.startsWith("#") -> {}
                line.startsWith("/") -> out += Entry(line)
            }
        }
        return Playlist(name, out)
    }

    /** A file name for a playlist's name: no path characters, never empty. */
    fun fileStem(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1F]"), "_").trim().trim('.').take(80).ifEmpty { "Playlist" }

    private fun clean(s: String) = s.replace('\n', ' ').replace('\r', ' ')
}
