package app.musicplayer

/** Naming cached artwork. */
object Covers {
    /** A file name for cached artwork, the same for the same key. */
    fun cacheName(key: String): String {
        var h = 1125899906842597L
        for (c in key) h = 31 * h + c.code
        return java.lang.Long.toHexString(h) + "_" + key.length
    }
}
