package app.musicplayer

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.SessionCommand

/**
 * Everything Android Auto is shown when it browses: its screens' rows, their layout hints (grid or
 * list) and the Add to queue action. The phone's own screens never come through here; the decisions
 * behind the rows are in [CarRows]. See docs/ANDROID_AUTO_DESIGN.md before changing any of it.
 */
@OptIn(UnstableApi::class)
class CarScreens(
    private val context: Context,
    private val library: Library,
    private val playlists: PlaylistStore,
    private val addToQueue: SessionCommand,
) {
    companion object {
        // Android Auto layout hints: 1 is a list, 2 a grid.
        private const val STYLE_BROWSABLE = "android.media.browse.CONTENT_STYLE_BROWSABLE_HINT"
        private const val STYLE_PLAYABLE = "android.media.browse.CONTENT_STYLE_PLAYABLE_HINT"
        // The same for one row, over its screen's hint.
        private const val STYLE_ITEM = "android.media.browse.CONTENT_STYLE_SINGLE_ITEM_HINT"
        private const val STYLE_LIST = 1
        private const val STYLE_GRID = 2

        /** Layout hints: on the root's extras they set the root screen, on a folder's its screen. */
        fun styleExtras(grid: Boolean) = Bundle().apply {
            putInt(STYLE_BROWSABLE, if (grid) STYLE_GRID else STYLE_LIST)
            putInt(STYLE_PLAYABLE, if (grid) STYLE_GRID else STYLE_LIST)
        }
    }

    /** The Add to queue action Android Auto shows on each row that lists it (see [queueable]). */
    fun queueButton(): CommandButton = CommandButton.Builder(CommandButton.ICON_UNDEFINED)
        .setDisplayName("Add to queue")
        .setSessionCommand(addToQueue)
        .setCustomIconResId(R.drawable.ic_queue_add)
        .build()

    /** The root's extras: grid when the root holds folders, a list otherwise. */
    fun rootExtras(): Bundle = styleExtras(library.children(MediaIds.ROOT)?.any(Library::isFolderItem) == true)

    /** The rows of the car screen [parentId], or null if it isn't one. */
    fun children(parentId: String): List<MediaItem>? =
        playlistRows(parentId)
            ?: MediaIds.songsFolder(parentId)?.let(::songRows)
            ?: albumRows(parentId)
            ?: allSongRows(parentId)
            ?: (if (parentId == MediaIds.ROOT) root() else null)
            ?: (if (parentId == MediaIds.FOLDERS) library.rootFolders().map(::queueable) else null)
            ?: (if (MediaIds.isValid(parentId)) library.children(parentId) else null)?.let { rows(parentId, it) }

    /** A car row: the Add to queue action, and for a folder whether its own screen is a grid or a list. */
    private fun queueable(item: MediaItem): MediaItem {
        val extras = Bundle(item.mediaMetadata.extras ?: Bundle.EMPTY).apply {
            if (Library.isFolderItem(item)) putAll(styleExtras(library.hasSubfolders(item.mediaId)))
        }
        val meta = item.mediaMetadata.buildUpon().setExtras(extras).setSupportedCommands(listOf(addToQueue.customAction))
        return item.buildUpon().setMediaMetadata(meta.build()).build()
    }

    /** The Play all and Shuffle all rows for [target]. */
    private fun playRows(target: String): List<MediaItem> = listOf(
        playRow(MediaIds.playAll(target), "Play all", ArtworkProvider.PLAY_ALL_URI), shuffleRow(target)
    )

    private fun shuffleRow(target: String) = playRow(MediaIds.shuffleAll(target), "Shuffle all", ArtworkProvider.SHUFFLE_ALL_URI)

    private fun playRow(id: String, title: String, art: Uri): MediaItem = MediaItem.Builder().setMediaId(id).setMediaMetadata(
        MediaMetadata.Builder().setTitle(title)
            .setIsBrowsable(false).setIsPlayable(true)
            .setArtworkUri(art).setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST).build()
    ).build()

    /**
     * A screen's rows (see [CarRows.plan]): every folder and track carries the Add to queue action,
     * and every folder tells the host whether its own screen is a grid or a list.
     */
    private fun rows(parentId: String, children: List<MediaItem>): List<MediaItem> {
        val folders = children.filter(Library::isFolderItem)
        val tracks = children.filterNot(Library::isFolderItem)
        val single = if (parentId == MediaIds.ROOT) library.rootFolders().singleOrNull()?.mediaId else null
        val plan = CarRows.plan(parentId, single, folders.size, tracks.size)
        val art = plan.playAll?.let(ArtworkProvider::uriFor)
        val play = plan.playAll?.let(::playRows).orEmpty()
        val songs = plan.songs?.let {
            MediaItem.Builder().setMediaId(it).setMediaMetadata(
                MediaMetadata.Builder().setTitle("Songs")
                    .setIsBrowsable(true).setIsPlayable(false).setArtworkUri(art)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                    .setExtras(styleExtras(grid = false)).build()
            ).build()
        }
        val shown = if (songs != null) folders else children
        return play + shown.map(::queueable) + listOfNotNull(songs)
    }

    /**
     * The first screen, whose rows Android Auto turns into tabs: the chosen music folders themselves
     * (or one Music tab for them all, when they'd push the others out), then Playlists, Albums and
     * All songs. The build stamp goes under the first one, so the car shows which build is running.
     */
    private fun root(): List<MediaItem> {
        val folders = library.rootFolders()
        val hasMusic = library.index().tracksWithin(library.folders()).isNotEmpty()
        val others = listOfNotNull(
            if (playlists.isEmpty()) null
            else tab(MediaIds.PLAYLISTS, "Playlists", R.drawable.ic_tab_playlists, MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS, grid = true),
            if (!hasMusic) null
            else tab(MediaIds.ALBUMS, "Albums", R.drawable.ic_tab_albums, MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS, grid = true),
            if (!hasMusic) null
            else tab(MediaIds.ALL_SONGS, "All songs", R.drawable.ic_art_track, MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, grid = false)
        )
        val music = if (CarRows.foldersShareATab(folders.size, others.size))
            listOf(tab(MediaIds.FOLDERS, "Music", R.drawable.ic_art_folder, MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, grid = true))
        else folders.map { f ->
            val row = queueable(f)
            row.buildUpon().setMediaMetadata(row.mediaMetadata.buildUpon().setArtworkUri(iconUri(R.drawable.ic_art_folder)).build()).build()
        }
        return music.mapIndexed { i, row ->
            if (i > 0) row else row.buildUpon().setMediaMetadata(
                row.mediaMetadata.buildUpon().setSubtitle(BuildStamp.of(context)).build()
            ).build()
        } + others
    }

    private fun tab(id: String, title: String, icon: Int, type: Int, grid: Boolean): MediaItem =
        MediaItem.Builder().setMediaId(id).setMediaMetadata(
            MediaMetadata.Builder().setTitle(title).setIsBrowsable(true).setIsPlayable(false)
                .setArtworkUri(iconUri(icon)).setMediaType(type).setExtras(styleExtras(grid)).build()
        ).build()

    /** A tab's icon, which Android Auto tints itself. */
    private fun iconUri(icon: Int): Uri = Uri.Builder().scheme(ContentResolver.SCHEME_ANDROID_RESOURCE)
        .authority(context.packageName).appendPath("drawable").appendPath(context.resources.getResourceEntryName(icon)).build()

    /** The album screens: the albums as tiles (by letter when there are many), or one album's songs. */
    private fun albumRows(parentId: String): List<MediaItem>? {
        MediaIds.albumOf(parentId)?.let { id -> return library.albumSongs(id)?.let { playRows(parentId) + it } }
        return grouped(parentId, MediaIds.ALBUMS, grid = true) {
            library.albums().map { a -> library.albumItem(a).withStyle(grid = false) }
        }
    }

    /** All songs: Shuffle all, then the songs, by letter when there are many. */
    private fun allSongRows(parentId: String): List<MediaItem>? {
        val rows = grouped(parentId, MediaIds.ALL_SONGS, grid = false, library::allSongs) ?: return null
        return if (parentId == MediaIds.ALL_SONGS && rows.isNotEmpty()) listOf(shuffleRow(MediaIds.ALL_SONGS)) + rows else rows
    }

    /** The screen [parentId] of the list [listId]: its items or its letters, or one letter's items; null if it's neither. */
    private fun grouped(parentId: String, listId: String, grid: Boolean, load: () -> List<MediaItem>): List<MediaItem>? {
        val key = MediaIds.groupOf(parentId, listId)
        if (parentId != listId && key == null) return null
        val items = load()
        val groups = CarRows.groups(items.map { it.mediaMetadata.title.toString() })
        if (key != null) return groups?.find { it.key == key }?.items?.map(items::get)
        return groups?.map { g ->
            MediaItem.Builder().setMediaId(MediaIds.group(listId, g.key)).setMediaMetadata(
                MediaMetadata.Builder().setTitle(g.label).setIsBrowsable(true).setIsPlayable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                    // Letters are text-only rows, even on a screen that's otherwise a grid.
                    .setExtras(styleExtras(grid).apply { putInt(STYLE_ITEM, STYLE_LIST) }).build()
            ).build()
        } ?: items
    }

    private fun MediaItem.withStyle(grid: Boolean): MediaItem =
        buildUpon().setMediaMetadata(mediaMetadata.buildUpon().setExtras(styleExtras(grid)).build()).build()

    /** The playlist screens: the playlists as tiles (each a list), or one playlist's songs. */
    private fun playlistRows(parentId: String): List<MediaItem>? {
        if (parentId == MediaIds.PLAYLISTS) return playlists.list().map { library.playlistItem(it).withStyle(grid = false) }
        val id = MediaIds.playlistOf(parentId) ?: return null
        val songs = playlists.read(id)?.let { library.playlistSongs(it).filterNotNull() } ?: return null
        if (songs.isEmpty()) return emptyList()
        return playRows(parentId) + songs
    }

    /** The rows of a "Songs" tile: the folder's own tracks, as a list (Play all and Shuffle all are on the folder's screen). */
    private fun songRows(folderId: String): List<MediaItem>? =
        library.children(folderId)?.filterNot(Library::isFolderItem)?.map(::queueable)
}
