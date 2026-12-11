package app.musicplayer

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract

/**
 * Write access to music folders, granted once through Android's folder picker, so a folder inside
 * one can be renamed. Grants are kept by Android across restarts; this maps them to file paths.
 */
class FolderAccess(context: Context) {
    private val app = context.applicationContext

    companion object {
        private const val AUTHORITY = "com.android.externalstorage.documents"
        private const val PRIMARY = "/storage/emulated/0"

        /** The file path of an external storage document id ("primary:Music" → /storage/emulated/0/Music). */
        fun pathOf(docId: String): String? {
            val colon = docId.indexOf(':')
            if (colon <= 0) return null
            val volume = docId.substring(0, colon)
            val base = if (volume == "primary") PRIMARY else "/storage/$volume"
            val rest = docId.substring(colon + 1).trim('/')
            return if (rest.isEmpty()) base else "$base/$rest"
        }

        /** The document id of a file path, or null if it isn't on external storage. */
        fun docIdOf(path: String): String? {
            val p = path.trimEnd('/')
            if (p == PRIMARY || p.startsWith("$PRIMARY/")) return "primary:" + p.removePrefix(PRIMARY).trimStart('/')
            if (!p.startsWith("/storage/")) return null
            val parts = p.removePrefix("/storage/").split('/', limit = 2)
            if (parts[0].isEmpty() || parts[0] == "emulated" || parts[0] == "self") return null
            return parts[0] + ":" + parts.getOrElse(1) { "" }
        }

        /** Whether [name] can be a folder's new name. */
        fun validName(name: String) =
            name.isNotBlank() && name.length <= 200 && name.trim() !in setOf(".", "..") && name.none { it == '/' || it == '\u0000' }

        /** [path] with the [from] folder at its start replaced by [to]; unchanged if it isn't under [from]. */
        fun moved(path: String, from: String, to: String) = when {
            path == from -> to
            path.startsWith("$from/") -> to + path.substring(from.length)
            else -> path
        }
    }

    /** The granted folders: each one's tree URI and path. */
    private fun grants(): List<Pair<Uri, String>> = app.contentResolver.persistedUriPermissions
        .filter { it.isWritePermission && it.uri.authority == AUTHORITY }
        .mapNotNull { p ->
            try { pathOf(DocumentsContract.getTreeDocumentId(p.uri))?.let { p.uri to it } } catch (e: Exception) { null }
        }

    /** The grant a folder inside it can be renamed through, or null. The granted folder itself can't be. */
    private fun treeFor(path: String): Uri? = grants().firstOrNull { (_, root) -> path.startsWith("$root/") }?.first

    fun canRename(path: String) = treeFor(path) != null

    /** Whether [path] and everything in it is covered, so choosing it as a music folder needs no prompt. */
    fun covers(path: String) = grants().any { (_, root) -> path == root || path.startsWith("$root/") }

    /** Android's folder picker, opening at [path] where it can. */
    fun pickIntent(path: String): Intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        docIdOf(path)?.let { putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUri(AUTHORITY, it)) }
    }

    /** Keeps the grant the picker answered with. */
    fun keep(tree: Uri) {
        app.contentResolver.takePersistableUriPermission(
            tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        )
    }

    /** Renames the folder at [path] to [name]; its new path. Throws if it can't. */
    fun rename(path: String, name: String): String {
        val tree = requireNotNull(treeFor(path)) { "No access" }
        val doc = DocumentsContract.buildDocumentUriUsingTree(tree, requireNotNull(docIdOf(path)))
        val renamed = requireNotNull(DocumentsContract.renameDocument(app.contentResolver, doc, name.trim())) { "Not renamed" }
        return pathOf(DocumentsContract.getDocumentId(renamed)) ?: (path.substringBeforeLast('/') + "/" + name.trim())
    }
}
