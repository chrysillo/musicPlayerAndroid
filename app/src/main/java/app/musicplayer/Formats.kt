package app.musicplayer

/** Which files the library lists as tracks. Playlist files are not audio and are left out. */
object Formats {
    private val EXTENSIONS = setOf("mp3", "flac", "m4a")
    private val MIME_TYPES = setOf("audio/mpeg", "audio/mp3", "audio/flac", "audio/x-flac", "audio/mp4", "audio/x-m4a", "audio/m4a", "audio/aac")

    fun extension(name: String): String {
        val dot = name.lastIndexOf('.')
        return if (dot > 0) name.substring(dot + 1).lowercase() else ""
    }

    /** A hidden file (".name") never counts; otherwise the extension decides, or the MIME type when there's none. */
    fun isAudio(name: String, mime: String?): Boolean {
        if (name.startsWith(".")) return false
        val ext = extension(name)
        if (ext.isNotEmpty()) return ext in EXTENSIONS
        return mime != null && mime.lowercase() in MIME_TYPES
    }
}
