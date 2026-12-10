package app.musicplayer

import kotlin.random.Random

/** Shuffle orders (pure). */
object Shuffle {
    /**
     * A fresh random order of [count] queue positions with [first] (the playing track) at the front,
     * so switching shuffle on reshuffles without jumping away from what's playing.
     */
    fun order(count: Int, first: Int, random: Random = Random.Default): IntArray {
        if (count <= 0) return IntArray(0)
        val rest = (0 until count).filter { it != first }.shuffled(random)
        return if (first in 0 until count) (listOf(first) + rest).toIntArray() else rest.toIntArray()
    }
}
