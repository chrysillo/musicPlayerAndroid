package app.musicplayer

/**
 * How much audio the player reads ahead. The files are local, so starting and seeking stay quick
 * while a minute or so sits in memory; that rides out a busy phone or a slow card, though not a
 * weak Bluetooth link, which drops audio after it leaves the app.
 */
object Buffering {
    const val MIN_MS = 30_000
    const val MAX_MS = 60_000
    // Audio needed before playback starts, and before it resumes after running dry.
    const val START_MS = 1_000
    const val REBUFFER_MS = 2_000
    // Cap on memory: about 50 s of high-resolution FLAC, several minutes of MP3.
    const val TARGET_BYTES = 20 * 1024 * 1024
}
