package app.musicplayer

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** The crossfade between songs: its setting, and the arithmetic of blending two of them (pure). */
object Crossfade {
    const val MAX_SECONDS = 12

    /** Keeps the setting between 0 (off) and [MAX_SECONDS]. */
    fun clamp(seconds: Int) = seconds.coerceIn(0, MAX_SECONDS)

    /** How long the end of a song [durationUs] long blends: as set, but never over a quarter of a short song. */
    fun lengthUs(wantedMs: Int, durationUs: Long): Long = minOf(wantedMs * 1000L, durationUs / 4).coerceAtLeast(0)

    /** 16-bit [pcm] in another sample rate and channel count, so songs of different formats can blend. */
    fun convert(pcm: ShortArray, fromRate: Int, fromChannels: Int, toRate: Int, toChannels: Int): ShortArray {
        if (fromRate == toRate && fromChannels == toChannels) return pcm
        val frames = pcm.size / fromChannels
        if (frames == 0) return ShortArray(0)
        fun sample(frame: Int, channel: Int): Float {
            val at = frame.coerceAtMost(frames - 1) * fromChannels
            if (fromChannels == toChannels) return pcm[at + channel].toFloat()
            var sum = 0f
            for (c in 0 until fromChannels) sum += pcm[at + c]
            return sum / fromChannels
        }
        val outFrames = (frames.toLong() * toRate / fromRate).toInt()
        val out = ShortArray(outFrames * toChannels)
        for (i in 0 until outFrames) {
            val pos = i.toDouble() * fromRate / toRate
            val k = pos.toInt()
            val part = (pos - k).toFloat()
            for (c in 0 until toChannels) {
                val a = sample(k, c)
                out[i * toChannels + c] = (a + (sample(k + 1, c) - a) * part).toInt().toShort()
            }
        }
        return out
    }

    /**
     * Blends the end of one song into the start of the next, over [frames] frames. The curves keep the
     * loudness level; where two loud songs would add up to more than full scale, both are turned down
     * for a moment instead of distorting.
     */
    class Mix(private val tail: ShortArray, private val channels: Int, private val frames: Int, sampleRate: Int) {
        private var at = 0
        private var gain = 1f
        private val recovery = 10f / sampleRate

        val done get() = at >= frames && gain >= 1f

        /** Blends into the first [count] samples of [pcm] (whole frames), in place. */
        fun apply(pcm: ShortArray, count: Int) {
            var i = 0
            while (i + channels <= count && !done) {
                val angle = (at.toFloat() / frames).coerceAtMost(1f) * (PI / 2).toFloat()
                val rise = sin(angle)
                val fall = if (at < frames) cos(angle) else 0f
                var peak = 0f
                for (c in 0 until channels) peak = maxOf(peak, abs(sum(pcm, i, c, rise, fall)))
                gain = (gain + recovery).coerceAtMost(1f)
                if (peak * gain > Short.MAX_VALUE) gain = Short.MAX_VALUE / peak
                for (c in 0 until channels) {
                    pcm[i + c] = (sum(pcm, i, c, rise, fall) * gain).toInt().coerceIn(-32768, 32767).toShort()
                }
                at++
                i += channels
            }
        }

        private fun sum(pcm: ShortArray, i: Int, c: Int, rise: Float, fall: Float): Float {
            val old = at * channels + c
            return pcm[i + c] * rise + (if (fall > 0f && old < tail.size) tail[old] * fall else 0f)
        }
    }
}
