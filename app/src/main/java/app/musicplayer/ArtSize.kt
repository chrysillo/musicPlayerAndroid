package app.musicplayer

/** Sizes for embedded artwork (pure). */
object ArtSize {
    /** Pictures are scaled down to fit this, plenty for a phone or a car screen. */
    const val MAX = 1000

    /** [w] × [h] scaled to fit within [max] on its longer side, keeping the shape; never scaled up. */
    fun fit(w: Int, h: Int, max: Int = MAX): Pair<Int, Int> {
        if (w <= 0 || h <= 0) return 0 to 0
        if (w <= max && h <= max) return w to h
        val scale = max.toDouble() / maxOf(w, h)
        return maxOf(1, Math.round(w * scale).toInt()) to maxOf(1, Math.round(h * scale).toInt())
    }
}
