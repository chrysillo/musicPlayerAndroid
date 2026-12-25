package app.musicplayer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BufferingTest {
    @Test fun hungryWhileWaitingForAudio() {
        assertTrue(Buffering.hungry(wantsToPlay = true, buffering = true, loading = false, aheadMs = 0))
    }

    @Test fun hungryWhileReadingWithLittleAhead() {
        assertTrue(Buffering.hungry(true, false, true, Buffering.LOW_MS - 1))
        assertFalse(Buffering.hungry(true, false, true, Buffering.LOW_MS))
    }

    @Test fun notHungryAtTheEndOfTheQueueOrPaused() {
        // Everything is read, so little ahead is no reason to wait.
        assertFalse(Buffering.hungry(true, false, false, 500))
        assertFalse(Buffering.hungry(false, true, true, 0))
    }
}
