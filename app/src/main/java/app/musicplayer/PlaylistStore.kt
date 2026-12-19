package app.musicplayer

import android.content.Context
import java.io.File
import java.io.IOException

/**
 * The user's playlists, one ".m3u8" file each (see [M3u]) in app storage. A playlist's id is its
 * file name without the extension. Playlist files found elsewhere on the phone are listed too, read
 * only, with ids of [DEVICE] and their MediaStore id. Calls are serialised, since the page and the
 * service both use it.
 */
class PlaylistStore(private val dir: File, private val device: DevicePlaylists? = null) {
    constructor(context: Context) : this(File(context.applicationContext.filesDir, "playlists"), DevicePlaylists(context))

    data class Summary(val id: String, val name: String, val firstPath: String?)

    private fun deviceId(id: String): Long? = if (id.startsWith(DEVICE)) id.substring(DEVICE.length).toLongOrNull() else null

    fun isDevice(id: String) = deviceId(id) != null

    private val lock = Any()

    private fun file(id: String): File? =
        id.takeIf { it.isNotEmpty() && M3u.fileStem(it) == it }?.let { File(dir, "$it.m3u8") }

    /** Every playlist, by name. */
    fun list(): List<Summary> = synchronized(lock) {
        ((dir.listFiles { f -> f.isFile && f.name.endsWith(".m3u8") } ?: emptyArray()).mapNotNull { f ->
            val id = f.name.removeSuffix(".m3u8")
            read(id)?.let { Summary(id, it.name, it.entries.firstOrNull()?.path) }
        } + device?.list().orEmpty().mapNotNull { d ->
            read(DEVICE + d.id)?.let { Summary(DEVICE + d.id, it.name, it.entries.firstOrNull()?.path) }
        }).sortedWith { a, b -> MediaIds.natural(a.name, b.name) }
    }

    fun isEmpty(): Boolean = synchronized(lock) {
        dir.listFiles { f -> f.name.endsWith(".m3u8") }.isNullOrEmpty() && device?.list().isNullOrEmpty()
    }

    fun read(id: String): M3u.Playlist? = synchronized(lock) {
        deviceId(id)?.let { return device?.read(it) }
        val f = file(id)?.takeIf { it.isFile } ?: return null
        try { M3u.decode(f.readText(), id) } catch (e: IOException) { null }
    }

    /** Makes an empty playlist; its id, or null if it couldn't be written. */
    fun create(name: String): String? = synchronized(lock) {
        val clean = name.trim().take(80).ifEmpty { return null }
        val stem = M3u.fileStem(clean).let { if (it.startsWith(DEVICE)) "_$it" else it }
        var id = stem
        var n = 2
        while (File(dir, "$id.m3u8").exists()) id = "$stem ${n++}"
        if (write(id, M3u.Playlist(clean, emptyList()))) id else null
    }

    fun rename(id: String, name: String): Boolean = update(id) { it.copy(name = name.trim().take(80).ifEmpty { it.name }) }

    fun delete(id: String): Boolean = synchronized(lock) { !isDevice(id) && file(id)?.delete() == true }

    fun add(id: String, entries: List<M3u.Entry>): Boolean = update(id) { it.copy(entries = (it.entries + entries).take(MAX)) }

    fun removeAt(id: String, index: Int): Boolean = update(id) { p ->
        if (index !in p.entries.indices) p else p.copy(entries = p.entries.filterIndexed { i, _ -> i != index })
    }

    fun move(id: String, from: Int, to: Int): Boolean = update(id) { p ->
        if (from !in p.entries.indices || to !in p.entries.indices) p
        else p.copy(entries = p.entries.toMutableList().apply { add(to, removeAt(from)) })
    }

    /** Points every playlist's songs inside folder [from] to [to], after a rename. */
    fun movePaths(from: String, to: String) = synchronized(lock) {
        list().forEach { s ->
            update(s.id) { p -> p.copy(entries = p.entries.map { it.copy(path = FolderAccess.moved(it.path, from, to)) }) }
        }
    }

    private fun update(id: String, change: (M3u.Playlist) -> M3u.Playlist): Boolean = synchronized(lock) {
        if (isDevice(id)) return false
        val p = read(id) ?: return false
        write(id, change(p))
    }

    private fun write(id: String, p: M3u.Playlist): Boolean {
        val f = file(id) ?: return false
        return try {
            dir.mkdirs()
            // Written beside and renamed, so a crash mid-write leaves the last good copy.
            val tmp = File(dir, "$id.tmp")
            tmp.writeText(M3u.encode(p))
            tmp.renameTo(f) || run { f.writeText(M3u.encode(p)); true }
        } catch (e: IOException) {
            false
        }
    }

    companion object {
        // Ids of playlist files found on the phone; no file name made by [M3u.fileStem] starts so.
        const val DEVICE = "@dev"
        // Most songs in one playlist, as for the queue.
        const val MAX = QueueState.MAX_TRACKS
    }
}
