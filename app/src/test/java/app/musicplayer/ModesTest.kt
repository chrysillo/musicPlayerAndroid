package app.musicplayer

import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Test

class ModesTest {
    @Test fun repeatCycles() {
        assertEquals(Player.REPEAT_MODE_ALL, Modes.nextRepeat(Player.REPEAT_MODE_OFF))
        assertEquals(Player.REPEAT_MODE_ONE, Modes.nextRepeat(Player.REPEAT_MODE_ALL))
        assertEquals(Player.REPEAT_MODE_OFF, Modes.nextRepeat(Player.REPEAT_MODE_ONE))
        assertEquals("one", Modes.repeatName(Player.REPEAT_MODE_ONE))
    }
}
