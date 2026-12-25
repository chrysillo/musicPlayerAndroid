package app.musicplayer

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessingPipeline
import androidx.media3.common.audio.AudioProcessor
import com.google.common.collect.ImmutableList
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The whole audio path, as the player sets it up: one rate, then the crossfade, then the equaliser. */
class RateProcessorTest {
    private var songMs = 10_000L
    private val rate = RateProcessor()
    private val crossfade = CrossfadeProcessor { songMs * 1000 }
    private val eq = EqProcessor()
    private val pipeline = AudioProcessingPipeline(ImmutableList.of(rate, crossfade, eq))
    private val out = ArrayList<Short>()

    private fun format(rate: Int, channels: Int) = AudioProcessor.AudioFormat(rate, channels, C.ENCODING_PCM_16BIT)

    private fun drain() {
        while (true) {
            val b = pipeline.output
            if (!b.hasRemaining()) return
            val s = b.order(ByteOrder.nativeOrder()).asShortBuffer()
            while (s.hasRemaining()) out.add(s.get())
            b.position(b.limit())
        }
    }

    /** Starts a song and says what the audio output would be opened with. */
    private fun start(hz: Int, channels: Int): AudioProcessor.AudioFormat {
        val given = pipeline.configure(format(hz, channels))
        pipeline.flush(AudioProcessor.StreamMetadata.DEFAULT)
        return given
    }

    private fun feed(value: Int, samples: Int) {
        var left = samples
        while (left > 0) {
            val n = minOf(left, 2304)
            val b = ByteBuffer.allocateDirect(n * 2).order(ByteOrder.nativeOrder())
            repeat(n) { b.putShort(value.toShort()) }
            b.flip()
            while (b.hasRemaining()) { drain(); pipeline.queueInput(b) }
            drain()
            left -= n
        }
    }

    private fun end(songFollows: Boolean) {
        if (songFollows) crossfade.onSongChanging() else crossfade.onQueueEnding()
        pipeline.queueEndOfStream()
        drain()
        assertTrue(pipeline.isEnded)
    }

    @Test fun offLeavesEverySongAtItsOwnRate() {
        assertEquals(format(48_000, 2), start(48_000, 2))
        assertEquals(format(22_050, 1), start(22_050, 1))
        assertFalse(rate.isActive)
    }

    @Test fun onEverySongComesOutAlike() {
        rate.on = true
        for ((hz, channels) in listOf(48_000 to 2, 44_100 to 2, 96_000 to 2, 22_050 to 1, 44_100 to 1)) {
            assertEquals(format(RateProcessor.RATE, 2), start(hz, channels))
        }
    }

    @Test fun surroundAndOddRatesAreLeftAlone() {
        rate.on = true
        assertEquals(format(48_000, 6), start(48_000, 6))
        assertEquals(format(44_099, 2), start(44_099, 2))
    }

    @Test fun aMonoSongPlaysOnBothSides() {
        rate.on = true
        start(44_100, 1)
        feed(1000, 500)
        end(false)
        assertArrayEquals(ShortArray(1000) { 1000 }, out.toShortArray())
    }

    @Test fun turningItOnTakesTheNextSongOfTheSameKind() {
        start(48_000, 2)
        feed(1000, 960)
        end(true)
        rate.on = true
        assertEquals(format(RateProcessor.RATE, 2), start(48_000, 2))
        out.clear()
        feed(1000, 96_000)
        end(false)
        assertEquals(88_200.0, out.size.toDouble(), 4.0)
    }

    @Test fun songsOfDifferentRatesBlendWithoutAGapOrAJump() {
        rate.on = true
        crossfade.wantedMs = 2000
        start(48_000, 2)
        feed(8000, 48_000 * 2 * 10)
        end(true)
        start(44_100, 2)
        feed(8000, 44_100 * 2 * 10)
        crossfade.wantedMs = 0
        end(false)
        // Ten seconds and ten seconds, two of them shared.
        assertEquals(18.0 * 44_100 * 2, out.size.toDouble(), 8.0)
        val left = out.filterIndexed { i, _ -> i % 2 == 0 }
        val inner = left.drop(100).dropLast(100)
        assertTrue(inner.all { it >= 7900 })
        assertTrue(inner.zipWithNext().all { (a, b) -> kotlin.math.abs(a - b) < 60 })
    }

    @Test fun theEqualiserCarriesOnFromSongToSongButNotOverASkip() {
        eq.state = Eq.State(true, "Custom", FloatArray(10).also { it[0] = 12f }, 0f)
        crossfade.onSkip = eq::restart
        start(44_100, 2); feed(8000, 88_200); end(true)
        val settled = out.last()
        out.clear()
        start(44_100, 2); feed(8000, 200)
        assertEquals("no bump at the join", settled.toDouble(), out.first().toDouble(), 3.0)
        crossfade.onSeek()
        out.clear()
        start(44_100, 2); feed(0, 200)
        assertTrue("nothing left ringing", out.all { it.toInt() == 0 })
    }
}
