package app.musicplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class EqTest {
    private fun peak(freq: Int, state: Eq.State, rate: Int = 44100): Double {
        val n = rate / 2
        val s = FloatArray(n) { (0.25 * sin(2 * PI * freq * it / rate)).toFloat() }
        Eq.Filter(1, rate, state).process(s, n)
        return s.drop(n / 2).maxOf { abs(it).toDouble() }
    }

    private fun only(band: Int, db: Float) = Eq.State(true, "Custom", FloatArray(10).also { it[band] = db }, 0f)

    @Test fun flatLeavesSoundAlone() {
        assertEquals(0.25, peak(1000, Eq.State.OFF.copy(on = true)), 0.001)
    }

    @Test fun boostAndCutAtTheirBand() {
        // +6 dB is about double, -6 dB about half.
        assertEquals(0.5, peak(1000, only(5, 6f)), 0.03)
        assertEquals(0.125, peak(1000, only(5, -6f)), 0.01)
        // Far from the band, little changes.
        assertEquals(0.25, peak(16000, only(0, 6f)), 0.01)
    }

    @Test fun preampScales() {
        assertEquals(0.125, peak(1000, Eq.State(true, "Custom", FloatArray(10), -6.02f)), 0.002)
    }

    @Test fun neverClips() {
        assertTrue(peak(60, Eq.State(true, "Custom", FloatArray(10) { 12f }, 12f)) <= 1.0)
    }

    @Test fun bandsTooHighAreSkipped() {
        assertNull(Eq.coefficients(16000, 6f, 32000))
    }

    @Test fun stateRoundTripsAndRejectsJunk() {
        val s = Eq.State(true, "Metal", Eq.PRESETS[3].gains, -4f)
        assertEquals(s, Eq.State.decode(s.encode()))
        assertEquals(Eq.State.OFF, Eq.State.decode("1|x|bad|1,2"))
        assertEquals(12f, Eq.State.decode("1|C|99|" + List(10) { "0" }.joinToString(",")).preamp)
    }

    @Test fun originalIsNoEq() {
        assertTrue(Eq.State(true, Eq.ORIGINAL, Eq.PRESETS[0].gains, 0f).isFlat)
    }

    @Test fun presetsHaveEveryBand() {
        Eq.PRESETS.forEach { assertEquals(it.name, 10, it.gains.size) }
    }
}
