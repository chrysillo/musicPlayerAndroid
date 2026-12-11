package app.musicplayer

/** Where playback goes after a file fails to play. */
object Skip {
    /**
     * The track to try next: [next], the following one in play order (shuffle and repeat applied, or
     * negative at the end of the queue), unless every one of the [count] tracks has failed in a row
     * ([failures]). Null means stop, paused.
     */
    fun after(next: Int, failures: Int, count: Int): Int? = if (next in 0 until count && failures < count) next else null
}
