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
            ?: genreRows(parentId)
            ?: MediaIds.songsFolder(parentId)?.let(::songRows)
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
     * (or one Music tab for them all, when there are too many), then Playlists and Genres.
     * The build stamp goes under the first one, so the car shows which build is running.
     */
    private fun root(): List<MediaItem> {
        val folders = library.rootFolders()
        val others = listOfNotNull(
            if (playlists.isEmpty()) null
            else tab(MediaIds.PLAYLISTS, "Playlists", R.drawable.ic_tab_playlists, MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS, grid = true),
            if (library.genres().isEmpty()) null
            else tab(MediaIds.GENRES, "Genres", R.drawable.ic_tab_genres, MediaMetadata.MEDIA_TYPE_FOLDER_GENRES, grid = true)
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

    /** The genre screens: the genres as tiles (each a list), or one genre's songs. */
    private fun genreRows(parentId: String): List<MediaItem>? {
        if (parentId == MediaIds.GENRES) return library.genres().map { library.genreItem(it).withStyle(grid = false) }
        return MediaIds.genreOf(parentId)?.let(library::genreSongs)?.let { playRows(parentId) + it }
    }

    /** The rows of a "Songs" tile: the folder's own tracks, as a list (Play all and Shuffle all are on the folder's screen). */
    private fun songRows(folderId: String): List<MediaItem>? =
        library.children(folderId)?.filterNot(Library::isFolderItem)?.map(::queueable)
}
