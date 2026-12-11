package app.musicplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CoverQueryTest {
    @Test fun albumFirst() {
        assertEquals("release-group" to "releasegroup:\"Gold\" AND artist:\"ABBA\"", CoverQuery.of("ABBA", "Gold", "Chiquitita"))
    }

    @Test fun titleWhenNoAlbum() {
        assertEquals("recording" to "recording:\"Bleak\"", CoverQuery.of("", " ", "Bleak"))
    }

    @Test fun escapesQuotes() {
        assertEquals("\"Say \\\"Hi\\\" \\\\ Bye\"", CoverQuery.phrase("Say \"Hi\" \\ Bye"))
    }

    @Test fun nothingToSearch() {
        assertNull(CoverQuery.of("ABBA", "", ""))
    }
}
