package app.musicplayer

/**
 * Where a search result sits, for the page: the first-screen folder it's reached from, the folders
 * to open on the way, and the path shown under its name. Paths are absolute folder paths.
 */
object SearchPaths {
    /**
     * The folder whose contents are the first screen above [dir]: with one music folder, that folder
     * itself; with several, the folder holding the chosen one. Null when [dir] is outside all of them.
     */
    fun top(dir: String, chosen: List<String>): String? {
        val root = chosen.firstOrNull { dir == it || dir.startsWith("$it/") } ?: return null
        return if (chosen.size == 1) root else root.substringBeforeLast('/')
    }

    /** The folders to open, from the first screen down to [dir] itself. Empty when [dir] is [top]. */
    fun chain(top: String, dir: String): List<String> {
        if (dir == top || !dir.startsWith("$top/")) return emptyList()
        var d = top
        return dir.removePrefix("$top/").split('/').map { d = "$d/$it"; d }
    }

    /** [dir] relative to [top], or "" when it is [top]. */
    fun where(top: String, dir: String): String = if (dir.length > top.length) dir.removePrefix("$top/") else ""
}
