package app.musicplayer

import org.junit.Assert.assertEquals
import org.junit.Test

class ArtSizeTest {
    @Test fun scalesDownTheLongerSide() {
        assertEquals(1000 to 500, ArtSize.fit(3000, 1500))
        assertEquals(750 to 1000, ArtSize.fit(1200, 1600))
    }

    @Test fun neverScalesUp() {
        assertEquals(600 to 600, ArtSize.fit(600, 600))
    }

    @Test fun badSizes() {
        assertEquals(0 to 0, ArtSize.fit(0, 100))
    }
}
