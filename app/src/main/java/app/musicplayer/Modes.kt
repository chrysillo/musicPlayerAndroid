package app.musicplayer

import androidx.media3.common.Player

/** Shuffle and repeat, as the app's buttons and Android Auto's step through them. */
object Modes {
    /** Repeat goes off → all → one → off. */
    fun nextRepeat(mode: Int) = when (mode) {
        Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
        Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
        else -> Player.REPEAT_MODE_OFF
    }

    fun repeatName(mode: Int) = when (mode) {
        Player.REPEAT_MODE_ALL -> "all"
        Player.REPEAT_MODE_ONE -> "one"
        else -> "off"
    }
}
