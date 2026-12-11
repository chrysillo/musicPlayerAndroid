package app.musicplayer

import org.json.JSONArray
import org.json.JSONObject

/**
 * The page's search answer: folders whose name matches, each with the folders to open to reach it
 * from the first screen (so Back walks up through them), then songs whose tags or file name match.
 */
class SearchResults(private val library: Library) {
    /** Folders as [{ id, name, where, count, chain }] and songs as [{ id, name, sub, folder, where, bad }]. */
    fun find(query: String, maxSongs: Int): Pair<JSONArray, JSONArray> {
        val chosen = library.folders()
        val list = JSONArray()
        library.searchFolders(query).forEach { dir ->
            val top = SearchPaths.top(dir, chosen) ?: return@forEach
            if (dir == top) return@forEach
            val chain = JSONArray()
            SearchPaths.chain(top, dir).forEach { d ->
                chain.put(JSONObject().put("id", MediaIds.folder(d)).put("name", library.nameOf(d)))
            }
            list.put(
                JSONObject().put("id", MediaIds.folder(dir)).put("name", library.nameOf(dir))
                    .put("where", SearchPaths.where(top, dir.substringBeforeLast('/')))
                    .put("count", library.countBelow(dir)).put("chain", chain)
            )
        }
        val songs = JSONArray()
        library.searchSongs(query, maxSongs).forEach { t ->
            val top = SearchPaths.top(t.dir, chosen) ?: return@forEach
            songs.put(
                JSONObject().put("id", library.songId(t)).put("name", t.title.ifBlank { t.fileName })
                    .put("sub", t.artist).put("folder", MediaIds.folder(t.dir))
                    .put("where", SearchPaths.where(top, t.dir))
                    .put("bad", Library.isUnplayable(library.songId(t)))
            )
        }
        return list to songs
    }
}
