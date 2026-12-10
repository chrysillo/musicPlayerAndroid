package app.musicplayer

import org.junit.Assert.assertEquals
import org.junit.Test

class QueueStateTest {
    private val a = QueueState.Track("t:content://x/a", "A", "Artist A")
    private val b = QueueState.Track("t:content://x/b", "B\tside")

    @Test fun roundTrips() {
        val s = QueueState(listOf(a, b), 1, 42_000)
        val back = QueueState.decode(s.encode())
        assertEquals(listOf(a, b.copy(title = "B side")), back.tracks)
        assertEquals(1, back.index)
        assertEquals(42_000L, back.positionMs)
    }

    @Test fun emptyOrDamaged() {
        assertEquals(QueueState.EMPTY, QueueState.decode(null))
        assertEquals(QueueState.EMPTY, QueueState.decode("junk"))
        val s = QueueState.decode("9 -5\nbad line\nd:folder\tF\n${a.id}\tA\n")
        assertEquals(listOf(a.copy(artist = "")), s.tracks)
        assertEquals(0, s.index)
        assertEquals(0L, s.positionMs)
    }
}
