package app.musicplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OnlineArtTest {
    @Test fun sizesItunesArtwork() {
        assertEquals(
            "https://is1-ssl.mzstatic.com/image/thumb/Music/ab/cd/source/1200x1200bb.jpg",
            OnlineArt.itunesArt("https://is1-ssl.mzstatic.com/image/thumb/Music/ab/cd/source/100x100bb.jpg", 1200)
        )
    }

    @Test fun refusesOtherHosts() {
        assertNull(OnlineArt.itunesArt("https://evil.example/100x100bb.jpg", 600))
        assertNull(OnlineArt.itunesArt("http://is1.mzstatic.com/100x100bb.jpg", 600))
        assertNull(OnlineArt.itunesArt("not a url", 600))
    }
}
