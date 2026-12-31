package app.musicplayer

/** Decisions behind Android Auto's browse rows, kept free of Android types so they can be tested. */
object CarRows {
    /**
     * The folder whose "Play all" row heads the listing of [parentId], or null for none: the root
     * shows one only when it stands in for a single music folder, and an empty folder never does.
     */
    fun playAllFolder(parentId: String, singleRootFolder: String?, childCount: Int): String? {
        if (childCount == 0) return null
        return if (parentId == MediaIds.ROOT) singleRootFolder else parentId.takeIf { MediaIds.isFolder(it) }
    }

    /** What the Add to queue action may queue: a folder or a track id, never the root or junk. */
    fun queueTarget(id: String?): String? =
        id?.takeIf { (MediaIds.isFolder(it) || MediaIds.isTrack(it)) && MediaIds.isValid(it) }

    // The most tabs we use. Android Auto shows four; the other two are left free.
    const val MAX_TABS = 2

    /** Whether the music folders share one Music tab, as a tab each, with the [others], would be over [MAX_TABS]. */
    fun foldersShareATab(folders: Int, others: Int): Boolean = folders > 1 && folders + others > MAX_TABS

    /** How one Android Auto screen is laid out. */
    data class Plan(val grid: Boolean, val playAll: String?, val songs: String?)

    /**
     * A screen holds either tiles or a list, never both, since Android Auto squeezes tiles shown
     * beside list rows into a strip. A screen with subfolders is a grid: Play all, the subfolders,
     * and the folder's own tracks behind a "Songs" tile. A screen of tracks only is a list.
     */
    fun plan(parentId: String, singleRootFolder: String?, folders: Int, tracks: Int): Plan {
        val folder = playAllFolder(parentId, singleRootFolder, folders + tracks)
        val grid = folders > 0
        return Plan(grid, folder, if (grid && tracks > 0) folder?.let(MediaIds::songs) else null)
    }
}
