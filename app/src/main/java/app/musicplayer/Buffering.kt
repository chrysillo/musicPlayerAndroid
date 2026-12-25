package app.musicplayer

/**
 * How much audio the player reads ahead. The files are local but often on an SD card, which can
 * stall for seconds when something else reads or writes it, so minutes are kept in memory while
 * starting and seeking stay quick. That doesn't help a weak Bluetooth link, which drops audio
 * after it leaves the app.
 */
object Buffering {
    const val MIN_MS = 60_000
    const val MAX_MS = 180_000
    // Audio needed before playback starts, and before it resumes after running dry: more then, so a
    // slow card gives one pause rather than a string of them.
    const val START_MS = 1_000
    const val REBUFFER_MS = 5_000
    // Cap on memory once MIN_MS is held: reached only by high-resolution FLAC; MP3 and CD-quality FLAC get to MAX_MS first.
    const val TARGET_BYTES = 40 * 1024 * 1024
    // How much of the next song is read once the current one has enough, so Next starts at once.
    const val PRELOAD_MS = 10_000L
    // With less than this ahead and still reading, the player has first call on the card.
    const val LOW_MS = 10_000L

    /** Whether the player needs the card to itself: playing is wanted and it's waiting for audio or nearly so. */
    fun hungry(wantsToPlay: Boolean, buffering: Boolean, loading: Boolean, aheadMs: Long): Boolean =
        wantsToPlay && (buffering || (loading && aheadMs < LOW_MS))
}
