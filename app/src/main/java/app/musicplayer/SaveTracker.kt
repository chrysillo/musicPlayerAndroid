package app.musicplayer

/**
 * How one tag save turns out: counts the files that couldn't be written, waits for Android to
 * re-read the rest, and ends exactly once (when the last file is re-read, or on a time limit).
 * Safe to call from the worker and the main thread.
 */
class SaveTracker(private val total: Int) {
    data class Result(val ok: Boolean, val message: String)

    private var failed = 0
    private var scanned = 0
    private var ended = false

    @Synchronized fun failed() { failed++ }

    /** Android re-read one file; true once it has re-read them all. */
    @Synchronized fun scanned(): Boolean = ++scanned >= total

    /** The outcome, the first time only; null after that. A save where nothing was written isn't ok. */
    @Synchronized fun end(): Result? {
        if (ended) return null
        ended = true
        val saved = total - failed
        return when {
            saved <= 0 -> Result(false, if (total == 1) "Couldn't save the tags" else "Couldn't save any of the $total songs")
            failed == 0 -> Result(true, if (saved == 1) "Saved" else "Saved $saved songs")
            else -> Result(true, "Saved $saved, couldn't save $failed")
        }
    }
}

/**
 * Allows one tag save at a time. A save that stops reporting progress for [staleMs] (its activity
 * went away mid-prompt and no answer came back) no longer blocks the next one.
 */
class SaveLock(private val staleMs: Long) {
    private var since = -1L

    /** Whether a save that's still active holds it at [now]. */
    @Synchronized fun busy(now: Long): Boolean = since >= 0 && now - since < staleMs

    /** Takes the lock at [now]; false if a save that's still active holds it. */
    @Synchronized fun begin(now: Long): Boolean {
        if (busy(now)) return false
        since = now
        return true
    }

    /** The save holding it is still going (a file written, a prompt answered). */
    @Synchronized fun touch(now: Long) { if (since >= 0) since = now }

    /** Holds the lock for an edit brought back after the process was restarted. */
    @Synchronized fun resume(now: Long) { since = now }

    @Synchronized fun finish() { since = -1L }
}
