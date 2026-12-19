package app.musicplayer

import android.content.Context
import android.content.SharedPreferences

/**
 * The cover chosen for a folder holding several albums: the song whose picture stands for it. Kept
 * in the app's own settings, so nothing is written to the music files or folders.
 */
object FolderCovers {
    private const val PREFS = "folder_covers"
    // Most album covers offered for one folder, and songs tried for each album's picture.
    const val MAX = 100
    const val TRIES = 4

    @Volatile private var prefs: SharedPreferences? = null

    fun init(ctx: Context) {
        if (prefs == null) prefs = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    /** The song id chosen for [folderId], or null for the first picture found. */
    fun get(folderId: String): String? = prefs?.getString(folderId, null)

    fun set(folderId: String, trackId: String?) {
        val p = prefs ?: return
        if (trackId.isNullOrEmpty()) p.edit().remove(folderId).apply() else p.edit().putString(folderId, trackId).apply()
    }

    /** Each album's songs (the first [TRIES]), in the order the albums come; at most [MAX] albums. */
    fun albums(tracks: List<LibraryIndex.Track>): List<List<LibraryIndex.Track>> =
        tracks.groupBy { it.album.trim().lowercase() }.values.take(MAX).map { it.take(TRIES) }
}
