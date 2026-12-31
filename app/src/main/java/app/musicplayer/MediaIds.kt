package app.musicplayer

/**
 * Media ids shared by the app's page, the media session and Android Auto. A folder is "d:" and a
 * track "t:" followed by its document URI, so an id can be resolved without a lookup table and
 * stays valid across restarts while the folder grant lasts.
 */
object MediaIds {
    const val ROOT = "root"
    private const val FOLDER = "d:"
    private const val TRACK = "t:"
    // Longest id accepted from outside (the page, a controller).
    const val MAX_LENGTH = 4000

    fun folder(uri: String) = FOLDER + uri
    fun track(uri: String) = TRACK + uri

    fun isFolder(id: String) = id.startsWith(FOLDER) && id.length > FOLDER.length
    fun isTrack(id: String) = id.startsWith(TRACK) && id.length > TRACK.length

    /** The document URI inside a folder or track id, or null for the root or anything malformed. */
    fun uriOf(id: String): String? = when {
        id.length > MAX_LENGTH -> null
        isFolder(id) -> id.substring(FOLDER.length)
        isTrack(id) -> id.substring(TRACK.length)
        else -> null
    }

    fun isValid(id: String) = id == ROOT || uriOf(id) != null

    // Android Auto's "Play all" and "Shuffle all" rows: "p:" or "x:" followed by the id of what they play.
    private const val PLAY_ALL = "p:"
    private const val SHUFFLE_ALL = "x:"
    fun playAll(id: String) = PLAY_ALL + id
    fun shuffleAll(id: String) = SHUFFLE_ALL + id

    /** What a "Play all" id plays, or null if [id] isn't a valid one. */
    fun playAllTarget(id: String): String? = target(id, PLAY_ALL)

    /** What a "Shuffle all" id plays, or null if [id] isn't a valid one. */
    fun shuffleAllTarget(id: String): String? = target(id, SHUFFLE_ALL)

    private fun target(id: String, prefix: String): String? =
        if (id.startsWith(prefix)) id.substring(prefix.length).takeIf(::isCollection) else null

    /** Whether [id] is something that plays as a whole: a folder, a playlist, an album or all songs. */
    private fun isCollection(id: String) =
        id == ALL_SONGS || (isFolder(id) && uriOf(id) != null) || playlistOf(id) != null || albumOf(id) != null

    // Android Auto's "Songs" tile: a folder's own tracks, split off so folder screens hold only tiles.
    private const val SONGS = "s:"
    fun songs(folderId: String) = SONGS + folderId

    /** The folder whose tracks a "Songs" id lists, or null if [id] isn't a valid one. */
    fun songsFolder(id: String): String? =
        if (id.startsWith(SONGS)) id.substring(SONGS.length).takeIf { isFolder(it) && uriOf(it) != null } else null

    // Playlists: the car's Playlists tab, and "l:" followed by a playlist's id (its file name).
    const val PLAYLISTS = "lists"
    private const val PLAYLIST = "l:"
    fun playlist(id: String) = PLAYLIST + id

    /** The playlist id inside a playlist media id, or null if [id] isn't a valid one. */
    fun playlistOf(id: String): String? =
        if (id.startsWith(PLAYLIST)) id.substring(PLAYLIST.length).takeIf { it.isNotEmpty() && M3u.fileStem(it) == it } else null

    // The car's Music tab when it stands in for several music folders, its Albums and All songs tabs,
    // and "a:" followed by an album's id in Android's media library.
    const val FOLDERS = "folders"
    const val ALBUMS = "albums"
    const val ALL_SONGS = "songs"
    private const val ALBUM = "a:"
    fun album(id: Long) = ALBUM + id

    /** The album id inside an album media id, or null if [id] isn't a valid one. */
    fun albumOf(id: String): Long? = if (id.startsWith(ALBUM)) id.substring(ALBUM.length).toLongOrNull() else null

    // Part of a long car list: "g:", the list's id, "/" and the part's key (see CarRows.groups).
    private const val GROUP = "g:"
    fun group(list: String, key: String) = "$GROUP$list/$key"

    /** The key of the part of [list] that [id] names, or null if it isn't one. */
    fun groupOf(id: String, list: String): String? = "$GROUP$list/".let { if (id.startsWith(it)) id.substring(it.length) else null }

    /** A file name without its extension, for a track's title until its tags are read. */
    fun title(fileName: String): String {
        val dot = fileName.lastIndexOf('.')
        return if (dot > 0) fileName.substring(0, dot) else fileName
    }

    /**
     * Orders a folder's entries: subfolders first, then files, each by name with numbers compared
     * by value ("2 Song" before "10 Song") and case ignored.
     */
    fun <T> sorted(entries: List<T>, isFolder: (T) -> Boolean, name: (T) -> String): List<T> =
        entries.sortedWith(compareBy<T> { !isFolder(it) }.thenComparator { a, b -> natural(name(a), name(b)) })

    fun natural(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]
            val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                val si = i
                val sj = j
                while (i < a.length && a[i].isDigit()) i++
                while (j < b.length && b[j].isDigit()) j++
                val na = a.substring(si, i).trimStart('0')
                val nb = b.substring(sj, j).trimStart('0')
                if (na.length != nb.length) return na.length - nb.length
                val c = na.compareTo(nb)
                if (c != 0) return c
            } else {
                val c = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (c != 0) return c
                i++
                j++
            }
        }
        return (a.length - i) - (b.length - j)
    }
}
