package app.musicplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
        assertTrue(CoverQuery.attempts("ABBA", "", "").isEmpty())
    }

    @Test fun cleansEditionNotes() {
        assertEquals("OK Computer", CoverQuery.clean("OK Computer (Remastered 2017)"))
        assertEquals("Mellon Collie", CoverQuery.clean("Mellon Collie [Deluxe Edition] CD 2"))
        assertEquals("Disc", CoverQuery.clean("Disc"))
    }

    @Test fun wordsDropOperatorsAndPunctuation() {
        assertEquals("rock and roll ain t noise pollution", CoverQuery.words("Rock AND Roll Ain't: Noise (Pollution)!"))
    }

    @Test fun loosensStepByStep() {
        assertEquals(
            listOf(
                "release-group" to "releasegroup:\"Back In Black (Deluxe)\" AND artist:\"AC/DC\"",
                "release-group" to "releasegroup:(back in black) AND artist:(ac dc)",
                "release-group" to "releasegroup:(back in black)",
                "release-group" to "artist:(ac dc) AND primarytype:album",
            ),
            CoverQuery.attempts("AC/DC", "Back In Black (Deluxe)", "")
        )
    }
}
