package app.musicplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchPathsTest {
    @Test fun oneMusicFolderIsTheFirstScreen() {
        assertEquals("/sd/Music", SearchPaths.top("/sd/Music/Rock/AC", listOf("/sd/Music")))
    }

    @Test fun severalMusicFoldersStartAboveThem() {
        val chosen = listOf("/sd/Music", "/phone/Podcasts")
        assertEquals("/phone", SearchPaths.top("/phone/Podcasts/Show", chosen))
        assertNull(SearchPaths.top("/sd/Other", chosen))
        // A folder named like a chosen one isn't inside it.
        assertNull(SearchPaths.top("/sd/Musical", chosen))
    }

    @Test fun chainOpensEachFolderOnTheWay() {
        assertEquals(listOf("/m/a", "/m/a/b", "/m/a/b/c"), SearchPaths.chain("/m", "/m/a/b/c"))
        assertEquals(emptyList<String>(), SearchPaths.chain("/m", "/m"))
    }

    @Test fun whereIsRelativeToTheFirstScreen() {
        assertEquals("a/b", SearchPaths.where("/m", "/m/a/b"))
        assertEquals("", SearchPaths.where("/m", "/m"))
    }
}
