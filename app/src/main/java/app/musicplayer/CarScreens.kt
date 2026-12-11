package app.musicplayer

import android.content.Context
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
            ?: (if (parentId == MediaIds.ROOT) root() else null)
            ?: (if (MediaIds.isValid(parentId)) library.children(parentId) else null)?.let { rows(parentId, it) }

    /** A car row: the Add to queue action, and for a folder whether its own screen is a grid or a list. */
    private fun queueable(item: MediaItem): MediaItem {
        val extras = Bundle(item.mediaMetadata.extras ?: Bundle.EMPTY).apply {
            if (Library.isFolderItem(item)) putAll(styleExtras(library.hasSubfolders(item.mediaId)))
        }
        val meta = item.mediaMetadata.buildUpon().setExtras(extras).setSupportedCommands(listOf(addToQueue.customAction))
        return item.buildUpon().setMediaMetadata(meta.build()).build()
    }

    private fun playAllRow(id: String): MediaItem = MediaItem.Builder().setMediaId(id).setMediaMetadata(
        MediaMetadata.Builder().setTitle("Play all")
            .setIsBrowsable(false).setIsPlayable(true)
            .setArtworkUri(ArtworkProvider.PLAY_ALL_URI).setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST).build()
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
        val playAll = plan.playAll?.let { playAllRow(MediaIds.playAll(it)) }
        val songs = plan.songs?.let {
            MediaItem.Builder().setMediaId(it).setMediaMetadata(
                MediaMetadata.Builder().setTitle("Songs")
                    .setIsBrowsable(true).setIsPlayable(false).setArtworkUri(art)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                    .setExtras(styleExtras(grid = false)).build()
            ).build()
        }
        val shown = if (songs != null) folders else children
        return listOfNotNull(playAll) + shown.map(::queueable) + listOfNotNull(songs)
    }

    /**
     * The first screen: the chosen music folders themselves, not what's inside them. Android Auto
     * turns the first screen's folders into tabs along the top, so one folder ("Music") gives a
     * single tab instead of a bar of subfolders; its own screen is then the grid. The build stamp
     * goes under the first one, so the car shows which build is running.
     */
    private fun root(): List<MediaItem> = library.rootFolders().mapIndexed { i, item ->
        val row = queueable(item)
        if (i > 0) row else row.buildUpon().setMediaMetadata(
            row.mediaMetadata.buildUpon().setSubtitle(BuildStamp.of(context)).build()
        ).build()
    } + listOfNotNull(playlistsTab())

    /** The Playlists tab beside the music folder(s), once there's a playlist. */
    private fun playlistsTab(): MediaItem? = if (playlists.isEmpty()) null else MediaItem.Builder()
        .setMediaId(MediaIds.PLAYLISTS).setMediaMetadata(
            MediaMetadata.Builder().setTitle("Playlists").setIsBrowsable(true).setIsPlayable(false)
                .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS)
                .setExtras(styleExtras(grid = true)).build()
        ).build()

    /** The playlist screens: the playlists as tiles (each a list), or one playlist's Play all and songs. */
    private fun playlistRows(parentId: String): List<MediaItem>? {
        if (parentId == MediaIds.PLAYLISTS) return playlists.list().map { s ->
            val tile = library.playlistItem(s)
            tile.buildUpon().setMediaMetadata(tile.mediaMetadata.buildUpon().setExtras(styleExtras(grid = false)).build()).build()
        }
        val id = MediaIds.playlistOf(parentId) ?: return null
        val songs = playlists.read(id)?.let { library.playlistSongs(it).filterNotNull() } ?: return null
        if (songs.isEmpty()) return emptyList()
        return listOf(playAllRow(MediaIds.playAll(parentId))) + songs
    }

    /** The rows of a "Songs" tile: the folder's own tracks, as a list (its Play all is on the folder's screen). */
    private fun songRows(folderId: String): List<MediaItem>? =
        library.children(folderId)?.filterNot(Library::isFolderItem)?.let { tracks ->
            rows(folderId, tracks).filterNot { MediaIds.playAllFolder(it.mediaId) != null }
        }
}
