package app.musicplayer

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Size
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

/**
 * Serves artwork to Android Auto and other controllers. A track's picture is the one embedded in it
 * (or its album's); a folder's is the first one found among its subfolders' tracks. Extracted once into the cache. Not
 * exported: controllers get read access by a grant from [PlaybackService].
 */
class ArtworkProvider : ContentProvider() {
    companion object {
        const val AUTHORITY = "app.musicplayer.art"
        val BASE: Uri = Uri.parse("content://$AUTHORITY/")
        private const val SIZE = 512

        fun uriFor(mediaId: String): Uri = BASE.buildUpon().appendPath(mediaId).build()
    }

    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("Read only")
        val ctx = context ?: throw FileNotFoundException()
        val id = uri.lastPathSegment ?: throw FileNotFoundException()
        // Only tracks in the music library, and folders holding them.
        val dir = File(ctx.cacheDir, "art").apply { mkdirs() }
        val folder = MediaIds.isFolder(id)
        if (folder) Library.folderArt(id)?.let { known ->
            if (known == Uri.EMPTY) throw FileNotFoundException()
            try { return open(dir, known) } catch (e: FileNotFoundException) { Library.forgetFolderArt(id) }
        }
        val tracks = Library(ctx).artworkTracks(id)
        if (tracks.isEmpty()) throw FileNotFoundException()
        // A folder takes the first picture found among its tracks.
        for (track in tracks) {
            try {
                val pfd = open(dir, track)
                if (folder) Library.rememberFolderArt(id, track)
                return pfd
            } catch (e: FileNotFoundException) { /* try the next */ }
        }
        if (folder) Library.rememberFolderArt(id, null)
        throw FileNotFoundException()
    }

    private fun open(dir: File, track: Uri): ParcelFileDescriptor {
        val name = Covers.cacheName(track.toString())
        val file = File(dir, "$name.jpg")
        val none = File(dir, "$name.none")
        if (none.exists()) throw FileNotFoundException()
        if (!file.exists()) {
            val bytes = picture(track)
            if (bytes == null) {
                // Remembered, so a track without a picture isn't read again for every list.
                none.createNewFile()
                throw FileNotFoundException()
            }
            val tmp = File(dir, "$name.tmp")
            tmp.writeBytes(bytes)
            tmp.renameTo(file)
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private fun picture(track: Uri): ByteArray? {
        val ctx = context ?: return null
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                val bmp = ctx.contentResolver.loadThumbnail(track, Size(SIZE, SIZE), null)
                return java.io.ByteArrayOutputStream().use { out ->
                    bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
                    out.toByteArray()
                }
            } catch (e: IOException) {
                return null
            } catch (e: RuntimeException) {
                // Fall through to reading the file.
            }
        }
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(ctx, track)
            r.embeddedPicture
        } catch (e: RuntimeException) {
            null
        } finally {
            try { r.release() } catch (e: IOException) { /* nothing to free */ }
        }
    }

    override fun getType(uri: Uri): String = "image/jpeg"
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
