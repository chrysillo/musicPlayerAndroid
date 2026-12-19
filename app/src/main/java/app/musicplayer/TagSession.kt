package app.musicplayer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.net.Uri
import android.util.Base64
import android.util.Log
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.concurrent.Executors
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * The tag editor's work behind the page: the picture chosen for the edit being made, and writing an
 * edit into the files. Runs on its own thread and holds only the application context, so a save
 * carries on, without leaking the activity, if the activity goes away mid-way. [js] sends a call to
 * the page; [toast] a message.
 */
class TagSession(context: Context, private val library: Library, private val js: (String) -> Unit, private val toast: (String) -> Unit) {
    private val app = context.applicationContext
    private val tags = TagEditor(app)
    private val worker = Executors.newSingleThreadExecutor()
    // Kept on disk too, so an edit confirmed after the activity was recreated still has its picture.
    private val pickedFile = File(app.cacheDir, "picked.jpg")

    /** The picture chosen for the edit being made, scaled down and as JPEG; cleared when an edit starts. */
    @Volatile var picked: ByteArray? = null
        private set

    fun execute(task: () -> Unit) = worker.execute(task)

    /** Whether a save is under way, from asking Android's permission until the files are re-read. */
    val busy: Boolean get() = lock.busy(SystemClock.elapsedRealtime())

    /** Claims the one save allowed at a time; false if another is still going. */
    fun begin(): Boolean = lock.begin(SystemClock.elapsedRealtime())

    /** Holds the lock for an edit restored after the process was restarted mid-prompt. */
    fun resume() = lock.resume(SystemClock.elapsedRealtime())

    /** Ends the save under way and tells the page. */
    fun finish(ok: Boolean) {
        lock.finish()
        js("window.onTagsSaved && onTagsSaved($ok)")
    }

    fun clearPicked() {
        picked = null
        pickedFile.delete()
    }

    /** After the activity was recreated: the picture chosen before, if any. */
    fun restorePicked() {
        if (picked == null && pickedFile.exists()) picked = try { pickedFile.readBytes() } catch (e: java.io.IOException) { null }
    }

    fun read(path: String) = tags.read(path)

    /**
     * What the editor shows for [id]: a song's tags, or for a folder how many songs it holds and the
     * artist and album when they're all the same.
     */
    fun describe(id: String, files: List<LibraryIndex.Track>): JSONObject {
        val o = JSONObject().put("folder", MediaIds.isFolder(id)).put("count", files.size)
        val fields = JSONObject()
        if (MediaIds.isTrack(id)) {
            val t = files.firstOrNull() ?: return o
            try {
                val (values, hasArt) = tags.read(t.path)
                values.forEach { (k, v) -> fields.put(k, v) }
                o.put("hasArt", hasArt)
            } catch (e: Exception) {
                fields.put("title", t.title).put("artist", t.artist).put("album", t.album)
                o.put("readError", true)
            }
            o.put("file", t.fileName)
            val (artist, title) = OnlineTags.guess(t.path, fields.optString("artist"), fields.optString("title"))
            o.put("guess", JSONObject().put("artist", artist).put("title", title))
        } else {
            // Each field the songs all share is shown, so a saved year is there next time.
            val read = if (files.size > 60) emptyList() else files.mapNotNull { t -> try { tags.read(t.path).first } catch (e: Exception) { null } }
            if (read.size == files.size) {
                TagEditor.FIELDS.keys.filter { it !in TagEditor.PER_SONG }.forEach { k ->
                    read.map { it[k].orEmpty() }.distinct().singleOrNull()?.takeIf { it.isNotEmpty() }?.let { fields.put(k, it) }
                }
            } else {
                files.map { it.artist }.distinct().singleOrNull()?.let { fields.put("artist", it) }
                files.map { it.album }.distinct().singleOrNull()?.let { fields.put("album", it) }
            }
            // Several albums: one cover each to choose from, the one showing now marked.
            val albums = FolderCovers.albums(files)
            o.put("albums", albums.size)
            if (albums.size > 1) {
                val chosen = FolderCovers.get(id)
                val showing = Library.folderArt(id)?.toString()
                val covers = org.json.JSONArray()
                albums.forEach { songs ->
                    val ids = songs.map { library.songId(it) }
                    val on = if (chosen != null) chosen in ids else songs.any { library.contentUri(it.id).toString() == showing }
                    // The chosen song first, then the others to try should one have no picture.
                    val order = if (chosen != null && on) listOf(chosen) + (ids - chosen) else ids
                    covers.put(JSONObject().put("ids", org.json.JSONArray(order)).put("album", songs[0].album).put("on", on))
                }
                o.put("covers", covers)
            }
        }
        return o.put("fields", fields)
    }

    /** The genres of the other songs in [id]'s folder (a song's) or in it (a folder's), most common first. */
    fun genres(id: String, files: List<LibraryIndex.Track>): org.json.JSONArray {
        val near = if (MediaIds.isTrack(id)) files.firstOrNull()?.let { t -> library.index().tracks(t.dir) }.orEmpty() else files
        val found = near.take(40).mapNotNull { t -> try { tags.read(t.path).first["genre"] } catch (e: Exception) { null } }
        return org.json.JSONArray(Genres.ofFolder(found))
    }

    fun loadPicture(uri: Uri) = execute { loadPicture { app.contentResolver.openInputStream(uri) } }

    /** Scales a picture to fit ArtSize.MAX as JPEG, keeps it for the edit, and shows it in the editor. */
    fun loadPicture(open: () -> InputStream?) {
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            open()?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val (w, h) = ArtSize.fit(bounds.outWidth, bounds.outHeight)
            if (w == 0) throw IllegalArgumentException()
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= w) sample *= 2
            val raw = open()?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: throw IllegalArgumentException()
            val bmp = Bitmap.createScaledBitmap(raw, w, h, true)
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
            val bytes = out.toByteArray()
            picked = bytes
            pickedFile.writeBytes(bytes)
            val preview = "data:image/jpeg;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
            js("window.onArtPicked && onArtPicked(${JSONObject.quote(preview)})")
        } catch (e: Exception) {
            toast("Couldn't open that picture")
            js("window.onArtPicked && onArtPicked(null)")
        }
    }

    /** Writes [edit] into [files], then has Android re-read them and tells the page. */
    fun apply(files: List<LibraryIndex.Track>, edit: TagEditor.Edit) {
        try {
            execute {
                try { write(files, edit) } catch (e: Throwable) {
                    Log.w("MusicPlayer", "Saving tags failed", e)
                    toast("Couldn't save the tags")
                    finish(false)
                }
            }
        } catch (e: java.util.concurrent.RejectedExecutionException) {
            finish(false)
        }
    }

    private fun write(files: List<LibraryIndex.Track>, edit: TagEditor.Edit) {
        val tracker = SaveTracker(files.size)
        for ((n, t) in files.withIndex()) {
            lock.touch(SystemClock.elapsedRealtime())
            if (files.size > 1) js("window.onTagsProgress && onTagsProgress(${n + 1}, ${files.size})")
            try {
                tags.write(library.contentUri(t.id), t.path, edit)
            } catch (e: Exception) {
                Log.w("MusicPlayer", "Couldn't save tags to ${t.fileName}", e)
                tracker.failed()
            }
        }
        // The library is read again once Android has re-read the changed files.
        val paths = files.map { it.path }.toTypedArray()
        val done = Runnable {
            val result = tracker.end() ?: return@Runnable
            Library.clearCache()
            files.forEach { t ->
                val name = Covers.cacheName(library.contentUri(t.id).toString())
                File(app.cacheDir, "art/$name.jpg").delete()
                File(app.cacheDir, "art/$name.none").delete()
            }
            toast(result.message)
            // Nothing written: the editor stays open with what was typed.
            finish(result.ok)
            js("window.onTagsChanged && onTagsChanged()")
        }
        MediaScannerConnection.scanFile(app, paths, null) { _, _ -> if (tracker.scanned()) done.run() }
        // Should Android never report back on a file, the save still ends rather than staying locked.
        Handler(Looper.getMainLooper()).postDelayed(done, SCAN_TIMEOUT_MS)
    }

    fun shutdown() = worker.shutdown()

    companion object {
        // Shared by every activity instance, so a save going on when the activity is recreated still counts.
        // A save silent this long (its prompt's answer never came) stops blocking the next one.
        private val lock = SaveLock(staleMs = 120_000L)
        private const val SCAN_TIMEOUT_MS = 30_000L
    }
}
