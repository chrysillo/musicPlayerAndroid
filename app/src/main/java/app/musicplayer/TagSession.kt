package app.musicplayer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.net.Uri
import android.util.Base64
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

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

    fun clearPicked() {
        picked = null
        pickedFile.delete()
    }

    /** After the activity was recreated: the picture chosen before, if any. */
    fun restorePicked() {
        if (picked == null && pickedFile.exists()) picked = try { pickedFile.readBytes() } catch (e: java.io.IOException) { null }
    }

    fun read(path: String) = tags.read(path)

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
            js("window.onArtPicked && onArtPicked(${org.json.JSONObject.quote(preview)})")
        } catch (e: Exception) {
            toast("Couldn't open that picture")
        }
    }

    /** Writes [edit] into [files], then has Android re-read them and tells the page. */
    fun apply(files: List<LibraryIndex.Track>, edit: TagEditor.Edit) = execute {
        var failed = 0
        for ((n, t) in files.withIndex()) {
            if (files.size > 1) js("window.onTagsProgress && onTagsProgress(${n + 1}, ${files.size})")
            try {
                tags.write(library.contentUri(t.id), t.path, edit)
            } catch (e: Exception) {
                Log.w("MusicPlayer", "Couldn't save tags to ${t.fileName}", e)
                failed++
            }
        }
        // The library is read again once Android has re-read the changed files.
        val paths = files.map { it.path }.toTypedArray()
        val left = AtomicInteger(paths.size)
        val done = Runnable {
            Library.clearCache()
            files.forEach { t ->
                val name = Covers.cacheName(library.contentUri(t.id).toString())
                File(app.cacheDir, "art/$name.jpg").delete()
                File(app.cacheDir, "art/$name.none").delete()
            }
            val ok = files.size - failed
            toast(
                if (failed == 0) (if (ok == 1) "Saved" else "Saved $ok songs")
                else "Saved $ok, couldn't save $failed"
            )
            js("window.onTagsSaved && onTagsSaved(true)")
            js("window.onFolders && onFolders()")
        }
        MediaScannerConnection.scanFile(app, paths, null) { _, _ -> if (left.decrementAndGet() == 0) done.run() }
    }

    fun shutdown() = worker.shutdown()
}
