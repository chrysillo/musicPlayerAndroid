package app.musicplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SkipTest {
    @Test fun goesToTheNextInPlayOrder() {
        assertEquals(3, Skip.after(next = 3, failures = 1, count = 5))
        // Shuffled: the next in play order can be earlier in the list.
        assertEquals(0, Skip.after(next = 0, failures = 1, count = 5))
    }

    @Test fun stopsAtTheEndWithRepeatOff() {
        assertNull(Skip.after(next = -1, failures = 1, count = 5))
    }

    @Test fun stopsWhenEveryTrackHasFailed() {
        assertNull(Skip.after(next = 2, failures = 5, count = 5))
        assertNull(Skip.after(next = 0, failures = 1, count = 0))
    }
}
