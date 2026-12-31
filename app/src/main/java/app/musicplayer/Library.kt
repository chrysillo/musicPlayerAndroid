package app.musicplayer

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.storage.StorageManager
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import java.util.concurrent.ConcurrentHashMap

/**
 * The music library, from Android's media library (MediaStore): every MP3, FLAC and M4A on the phone
 * and SD card, by folder. The user can narrow it to chosen music folders. Folder ids are "d:" and an
 * absolute folder path; track ids are "t:" and the track's MediaStore URI.
 */
class Library(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    companion object {
        // Songs per folder checked for a picture before moving on.
        private const val PER_FOLDER = 5
        private const val PREFS = "library"
        private const val FOLDERS = "folders"
        private const val SEARCH_RESULTS = 500

        @Volatile private var index: LibraryIndex? = null
        // Tracks that failed to play this run (unsupported codec, damaged file). A refresh clears them.
        private val unplayable = ConcurrentHashMap.newKeySet<String>()
        fun clearCache() { index = null; unplayable.clear(); folderArt.clear() }

        // The track each folder's picture came from (Uri.EMPTY: none), so it's worked out once.
        private val folderArt = java.util.concurrent.ConcurrentHashMap<String, Uri>()
        fun folderArt(id: String): Uri? = folderArt[id]
        fun rememberFolderArt(id: String, track: Uri?) { folderArt[id] = track ?: Uri.EMPTY }
        fun forgetFolderArt(id: String) { folderArt.remove(id) }
        fun markUnplayable(id: String) { if (MediaIds.isTrack(id)) unplayable.add(id) }
        fun isUnplayable(id: String) = id in unplayable
        const val CANT_PLAY = "Can't play this file"

        val PERMISSION: String =
            if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

        fun rootItem(): MediaItem = MediaItem.Builder()
            .setMediaId(MediaIds.ROOT)
            .setMediaMetadata(
                MediaMetadata.Builder().setTitle("Music").setIsBrowsable(true).setIsPlayable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED).build()
            ).build()

        /**
         * A folder: browsed only, so tapping it in Android Auto opens it. It's played from its
         * "Play all" row or queued with the Add to queue action.
         */
        fun folderItem(id: String, name: String, subtitle: String? = null): MediaItem = MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder().setTitle(name).setSubtitle(subtitle).setIsBrowsable(true).setIsPlayable(false)
                    .setArtworkUri(ArtworkProvider.uriFor(id))
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED).build()
            ).build()

        /** A track for lists and Android Auto, with its tags and artwork. */
        fun trackItem(id: String, title: String, artist: String? = null, album: String? = null, durationMs: Long = 0): MediaItem {
            val uri = MediaIds.uriOf(id)
            val meta = MediaMetadata.Builder().setTitle(title).setArtist(artist?.ifBlank { null })
                .setAlbumTitle(album?.ifBlank { null }).setIsBrowsable(false).setIsPlayable(true)
                .setArtworkUri(ArtworkProvider.uriFor(id)).setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            if (durationMs > 0) meta.setDurationMs(durationMs)
            if (isUnplayable(id)) meta.setSubtitle(CANT_PLAY) else meta.setSubtitle(artist?.ifBlank { null })
            return MediaItem.Builder().setMediaId(id).apply { if (uri != null) setUri(Uri.parse(uri)) }
                .setMediaMetadata(meta.build()).build()
        }

        /**
         * A track for the queue: no artwork URI, so the notification, lock screen and Android Auto's
         * now playing use the picture the player reads from the file, which every one of them can show.
         */
        fun queueItem(item: MediaItem): MediaItem =
            item.buildUpon().setMediaMetadata(item.mediaMetadata.buildUpon().setArtworkUri(null).build()).build()

        fun queueItem(id: String, title: String, artist: String = ""): MediaItem = queueItem(trackItem(id, title, artist))

        fun isFolderItem(item: MediaItem) = item.mediaMetadata.isBrowsable == true
    }

    fun hasAccess() = app.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** The library, read from MediaStore the first time it's needed after start-up or a refresh. */
    fun index(): LibraryIndex {
        index?.let { return it }
        // One build at a time: the page, the service and the artwork provider can all ask at once.
        synchronized(Library::class) {
            index?.let { return it }
            val built = build()
            index = built
            return built
        }
    }

    private fun build() = if (hasAccess()) LibraryIndex(query(), volumes()) else LibraryIndex(emptyList(), emptyList())

    /**
     * Reads the library again, like clearCache(), but the old one keeps answering until the new one is
     * ready, so neither the page nor the player waits for it. Takes a while; not on the main thread.
     */
    fun reload() {
        synchronized(Library::class) { index = build() }
        unplayable.clear()
        folderArt.clear()
    }

    /** The genres Android has for [tracks], one per song that has one, without opening the files. */
    fun genres(tracks: List<LibraryIndex.Track>): List<String> {
        if (Build.VERSION.SDK_INT < 30 || tracks.isEmpty()) return emptyList()
        val ids = tracks.joinToString(",") { it.id.toString() }
        val out = ArrayList<String>()
        app.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Audio.Media.GENRE),
            "${MediaStore.Audio.Media._ID} IN ($ids)", null, null
        )?.use { c -> while (c.moveToNext()) c.getString(0)?.let(out::add) }
        return out
    }

    private fun query(): List<LibraryIndex.Track> {
        val uri = if (Build.VERSION.SDK_INT >= 29) MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        else MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val cols = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DATA, MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.ALBUM_ID, MediaStore.Audio.Media.TRACK
        )
        val out = ArrayList<LibraryIndex.Track>()
        try {
            app.contentResolver.query(uri, cols, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val path = c.getString(1) ?: continue
                    val artist = c.getString(3).orEmpty().let { if (it == MediaStore.UNKNOWN_STRING) "" else it }
                    out.add(
                        LibraryIndex.Track(
                            c.getLong(0), path, c.getString(2)?.ifBlank { null } ?: MediaIds.title(path.substringAfterLast('/')),
                            artist, c.getString(4).orEmpty().let { if (it == MediaStore.UNKNOWN_STRING) "" else it }, c.getLong(5),
                            c.getLong(6), c.getInt(7)
                        )
                    )
                }
            }
        } catch (e: SecurityException) {
            return emptyList()
        }
        return out
    }

    private fun volumes(): List<LibraryIndex.Volume> {
        if (Build.VERSION.SDK_INT < 30) return emptyList()  // guessed from the track paths instead
        val sm = app.getSystemService(StorageManager::class.java)
        return sm.storageVolumes.mapNotNull { v ->
            val dir = v.directory ?: return@mapNotNull null
            LibraryIndex.Volume(dir.path, if (v.isPrimary) "Phone" else v.getDescription(app))
        }
    }

    fun contentUri(id: Long): Uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)

    fun trackId(id: String): Long? =
        if (MediaIds.isTrack(id)) MediaIds.uriOf(id)?.let { Uri.parse(it).lastPathSegment?.toLongOrNull() } else null

    private fun trackFrom(t: LibraryIndex.Track): MediaItem =
        trackItem(songId(t), t.title, t.artist, t.album, t.durationMs)

    private fun folderFrom(dir: String): MediaItem = folderItem(MediaIds.folder(dir), index().nameOf(dir))

    // ---- Chosen music folders ----

    /** The music folders the user chose, as paths; none means all music. Drops any that no longer hold music. */
    fun folders(): List<String> {
        val saved = (prefs.getString(FOLDERS, null) ?: "").split('\n').filter { it.startsWith("/") }
        val idx = index()
        return if (idx.size == 0) saved else saved.filter { idx.hasMusic(it) }
    }

    fun setFolder(path: String, replace: Boolean) {
        if (!path.startsWith("/") || path.contains("/../")) return
        val list = if (replace) listOf(path) else folders().filter { it != path } + path
        prefs.edit().putString(FOLDERS, list.joinToString("\n")).apply()
    }

    /** Points the music folders at or inside [from] to their place under [to], after a rename. */
    fun moveFolder(from: String, to: String) {
        val saved = (prefs.getString(FOLDERS, null) ?: "").split('\n').filter { it.startsWith("/") }
        prefs.edit().putString(FOLDERS, saved.map { FolderAccess.moved(it, from, to) }.joinToString("\n")).apply()
    }

    fun removeFolder(path: String) {
        prefs.edit().putString(FOLDERS, folders().filter { it != path }.joinToString("\n")).apply()
    }

    /** The top-level folders: the chosen ones, or every volume with music when none are chosen. */
    fun rootFolders(): List<MediaItem> {
        val chosen = folders()
        return if (chosen.isNotEmpty()) chosen.map(::folderFrom) else index().volumes().map { folderFrom(it.path) }
    }

    // ---- Browsing ----

    /**
     * What's inside [id]: subfolders then tracks; null if [id] isn't a folder. The root is the top-level
     * folders, or, when there's only one, what's inside it, so nobody has to open it first.
     */
    fun children(id: String): List<MediaItem>? {
        if (id == MediaIds.ROOT) {
            val top = rootFolders()
            return if (top.size == 1) children(top[0].mediaId) else top
        }
        if (!MediaIds.isFolder(id)) return null
        val dir = MediaIds.uriOf(id) ?: return null
        val idx = index()
        if (!idx.hasMusic(dir)) return emptyList()
        return idx.subfolders(dir).map(::folderFrom) + idx.tracks(dir).map(::trackFrom)
    }

    /** Whether a folder has subfolders, so its Android Auto screen is a grid. */
    fun hasSubfolders(id: String): Boolean =
        MediaIds.isFolder(id) && MediaIds.uriOf(id)?.let { index().subfolders(it).isNotEmpty() } == true

    /** Every track in a folder and its subfolders, in browsing order, or a track itself, ready for the queue. */
    fun tracks(id: String): List<MediaItem> = when {
        MediaIds.isTrack(id) -> listOfNotNull(item(id)).map(::queueItem)
        MediaIds.isFolder(id) -> index().tracksBelow(MediaIds.uriOf(id) ?: "", QueueState.MAX_TRACKS).map { queueItem(trackFrom(it)) }
        else -> emptyList()
    }

    fun item(id: String): MediaItem? = when {
        id == MediaIds.ROOT -> rootItem()
        MediaIds.isFolder(id) -> MediaIds.uriOf(id)?.takeIf { index().hasMusic(it) }?.let(::folderFrom)
        else -> trackId(id)?.let { index().track(it) }?.let(::trackFrom)
    }

    /** Tracks matching [query] by title, artist, album or file name, within the chosen folders. */
    fun search(query: String): List<MediaItem> = index().search(query, folders(), SEARCH_RESULTS).map(::trackFrom)

    /** Folders matching [query] inside the chosen music folders, as paths. */
    fun searchFolders(query: String): List<String> = index().searchFolders(query, folders(), SEARCH_RESULTS)

    /** Songs whose title, artist, album or file name match [query], inside the chosen music folders. */
    fun searchSongs(query: String, limit: Int): List<LibraryIndex.Track> =
        if (query.isBlank()) emptyList() else index().search(query, folders(), limit)

    /** The files behind a track, or every track in and below a folder (at most [limit]). */
    fun files(id: String, limit: Int): List<LibraryIndex.Track> = when {
        MediaIds.isTrack(id) -> listOfNotNull(trackId(id)?.let { index().track(it) })
        MediaIds.isFolder(id) -> MediaIds.uriOf(id)?.let { index().tracksBelow(it, limit) } ?: emptyList()
        else -> emptyList()
    }

    // ---- Albums and all songs, for Android Auto ----

    /** Every song in the chosen music folders, by title. */
    fun allSongs(): List<MediaItem> =
        CarRows.sorted(index().tracksWithin(folders())) { it.title }.map(::trackFrom)

    /** The albums in the chosen music folders, by name. */
    fun albums(): List<LibraryIndex.Album> = CarRows.sorted(index().albums(folders())) { it.name }

    fun albumSongs(id: Long): List<MediaItem>? = index().albums(folders()).find { it.id == id }?.tracks?.map(::trackFrom)

    /** An album's tile: browsed only, with its first song's artwork. */
    fun albumItem(a: LibraryIndex.Album): MediaItem = MediaItem.Builder().setMediaId(MediaIds.album(a.id)).setMediaMetadata(
        MediaMetadata.Builder().setTitle(a.name).setSubtitle(a.artist.ifBlank { null }).setIsBrowsable(true).setIsPlayable(false)
            .setArtworkUri(ArtworkProvider.uriFor(songId(a.tracks[0]))).setMediaType(MediaMetadata.MEDIA_TYPE_ALBUM).build()
    ).build()

    // ---- Playlists ----

    /** A playlist's entries for songs or folders (every song below), to add to it. */
    fun playlistEntries(ids: List<String>): List<M3u.Entry> = ids.filter(MediaIds::isValid).flatMap { id ->
        files(id, PlaylistStore.MAX).map { M3u.Entry(it.path, it.title, it.artist, it.durationMs) }
    }

    /** Each entry's song, or null where the file is gone from the library. */
    fun playlistSongs(p: M3u.Playlist): List<MediaItem?> {
        val idx = index()
        return p.entries.map { e -> idx.trackAt(e.path)?.let(::trackFrom) }
    }

    /** A playlist's tile: browsed only, with its first song's artwork. */
    fun playlistItem(s: PlaylistStore.Summary): MediaItem {
        val art = s.firstPath?.let { index().trackAt(it) }?.let { ArtworkProvider.uriFor(songId(it)) }
        return MediaItem.Builder().setMediaId(MediaIds.playlist(s.id)).setMediaMetadata(
            MediaMetadata.Builder().setTitle(s.name).setIsBrowsable(true).setIsPlayable(false)
                .setArtworkUri(art ?: ArtworkProvider.uriFor(MediaIds.playlist(s.id))).setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST).build()
        ).build()
    }

    /** A song's media ID. */
    fun songId(t: LibraryIndex.Track): String = MediaIds.track(contentUri(t.id).toString())

    /** Tracks in a folder and everything below it. */
    fun countBelow(dir: String): Int = index().countBelow(dir)

    /**
     * Tracks to take artwork from, in order: the track itself, or for a folder the first few tracks
     * of each folder in or below it (up to [max]), so a song or subfolder without a picture doesn't
     * leave the whole folder without one.
     */
    fun artworkTracks(id: String, max: Int = 24): List<Uri> {
        val idx = index()
        if (MediaIds.isTrack(id)) return listOfNotNull(trackId(id)?.takeIf { idx.track(it) != null }?.let(::contentUri))
        val dir = MediaIds.uriOf(id)?.takeIf { MediaIds.isFolder(id) && idx.hasMusic(it) } ?: return emptyList()
        val out = ArrayList<Uri>()
        fun walk(d: String, depth: Int) {
            if (out.size >= max || depth > 8) return
            idx.tracks(d).take(PER_FOLDER).forEach { if (out.size < max) out += contentUri(it.id) }
            for (sub in idx.subfolders(d)) { if (out.size >= max) return; walk(sub, depth + 1) }
        }
        walk(dir, 0)
        return out
    }

    // ---- The folder chooser in Settings ----

    /** Folders for the chooser: the volumes for "", otherwise what's inside [dir]; each with its track count. */
    fun chooserFolders(dir: String): List<Pair<String, Int>> {
        val idx = index()
        val dirs = if (dir.isEmpty()) idx.volumes().map { it.path } else idx.subfolders(dir)
        return dirs.map { it to idx.countBelow(it) }
    }

    fun nameOf(dir: String) = index().nameOf(dir)

}
