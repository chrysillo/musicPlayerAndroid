package app.musicplayer

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Changes the sample rate of 16-bit audio as it comes, a piece at a time, keeping the sound as it is
 * up to where hearing ends (pure). Each output sample is a weighted sum of the input around it (a
 * windowed sinc), with the weights for every position between two input samples worked out once.
 */
class Resampler(fromRate: Int, toRate: Int, private val channels: Int) {
    companion object {
        // Input samples used on each side of an output sample; more when going down in rate.
        private const val REACH = 24
        // Where the sound starts to be cut, as a part of the highest frequency both rates can hold.
        private const val PASS = 0.94
        private const val WINDOW = 7.0
        private const val MAX_PHASES = 1024

        /** Whether the two rates are in a simple enough ratio; every usual one is. */
        fun possible(fromRate: Int, toRate: Int) = fromRate > 0 && toRate > 0 && toRate / gcd(fromRate, toRate) <= MAX_PHASES

        private tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
    }

    // An output sample is [step] / [phases] input samples after the one before.
    private val phases = toRate / gcd(fromRate, toRate)
    private val step = fromRate / gcd(fromRate, toRate)
    private val half = ceil(REACH * maxOf(1.0, fromRate.toDouble() / toRate)).toInt()
    private val taps = half * 2
    private val weights = weights(minOf(1.0, toRate.toDouble() / fromRate) * PASS)

    // The input still needed: [frames] of it, the next output sample starting at [at] and [phase].
    private var input = FloatArray(0)
    private var frames = 0
    private var at = 0
    private var phase = 0

    init { restart() }

    /** Forgets what came before, as after a seek. */
    fun restart() {
        frames = 0
        at = 0
        phase = 0
        silence(half - 1)
    }

    /** The most samples [process] or [finish] can give for [count] more samples of input. */
    fun room(count: Int): Int = (((frames + count / channels + half).toLong() * phases / step + 2) * channels).toInt()

    /** Takes in the first [count] samples of [pcm] (whole frames), writes what can be worked out to [out], and says how many samples that is. */
    fun process(pcm: ShortArray, count: Int, out: ShortArray): Int {
        reserve(count / channels)
        val from = frames * channels
        for (i in 0 until count) input[from + i] = pcm[i].toFloat()
        frames += count / channels
        return produce(out)
    }

    /** The input is over: writes the last of it to [out], and says how many samples that is. */
    fun finish(out: ShortArray): Int {
        silence(half)
        return produce(out).also { restart() }
    }

    private fun silence(count: Int) {
        reserve(count)
        input.fill(0f, frames * channels, (frames + count) * channels)
        frames += count
    }

    private fun reserve(count: Int) {
        val need = (frames + count) * channels
        if (need > input.size) input = input.copyOf(need * 2)
    }

    private fun produce(out: ShortArray): Int {
        val x = input
        val w = weights
        var n = 0
        while (at + taps <= frames) {
            val first = phase * taps
            if (channels == 2) {
                var left = 0f
                var right = 0f
                var i = at * 2
                for (k in first until first + taps) {
                    val h = w[k]
                    left += h * x[i]
                    right += h * x[i + 1]
                    i += 2
                }
                out[n++] = round(left)
                out[n++] = round(right)
            } else {
                for (c in 0 until channels) {
                    var sum = 0f
                    var i = at * channels + c
                    for (k in first until first + taps) {
                        sum += w[k] * x[i]
                        i += channels
                    }
                    out[n++] = round(sum)
                }
            }
            phase += step
            at += phase / phases
            phase %= phases
        }
        // What's left goes to the front.
        val used = minOf(at, frames)
        x.copyInto(x, 0, used * channels, frames * channels)
        frames -= used
        at -= used
        return n
    }

    private fun round(v: Float): Short = ((v + 32768.5f).toInt() - 32768).coerceIn(-32768, 32767).toShort()

    private fun weights(cutoff: Double): FloatArray {
        val out = FloatArray(phases * taps)
        val row = DoubleArray(taps)
        for (p in 0 until phases) {
            var sum = 0.0
            for (k in 0 until taps) {
                val t = k - (half - 1) - p.toDouble() / phases
                row[k] = sinc(cutoff * t) * bessel(WINDOW * sqrt((1 - (t / half) * (t / half)).coerceAtLeast(0.0)))
                sum += row[k]
            }
            // The same loudness wherever the sample falls.
            for (k in 0 until taps) out[p * taps + k] = (row[k] / sum).toFloat()
        }
        return out
    }

    private fun sinc(x: Double) = if (abs(x) < 1e-9) 1.0 else sin(PI * x) / (PI * x)

    /** The Bessel function the window's shape comes from (Kaiser). */
    private fun bessel(x: Double): Double {
        var sum = 1.0
        var term = 1.0
        var k = 1
        while (term > sum * 1e-9) {
            term *= (x / (2 * k)) * (x / (2 * k))
            sum += term
            k++
        }
        return sum
    }
}
