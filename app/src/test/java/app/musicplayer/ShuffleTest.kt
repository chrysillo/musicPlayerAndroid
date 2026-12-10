package app.musicplayer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import kotlin.random.Random

class ShuffleTest {
    @Test fun playingTrackFirstAndEveryTrackOnce() {
        val o = Shuffle.order(50, 17, Random(1))
        assertEquals(17, o[0])
        assertEquals((0 until 50).toList(), o.sorted())
    }

    @Test fun eachShuffleIsNew() {
        assertNotEquals(Shuffle.order(50, 0, Random(1)).toList(), Shuffle.order(50, 0, Random(2)).toList())
    }

    @Test fun edgeCases() {
        assertArrayEquals(IntArray(0), Shuffle.order(0, 0))
        assertArrayEquals(intArrayOf(0), Shuffle.order(1, 0))
        assertEquals((0 until 5).toList(), Shuffle.order(5, -1, Random(3)).sorted())
    }
}
