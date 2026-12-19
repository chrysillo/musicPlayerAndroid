package app.musicplayer

import android.content.Context
import android.provider.MediaStore

/**
 * Playlist files elsewhere on the phone (".m3u" and the like in the music folders), as MediaStore
 * lists them. They're read only: their songs come from MediaStore's members of each, in order.
 */
class DevicePlaylists(context: Context) {
    private val app = context.applicationContext

    data class Found(val id: Long, val name: String)

    @Suppress("DEPRECATION")
    fun list(): List<Found> = query(MediaStore.Audio.Playlists.EXTERNAL_CONTENT_URI,
        arrayOf(MediaStore.Audio.Playlists._ID, MediaStore.Audio.Playlists.NAME), null) { c ->
        Found(c.getLong(0), c.getString(1)?.ifBlank { null } ?: "Playlist")
    }

    @Suppress("DEPRECATION")
    fun read(id: Long): M3u.Playlist? {
        val name = list().firstOrNull { it.id == id }?.name ?: return null
        val entries = query(MediaStore.Audio.Playlists.Members.getContentUri("external", id),
            arrayOf(MediaStore.Audio.Playlists.Members.DATA, MediaStore.Audio.Playlists.Members.TITLE,
                MediaStore.Audio.Playlists.Members.DURATION), MediaStore.Audio.Playlists.Members.PLAY_ORDER) { c ->
            c.getString(0)?.let { M3u.Entry(it, c.getString(1).orEmpty(), "", c.getLong(2)) }
        }.filterNotNull()
        return M3u.Playlist(name, entries)
    }

    private fun <T> query(uri: android.net.Uri, cols: Array<String>, order: String?, row: (android.database.Cursor) -> T): List<T> = try {
        app.contentResolver.query(uri, cols, null, null, order)?.use { c ->
            val out = ArrayList<T>()
            while (c.moveToNext()) out += row(c)
            out
        } ?: emptyList()
    } catch (e: RuntimeException) {
        emptyList()
    }
}
