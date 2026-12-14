package app.musicplayer

import org.junit.Assert.assertEquals
import org.junit.Test

class GenresTest {
    @Test fun placeholdersAndNumbersAreNoGenre() {
        listOf("", " Other ", "Unknown", "(17)", "12").forEach { assertEquals("", Genres.clean(it)) }
        assertEquals("Funk", Genres.clean(" Funk "))
    }

    @Test fun folderGenresMostCommonFirstOnceEach() {
        assertEquals(
            listOf("Alternative Rock", "Metal"),
            Genres.ofFolder(listOf("alternative-rock", "Alternative Rock", "Alternative Rock", "Metal", "Other", "(3)"))
        )
    }
}
