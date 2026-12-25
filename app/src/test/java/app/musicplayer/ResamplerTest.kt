package app.musicplayer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sin
import kotlin.math.sqrt

class ResamplerTest {
    private fun tone(hz: Double, rate: Int, frames: Int, channels: Int = 1) =
        ShortArray(frames * channels) { (16_000 * sin(2 * PI * hz * (it / channels) / rate) * (if (it % channels == 0) 1.0 else 0.5)).toInt().toShort() }

    /** All of [pcm] at the new rate, taken in [piece] samples at a time. */
    private fun convert(pcm: ShortArray, from: Int, to: Int, channels: Int = 1, piece: Int = 1152 * channels): ShortArray {
        val r = Resampler(from, to, channels)
        val out = ArrayList<Short>()
        var i = 0
        while (i < pcm.size) {
            val part = pcm.copyOfRange(i, minOf(pcm.size, i + piece))
            val buffer = ShortArray(r.room(part.size))
            val n = r.process(part, part.size, buffer)
            for (k in 0 until n) out.add(buffer[k])
            i += piece
        }
        val buffer = ShortArray(r.room(0))
        val n = r.finish(buffer)
        for (k in 0 until n) out.add(buffer[k])
        return out.toShortArray()
    }

    private fun loudness(pcm: ShortArray): Double {
        val middle = pcm.drop(pcm.size / 4).take(pcm.size / 2)
        return sqrt(middle.sumOf { it.toDouble() * it } / middle.size)
    }

    @Test fun lengthFollowsTheRates() {
        for ((from, to) in listOf(48_000 to 44_100, 44_100 to 48_000, 96_000 to 44_100, 22_050 to 44_100, 32_000 to 44_100)) {
            assertEquals(ceil(from * to.toDouble() / from), convert(tone(440.0, from, from), from, to).size.toDouble(), 1.0)
        }
    }

    @Test fun aToneStaysTheSameToneInTheSamePlace() {
        val out = convert(tone(1000.0, 48_000, 24_000), 48_000, 44_100)
        val same = tone(1000.0, 44_100, out.size)
        // Away from the two ends, which run into silence.
        for (i in 200 until out.size - 200) assertTrue("at $i: ${out[i]} for ${same[i]}", abs(out[i] - same[i]) <= 4)
    }

    @Test fun highNotesAreKeptAndWhatCantBeHeldIsRemoved() {
        assertEquals(16_000 / sqrt(2.0), loudness(convert(tone(15_000.0, 48_000, 24_000), 48_000, 44_100)), 150.0)
        // Left in, 23 kHz would come back as a note that isn't in the song.
        assertTrue(loudness(convert(tone(23_500.0, 48_000, 24_000), 48_000, 44_100)) < 30)
        assertTrue(loudness(convert(tone(30_000.0, 96_000, 48_000), 96_000, 44_100)) < 30)
    }

    @Test fun thePiecesItComesInMakeNoDifference() {
        val pcm = tone(700.0, 48_000, 9000, 2)
        val whole = convert(pcm, 48_000, 44_100, 2, pcm.size)
        assertArrayEquals(whole, convert(pcm, 48_000, 44_100, 2, 2))
        assertArrayEquals(whole, convert(pcm, 48_000, 44_100, 2, 2306))
    }

    @Test fun eachSideStaysOnItsSide() {
        val out = convert(tone(440.0, 48_000, 24_000, 2), 48_000, 44_100, 2)
        for (i in 400 until out.size - 400 step 2) assertTrue(abs(out[i] / 2 - out[i + 1]) <= 3)
    }

    @Test fun fullScaleDoesntWrapRound() {
        val pcm = ShortArray(9600) { if (it / 100 % 2 == 0) 32_767 else -32_768 }
        val out = convert(pcm, 48_000, 44_100)
        // The middle of each flat stretch is still on its own side.
        for (n in 2 until 80) assertEquals(n % 2 == 0, out[((n * 100 + 50) * 0.91875).toInt()] > 0)
    }

    @Test fun onlyRatesInAUsableRatio() {
        for (rate in listOf(8000, 11_025, 12_000, 16_000, 22_050, 24_000, 32_000, 48_000, 88_200, 96_000, 176_400, 192_000)) assertTrue(Resampler.possible(rate, 44_100))
        assertFalse(Resampler.possible(44_099, 44_100))
        assertFalse(Resampler.possible(0, 44_100))
    }
}
