package app.musicplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class CoversTest {
    @Test fun cacheNamesAreStable() {
        assertEquals(Covers.cacheName("t:a"), Covers.cacheName("t:a"))
        assertNotEquals(Covers.cacheName("t:a"), Covers.cacheName("t:b"))
    }
}
