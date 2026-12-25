package app.musicplayer

import android.content.Context
import android.net.Uri
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.Tag
import org.jaudiotagger.tag.flac.FlacTag
import org.jaudiotagger.tag.images.ArtworkFactory
import org.jaudiotagger.tag.reference.PictureTypes
import java.io.File
import java.util.logging.Level
import java.util.logging.Logger

/**
 * Reads and writes tags and embedded artwork with jaudiotagger. Writing works on a copy in the
 * cache, which is then written back through MediaStore, so it needs the user's permission to
 * modify the file (MediaStore.createWriteRequest) first.
 */
class TagEditor(private val ctx: Context) {
    init {
        // Copies left behind by an edit that was cut short (the app closed mid-save).
        File(ctx.cacheDir, "tags").listFiles()?.forEach { it.delete() }
    }

    /** A change: fields to set (an empty value clears the field), and the picture to set or remove. */
    class Edit(val fields: Map<String, String>, val art: ByteArray?, val removeArt: Boolean)

    companion object {
        /** The fields the editor shows, by the names the page uses. */
        val FIELDS = linkedMapOf(
            "title" to FieldKey.TITLE,
            "artist" to FieldKey.ARTIST,
            "album" to FieldKey.ALBUM,
            "year" to FieldKey.YEAR,
            "genre" to FieldKey.GENRE
        )

        /** Fields that differ song by song, so a folder edit never sets them. */
        val PER_SONG = setOf("title")

        init {
            Logger.getLogger("org.jaudiotagger").level = Level.OFF
            // Genres as words ("Funk"), not the old ID3v1 numbers ("(5)") that many players show as-is.
            org.jaudiotagger.tag.TagOptionSingleton.getInstance().isWriteMp3GenresAsText = true
        }

        /** Makes [jpeg] the tag's cover. A FLAC's is put together here, as jaudiotagger would decode it with ImageIO, which Android lacks. */
        internal fun setCover(tag: Tag, jpeg: ByteArray, width: Int, height: Int) {
            if (tag is FlacTag) {
                tag.setField(tag.createArtworkField(jpeg, PictureTypes.DEFAULT_ID, "image/jpeg", "", width, height, 24, 0))
                return
            }
            val art = ArtworkFactory.getNew()
            art.binaryData = jpeg
            art.mimeType = "image/jpeg"
            art.pictureType = PictureTypes.DEFAULT_ID
            art.width = width
            art.height = height
            tag.setField(art)
        }
    }

    /** The fields of the file at [path], empty when unset, and whether it has a picture. */
    fun read(path: String): Pair<Map<String, String>, Boolean> {
        val tag = AudioFileIO.read(File(path)).tag ?: return FIELDS.keys.associateWith { "" } to false
        val values = FIELDS.mapValues { (_, key) -> try { tag.getFirst(key) ?: "" } catch (e: Exception) { "" } }
        return values to (tag.firstArtwork != null)
    }

    /** Applies [edit] to the file at [path], whose MediaStore entry is [uri]. Throws on failure. */
    fun write(uri: Uri, path: String, edit: Edit) {
        val ext = path.substringAfterLast('.', "").lowercase()
        val dir = File(ctx.cacheDir, "tags").apply { mkdirs() }
        val copy = File.createTempFile("edit", ".$ext", dir)
        try {
            ctx.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "Can't read the file" }
                copy.outputStream().use { input.copyTo(it) }
            }
            val file = AudioFileIO.read(copy)
            val tag = file.tagOrCreateAndSetDefault
            for ((name, value) in edit.fields) {
                val key = FIELDS[name] ?: continue
                val v = value.trim()
                if (v.isEmpty()) tag.deleteField(key) else tag.setField(key, v)
            }
            if (edit.removeArt || edit.art != null) tag.deleteArtworkField()
            edit.art?.let { bytes ->
                val size = jpegSize(bytes)
                setCover(tag, bytes, size.first, size.second)
            }
            file.commit()
            // Written back in place; "wt" replaces the whole file.
            ctx.contentResolver.openOutputStream(uri, "wt").use { out ->
                requireNotNull(out) { "Can't write the file" }
                copy.inputStream().use { it.copyTo(out) }
            }
            // Check what's on disk now: a write that silently didn't land isn't reported as saved. Only the
            // size and the tags are read, not the whole song again, which on an SD card takes seconds.
            val written = File(path)
            check(written.length() == copy.length()) { "The file wasn't written whole" }
            val back = AudioFileIO.read(written).tag
            val art = back?.firstArtwork?.binaryData
            when {
                edit.art != null -> check(art != null && art.contentEquals(edit.art)) { "New picture didn't stick" }
                edit.removeArt -> check(art == null) { "Picture wasn't removed" }
            }
            for ((name, value) in edit.fields) {
                val key = FIELDS[name] ?: continue
                check((back?.getFirst(key) ?: "") == value.trim()) { "$name didn't stick" }
            }
        } finally {
            copy.delete()
        }
    }

    private fun jpegSize(bytes: ByteArray): Pair<Int, Int> {
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        return o.outWidth.coerceAtLeast(0) to o.outHeight.coerceAtLeast(0)
    }
}
