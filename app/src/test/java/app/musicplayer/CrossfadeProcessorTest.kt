package app.musicplayer

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessingPipeline
import androidx.media3.common.audio.AudioProcessor
import com.google.common.collect.ImmutableList
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Drives the processor through the player's own pipeline, in the order the audio output does. */
class CrossfadeProcessorTest {
    private val rate = 1000
    private var songMs = 0L
    private val crossfade = CrossfadeProcessor { songMs * 1000 }
    private val pipeline = AudioProcessingPipeline(ImmutableList.of(crossfade))
    private val out = ArrayList<Short>()

    private fun drain() {
        while (true) {
            val b = pipeline.output
            if (!b.hasRemaining()) return
            val s = b.order(ByteOrder.nativeOrder()).asShortBuffer()
            while (s.hasRemaining()) out.add(s.get())
            b.position(b.limit())
        }
    }

    private fun flushAt(ms: Long) =
        pipeline.flush(AudioProcessor.StreamMetadata.Builder().setPositionOffsetUs(ms * 1000).build())

    /** The start of a song [ms] long, from [fromMs]; several flushes, as the audio output makes. */
    private fun start(ms: Long, fromMs: Long = 0, rate: Int = this.rate, channels: Int = 1) {
        pipeline.configure(AudioProcessor.AudioFormat(rate, channels, C.ENCODING_PCM_16BIT))
        songMs = ms
        flushAt(0)
        pipeline.queueEndOfStream()
        drain()
        assertTrue(pipeline.isEnded)
        flushAt(fromMs)
    }

    private fun feed(value: Int, samples: Int) = feed(ShortArray(samples) { value.toShort() })

    private fun feed(pcm: ShortArray) {
        pcm.toList().chunked(26).forEach { part ->
            val b = ByteBuffer.allocateDirect(part.size * 2).order(ByteOrder.nativeOrder())
            part.forEach { b.putShort(it) }
            b.flip()
            while (b.hasRemaining()) { drain(); pipeline.queueInput(b) }
            drain()
        }
    }

    private fun nextSong() {
        crossfade.onSongChanging()
        pipeline.queueEndOfStream()
        drain()
        assertTrue(pipeline.isEnded)
    }

    private fun endOfQueue() {
        crossfade.onQueueEnding()
        pipeline.queueEndOfStream()
        drain()
        assertTrue(pipeline.isEnded)
    }

    private fun ramp(n: Int, from: Int = 0) = ShortArray(n) { (it + from).toShort() }

    @Test fun offChangesNothing() {
        start(20_000); feed(ramp(20_000)); nextSong()
        start(20_000); feed(ramp(20_000)); endOfQueue()
        assertArrayEquals(ramp(20_000) + ramp(20_000), out.toShortArray())
    }

    @Test fun blendsTheEndIntoTheNextSong() {
        crossfade.wantedMs = 2000
        start(20_000); feed(10_000, 20_000); nextSong()
        // The first song has played up to where the blend begins, untouched.
        assertEquals(18_000, out.size)
        assertTrue(out.all { it.toInt() == 10_000 })
        start(20_000); feed(0, 1000)
        // Fading out against silence.
        val fade = out.drop(18_000)
        assertEquals(1000, fade.size)
        assertTrue(fade.zipWithNext().all { (a, b) -> b <= a })
        assertEquals(10_000 * 0.7071, fade.last().toDouble(), 30.0)
        feed(0, 19_000)
        crossfade.wantedMs = 0
        endOfQueue()
        assertEquals(38_000, out.size)
        assertTrue(out.drop(20_000).all { it.toInt() == 0 })
    }

    @Test fun outputNeverStopsWhileFillingUp() {
        crossfade.wantedMs = 5000
        start(60_000)
        feed(1, 48_000)
        repeat(400) {
            val before = out.size
            feed(1, 26)
            assertTrue(out.size - before >= 13)
        }
    }

    @Test fun lastSongPlaysToItsEnd() {
        crossfade.wantedMs = 3000
        start(20_000); feed(ramp(20_000)); endOfQueue()
        assertArrayEquals(ramp(20_000), out.toShortArray())
    }

    @Test fun turningItOffMidwayLosesNothing() {
        crossfade.wantedMs = 3000
        start(20_000); feed(ramp(17_000))
        crossfade.wantedMs = 0
        feed(ramp(3000, 17_000)); nextSong()
        assertArrayEquals(ramp(20_000), out.toShortArray())
    }

    @Test fun aSeekDropsWhatWasHeld() {
        crossfade.wantedMs = 3000
        start(20_000); feed(10_000, 20_000); nextSong()
        crossfade.onSeek()
        out.clear()
        start(20_000, 5000); feed(0, 1000)
        assertEquals(1000, out.size)
        assertTrue(out.all { it.toInt() == 0 })
    }

    @Test fun aBreakWithinASongIsNotATransition() {
        crossfade.wantedMs = 3000
        start(20_000); feed(ramp(18_000))
        // The audio output drains without a new song, as when the speed changes.
        pipeline.queueEndOfStream(); drain()
        assertArrayEquals(ramp(18_000), out.toShortArray())
    }

    @Test fun unknownLengthPlaysAsUsual() {
        crossfade.wantedMs = 3000
        start(-1); feed(ramp(20_000)); nextSong()
        assertArrayEquals(ramp(20_000), out.toShortArray())
    }

    @Test fun aStatedLengthThatIsOffStillPlaysTheRealEnd() {
        crossfade.wantedMs = 2000
        // Two seconds longer than stated: the blend still uses the last two seconds there are.
        start(20_000); feed(ramp(22_000)); nextSong()
        assertArrayEquals(ramp(20_000), out.toShortArray())
    }

    @Test fun shortSongsBlendForLess() {
        crossfade.wantedMs = 12_000
        start(8000); feed(ramp(8000)); nextSong()
        assertEquals(6000, out.size)
    }

    @Test fun differentFormatsBlend() {
        crossfade.wantedMs = 2000
        start(20_000); feed(10_000, 20_000); nextSong()
        out.clear()
        start(20_000, rate = 2000, channels = 2)
        // Two seconds at the new rate, in stereo.
        feed(0, 2000 * 2 * 2 + 400)
        assertEquals(10_000, out[0].toInt())
        assertEquals(out[2000], out[2001])
        assertEquals(10_000 * 0.866, out[2666].toDouble(), 60.0)
        assertTrue(out.drop(8000).all { it.toInt() == 0 })
    }

    @Test fun twoLoudSongsNeverClipOrJump() {
        crossfade.wantedMs = 2000
        start(20_000); feed(32_767, 20_000); nextSong()
        start(20_000); feed(32_767, 4000)
        // An overflow would wrap round to a negative number.
        assertTrue(out.all { it > 20_000 })
        assertTrue(out.zipWithNext().all { (a, b) -> abs(a - b) < 700 })
        assertEquals(32_767, out.last().toInt())
    }
}
