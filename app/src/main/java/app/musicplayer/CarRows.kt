package app.musicplayer

import java.text.Normalizer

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

    // The most tabs Android Auto shows.
    const val MAX_TABS = 4
    // The most rows on one screen of Albums or All songs: a much longer list is cut short on its way to the car.
    const val MAX_ROWS = 150

    /** Whether the music folders share one Music tab, as a tab each would push the [others] out. */
    fun foldersShareATab(folders: Int, others: Int): Boolean = folders > 1 && folders + others > MAX_TABS

    /** Part of a long list: the row that opens it and the positions of its items. */
    data class Group(val key: String, val label: String, val items: List<Int>)

    /** What a name is sorted by: no accents, case or leading punctuation. */
    private fun sortKey(name: String): String =
        Normalizer.normalize(name, Normalizer.Form.NFD).filterNot { Character.getType(it) == Character.NON_SPACING_MARK.toInt() }
            .lowercase().let { n -> n.dropWhile { !it.isLetterOrDigit() }.ifEmpty { n } }

    fun <T> sorted(items: List<T>, name: (T) -> String): List<T> =
        items.map { sortKey(name(it)) to it }.sortedWith { a, b -> MediaIds.natural(a.first, b.first) }.map { it.second }

    /**
     * Splits a sorted list by first letter ("#" for the rest), or null if it fits on one screen.
     * A letter too long for one screen becomes several rows, such as "Sa – Sl".
     */
    fun groups(names: List<String>, max: Int = MAX_ROWS): List<Group>? {
        if (names.size <= max) return null
        val keys = names.map(::sortKey)
        val letters = names.indices.groupBy { i -> keys[i].firstOrNull()?.takeIf(Char::isLetter)?.uppercase() ?: "#" }
        return letters.toSortedMap().flatMap { (letter, items) ->
            val parts = items.chunked(max)
            parts.mapIndexed { n, part ->
                val label = if (parts.size == 1) letter else {
                    val (from, to) = listOf(part.first(), part.last()).map { i -> keys[i].take(2).trim().replaceFirstChar(Char::uppercase) }
                    if (from == to) from else "$from – $to"
                }
                Group("$letter$n", label, part)
            }
        }
    }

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
