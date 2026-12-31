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
 * (or its album's); a folder's is the one chosen for it, else the first one found among its subfolders' tracks. Extracted once into the cache. Not
 * exported: controllers get read access by a grant from [PlaybackService].
 */
class ArtworkProvider : ContentProvider() {
    companion object {
        const val AUTHORITY = "app.musicplayer.art"
        val BASE: Uri = Uri.parse("content://$AUTHORITY/")
        private const val SIZE = 512

        // Bumped when what's served for an id changes, since Android Auto caches pictures (and failures) by URI.
        private const val VERSION = "2"

        fun uriFor(mediaId: String): Uri {
            val b = BASE.buildUpon().appendPath(mediaId).appendQueryParameter("v", VERSION)
            // A folder's chosen cover is part of its URI, so a new choice isn't served from Android Auto's cache.
            if (MediaIds.isFolder(mediaId)) FolderCovers.get(mediaId)?.let { b.appendQueryParameter("c", Covers.cacheName(it)) }
            return b.build()
        }

        /** For the phone's own page, which draws its own fallback: no picture means not found. */
        fun uriForPage(mediaId: String): Uri = uriFor(mediaId).buildUpon().appendQueryParameter(NO_PLACEHOLDER, "1").build()
        private const val NO_PLACEHOLDER = "bare"

        // The "Play all" tile's picture: a play symbol, so it doesn't look like another folder.
        private const val PLAY_ALL = "icon-play-all"
        val PLAY_ALL_URI: Uri = BASE.buildUpon().appendPath(PLAY_ALL).build()
        private const val SHUFFLE_ALL = "icon-shuffle-all"
        val SHUFFLE_ALL_URI: Uri = BASE.buildUpon().appendPath(SHUFFLE_ALL).build()
    }

    override fun onCreate(): Boolean {
        context?.let(FolderCovers::init)
        return true
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("Read only")
        val ctx = context ?: throw FileNotFoundException()
        val id = uri.lastPathSegment ?: throw FileNotFoundException()
        if (id == PLAY_ALL) return playAllIcon(ctx)
        if (id == SHUFFLE_ALL) return shuffleAllIcon(ctx)
        // Anything without a picture of its own gets a plain folder or note tile, not a blank one.
        return try { artFor(ctx, id) } catch (e: FileNotFoundException) {
            if (uri.getQueryParameter(NO_PLACEHOLDER) != null) throw e
            placeholder(ctx, MediaIds.isFolder(id))
        }
    }

    private fun artFor(ctx: android.content.Context, id: String): ParcelFileDescriptor {
        // Only tracks in the music library, and folders holding them.
        val dir = File(ctx.cacheDir, "art").apply { mkdirs() }
        val folder = MediaIds.isFolder(id)
        // A cover chosen for the folder comes first; should its song be gone, the first one found is used.
        if (folder) FolderCovers.get(id)?.let { chosen ->
            val track = MediaIds.uriOf(chosen)?.let(Uri::parse)
            if (track != null) try { return open(dir, track) } catch (e: FileNotFoundException) { /* fall back */ }
        }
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

    private fun playAllIcon(ctx: android.content.Context): ParcelFileDescriptor {
        val file = File(ctx.cacheDir, "play_all.png")
        if (!file.exists()) {
            val tmp = File(ctx.cacheDir, "play_all.tmp")
            ctx.resources.openRawResource(R.raw.play_all).use { input -> tmp.outputStream().use { input.copyTo(it) } }
            tmp.renameTo(file)
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    /** The "Shuffle all" picture, in the colour and size of the "Play all" one, drawn once into the cache. */
    private fun shuffleAllIcon(ctx: android.content.Context): ParcelFileDescriptor {
        val file = File(ctx.cacheDir, "shuffle_all.png")
        if (!file.exists()) {
            val bmp = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
            val icon = ctx.getDrawable(R.drawable.ic_shuffle_all) ?: throw FileNotFoundException()
            val inset = SIZE / 3
            icon.setBounds(inset, inset, SIZE - inset, SIZE - inset)
            icon.setTint(0xFF202020.toInt())
            icon.draw(android.graphics.Canvas(bmp))
            val tmp = File(ctx.cacheDir, "shuffle_all.tmp")
            tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            tmp.renameTo(file)
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    /** A grey tile with a folder or music note on it, drawn once into the cache. */
    private fun placeholder(ctx: android.content.Context, folder: Boolean): ParcelFileDescriptor {
        val file = File(ctx.cacheDir, if (folder) "art_folder.jpg" else "art_track.jpg")
        if (!file.exists()) {
            val bmp = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bmp)
            canvas.drawColor(0xFF3A3A3C.toInt())
            val icon = ctx.getDrawable(if (folder) R.drawable.ic_art_folder else R.drawable.ic_art_track)
                ?: throw FileNotFoundException()
            val inset = SIZE * 3 / 10
            icon.setBounds(inset, inset, SIZE - inset, SIZE - inset)
            icon.setTint(0xFFB0B0B5.toInt())
            icon.draw(canvas)
            val tmp = File(ctx.cacheDir, "art_placeholder.tmp")
            tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            tmp.renameTo(file)
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private fun open(dir: File, track: Uri): ParcelFileDescriptor {
        val name = Covers.cacheName(track.toString())
        val file = File(dir, "$name.jpg")
        val none = File(dir, "$name.none")
        // Reading the song itself gives way to playback; pictures already in the cache don't wait.
        if (!file.exists() && !none.exists()) CardReads.shared.afterPlayback { extract(track, dir, name, file, none) }
        if (!file.exists()) throw FileNotFoundException()
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    /** Puts [track]'s picture in the cache as [file], or leaves [none] if it hasn't one. */
    private fun extract(track: Uri, dir: File, name: String, file: File, none: File) {
        // Another request for the same picture may have fetched it while this one waited.
        if (file.exists() || none.exists()) return
        val bytes = picture(track)
        if (bytes == null) {
            // Remembered, so a track without a picture isn't read again for every list.
            none.createNewFile()
            return
        }
        val tmp = File(dir, "$name.tmp")
        tmp.writeBytes(bytes)
        tmp.renameTo(file)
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

    override fun getType(uri: Uri): String = if (uri == PLAY_ALL_URI || uri == SHUFFLE_ALL_URI) "image/png" else "image/jpeg"
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
