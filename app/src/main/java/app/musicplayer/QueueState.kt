package app.musicplayer

/**
 * The play queue as saved between runs: each track's id and title, the current track and the
 * position in it. Stored as text: a header line "index position" and then one "id<TAB>title" line
 * per track, then optionally "<TAB>artist". Malformed lines are dropped and the index is clamped, so a damaged save still loads.
 */
data class QueueState(val tracks: List<Track>, val index: Int, val positionMs: Long) {
    data class Track(val id: String, val title: String, val artist: String = "")

    fun encode(): String = buildString {
        append(index).append(' ').append(positionMs).append('\n')
        tracks.forEach {
            append(it.id).append('\t').append(clean(it.title))
            if (it.artist.isNotEmpty()) append('\t').append(clean(it.artist))
            append('\n')
        }
    }

    companion object {
        val EMPTY = QueueState(emptyList(), 0, 0)
        // Most tracks kept; a bigger queue keeps its first part.
        const val MAX_TRACKS = 5000

        private fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')

        fun decode(text: String?): QueueState {
            if (text.isNullOrBlank()) return EMPTY
            val lines = text.split('\n')
            val head = lines.first().split(' ')
            val tracks = lines.drop(1).mapNotNull { line ->
                val tab = line.indexOf('\t')
                if (tab <= 0) return@mapNotNull null
                val id = line.substring(0, tab)
                if (!MediaIds.isTrack(id) || id.length > MediaIds.MAX_LENGTH) return@mapNotNull null
                val rest = line.substring(tab + 1).split('\t')
                Track(id, rest[0], rest.getOrElse(1) { "" })
            }.take(MAX_TRACKS)
            if (tracks.isEmpty()) return EMPTY
            val index = head.getOrNull(0)?.toIntOrNull()?.coerceIn(0, tracks.size - 1) ?: 0
            val pos = head.getOrNull(1)?.toLongOrNull()?.coerceAtLeast(0) ?: 0
            return QueueState(tracks, index, pos)
        }
    }
}
