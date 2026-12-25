package app.musicplayer

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * A 10-band graphic equaliser, Winamp-style (pure). Each band is a peaking filter one octave wide;
 * the preamp scales everything first. Gains in dB.
 */
object Eq {
    val BANDS = intArrayOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
    const val MAX_DB = 12f
    private const val Q = 1.41

    class Preset(val name: String, val gains: FloatArray, val preamp: Float)

    /** "Original" is no equaliser at all: the sound as recorded. */
    const val ORIGINAL = "Original"

    val PRESETS = listOf(
        Preset(ORIGINAL, FloatArray(10), 0f),
        // Fuller low end, for reggae and dub.
        Preset("Bass", floatArrayOf(6f, 5f, 4f, 2f, 0f, 0f, 0f, 0f, 0f, 0f), -4f),
        // Voices forward, for ballads and salsa singers.
        Preset("Vocal", floatArrayOf(-2f, -1f, 0f, 1f, 3f, 4f, 3f, 1f, 0f, -1f), -3f),
        // Tight lows and bright guitars and cymbals, with the mids scooped.
        Preset("Metal", floatArrayOf(4f, 4f, 2f, 0f, -2f, -2f, 0f, 3f, 4f, 4f), -4f)
    )

    /** What's set: on or off, the preset's name (or "Custom"), the band gains and the preamp. */
    data class State(val on: Boolean, val preset: String, val gains: FloatArray, val preamp: Float) {
        val isFlat get() = !on || (preamp == 0f && gains.all { it == 0f })

        fun encode(): String = listOf(if (on) "1" else "0", preset.replace('|', ' '), preamp.toString(), gains.joinToString(",")).joinToString("|")

        override fun equals(other: Any?) = other is State && on == other.on && preset == other.preset &&
            preamp == other.preamp && gains.contentEquals(other.gains)
        override fun hashCode() = gains.contentHashCode() * 31 + preamp.hashCode()

        companion object {
            val OFF = State(false, ORIGINAL, FloatArray(BANDS.size), 0f)

            /** Reads what encode() wrote; anything malformed is off and flat. */
            fun decode(s: String?): State {
                val p = s?.split('|') ?: return OFF
                if (p.size != 4) return OFF
                val gains = p[3].split(',').map { it.toFloatOrNull() ?: return OFF }
                if (gains.size != BANDS.size) return OFF
                val preamp = p[2].toFloatOrNull() ?: return OFF
                return State(p[0] == "1", p[1].take(40), gains.map(::clamp).toFloatArray(), clamp(preamp))
            }
        }
    }

    fun clamp(db: Float) = if (db.isNaN()) 0f else db.coerceIn(-MAX_DB, MAX_DB)

    /**
     * Peaking-filter coefficients (b0, b1, b2, a1, a2, normalised by a0) for [gainDb] at [freq] Hz
     * and [sampleRate]; null when the band is flat or too close to the top of the range to filter.
     */
    fun coefficients(freq: Int, gainDb: Float, sampleRate: Int): DoubleArray? {
        if (gainDb == 0f || freq >= sampleRate * 0.45) return null
        val a = 10.0.pow(gainDb / 40.0)
        val w = 2 * PI * freq / sampleRate
        val alpha = sin(w) / (2 * Q)
        val a0 = 1 + alpha / a
        return doubleArrayOf(
            (1 + alpha * a) / a0, (-2 * cos(w)) / a0, (1 - alpha * a) / a0,
            (-2 * cos(w)) / a0, (1 - alpha / a) / a0
        )
    }

    /**
     * The filters for one stream; feeds interleaved float samples through every band of every channel.
     * One band at a time over the whole piece, so its few numbers stay at hand: this runs for every
     * sample of every song while a preset is on.
     */
    class Filter(private val channels: Int, private val sampleRate: Int, state: State) {
        private val pre = 10.0.pow(state.preamp / 20.0).toFloat()
        private val coeffs = BANDS.indices.mapNotNull { coefficients(BANDS[it], state.gains[it], sampleRate) }
        // What each band of each channel carries over from one sample to the next.
        private val mem = DoubleArray(coeffs.size * channels * 2)

        fun fits(channels: Int, sampleRate: Int) = this.channels == channels && this.sampleRate == sampleRate

        fun process(samples: FloatArray, count: Int) {
            if (pre != 1f) for (i in 0 until count) samples[i] *= pre
            for (b in coeffs.indices) for (ch in 0 until channels) band(coeffs[b], (b * channels + ch) * 2, samples, ch, count)
            for (i in 0 until count) samples[i] = samples[i].coerceIn(-1f, 1f)
        }

        private fun band(c: DoubleArray, at: Int, samples: FloatArray, first: Int, count: Int) {
            val b0 = c[0]
            val b1 = c[1]
            val b2 = c[2]
            val a1 = c[3]
            val a2 = c[4]
            var m1 = mem[at]
            var m2 = mem[at + 1]
            var i = first
            while (i < count) {
                val x = samples[i].toDouble()
                val y = b0 * x + m1
                m1 = b1 * x - a1 * y + m2
                m2 = b2 * x - a2 * y
                samples[i] = y.toFloat()
                i += channels
            }
            mem[at] = m1
            mem[at + 1] = m2
        }
    }
}
