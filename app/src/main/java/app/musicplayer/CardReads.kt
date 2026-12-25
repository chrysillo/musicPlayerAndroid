package app.musicplayer

import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Keeps other reading and writing of the music files out of playback's way (pure). An SD card serves
 * one reader well and many badly: a screen of covers read all at once, or a folder's tags being saved,
 * can hold up the song being played. So covers, tags and file details take turns, one file at a time,
 * and wait while the player is short of audio.
 */
class CardReads(private val maxWaitMs: Long = 5_000) {
    companion object {
        /** The one shared by the player and everything else in the app that reads the files. */
        val shared = CardReads()
    }

    // Fair, so covers come in the order they were asked for.
    private val turn = ReentrantLock(true)

    // Guards the two below; held only for a moment, so the player never waits for a read.
    private val lock = ReentrantLock()
    private val fed = lock.newCondition()
    private var hungry = false
    private var hungrySince = 0L

    /** Set by the player when it runs short of audio, and cleared once it has enough. */
    fun setHungry(on: Boolean) = lock.withLock {
        if (on && !hungry) hungrySince = System.nanoTime()
        hungry = on
        if (!on) fed.signalAll()
    }

    /**
     * Runs [read] once its turn comes and the player has enough audio. The wait ends [maxWaitMs]
     * after the player ran short, however many reads are queued, so a song that can't load doesn't
     * hold covers up for good.
     */
    fun <T> afterPlayback(read: () -> T): T = turn.withLock {
        waitUntilFed()
        read()
    }

    private fun waitUntilFed() = lock.withLock {
        while (hungry) {
            val left = maxWaitMs * 1_000_000 - (System.nanoTime() - hungrySince)
            if (left <= 0) break
            fed.awaitNanos(left)
        }
    }
}
